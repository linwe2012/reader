package com.linleon.reader.feature.library.importer

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.feature.library.coversSelectedFolders
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.FolderScanEvaluator
import com.linleon.reader.model.ImportResult
import com.linleon.reader.model.LibraryQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RefreshMetadataSafetyTest {
    @Test
    fun selectedTreeSqlMatchesRelativeTraversalRules() {
        SQLiteDatabase.create(null).use { db ->
            db.execSQL("CREATE TABLE files (name TEXT, size INTEGER, directory TEXT)")
            val folders = listOf("", "cache/", "Logs/", ".hidden/", "Skip/", "Nested/")
            for (root in listOf("Books", ".archive/Books")) {
                val tree = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:$root")
                val config = FolderScanConfig(tree.toString(), "Books", excludedPaths = setOf("Skip"))
                for (folder in folders) {
                    db.execSQL("INSERT INTO files VALUES ('a.md', 123, ?)", arrayOf("$root/$folder"))
                }
                val spec = requireNotNull(MediaStoreQueryBuilder.buildSelection(config, root, "name", "size", "directory"))
                val actual = mutableSetOf<String>()
                db.rawQuery("SELECT directory FROM files WHERE ${spec.selection}", spec.selectionArgs).use { cursor ->
                    while (cursor.moveToNext()) {
                        val path = requireNotNull(MediaStoreQueryBuilder.relativeBookPath(cursor.getString(0), "a.md", root))
                        if (FolderScanEvaluator.evaluateFile(config, path, "a.md", null, 123).included) actual += path
                    }
                }
                val expected =
                    folders.map { "${it}a.md" }.filter { FolderScanEvaluator.evaluateFile(config, it, "a.md", null, 123).included }
                assertEquals(root, expected.toSet(), actual)

                val device = config.copy(treeUri = "mediastore://external", excludedPaths = emptySet())
                val query = requireNotNull(MediaStoreQueryBuilder.buildSelection(device, null, "name", "size", "directory"))
                val visible = mutableSetOf<String>()
                db.rawQuery("SELECT directory FROM files WHERE ${query.selection}", query.selectionArgs).use { cursor ->
                    while (cursor.moveToNext()) visible += cursor.getString(0) + "a.md"
                }
                val result = ImportResult(importedCount = visible.size)
                if (!result.coversSelectedFolders(device)) visible += actual.map { "$root/$it" }
                assertEquals(emptySet<String>(), expected.map { "$root/$it" }.toSet() - visible)
            }
        }
    }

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

    @Implements(android.os.Environment::class)
    class FolderEnvironment {
        companion object {
            @Implementation
            @JvmStatic
            fun isExternalStorageManager() = allFiles

            var allFiles = false

            @Implementation
            @JvmStatic
            fun getExternalStorageDirectory() = File("/storage/emulated/0")
        }
    }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun equalSizeReplacementAcrossRootsRefreshesOnce() =
        runTest {
            val fixture = ScanFixture()
            val provider = fixture.provider
            val repository = fixture.repository
            val file = fixture.file

            suspend fun scan(root: String) = fixture.scan(root)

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

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun deniedReadPreservesPublisherTitleAndRetries() =
        runTest {
            val fixture = ScanFixture()
            fixture.scan()
            fixture.file.writeText("# Title B")
            fixture.provider.modified += 2000
            fixture.provider.failure = SecurityException()
            assertTrue(fixture.scan().errors.isNotEmpty())
            assertEquals("Title A", fixture.repository.current?.title)
            fixture.provider.failure = null
            fixture.scan()
            assertEquals("Title B", fixture.repository.current?.title)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun cancelledInitialHydrationRetriesEvenWithNoTimestamp() =
        runTest {
            val fixture = ScanFixture()
            fixture.provider.modified = 0L
            fixture.provider.failure = CancellationException()
            val failure = runCatching { fixture.scan() }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            fixture.provider.failure = null
            fixture.scan()
            assertEquals("Title A", fixture.repository.current?.title)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun overlappingTreesShareOneProviderDocument() =
        runTest {
            val fixture = ScanFixture("test.documents")
            fixture.scan("root")
            val original = requireNotNull(fixture.repository.current)
            val result = fixture.scan("subfolder")
            assertEquals(original.id, fixture.repository.current?.id)
            assertEquals(1, result.skippedCount)
            assertEquals(1, fixture.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun revokedTreeRecoversOnlyWithReadableReplacement() =
        runTest {
            val fixture = ScanFixture("test.documents")
            fixture.scan("root")
            val original = requireNotNull(fixture.repository.current)
            val revoked = original.copy(accessRevoked = true, titleOverride = "Personal")
            fixture.repository.current = revoked
            fixture.provider.failure = SecurityException()
            assertTrue(fixture.scan("subfolder").errors.isNotEmpty())
            assertEquals(revoked, fixture.repository.current)
            fixture.provider.failure = null
            fixture.provider.deniedUri = original.sourceUri
            fixture.scan("subfolder")
            val restored = requireNotNull(fixture.repository.current)
            assertEquals(original.id, restored.id)
            assertEquals("Personal", restored.titleOverride)
            assertTrue(!restored.accessRevoked)
            assertEquals("subfolder", DocumentsContract.getTreeDocumentId(Uri.parse(restored.sourceUri)))
            assertTrue(fixture.refresh(original.id))
            val opens = fixture.provider.opens
            assertEquals(1, fixture.scan("subfolder").skippedCount)
            assertEquals(opens, fixture.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun identicalDocumentIdsFromDifferentProvidersStaySeparate() =
        runTest {
            val first = ScanFixture("first.documents")
            first.scan()
            val second = ScanFixture("second.documents")
            second.repository.current = first.repository.current
            second.scan()
            assertTrue(first.repository.current?.id != second.repository.current?.id)
            assertEquals(1, second.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun pickerDocumentMatchesFolderScan() =
        runTest {
            val fixture = ScanFixture()
            val original =
                book().copy(
                    sourceUri =
                        DocumentsContract
                            .buildDocumentUri("com.android.externalstorage.documents", "primary:Books/Sub/sample.md")
                            .toString(),
                )
            fixture.repository.current = original
            fixture.scan()
            assertEquals(original.id, fixture.repository.current?.id)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun mediaScanPreservesPreciseFolderTimestamp() =
        runTest {
            val fixture = ScanFixture()
            fixture.provider.modified = 10123L
            fixture.scan()
            val first = requireNotNull(fixture.repository.current)
            val media = ScanFixture("media")
            media.repository.current = first
            media.provider.modified = fixture.provider.modified
            val result = media.scanMedia()
            assertTrue(result.errors.isEmpty())
            assertEquals(1, result.skippedCount)
            assertEquals(0, media.provider.opens)
            fixture.repository.current = media.repository.current
            fixture.scan()
            assertEquals(1, fixture.provider.opens)
            fixture.file.writeText("# Title B")
            fixture.provider.modified = 10000L
            fixture.scan()
            assertEquals("Title B", fixture.repository.current?.title)
            assertEquals(first.id, fixture.repository.current?.id)
            assertEquals(2, fixture.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun pickingPreviouslyScannedDocumentKeepsIdentity() =
        runTest {
            val fixture = ScanFixture()
            fixture.scan()
            val original = requireNotNull(fixture.repository.current)
            fixture.repository.current = original.copy(titleOverride = "Personal")
            fixture.file.writeText("# Title B")
            fixture.pick()
            val updated = requireNotNull(fixture.repository.current)
            assertEquals(original.id, updated.id)
            assertEquals("Personal", updated.titleOverride)
            assertEquals("Title B", updated.title)
            assertEquals(original.addedAtEpochMs, updated.addedAtEpochMs)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun deniedTxtPickerDoesNotPublishUnreadableBook() =
        runTest {
            val fixture = ScanFixture(fileName = "sample.txt")
            fixture.provider.failure = SecurityException()
            val denied = runCatching { fixture.pick() }
            assertTrue(denied.exceptionOrNull() is SecurityException)
            assertEquals(null, fixture.repository.current)
            fixture.provider.failure = null
            assertEquals(1, fixture.pick().importedCount)
            assertEquals("sample", fixture.repository.current?.title)
            assertEquals(2, fixture.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun pickerReplacementDoesNotReuseOldScanTimestamp() =
        runTest {
            val fixture = ScanFixture()
            fixture.scan()
            val original = requireNotNull(fixture.repository.current)
            fixture.file.writeText("# Title B")
            fixture.provider.modified += 2000
            fixture.pick()
            assertEquals("Title B", fixture.repository.current?.title)
            assertEquals(1, fixture.scan().skippedCount)
            fixture.file.writeText("# Title A")
            fixture.provider.modified -= 2000
            fixture.scan()
            assertEquals("Title A", fixture.repository.current?.title)
            assertEquals(original.id, fixture.repository.current?.id)
            assertEquals(1, fixture.scan().skippedCount)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun pickerSupportsSizeOnlyProvider() =
        runTest {
            val fixture = ScanFixture()
            fixture.provider.sizeOnly = true
            assertEquals(1, fixture.pick().importedCount)
            assertEquals(fixture.file.length(), fixture.repository.current?.fileSizeBytes)
            assertEquals("Title A", fixture.repository.current?.title)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun folderRetriesOnlyUnsupportedTimestampProjection() =
        runTest {
            val fixture = ScanFixture()
            fixture.provider.sizeOnly = true
            assertEquals(1, fixture.scan().importedCount)
            assertEquals("Title A", fixture.repository.current?.title)
            assertEquals(1, fixture.scan().skippedCount)
            assertEquals(1, fixture.provider.opens)
            fixture.provider.denyListing = true
            assertTrue(fixture.scan().errors.isNotEmpty())
            assertEquals(5, fixture.provider.listings)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun previewDistinguishesDeniedAndEmptyListings() =
        runTest {
            val fixture = ScanFixture()
            fixture.provider.emptyListing = true
            assertTrue(fixture.preview().candidates.isEmpty())
            fixture.provider.denyListing = true
            assertTrue(runCatching { fixture.preview() }.isFailure)
            assertEquals(2, fixture.provider.listings)
            assertEquals(0, fixture.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun missingDocumentIdentityFailsPreviewAndScan() =
        runTest {
            val fixture = ScanFixture()
            val required = listOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            for (column in required) {
                fixture.provider.omittedColumn = column
                assertTrue(fixture.scan().errors.isNotEmpty())
                assertTrue(runCatching { fixture.preview() }.isFailure)
            }
            assertEquals(0, fixture.provider.opens)
            fixture.provider.omittedColumn = null
            fixture.provider.emptyListing = true
            assertTrue(fixture.scan().errors.isEmpty())
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun malformedRowsReportPartialScanWithoutDroppingValidSiblings() =
        runTest {
            val fixture = ScanFixture()
            fixture.provider.malformedRows = true
            val result = fixture.scan()
            assertEquals(1, result.importedCount)
            assertEquals("Title A", fixture.repository.current?.title)
            assertEquals(1, result.errors.size)
            assertTrue(runCatching { fixture.preview() }.isFailure)
            fixture.provider.malformedRows = false
            val retry = fixture.scan()
            assertTrue(retry.errors.isEmpty())
            assertEquals(1, retry.skippedCount)
            assertEquals(1, fixture.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun mediaRequiresIdentityColumnsEvenForEmptyResults() =
        runTest {
            val fixture = ScanFixture("media")
            fixture.provider.emptyListing = true
            for (column in listOf("_id", "_display_name")) {
                fixture.provider.omittedColumn = column
                assertEquals(1, fixture.scanMedia().errors.size)
            }
            fixture.provider.omittedColumn = null
            assertTrue(fixture.scanMedia().errors.isEmpty())
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun mediaRejectsIncompleteFolderBeforeWritesButKeepsValidDeviceResults() =
        runTest {
            val fixture = ScanFixture("media")
            fixture.provider.malformedRows = true
            val folder = fixture.scanMedia(requireComplete = true)
            assertEquals(1, folder.errors.size)
            assertEquals(0, fixture.provider.opens)
            assertEquals(null, fixture.repository.current)
            val device = fixture.scanMedia()
            assertEquals(1, device.errors.size)
            assertEquals(1, device.importedCount)
            assertEquals(1, fixture.provider.opens)
            assertEquals("Title A", fixture.repository.current?.title)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun incompleteMediaListingFallsBackToSelectedTreeOnce() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            media.provider.malformedRows = true
            FolderEnvironment.allFiles = true
            val result =
                try {
                    tree.scan()
                } finally {
                    FolderEnvironment.allFiles = false
                }
            assertTrue(result.errors.isEmpty())
            assertEquals(1, result.importedCount)
            assertEquals(1, media.provider.mediaQueries)
            assertEquals(0, media.provider.opens)
            assertEquals(1, tree.provider.listings)
            assertEquals(1, tree.provider.opens)
            assertEquals("Title A", tree.repository.current?.title)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun missingMediaPathFallsBackBeforeImportingEitherSibling() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            media.provider.secondBook = true
            tree.provider.secondBook = true
            FolderEnvironment.allFiles = true
            val result =
                try {
                    tree.scan()
                } finally {
                    FolderEnvironment.allFiles = false
                }
            assertTrue(result.errors.isEmpty())
            assertEquals(2, result.importedCount)
            assertEquals(1, media.provider.mediaQueries)
            assertEquals(0, media.provider.opens)
            assertEquals(1, tree.provider.listings)
            assertEquals(2, tree.provider.opens)
            assertEquals(2, tree.repository.books.size)
            assertTrue(
                tree.repository.books.values
                    .all { it.title == "Title A" },
            )
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun downloadsReportsMissingPathWhileDeviceKeepsBothBooks() =
        runTest {
            val media = ScanFixture("media")
            media.provider.mediaRoot = "Download"
            media.provider.secondBook = true
            val downloads = media.scanMedia(downloadsOnly = true)
            assertEquals(1, downloads.errors.size)
            assertEquals(1, downloads.importedCount)
            val first =
                media.repository.books.keys
                    .single()
            val device = media.scanMedia()
            assertTrue(device.errors.isEmpty())
            assertEquals(1, device.skippedCount)
            assertEquals(1, device.importedCount)
            assertEquals(2, media.repository.books.size)
            assertTrue(first in media.repository.books)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun selectedPrimaryFolderExcludesSameDirectoryOnOtherVolumes() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            media.provider.secondaryVolume = true
            FolderEnvironment.allFiles = true
            val result =
                try {
                    tree.scan()
                } finally {
                    FolderEnvironment.allFiles = false
                }
            assertTrue(result.errors.isEmpty())
            assertEquals(1, result.importedCount)
            assertEquals(0, tree.provider.listings)
            assertEquals(1, media.provider.opens)
            val selectedId =
                tree.repository.books.keys
                    .single()
            assertEquals(1, tree.scanMedia().importedCount)
            assertEquals(2, media.provider.opens)
            assertEquals(2, tree.repository.books.size)
            assertTrue(selectedId in tree.repository.books)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun unchangedDeviceAndOverlappingTreesLoadOneLibraryIndex() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            assertEquals(1, tree.scan().importedCount)
            val id =
                tree.repository.books.keys
                    .single()
            tree.repository.lookupCount = 0
            val session = tree.importer.forDeltaScan()
            assertEquals(1, tree.scanMedia(importer = session).skippedCount)
            assertEquals(1, tree.scan(importer = session).skippedCount)
            assertEquals(1, tree.scan("primary:Books/Sub", session).skippedCount)
            assertEquals(
                id,
                tree.repository.books.keys
                    .single(),
            )
            assertEquals(1, media.provider.opens + tree.provider.opens)
            assertEquals(1, tree.repository.lookupCount)

            tree.file.writeText("# Title B")
            tree.provider.modified++
            assertEquals(1, tree.scan(importer = session).updatedCount)
            assertEquals(1, tree.scan("primary:Books/Sub", session).skippedCount)
            assertEquals(
                "Title B",
                tree.repository.books
                    .getValue(id)
                    .title,
            )
            assertEquals(2, tree.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun mediaFirstMatchesTreeWithoutPublishingUnreadablePath() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            assertEquals(1, tree.scanMedia().importedCount)
            val original =
                tree.repository.books.values
                    .single()
            assertEquals(null, original.localFilePath)
            val result = tree.scan(importer = tree.importer.forDeltaScan())
            assertEquals(1, tree.repository.books.size)
            assertEquals(
                original,
                tree.repository.books.values
                    .single(),
            )
            assertEquals(1, result.skippedCount)
            assertEquals(1, media.provider.opens)
            assertEquals(0, tree.provider.opens)
            assertEquals(1, tree.pick().updatedCount)
            assertEquals(
                original.id,
                tree.repository.books.keys
                    .single(),
            )
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun movedMediaRowReleasesOldTreePath() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            assertEquals(1, tree.scanMedia().importedCount)
            val session = tree.importer.forDeltaScan()
            media.provider.mediaRoot = "Elsewhere"
            assertEquals(1, tree.scanMedia(importer = session).skippedCount)
            assertEquals(1, tree.scan(importer = session).importedCount)
            assertEquals(2, tree.repository.books.size)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun replacementBeforeMediaRescanKeepsMovedBookSeparate() =
        runTest {
            for (picker in listOf(false, true)) {
                val tree = ScanFixture()
                val media = ScanFixture("media")
                assertEquals(1, tree.scanMedia().importedCount)
                val original = tree.repository.current!!.copy(titleOverride = "My original")
                tree.repository.current = original
                media.provider.mediaRoot = "Elsewhere"
                tree.file.writeText("# Title B")
                val result = if (picker) tree.pick() else tree.scan()
                assertEquals(1, result.importedCount)
                assertEquals(original, tree.repository.books[original.id])
                val replacement =
                    tree.repository.books.values
                        .single { it.id != original.id }
                assertEquals("Title B", replacement.title)
                assertEquals(null, replacement.titleOverride)
                assertEquals(2, media.provider.mediaQueries)
            }
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun movedMediaRowDropsObsoleteDirectPath() =
        runTest {
            for (changed in listOf(false, true)) {
                val media = ScanFixture("media")
                media.scanMedia()
                val original = media.repository.current!!
                media.repository.current = original.copy(localFilePath = "/storage/emulated/0/Books/Sub/sample.md")
                media.provider.mediaRoot = "Elsewhere"
                if (changed) media.provider.modified += 1000L
                media.scanMedia()
                val moved =
                    media.repository.books.values
                        .single()
                assertEquals(original.id, moved.id)
                assertEquals(original.sourceUri, moved.sourceUri)
                assertEquals(null, moved.localFilePath)
                assertEquals(1, media.scanMedia().skippedCount)
                assertEquals(if (changed) 2 else 1, media.provider.opens)
            }
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun movedMediaGrantRetainsOriginalTreeIdentity() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            tree.scan()
            val original = tree.repository.current!!.copy(accessRevoked = true, titleOverride = "Personal")
            tree.repository.current = original
            tree.scanMedia()
            val restored =
                tree.repository.books.values
                    .single()
            assertEquals("content://media/external/file/42", restored.sourceUri)
            assertTrue(!restored.accessRevoked)
            val opens = media.provider.opens
            media.provider.mediaRoot = "Elsewhere"
            tree.scanMedia()
            assertEquals(1, tree.repository.books.size)
            val moved =
                tree.repository.books.values
                    .single()
            assertEquals(original.id, moved.id)
            assertEquals("Personal", moved.titleOverride)
            assertEquals(1, tree.scanMedia().skippedCount)
            assertEquals(opens, media.provider.opens)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun replacementAtOriginalGrantKeepsMovedBookSeparate() =
        runTest {
            for (path in listOf(null, "/storage/emulated/0/Books/Sub/sample.md")) {
                for (picker in listOf(false, true)) {
                    for (rescan in listOf(false, true)) {
                        val tree = ScanFixture()
                        val media = ScanFixture("media")
                        if (picker) tree.pick() else tree.scan()
                        tree.repository.current = tree.repository.current!!.copy(accessRevoked = true, titleOverride = "Personal")
                        tree.scanMedia()
                        val restored =
                            tree.repository.books.values
                                .single()
                                .copy(localFilePath = path)
                        tree.repository.current = restored
                        assertEquals("content://media/external/file/42", restored.sourceUri)
                        assertEquals(1, tree.scan().skippedCount)
                        media.provider.mediaRoot = "Elsewhere"
                        if (rescan) tree.scanMedia()
                        tree.file.writeText("# Title B")
                        val result = if (picker) tree.pick() else tree.scan()
                        assertEquals(1, result.importedCount)
                        assertEquals(restored.copy(localFilePath = null), tree.repository.books[restored.id])
                        val replacement =
                            tree.repository.books.values
                                .single { it.id != restored.id }
                        assertEquals("Title B", replacement.title)
                        assertEquals(null, replacement.titleOverride)
                        assertEquals("picker=$picker rescan=$rescan", 1, tree.scan().skippedCount)
                        assertEquals(2, tree.repository.books.size)
                    }
                }
            }
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun deviceScanKeepsMovedRowSeparateFromReplacementInEitherOrder() =
        runTest {
            for (changed in listOf(false, true)) {
                for (first in listOf(false, true)) {
                    val media = ScanFixture("media")
                    assertEquals(1, media.scanMedia().importedCount)
                    val original = media.repository.current!!.copy(titleOverride = "My original")
                    media.repository.current =
                        if (changed) original.copy(localFilePath = "/storage/emulated/0/Books/Sub/sample.md") else original
                    media.provider.mediaRoot = "Elsewhere"
                    media.provider.replacementFirst = first
                    media.provider.replacementFile = File(media.file.parentFile, "replacement.md").apply { writeText("# Title B") }
                    if (changed) {
                        media.file.writeText("# Title C")
                        media.provider.modified += 1000L
                    }
                    assertEquals(1, media.scanMedia().importedCount)
                    assertEquals(if (changed) original.copy(title = "Title C") else original, media.repository.books[original.id])
                    val replacement =
                        media.repository.books.values
                            .single { it.id != original.id }
                    assertEquals("content://media/external/file/46", replacement.sourceUri)
                    assertEquals("Title B", replacement.title)
                    assertEquals(null, replacement.titleOverride)
                    assertEquals(2, media.scanMedia().skippedCount)
                    assertEquals(if (changed) 3 else 2, media.provider.opens)
                }
            }
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun treeScanMatchesMovedOriginalAndImportsOnlyReplacement() =
        runTest {
            for (path in listOf(null, "/storage/emulated/0/Books/Sub/sample.md")) {
                val tree = ScanFixture()
                val media = ScanFixture("media")
                tree.scanMedia()
                val original = tree.repository.current!!.copy(titleOverride = "Personal")
                tree.repository.current = original.copy(localFilePath = path)
                media.provider.mediaRoot = "Books/Moved"
                tree.provider.includeMoved = true
                tree.provider.replacementFile = File(tree.file.parentFile, "replacement.md").apply { writeText("# Title B") }
                assertEquals(1, tree.scan().importedCount)
                assertEquals(original, tree.repository.books[original.id])
                assertEquals(
                    "Title B",
                    tree.repository.books.values
                        .single { it.id != original.id }
                        .title,
                )
                assertEquals(2, tree.scan().skippedCount)
                assertEquals(1, tree.provider.opens)
            }
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun oldPickerUriCannotOverwriteMovedDocument() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            tree.pick()
            val original = tree.repository.current!!
            tree.repository.current = original.copy(accessRevoked = true, titleOverride = "Personal")
            tree.scanMedia()
            assertEquals("content://media/external/file/42", tree.repository.current!!.sourceUri)
            media.provider.deniedUri = tree.repository.current!!.sourceUri
            media.provider.mediaRoot = "Books/Moved"
            assertEquals(0, tree.pick("Books/Moved").importedCount)
            val moved =
                tree.repository.books.values
                    .single()
            assertEquals("primary:Books/Moved/Sub/sample.md", DocumentsContract.getDocumentId(Uri.parse(moved.sourceUri)))
            assertEquals(original.id, moved.id)
            assertEquals("Personal", moved.titleOverride)
            tree.file.writeText("# Title B")
            assertEquals(1, tree.pick().importedCount)
            assertEquals(moved, tree.repository.books[moved.id])
            val replacement =
                tree.repository.books.values
                    .single { it.id != moved.id }
            assertEquals("Title B", replacement.title)
            assertEquals(null, replacement.titleOverride)
            assertEquals(0, tree.pick().importedCount)
            assertEquals(1, tree.scan().skippedCount)
            assertEquals(moved, tree.repository.books[moved.id])
            assertEquals(2, tree.repository.books.size)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun pickerAtDestinationRetainsMediaIdentity() =
        runTest {
            for (path in listOf(null, "/storage/emulated/0/Books/Sub/sample.md")) {
                val tree = ScanFixture()
                val media = ScanFixture("media")
                tree.scanMedia()
                val original = tree.repository.current!!
                tree.repository.current = original.copy(localFilePath = path, titleOverride = "Personal")
                media.provider.mediaRoot = "Books/Moved"
                assertEquals(0, tree.pick("Books/Moved").importedCount)
                val picked =
                    tree.repository.books.values
                        .single()
                assertEquals(original.id, picked.id)
                assertEquals("Personal", picked.titleOverride)
                assertEquals(null, picked.localFilePath)
                assertEquals(original.addedAtEpochMs, picked.addedAtEpochMs)
                tree.provider.includeMoved = true
                tree.provider.onlyMoved = true
                assertEquals(1, tree.scan().skippedCount)
                assertEquals(1, tree.provider.opens)
            }
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun mediaRowRetainsIdentityAfterPickerAndSecondMove() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            tree.scanMedia()
            val original = tree.repository.current!!
            tree.repository.current = original.copy(titleOverride = "Personal")
            media.provider.mediaRoot = "Books/Moved"
            assertEquals(0, tree.pick("Books/Moved").importedCount)
            media.provider.mediaRoot = "Elsewhere"
            assertEquals(0, tree.scanMedia().importedCount)
            val moved =
                tree.repository.books.values
                    .single()
            assertEquals(original.id, moved.id)
            assertEquals("Personal", moved.titleOverride)
            assertEquals(original.sourceUri, moved.sourceUri)
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun treeScanOfOnlyDestinationRetainsMediaIdentity() =
        runTest {
            for (path in listOf(null, "/storage/emulated/0/Books/Sub/sample.md")) {
                val tree = ScanFixture()
                val media = ScanFixture("media")
                tree.scanMedia()
                val original = tree.repository.current!!.copy(titleOverride = "Personal")
                tree.repository.current = original.copy(localFilePath = path)
                media.provider.mediaRoot = "Books/Moved"
                tree.provider.includeMoved = true
                tree.provider.onlyMoved = true
                assertEquals(0, tree.scan().importedCount)
                assertEquals(
                    original,
                    tree.repository.books.values
                        .single(),
                )
                assertEquals(1, tree.scan().skippedCount)
                assertEquals(0, tree.provider.opens)
                assertEquals(1, media.provider.opens)
            }
        }

    @Test
    @Config(shadows = [FolderEnvironment::class])
    fun unchangedMediaOverlapBatchesPathChecksWithoutOpeningBooks() =
        runTest {
            val tree = ScanFixture()
            val media = ScanFixture("media")
            tree.scanMedia()
            val original = tree.repository.current!!
            tree.provider.extraRows = 160
            for (row in 100..259) {
                tree.repository.current =
                    original.copy(
                        id = BookId("media-$row"),
                        sourceUri = "content://media/external/file/$row",
                        localFilePath = "/storage/emulated/0/Books/Sub/$row.md",
                    )
            }
            assertEquals(161, tree.scan().skippedCount)
            assertEquals(161, tree.repository.books.size)
            assertEquals(listOf(80, 80, 1), media.provider.pathBatches)

            media.provider.mediaRoot = "Books/Moved"
            tree.provider.mediaRoot = "Books/Moved"
            assertEquals(161, tree.scan().skippedCount)
            assertEquals(161, tree.repository.books.size)
            assertEquals(listOf(80, 80, 1), media.provider.destinationBatches)
            assertEquals(0, tree.provider.opens)
            assertEquals(1, media.provider.opens)
        }

    private class ScanFixture(
        private val authority: String = "com.android.externalstorage.documents",
        fileName: String = "sample.md",
    ) {
        private val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, fileName)
        val provider = BookProvider(file)
        val repository = MutableBookRepository()
        val importer = SafBookImporter(context, repository)

        init {
            file.writeText("# Title A")
            provider.attachInfo(
                context,
                android.content.pm
                    .ProviderInfo()
                    .apply { this.authority = this@ScanFixture.authority },
            )
            ShadowContentResolver.registerProviderInternal(authority, provider)
        }

        suspend fun refresh(id: BookId) = SafBookImporter(context, repository).refreshBookMetadata(id)

        suspend fun pick(root: String = "Books") =
            SafBookImporter(context, repository).importDocumentUri(
                DocumentsContract.buildDocumentUri(authority, "primary:$root/Sub/${file.name}").toString(),
            )

        suspend fun preview() =
            SafBookImporter(context, repository).previewFolderScan(
                FolderScanConfig(DocumentsContract.buildTreeDocumentUri(authority, "primary:Books").toString(), "Books"),
            )

        suspend fun scanMedia(
            requireComplete: Boolean = false,
            downloadsOnly: Boolean = false,
            importer: SafBookImporter = this.importer,
        ) = importer.scanMediaStore(
            downloadsOnly,
            FolderScanConfig("", "Books"),
            requireCompleteQuery = requireComplete,
        )

        suspend fun scan(
            root: String = "primary:Books",
            importer: SafBookImporter = this.importer,
        ) = importer.importFolderWithConfig(
            FolderScanConfig(DocumentsContract.buildTreeDocumentUri(authority, root).toString(), "Books"),
        )
    }

    private class BookProvider(
        val file: File,
    ) : ContentProvider() {
        var modified = 10000L
        var sizeOnly = false
        var omittedColumn: String? = null
        var mediaRoot = "Books"
        var includeMoved = false
        var onlyMoved = false
        var replacementFile: File? = null
        var replacementFirst: Boolean? = null
        var secondaryVolume = false
        var secondBook = false
        var malformedRows = false
        var emptyListing = false
        var denyListing = false
        var extraRows = 0
        val pathBatches = mutableListOf<Int>()
        val destinationBatches = mutableListOf<Int>()
        var mediaQueries = 0
        var listings = 0
        var opens = 0
        var deniedUri: String? = null
        var failure: RuntimeException? = null

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): MatrixCursor {
            requireNotNull(projection)
            if (uri.authority == "media") mediaQueries++
            if (uri.lastPathSegment == "children") {
                listings++
                if (denyListing) throw SecurityException()
                require(!sizeOnly || DocumentsContract.Document.COLUMN_LAST_MODIFIED !in projection)
            } else if (projection.size == 2 && projection[1] == DocumentsContract.Document.COLUMN_LAST_MODIFIED) {
                require(!sizeOnly)
            }
            val cursor = MatrixCursor(projection.filterNot { it == omittedColumn }.toTypedArray())
            if (emptyListing && (uri.lastPathSegment == "children" || uri.authority == "media")) return cursor
            if (malformedRows && uri.lastPathSegment == "children") {
                cursor.newRow().add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, "missing-id.md")
                cursor.newRow().add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, "missing-name")
            }
            if (uri.authority == "media" && projection.contentEquals(arrayOf("_id", "_data"))) {
                val rows = requireNotNull(selectionArgs)
                if (selection?.startsWith("_data IN") == true) {
                    destinationBatches += rows.size
                    for (path in rows) {
                        if (!path.startsWith("/storage/emulated/0/$mediaRoot/Sub/")) continue
                        val name = File(path).nameWithoutExtension
                        val id = if (name == "sample") 42L else name.toLongOrNull() ?: continue
                        cursor.newRow().add(id).add(path)
                    }
                    return cursor
                }
                pathBatches += rows.size
                for (row in rows) {
                    val name = if (row == "42") "sample" else row
                    cursor.newRow().add(row.toLong()).add("/storage/emulated/0/$mediaRoot/Sub/$name.md")
                }
                return cursor
            }
            if (uri.lastPathSegment == "children") {
                if (includeMoved) {
                    cursor
                        .newRow()
                        .add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, "primary:Books/Moved/Sub/sample.md")
                        .add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, file.name)
                        .add(DocumentsContract.Document.COLUMN_MIME_TYPE, "text/markdown")
                        .add(DocumentsContract.Document.COLUMN_SIZE, file.length())
                        .add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, modified)
                }
                if (onlyMoved) return cursor
                repeat(extraRows) {
                    val name = "${100 + it}.md"
                    cursor
                        .newRow()
                        .add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, "primary:$mediaRoot/Sub/$name")
                        .add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, name)
                        .add(DocumentsContract.Document.COLUMN_MIME_TYPE, "text/markdown")
                        .add(DocumentsContract.Document.COLUMN_SIZE, file.length())
                }
            }

            fun addReplacement() {
                cursor
                    .newRow()
                    .add("_id", 46L)
                    .add("_display_name", "sample.md")
                    .add("relative_path", "Books/Sub/")
                    .add("_data", "/storage/emulated/0/Books/Sub/sample.md")
                    .add("date_modified", modified / 1000L)
                    .add("_size", file.length())
            }
            if (replacementFirst == true) addReplacement()
            cursor.newRow().apply row@{
                if (cursor.columnCount == 1) {
                    add(if (cursor.getColumnName(0) == DocumentsContract.Document.COLUMN_SIZE) file.length() else file.name)
                    return@row
                }
                if (cursor.columnCount == 2 && cursor.getColumnName(1) == DocumentsContract.Document.COLUMN_LAST_MODIFIED) {
                    add(file.length())
                    add(modified)
                    return@row
                }
                if (uri.authority == "media") {
                    add("_id", 42L)
                    add("_data", "/storage/emulated/0/$mediaRoot/Sub/sample.md")
                    add("relative_path", "$mediaRoot/Sub/")
                    add("date_modified", modified / 1000L)
                } else {
                    add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, "primary:$mediaRoot/Sub/sample.md")
                }
                add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, file.name)
                add(DocumentsContract.Document.COLUMN_MIME_TYPE, "text/markdown")
                add(DocumentsContract.Document.COLUMN_SIZE, file.length())
                if (DocumentsContract.Document.COLUMN_LAST_MODIFIED in projection) {
                    add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, modified)
                }
            }
            if (replacementFirst == false) addReplacement()
            val primaryOnly = uri.pathSegments.firstOrNull() == "external_primary"
            if (secondaryVolume && !primaryOnly && uri.authority == "media") {
                cursor
                    .newRow()
                    .add("_id", 45L)
                    .add("_display_name", "card.md")
                    .add("relative_path", "Books/Sub/")
                    .add("_data", "/storage/AAAA-BBBB/Books/Sub/card.md")
                    .add("_size", file.length())
            }
            if (secondBook && (uri.authority == "media" || uri.lastPathSegment == "children")) {
                cursor.newRow().apply {
                    if (uri.authority == "media") {
                        add("_id", 44L)
                    } else {
                        add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, "primary:Books/Sub/other.md")
                    }
                    add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, "other.md")
                    add(DocumentsContract.Document.COLUMN_MIME_TYPE, "text/markdown")
                    add(DocumentsContract.Document.COLUMN_SIZE, file.length())
                }
            }
            if (malformedRows && uri.authority == "media") {
                cursor.newRow().add("_display_name", "missing-id.md")
                cursor.newRow().add("_id", 43L)
            }
            return cursor
        }

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor {
            synchronized(this) { opens++ }
            if (uri.toString() == deniedUri) throw SecurityException()
            failure?.let { throw it }
            val replacement = uri.lastPathSegment == "46" || uri.lastPathSegment == "primary:Books/Sub/sample.md"
            val source = if (replacement) replacementFile ?: file else file
            return ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri) = if (file.extension == "txt") "text/plain" else "text/markdown"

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
        val books = linkedMapOf<BookId, Book>()
        var current: Book?
            get() = books.values.lastOrNull()
            set(value) {
                if (value == null) books.clear() else books[value.id] = value
            }

        var lookupCount = 0

        override suspend fun getScanLookupBooks() = super.getScanLookupBooks().also { lookupCount++ }

        var wasInsertedAfterRemoval = false

        override fun observeBooks(query: LibraryQuery): Flow<List<Book>> = flow { emit(books.values.toList()) }

        override fun observeBook(bookId: BookId): Flow<Book?> = flow { emit(books[bookId]) }

        override suspend fun getBook(bookId: BookId): Book? = books[bookId]

        override suspend fun upsertBookPreservingOverrides(book: Book): Boolean {
            val previous = books[book.id]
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
            books.remove(bookId)
        }
    }
}
