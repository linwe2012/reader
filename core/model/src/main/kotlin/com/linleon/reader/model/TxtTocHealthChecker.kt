package com.linleon.reader.model

/** Lightweight TXT chapter heading keyed by 0-based [lineIndex] and normalized reading [progression]. */
data class TextHeading(
    val lineIndex: Int,
    val title: String,
    val level: Int = 2,
    val progression: Double = 0.0,
)

/** Classification of structural anomalies detected in a TXT book's table of contents. */
enum class TocIssueKind {
    MISSING_RANGE,
    DUPLICATE_CHAPTER,
    SHORT_STUB,
}

/** Single TOC anomaly pointing at the offending heading and line span for quick inspection or AI gap scan. */
data class TocHealthIssue(
    val kind: TocIssueKind,
    val headingIndex: Int,
    val title: String,
    val detail: String,
    val expectedNumber: Int? = null,
    val actualNumber: Int? = null,
    val startLine: Int,
    val endLine: Int,
)

/** Summary report produced by [TxtTocHealthChecker.analyze]. */
data class TocHealthReport(
    val totalHeadings: Int,
    val issues: List<TocHealthIssue>,
) {
    val isHealthy: Boolean get() = issues.isEmpty()
}

/**
 * Pure, zero-dependency analyzer for TXT tables of contents.
 * Flags skipped chapter numbers, consecutive/nearby duplicate chapters or titles,
 * and unusually short stub chapters between consecutive headings.
 */
object TxtTocHealthChecker {
    private const val DUPLICATE_LOOKBACK_WINDOW = 5
    private const val MIN_LINES_BETWEEN_HEADINGS = 2

    private enum class ChapterScope {
        VOLUME,
        CHAPTER,
    }

    private data class ParsedChapterRef(
        val scope: ChapterScope,
        val number: Int,
    )

    private val CHINESE_SECTION_REGEX =
        Regex("(?:正文[ \\t\\u3000]*)?第[ \\t\\u3000]*([0-9一二三四五六七八九十百千万零〇两]+)[ \\t\\u3000]*([章节回卷部篇集幕话])")
    private val CHINESE_BARE_VOLUME_REGEX =
        Regex("^[ \\t\\u3000]*卷[ \\t\\u3000]*([0-9一二三四五六七八九十百千万零〇两]+)(?:$|[ \\t\\u3000：:\\-—·、.])")
    private val ENGLISH_CHAPTER_REGEX =
        Regex("^[ \\t]*(chapter|part|book|volume|vol\\.?|section)[ \\t]+(\\d+)\\b", RegexOption.IGNORE_CASE)
    private val LEADING_NUMBER_REGEX =
        Regex("^[ \\t]*(\\d+)[.、:：)](?!\\d)")
    private val TITLE_NORMALIZE_REGEX = Regex("[\\s\\p{Punct}\\u3000，。！？、；：（）「」『』【】《》—…·]+")

    private val CHINESE_DIGITS =
        mapOf(
            '零' to 0,
            '〇' to 0,
            '一' to 1,
            '二' to 2,
            '两' to 2,
            '三' to 3,
            '四' to 4,
            '五' to 5,
            '六' to 6,
            '七' to 7,
            '八' to 8,
            '九' to 9,
        )

    private val CHINESE_UNITS =
        mapOf(
            '十' to 10,
            '百' to 100,
            '千' to 1_000,
        )

    /** Analyzes [headings] (sorted or unsorted) across a book of [totalLines] lines. */
    fun analyze(
        headings: List<TextHeading>,
        totalLines: Int,
    ): TocHealthReport {
        if (headings.isEmpty()) {
            return TocHealthReport(totalHeadings = 0, issues = emptyList())
        }

        val issues = mutableListOf<TocHealthIssue>()
        val recentRefs = ArrayDeque<Triple<Int, TextHeading, ParsedChapterRef?>>()
        val lastByScope = mutableMapOf<ChapterScope, Pair<TextHeading, Int>>()
        var chapterResetPending = false

        for (index in headings.indices) {
            val heading = headings[index]
            val parsed = parseChapterRef(heading.title)
            val normalizedTitle = normalizeTitle(heading.title)

            // 1. Short / empty stub chapter check against the next consecutive heading.
            if (index + 1 < headings.size) {
                val nextHeading = headings[index + 1]
                val bodyLines = (nextHeading.lineIndex - heading.lineIndex - 1).coerceAtLeast(0)
                if (bodyLines < MIN_LINES_BETWEEN_HEADINGS) {
                    issues +=
                        TocHealthIssue(
                            kind = TocIssueKind.SHORT_STUB,
                            headingIndex = index,
                            title = heading.title,
                            detail = "Only $bodyLines line(s) before next heading",
                            startLine = heading.lineIndex,
                            endLine = nextHeading.lineIndex,
                        )
                }
            }

            if (parsed?.scope == ChapterScope.VOLUME) {
                val prevVolume = lastByScope[ChapterScope.VOLUME]
                if (prevVolume != null && parsed.number != prevVolume.second) {
                    chapterResetPending = true
                }
            }

            // 2. Duplicate chapter number or normalized title within lookback window.
            var flaggedDuplicate = false
            for ((_, prevHeading, prevRef) in recentRefs.asReversed()) {
                val sameVolumeReset =
                    chapterResetPending &&
                        parsed?.scope == ChapterScope.CHAPTER &&
                        parsed.number == 1 &&
                        prevRef?.scope == ChapterScope.CHAPTER &&
                        prevRef.number == 1
                if (sameVolumeReset) continue

                val sameNumber =
                    parsed != null &&
                        prevRef != null &&
                        parsed.scope == prevRef.scope &&
                        parsed.number == prevRef.number
                val sameTitle =
                    normalizedTitle.isNotEmpty() &&
                        normalizedTitle == normalizeTitle(prevHeading.title) &&
                        (parsed == null || prevRef == null || parsed.scope == prevRef.scope)

                if (sameNumber || sameTitle) {
                    val detail =
                        if (sameNumber) {
                            "Duplicate ${parsed!!.scope.name.lowercase()} number ${parsed.number}"
                        } else {
                            "Duplicate heading title matching line ${prevHeading.lineIndex}"
                        }
                    issues +=
                        TocHealthIssue(
                            kind = TocIssueKind.DUPLICATE_CHAPTER,
                            headingIndex = index,
                            title = heading.title,
                            detail = detail,
                            expectedNumber = if (sameNumber) parsed!!.number + 1 else null,
                            actualNumber = parsed?.number,
                            startLine = prevHeading.lineIndex,
                            endLine = heading.lineIndex,
                        )
                    flaggedDuplicate = true
                    break
                }
            }

            // 3. Skipped chapter number range within the same scope.
            if (parsed != null) {
                val previous = lastByScope[parsed.scope]
                val isVolumeReset = chapterResetPending && parsed.scope == ChapterScope.CHAPTER && parsed.number == 1
                if (!flaggedDuplicate && !isVolumeReset && previous != null) {
                    val (prevHeading, prevNumber) = previous
                    if (parsed.number > prevNumber + 1) {
                        val expected = prevNumber + 1
                        val missingEnd = parsed.number - 1
                        val detail =
                            if (expected == missingEnd) {
                                "Missing ${parsed.scope.name.lowercase()} $expected"
                            } else {
                                "Missing ${parsed.scope.name.lowercase()}s $expected..$missingEnd"
                            }
                        issues +=
                            TocHealthIssue(
                                kind = TocIssueKind.MISSING_RANGE,
                                headingIndex = index,
                                title = heading.title,
                                detail = detail,
                                expectedNumber = expected,
                                actualNumber = parsed.number,
                                startLine = prevHeading.lineIndex,
                                endLine = heading.lineIndex,
                            )
                    }
                }
                if (parsed.scope == ChapterScope.CHAPTER) {
                    chapterResetPending = false
                }
                lastByScope[parsed.scope] = heading to parsed.number
            }

            recentRefs.addLast(Triple(index, heading, parsed))
            while (recentRefs.size > DUPLICATE_LOOKBACK_WINDOW) {
                recentRefs.removeFirst()
            }
        }

        return TocHealthReport(totalHeadings = headings.size, issues = issues)
    }

    /** Extracts a chapter/volume number from Arabic or Chinese heading titles, or null if none is found. */
    fun extractChapterNumber(title: String): Int? = parseChapterRef(title)?.number

    /**
     * Parses a Chinese or ASCII integer numeral string supporting `零〇一二三四五六七八九十百千万两`.
     * Returns null when [raw] is blank or contains unsupported characters.
     */
    fun parseChineseNumeral(raw: String): Int? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        cleaned.toIntOrNull()?.let { return it }

        val hasUnits = cleaned.any { it in CHINESE_UNITS || it == '万' }
        if (!hasUnits) {
            var value = 0
            for (ch in cleaned) {
                val digit = CHINESE_DIGITS[ch] ?: return null
                value = value * 10 + digit
            }
            return value
        }

        var total = 0L
        var section = 0L
        var currentDigit = 0
        var hasDigit = false
        var lastUnit = 0
        var sawZero = false

        for (ch in cleaned) {
            val digit = CHINESE_DIGITS[ch]
            if (digit != null) {
                if (digit == 0) {
                    sawZero = true
                    currentDigit = 0
                    hasDigit = false
                } else {
                    currentDigit = digit
                    hasDigit = true
                }
                continue
            }

            val unit = CHINESE_UNITS[ch]
            if (unit != null) {
                val factor = if (hasDigit) currentDigit else 1
                section += factor.toLong() * unit
                currentDigit = 0
                hasDigit = false
                lastUnit = unit
                sawZero = false
                continue
            }

            if (ch == '万') {
                section += currentDigit.toLong()
                val base = if (section == 0L) 1L else section
                total += base * 10_000L
                section = 0L
                currentDigit = 0
                hasDigit = false
                lastUnit = 10_000
                sawZero = false
                continue
            }

            return null
        }

        val tail =
            if (hasDigit && !sawZero && lastUnit >= 100) {
                currentDigit.toLong() * (lastUnit / 10)
            } else {
                currentDigit.toLong()
            }
        val result = total + section + tail
        return result.toInt().takeIf { result in 0..Int.MAX_VALUE }
    }

    private fun parseChapterRef(title: String): ParsedChapterRef? {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return null

        CHINESE_SECTION_REGEX.find(trimmed)?.let { match ->
            val number = parseChineseNumeral(match.groupValues[1]) ?: return@let
            val unit = match.groupValues[2]
            val scope = if (unit == "卷" || unit == "部") ChapterScope.VOLUME else ChapterScope.CHAPTER
            return ParsedChapterRef(scope = scope, number = number)
        }

        CHINESE_BARE_VOLUME_REGEX.find(trimmed)?.let { match ->
            val number = parseChineseNumeral(match.groupValues[1]) ?: return@let
            return ParsedChapterRef(scope = ChapterScope.VOLUME, number = number)
        }

        ENGLISH_CHAPTER_REGEX.find(trimmed)?.let { match ->
            val keyword = match.groupValues[1].lowercase()
            val number = match.groupValues[2].toIntOrNull() ?: return@let
            val scope =
                if (keyword == "part" || keyword == "book" || keyword == "volume" || keyword.startsWith("vol")) {
                    ChapterScope.VOLUME
                } else {
                    ChapterScope.CHAPTER
                }
            return ParsedChapterRef(scope = scope, number = number)
        }

        LEADING_NUMBER_REGEX.find(trimmed)?.let { match ->
            val number = match.groupValues[1].toIntOrNull() ?: return@let
            return ParsedChapterRef(scope = ChapterScope.CHAPTER, number = number)
        }

        return null
    }

    private fun normalizeTitle(title: String): String =
        title
            .trim()
            .lowercase()
            .replace(TITLE_NORMALIZE_REGEX, "")
}
