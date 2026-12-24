package com.linleon.reader.model

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Result of auto-detecting and decoding raw TXT/Markdown bytes. */
data class DecodedText(
    val text: String,
    val charsetName: String,
    val isBinary: Boolean = false,
)

/**
 * Zero-dependency encoding detector for TXT and Markdown books.
 * Handles UTF BOMs, strict UTF-8, and Chinese/Japanese/Korean/Western legacy encodings
 * (GB18030, GBK, Big5, Shift_JIS, EUC-KR, windows-1252) while flagging binary files safely.
 */
object TextEncodingDetector {
    private const val SAMPLE_BYTES = 64 * 1024
    private const val BINARY_CHECK_BYTES = 4 * 1024
    private const val REPLACEMENT_CHAR = '\uFFFD'

    private val candidateCharsets =
        listOf(
            "GB18030",
            "GBK",
            "Big5",
            "Shift_JIS",
            "EUC-KR",
            "windows-1252",
        )

    fun decode(bytes: ByteArray): DecodedText {
        if (bytes.isEmpty()) return DecodedText(text = "", charsetName = Charsets.UTF_8.name())

        detectBom(bytes)?.let { (charset, offset) ->
            val decoded = String(bytes, offset, bytes.size - offset, charset)
            return DecodedText(text = decoded, charsetName = charset.name())
        }

        if (looksBinary(bytes)) {
            return DecodedText(text = "", charsetName = "binary", isBinary = true)
        }

        // Strict UTF-8 check on the entire payload (fast and exact for valid UTF-8).
        decodeStrict(bytes, Charsets.UTF_8)?.let { utf8 ->
            if (!hasSuspiciousControlChars(utf8)) {
                return DecodedText(text = utf8, charsetName = Charsets.UTF_8.name())
            }
        }

        val sampleLen = minOf(bytes.size, SAMPLE_BYTES)
        val sample = if (sampleLen == bytes.size) bytes else bytes.copyOf(sampleLen)

        var bestCharset: Charset = Charsets.UTF_8
        var bestScore = Double.NEGATIVE_INFINITY

        for (name in candidateCharsets) {
            val charset = runCatching { Charset.forName(name) }.getOrNull() ?: continue
            val strictDecoded = decodeStrict(sample, charset, allowTrailingPartial = sampleLen < bytes.size)
            val sampleDecoded = strictDecoded ?: decodeLenient(sample, charset)
            val score = scoreTextQuality(sampleDecoded, strict = strictDecoded != null)
            if (score > bestScore) {
                bestScore = score
                bestCharset = charset
            }
        }

        val finalDecoded = decodeLenient(bytes, bestCharset)
        return DecodedText(text = finalDecoded, charsetName = bestCharset.name())
    }

    /** Detects likely binary files (e.g. ZIP/PDF/DOCX/image misnamed as .txt) via magic headers or NUL bytes. */
    fun looksBinary(bytes: ByteArray): Boolean {
        if (bytes.size >= 4) {
            // PDF (%PDF), ZIP/EPUB (PK..), GZIP (1F 8B), PNG
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            if (b0 == 0x25 && b1 == 0x50 && b2 == 0x44 && b3 == 0x46) return true
            if (b0 == 0x50 && b1 == 0x4B && (b2 == 0x03 || b2 == 0x05)) return true
            if (b0 == 0x1F && b1 == 0x8B) return true
            if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
        }
        val checkLen = minOf(bytes.size, BINARY_CHECK_BYTES)
        var nulCount = 0
        var ctrlCount = 0
        for (i in 0 until checkLen) {
            val v = bytes[i].toInt() and 0xFF
            if (v == 0) {
                nulCount += 1
            } else if (v < 0x09 || (v in 0x0E..0x1F)) {
                ctrlCount += 1
            }
        }
        return nulCount > 0 || (checkLen >= 64 && ctrlCount.toDouble() / checkLen > 0.05)
    }

    /** Returns true when a title/line contains replacement glyphs, control chars, or obvious mojibake. */
    fun looksGarbled(text: String): Boolean {
        if (text.isBlank()) return false
        var bad = 0
        for (ch in text) {
            if (ch == REPLACEMENT_CHAR || (ch.code < 0x20 && ch != '\t' && ch != '\n' && ch != '\r')) {
                bad += 1
            }
        }
        return bad > 0
    }

    private fun detectBom(bytes: ByteArray): Pair<Charset, Int>? {
        if (bytes.size >= 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE && b2 == 0x00 && b3 == 0x00) {
                return Charset.forName("UTF-32LE") to 4
            }
            if (b0 == 0x00 && b1 == 0x00 && b2 == 0xFE && b3 == 0xFF) {
                return Charset.forName("UTF-32BE") to 4
            }
        }
        if (bytes.size >= 3) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            if (b0 == 0xEF && b1 == 0xBB && b2 == 0xBF) {
                return Charsets.UTF_8 to 3
            }
        }
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return Charsets.UTF_16LE to 2
            if (b0 == 0xFE && b1 == 0xFF) return Charsets.UTF_16BE to 2
        }
        return null
    }

    private fun decodeStrict(
        bytes: ByteArray,
        charset: Charset,
        allowTrailingPartial: Boolean = false,
    ): String? =
        runCatching {
            val decoder =
                charset
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
            val input = ByteBuffer.wrap(bytes)
            if (!allowTrailingPartial) {
                return@runCatching decoder.decode(input).toString()
            }
            val maxChars = (bytes.size * decoder.maxCharsPerByte()).toInt() + 1
            val out = java.nio.CharBuffer.allocate(maxChars)
            val result = decoder.decode(input, out, false)
            if (result.isError) return@runCatching null
            out.flip()
            out.toString()
        }.getOrNull()

    private fun decodeLenient(
        bytes: ByteArray,
        charset: Charset,
    ): String =
        runCatching {
            val decoder =
                charset
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPLACE)
                    .onUnmappableCharacter(CodingErrorAction.REPLACE)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrElse { String(bytes, Charsets.UTF_8) }

    private fun hasSuspiciousControlChars(text: String): Boolean {
        val len = minOf(text.length, BINARY_CHECK_BYTES)
        var bad = 0
        for (i in 0 until len) {
            val code = text[i].code
            if (code == REPLACEMENT_CHAR.code || (code < 0x20 && code != 0x09 && code != 0x0A && code != 0x0D)) {
                bad += 1
            }
        }
        return bad > 0
    }

    private fun scoreTextQuality(
        text: String,
        strict: Boolean,
    ): Double {
        if (text.isEmpty()) return Double.NEGATIVE_INFINITY
        var score = if (strict) 50.0 else -100.0
        for (ch in text) {
            val code = ch.code
            score +=
                when {
                    ch == REPLACEMENT_CHAR -> -10.0
                    code in 0x4E00..0x9FFF -> 2.0 // CJK Unified Ideographs
                    code in 0x3000..0x303F || code in 0xFF00..0xFFEF -> 1.8 // CJK punctuation / fullwidth
                    code in 0x3040..0x30FF -> 1.6 // Kana
                    code in 0xAC00..0xD7AF -> 1.6 // Hangul
                    code in 0x20..0x7E || ch == '\n' || ch == '\r' || ch == '\t' -> 1.0 // ASCII readable
                    code in 0xE000..0xF8FF -> -5.0 // Private use area
                    code < 0x20 || code in 0x7F..0x9F -> -8.0 // Control chars
                    else -> -0.5
                }
        }
        return score / text.length
    }
}
