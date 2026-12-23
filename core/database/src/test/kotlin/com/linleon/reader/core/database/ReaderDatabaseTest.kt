package com.linleon.reader.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.core.database.repository.RoomBookRepository
import com.linleon.reader.core.database.repository.RoomBookmarkRepository
import com.linleon.reader.core.database.repository.RoomCollectionRepository
import com.linleon.reader.core.database.repository.RoomReadingProgressRepository
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookIdentity
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReadingProgress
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
}
