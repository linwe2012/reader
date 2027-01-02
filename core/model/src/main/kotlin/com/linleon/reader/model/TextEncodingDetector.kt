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

/** Result of detecting the encoding of a TXT/Markdown byte sample. */
data class DetectedCharset(
    val charset: Charset,
    val bomOffset: Int = 0,
    val isBinary: Boolean = false,
)

/** Ranked charset decoding candidate with quality score and a short readable preview. */
data class CharsetCandidate(
    val charsetName: String,
    val score: Double,
    val strictValid: Boolean,
    val preview: String,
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

    private val rankingCharsets =
        listOf(
            "UTF-8",
            "GB18030",
            "GBK",
            "Big5",
            "Shift_JIS",
            "EUC-KR",
            "windows-1252",
            "UTF-16LE",
            "UTF-16BE",
        )

    // ~220 high-frequency Simplified and Traditional Chinese characters for legacy CJK disambiguation.
    private val commonChineseChars: Set<Char> =
        (
            "的是在了不和有大这主中人上为们地个用工时要动国产以我到他会作来分生对于学下级就年阶义发成部民可出能方进同行面说种过命度革" +
                "而多后自已也经法然由看没还只当着从把那它你或吧吗啊呢哦嗯之乎者也给让被再问想知" +
                "书门间车长风马鸟鱼龙东买卖钱电飞机运军农历压厂广应废强当录归户报担拟择拥损换敌断显杂条构标检欢气灭灾环画疗监离积称竞筑筹" +
                "紧线练组细结统续维编节观规觉认议记讲许论设访证评识诉词译试诗该语误调谈课谁现样关爱听写读话谢请" +
                "題現實樣這們說來過經國學時開關問沒還對會發動成進後裡產種見將話謝請愛聽寫讀書門間車長風馬鳥魚龍東買賣錢電飛機運軍農歷壓廠廣" +
                "應廢強當錄歸戶報擔擬擇擁損換敵斷顯雜條構標檢歡氣滅災環畫療監離積稱競築籌緊線練組細結給統續維編節觀規覺認議記講許論設訪證" +
                "評識訴詞譯試詩該語誤調談課誰"
        ).toSet()

    private val commonCjkPunctuation: Set<Char> =
        "，。！？、；：“”「」『』《》〈〉（）—…·【】".toSet()

    private val mojibakeChars: Set<Char> =
        "锟斤拷烫屯嚜賲鐠鍨鎻鑻獢綔鍞".toSet()

    /**
     * Detects the most likely charset from a leading sample without requiring the full file in RAM.
     * When [hasMoreBytes] is true, a trailing partial multibyte sequence at the sample boundary is
     * tolerated so strict validation does not falsely reject valid UTF-8 or GB18030 streams.
     */
    fun detectCharset(
        sample: ByteArray,
        hasMoreBytes: Boolean = false,
    ): DetectedCharset {
        if (sample.isEmpty()) return DetectedCharset(Charsets.UTF_8)

        detectBom(sample)?.let { (charset, offset) ->
            return DetectedCharset(charset = charset, bomOffset = offset)
        }

        if (looksBinary(sample)) {
            return DetectedCharset(charset = Charsets.UTF_8, isBinary = true)
        }

        val checkLen = minOf(sample.size, SAMPLE_BYTES)
        val probe = if (checkLen == sample.size) sample else sample.copyOf(checkLen)
        val allowTrailing = hasMoreBytes || checkLen < sample.size

        decodeStrict(probe, Charsets.UTF_8, allowTrailingPartial = allowTrailing)?.let { utf8 ->
            if (!hasSuspiciousControlChars(utf8)) {
                return DetectedCharset(Charsets.UTF_8)
            }
        }

        var bestCharset: Charset = Charsets.UTF_8
        var bestScore = Double.NEGATIVE_INFINITY

        for (name in candidateCharsets) {
            val charset = runCatching { Charset.forName(name) }.getOrNull() ?: continue
            val strictDecoded = decodeStrict(probe, charset, allowTrailingPartial = allowTrailing)
            val sampleDecoded = strictDecoded ?: decodeLenient(probe, charset)
            val score = scoreTextQuality(sampleDecoded, strict = strictDecoded != null)
            if (score > bestScore) {
                bestScore = score
                bestCharset = charset
            }
        }

        return DetectedCharset(bestCharset)
    }

    /**
     * Ranks supported encodings from best to worst for [sample], returning each candidate's
     * quality score, strict-decodability flag, and a trimmed single-line [previewChars] preview.
     */
    fun rankCharsets(
        sample: ByteArray,
        hasMoreBytes: Boolean = true,
        previewChars: Int = 80,
    ): List<CharsetCandidate> {
        val maxPreview = previewChars.coerceAtLeast(0)
        if (sample.isEmpty()) {
            return rankingCharsets.map { name ->
                CharsetCandidate(
                    charsetName = name,
                    score = if (name == "UTF-8") 2.0 else 0.0,
                    strictValid = true,
                    preview = "",
                )
            }
        }

        val bom = detectBom(sample)
        val checkLen = minOf(sample.size, SAMPLE_BYTES)
        val probe = if (checkLen == sample.size) sample else sample.copyOf(checkLen)
        val allowTrailing = hasMoreBytes || checkLen < sample.size
        val probeIsAscii = isPureAscii(probe)
        val probeValidUtf8 =
            !probeIsAscii &&
                decodeStrict(probe, Charsets.UTF_8, allowTrailingPartial = allowTrailing)
                    ?.let { !hasSuspiciousControlChars(it) } == true
        val looksLikeBomlessUtf16 = bom == null && hasAlternatingNullPattern(probe)

        val candidates = ArrayList<CharsetCandidate>(rankingCharsets.size)
        for (name in rankingCharsets) {
            val charset = runCatching { Charset.forName(name) }.getOrNull() ?: continue
            val bomMatches = bom != null && bom.first.name().equals(charset.name(), ignoreCase = true)
            val dataOffset = if (bomMatches) bom!!.second else 0
            val decodeBytes =
                if (dataOffset > 0) {
                    probe.copyOfRange(dataOffset, probe.size)
                } else {
                    probe
                }
            val strictDecoded = decodeStrict(decodeBytes, charset, allowTrailingPartial = allowTrailing)
            val decoded = strictDecoded ?: decodeLenient(decodeBytes, charset)
            var score = scoreTextQuality(decoded, strict = strictDecoded != null)
            if (bomMatches) {
                score += 100.0
            } else if ((name == "UTF-16LE" || name == "UTF-16BE") && !looksLikeBomlessUtf16) {
                if (probeIsAscii || probeValidUtf8) {
                    score -= 6.0
                } else {
                    score -= 2.0
                }
            }
            candidates +=
                CharsetCandidate(
                    charsetName = name,
                    score = score,
                    strictValid = strictDecoded != null,
                    preview = buildPreview(decoded, maxPreview),
                )
        }

        return candidates.sortedByDescending { it.score }
    }

    /** Returns true if [bytes] contains only 7-bit ASCII bytes (0x00..0x7F). */
    fun isPureAscii(
        bytes: ByteArray,
        length: Int = bytes.size,
    ): Boolean {
        val end = minOf(bytes.size, length)
        for (i in 0 until end) {
            if ((bytes[i].toInt() and 0x80) != 0) return false
        }
        return true
    }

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

        val detected = detectCharset(bytes, hasMoreBytes = false)
        val finalDecoded = decodeLenient(bytes, detected.charset)
        return DecodedText(text = finalDecoded, charsetName = detected.charset.name())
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

    private fun hasAlternatingNullPattern(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        var evenNulls = 0
        var oddNulls = 0
        var pairs = 0
        var i = 0
        while (i + 1 < bytes.size) {
            if (bytes[i] == 0.toByte()) evenNulls += 1
            if (bytes[i + 1] == 0.toByte()) oddNulls += 1
            pairs += 1
            i += 2
        }
        return pairs > 0 && (evenNulls.toDouble() / pairs > 0.3 || oddNulls.toDouble() / pairs > 0.3)
    }

    private fun buildPreview(
        text: String,
        maxChars: Int,
    ): String {
        if (maxChars == 0 || text.isEmpty()) return ""
        val out = StringBuilder(minOf(text.length, maxChars))
        var pendingSpace = false
        for (ch in text) {
            if (ch == '\uFEFF') continue
            if (ch.isWhitespace()) {
                if (out.isNotEmpty()) pendingSpace = true
                continue
            }
            if (pendingSpace) {
                if (out.length >= maxChars) break
                out.append(' ')
                pendingSpace = false
            }
            out.append(ch)
            if (out.length >= maxChars) break
        }
        return out.toString().trim()
    }

    private fun scoreTextQuality(
        text: String,
        strict: Boolean,
    ): Double {
        if (text.isEmpty()) return Double.NEGATIVE_INFINITY
        var score = 0.0
        for (ch in text) {
            val code = ch.code
            score +=
                when {
                    ch == REPLACEMENT_CHAR -> -12.0
                    ch in mojibakeChars -> -6.0
                    ch in commonChineseChars -> 4.5 // High-frequency Simplified/Traditional CJK
                    ch in commonCjkPunctuation -> 3.5 // Common CJK punctuation
                    code in 0x4E00..0x9FFF -> 1.8 // Other CJK Unified Ideographs
                    code in 0x3000..0x303F || code in 0xFF00..0xFFEF -> 1.6 // CJK punctuation / fullwidth
                    code in 0x3040..0x30FF -> 2.4 // Kana
                    code in 0xAC00..0xD7AF -> 2.4 // Hangul
                    code in 0x20..0x7E || ch == '\n' || ch == '\r' || ch == '\t' -> 1.0 // ASCII readable
                    code in 0xE000..0xF8FF -> -8.0 // Private use area
                    code < 0x20 || code in 0x7F..0x9F -> -10.0 // Control chars
                    else -> -1.0
                }
        }
        val strictAdjustment = if (strict) 2.0 else -4.0
        return (score / text.length) + strictAdjustment
    }
}
