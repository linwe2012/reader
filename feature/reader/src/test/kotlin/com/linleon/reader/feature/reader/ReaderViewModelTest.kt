package com.linleon.reader.feature.reader

import android.content.Context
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
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReadingProgress
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.ReadingStatsRepository
import com.linleon.reader.model.ReadingTimeOfDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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

    @Test
    fun debouncesLocatorWritesFlushesImmediatelyAndTogglesBookmarks() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val bookId = BookId("reader-vm-test")
            val savedProgress = mutableListOf<ReadingProgress>()
            val bookmarksFlow = MutableStateFlow<List<Bookmark>>(emptyList())
            val settingsFlow = MutableStateFlow(ReaderSettings())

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
                    override fun observeBookmarks(bookId: BookId): Flow<List<Bookmark>> = bookmarksFlow

                    override suspend fun addBookmark(bookmark: Bookmark) {
                        bookmarksFlow.value = bookmarksFlow.value + bookmark
                    }

                    override suspend fun deleteBookmark(bookmarkId: String) {
                        bookmarksFlow.value = bookmarksFlow.value.filterNot { it.id == bookmarkId }
                    }
                }

            val progressRepo =
                object : ReadingProgressRepository {
                    override fun observeProgress(bookId: BookId): Flow<ReadingProgress?> = MutableStateFlow(savedProgress.lastOrNull())

                    override suspend fun getProgress(bookId: BookId): ReadingProgress? = savedProgress.lastOrNull()

                    override suspend fun saveProgress(progress: ReadingProgress) {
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
                    debounceDelayMs = 500L,
                )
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
