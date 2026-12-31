package com.linleon.reader.model

import java.util.concurrent.ConcurrentHashMap

/**
 * Non-destructive text purification or replacement rule applied at render time.
 *
 * When [bookId] is null, the rule applies globally across all books; otherwise it applies
 * only to the matching book.
 */
data class TextReplacementRule(
    val id: String,
    val name: String,
    val pattern: String,
    val replacement: String = "",
    val isRegex: Boolean = false,
    val ignoreCase: Boolean = false,
    val enabled: Boolean = true,
    val bookId: String? = null,
    val isBuiltIn: Boolean = false,
) {
    val isGlobal: Boolean
        get() = bookId.isNullOrBlank()

    fun appliesToBook(targetBookId: String?): Boolean {
        if (!enabled || pattern.isEmpty()) return false
        val scopeId = bookId?.takeIf { it.isNotBlank() } ?: return true
        return !targetBookId.isNullOrBlank() && scopeId == targetBookId
    }
}

/** Curated one-tap web-novel purification presets (all opt-in / toggleable). */
object TextReplacementPresets {
    const val ID_PS_NOTES = "preset_ps_notes"
    const val ID_VOTE_BEGGING = "preset_vote_begging"
    const val ID_SITE_WATERMARKS = "preset_site_watermarks"
    const val ID_EXTRA_BLANK_LINES = "preset_extra_blank_lines"

    val all: List<TextReplacementRule> =
        listOf(
            TextReplacementRule(
                id = ID_PS_NOTES,
                name = "Author PS & side notes",
                pattern = """(?im)^[ \t\u3000]*(?:PS|P\.S\.|作者有话说|作者的话|题外话)\s*[：:].*$""",
                replacement = "",
                isRegex = true,
                ignoreCase = true,
                enabled = true,
                bookId = null,
                isBuiltIn = true,
            ),
            TextReplacementRule(
                id = ID_VOTE_BEGGING,
                name = "Vote & ticket prompts",
                pattern = """(?im)^[ \t\u3000]*[^\n]{0,40}(?:求月票|求推荐票|求订阅|求打赏|求收藏|投推荐票|感谢打赏|感谢月票)[^\n]*$""",
                replacement = "",
                isRegex = true,
                ignoreCase = true,
                enabled = true,
                bookId = null,
                isBuiltIn = true,
            ),
            TextReplacementRule(
                id = ID_SITE_WATERMARKS,
                name = "Web-novel site watermarks",
                pattern =
                    """(?i)(?:https?://)?(?:www\.)?[a-z0-9-]+\.(?:com|net|org|cc|la|tw|cn)\b|""" +
                        """笔趣阁|新笔趣阁|起点中文网|纵横中文网|晋江文学城|飞卢小说网|顶点小说|八一中文网|手机版阅读网址[：:][^\s，。]*""",
                replacement = "",
                isRegex = true,
                ignoreCase = true,
                enabled = true,
                bookId = null,
                isBuiltIn = true,
            ),
            TextReplacementRule(
                id = ID_EXTRA_BLANK_LINES,
                name = "Collapse extra blank lines",
                pattern = """\n{3,}""",
                replacement = "\n\n",
                isRegex = true,
                ignoreCase = false,
                enabled = true,
                bookId = null,
                isBuiltIn = true,
            ),
        )

    fun byId(id: String): TextReplacementRule? = all.firstOrNull { it.id == id }
}

/** Pure-Kotlin non-destructive text replacement engine with compiled regex caching. */
object TextReplacementEngine {
    private const val MAX_CACHE_ENTRIES = 128
    private val regexCache = ConcurrentHashMap<Pair<String, Boolean>, Regex>()

    /** Returns null if [pattern] is a valid regex, or an error message if invalid. */
    fun validateRegex(pattern: String): String? {
        if (pattern.isEmpty()) return "Pattern cannot be empty"
        return runCatching { Regex(pattern) }
            .exceptionOrNull()
            ?.message
            ?.lineSequence()
            ?.firstOrNull()
            ?: if (runCatching { Regex(pattern) }.isFailure) "Invalid regular expression" else null
    }

    /** Applies all enabled [rules] in order to [text]. Never throws on malformed regex or replacement strings. */
    fun apply(
        text: String,
        rules: List<TextReplacementRule>,
    ): String {
        if (text.isEmpty() || rules.isEmpty()) return text
        var current = text
        for (rule in rules) {
            if (!rule.enabled || rule.pattern.isEmpty()) continue
            current =
                if (rule.isRegex) {
                    val compiled = compileCached(rule.pattern, rule.ignoreCase) ?: continue
                    runCatching { compiled.replace(current, rule.replacement) }
                        .getOrElse {
                            runCatching {
                                compiled.replace(current, Regex.escapeReplacement(rule.replacement))
                            }.getOrDefault(current)
                        }
                } else {
                    current.replace(rule.pattern, rule.replacement, ignoreCase = rule.ignoreCase)
                }
            if (current.isEmpty()) break
        }
        return current
    }

    private fun compileCached(
        pattern: String,
        ignoreCase: Boolean,
    ): Regex? {
        val key = pattern to ignoreCase
        regexCache[key]?.let { return it }
        val options = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
        val compiled = runCatching { Regex(pattern, options) }.getOrNull() ?: return null
        if (regexCache.size >= MAX_CACHE_ENTRIES) {
            regexCache.clear()
        }
        regexCache[key] = compiled
        return compiled
    }
}

/**
 * Pure-Kotlin line-based serializer for [ReaderSettings.textReplacementRules].
 *
 * Each rule is encoded on one line as 9 tab-separated escaped fields:
 * `id\tname\tpattern\treplacement\tisRegex\tignoreCase\tenabled\tbookId\tisBuiltIn`
 */
object TextReplacementRuleCodec {
    private const val FIELD_COUNT = 9
    private const val IDX_ID = 0
    private const val IDX_NAME = 1
    private const val IDX_PATTERN = 2
    private const val IDX_REPLACEMENT = 3
    private const val IDX_IS_REGEX = 4
    private const val IDX_IGNORE_CASE = 5
    private const val IDX_ENABLED = 6
    private const val IDX_BOOK_ID = 7
    private const val IDX_IS_BUILT_IN = 8

    fun encode(rules: List<TextReplacementRule>): String {
        if (rules.isEmpty()) return ""
        return rules
            .filter { it.id.isNotBlank() && it.pattern.isNotEmpty() }
            .joinToString("\n") { rule ->
                listOf(
                    escape(rule.id),
                    escape(rule.name),
                    escape(rule.pattern),
                    escape(rule.replacement),
                    rule.isRegex.toString(),
                    rule.ignoreCase.toString(),
                    rule.enabled.toString(),
                    escapeNullable(rule.bookId),
                    rule.isBuiltIn.toString(),
                ).joinToString("\t")
            }
    }

    fun decode(raw: String?): List<TextReplacementRule> {
        if (raw.isNullOrBlank()) return emptyList()
        val result = mutableListOf<TextReplacementRule>()
        val seenIds = mutableSetOf<String>()
        raw.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val parts = line.split('\t')
            if (parts.size < FIELD_COUNT) return@forEach
            val id = unescape(parts[IDX_ID]).trim()
            val pattern = unescape(parts[IDX_PATTERN])
            if (id.isEmpty() || pattern.isEmpty() || !seenIds.add(id)) return@forEach
            result +=
                TextReplacementRule(
                    id = id,
                    name = unescape(parts[IDX_NAME]),
                    pattern = pattern,
                    replacement = unescape(parts[IDX_REPLACEMENT]),
                    isRegex = parts[IDX_IS_REGEX].toBooleanStrictOrNull() ?: false,
                    ignoreCase = parts[IDX_IGNORE_CASE].toBooleanStrictOrNull() ?: false,
                    enabled = parts[IDX_ENABLED].toBooleanStrictOrNull() ?: true,
                    bookId = unescapeNullable(parts[IDX_BOOK_ID]),
                    isBuiltIn = parts[IDX_IS_BUILT_IN].toBooleanStrictOrNull() ?: false,
                )
        }
        return result
    }

    private fun escapeNullable(value: String?): String = if (value.isNullOrBlank()) "" else escape(value)

    private fun unescapeNullable(value: String): String? = if (value.isEmpty()) null else unescape(value).takeIf { it.isNotBlank() }

    private fun escape(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '\t' -> append("\\t")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(ch)
                }
            }
        }

    private fun unescape(value: String): String {
        if (!value.contains('\\')) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    '\\' -> out.append('\\')
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    else -> out.append(value[i + 1])
                }
                i += 2
            } else {
                out.append(ch)
                i += 1
            }
        }
        return out.toString()
    }
}
