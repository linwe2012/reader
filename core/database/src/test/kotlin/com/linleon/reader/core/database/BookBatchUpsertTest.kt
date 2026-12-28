package com.linleon.reader.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.core.database.repository.RoomBookRepository
import com.linleon.reader.core.database.repository.RoomBookmarkRepository
import com.linleon.reader.core.database.repository.RoomCollectionRepository
import com.linleon.reader.core.database.repository.RoomReadingProgressRepository
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReadingProgress
import com.linleon.reader.model.ScanBookChange
import com.linleon.reader.model.ScanLookupBook
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BookBatchUpsertTest {
    private lateinit var database: ReaderDatabase
    private lateinit var books: RoomBookRepository
    private val bookSelects = Collections.synchronizedList(mutableListOf<String>())

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database =
            Room
                .inMemoryDatabaseBuilder(context, ReaderDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryCallback(
                    object : RoomDatabase.QueryCallback {
                        override fun onQuery(
                            sqlQuery: String,
                            bindArgs: List<Any?>,
                        ) {
                            val normalized = sqlQuery.trim().uppercase()
                            if (normalized.startsWith("SELECT") && "FROM BOOKS" in normalized) {
                                bookSelects += sqlQuery
                            }
                        }
                    },
                    Executor { it.run() },
                ).build()
        books = RoomBookRepository(database.bookDao(), database.collectionDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun book(index: Int): Book =
        Book(
            id = BookId("book-$index"),
            sourceType = BookSourceType.LOCAL_SAF,
            sourceUri = "content://books/$index.epub",
            format = BookFormat.EPUB,
            title = "Title $index",
            addedAtEpochMs = 100L,
        )

    @Test
    fun scanStagesPreserveCurrentDataAndNeverResurrectOrOverwriteChangedBooks() =
        runTest {
            val original =
                book(1).copy(
                    format = BookFormat.TXT,
                    sourceUri = "content://books/original.txt",
                    accessRevoked = true,
                    remotePath = "/original/path",
                    sourceProfileId = "profile",
                    coverPath = "/old.jpg",
                )
            val fresh = book(2)
            books.upsertBookPreservingOverrides(original)

            val collections = RoomCollectionRepository(database.collectionDao())
            val bookmarks = RoomBookmarkRepository(database.bookmarkDao())
            val progress = RoomReadingProgressRepository(database.readingProgressDao())
            val collection = collections.createCollection("Favorites")
            collections.setBookCollections(original.id, setOf(collection.id))
            val mark = LocatorData("line:1", "text/plain", position = 17, progression = 0.0001, totalProgression = 0.0001)
            val resume = mark.copy(position = 83, progression = 0.00015, totalProgression = 0.00015)
            bookmarks.addBookmark(Bookmark("mark", original.id, mark.toJson(), "Chapter", "Excerpt", 0.0001, 200L))
            progress.saveProgress(ReadingProgress(original.id, resume.toJson(), 0.00015, 300L))

            val staged = original.copy(fileSizeBytes = 123L, accessRevoked = false, sourceUri = "content://books/regranted.txt")
            assertEquals(
                1 to 1,
                books.upsertScannedBooks(
                    listOf(ScanBookChange(staged, ScanLookupBook.fromBook(original)), ScanBookChange(fresh, null)),
                ),
            )
            assertEquals(staged.sourceUri, books.getBook(original.id)?.sourceUri)
            books.updateMetadataOverride(original.id, BookMetadataOverride("My title", "My author", "/user.jpg"))
            books.markOpened(original.id, 500L)
            books.addReadingTime(original.id, 30L)
            val hydrated = staged.copy(title = "Publisher title", author = "Publisher author", coverPath = "/new.jpg")
            val freshHydrated = fresh.copy(title = "Fresh title", coverPath = "/fresh.jpg")
            assertEquals(
                0 to 2,
                books.upsertScannedBooks(
                    listOf(
                        ScanBookChange(hydrated, ScanLookupBook.fromBook(staged)),
                        ScanBookChange(freshHydrated, ScanLookupBook.fromBook(fresh)),
                    ),
                ),
            )
            val direct = hydrated.copy(localFilePath = "/Books/old.txt")
            assertEquals(0 to 1, books.upsertScannedBooks(listOf(ScanBookChange(direct, ScanLookupBook.fromBook(hydrated)))))
            assertEquals(direct.localFilePath, books.getBook(original.id)?.localFilePath)
            assertEquals(0 to 1, books.upsertScannedBooks(listOf(ScanBookChange(hydrated, ScanLookupBook.fromBook(direct)))))
            val current = books.getBook(original.id)!!
            assertEquals(null, current.localFilePath)
            assertEquals(original.id, current.id)
            assertEquals(setOf(collection.id), current.collectionIds)
            val savedMark =
                bookmarks
                    .observeBookmarks(current.id)
                    .first()
                    .single()
                    .locatorJson
            val savedResume = requireNotNull(progress.getProgress(current.id)).locatorJson
            assertEquals(mark.toJson(), savedMark)
            assertEquals(resume.toJson(), savedResume)
            assertEquals(mark, LocatorCodec.decode(savedMark)?.copy(rawJson = null))
            assertEquals(resume, LocatorCodec.decode(savedResume)?.copy(rawJson = null))
            assertEquals("My author", current.authorOverride)
            assertEquals("/original/path", current.remotePath)
            assertEquals("profile", current.sourceProfileId)
            assertEquals("My title", current.titleOverride)
            assertEquals("/user.jpg", current.coverOverridePath)
            assertEquals(500L, current.lastOpenedAtEpochMs)
            assertEquals(30L, current.totalReadingTimeSeconds)
            assertEquals("/new.jpg", current.coverPath)

            // A later metadata refresh invalidates the stale hydration snapshot.
            books.upsertBookPreservingOverrides(hydrated.copy(title = "Newer title", coverPath = "/newer.jpg"))
            assertEquals(
                0 to 0,
                books.upsertScannedBooks(listOf(ScanBookChange(hydrated, ScanLookupBook.fromBook(staged)))),
            )
            assertEquals("Newer title", books.getBook(original.id)?.title)
            assertEquals("/newer.jpg", books.getBook(original.id)?.coverPath)

            val beforeRevocation = books.getBook(original.id)!!
            books.markAccessRevoked(original.id, true)
            assertEquals(
                0 to 0,
                books.upsertScannedBooks(
                    listOf(ScanBookChange(beforeRevocation.copy(accessRevoked = false), ScanLookupBook.fromBook(beforeRevocation))),
                ),
            )
            assertTrue(books.getBook(original.id)!!.accessRevoked)

            books.removeFromLibrary(fresh.id)
            assertEquals(
                0 to 0,
                books.upsertScannedBooks(listOf(ScanBookChange(freshHydrated, ScanLookupBook.fromBook(fresh)))),
            )
            assertEquals(null, books.getBook(fresh.id))
            // An insert discovered before another importer won must not overwrite it.
            assertEquals(0 to 0, books.upsertScannedBooks(listOf(ScanBookChange(original, null))))
            assertEquals("Newer title", books.getBook(original.id)?.title)
        }

    @Test
    fun pickingMovedMediaBookClearsOldPathAndKeepsPersonalData() =
        runTest {
            val collections = RoomCollectionRepository(database.collectionDao())
            val bookmarks = RoomBookmarkRepository(database.bookmarkDao())
            val progress = RoomReadingProgressRepository(database.readingProgressDao())
            val collection = collections.createCollection("Favorites")
            for (index in 1..2) {
                val original =
                    book(index).copy(
                        sourceUri = "content://media/external/file/$index",
                        localFilePath = "/Books/old-$index.epub",
                    )
                val id = original.id
                books.upsertBookPreservingOverrides(original)
                collections.setBookCollections(id, setOf(collection.id))
                books.updateMetadataOverride(id, BookMetadataOverride("Mine", "Author", "/mine.jpg"))
                bookmarks.addBookmark(Bookmark("mark-$index", id, "mark", "Chapter", "Excerpt", 0.3, 200L))
                progress.saveProgress(ReadingProgress(id, "resume", 0.5, 300L))

                val uri = if (index == 1) "content://books/moved.epub" else original.sourceUri
                assertFalse(books.upsertBookPreservingOverrides(original.copy(sourceUri = uri, localFilePath = null)))
                val saved = requireNotNull(books.getBook(id))
                assertEquals(uri, saved.sourceUri)
                assertEquals(null, saved.localFilePath)
                assertEquals(id, saved.id)
                assertEquals(setOf(collection.id), saved.collectionIds)
                assertEquals("Mine", saved.titleOverride)
                assertEquals("Author", saved.authorOverride)
                assertEquals("/mine.jpg", saved.coverOverridePath)
                assertEquals(
                    "mark",
                    bookmarks
                        .observeBookmarks(id)
                        .first()
                        .single()
                        .locatorJson,
                )
                assertEquals("resume", progress.getProgress(id)?.locatorJson)
            }
        }

    @Test
    fun scanLookupUsesOneUnsortedProjectionWithoutCollectionJoin() =
        runTest {
            val initial = (0 until 5).map(::book)
            books.upsertBooksPreservingOverrides(initial)
            val collection = RoomCollectionRepository(database.collectionDao()).createCollection("Favorites")
            database.collectionDao().replaceCollectionsForBook(initial.first().id.value, setOf(collection.id))
            bookSelects.clear()

            val lookup = books.getScanLookupBooks().associateBy { it.id }
            val selects = synchronized(bookSelects) { bookSelects.toList() }
            assertEquals(1, selects.size)
            assertFalse(selects.single().contains("SELECT *", ignoreCase = true))
            assertFalse(selects.single().contains("ORDER BY", ignoreCase = true))
            assertFalse(selects.single().contains("JOIN", ignoreCase = true))
            assertEquals(initial.associate { it.id to ScanLookupBook.fromBook(it) }, lookup)
        }

    @Test
    fun batchReadsOnlyRequestedIdsAndPreservesLatestUserData() =
        runTest {
            val initial = (0 until 1205).map(::book)
            assertEquals(1205 to 0, books.upsertBooksPreservingOverrides(initial))
            val id = initial.first().id
            val collections = RoomCollectionRepository(database.collectionDao())
            val bookmarks = RoomBookmarkRepository(database.bookmarkDao())
            val progress = RoomReadingProgressRepository(database.readingProgressDao())
            val collection = collections.createCollection("Favorites")
            collections.setBookCollections(id, setOf(collection.id))
            books.updateMetadataOverride(id, BookMetadataOverride("My title", "My author", "/my/cover.jpg"))
            books.markOpened(id, 500L)
            books.addReadingTime(id, 60L)
            bookmarks.addBookmark(Bookmark("mark", id, "locator", "Chapter", "Excerpt", 0.5, 200L))
            progress.saveProgress(ReadingProgress(id, "locator", 0.5, 300L))

            bookSelects.clear()
            // More than SQLite's historical 999 bind limit, with unrelated rows present.
            val refreshed = initial.take(1001).map { it.copy(title = "Refreshed", addedAtEpochMs = 999L) }
            assertEquals(0 to 1001, books.upsertBooksPreservingOverrides(refreshed))
            val selects = synchronized(bookSelects) { bookSelects.toList() }
            assertEquals(2, selects.size)
            assertTrue(selects.all { it.contains("WHERE id IN", ignoreCase = true) })

            val loaded = books.getBook(id)!!
            assertEquals("Refreshed", loaded.title)
            assertEquals("My title", loaded.titleOverride)
            assertEquals("My author", loaded.authorOverride)
            assertEquals("/my/cover.jpg", loaded.coverOverridePath)
            assertEquals(100L, loaded.addedAtEpochMs)
            assertEquals(500L, loaded.lastOpenedAtEpochMs)
            assertEquals(60L, loaded.totalReadingTimeSeconds)
            assertEquals(setOf(collection.id), loaded.collectionIds)
            assertEquals(1, bookmarks.observeBookmarks(id).first().size)
            assertEquals("locator", progress.getProgress(id)?.locatorJson)
            assertEquals("Title 1204", books.getBook(initial.last().id)?.title)

            // A stale scan snapshot must not resurrect an explicitly cleared override.
            books.updateMetadataOverride(id, BookMetadataOverride())
            assertFalse(books.upsertBookPreservingOverrides(initial.first().copy(titleOverride = "My title")))
            assertEquals(null, books.getBook(id)?.titleOverride)
        }
}
