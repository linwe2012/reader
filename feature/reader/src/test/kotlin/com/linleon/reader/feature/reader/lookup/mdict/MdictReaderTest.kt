package com.linleon.reader.feature.reader.lookup.mdict

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.zip.Adler32
import java.util.zip.Deflater

class MdictReaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun ripemd128MatchesStandardTestVectors() {
        assertEquals("cdf26213a150dc3ecb610f18f6b38b46", Ripemd128.digest(ByteArray(0)).toHex())
        assertEquals("c14a12199c66e4ba84636b0f69144c77", Ripemd128.digest("abc".toByteArray(Charsets.US_ASCII)).toHex())
        assertEquals(
            "9e327b3d6e523062afc1132d7df9d1b8",
            Ripemd128.digest("message digest".toByteArray(Charsets.US_ASCII)).toHex(),
        )
    }

    @Test
    fun readsZlibUtf8MdxWithCjkJapaneseDuplicatesAndRedirects() {
        val entries =
            listOf(
                "apple" to "<p>A crisp fruit. See <a href=\"entry://fruit\">fruit</a></p>",
                "apple" to "<p>A tech company.</p>",
                "fruit" to "<p>Edible plant product.</p>",
                "fruits" to "@@@LINK=fruit",
                "囲碁" to "<p>Go board game</p>",
                "围棋" to "<p>古老的棋类游戏</p>",
            ).sortedBy { it.first.lowercase() }

        val mdxFile = tempFolder.newFile("sample.mdx")
        writeSyntheticMdict(
            dest = mdxFile,
            entries = entries.map { it.first to it.second.toByteArray(Charsets.UTF_8) },
            title = "Clean-Room Test Dict",
            description = "Synthetic <b>UTF-8</b> test archive",
            encoding = "UTF-8",
            charset = Charsets.UTF_8,
            compressType = 2,
            encrypted = 0,
            keysPerBlock = 2,
            recordsPerBlock = 2,
        )

        MdictReader.open(mdxFile).use { reader ->
            assertEquals("Clean-Room Test Dict", reader.header.title)
            assertEquals(entries.size.toLong(), reader.entryCount)

            val appleHits = reader.lookupAllTexts("APPLE")
            assertEquals(2, appleHits.size)
            assertTrue(appleHits[0].contains("crisp fruit"))
            assertTrue(appleHits[1].contains("tech company"))

            val cjkHits = reader.lookupAllTexts("围棋")
            assertEquals(1, cjkHits.size)
            assertTrue(cjkHits[0].contains("古老的棋类游戏"))

            val jpHits = reader.lookupAllTexts("囲碁")
            assertEquals(1, jpHits.size)
            assertTrue(jpHits[0].contains("Go board game"))

            val linkHit = reader.lookupAllTexts("fruits").single()
            assertEquals("fruit", MdictReader.extractRedirectTarget(linkHit))

            val streamed = mutableListOf<String>()
            reader.forEachEntry { key, _, _ -> streamed.add(key) }
            assertEquals(entries.map { it.first }, streamed)
        }
    }

    @Test
    fun readsEncryptedKeyBlockInfoAndUncompressedUtf16LeMdx() {
        val entries =
            listOf(
                "alpha" to "First Greek letter",
                "beta" to "Second Greek letter",
                "gamma" to "Third Greek letter",
            )
        val mdxFile = tempFolder.newFile("encrypted_utf16.mdx")
        writeSyntheticMdict(
            dest = mdxFile,
            entries = entries.map { it.first to it.second.toByteArray(Charsets.UTF_16LE) },
            title = "Encrypted Index Dict",
            description = "Encrypted=2 test",
            encoding = "UTF-16",
            charset = Charsets.UTF_16LE,
            compressType = 0,
            encrypted = 2,
            keysPerBlock = 2,
            recordsPerBlock = 2,
        )

        MdictReader.open(mdxFile).use { reader ->
            assertEquals(2, reader.header.encrypted)
            assertEquals("First Greek letter", reader.lookupAllTexts("alpha").single())
            assertEquals("Third Greek letter", reader.lookupAllTexts("gamma").single())
            assertTrue(reader.lookupAllTexts("missing").isEmpty())
        }
    }

    @Test
    fun readsMddBinaryResourceWithNormalizedPaths() {
        val pngStub = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02)
        val mddFile = tempFolder.newFile("sample.mdd")
        writeSyntheticMdict(
            dest = mddFile,
            entries = listOf("\\images\\diagram.png" to pngStub),
            title = "Test Resources",
            description = "MDD test",
            encoding = "UTF-16",
            charset = Charsets.UTF_16LE,
            compressType = 2,
            encrypted = 0,
            keysPerBlock = 1,
            recordsPerBlock = 1,
        )

        MdictReader.open(mddFile).use { mdd ->
            assertTrue(mdd.header.isMdd)
            val fromSlash = mdd.lookupMddResource("images/diagram.png")
            assertNotNull(fromSlash)
            assertArrayEquals(pngStub, fromSlash)

            val fromFileUri = mdd.lookupMddResource("file:///images/diagram.png")
            assertArrayEquals(pngStub, fromFileUri)

            assertNull(mdd.lookupMddResource("images/missing.png"))
        }
    }

    @Test
    fun rejectsUnsupportedVersionEncryptedRecordsLzoAndTruncatedFiles() {
        // 1. v1.2 rejected cleanly
        val v12File = tempFolder.newFile("v12.mdx")
        writeSyntheticMdict(
            dest = v12File,
            entries = listOf("a" to "b".toByteArray()),
            title = "Old",
            description = "",
            encoding = "UTF-8",
            charset = Charsets.UTF_8,
            compressType = 2,
            encrypted = 0,
            engineVersion = "1.2",
        )
        expectFormatError(v12File, "v1.2")

        // 2. Encrypted=1 rejected cleanly
        val enc1File = tempFolder.newFile("enc1.mdx")
        writeSyntheticMdict(
            dest = enc1File,
            entries = listOf("a" to "b".toByteArray()),
            title = "DRM",
            description = "",
            encoding = "UTF-8",
            charset = Charsets.UTF_8,
            compressType = 2,
            encrypted = 1,
        )
        expectFormatError(enc1File, "Encrypted")

        // 3. LZO block rejected cleanly
        val lzoFile = tempFolder.newFile("lzo.mdx")
        writeSyntheticMdict(
            dest = lzoFile,
            entries = listOf("a" to "b".toByteArray()),
            title = "LZO",
            description = "",
            encoding = "UTF-8",
            charset = Charsets.UTF_8,
            compressType = 1,
            encrypted = 0,
        )
        expectFormatError(lzoFile, "LZO")

        // 4. Truncated file rejected cleanly
        val truncated = tempFolder.newFile("trunc.mdx")
        truncated.writeBytes(byteArrayOf(0, 0, 0, 100, 1, 2, 3, 4))
        expectFormatError(truncated, "too small")
    }

    private fun expectFormatError(
        file: File,
        expectedSnippet: String,
    ) {
        try {
            MdictReader.open(file).close()
            fail("Expected MdictFormatException containing '$expectedSnippet'")
        } catch (e: MdictFormatException) {
            assertTrue(
                "Expected '${e.message}' to contain '$expectedSnippet'",
                e.message.orEmpty().contains(expectedSnippet, ignoreCase = true),
            )
        }
    }

    private fun writeSyntheticMdict(
        dest: File,
        entries: List<Pair<String, ByteArray>>,
        title: String,
        description: String,
        encoding: String,
        charset: Charset,
        compressType: Int,
        encrypted: Int,
        engineVersion: String = "2.0",
        keysPerBlock: Int = 4,
        recordsPerBlock: Int = 4,
    ) {
        val width = if (charset == Charsets.UTF_16LE) 2 else 1

        // Build record stream and record offsets
        val recordOffsets = LongArray(entries.size)
        val recordBlocksRaw = mutableListOf<ByteArray>()
        var runningDecompOffset = 0L
        var chunkIdx = 0
        while (chunkIdx < entries.size) {
            val endIdx = minOf(chunkIdx + recordsPerBlock, entries.size)
            val blockBuf = ByteArrayOutputStream()
            for (i in chunkIdx until endIdx) {
                recordOffsets[i] = runningDecompOffset + blockBuf.size()
                blockBuf.write(entries[i].second)
                if (!dest.name.endsWith(".mdd", ignoreCase = true)) {
                    repeat(width) { blockBuf.write(0) }
                }
            }
            val rawBlock = blockBuf.toByteArray()
            runningDecompOffset += rawBlock.size
            recordBlocksRaw.add(rawBlock)
            chunkIdx = endIdx
        }

        // Build key blocks + key block info
        val keyBlocksCompressed = mutableListOf<ByteArray>()
        val keyBlockInfoBuf = ByteArrayOutputStream()
        val kbiOut = DataOutputStream(keyBlockInfoBuf)
        var kIdx = 0
        while (kIdx < entries.size) {
            val endIdx = minOf(kIdx + keysPerBlock, entries.size)
            val kbRaw = ByteArrayOutputStream()
            val kbData = DataOutputStream(kbRaw)
            for (i in kIdx until endIdx) {
                kbData.writeLong(recordOffsets[i])
                kbData.write(entries[i].first.toByteArray(charset))
                repeat(width) { kbData.write(0) }
            }
            val rawBytes = kbRaw.toByteArray()
            val compBytes = packBlock(rawBytes, compressType)
            keyBlocksCompressed.add(compBytes)

            val firstKeyBytes = entries[kIdx].first.toByteArray(charset)
            val lastKeyBytes = entries[endIdx - 1].first.toByteArray(charset)
            kbiOut.writeLong((endIdx - kIdx).toLong())
            kbiOut.writeShort(firstKeyBytes.size / width)
            kbiOut.write(firstKeyBytes)
            repeat(width) { kbiOut.write(0) }
            kbiOut.writeShort(lastKeyBytes.size / width)
            kbiOut.write(lastKeyBytes)
            repeat(width) { kbiOut.write(0) }
            kbiOut.writeLong(compBytes.size.toLong())
            kbiOut.writeLong(rawBytes.size.toLong())
            kIdx = endIdx
        }
        val keyBlockInfoDecomp = keyBlockInfoBuf.toByteArray()
        val keyBlockInfoPacked = packBlock(keyBlockInfoDecomp, compressType)
        if (encrypted and 0x02 != 0) {
            val adlerBytes = keyBlockInfoPacked.copyOfRange(4, 8)
            val keyInput = ByteArray(8)
            System.arraycopy(adlerBytes, 0, keyInput, 0, 4)
            keyInput[4] = 0x95.toByte()
            keyInput[5] = 0x36.toByte()
            val key = Ripemd128.digest(keyInput)
            fastEncryptInPlace(keyBlockInfoPacked, 8, keyBlockInfoPacked.size - 8, key)
        }

        // Pack record blocks
        val recordBlocksPacked = recordBlocksRaw.map { packBlock(it, compressType) }
        val recordBlockInfoBuf = ByteArrayOutputStream()
        val rbiOut = DataOutputStream(recordBlockInfoBuf)
        for (i in recordBlocksRaw.indices) {
            rbiOut.writeLong(recordBlocksPacked[i].size.toLong())
            rbiOut.writeLong(recordBlocksRaw[i].size.toLong())
        }
        val recordBlockInfoBytes = recordBlockInfoBuf.toByteArray()

        // Build XML header
        val xml =
            """<Dictionary GeneratedByEngineVersion="$engineVersion" RequiredEngineVersion="$engineVersion" """ +
                """Encrypted="$encrypted" Encoding="$encoding" Title="$title" Description="$description" """ +
                """KeyCaseSensitive="No" />"""
        val xmlBytes = xml.toByteArray(Charsets.UTF_16LE) + byteArrayOf(0, 0)

        dest.outputStream().use { fos ->
            val out = DataOutputStream(fos)
            // Header
            out.writeInt(xmlBytes.size)
            out.write(xmlBytes)
            writeIntLE(out, adler32(xmlBytes))

            // Key section header (40 bytes + BE Adler32)
            val khBuf = ByteArrayOutputStream()
            val kh = DataOutputStream(khBuf)
            kh.writeLong(keyBlocksCompressed.size.toLong())
            kh.writeLong(entries.size.toLong())
            kh.writeLong(keyBlockInfoDecomp.size.toLong())
            kh.writeLong(keyBlockInfoPacked.size.toLong())
            kh.writeLong(keyBlocksCompressed.sumOf { it.size.toLong() })
            val khBytes = khBuf.toByteArray()
            out.write(khBytes)
            out.writeInt(adler32(khBytes))

            // Key block info + key blocks
            out.write(keyBlockInfoPacked)
            keyBlocksCompressed.forEach { out.write(it) }

            // Record section header + info + blocks
            out.writeLong(recordBlocksPacked.size.toLong())
            out.writeLong(entries.size.toLong())
            out.writeLong(recordBlockInfoBytes.size.toLong())
            out.writeLong(recordBlocksPacked.sumOf { it.size.toLong() })
            out.write(recordBlockInfoBytes)
            recordBlocksPacked.forEach { out.write(it) }
        }
    }

    private fun packBlock(
        raw: ByteArray,
        compressType: Int,
    ): ByteArray {
        val payload =
            when (compressType) {
                0, 1 -> raw
                2 -> deflateZlib(raw)
                else -> raw
            }
        val out = ByteArrayOutputStream(8 + payload.size)
        out.write(compressType)
        out.write(0)
        out.write(0)
        out.write(0)
        val a = adler32(raw)
        out.write((a ushr 24) and 0xFF)
        out.write((a ushr 16) and 0xFF)
        out.write((a ushr 8) and 0xFF)
        out.write(a and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    private fun deflateZlib(raw: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream(raw.size)
        val buf = ByteArray(4096)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun fastEncryptInPlace(
        data: ByteArray,
        offset: Int,
        length: Int,
        key: ByteArray,
    ) {
        var previous = 0x36
        for (i in 0 until length) {
            var t = data[offset + i].toInt() and 0xFF
            t = t xor previous xor (i and 0xFF) xor (key[i % key.size].toInt() and 0xFF)
            t = ((t shr 4) or (t shl 4)) and 0xFF
            previous = t
            data[offset + i] = t.toByte()
        }
    }

    private fun adler32(bytes: ByteArray): Int {
        val a = Adler32()
        a.update(bytes)
        return a.value.toInt()
    }

    private fun writeIntLE(
        out: DataOutputStream,
        v: Int,
    ) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
