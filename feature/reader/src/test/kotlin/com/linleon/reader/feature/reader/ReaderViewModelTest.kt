package com.linleon.reader.feature.reader

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.style.CustomFontImporter
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkRepository
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReadingProgress
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.ReadingStatsRepository
import com.linleon.reader.model.ReadingTimeOfDay
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReaderViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createReader(
        context: Context,
        book: Book,
        savedProgress: MutableList<ReadingProgress>,
        bookmarksFlow: MutableStateFlow<List<Bookmark>>,
        initialBook: Book? = null,
        observedBook: Flow<Book?> = MutableStateFlow(book),
        progressGate: CompletableDeferred<Unit>? = null,
        bookmarkGate: CompletableDeferred<Unit>? = null,
        beforeSave: suspend (ReadingProgress) -> Unit = {},
        onProgressRead: () -> Unit = {},
    ): ReaderViewModel {
        val bookId = book.id
        val settingsFlow = MutableStateFlow(ReaderSettings())

        val bookRepo =
            object : BookRepository {
                override fun observeBooks(query: LibraryQuery): Flow<List<Book>> = MutableStateFlow(listOf(book))

                override fun observeBook(bookId: BookId): Flow<Book?> = observedBook

                override suspend fun getBook(bookId: BookId): Book? {
                    check(initialBook == null) { "Staged open made an extra book lookup" }
                    return book
                }

                override suspend fun upsertBookPreservingOverrides(book: Book): Boolean = false

                override suspend fun updateMetadataOverride(
                    bookId: BookId,
                    override: BookMetadataOverride,
                ) = Unit

                override suspend fun markOpened(
                    bookId: BookId,
                    openedAtEpochMs: Long,
                ) = Unit

                override suspend fun updateDownloadState(
                    bookId: BookId,
                    state: DownloadState,
                    progress: Float,
                    localFilePath: String?,
                    fileSizeBytes: Long?,
                    checksumSha256: String?,
                ) = Unit

                override suspend fun markAccessRevoked(
                    bookId: BookId,
                    revoked: Boolean,
                ) = Unit

                override suspend fun removeFromLibrary(bookId: BookId) = Unit
            }

        val collectionRepo =
            object : CollectionRepository {
                override fun observeCollections(): Flow<List<BookCollection>> = MutableStateFlow(emptyList())

                override suspend fun createCollection(name: String): BookCollection = BookCollection("1", name)

                override suspend fun renameCollection(
                    collectionId: String,
                    newName: String,
                ) = Unit

                override suspend fun deleteCollection(collectionId: String) = Unit

                override suspend fun setBookCollections(
                    bookId: BookId,
                    collectionIds: Set<String>,
                ) = Unit

                override suspend fun toggleBookInCollection(
                    bookId: BookId,
                    collectionId: String,
                ) = Unit
            }

        val bookmarkRepo =
            object : BookmarkRepository {
                private var firstWriteGate = bookmarkGate

                private suspend fun awaitFirstWrite() {
                    val gate = firstWriteGate
                    firstWriteGate = null
                    gate?.await()
                }

                override fun observeBookmarks(bookId: BookId): Flow<List<Bookmark>> = bookmarksFlow

                override suspend fun addBookmark(bookmark: Bookmark) {
                    awaitFirstWrite()
                    bookmarksFlow.value = bookmarksFlow.value.filterNot { it.id == bookmark.id } + bookmark
                }

                override suspend fun deleteBookmark(bookmarkId: String) {
                    awaitFirstWrite()
                    bookmarksFlow.value = bookmarksFlow.value.filterNot { it.id == bookmarkId }
                }
            }

        val progressRepo =
            object : ReadingProgressRepository {
                override fun observeProgress(bookId: BookId): Flow<ReadingProgress?> = MutableStateFlow(savedProgress.lastOrNull())

                override suspend fun getProgress(bookId: BookId): ReadingProgress? {
                    onProgressRead()
                    progressGate?.await()
                    return savedProgress.lastOrNull()
                }

                override suspend fun saveProgress(progress: ReadingProgress) {
                    kotlinx.coroutines.yield()
                    beforeSave(progress)
                    savedProgress += progress
                }
            }

        val settingsRepo =
            object : ReaderSettingsRepository {
                override val settings: Flow<ReaderSettings> = settingsFlow

                override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
                    settingsFlow.value = transform(settingsFlow.value)
                }

                override suspend fun registerCustomFont(font: CustomFont) = Unit

                override suspend fun removeCustomFont(fontId: String) = Unit
            }

        return ReaderViewModel(
            bookId = bookId,
            bookRepository = bookRepo,
            collectionRepository = collectionRepo,
            bookmarkRepository = bookmarkRepo,
            progressRepository = progressRepo,
            settingsRepository = settingsRepo,
            publicationSession = ReadiumPublicationSession(context),
            customFontImporter = CustomFontImporter(context),
            appContext = context,
            debounceDelayMs = 500L,
            initialBook = initialBook,
        )
    }

    @Test
    fun shortenedTextDropsRemovedSearchOffsetBeforeBookmarking() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = File(context.cacheDir, "search-offset.txt").apply { writeText("First\n" + "x".repeat(1200) + "Needle") }
            val book =
                Book(
                    BookId("search-offset"),
                    BookSourceType.LOCAL_SAF,
                    file.toURI().toString(),
                    format = BookFormat.TXT,
                    title = "Search",
                    localFilePath = file.absolutePath,
                )
            val progress = mutableListOf<ReadingProgress>()
            val bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
            val factory =
                viewModelFactory {
                    initializer { createReader(context, book, progress, bookmarks) }
                }
            val store = ViewModelStore()
            try {
                val vm = ViewModelProvider(store, factory)[ReaderViewModel::class.java]
                vm.uiState.first { !it.isLoading }
                vm.onSearchQueryChanged("Needle")
                val results = vm.uiState.first { it.searchMatches.isNotEmpty() }
                val hit = results.searchMatches.single()
                val blocks = checkNotNull(vm.uiState.value.textWindow).analyzedBook.blocks
                val tail = blocks.last() as TextBlock.Paragraph
                assertEquals(1200, hit.charOffsetInLine)
                assertEquals(tail.lineOffset, hit.charOffsetInLine)
                vm.onLocatorChanged(
                    LocatorData(
                        href = "line:${hit.lineIndex}",
                        type = BookFormat.TXT.mimeType,
                        position = hit.charOffsetInLine,
                        highlightText = "Needle",
                    ),
                )
                vm.flushProgressNow()
            } finally {
                store.clear()
            }
            runCurrent()
            val unchanged = ViewModelStore()
            try {
                val vm = ViewModelProvider(unchanged, factory)[ReaderViewModel::class.java]
                val state = vm.uiState.first { !it.isLoading }
                assertEquals(1200, state.currentLocator?.position)
            } finally {
                unchanged.clear()
            }
            file.writeText("First\nSecond")
            val reopened = ViewModelStore()
            try {
                val vm = ViewModelProvider(reopened, factory)[ReaderViewModel::class.java]
                val state = vm.uiState.first { !it.isLoading }
                val last = checkNotNull(state.textWindow).analyzedBook.blocks.last() as TextBlock.Paragraph
                assertEquals("Second", last.text)
                vm.toggleBookmarkAtCurrentPosition()
                runCurrent()
                val saved = bookmarks.value.single()
                val locator = checkNotNull(LocatorCodec.decode(saved.locatorJson))
                assertEquals("line:1", locator.href)
                assertEquals(0, locator.position ?: 0)
                assertEquals("", saved.excerpt)
                assertEquals(last.progression, saved.progression, 0.0)
            } finally {
                reopened.clear()
            }
        }

    @Test
    fun shortenedTextRestoresAndBookmarksLastPassage() = verifyTextRestore("First passage\nSecond passage\n\n", 16000, 1)

    @Test
    fun blankInteriorLineRestoresAndBookmarksNextPassage() = verifyTextRestore("First passage\n   \nSecond passage\n", 1, 2)

    @Test
    fun blankInteriorLineBeyondWindowRestoresNextPassage() =
        verifyTextRestore("First passage\n" + (" ".repeat(255) + "\n").repeat(2048) + "Second passage\n", 1024, 2049)

    @Test
    fun shortenedTextBeyondBlankWindowRestoresLastPassage() =
        verifyTextRestore("First passage\nSecond passage\n" + (" ".repeat(255) + "\n").repeat(2048), 1024, 1)

    @Test
    fun blankPrefixOnFirstOpenFindsFirstPassage() =
        verifyTextRestore((" ".repeat(255) + "\n").repeat(2048) + "Second passage\n", null, 2048)

    @Test
    fun progressOnlyTextRestoreFindsNextPassage() =
        verifyTextRestore("First passage\n" + (" ".repeat(255) + "\n").repeat(2048) + "Second passage\n", null, 2049, 0.5)

    private fun verifyTextRestore(
        text: String,
        savedLine: Int?,
        expectedLine: Int,
        fraction: Double? = null,
    ) = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "shortened.txt").apply { writeText(text) }
        val book =
            Book(
                BookId("shortened"),
                BookSourceType.LOCAL_SAF,
                file.toURI().toString(),
                format = BookFormat.TXT,
                title = "First",
                localFilePath = file.absolutePath,
            )
        val store = ViewModelStore()
        val old = LocatorData(href = "line:$savedLine", position = 12, type = BookFormat.TXT.mimeType, highlightText = "Removed")
        val progress = mutableListOf<ReadingProgress>()
        if (savedLine != null) progress.add(ReadingProgress(book.id, old.toJson(), 0.8))
        if (fraction != null) progress.add(ReadingProgress(book.id, "", fraction))
        val initialCount = progress.size
        val bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
        val factory =
            viewModelFactory {
                initializer { createReader(context, book, progress, bookmarks) }
            }
        try {
            val vm = ViewModelProvider(store, factory)[ReaderViewModel::class.java]
            val state = vm.uiState.first { !it.isLoading }
            val last = checkNotNull(state.textWindow).analyzedBook.blocks.last() as TextBlock.Paragraph
            assertEquals("Second passage", last.text)
            vm.toggleBookmarkAtCurrentPosition()
            runCurrent()
            val saved = bookmarks.value.single()
            assertEquals("line:$expectedLine", LocatorCodec.decode(saved.locatorJson)?.href)
            assertEquals("line:$expectedLine", state.currentLocator?.href)
            assertEquals(null, LocatorCodec.decode(saved.locatorJson)?.position)
            assertEquals("", saved.excerpt)
            assertEquals(last.progression, state.currentProgression, 0.0)
            assertEquals(state.currentProgression, saved.progression, 0.0)
            vm.flushProgressNow()
        } finally {
            store.clear()
        }
        runCurrent()
        assertEquals("line:$expectedLine", LocatorCodec.decode(progress.last().locatorJson)?.href)
        assertEquals(initialCount + 1, progress.size)
        file.appendText((4..16001).joinToString("\n") { "New passage $it" })
        val reopened = ViewModelStore()
        try {
            val vm = ViewModelProvider(reopened, factory)[ReaderViewModel::class.java]
            val state = vm.uiState.first { !it.isLoading }
            assertEquals("line:$expectedLine", state.currentLocator?.href)
            val block = checkNotNull(state.textWindow).analyzedBook.blocks.single { it.lineIndex == expectedLine }
            assertEquals("Second passage", (block as TextBlock.Paragraph).text)
        } finally {
            reopened.clear()
        }
    }

    @Test
    fun firstTextOpenReadsMissingProgressOnlyOnce() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = File(context.cacheDir, "first.txt").apply { writeText("First passage\nSecond passage") }
            val book =
                Book(
                    BookId("first-open"),
                    BookSourceType.LOCAL_SAF,
                    file.toURI().toString(),
                    format = BookFormat.TXT,
                    title = "First",
                    localFilePath = file.absolutePath,
                )
            val store = ViewModelStore()
            var reads = 0
            val factory =
                viewModelFactory {
                    initializer { createReader(context, book, mutableListOf(), MutableStateFlow(emptyList()), book) { reads++ } }
                }
            try {
                val vm = ViewModelProvider(store, factory)[ReaderViewModel::class.java]
                val state = vm.uiState.first { !it.isLoading }
                val first = checkNotNull(state.textWindow).analyzedBook.blocks.first() as TextBlock.Paragraph
                assertEquals("First passage", first.text)
                assertEquals(1, reads)
            } finally {
                store.clear()
            }
        }

    @Test
    fun staleLibraryTapResumesMovedTextInsteadOfReplacement() = checkMovedText(moveDuringLoad = false)

    @Test
    fun textMovedWhileProgressLoadsResumesFromLatestSource() = checkMovedText(moveDuringLoad = true)

    @Test
    fun textRemovedWhileProgressLoadsDoesNotOpenReplacement() = checkMovedText(moveDuringLoad = true, removed = true)

    @Test
    fun textMovedDuringIndexingResumesFromLatestSource() = checkMovedText(moveDuringLoad = true, indexing = true)

    @Test
    fun textRemovedDuringIndexingDiscardsOldWindow() = checkMovedText(moveDuringLoad = true, removed = true, indexing = true)

    @Test
    fun titleChangedDuringIndexingSurvivesWithoutReopening() = checkMovedText(moveDuringLoad = true, indexing = true, renamed = true)

    @Test
    fun coldRestoreTracksMovesDuringIndexing() = checkMovedText(moveDuringLoad = true, indexing = true, cold = true)

    @Test
    fun coldRestoreDiscardsRemovedText() = checkMovedText(moveDuringLoad = true, removed = true, indexing = true, cold = true)

    @Test
    fun coldRestoreKeepsTitleDuringIndexing() = checkMovedText(moveDuringLoad = true, indexing = true, renamed = true, cold = true)

    private fun checkMovedText(
        moveDuringLoad: Boolean,
        removed: Boolean = false,
        indexing: Boolean = false,
        renamed: Boolean = false,
        cold: Boolean = false,
    ) = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val old = File(context.cacheDir, "replacement.txt")
        val moved = File(context.cacheDir, "original.txt")
        for (file in listOf(old, moved)) {
            file.bufferedWriter().use { writer ->
                repeat(20000) { line -> writer.appendLine("${file.name} passage $line") }
            }
        }
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        var queries = 0
        val provider = MediaTextProvider(if (indexing && !renamed) old else moved)
        if (indexing) {
            provider.beforeQuery = {
                queries++
                started.complete(Unit)
                check(release.await(10, TimeUnit.SECONDS))
            }
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = "media" })
        ShadowContentResolver.registerProviderInternal("media", provider)
        val book =
            Book(
                BookId("stale-tap"),
                BookSourceType.LOCAL_SAF,
                "content://media/external/file/43",
                format = BookFormat.TXT,
                title = "Original",
            )
        val staged = if (indexing) book else book.copy(localFilePath = old.absolutePath)
        val latest =
            when {
                renamed -> book.copy(title = "Personal title")
                indexing -> book.copy(localFilePath = moved.absolutePath)
                else -> book
            }
        val locator = LocatorData(href = "line:16000", type = BookFormat.TXT.mimeType)
        val progress = mutableListOf(ReadingProgress(book.id, locator.toJson(), 0.8))
        val store = ViewModelStore()
        val observed = MutableStateFlow<Book?>(if (moveDuringLoad) staged else book)
        val gate = CompletableDeferred<Unit>()
        val factory =
            viewModelFactory {
                initializer {
                    createReader(context, book, progress, MutableStateFlow(emptyList()), staged.takeUnless { cold }, observed, gate)
                }
            }
        try {
            val vm = ViewModelProvider(store, factory)[ReaderViewModel::class.java]
            runCurrent()
            if (indexing) {
                gate.complete(Unit)
                started.await()
            }
            observed.value = if (removed) null else latest
            runCurrent()
            if (!removed) assertEquals(latest, vm.uiState.value.book)
            release.countDown()
            gate.complete(Unit)
            val state = vm.uiState.first { !it.isLoading }
            if (removed) {
                assertEquals(null, state.textWindow)
                assertEquals("Book not found", state.errorMessage)
                return@runTest
            }
            val window = checkNotNull(state.textWindow) { state.errorMessage ?: "Missing indexed window" }
            assertEquals(locator.href, state.currentLocator?.href)
            val passage = window.analyzedBook.blocks.single { it.lineIndex == 16000 } as TextBlock.Paragraph
            assertEquals("original.txt passage 16000", passage.text)
            assertEquals(latest, state.book)
            if (renamed) assertEquals(1, queries)
        } finally {
            release.countDown()
            store.clear()
        }
    }

    @Test
    fun movedMediaTextResumesAtSavedLineAndRefreshesChangedChapter() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = File(context.cacheDir, "moved.txt")
            val provider = MediaTextProvider(file)
            provider.attachInfo(context, ProviderInfo().apply { authority = "media" })
            ShadowContentResolver.registerProviderInternal("media", provider)
            val book =
                Book(
                    BookId("moved-txt"),
                    BookSourceType.LOCAL_SAF,
                    "content://media/external/file/42",
                    format = BookFormat.TXT,
                    title = "Moved",
                )
            val locator = LocatorData(href = "line:16000", type = BookFormat.TXT.mimeType)
            val progress = mutableListOf(ReadingProgress(book.id, locator.toJson(), 0.8))
            for (chapter in 1..3) {
                file.bufferedWriter().use { writer ->
                    repeat(20000) { line ->
                        writer.appendLine(
                            when (line) {
                                0 -> if (chapter == 3) "Chapter 9" else "Chapter 8"
                                4000 -> "Chapter $chapter"
                                else -> "Numbered passage $line"
                            },
                        )
                    }
                }
                if (chapter != 3) provider.modified++
                val store = ViewModelStore()
                val factory = viewModelFactory { initializer { createReader(context, book, progress, MutableStateFlow(emptyList())) } }
                val vm = ViewModelProvider(store, factory)[ReaderViewModel::class.java]
                try {
                    val state = vm.uiState.first { !it.isLoading }
                    val window = checkNotNull(state.textWindow) { state.errorMessage ?: "Missing indexed window" }
                    assertEquals(locator.href, state.currentLocator?.href)
                    assertTrue(window.startLineIndex > 0)
                    val passage = window.analyzedBook.blocks.single { it.lineIndex == 16000 } as TextBlock.Paragraph
                    assertEquals("Numbered passage 16000", passage.text)
                    assertEquals("Chapter $chapter", state.tocItems.single { it.href == "line:4000" }.title)
                } finally {
                    store.clear()
                }
            }
        }

    private class MediaTextProvider(
        val file: File,
    ) : ContentProvider() {
        var modified = 1000L
        var beforeQuery: (() -> Unit)? = null

        override fun onCreate() = true

        override fun getType(uri: Uri) = "text/plain"

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): MatrixCursor {
            beforeQuery?.invoke()
            require(projection?.single() == MediaStore.MediaColumns.DATE_MODIFIED)
            return MatrixCursor(arrayOf(MediaStore.MediaColumns.DATE_MODIFIED)).apply { addRow(arrayOf(modified)) }
        }
    }

    @Test
    fun doubleToggleSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            write = { vm, _, _ -> repeat(2) { vm.toggleBookmarkAtCurrentPosition() } },
            verify = { restored, _ -> assertEquals(0, restored.size) },
        )

    @Test
    fun doubleToggleRestoresOriginalBookmarkOnImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            existing = true,
            write = { vm, _, _ -> repeat(2) { vm.toggleBookmarkAtCurrentPosition() } },
            verify = { restored, original -> assertEquals(listOf(original), restored) },
        )

    @Test
    fun doubleToggleBeforeNavigationRestoresOriginalOnImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            existing = true,
            write = { vm, _, _ ->
                repeat(2) { vm.toggleBookmarkAtCurrentPosition() }
                vm.onLocatorChanged(LocatorData(href = "/next.xhtml", progression = 0.5))
            },
            verify = { restored, original -> assertEquals(listOf(original), restored) },
        )

    @Test
    fun bookmarkSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            write = { vm, _, _ -> vm.toggleBookmarkAtCurrentPosition() },
            verify = { restored, original -> assertEquals(original.locatorJson, restored.single().locatorJson) },
        )

    @Test
    fun bookmarkRemovalSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            existing = true,
            write = { vm, _, _ -> vm.toggleBookmarkAtCurrentPosition() },
            verify = { restored, _ -> assertTrue(restored.isEmpty()) },
        )

    @Test
    fun listDeletionSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            existing = true,
            write = { vm, original, _ -> vm.deleteBookmark(original.id) },
            verify = { restored, _ -> assertTrue(restored.isEmpty()) },
        )

    @Test
    fun textNoteSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            write = { vm, _, _ -> vm.addTextAnnotation(AnnotationKind.NOTE, 7, "passage", "memo") },
            verify = { restored, _ ->
                assertEquals("line:7", LocatorCodec.decode(restored.single().locatorJson)?.href)
                assertEquals("memo", BookmarkAnnotationCodec.noteOf(restored.single()))
            },
        )

    @Test
    fun epubNoteSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            write = { vm, _, locator -> vm.addReadiumAnnotation(AnnotationKind.NOTE, locator, "passage", "memo") },
            verify = { restored, _ ->
                assertEquals("/chapter.xhtml", LocatorCodec.decode(restored.single().locatorJson)?.href)
                assertEquals("memo", BookmarkAnnotationCodec.noteOf(restored.single()))
            },
        )

    @Test
    fun noteUpdateSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            existing = true,
            write = { vm, original, _ -> vm.updateAnnotation(original, AnnotationKind.NOTE, "revision") },
            verify = { restored, original ->
                assertEquals(original.id, restored.single().id)
                assertEquals("revision", BookmarkAnnotationCodec.noteOf(restored.single()))
            },
        )

    @Test
    fun noteDeletionAfterDelayedEditSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            existing = true,
            write = { vm, original, _ ->
                vm.updateAnnotation(original, AnnotationKind.NOTE, "revision")
                vm.deleteBookmark(original.id)
            },
            verify = { restored, _ -> assertTrue(restored.isEmpty()) },
        )

    @Test
    fun noteDeletedOnReopenSurvivesImmediateBackDuringWrite() =
        checkBookmarkAfterClose(
            existing = true,
            write = { vm, original, _ -> vm.updateAnnotation(original, AnnotationKind.NOTE, "revision") },
            beforeEditCompletes = { reopened ->
                val notes = reopened.uiState.value.bookmarks
                reopened.deleteBookmark(notes.single().id)
            },
            verify = { restored, _ -> assertTrue(restored.isEmpty()) },
        )

    private fun checkBookmarkAfterClose(
        existing: Boolean = false,
        write: (ReaderViewModel, Bookmark, LocatorData) -> Unit,
        beforeEditCompletes: ((ReaderViewModel) -> Unit)? = null,
        verify: (List<Bookmark>, Bookmark) -> Unit,
    ) = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val book = Book(BookId("mark"), BookSourceType.LOCAL_SAF, "content://books/mark.epub", format = BookFormat.EPUB, title = "Mark")
        val locator = LocatorData(href = "/chapter.xhtml", progression = 0.25)
        val original = Bookmark("saved", book.id, locator.toJson(), progression = 0.25)
        val bookmarks = MutableStateFlow(if (existing) listOf(original) else emptyList())
        val gate = CompletableDeferred<Unit>()
        val saved = mutableListOf<ReadingProgress>()
        val factory = viewModelFactory { initializer { createReader(context, book, saved, bookmarks, bookmarkGate = gate) } }
        val reopenFactory = viewModelFactory { initializer { createReader(context, book, saved, bookmarks) } }
        val first = ViewModelStore()
        val second = ViewModelStore()
        try {
            val vm = ViewModelProvider(first, factory)[ReaderViewModel::class.java]
            runCurrent()
            vm.onLocatorChanged(locator)
            write(vm, original, locator)
            runCurrent()
            first.clear()
            if (beforeEditCompletes == null) {
                gate.complete(Unit)
                runCurrent()
            }
            val reopened = ViewModelProvider(second, reopenFactory)[ReaderViewModel::class.java]
            runCurrent()
            beforeEditCompletes?.invoke(reopened)
            gate.complete(Unit)
            runCurrent()
            verify(reopened.uiState.value.bookmarks, original)
        } finally {
            gate.complete(Unit)
            first.clear()
            second.clear()
        }
    }

    @Test
    fun immediateTextReopenRestoresPendingClosePosition() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = File(context.cacheDir, "reopen.txt").apply { writeText("First passage\nSecond passage\nThird passage") }
            val book =
                Book(
                    BookId("reopen"),
                    BookSourceType.LOCAL_SAF,
                    file.toURI().toString(),
                    format = BookFormat.TXT,
                    title = "Reopen",
                    localFilePath = file.absolutePath,
                )
            val saved = mutableListOf<ReadingProgress>()
            val gate = CompletableDeferred<Unit>()
            val first = ViewModelStore()
            val second = ViewModelStore()
            val factory =
                viewModelFactory {
                    initializer {
                        createReader(context, book, saved, MutableStateFlow(emptyList()), beforeSave = { gate.await() })
                    }
                }
            try {
                val vm = ViewModelProvider(first, factory)[ReaderViewModel::class.java]
                vm.uiState.first { !it.isLoading }
                vm.onLocatorChanged(LocatorData(href = "line:1", type = BookFormat.TXT.mimeType, progression = 0.5))
                first.clear()
                runCurrent()
                val reopened = ViewModelProvider(second, factory)[ReaderViewModel::class.java]
                val other = ViewModelStore()
                try {
                    val otherFactory =
                        viewModelFactory {
                            initializer {
                                createReader(context, book.copy(id = BookId("independent")), mutableListOf(), MutableStateFlow(emptyList()))
                            }
                        }
                    val independent = ViewModelProvider(other, otherFactory)[ReaderViewModel::class.java]
                    independent.uiState.first { !it.isLoading }
                    assertTrue(reopened.uiState.value.isLoading)
                } finally {
                    other.clear()
                }
                gate.complete(Unit)
                val state = reopened.uiState.first { !it.isLoading }
                assertEquals("line:1", state.currentLocator?.href)
                reopened.onLocatorChanged(LocatorData(href = "line:2", type = BookFormat.TXT.mimeType, progression = 1.0))
            } finally {
                gate.complete(Unit)
                first.clear()
                second.clear()
            }
            runCurrent()
            assertEquals(listOf(0.5, 1.0), saved.map { it.progression })
        }

    @Test
    fun slowerFirstFlushCannotOverwriteLatestPositionAfterClose() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val book =
                Book(BookId("ordered"), BookSourceType.LOCAL_SAF, "content://books/test.epub", format = BookFormat.EPUB, title = "Test")
            val saved = mutableListOf<ReadingProgress>()
            val gate = CompletableDeferred<Unit>()
            val store = ViewModelStore()
            val factory =
                viewModelFactory {
                    initializer {
                        createReader(context, book, saved, MutableStateFlow(emptyList()), beforeSave = {
                            if (it.progression == 0.1) gate.await()
                        })
                    }
                }
            val vm = ViewModelProvider(store, factory)[ReaderViewModel::class.java]
            runCurrent()
            for (position in listOf(0.1, 0.2)) {
                vm.onLocatorChanged(LocatorData(href = "chapter.xhtml", totalProgression = position))
                vm.flushProgressNow()
                runCurrent()
            }
            store.clear()
            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf(0.1, 0.2), saved.map { it.progression })
        }

    @Test
    fun debouncesLocatorWritesFlushesImmediatelyAndTogglesBookmarks() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val bookId = BookId("reader-vm-test")
            val savedProgress = mutableListOf<ReadingProgress>()
            val bookmarksFlow = MutableStateFlow<List<Bookmark>>(emptyList())
            val book = Book(bookId, BookSourceType.LOCAL_SAF, "content://books/test.epub", format = BookFormat.EPUB, title = "Test Book")
            val vm = createReader(context, book, savedProgress, bookmarksFlow)
            advanceUntilIdle()

            val loc1 = LocatorData(href = "/ch1.xhtml", title = "Chapter 1", progression = 0.25, totalProgression = 0.1)
            val loc2 = LocatorData(href = "/ch1.xhtml", title = "Chapter 1", progression = 0.50, totalProgression = 0.2)

            vm.onLocatorChanged(loc1)
            advanceTimeBy(200L)
            assertTrue("Should debounce rapid locator updates", savedProgress.isEmpty())

            vm.onLocatorChanged(loc2)
            vm.flushProgressNow()
            advanceUntilIdle()
            assertEquals(1, savedProgress.size)
            assertEquals(0.2, savedProgress.last().progression, 0.001)

            vm.toggleBookmarkAtCurrentPosition()
            advanceUntilIdle()
            assertEquals(1, bookmarksFlow.value.size)

            vm.toggleBookmarkAtCurrentPosition()
            advanceUntilIdle()
            assertTrue(bookmarksFlow.value.isEmpty())

            fun section(fragment: String) =
                LocatorData(
                    href = "chapter.xhtml",
                    rawJson = """{"href":"chapter.xhtml","type":"application/xhtml+xml","locations":{"fragments":["$fragment"]}}""",
                )

            vm.onLocatorChanged(section("intro"))
            repeat(2) {
                vm.toggleBookmarkAtCurrentPosition()
                advanceUntilIdle()
            }
            val details = section("details")
            vm.onLocatorChanged(details)
            vm.toggleBookmarkAtCurrentPosition()
            advanceUntilIdle()
            assertEquals(details.toJson(), bookmarksFlow.value.single().locatorJson)
            val savedDetails = bookmarksFlow.value.single()
            vm.toggleBookmarkAtCurrentPosition()
            advanceUntilIdle()
            vm.onLocatorChanged(LocatorData(href = "chapter.xhtml#details"))
            assertEquals(savedDetails, vm.uiState.value.ghostUnbookmarked)

            val original = LocatorData(href = "line:42", position = 1200, progression = 0.4)
            vm.onLocatorChanged(original)
            vm.toggleBookmarkAtCurrentPosition()
            advanceUntilIdle()
            val saved = bookmarksFlow.value.single()
            assertEquals(original.toJson(), saved.locatorJson)
            vm.toggleBookmarkAtCurrentPosition()
            advanceUntilIdle()
            assertTrue(bookmarksFlow.value.isEmpty())
            vm.onLocatorChanged(original.copy(position = 2400))
            vm.toggleBookmarkAtCurrentPosition()
            advanceUntilIdle()
            assertEquals(saved, bookmarksFlow.value.single())
        }

    @Test
    fun respectsConfiguredIdleTimeoutForReadingStats() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val bookId = BookId("reader-vm-idle-test")
            val settingsFlow = MutableStateFlow(ReaderSettings(readingStatsIdleTimeoutMinutes = 2))
            val recordedSeconds = mutableListOf<Long>()

            val bookRepo =
                object : BookRepository {
                    private val book =
                        Book(
                            id = bookId,
                            sourceType = BookSourceType.LOCAL_SAF,
                            sourceUri = "content://books/test.epub",
                            format = BookFormat.EPUB,
                            title = "Test Book",
                        )

                    override fun observeBooks(query: LibraryQuery): Flow<List<Book>> = MutableStateFlow(listOf(book))

                    override fun observeBook(bookId: BookId): Flow<Book?> = MutableStateFlow(book)

                    override suspend fun getBook(bookId: BookId): Book? = book

                    override suspend fun upsertBookPreservingOverrides(book: Book): Boolean = false

                    override suspend fun updateMetadataOverride(
                        bookId: BookId,
                        override: BookMetadataOverride,
                    ) = Unit

                    override suspend fun markOpened(
                        bookId: BookId,
                        openedAtEpochMs: Long,
                    ) = Unit

                    override suspend fun updateDownloadState(
                        bookId: BookId,
                        state: DownloadState,
                        progress: Float,
                        localFilePath: String?,
                        fileSizeBytes: Long?,
                        checksumSha256: String?,
                    ) = Unit

                    override suspend fun markAccessRevoked(
                        bookId: BookId,
                        revoked: Boolean,
                    ) = Unit

                    override suspend fun removeFromLibrary(bookId: BookId) = Unit
                }

            val collectionRepo =
                object : CollectionRepository {
                    override fun observeCollections(): Flow<List<BookCollection>> = MutableStateFlow(emptyList())

                    override suspend fun createCollection(name: String): BookCollection = BookCollection("1", name)

                    override suspend fun renameCollection(
                        collectionId: String,
                        newName: String,
                    ) = Unit

                    override suspend fun deleteCollection(collectionId: String) = Unit

                    override suspend fun setBookCollections(
                        bookId: BookId,
                        collectionIds: Set<String>,
                    ) = Unit

                    override suspend fun toggleBookInCollection(
                        bookId: BookId,
                        collectionId: String,
                    ) = Unit
                }

            val bookmarkRepo =
                object : BookmarkRepository {
                    override fun observeBookmarks(bookId: BookId): Flow<List<Bookmark>> = MutableStateFlow(emptyList())

                    override suspend fun addBookmark(bookmark: Bookmark) = Unit

                    override suspend fun deleteBookmark(bookmarkId: String) = Unit
                }

            val progressRepo =
                object : ReadingProgressRepository {
                    override fun observeProgress(bookId: BookId): Flow<ReadingProgress?> = MutableStateFlow(null)

                    override suspend fun getProgress(bookId: BookId): ReadingProgress? = null

                    override suspend fun saveProgress(progress: ReadingProgress) = Unit
                }

            val settingsRepo =
                object : ReaderSettingsRepository {
                    override val settings: Flow<ReaderSettings> = settingsFlow

                    override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
                        settingsFlow.value = transform(settingsFlow.value)
                    }

                    override suspend fun registerCustomFont(font: CustomFont) = Unit

                    override suspend fun removeCustomFont(fontId: String) = Unit
                }

            val statsRepo =
                object : ReadingStatsRepository {
                    override suspend fun recordDelta(
                        dateEpochDay: Long,
                        bookId: BookId,
                        deltaSeconds: Long,
                        deltaChars: Long,
                        deltaLines: Long,
                        deltaChapters: Int,
                        deltaPages: Int,
                        timeOfDay: ReadingTimeOfDay,
                        updatedAtEpochMs: Long,
                    ) {
                        recordedSeconds += deltaSeconds
                    }
                }

            val vm =
                ReaderViewModel(
                    bookId = bookId,
                    bookRepository = bookRepo,
                    collectionRepository = collectionRepo,
                    bookmarkRepository = bookmarkRepo,
                    progressRepository = progressRepo,
                    settingsRepository = settingsRepo,
                    publicationSession = ReadiumPublicationSession(context),
                    customFontImporter = CustomFontImporter(context),
                    readingStatsRepository = statsRepo,
                )
            runCurrent()

            vm.setForegroundActive(true)
            runCurrent()

            val t0 = System.currentTimeMillis() + 600_000L
            vm.onReaderActivity(nowEpochMs = t0)
            // Active within the 2-minute idle threshold: should record 90 seconds.
            vm.flushReadingTimeNow(nowEpochMs = t0 + 90_000L)
            runCurrent()
            assertEquals(listOf(90L), recordedSeconds)

            // Idle beyond the 2-minute threshold without activity: should pause and not record.
            vm.flushReadingTimeNow(nowEpochMs = t0 + 215_000L)
            runCurrent()
            assertEquals(listOf(90L), recordedSeconds)

            // Resuming activity resets the tick anchor and records subsequent active reading.
            val t1 = t0 + 225_000L
            vm.onReaderActivity(nowEpochMs = t1)
            vm.flushReadingTimeNow(nowEpochMs = t1 + 45_000L)
            runCurrent()
            assertEquals(listOf(90L, 45L), recordedSeconds)

            vm.setForegroundActive(false)
            runCurrent()
        }
}
