package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class TextEncodingRankingTest {
    @Test
    fun disambiguatesGbkFromBig5WhenBothDecodeStrictly() {
        val simplified = "第一章 初见\n“这是一个测试，我们来说话吧。”他走进了安静的图书馆，看着窗外的阳光。"
        val gbkBytes = simplified.toByteArray(Charset.forName("GBK"))

        val ranked = TextEncodingDetector.rankCharsets(gbkBytes, hasMoreBytes = false, previewChars = 40)
        assertTrue(ranked.size >= 7)
        assertTrue(ranked.first().charsetName == "GB18030" || ranked.first().charsetName == "GBK")
        assertTrue(ranked.first().strictValid)
        assertTrue(ranked.first().preview.startsWith("第一章 初见"))

        val big5Rank = ranked.first { it.charsetName == "Big5" }
        assertTrue(ranked.first().score > big5Rank.score)
        assertEquals(ranked.first().charsetName, TextEncodingDetector.detectCharset(gbkBytes).charset.name())
    }

    @Test
    fun disambiguatesBig5FromGb18030WithTraditionalChineseText() {
        val traditional = "第一章 初見\n「這是一個測試，我們來說話吧。」他走進了安靜的圖書館，看著窗外的陽光。"
        val big5Bytes = traditional.toByteArray(Charset.forName("Big5"))

        val ranked = TextEncodingDetector.rankCharsets(big5Bytes, hasMoreBytes = false, previewChars = 32)
        assertEquals("Big5", ranked.first().charsetName)
        assertTrue(ranked.first().strictValid)
        assertTrue(ranked.first().preview.startsWith("第一章 初見"))
        assertTrue(ranked.first().preview.length <= 32)

        val gb18030Rank = ranked.first { it.charsetName == "GB18030" }
        assertTrue(ranked.first().score > gb18030Rank.score)
        assertEquals("Big5", TextEncodingDetector.detectCharset(big5Bytes).charset.name())
    }

    @Test
    fun ranksShiftJisAndUtf16BomAndCollapsesPreviewWhitespace() {
        val japanese = "第一章 はじめに\n\nこれは日本語のテスト文章です。静かな図書館に入りました。"
        val sjisBytes = japanese.toByteArray(Charset.forName("Shift_JIS"))
        val sjisRanked = TextEncodingDetector.rankCharsets(sjisBytes, hasMoreBytes = false, previewChars = 24)
        assertEquals("Shift_JIS", sjisRanked.first().charsetName)
        assertTrue(sjisRanked.first().preview.contains("これは日本語"))
        assertTrue(!sjisRanked.first().preview.contains('\n'))

        val utf16Text = "Chapter 1\nA quiet morning in the library."
        val utf16Bytes =
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + utf16Text.toByteArray(Charsets.UTF_16LE)
        val utf16Ranked = TextEncodingDetector.rankCharsets(utf16Bytes, hasMoreBytes = false, previewChars = 50)
        assertEquals("UTF-16LE", utf16Ranked.first().charsetName)
        assertEquals("Chapter 1 A quiet morning in the library.", utf16Ranked.first().preview)
    }

    @Test
    fun ranksUtf8FirstForPureAsciiWithoutBomlessUtf16FalsePositive() {
        val ascii = "Chapter 1\nHello world, this is a plain ASCII book.".toByteArray(Charsets.UTF_8)
        val ranked = TextEncodingDetector.rankCharsets(ascii, hasMoreBytes = false, previewChars = 40)
        assertEquals("UTF-8", ranked.first().charsetName)
        assertTrue(ranked.first().strictValid)
        assertTrue(ranked.first().preview.startsWith("Chapter 1 Hello world"))
    }
}
