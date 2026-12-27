package com.linleon.reader.feature.library.importer

import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.ScanPhase
import com.linleon.reader.model.ScanProgress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FastScanHelpersTest {
    @Test
    fun mediaStoreQueryBuilderFiltersOnlyEnabledFormatsAndTxtSizeFloor() {
        val config =
            FolderScanConfig(
                treeUri = "mediastore://external",
                displayName = "Device",
                enabledFormats = setOf(BookFormat.EPUB, BookFormat.TXT),
                discoverTxt = true,
                minTxtSizeBytes = 10_240L,
                includeHiddenFolders = false,
                includeHiddenFiles = false,
            )

        val spec =
            MediaStoreQueryBuilder.buildSelection(
                config = config,
                relativePathPrefix = "Download",
                nameColumn = "_display_name",
                sizeColumn = "_size",
                relativePathColumn = "relative_path",
            )

        assertNotNull(spec)
        requireNotNull(spec)
        assertTrue(spec.selection.contains("LOWER(_display_name) LIKE '%.epub'"))
        assertTrue(spec.selection.contains("(LOWER(_display_name) LIKE '%.txt' AND _size >= ?)"))
        assertFalse(spec.selection.contains("%.pdf"))
        assertTrue(spec.selection.contains("android/data/%"))
        assertTrue(spec.selection.contains("TRIM(LOWER(COALESCE(relative_path, '')), '/') LIKE ? ESCAPE"))
        assertArrayEquals(arrayOf("10240", "download", "download/%"), spec.selectionArgs)
    }

    @Test
    fun selectedFolderEscapesLikeWildcardsAndMatchesOnlyItsBoundary() {
        val spec =
            requireNotNull(
                MediaStoreQueryBuilder.buildSelection(
                    config = FolderScanConfig(treeUri = "tree", displayName = "Books"),
                    relativePathPrefix = "Books_50%/A",
                    nameColumn = "name",
                    sizeColumn = "size",
                    relativePathColumn = "directory",
                ),
            )
        assertTrue(spec.selection.contains(" = ? OR "))
        assertTrue(spec.selection.contains("ESCAPE '\\'"))
        assertEquals("books_50%/a", spec.selectionArgs[spec.selectionArgs.size - 2])
        assertEquals("books\\_50\\%/a/%", spec.selectionArgs.last())
    }

    @Test
    fun selectedFolderRulesReceivePathsRelativeToTheSelectedRoot() {
        assertEquals("direct.epub", MediaStoreQueryBuilder.relativeBookPath("Books/SciFi/", "direct.epub", "Books/SciFi"))
        assertEquals("Nested/book.epub", MediaStoreQueryBuilder.relativeBookPath("Books/SciFi/Nested/", "book.epub", "Books/SciFi"))
        assertNull(MediaStoreQueryBuilder.relativeBookPath("Books/SciFiOther/", "book.epub", "Books/SciFi"))
        assertEquals("Books/book.epub", MediaStoreQueryBuilder.relativeBookPath("Books/", "book.epub", null))
        val config = FolderScanConfig(treeUri = "tree", displayName = "Books", includeSubfolders = false)
        val direct = requireNotNull(MediaStoreQueryBuilder.relativeBookPath("Books/SciFi/", "direct.epub", "Books/SciFi"))
        val nested = requireNotNull(MediaStoreQueryBuilder.relativeBookPath("Books/SciFi/Nested/", "book.epub", "Books/SciFi"))
        assertTrue(
            com.linleon.reader.model.FolderScanEvaluator
                .evaluateFile(config, direct, "direct.epub", null, 10)
                .included,
        )
        assertFalse(
            com.linleon.reader.model.FolderScanEvaluator
                .evaluateFile(config, nested, "book.epub", null, 10)
                .included,
        )
    }

    @Test
    fun mediaStoreQueryBuilderReturnsNullWhenNoFormatsActive() {
        val config =
            FolderScanConfig(
                treeUri = "mediastore://external",
                displayName = "Device",
                enabledFormats = setOf(BookFormat.TXT),
                discoverTxt = false,
            )

        val spec =
            MediaStoreQueryBuilder.buildSelection(
                config = config,
                relativePathPrefix = null,
                nameColumn = "_display_name",
                sizeColumn = "_size",
                relativePathColumn = "relative_path",
            )

        assertNull(spec)
    }

    @Test
    fun resolvePrimaryRelativePathDecodesExternalStorageTreeUrisOnly() {
        assertEquals(
            "Books/SciFi",
            MediaStoreQueryBuilder.resolvePrimaryRelativePath(
                "content://com.android.externalstorage.documents/tree/primary%3ABooks%2FSciFi",
            ),
        )
        assertEquals(
            "",
            MediaStoreQueryBuilder.resolvePrimaryRelativePath(
                "content://com.android.externalstorage.documents/tree/primary%3A",
            ),
        )
        assertNull(
            MediaStoreQueryBuilder.resolvePrimaryRelativePath(
                "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3ABooks",
            ),
        )
    }

    @Test
    fun fastEpubMetadataParserReadsTitleAuthorAndCoverBytes() {
        val epubFile = File.createTempFile("fast_epub_test_", ".epub")
        try {
            val coverPayload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
            ZipOutputStream(FileOutputStream(epubFile)).use { zip ->
                zip.putNextEntry(ZipEntry("META-INF/container.xml"))
                zip.write(
                    """
                    <?xml version="1.0"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles>
                        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                      </rootfiles>
                    </container>
                    """.trimIndent().toByteArray(),
                )
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("OEBPS/content.opf"))
                zip.write(
                    """
                    <?xml version="1.0" encoding="utf-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Dune &amp; Messiah</dc:title>
                        <dc:creator>Frank Herbert</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="cov" href="images/cover.jpg" media-type="image/jpeg" properties="cover-image"/>
                      </manifest>
                    </package>
                    """.trimIndent().toByteArray(),
                )
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("OEBPS/images/cover.jpg"))
                zip.write(coverPayload)
                zip.closeEntry()
            }

            val parsed = FastEpubMetadataParser.parse(epubFile)
            assertNotNull(parsed)
            requireNotNull(parsed)
            assertEquals("Dune & Messiah", parsed.title)
            assertEquals("Frank Herbert", parsed.author)
            assertEquals("image/jpeg", parsed.coverMimeType)
            assertArrayEquals(coverPayload, parsed.coverBytes)
        } finally {
            epubFile.delete()
        }
    }

    @Test
    fun scanProgressFractionIsNullDuringDiscoveryAndClampedDuringImport() {
        val discovering = ScanProgress(phase = ScanPhase.DISCOVERING, discoveredCount = 25, totalCount = 100)
        assertNull(discovering.fraction)

        val importing = ScanProgress(phase = ScanPhase.IMPORTING, processedCount = 25, totalCount = 100)
        assertEquals(0.25f, importing.fraction ?: -1f, 0.0001f)

        val hydrating = ScanProgress(phase = ScanPhase.HYDRATING, processedCount = 12, totalCount = 10)
        assertEquals(1f, hydrating.fraction ?: -1f, 0.0001f)
    }
}
