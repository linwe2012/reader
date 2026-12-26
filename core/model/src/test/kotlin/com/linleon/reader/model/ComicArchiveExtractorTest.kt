package com.linleon.reader.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ComicArchiveExtractorTest {
    @Test
    fun bookFormatRecognizesCbzMimeAndExtensionAndSkipsCbr() {
        assertEquals(BookFormat.CBZ, BookFormat.fromMimeOrName("application/vnd.comicbook+zip", null))
        assertEquals(BookFormat.CBZ, BookFormat.fromMimeOrName("application/x-cbz", null))
        assertEquals(BookFormat.CBZ, BookFormat.fromMimeOrName(null, "issue01.CBZ"))
        assertTrue(BookFormat.CBZ.isComic)
        assertFalse(BookFormat.EPUB.isComic)
        assertFalse(BookFormat.CBZ.isPlainOrMarkdown)
        assertNull(BookFormat.fromMimeOrName(null, "issue01.cbr"))
        assertNull(BookFormat.fromMimeOrName("application/x-cbr", null))
    }

    @Test
    fun listPagesSortsNaturallyAndFiltersNonImagesAndMetadata() {
        val entries =
            listOf(
                "page10.jpg" to byteArrayOf(10),
                "page2.jpg" to byteArrayOf(2),
                "page1.PNG" to byteArrayOf(1),
                "page3.webp" to byteArrayOf(3),
                "page4.gif" to byteArrayOf(4),
                "page5.bmp" to byteArrayOf(5),
                "page6.jpeg" to byteArrayOf(6),
                "sub/page10.jpg" to byteArrayOf(11),
                "sub/page2.jpg" to byteArrayOf(12),
                "ComicInfo.xml" to "<ComicInfo/>".toByteArray(),
                "notes.txt" to "ignore".toByteArray(),
                "__MACOSX/._page1.jpg" to byteArrayOf(0),
                ".hidden.jpg" to byteArrayOf(0),
                "sub/.secret/page9.jpg" to byteArrayOf(0),
                "folder/" to ByteArray(0),
            )
        withTempCbz(entries) { file ->
            val pages = ComicArchiveExtractor.listPages(file).getOrThrow()
            assertEquals(
                listOf(
                    "page1.PNG",
                    "page2.jpg",
                    "page3.webp",
                    "page4.gif",
                    "page5.bmp",
                    "page6.jpeg",
                    "page10.jpg",
                    "sub/page2.jpg",
                    "sub/page10.jpg",
                ),
                pages,
            )
        }
    }

    @Test
    fun listPagesHandlesChapterFoldersAndLargeNumbersWithoutOverflow() {
        val entries =
            listOf(
                "ch10/p1.jpg" to byteArrayOf(1),
                "ch2/p1.jpg" to byteArrayOf(1),
                "ch1/p10.jpg" to byteArrayOf(1),
                "ch1/p2.jpg" to byteArrayOf(1),
                "p1000000000000000000000000.jpg" to byteArrayOf(1),
                "p999999999999999999999999.jpg" to byteArrayOf(1),
            )
        withTempCbz(entries) { file ->
            val pages = ComicArchiveExtractor.listPages(file).getOrThrow()
            assertEquals(
                listOf(
                    "ch1/p2.jpg",
                    "ch1/p10.jpg",
                    "ch2/p1.jpg",
                    "ch10/p1.jpg",
                    "p999999999999999999999999.jpg",
                    "p1000000000000000000000000.jpg",
                ),
                pages,
            )
        }
    }

    @Test
    fun readPageBytesReturnsExactContent() {
        val expected = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        withTempCbz(listOf("001.png" to expected)) { file ->
            val actual = ComicArchiveExtractor.readPageBytes(file, "001.png").getOrThrow()
            assertArrayEquals(expected, actual)
        }
    }

    @Test
    fun rejectsZipSlipUnsafePathsAndMissingEntries() {
        val entries =
            listOf(
                "../evil.jpg" to byteArrayOf(1),
                "dir/../evil2.jpg" to byteArrayOf(1),
                "/abs/page.jpg" to byteArrayOf(1),
                "dir\\win.jpg" to byteArrayOf(1),
                "dir/" to ByteArray(0),
                "ok.jpg" to byteArrayOf(42),
            )
        withTempCbz(entries) { file ->
            assertEquals(listOf("ok.jpg"), ComicArchiveExtractor.listPages(file).getOrThrow())
            assertTrue(ComicArchiveExtractor.readPageBytes(file, "../evil.jpg").isFailure)
            assertTrue(ComicArchiveExtractor.readPageBytes(file, "dir/../evil2.jpg").isFailure)
            assertTrue(ComicArchiveExtractor.readPageBytes(file, "/abs/page.jpg").isFailure)
            assertTrue(ComicArchiveExtractor.readPageBytes(file, "dir\\win.jpg").isFailure)
            assertTrue(ComicArchiveExtractor.readPageBytes(file, "dir/").isFailure)
            assertTrue(ComicArchiveExtractor.readPageBytes(file, "").isFailure)
            assertTrue(ComicArchiveExtractor.readPageBytes(file, "missing.jpg").isFailure)
        }
    }

    @Test
    fun readPageBytesRejectsOversizedEntry() {
        val payload = ByteArray(1024) { index -> (index % 251).toByte() }
        withTempCbz(listOf("big.jpg" to payload)) { file ->
            assertTrue(ComicArchiveExtractor.readPageBytes(file, "big.jpg", maxBytes = 100).isFailure)
            val exact = ComicArchiveExtractor.readPageBytes(file, "big.jpg", maxBytes = payload.size).getOrThrow()
            assertArrayEquals(payload, exact)
        }
    }

    @Test
    fun listPagesFailsForCorruptedArchive() {
        val file = File.createTempFile("comic-corrupt-", ".cbz")
        try {
            file.writeBytes("not a zip archive".toByteArray())
            assertTrue(ComicArchiveExtractor.listPages(file).isFailure)
        } finally {
            file.delete()
        }
    }

    private fun withTempCbz(
        entries: List<Pair<String, ByteArray>>,
        block: (File) -> Unit,
    ) {
        val file = File.createTempFile("comic-test-", ".cbz")
        try {
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                for ((name, bytes) in entries) {
                    val entry = ZipEntry(name)
                    zip.putNextEntry(entry)
                    if (!name.endsWith("/") && bytes.isNotEmpty()) {
                        zip.write(bytes)
                    }
                    zip.closeEntry()
                }
            }
            block(file)
        } finally {
            file.delete()
        }
    }
}
