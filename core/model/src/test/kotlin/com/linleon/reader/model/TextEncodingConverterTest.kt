package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class TextEncodingConverterTest {
    @Test
    fun identifiesUtf8AndAsciiCharsets() {
        assertTrue(TextEncodingConverter.isUtf8Charset("UTF-8"))
        assertTrue(TextEncodingConverter.isUtf8Charset("utf8"))
        assertTrue(TextEncodingConverter.isUtf8Charset("US-ASCII"))
        assertFalse(TextEncodingConverter.isUtf8Charset("GB18030"))
        assertFalse(TextEncodingConverter.isUtf8Charset("Big5"))
        assertFalse(TextEncodingConverter.isUtf8Charset("Shift_JIS"))
    }

    @Test
    fun convertsGb18030BytesAndStreamToExactUtf8() {
        val sample = "第1章 应杰\n“白棋差不多可以倒贴目了。”\n" + "围棋世界冠军与人工智能的精彩对决。\n".repeat(1200)
        val gbBytes = sample.toByteArray(Charset.forName("GB18030"))

        val (convertedBytes, byteResult) = TextEncodingConverter.convertBytesToUtf8(gbBytes)
        assertFalse(byteResult.wasAlreadyUtf8)
        assertEquals(0, byteResult.replacementCount)
        assertEquals(sample, convertedBytes.toString(StandardCharsets.UTF_8))

        val outStream = ByteArrayOutputStream()
        val streamResult = TextEncodingConverter.convertStreamToUtf8(ByteArrayInputStream(gbBytes), outStream)
        assertFalse(streamResult.wasAlreadyUtf8)
        assertEquals(0, streamResult.replacementCount)
        assertEquals(sample, outStream.toString(StandardCharsets.UTF_8.name()))
    }

    @Test
    fun convertsFileInPlaceAndMarksUtf8Afterward() {
        val tmpDir = Files.createTempDirectory("utf8-conv-test").toFile()
        try {
            val file = tmpDir.resolve("novel.txt")
            val text = "『围棋：我和AI五五开/作者:一剑刺刺刺』\n正文开始。".repeat(200)
            file.writeBytes(text.toByteArray(Charset.forName("GB18030")))

            val result = TextEncodingConverter.convertFileToUtf8(file, file)
            assertFalse(result.wasAlreadyUtf8)
            assertEquals(0, result.replacementCount)
            assertEquals(text, file.readText(StandardCharsets.UTF_8))

            val secondCheck = file.inputStream().use { TextEncodingConverter.detectFromStream(it) }
            assertTrue(TextEncodingConverter.isUtf8Charset(secondCheck.charset.name()))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesBinaryPayload() {
        val pdfBytes = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x37)
        TextEncodingConverter.convertBytesToUtf8(pdfBytes)
    }
}
