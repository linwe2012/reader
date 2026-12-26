package com.linleon.reader.feature.tts

/**
 * Sanitizes book text before sending it to a speech synthesis engine so
 * quotation marks, CJK brackets, and decorative symbols are not read aloud
 * (for example, Chinese TTS engines pronouncing "“" as "双引号").
 */
object TtsTextSanitizer {
    // CJK & typographic quotes, book-title marks, and corner/lenticular brackets
    private val QUOTE_AND_BRACKET_CHARS =
        Regex("[“”‘’「」『』《》〈〉【】〔〕〖〗〝〞〟＂＇«»‹›\"`*_~#]")

    // Standalone or wrapping ASCII apostrophes (preserves contractions like don't / it's)
    private val NON_CONTRACTION_APOSTROPHE =
        Regex("(?<![\\p{L}\\p{N}])'|'(?![\\p{L}\\p{N}])")

    // Decorative runs (ellipses, em-dashes, horizontal rules)
    private val DECORATIVE_RUNS =
        Regex("(?:……+|…+|——+|—{2,}|-{2,}|={2,}|\\*{2,}|~{2,})")

    private val MULTI_WHITESPACE = Regex("\\s+")

    fun sanitizeForSpeech(text: String): String {
        if (text.isBlank()) return ""
        val withoutDecorative = DECORATIVE_RUNS.replace(text, " ")
        val withoutQuotes = QUOTE_AND_BRACKET_CHARS.replace(withoutDecorative, "")
        val withoutLooseApostrophes = NON_CONTRACTION_APOSTROPHE.replace(withoutQuotes, "")
        return MULTI_WHITESPACE.replace(withoutLooseApostrophes, " ").trim()
    }
}
