package com.linleon.reader.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.core.database.repository.RoomBookRepository
import com.linleon.reader.core.database.repository.RoomBookmarkRepository
import com.linleon.reader.core.database.repository.RoomCollectionRepository
import com.linleon.reader.core.database.repository.RoomFolderScanRepository
import com.linleon.reader.core.database.repository.RoomReadingProgressRepository
import com.linleon.reader.core.database.repository.RoomTextStructureRepository
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookIdentity
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.HeadingDetectionMode
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReadingProgress
import com.linleon.reader.model.TextBookAnalyzer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReaderDatabaseTest {
    private lateinit var database: ReaderDatabase
    private lateinit var bookRepository: RoomBookRepository
    private lateinit var collectionRepository: RoomCollectionRepository
    private lateinit var bookmarkRepository: RoomBookmarkRepository
    private lateinit var progressRepository: RoomReadingProgressRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database =
            Room
                .inMemoryDatabaseBuilder(context, ReaderDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        bookRepository = RoomBookRepository(database.bookDao(), database.collectionDao())
        collectionRepository = RoomCollectionRepository(database.collectionDao())
        bookmarkRepository = RoomBookmarkRepository(database.bookmarkDao())
        progressRepository = RoomReadingProgressRepository(database.readingProgressDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun headingUndoRestoresFirstMarkdownDefault() =
        runTest {
            val uri = "content://books/rules.md"
            val id = BookIdentity.generateId(BookSourceType.LOCAL_SAF, uri)
            bookRepository.upsertBookPreservingOverrides(
                Book(id, BookSourceType.LOCAL_SAF, uri, format = BookFormat.MARKDOWN, title = "Rules"),
            )
            val rules = RoomTextStructureRepository(database.bookHeadingConfigDao())
            val initial =
                HeadingRuleConfig(
                    id,
                    detectChaptersEnabled = false,
                    preset = HeadingPreset.OFF,
                    detectionMode = HeadingDetectionMode.OFF,
                )
            rules.saveRuleConfig(HeadingRuleConfig(id), initialConfig = initial)
            assertNotNull(rules.getRuleConfig(id)?.previousConfigJson)
            val reopened = RoomTextStructureRepository(database.bookHeadingConfigDao())
            assertEquals(initial, reopened.undoLastRuleConfig(id)?.copy(updatedAtEpochMs = 0L))
            assertNull(reopened.undoLastRuleConfig(id))
        }

    @Test
    fun headingUndoRestoresLiteralWhitespaceAndLegacyPatterns() =
        runTest {
            val uri = "content://books/rules.txt"
            val id = BookIdentity.generateId(BookSourceType.LOCAL_SAF, uri)
            bookRepository.upsertBookPreservingOverrides(
                Book(
                    id = id,
                    sourceType = BookSourceType.LOCAL_SAF,
                    sourceUri = uri,
                    format = BookFormat.TXT,
                    title = "Rules",
                    addedAtEpochMs = 100L,
                ),
            )
            val rules = RoomTextStructureRepository(database.bookHeadingConfigDao())
            val legacy = "true\tfalse\tCUSTOM\t^Sec\\t\\d+$\tfalse\t2\t3"
            rules.saveRuleConfig(HeadingRuleConfig(id, previousConfigJson = legacy))
            assertEquals("^Sec\\t\\d+$", rules.undoLastRuleConfig(id)?.customRegex)
            val original = HeadingRuleConfig(id, preset = HeadingPreset.CUSTOM, customRegex = "^Sec\t\\d+$|^A\nB$")
            rules.saveRuleConfig(original)
            rules.saveRuleConfig(HeadingRuleConfig(id), initialConfig = HeadingRuleConfig(id))
            val restored = requireNotNull(rules.undoLastRuleConfig(id))
            val preview = TextBookAnalyzer.preview("Sec\t1\nSec 2", BookFormat.TXT, "rules.txt", restored)
            assertEquals(listOf("Sec\t1"), preview.headings.map { it.text })
            assertEquals(original.customRegex, rules.getRuleConfig(id)?.customRegex)
            assertNull(rules.undoLastRuleConfig(id))
        }

    @Test
    fun finishingScanCannotRestoreRemovedOrReenableDisabledFolder() =
        runTest {
            val folders = RoomFolderScanRepository(database.folderScanConfigDao())
            val config = FolderScanConfig(treeUri = "content://test/folder", displayName = "Books")
            folders.saveConfig(config)
            folders.setEnabled(config.treeUri, false)
            folders.markScanned(config.treeUri, 100L)
            val disabled = folders.getConfig(config.treeUri)!!
            assertFalse(disabled.isEnabled)
            assertNull(disabled.lastScannedAtEpochMs)
            folders.setEnabled(config.treeUri, true)
            folders.markScanned(config.treeUri, 200L)
            folders.markScanned(config.treeUri, 100L)
            assertEquals(200L, folders.getConfig(config.treeUri)?.lastScannedAtEpochMs)
            folders.deleteConfig(config.treeUri)
            folders.markScanned(config.treeUri, 300L)
            folders.setEnabled(config.treeUri, true)
            assertNull(folders.getConfig(config.treeUri))
        }

    @Test
    fun reimportPreservesUserOverridesAndDeduplicates() =
        runTest {
            val id = BookIdentity.generateId(BookSourceType.LOCAL_SAF, "content://books/dune.epub")
            val initial =
                Book(
                    id = id,
                    sourceType = BookSourceType.LOCAL_SAF,
                    sourceUri = "content://books/dune.epub",
                    format = BookFormat.EPUB,
                    title = "Dune",
                    author = "Frank Herbert",
                    addedAtEpochMs = 1000L,
                )
            assertTrue(bookRepository.upsertBookPreservingOverrides(initial))
            bookRepository.updateMetadataOverride(
                id,
                BookMetadataOverride(title = "Dune (Annotated)", author = "F. Herbert"),
            )

            val reimported = initial.copy(title = "Dune Refreshed", addedAtEpochMs = 2000L)
            assertFalse(bookRepository.upsertBookPreservingOverrides(reimported))

            val loaded = bookRepository.getBook(id)
            assertNotNull(loaded)
            assertEquals("Dune (Annotated)", loaded!!.effectiveTitle)
            assertEquals("F. Herbert", loaded.effectiveAuthor)
            assertEquals(1000L, loaded.addedAtEpochMs)
        }

    @Test
    fun manyToManyCollectionsAndSortingWork() =
        runTest {
            val sciFi = collectionRepository.createCollection("Sci-Fi")
            val favorites = collectionRepository.createCollection("Favorites")

            val bookA =
                Book(
                    id = BookIdentity.generateId(BookSourceType.LOCAL_SAF, "content://books/a.epub"),
                    sourceType = BookSourceType.LOCAL_SAF,
                    sourceUri = "content://books/a.epub",
                    format = BookFormat.EPUB,
                    title = "Alpha",
                    author = "Zeta",
                    addedAtEpochMs = 100L,
                    lastOpenedAtEpochMs = 200L,
                )
            val bookB =
                Book(
                    id = BookIdentity.generateId(BookSourceType.LOCAL_SAF, "content://books/b.pdf"),
                    sourceType = BookSourceType.LOCAL_SAF,
                    sourceUri = "content://books/b.pdf",
                    format = BookFormat.PDF,
                    title = "Beta",
                    author = "Adams",
                    addedAtEpochMs = 300L,
                    lastOpenedAtEpochMs = 500L,
                )
            bookRepository.upsertBookPreservingOverrides(bookA)
            bookRepository.upsertBookPreservingOverrides(bookB)
            collectionRepository.setBookCollections(bookA.id, setOf(sciFi.id, favorites.id))
            collectionRepository.toggleBookInCollection(bookB.id, favorites.id)

            val inSciFi = bookRepository.observeBooks(LibraryQuery(selectedCollectionId = sciFi.id)).first()
            assertEquals(listOf(bookA.id), inSciFi.map { it.id })

            val byLastOpened = bookRepository.observeBooks(LibraryQuery(sortOrder = LibrarySortOrder.LAST_OPENED)).first()
            assertEquals(listOf(bookB.id, bookA.id), byLastOpened.map { it.id })

            val byAuthor = bookRepository.observeBooks(LibraryQuery(sortOrder = LibrarySortOrder.AUTHOR_ASC)).first()
            assertEquals(listOf(bookB.id, bookA.id), byAuthor.map { it.id })

            val collections = collectionRepository.observeCollections().first()
            assertEquals(2, collections.first { it.id == favorites.id }.bookCount)
        }

    @Test
    fun bookmarksAndProgressPersistAndCascadeOnRemove() =
        runTest {
            val id = BookIdentity.generateId(BookSourceType.LOCAL_SAF, "content://books/c.epub")
            bookRepository.upsertBookPreservingOverrides(
                Book(
                    id = id,
                    sourceType = BookSourceType.LOCAL_SAF,
                    sourceUri = "content://books/c.epub",
                    format = BookFormat.EPUB,
                    title = "Gamma",
                    addedAtEpochMs = 10L,
                ),
            )
            val locatorJson = LocatorCodec.encode(LocatorData(href = "/ch2.xhtml", progression = 0.5))
            progressRepository.saveProgress(
                ReadingProgress(bookId = id, locatorJson = locatorJson, progression = 0.5, updatedAtEpochMs = 50L),
            )
            bookmarkRepository.addBookmark(
                Bookmark(
                    id = "bm-1",
                    bookId = id,
                    locatorJson = locatorJson,
                    chapterTitle = "Chapter 2",
                    excerpt = "Notable quote",
                    progression = 0.5,
                    createdAtEpochMs = 60L,
                ),
            )

            assertEquals(locatorJson, progressRepository.getProgress(id)?.locatorJson)
            assertEquals(1, bookmarkRepository.observeBookmarks(id).first().size)

            bookRepository.removeFromLibrary(id)
            assertNull(progressRepository.getProgress(id))
            assertTrue(bookmarkRepository.observeBookmarks(id).first().isEmpty())
        }

    @Test
    fun rescanUpsertPreservesCollectionsBookmarksAndProgress() =
        runTest {
            val collection = collectionRepository.createCollection("Favorites")
            val id = BookIdentity.generateId(BookSourceType.LOCAL_SAF, "content://books/rescan.epub")
            val initial =
                Book(
                    id = id,
                    sourceType = BookSourceType.LOCAL_SAF,
                    sourceUri = "content://books/rescan.epub",
                    format = BookFormat.EPUB,
                    title = "Initial Title",
                    author = "Author A",
                    addedAtEpochMs = 100L,
                )
            assertTrue(bookRepository.upsertBookPreservingOverrides(initial))
            collectionRepository.setBookCollections(id, setOf(collection.id))
            val locatorJson = LocatorCodec.encode(LocatorData(href = "/ch1.xhtml", progression = 0.25))
            progressRepository.saveProgress(
                ReadingProgress(bookId = id, locatorJson = locatorJson, progression = 0.25, updatedAtEpochMs = 200L),
            )
            bookmarkRepository.addBookmark(
                Bookmark(
                    id = "bm-keep",
                    bookId = id,
                    locatorJson = locatorJson,
                    chapterTitle = "Chapter 1",
                    excerpt = "Keep me",
                    progression = 0.25,
                    createdAtEpochMs = 210L,
                ),
            )

            // Single upsert (metadata refresh / hydration) must not CASCADE-delete child tables.
            assertFalse(
                bookRepository.upsertBookPreservingOverrides(
                    initial.copy(title = "Hydrated Title", coverPath = "/tmp/cover.jpg"),
                ),
            )
            // Batch upsert (full-device rescan) must also preserve all child rows.
            val (imported, updated) =
                bookRepository.upsertBooksPreservingOverrides(
                    listOf(initial.copy(title = "Rescanned Title", localFilePath = "/storage/emulated/0/Books/rescan.epub")),
                )
            assertEquals(0, imported)
            assertEquals(1, updated)

            val loaded = bookRepository.getBook(id)
            assertNotNull(loaded)
            assertEquals(setOf(collection.id), loaded!!.collectionIds)
            assertEquals(locatorJson, progressRepository.getProgress(id)?.locatorJson)
            assertEquals(1, bookmarkRepository.observeBookmarks(id).first().size)
        }
}
