package com.linleon.reader.model

/**
 * Community-maintained TXT table-of-contents (TOC) regex rules adapted from Legado's
 * `assets/defaultData/txtTocRule.json`, combined with Reader's built-in presets and
 * companion structural heading rules.
 */
data class TxtTocRule(
    val id: String,
    val name: String,
    val pattern: String,
    val mappedPreset: HeadingPreset,
    val ignoreCase: Boolean = false,
    val priorityWeight: Int = 2,
    val minMatches: Int = 2,
    val maxLineLength: Int = 65,
    val requireIsolated: Boolean = false,
    val allowExclamationQuestionEnd: Boolean = false,
) {
    val regex: Regex by lazy {
        if (ignoreCase) Regex(pattern, RegexOption.IGNORE_CASE) else Regex(pattern)
    }
}

/**
 * Unified heading matcher shared by [TextBookAnalyzer] (preview/analyze) and [TextBookIndexer]
 * (streaming TXT indexing). Supports a primary rule plus an optional companion structural rule
 * so front/back-matter and bonus chapters (e.g. `番外三`, `序章`, `后记`, `Epilogue`) are still
 * detected when a book's main chapters follow a different pattern (e.g. `468.后记`).
 */
data class CompiledHeadingMatcher(
    val primaryRegex: Regex,
    val companionRegex: Regex? = null,
    val inferredPreset: HeadingPreset? = null,
    val matchedRuleId: String? = null,
    val requireIsolated: Boolean = false,
    val applyHeuristicGuards: Boolean = false,
    val maxLineLength: Int = 80,
    val allowExclamationQuestionEnd: Boolean = true,
) {
    fun matchesLine(
        line: String,
        prevBlank: Boolean,
        nextBlank: Boolean,
        isMarkdown: Boolean,
    ): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        if (LegadoTxtTocRules.inlineBodyNumberRegex.containsMatchIn(line)) return false

        val primaryMatched =
            if (requireIsolated) {
                val isolated = if (isMarkdown) prevBlank && nextBlank else prevBlank
                isolated && primaryRegex.matches(line)
            } else {
                primaryRegex.matches(line)
            }

        if (primaryMatched) {
            if (!applyHeuristicGuards) return true
            return LegadoTxtTocRules.passesHeadingGuards(
                trimmed = trimmed,
                maxLineLength = maxLineLength,
                allowExclamationQuestionEnd = allowExclamationQuestionEnd,
            )
        }

        val companion = companionRegex ?: return false
        if (!companion.matches(line)) return false
        return LegadoTxtTocRules.passesHeadingGuards(
            trimmed = trimmed,
            maxLineLength = LegadoTxtTocRules.COMPANION_MAX_LINE_LENGTH,
            allowExclamationQuestionEnd = false,
        )
    }
}

object LegadoTxtTocRules {
    internal const val COMPANION_MAX_LINE_LENGTH = 50
    internal val inlineBodyNumberRegex = Regex("^\\s*[0-9]+\\.[0-9]+")

    private const val CN_NUMS = "0-9〇零一二两三四五六七八九十百千万壹贰叁肆伍陆柒捌玖拾佰仟"
    private const val CN_UNITS = "章|节(?!课)|卷|集(?![合和])|部(?![分赛游])|篇(?!张)|回|幕|话"

    /**
     * Ordered community TXT TOC rule bank adapted from Legado's `txtTocRule.json`.
     * Higher-specificity chapter patterns carry higher [TxtTocRule.priorityWeight] so
     * structured chapter markers outrank generic numbered lines during auto-detection.
     */
    val rules: List<TxtTocRule> =
        listOf(
            // Legado: 目录 / 目录(去空白) — standard Chinese chapter/volume markers with optional 正文 or brackets.
            TxtTocRule(
                id = "legado_cn_chapter",
                name = "Chinese chapter (第X章/节/卷/回)",
                pattern =
                    "^[ \\t\\u3000]{0,4}(?:正文[ \\t\\u3000]{0,2})?(?:[【\\[（(][ \\t\\u3000]*)?" +
                        "第[ \\t\\u3000]{0,4}[$CN_NUMS]{1,12}[ \\t\\u3000]{0,4}(?:$CN_UNITS)" +
                        "(?:[】\\]）)])?(?:[ \\t\\u3000:：、.\\-—·].{0,45}|.{0,40})$",
                mappedPreset = HeadingPreset.CHINESE_CHAPTER,
                priorityWeight = 4,
                minMatches = 1,
                maxLineLength = 65,
                allowExclamationQuestionEnd = true,
            ),
            // Legado: English chapter / part / book / volume / section / act / episode.
            // Front/back-matter (Prologue, Epilogue, Afterword, etc.) is handled by companionStructuralRegex
            // so a single Prologue never overrides numbered or Roman-numeral chapter patterns.
            TxtTocRule(
                id = "legado_en_chapter",
                name = "English chapter (Chapter/Part/Book)",
                pattern =
                    "^[ \\t\\u3000]{0,4}(?:chapter|part|book|volume|vol\\.|section|act|scene|episode)\\b.{0,65}$",
                mappedPreset = HeadingPreset.ENGLISH_CHAPTER,
                ignoreCase = true,
                priorityWeight = 4,
                minMatches = 1,
                maxLineLength = 80,
                allowExclamationQuestionEnd = true,
            ),
            // Legado: 卷/章 + 数字 (e.g. 卷一 初入江湖, 章三 弈道).
            TxtTocRule(
                id = "legado_cn_volume_prefix",
                name = "Chinese volume/chapter prefix (卷一 / 章三)",
                pattern =
                    "^[ \\t\\u3000]{0,4}[卷章][ \\t\\u3000]{0,2}[$CN_NUMS]{1,10}" +
                        "(?:[ \\t\\u3000:：、.\\-—·].{0,40})?$",
                mappedPreset = HeadingPreset.CHINESE_CHAPTER,
                priorityWeight = 3,
                minMatches = 2,
                maxLineLength = 60,
                allowExclamationQuestionEnd = true,
            ),
            // Legado: 括号数字/中文编号 (e.g. 【001】标题, （一）初见, (12) 棋局).
            TxtTocRule(
                id = "legado_bracketed_chapter",
                name = "Bracketed number (【001】 / （一）)",
                pattern =
                    "^[ \\t\\u3000]{0,4}[【\\[（(][ \\t\\u3000]*[$CN_NUMS]{1,8}[ \\t\\u3000]*[】\\]）)]" +
                        "(?:[ \\t\\u3000:：、.\\-—·]?.{0,40})?$",
                mappedPreset = HeadingPreset.CHINESE_CHAPTER,
                priorityWeight = 3,
                minMatches = 2,
                maxLineLength = 60,
                allowExclamationQuestionEnd = false,
            ),
            // Legado: 特殊符号标题(单个) — Jinjiang / web novel style (e.g. ☆、标题, ★ 标题).
            TxtTocRule(
                id = "legado_symbol_heading",
                name = "Symbol heading (☆、标题)",
                pattern =
                    "^[ \\t\\u3000]{0,4}[☆★✦✧◆◇●○■□▲△※][、.\\s\\u3000]?[^\\s\\u3000].{0,40}$",
                mappedPreset = HeadingPreset.CHINESE_CHAPTER,
                priorityWeight = 3,
                minMatches = 2,
                maxLineLength = 60,
                allowExclamationQuestionEnd = false,
            ),
            // Legado: 数字 + 分隔符 + 标题 (e.g. 468.后记, 123、标题, 123：标题, 1. The Beginning).
            TxtTocRule(
                id = "legado_number_and_title",
                name = "Number and title (468.后记 / 123、标题)",
                pattern =
                    "^[ \\t\\u3000]{0,4}[0-9]{1,5}[.．、:：\\-—·][ \\t\\u3000]*[^0-9\\s\\u3000.．、:：\\-—·].{0,55}$",
                mappedPreset = HeadingPreset.NUMBER_AND_TITLE,
                priorityWeight = 2,
                minMatches = 2,
                maxLineLength = 70,
                allowExclamationQuestionEnd = false,
            ),
            // Legado: 中文数字 + 分隔符 + 标题 (e.g. 一、初见, 十二：终局).
            TxtTocRule(
                id = "legado_cn_numeral_title",
                name = "Chinese numeral and title (一、初见)",
                pattern =
                    "^[ \\t\\u3000]{0,4}[〇零一二两三四五六七八九十百千万]{1,8}[、.．:：\\-—·]" +
                        "[ \\t\\u3000]*[^\\s\\u3000].{0,40}$",
                mappedPreset = HeadingPreset.CHINESE_CHAPTER,
                priorityWeight = 2,
                minMatches = 2,
                maxLineLength = 60,
                allowExclamationQuestionEnd = false,
            ),
            // Legado: Roman numeral + punctuation + title (e.g. I. Dawn, IV: Endgame).
            TxtTocRule(
                id = "legado_roman_title",
                name = "Roman numeral heading (IV. Endgame)",
                pattern =
                    "^[ \\t\\u3000]{0,4}(?:X{0,3}(?:IX|IV|V?I{1,3})|X{1,3}|V)" +
                        "[.:\\-—][ \\t]*[^0-9\\s].{0,55}$",
                mappedPreset = HeadingPreset.ENGLISH_CHAPTER,
                priorityWeight = 2,
                minMatches = 2,
                maxLineLength = 70,
                allowExclamationQuestionEnd = false,
            ),
            // Legado: 纯数字章节行 (e.g. standalone 333. or 333 surrounded by blank lines).
            TxtTocRule(
                id = "legado_numbered_line",
                name = "Standalone numbered line (333.)",
                pattern = "^[ \\t\\u3000]{0,4}[0-9]{1,5}\\.[ \\t\\u3000]*$",
                mappedPreset = HeadingPreset.NUMBERED_LINE,
                priorityWeight = 2,
                minMatches = 2,
                maxLineLength = 16,
                requireIsolated = true,
                allowExclamationQuestionEnd = false,
            ),
        )

    /**
     * Companion structural / bonus-chapter regex kept active alongside any auto-inferred primary
     * rule so headings like `番外三`, `序章`, `楔子`, `尾声`, `后记`, `完本感言`, `Prologue`, or
     * `Epilogue` are never missed when the book's main chapters use a different format (e.g. `468.后记`).
     */
    val companionStructuralRegex: Regex =
        Regex(
            pattern =
                "^(?:" +
                    "[ \\t\\u3000]{0,4}(?:[【\\[（(][ \\t\\u3000]*)?" +
                    "(?:序章|序言|前言|自序|引子|楔子|终章|尾声|大结局|后记|后话|完本感言|上架感言|番外|外传|特别篇|间章)" +
                    "(?:[ \\t\\u3000]{0,2}[$CN_NUMS]{1,8}(?:[ \\t\\u3000:：、.\\-—·].{0,30})?|" +
                    "[ \\t\\u3000:：、.\\-—·篇集回章节之].{0,30})?" +
                    "(?:[ \\t\\u3000]*[】\\]）)])?[ \\t\\u3000]*" +
                    "|" +
                    "[ \\t\\u3000]{0,4}(?:prologue|epilogue|interlude|afterword|appendix|foreword|preface|postscript)" +
                    "(?:[ \\t]+(?:[0-9]{1,4}|[IVXLCDM]{1,6})(?:[ \\t]*[:.\\-—][ \\t]*.{1,35})?|" +
                    "[ \\t]*[:.\\-—][ \\t]*.{1,40})?[ \\t\\u3000]*" +
                    ")$",
            option = RegexOption.IGNORE_CASE,
        )

    /**
     * Lightweight prose/dialogue/noise guard for heuristic and Legado rules so ordinary sentences
     * or quoted dialogue never slip into the table of contents.
     */
    fun passesHeadingGuards(
        trimmed: String,
        maxLineLength: Int = 65,
        allowExclamationQuestionEnd: Boolean = false,
    ): Boolean {
        if (trimmed.isEmpty() || trimmed.length > maxLineLength) return false
        val first = trimmed.first()
        if (first in OPENING_DIALOGUE_OR_QUOTE_CHARS) return false
        val last = trimmed.last()
        if (last in ALWAYS_PROSE_ENDING_CHARS) return false
        if (!allowExclamationQuestionEnd && last in EXCLAMATION_QUESTION_ENDING_CHARS) return false
        return true
    }

    private const val OPENING_DIALOGUE_OR_QUOTE_CHARS = "“”\"「『‘'《"
    private const val ALWAYS_PROSE_ENDING_CHARS = "。；，,;"
    private const val EXCLAMATION_QUESTION_ENDING_CHARS = "！？!?"
}
