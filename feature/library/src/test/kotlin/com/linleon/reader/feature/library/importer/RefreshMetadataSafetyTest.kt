package com.linleon.reader.feature.library.importer

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.FolderScanConfig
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
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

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

    @Test
    fun equalSizeReplacementAcrossRootsRefreshesOnce() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val file = File(context.cacheDir, "sample.md")
            file.writeText("# Title A")
            val provider = BookProvider(file)
            val authority = "com.android.externalstorage.documents"
            provider.attachInfo(
                context,
                android.content.pm
                    .ProviderInfo()
                    .apply { this.authority = authority },
            )
            ShadowContentResolver.registerProviderInternal(authority, provider)
            val repository = MutableBookRepository()

            suspend fun scan(root: String) =
                SafBookImporter(context, repository).importFolderWithConfig(
                    FolderScanConfig(DocumentsContract.buildTreeDocumentUri(authority, root).toString(), "Books"),
                )

            assertEquals(1, scan("primary:Books").importedCount)
            val first = requireNotNull(repository.current)
            assertEquals("Title A", first.title)
            repository.current = first.copy(titleOverride = "Personal", coverPath = "/cover.jpg")
            assertEquals(1, scan("primary:Books/Sub").skippedCount)
            assertEquals(1, provider.opens)
            file.writeText("# Title B")
            provider.modified += 2000
            val result = scan("primary:Books/Sub")
            assertEquals("Title B", repository.current?.title)
            assertEquals(1, result.updatedCount)
            assertEquals(first.id, repository.current?.id)
            assertEquals("Personal", repository.current?.titleOverride)
            assertEquals(1, scan("primary:Books").skippedCount)
            assertEquals(2, provider.opens)
        }

    private class BookProvider(
        val file: File,
    ) : ContentProvider() {
        var modified = 10000L
        var opens = 0

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ) = MatrixCursor(requireNotNull(projection)).apply {
            newRow().apply {
                add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, "primary:Books/Sub/sample.md")
                add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, file.name)
                add(DocumentsContract.Document.COLUMN_MIME_TYPE, "text/markdown")
                add(DocumentsContract.Document.COLUMN_SIZE, file.length())
                add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, modified)
            }
        }

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor {
            opens++
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri) = "text/markdown"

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
