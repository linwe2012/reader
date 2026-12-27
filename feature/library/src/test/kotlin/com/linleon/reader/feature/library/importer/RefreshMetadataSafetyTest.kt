package com.linleon.reader.feature.library.importer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.ScanLookupBook
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RefreshMetadataSafetyTest {
    @Test
    fun refreshRejectsChangedOrRemovedSnapshotButAllowsOverrideOnlyChange() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val repository = MutableBookRepository()
            val importer = SafBookImporter(context, repository)
            val original = book()
            repository.current = original

            repository.current = original.copy(title = "New scan result", coverPath = "/new.jpg")
            importer.persistRefreshedBookMetadata(repository, original, extracted("Stale", "/stale.jpg"))
            assertEquals("New scan result", repository.current?.title)
            assertEquals("/new.jpg", repository.current?.coverPath)

            repository.current = original.copy(titleOverride = "Personal title")
            importer.persistRefreshedBookMetadata(repository, original, extracted("Fresh", "/fresh.jpg"))
            assertEquals("Fresh", repository.current?.title)
            assertEquals("Personal title", repository.current?.titleOverride)

            repository.current = null
            importer.persistRefreshedBookMetadata(repository, original, extracted("Resurrected", "/resurrected.jpg"))
            assertFalse(repository.wasInsertedAfterRemoval)
            assertEquals(null, repository.current)
        }

    private fun book() =
        Book(
            id = BookId("refresh-book"),
            sourceType = BookSourceType.LOCAL_SAF,
            sourceUri = "content://books/refresh.epub",
            format = BookFormat.EPUB,
            title = "Original",
            fileSizeBytes = 100,
            addedAtEpochMs = 10,
        )

    private fun extracted(
        title: String,
        cover: String,
    ) = ExtractedBookMetadata(title, "Author", cover)

    private class MutableBookRepository : BookRepository {
        var current: Book? = null
        var wasInsertedAfterRemoval = false

        override fun observeBooks(query: LibraryQuery): Flow<List<Book>> = flow { emit(listOfNotNull(current)) }

        override fun observeBook(bookId: BookId): Flow<Book?> = flow { emit(current?.takeIf { it.id == bookId }) }

        override suspend fun getBook(bookId: BookId): Book? = current?.takeIf { it.id == bookId }

        override suspend fun upsertBookPreservingOverrides(book: Book): Boolean {
            val previous = current
            if (previous == null) wasInsertedAfterRemoval = true
            current =
                if (previous == null) {
                    book
                } else {
                    book.copy(
                        titleOverride = previous.titleOverride,
                        authorOverride = previous.authorOverride,
                        coverOverridePath = previous.coverOverridePath,
                    )
                }
            return previous == null
        }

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

        override suspend fun removeFromLibrary(bookId: BookId) {
            if (current?.id == bookId) current = null
        }
    }
}
