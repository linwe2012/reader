package com.linleon.reader.feature.tts

/**
 * Sanitizes book text before sending it to a speech synthesis engine so
 * combined punctuation (e.g. `?!`, `!?`, `？！`), stray braces, quotation marks,
 * CJK brackets, and decorative symbols are not read aloud literally
 * (for example, TTS engines pronouncing "“" as "双引号" or "{?!}" as "question mark exclamation").
 */
object TtsTextSanitizer {
    // Unicode interrobang / combined exclamation-question glyphs
    private val UNICODE_QUESTION_COMBINED = Regex("[⁉⁈‽⁇]+")
    private val UNICODE_EXCLAMATION_COMBINED = Regex("‼+")

    // Punctuation-only brace/bracket wrappers like {?!}, [!], （？）
    private val PUNCTUATION_ONLY_WRAPPERS =
        Regex("[{\\[（(]\\s*[?？!！.,，。…·\\-_~]+\\s*[}\\]）)]")

    // Stray curly braces (often read aloud by TTS engines as "left/right brace")
    private val STRAY_CURLY_BRACES = Regex("[{}｛｝]")

    // Combined or repeated question/exclamation marks (ASCII & full-width)
    private val COMBINED_Q_EXCLAIM = Regex("[?？!！]{2,}")

    // CJK & typographic quotes, book-title marks, and corner/lenticular/square/curly brackets
    private val QUOTE_AND_BRACKET_CHARS =
        Regex("[“”‘’「」『』《》〈〉【】〔〕〖〗〝〞〟＂＇«»‹›\"`*_~#\\[\\]{}［］｛｝]")

    // Standalone or wrapping ASCII apostrophes (preserves contractions like don't / it's)
    private val NON_CONTRACTION_APOSTROPHE =
        Regex("(?<![\\p{L}\\p{N}])'|'(?![\\p{L}\\p{N}])")

    // Decorative runs (ellipses, em-dashes, horizontal rules)
    private val DECORATIVE_RUNS =
        Regex("(?:……+|…+|——+|—{2,}|-{2,}|={2,}|\\*{2,}|~{2,})")

    private val MULTI_WHITESPACE = Regex("\\s+")

    /**
     * Always-on baseline normalization that collapses combined/repeated punctuation
     * (`?!`, `!?`, `？！`, `！？`, `??`, `!!`, `⁉`, `⁈`) and strips stray curly braces
     * so TTS engines never speak punctuation names aloud while preserving normal prosody.
     */
    fun normalizePunctuationForSpeech(text: String): String {
        if (text.isBlank()) return ""
        val withoutPunctWrappers = PUNCTUATION_ONLY_WRAPPERS.replace(text, " ")
        val withoutBraces = STRAY_CURLY_BRACES.replace(withoutPunctWrappers, "")
        val normalizedUnicodeQ = UNICODE_QUESTION_COMBINED.replace(withoutBraces, "?")
        val normalizedUnicodeEx = UNICODE_EXCLAMATION_COMBINED.replace(normalizedUnicodeQ, "!")
        val collapsedRuns =
            COMBINED_Q_EXCLAIM.replace(normalizedUnicodeEx) { match ->
                val raw = match.value
                val isFullWidth = raw.any { it == '？' || it == '！' }
                val hasQuestion = raw.any { it == '?' || it == '？' }
                when {
                    isFullWidth && hasQuestion -> "？"
                    isFullWidth -> "！"
                    hasQuestion -> "?"
                    else -> "!"
                }
            }
        return MULTI_WHITESPACE.replace(collapsedRuns, " ").trim()
    }

    fun sanitizeForSpeech(text: String): String {
        if (text.isBlank()) return ""
        val normalized = normalizePunctuationForSpeech(text)
        val withoutDecorative = DECORATIVE_RUNS.replace(normalized, " ")
        val withoutQuotes = QUOTE_AND_BRACKET_CHARS.replace(withoutDecorative, "")
        val withoutLooseApostrophes = NON_CONTRACTION_APOSTROPHE.replace(withoutQuotes, "")
        return MULTI_WHITESPACE.replace(withoutLooseApostrophes, " ").trim()
    }
}
