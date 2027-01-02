package com.linleon.reader.model

/** Per-book or global pure-text typography normalization options for TXT reading. */
data class TxtTypographyOptions(
    val autoReflowHardWraps: Boolean = true,
    val firstLineIndentCjk: Boolean = false,
    val fullWidthPunctuation: Boolean = false,
    val smartQuotes: Boolean = false,
    val cjkLatinSpacing: Boolean = false,
)

/**
 * Pure, zero-dependency typography transformer for plain-text books.
 * Handles hard-wrap reflow, CJK full-width punctuation, context-aware smart quotes,
 * Pangu CJK/Latin spacing, and optional CJK first-line indentation.
 */
object TxtTypographyTransformer {
    private const val CJK_INDENT = "\u3000\u3000"
    private const val MIN_REFLOW_COLS = 45
    private const val MAX_REFLOW_COLS = 110
    private const val SHORT_SENTENCE_END_COLS = 60

    private val CHINESE_HEADING_REGEX =
        Regex(
            "^(?:正文[ \\t\\u3000]*)?第[0-9一二三四五六七八九十百千万零〇两]+[章节回卷部篇集幕话].{0,60}$",
        )
    private val CHINESE_SPECIAL_HEADING_REGEX =
        Regex(
            "^(?:序章|序言|前言|引子|楔子|尾声|终章|大结局|后记|番外|外传|特别篇)(?:[ \\t\\u3000：:·—\\-].{0,40})?$",
        )
    private val ENGLISH_HEADING_REGEX =
        Regex(
            "^(?:chapter|part|book|prologue|epilogue|section|volume)\\b.{0,80}$",
            RegexOption.IGNORE_CASE,
        )
    private val MARKDOWN_HEADING_REGEX = Regex("^#{1,6}[ \\t]+\\S.*$")
    private val NUMBERED_ONLY_HEADING_REGEX = Regex("^\\d+[.、][ \\t]*$")
    private val MARKDOWN_LIST_REGEX = Regex("^(?:[-*+•][ \\t]+|\\d+[.)][ \\t]+)\\S.*$")
    private val DIVIDER_REGEX = Regex("^(?:[-=*_~─—·•＊＝－][ \\t]*){3,}$")

    private val DIALOGUE_OPEN_QUOTES = charArrayOf('"', '“', '「', '『')
    private val DIALOGUE_CLOSE_QUOTES = charArrayOf('"', '”', '」', '』')
    private val SENTENCE_END_CHARS = charArrayOf('.', '!', '?', '。', '！', '？', '…', '”', '」', '』', '"')
    private val QUOTE_FORCE_OPEN_PREDECESSORS =
        charArrayOf('(', '[', '{', '（', '【', '「', '『', '《', '“', '‘', '-', '—', '–', '：', ':', '，', ',')

    /**
     * Joins hard-wrapped prose lines (~45–90 columns) into logical paragraphs while preserving
     * blank lines, headings, Markdown list items, dialogue turns starting with quotes, and
     * short centered or divider lines.
     */
    fun reflowHardWrappedLines(
        lines: List<String>,
        isHeading: (String) -> Boolean = ::looksLikeHeading,
    ): List<String> {
        if (lines.isEmpty()) return emptyList()

        val result = ArrayList<String>(lines.size)
        val buffer = StringBuilder()
        var lastRawLine = ""
        var lastRawCols = 0
        var bufferStartedWithDialogue = false

        fun flushBuffer() {
            if (buffer.isNotEmpty()) {
                result += buffer.toString()
                buffer.setLength(0)
            }
            lastRawLine = ""
            lastRawCols = 0
            bufferStartedWithDialogue = false
        }

        for (rawLine in lines) {
            if (rawLine.isBlank()) {
                flushBuffer()
                result += ""
                continue
            }

            val trimmed = rawLine.trim()
            val preservedStandalone =
                isHeading(trimmed) ||
                    isDividerLine(trimmed) ||
                    isCenteredShortLine(rawLine, trimmed)
            if (preservedStandalone) {
                flushBuffer()
                result += rawLine
                continue
            }

            if (isMarkdownListItem(trimmed)) {
                flushBuffer()
                result += rawLine
                continue
            }

            val startsWithDialogue = trimmed.first() in DIALOGUE_OPEN_QUOTES
            val hasParagraphIndent = startsWithParagraphIndent(rawLine)

            if (buffer.isEmpty()) {
                buffer.append(rawLine.trimEnd())
                lastRawLine = trimmed
                lastRawCols = visualWidth(trimmed)
                bufferStartedWithDialogue = startsWithDialogue
                continue
            }

            val shouldJoin =
                !startsWithDialogue &&
                    !hasParagraphIndent &&
                    shouldJoinWithPrevious(
                        prevTrimmed = lastRawLine,
                        prevCols = lastRawCols,
                        prevStartedWithDialogue = bufferStartedWithDialogue,
                        nextTrimmed = trimmed,
                    )

            if (shouldJoin) {
                appendJoined(buffer, lastRawLine, trimmed)
                lastRawLine = trimmed
                lastRawCols = visualWidth(trimmed)
            } else {
                flushBuffer()
                buffer.append(rawLine.trimEnd())
                lastRawLine = trimmed
                lastRawCols = visualWidth(trimmed)
                bufferStartedWithDialogue = startsWithDialogue
            }
        }

        flushBuffer()
        return result
    }

    /**
     * Converts ASCII `, . ! ? : ; ( )` adjacent to CJK characters into full-width equivalents
     * without altering numbers (e.g. `3.14`, `1,000`, `12:30`), URLs, or pure English sentences.
     */
    fun normalizeFullWidthPunctuation(text: String): String {
        if (text.isEmpty()) return text
        val urlRanges = findUrlRanges(text)
        val out = StringBuilder(text.length)
        val parenStack = ArrayDeque<Boolean>()

        for (i in text.indices) {
            val ch = text[i]
            if (isInRanges(i, urlRanges)) {
                out.append(ch)
                continue
            }

            val prev = if (i > 0) text[i - 1] else null
            val next = if (i + 1 < text.length) text[i + 1] else null
            val nearCjk = isCjkOrFullWidthPunct(prev) || isCjkOrFullWidthPunct(next)

            when (ch) {
                '(' -> {
                    val convert = nearCjk
                    parenStack.addLast(convert)
                    out.append(if (convert) '（' else '(')
                }

                ')' -> {
                    val matchedOpenConverted = if (parenStack.isNotEmpty()) parenStack.removeLast() else false
                    val convert = matchedOpenConverted || nearCjk
                    out.append(if (convert) '）' else ')')
                }

                ',' -> {
                    val insideNumber = prev?.isDigit() == true && next?.isDigit() == true
                    out.append(if (nearCjk && !insideNumber) '，' else ch)
                }

                '.' -> {
                    val insideNumber = prev?.isDigit() == true && next?.isDigit() == true
                    val insideAsciiToken = isAsciiAlphaNum(prev) && isAsciiAlphaNum(next)
                    val isEllipsis = prev == '.' || next == '.'
                    out.append(if (nearCjk && !insideNumber && !insideAsciiToken && !isEllipsis) '。' else ch)
                }

                '!' -> out.append(if (nearCjk) '！' else ch)
                '?' -> out.append(if (nearCjk) '？' else ch)

                ':' -> {
                    val insideTime = prev?.isDigit() == true && next?.isDigit() == true
                    out.append(if (nearCjk && !insideTime) '：' else ch)
                }

                ';' -> out.append(if (nearCjk) '；' else ch)
                else -> out.append(ch)
            }
        }

        return out.toString()
    }

    /**
     * Converts straight `"` and `'` quotes into context-aware curly `“”` and `‘’` quotes,
     * keeping apostrophes inside English contractions and plural possessives as `’`.
     */
    fun convertSmartQuotes(text: String): String {
        if (text.isEmpty() || (!text.contains('"') && !text.contains('\''))) return text
        val out = StringBuilder(text.length)
        var doubleOpen = false
        var singleOpen = false

        for (i in text.indices) {
            val ch = text[i]
            val prev = if (i > 0) text[i - 1] else null
            val next = if (i + 1 < text.length) text[i + 1] else null

            when (ch) {
                '"' -> {
                    if (shouldForceOpenQuote(prev, next)) {
                        doubleOpen = false
                    }
                    if (!doubleOpen) {
                        out.append('“')
                        doubleOpen = true
                    } else {
                        out.append('”')
                        doubleOpen = false
                    }
                }

                '\'' -> {
                    val isContraction = isAsciiAlphaNum(prev) && isAsciiAlphaNum(next)
                    val isTrailingPossessive =
                        !singleOpen &&
                            (prev == 's' || prev == 'S') &&
                            (next == null || next.isWhitespace() || !isAsciiAlphaNum(next))
                    if (isContraction || isTrailingPossessive) {
                        out.append('’')
                    } else {
                        if (shouldForceOpenQuote(prev, next)) {
                            singleOpen = false
                        }
                        if (!singleOpen) {
                            out.append('‘')
                            singleOpen = true
                        } else {
                            out.append('’')
                            singleOpen = false
                        }
                    }
                }

                else -> out.append(ch)
            }
        }

        return out.toString()
    }

    /**
     * Inserts a single ASCII space between CJK ideographs/kana/hangul and ASCII letters or digits
     * (Pangu spacing). Idempotent when whitespace already exists and skips URL spans.
     */
    fun applyCjkLatinSpacing(text: String): String {
        if (text.length < 2) return text
        val urlRanges = findUrlRanges(text)
        val out = StringBuilder(text.length + 8)

        for (i in text.indices) {
            val ch = text[i]
            if (i > 0 && !isInRanges(i, urlRanges) && !isInRanges(i - 1, urlRanges)) {
                val prev = text[i - 1]
                val needsSpace =
                    (isCjkLetter(prev) && isAsciiAlphaNum(ch)) ||
                        (isAsciiAlphaNum(prev) && isCjkLetter(ch))
                if (needsSpace) {
                    out.append(' ')
                }
            }
            out.append(ch)
        }

        return out.toString()
    }

    /** Applies enabled inline typography options from [options] to a single line of text. */
    fun transformLine(
        text: String,
        options: TxtTypographyOptions,
    ): String {
        if (text.isEmpty()) return text
        var result = text
        if (options.fullWidthPunctuation) {
            result = normalizeFullWidthPunctuation(result)
        }
        if (options.smartQuotes) {
            result = convertSmartQuotes(result)
        }
        if (options.cjkLatinSpacing) {
            result = applyCjkLatinSpacing(result)
        }
        if (options.firstLineIndentCjk && shouldIndentCjkLine(result)) {
            result = CJK_INDENT + result
        }
        return result
    }

    /** Returns true when [sample] contains at least 5 CJK ideographs or >= 10% CJK non-whitespace chars. */
    fun looksLikeCjkText(sample: String): Boolean {
        if (sample.isEmpty()) return false
        var cjkCount = 0
        var nonWhitespaceCount = 0
        for (ch in sample) {
            if (!ch.isWhitespace()) {
                nonWhitespaceCount += 1
                if (isCjkIdeograph(ch)) {
                    cjkCount += 1
                    if (cjkCount >= 5) return true
                }
            }
        }
        return nonWhitespaceCount > 0 && cjkCount.toDouble() / nonWhitespaceCount >= 0.10
    }

    internal fun looksLikeHeading(trimmed: String): Boolean {
        if (trimmed.isEmpty() || trimmed.length > 90) return false
        return MARKDOWN_HEADING_REGEX.matches(trimmed) ||
            CHINESE_HEADING_REGEX.matches(trimmed) ||
            CHINESE_SPECIAL_HEADING_REGEX.matches(trimmed) ||
            ENGLISH_HEADING_REGEX.matches(trimmed) ||
            NUMBERED_ONLY_HEADING_REGEX.matches(trimmed)
    }

    private fun isDividerLine(trimmed: String): Boolean = DIVIDER_REGEX.matches(trimmed)

    private fun isMarkdownListItem(trimmed: String): Boolean = MARKDOWN_LIST_REGEX.matches(trimmed)

    private fun isCenteredShortLine(
        rawLine: String,
        trimmed: String,
    ): Boolean {
        if (trimmed.length > 40) return false
        var leadingSpaces = 0
        for (ch in rawLine) {
            when (ch) {
                ' ' -> leadingSpaces += 1
                '\t' -> leadingSpaces += 4
                else -> break
            }
        }
        return leadingSpaces >= 6
    }

    private fun startsWithParagraphIndent(rawLine: String): Boolean =
        rawLine.startsWith(CJK_INDENT) ||
            rawLine.startsWith("    ") ||
            rawLine.startsWith('\t')

    private fun shouldJoinWithPrevious(
        prevTrimmed: String,
        prevCols: Int,
        prevStartedWithDialogue: Boolean,
        nextTrimmed: String,
    ): Boolean {
        if (prevCols < MIN_REFLOW_COLS || prevCols > MAX_REFLOW_COLS) return false
        val lastChar = prevTrimmed.last()
        if (prevStartedWithDialogue && lastChar in DIALOGUE_CLOSE_QUOTES) return false
        val endsSentence = lastChar in SENTENCE_END_CHARS
        if (endsSentence && prevCols <= SHORT_SENTENCE_END_COLS) return false
        if (nextTrimmed.isEmpty()) return false
        return true
    }

    private fun appendJoined(
        buffer: StringBuilder,
        prevTrimmed: String,
        nextTrimmed: String,
    ) {
        val lastChar = prevTrimmed.last()
        val firstChar = nextTrimmed.first()
        val omitSpace =
            isCjkOrFullWidthPunct(lastChar) ||
                isCjkOrFullWidthPunct(firstChar)
        if (!omitSpace && buffer.isNotEmpty() && !buffer.last().isWhitespace()) {
            buffer.append(' ')
        }
        buffer.append(nextTrimmed)
    }

    private fun shouldIndentCjkLine(line: String): Boolean {
        if (line.isBlank()) return false
        if (line.first().isWhitespace()) return false
        val trimmed = line.trim()
        if (looksLikeHeading(trimmed) || isDividerLine(trimmed) || isMarkdownListItem(trimmed)) return false
        return looksLikeCjkText(trimmed)
    }

    private fun shouldForceOpenQuote(
        prev: Char?,
        next: Char?,
    ): Boolean {
        if (prev == null || prev.isWhitespace()) return true
        if ((prev == ',' || prev == '，') && (next == null || next.isWhitespace())) return false
        return prev in QUOTE_FORCE_OPEN_PREDECESSORS
    }

    private fun visualWidth(text: String): Int {
        var width = 0
        for (ch in text) {
            width += if (isWideChar(ch)) 2 else 1
        }
        return width
    }

    private fun isWideChar(ch: Char): Boolean {
        val code = ch.code
        return code in 0x1100..0x115F ||
            code in 0x2E80..0x303E ||
            code in 0x3040..0xA4CF ||
            code in 0xAC00..0xD7A3 ||
            code in 0xF900..0xFAFF ||
            code in 0xFE10..0xFE6F ||
            code in 0xFF00..0xFF60 ||
            code in 0xFFE0..0xFFE6
    }

    private fun isCjkIdeograph(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF ||
            code in 0x3400..0x4DBF ||
            code in 0xF900..0xFAFF
    }

    private fun isCjkLetter(ch: Char): Boolean {
        val code = ch.code
        return isCjkIdeograph(ch) ||
            code in 0x3040..0x30FF ||
            code in 0xAC00..0xD7AF
    }

    private fun isCjkOrFullWidthPunct(ch: Char?): Boolean {
        if (ch == null) return false
        val code = ch.code
        return isCjkLetter(ch) ||
            code in 0x3000..0x303F ||
            code in 0xFF00..0xFFEF ||
            ch == '“' ||
            ch == '”' ||
            ch == '‘' ||
            ch == '’' ||
            ch == '—' ||
            ch == '…'
    }

    private fun isAsciiAlphaNum(ch: Char?): Boolean = ch != null && (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9')

    private fun findUrlRanges(text: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var i = 0
        while (i < text.length) {
            val isScheme =
                text.startsWith("https://", startIndex = i, ignoreCase = true) ||
                    text.startsWith("http://", startIndex = i, ignoreCase = true) ||
                    text.startsWith("ftp://", startIndex = i, ignoreCase = true) ||
                    text.startsWith("www.", startIndex = i, ignoreCase = true)
            if (isScheme) {
                var end = i
                while (end < text.length && !isUrlTerminator(text[end])) {
                    end += 1
                }
                while (end > i && text[end - 1] in charArrayOf('.', ',', '!', '?', ':', ';')) {
                    end -= 1
                }
                if (end > i) {
                    ranges += i until end
                    i = end
                    continue
                }
            }
            i += 1
        }
        return ranges
    }

    private fun isUrlTerminator(ch: Char): Boolean =
        ch.isWhitespace() || isCjkOrFullWidthPunct(ch) || ch == '"' || ch == '\'' || ch == '<' || ch == '>'

    private fun isInRanges(
        index: Int,
        ranges: List<IntRange>,
    ): Boolean {
        for (range in ranges) {
            if (index in range) return true
        }
        return false
    }
}
