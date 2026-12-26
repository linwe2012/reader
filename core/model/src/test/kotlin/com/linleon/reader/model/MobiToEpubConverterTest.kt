package com.linleon.reader.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class MobiToEpubConverterTest {
    @Test
    fun convertsUncompressedUtf8MobiToValidEpub3() {
        val html =
            "<html><body>" +
                "<h1>Opening &amp; Start</h1>" +
                "<p>Tom & Jerry read A &nbsp; book.<br>Line two<hr>" +
                "x < y and z > w\u0007!" +
                "<mbp:pagebreak/>" +
                "<h2>Second Chapter</h2>" +
                "<p>Unclosed paragraph<b>bold</div>" +
                "</body></html>"
        val mobiBytes =
            buildSyntheticMobi(
                dbName = "Test_Book",
                title = "Header Title",
                updatedTitle = "Updated Title",
                author = "Ada Lovelace",
                language = "en",
                compression = 1,
                encryptionType = 0,
                encoding = 65_001,
                textRecords = listOf(html.toByteArray(StandardCharsets.UTF_8)),
            )

        withTempDir { dir ->
            val src = dir.resolve("book.mobi").apply { writeBytes(mobiBytes) }
            val dst = dir.resolve("book.epub")
            val result = MobiToEpubConverter.convertToEpub(src, dst)
            assertTrue("Expected success, got: ${result.exceptionOrNull()}", result.isSuccess)
            val meta = result.getOrThrow()
            assertEquals("Updated Title", meta.title)
            assertEquals("Ada Lovelace", meta.author)
            assertEquals("en", meta.language)
            assertEquals("UTF-8", meta.encoding)
            assertFalse(meta.isKf8)

            val (entries, firstMethod) = readZipEntries(dst)
            assertEquals("mimetype", entries.first().first)
            assertEquals("application/epub+zip", String(entries.first().second, StandardCharsets.US_ASCII))
            assertEquals(ZipEntry.STORED, firstMethod)

            val byName = entries.associate { it.first to String(it.second, StandardCharsets.UTF_8) }
            assertAllXmlValid(byName)

            val opf = requireNotNull(byName["OEBPS/content.opf"])
            assertTrue(opf.contains("Updated Title"))
            assertTrue(opf.contains("Ada Lovelace"))

            val nav = requireNotNull(byName["OEBPS/nav.xhtml"])
            assertTrue(nav.contains("Opening &amp; Start"))
            assertTrue(nav.contains("Second Chapter"))

            val ch1 = requireNotNull(byName["OEBPS/chapter_0001.xhtml"])
            assertTrue(ch1.contains("Tom &amp; Jerry"))
            assertTrue(ch1.contains("<br/>"))
            assertTrue(ch1.contains("<hr/>"))
            assertTrue(ch1.contains("x &lt; y and z &gt; w!"))
            assertFalse(ch1.contains("\u0007"))

            val ch2 = requireNotNull(byName["OEBPS/chapter_0002.xhtml"])
            assertTrue(ch2.contains("Second Chapter"))
            assertTrue(ch2.contains("<b>bold</b>"))
        }
    }

    @Test
    fun decompressesPalmDocLz77WithOverlappingBackRefAndSpaceEncoding() {
        val compressed =
            buildLz77Sample(
                prefix = "<p>A",
                overlapDistance = 1,
                overlapLength = 6,
                spaceWordChars = listOf('h', 'i'),
                literalRun = "</p>",
            )
        val mobiBytes =
            buildSyntheticMobi(
                dbName = "LZ77_Book",
                title = "LZ77 Test",
                compression = 2,
                encryptionType = 0,
                encoding = 65_001,
                textRecords = listOf(compressed),
            )

        withTempDir { dir ->
            val src = dir.resolve("lz77.mobi").apply { writeBytes(mobiBytes) }
            val dst = dir.resolve("lz77.epub")
            val result = MobiToEpubConverter.convertToEpub(src, dst)
            assertTrue("Expected success, got: ${result.exceptionOrNull()}", result.isSuccess)
            val byName = readZipEntries(dst).first.associate { it.first to String(it.second, StandardCharsets.UTF_8) }
            assertAllXmlValid(byName)
            val ch1 = requireNotNull(byName["OEBPS/chapter_0001.xhtml"])
            assertTrue("Expected overlapping AAAAAAA, got: $ch1", ch1.contains("AAAAAAA"))
            assertTrue("Expected space-prefixed ' h i', got: $ch1", ch1.contains(" h i"))
        }
    }

    @Test
    fun stripsTrailingExtraDataBeforePalmDocDecompression() {
        val rawText = "<p>Hello Extra</p>".toByteArray(StandardCharsets.UTF_8)
        // Bit 0 (multibyte overlap): 2 total bytes (1 dummy byte + count byte 0x01 => (1 & 3) + 1 = 2)
        // Bit 1 (trailing entry): 3 total bytes (2 dummy bytes + VLI length 0x83 => 3)
        val recordWithExtra = rawText + byteArrayOf(0x00, 0x01, 0xAA.toByte(), 0xBB.toByte(), 0x83.toByte())
        val mobiBytes =
            buildSyntheticMobi(
                dbName = "ExtraData",
                title = "Extra Data Test",
                compression = 1,
                encryptionType = 0,
                encoding = 65_001,
                extraDataFlags = 0x03,
                textRecords = listOf(recordWithExtra),
            )

        withTempDir { dir ->
            val src = dir.resolve("extra.mobi").apply { writeBytes(mobiBytes) }
            val dst = dir.resolve("extra.epub")
            val result = MobiToEpubConverter.convertToEpub(src, dst)
            assertTrue(result.isSuccess)
            val byName = readZipEntries(dst).first.associate { it.first to String(it.second, StandardCharsets.UTF_8) }
            val ch1 = requireNotNull(byName["OEBPS/chapter_0001.xhtml"])
            assertTrue(ch1.contains("Hello Extra"))
            assertFalse(ch1.contains("\uFFFD"))
        }
    }

    @Test
    fun extractsCoverJpegViaExth201AndRewritesRecIndex() {
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46)
        val html = "<html><body><h1>Cover Book</h1><p><img recindex=\"00001\" alt=\"Cover\"></p></body></html>"
        val mobiBytes =
            buildSyntheticMobi(
                dbName = "CoverBook",
                title = "Cover Book",
                author = "Grace Hopper",
                compression = 1,
                encryptionType = 0,
                encoding = 65_001,
                coverOffset = 0,
                textRecords = listOf(html.toByteArray(StandardCharsets.UTF_8)),
                extraRecords = listOf(fakeJpeg),
                firstImageIndex = 2,
            )

        withTempDir { dir ->
            val src = dir.resolve("cover.mobi").apply { writeBytes(mobiBytes) }
            val dst = dir.resolve("cover.epub")

            val extracted = MobiToEpubConverter.extractMetadata(src).getOrThrow()
            assertEquals("Cover Book", extracted.title)
            assertEquals("image/jpeg", extracted.coverMimeType)
            assertArrayEquals(fakeJpeg, extracted.coverBytes)

            val converted = MobiToEpubConverter.convertToEpub(src, dst).getOrThrow()
            assertArrayEquals(fakeJpeg, converted.coverBytes)

            val entries = readZipEntries(dst).first.toMap()
            val imgBytes = entries["OEBPS/images/img_1.jpg"]
            assertNotNull(imgBytes)
            assertArrayEquals(fakeJpeg, imgBytes)

            val byText =
                entries
                    .filterKeys { !it.endsWith(".jpg") }
                    .mapValues { String(it.value, StandardCharsets.UTF_8) }
            assertAllXmlValid(byText)
            assertTrue(requireNotNull(byText["OEBPS/content.opf"]).contains("""properties="cover-image""""))
            assertTrue(requireNotNull(byText["OEBPS/cover.xhtml"]).contains("images/img_1.jpg"))
            assertTrue(requireNotNull(byText["OEBPS/chapter_0001.xhtml"]).contains("""src="images/img_1.jpg""""))
        }
    }

    @Test
    fun prefersKf8SectionInComboMobiAndRewritesKindleEmbed() {
        val fakePng =
            byteArrayOf(
                0x89.toByte(),
                0x50,
                0x4E,
                0x47,
                0x0D,
                0x0A,
                0x1A,
                0x0A,
                0x00,
                0x00,
                0x00,
                0x0D,
            )
        val mobi6Html = "<html><body><h1>Legacy MOBI6</h1></body></html>"
        val kf8Html =
            "<html><body><h1>Modern KF8</h1>" +
                "<p><img src=\"kindle:embed:0001?mime=image/png\" alt=\"pic\"/></p></body></html>"
        // Record layout:
        // 0: MOBI6 header (EXTH 121 = 3 -> BOUNDARY record, firstImageIndex = 2)
        // 1: MOBI6 text
        // 2: PNG image
        // 3: "BOUNDARY"
        // 4: KF8 header (fileVersion = 8, textRecordCount = 1, firstImageIndex = 2)
        // 5: KF8 text
        val kf8Header =
            buildHeaderRecord(
                title = "Combo AZW3",
                updatedTitle = null,
                author = "Alan Turing",
                language = "en",
                compression = 1,
                encryptionType = 0,
                encoding = 65_001,
                fileVersion = 8,
                textLength = kf8Html.toByteArray(StandardCharsets.UTF_8).size,
                textRecordCount = 1,
                firstImageIndex = 2,
                extraDataFlags = 0,
                coverOffset = 0,
                kf8Boundary = null,
            )
        val primaryHeader =
            buildHeaderRecord(
                title = "Combo MOBI6",
                updatedTitle = null,
                author = "Alan Turing",
                language = "en",
                compression = 1,
                encryptionType = 0,
                encoding = 65_001,
                fileVersion = 6,
                textLength = mobi6Html.toByteArray(StandardCharsets.UTF_8).size,
                textRecordCount = 1,
                firstImageIndex = 2,
                extraDataFlags = 0,
                coverOffset = 0,
                kf8Boundary = 3,
            )
        val comboBytes =
            buildPalmDb(
                dbName = "ComboBook",
                records =
                    listOf(
                        primaryHeader,
                        mobi6Html.toByteArray(StandardCharsets.UTF_8),
                        fakePng,
                        "BOUNDARY".toByteArray(StandardCharsets.US_ASCII),
                        kf8Header,
                        kf8Html.toByteArray(StandardCharsets.UTF_8),
                    ),
            )

        withTempDir { dir ->
            val src = dir.resolve("combo.azw3").apply { writeBytes(comboBytes) }
            val dst = dir.resolve("combo.epub")
            val meta = MobiToEpubConverter.convertToEpub(src, dst).getOrThrow()
            assertTrue(meta.isKf8)
            assertEquals("Combo AZW3", meta.title)
            assertEquals("image/png", meta.coverMimeType)

            val entries = readZipEntries(dst).first.toMap()
            val ch1 = String(requireNotNull(entries["OEBPS/chapter_0001.xhtml"]), StandardCharsets.UTF_8)
            assertTrue(ch1.contains("Modern KF8"))
            assertFalse(ch1.contains("Legacy MOBI6"))
            assertTrue(ch1.contains("""src="images/img_1.png""""))
        }
    }

    @Test
    fun rejectsDrmHuffCdicAndTruncatedFiles() {
        val drmBytes =
            buildSyntheticMobi(
                dbName = "DrmBook",
                title = "Locked",
                compression = 1,
                encryptionType = 2,
                encoding = 65_001,
                textRecords = listOf("<p>secret</p>".toByteArray(StandardCharsets.UTF_8)),
            )
        val huffBytes =
            buildSyntheticMobi(
                dbName = "HuffBook",
                title = "Compressed",
                compression = 17_480,
                encryptionType = 0,
                encoding = 65_001,
                textRecords = listOf("<p>secret</p>".toByteArray(StandardCharsets.UTF_8)),
            )

        withTempDir { dir ->
            val drmFile = dir.resolve("drm.mobi").apply { writeBytes(drmBytes) }
            val huffFile = dir.resolve("huff.mobi").apply { writeBytes(huffBytes) }
            val shortFile = dir.resolve("short.mobi").apply { writeBytes(ByteArray(32)) }
            val out = dir.resolve("out.epub")

            val drmRes = MobiToEpubConverter.convertToEpub(drmFile, out)
            assertTrue(drmRes.isFailure)
            val drmMessage = drmRes.exceptionOrNull()?.message.orEmpty()
            assertTrue(drmMessage.contains("DRM", ignoreCase = true))

            val huffRes = MobiToEpubConverter.convertToEpub(huffFile, out)
            assertTrue(huffRes.isFailure)
            val huffMessage = huffRes.exceptionOrNull()?.message.orEmpty()
            assertTrue(huffMessage.contains("HUFF", ignoreCase = true))

            val truncRes = MobiToEpubConverter.convertToEpub(shortFile, out)
            assertTrue(truncRes.isFailure)
            assertFalse(out.exists())
        }
    }

    private fun buildLz77Sample(
        prefix: String,
        overlapDistance: Int,
        overlapLength: Int,
        spaceWordChars: List<Char>,
        literalRun: String,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(prefix.toByteArray(StandardCharsets.US_ASCII))
        // Back-reference: 10 DDDDDDDDDDD LLL
        val pair = 0x8000 or (overlapDistance shl 3) or (overlapLength - 3)
        out.write((pair shr 8) and 0xFF)
        out.write(pair and 0xFF)
        // Space + char encodings (0xC0..0xFF => ' ' + (b xor 0x80))
        for (ch in spaceWordChars) {
            out.write(ch.code xor 0x80)
        }
        // Literal run (0x01..0x08 followed by n bytes)
        val runBytes = literalRun.toByteArray(StandardCharsets.US_ASCII)
        out.write(runBytes.size)
        out.write(runBytes)
        return out.toByteArray()
    }

    private fun buildSyntheticMobi(
        dbName: String,
        title: String,
        compression: Int,
        encryptionType: Int,
        encoding: Int,
        updatedTitle: String? = null,
        author: String? = null,
        language: String? = null,
        extraDataFlags: Int = 0,
        coverOffset: Int? = null,
        firstImageIndex: Int? = null,
        textRecords: List<ByteArray>,
        extraRecords: List<ByteArray> = emptyList(),
    ): ByteArray {
        val headerRecord =
            buildHeaderRecord(
                title = title,
                updatedTitle = updatedTitle,
                author = author,
                language = language,
                compression = compression,
                encryptionType = encryptionType,
                encoding = encoding,
                fileVersion = 6,
                textLength = textRecords.sumOf { it.size },
                textRecordCount = textRecords.size,
                firstImageIndex = firstImageIndex,
                extraDataFlags = extraDataFlags,
                coverOffset = coverOffset,
                kf8Boundary = null,
            )
        return buildPalmDb(dbName, listOf(headerRecord) + textRecords + extraRecords)
    }

    private fun buildHeaderRecord(
        title: String,
        updatedTitle: String?,
        author: String?,
        language: String?,
        compression: Int,
        encryptionType: Int,
        encoding: Int,
        fileVersion: Int,
        textLength: Int,
        textRecordCount: Int,
        firstImageIndex: Int?,
        extraDataFlags: Int,
        coverOffset: Int?,
        kf8Boundary: Int?,
    ): ByteArray {
        val mobiHeaderSize = 232
        val exthRecords = mutableListOf<Pair<Int, ByteArray>>()
        author?.let { exthRecords += 100 to it.toByteArray(StandardCharsets.UTF_8) }
        kf8Boundary?.let { exthRecords += 121 to intToBytesBE(it) }
        coverOffset?.let { exthRecords += 201 to intToBytesBE(it) }
        updatedTitle?.let { exthRecords += 503 to it.toByteArray(StandardCharsets.UTF_8) }
        language?.let { exthRecords += 524 to it.toByteArray(StandardCharsets.UTF_8) }

        val exthBytes =
            if (exthRecords.isEmpty()) {
                ByteArray(0)
            } else {
                val payloadSize = exthRecords.sumOf { 8 + it.second.size }
                val totalSize = 12 + payloadSize
                ByteArrayOutputStream(totalSize)
                    .apply {
                        write("EXTH".toByteArray(StandardCharsets.US_ASCII))
                        write(intToBytesBE(totalSize))
                        write(intToBytesBE(exthRecords.size))
                        for ((type, data) in exthRecords) {
                            write(intToBytesBE(type))
                            write(intToBytesBE(8 + data.size))
                            write(data)
                        }
                    }.toByteArray()
            }

        val fullNameOffset = 16 + mobiHeaderSize + exthBytes.size
        val fullNameBytes = title.toByteArray(StandardCharsets.UTF_8)
        val record = ByteArray(fullNameOffset + fullNameBytes.size)
        writeUInt16BE(record, 0, compression)
        writeUInt32BE(record, 4, textLength)
        writeUInt16BE(record, 8, textRecordCount)
        writeUInt16BE(record, 10, 4_096)
        writeUInt16BE(record, 12, encryptionType)

        "MOBI".toByteArray(StandardCharsets.US_ASCII).copyInto(record, 16)
        writeUInt32BE(record, 20, mobiHeaderSize)
        writeUInt32BE(record, 28, encoding)
        writeUInt32BE(record, 36, fileVersion)
        writeUInt32BE(record, 84, fullNameOffset)
        writeUInt32BE(record, 88, fullNameBytes.size)
        writeUInt32BE(record, 108, firstImageIndex ?: -1)
        if (exthBytes.isNotEmpty()) {
            writeUInt32BE(record, 128, 0x40)
            exthBytes.copyInto(record, 16 + mobiHeaderSize)
        }
        writeUInt16BE(record, 242, extraDataFlags)
        fullNameBytes.copyInto(record, fullNameOffset)
        return record
    }

    private fun buildPalmDb(
        dbName: String,
        records: List<ByteArray>,
    ): ByteArray {
        val headerSize = 78 + records.size * 8
        val out = ByteArrayOutputStream()
        val header = ByteArray(headerSize)
        val nameBytes = dbName.toByteArray(StandardCharsets.ISO_8859_1)
        nameBytes.copyInto(header, 0, 0, minOf(nameBytes.size, 31))
        "BOOKMOBI".toByteArray(StandardCharsets.US_ASCII).copyInto(header, 60)
        writeUInt16BE(header, 76, records.size)

        var offset = headerSize
        records.forEachIndexed { idx, rec ->
            writeUInt32BE(header, 78 + idx * 8, offset)
            offset += rec.size
        }
        out.write(header)
        for (rec in records) {
            out.write(rec)
        }
        return out.toByteArray()
    }

    private fun readZipEntries(file: File): Pair<List<Pair<String, ByteArray>>, Int> {
        val entries = mutableListOf<Pair<String, ByteArray>>()
        var firstMethod = -1
        ZipInputStream(ByteArrayInputStream(file.readBytes())).use { zip ->
            var idx = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (idx == 0) firstMethod = entry.method
                val out = ByteArrayOutputStream()
                zip.copyTo(out)
                entries.add(entry.name to out.toByteArray())
                idx += 1
            }
        }
        return entries to firstMethod
    }

    private fun assertAllXmlValid(entries: Map<String, String>) {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val builder = factory.newDocumentBuilder()
        entries
            .filterKeys { it.endsWith(".xml") || it.endsWith(".xhtml") || it.endsWith(".opf") || it.endsWith(".ncx") }
            .forEach { (name, content) ->
                val doc = builder.parse(ByteArrayInputStream(content.toByteArray(StandardCharsets.UTF_8)))
                assertNotNull("Expected parsed XML document for $name", doc.documentElement)
            }
    }

    private fun intToBytesBE(value: Int): ByteArray = ByteArray(4).also { writeUInt32BE(it, 0, value) }

    private fun writeUInt16BE(
        target: ByteArray,
        offset: Int,
        value: Int,
    ) {
        target[offset] = ((value shr 8) and 0xFF).toByte()
        target[offset + 1] = (value and 0xFF).toByte()
    }

    private fun writeUInt32BE(
        target: ByteArray,
        offset: Int,
        value: Int,
    ) {
        target[offset] = ((value shr 24) and 0xFF).toByte()
        target[offset + 1] = ((value shr 16) and 0xFF).toByte()
        target[offset + 2] = ((value shr 8) and 0xFF).toByte()
        target[offset + 3] = (value and 0xFF).toByte()
    }

    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("mobi-epub-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }
}
