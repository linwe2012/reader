package com.linleon.reader.feature.reader.lookup

import android.icu.text.BreakIterator
import java.util.Locale

/**
 * Zero-overhead word segmentation helper backed by Android's built-in ICU [BreakIterator].
 * Splits unspaced CJK sentences (and mixed text) into selectable word chips so users can tap
 * an individual word when the OS selector grabs an entire clause or sentence.
 */
object WordSegmentation {
    private const val MAX_CHIPS = 12
    private const val MIN_SEGMENT_LEN_FOR_CHIPS = 4
    private const val MAX_SENTENCE_LEN = 96

    private val FILLER_CHARS =
        setOf(
            "的",
            "了",
            "在",
            "是",
            "着",
            "过",
            "和",
            "与",
            "也",
            "都",
            "就",
            "很",
            "把",
            "被",
            "给",
            "让",
            "到",
            "从",
            "对",
            "个",
            "们",
            "之",
            "而",
            "或",
            "但",
            "并",
        )

    /** Returns deduplicated word tokens for [text] when it looks like a multi-word CJK/mixed phrase. */
    fun extractWordChips(
        text: String,
        locale: Locale = Locale.SIMPLIFIED_CHINESE,
        maxChips: Int = MAX_CHIPS,
    ): List<String> {
        val clean = text.trim()
        if (clean.length < MIN_SEGMENT_LEN_FOR_CHIPS || clean.length > MAX_SENTENCE_LEN) return emptyList()
        val hasCjk = clean.any(::isCjkChar)
        if (!hasCjk) return emptyList()

        val iterator = BreakIterator.getWordInstance(locale)
        iterator.setText(clean)
        val result = linkedSetOf<String>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE && result.size < maxChips) {
            val token = clean.substring(start, end).trim()
            if (isUsefulToken(token, clean)) {
                result.add(token)
            }
            start = end
            end = iterator.next()
        }
        return if (result.size >= 2) result.toList() else emptyList()
    }

    private fun isUsefulToken(
        token: String,
        fullText: String,
    ): Boolean {
        if (token.isEmpty() || token == fullText) return false
        if (token.all { !it.isLetterOrDigit() }) return false
        if (token.length == 1 && token in FILLER_CHARS) return false
        return true
    }

    private fun isCjkChar(ch: Char): Boolean {
        val block = Character.UnicodeBlock.of(ch)
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
            block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA
    }
}
