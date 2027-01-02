package com.linleon.reader.model

/**
 * User-authored TXT TOC edits keyed by 0-based `lineIndex` so overrides survive re-indexing.
 * Serialized with a tiny zero-dependency JSON codec (`org.json` is not on the `core/model` classpath).
 */
data class TxtTocOverrides(
    val renamed: Map<Int, String> = emptyMap(),
    val deletedLines: Set<Int> = emptySet(),
    val mergedIntoPrevLines: Set<Int> = emptySet(),
    val addedHeadings: Map<Int, String> = emptyMap(),
    val hideHealthWarnings: Boolean = false,
) {
    val isEmpty: Boolean
        get() =
            renamed.isEmpty() &&
                deletedLines.isEmpty() &&
                mergedIntoPrevLines.isEmpty() &&
                addedHeadings.isEmpty() &&
                !hideHealthWarnings

    fun rename(
        lineIndex: Int,
        title: String,
    ): TxtTocOverrides {
        val clean = title.trim()
        val updatedAdded =
            if (lineIndex in addedHeadings) {
                addedHeadings + (lineIndex to clean)
            } else {
                addedHeadings
            }
        return copy(
            renamed = renamed + (lineIndex to clean),
            addedHeadings = updatedAdded,
        )
    }

    fun delete(lineIndex: Int): TxtTocOverrides =
        copy(
            renamed = renamed - lineIndex,
            deletedLines = deletedLines + lineIndex,
            mergedIntoPrevLines = mergedIntoPrevLines - lineIndex,
            addedHeadings = addedHeadings - lineIndex,
        )

    fun mergeIntoPrevious(lineIndex: Int): TxtTocOverrides =
        copy(
            renamed = renamed - lineIndex,
            deletedLines = deletedLines - lineIndex,
            mergedIntoPrevLines = mergedIntoPrevLines + lineIndex,
            addedHeadings = addedHeadings - lineIndex,
        )

    fun add(
        lineIndex: Int,
        title: String,
    ): TxtTocOverrides {
        val clean = title.trim()
        return copy(
            renamed = renamed - lineIndex,
            deletedLines = deletedLines - lineIndex,
            mergedIntoPrevLines = mergedIntoPrevLines - lineIndex,
            addedHeadings = addedHeadings + (lineIndex to clean),
        )
    }

    fun toJsonString(): String =
        buildString {
            append("{\"renamed\":")
            appendIntStringMap(renamed)
            append(",\"deletedLines\":")
            appendIntSet(deletedLines)
            append(",\"mergedIntoPrevLines\":")
            appendIntSet(mergedIntoPrevLines)
            append(",\"addedHeadings\":")
            appendIntStringMap(addedHeadings)
            if (hideHealthWarnings) {
                append(",\"hideHealthWarnings\":true")
            }
            append('}')
        }

    companion object {
        fun fromJsonString(json: String?): TxtTocOverrides {
            if (json.isNullOrBlank()) return TxtTocOverrides()
            return runCatching { MiniJsonReader(json).parseOverrides() }.getOrDefault(TxtTocOverrides())
        }
    }
}

/**
 * Applies user [overrides] to [detected] headings: removes deleted/merged lines, applies renames,
 * inserts added headings without duplicating existing line indices, and returns the list sorted
 * by `lineIndex` with clamped `level` (`1..6`) and `progression` (`0.0..1.0`).
 */
fun applyTxtTocOverrides(
    detected: List<TextHeading>,
    overrides: TxtTocOverrides,
    totalLines: Int? = null,
): List<TextHeading> {
    if (overrides.isEmpty) {
        return detected
            .sortedBy { it.lineIndex }
            .map { heading ->
                heading.copy(
                    level = heading.level.coerceIn(1, 6),
                    progression = computeProgression(heading, detected, totalLines),
                )
            }
    }

    val defaultLevel = inferDefaultHeadingLevel(detected)
    val byLine = linkedMapOf<Int, TextHeading>()

    for (heading in detected) {
        if (heading.lineIndex in overrides.deletedLines || heading.lineIndex in overrides.mergedIntoPrevLines) {
            continue
        }
        val renamedTitle = overrides.renamed[heading.lineIndex]?.trim()?.takeIf { it.isNotEmpty() }
        byLine[heading.lineIndex] =
            heading.copy(
                title = renamedTitle ?: heading.title,
                level = heading.level.coerceIn(1, 6),
                progression = computeProgression(heading, detected, totalLines),
            )
    }

    for ((lineIndex, rawTitle) in overrides.addedHeadings) {
        if (lineIndex in overrides.deletedLines || lineIndex in overrides.mergedIntoPrevLines) continue
        val cleanTitle = overrides.renamed[lineIndex]?.trim()?.takeIf { it.isNotEmpty() } ?: rawTitle.trim()
        if (cleanTitle.isEmpty()) continue
        val existing = byLine[lineIndex]
        if (existing != null) {
            byLine[lineIndex] = existing.copy(title = cleanTitle)
        } else {
            val estimatedProgression = estimateProgressionForLine(lineIndex, detected, totalLines)
            byLine[lineIndex] =
                TextHeading(
                    lineIndex = lineIndex,
                    title = cleanTitle,
                    level = defaultLevel,
                    progression = estimatedProgression,
                )
        }
    }

    return byLine.values.sortedBy { it.lineIndex }
}

private fun inferDefaultHeadingLevel(detected: List<TextHeading>): Int {
    if (detected.isEmpty()) return 2
    val mostCommon =
        detected
            .groupingBy { it.level.coerceIn(1, 6) }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
    return mostCommon ?: 2
}

private fun computeProgression(
    heading: TextHeading,
    detected: List<TextHeading>,
    totalLines: Int?,
): Double {
    if (totalLines != null && totalLines > 1) {
        return (heading.lineIndex.toDouble() / (totalLines - 1)).coerceIn(0.0, 1.0)
    }
    return heading.progression.coerceIn(0.0, 1.0)
}

private fun estimateProgressionForLine(
    lineIndex: Int,
    detected: List<TextHeading>,
    totalLines: Int?,
): Double {
    if (totalLines != null && totalLines > 1) {
        return (lineIndex.toDouble() / (totalLines - 1)).coerceIn(0.0, 1.0)
    }
    if (detected.isEmpty()) return 0.0
    val sorted = detected.sortedBy { it.lineIndex }
    var prev: TextHeading? = null
    var next: TextHeading? = null
    for (heading in sorted) {
        if (heading.lineIndex == lineIndex) return heading.progression.coerceIn(0.0, 1.0)
        if (heading.lineIndex < lineIndex) {
            prev = heading
        } else {
            next = heading
            break
        }
    }
    return when {
        prev != null && next != null && next.lineIndex > prev.lineIndex -> {
            val fraction = (lineIndex - prev.lineIndex).toDouble() / (next.lineIndex - prev.lineIndex)
            (prev.progression + fraction * (next.progression - prev.progression)).coerceIn(0.0, 1.0)
        }

        prev != null -> prev.progression.coerceIn(0.0, 1.0)
        next != null -> next.progression.coerceIn(0.0, 1.0)
        else -> 0.0
    }
}

private fun StringBuilder.appendIntStringMap(map: Map<Int, String>) {
    append('{')
    val entries = map.entries.sortedBy { it.key }
    for (i in entries.indices) {
        if (i > 0) append(',')
        appendJsonString(entries[i].key.toString())
        append(':')
        appendJsonString(entries[i].value)
    }
    append('}')
}

private fun StringBuilder.appendIntSet(set: Set<Int>) {
    append('[')
    val sorted = set.sorted()
    for (i in sorted.indices) {
        if (i > 0) append(',')
        append(sorted[i])
    }
    append(']')
}

private fun StringBuilder.appendJsonString(value: String) {
    append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            else -> {
                if (ch.code < 0x20) {
                    append("\\u")
                    append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
    }
    append('"')
}

private class MiniJsonReader(
    private val input: String,
) {
    private var pos = 0

    fun parseOverrides(): TxtTocOverrides {
        var renamed = emptyMap<Int, String>()
        var deletedLines = emptySet<Int>()
        var mergedIntoPrevLines = emptySet<Int>()
        var addedHeadings = emptyMap<Int, String>()
        var hideHealthWarnings = false

        skipWhitespace()
        expect('{')
        skipWhitespace()
        if (peek() == '}') {
            pos += 1
            return TxtTocOverrides()
        }

        while (true) {
            skipWhitespace()
            val key = readString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            when (key) {
                "renamed" -> renamed = readIntStringMap()
                "deletedLines" -> deletedLines = readIntSet()
                "mergedIntoPrevLines" -> mergedIntoPrevLines = readIntSet()
                "addedHeadings" -> addedHeadings = readIntStringMap()
                "hideHealthWarnings" -> hideHealthWarnings = readBoolean()
                else -> skipValue()
            }
            skipWhitespace()
            when (peek()) {
                ',' -> pos += 1
                '}' -> {
                    pos += 1
                    break
                }

                else -> error("Expected ',' or '}' at position $pos")
            }
        }

        return TxtTocOverrides(
            renamed = renamed,
            deletedLines = deletedLines,
            mergedIntoPrevLines = mergedIntoPrevLines,
            addedHeadings = addedHeadings,
            hideHealthWarnings = hideHealthWarnings,
        )
    }

    private fun readBoolean(): Boolean {
        skipWhitespace()
        return when {
            input.startsWith("true", startIndex = pos) -> {
                pos += 4
                true
            }
            input.startsWith("false", startIndex = pos) -> {
                pos += 5
                false
            }
            else -> error("Expected boolean at position $pos")
        }
    }

    private fun readIntStringMap(): Map<Int, String> {
        val result = linkedMapOf<Int, String>()
        expect('{')
        skipWhitespace()
        if (peek() == '}') {
            pos += 1
            return result
        }
        while (true) {
            skipWhitespace()
            val key = readString().toIntOrNull()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            val value = readString()
            if (key != null) {
                result[key] = value
            }
            skipWhitespace()
            when (peek()) {
                ',' -> pos += 1
                '}' -> {
                    pos += 1
                    break
                }

                else -> error("Expected ',' or '}' in map at position $pos")
            }
        }
        return result
    }

    private fun readIntSet(): Set<Int> {
        val result = linkedSetOf<Int>()
        expect('[')
        skipWhitespace()
        if (peek() == ']') {
            pos += 1
            return result
        }
        while (true) {
            skipWhitespace()
            result += readInt()
            skipWhitespace()
            when (peek()) {
                ',' -> pos += 1
                ']' -> {
                    pos += 1
                    break
                }

                else -> error("Expected ',' or ']' in array at position $pos")
            }
        }
        return result
    }

    private fun readInt(): Int {
        val start = pos
        if (peek() == '-') pos += 1
        while (pos < input.length && input[pos] in '0'..'9') {
            pos += 1
        }
        return input.substring(start, pos).toInt()
    }

    private fun readString(): String {
        expect('"')
        val out = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= input.length) error("Unterminated escape")
                    when (val esc = input[pos++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'u' -> {
                            if (pos + 4 > input.length) error("Invalid unicode escape")
                            val code = input.substring(pos, pos + 4).toInt(16)
                            out.append(code.toChar())
                            pos += 4
                        }

                        else -> out.append(esc)
                    }
                }

                else -> out.append(ch)
            }
        }
        error("Unterminated string")
    }

    private fun skipValue() {
        skipWhitespace()
        when (peek()) {
            '"' -> readString()
            '{' -> {
                pos += 1
                skipWhitespace()
                if (peek() == '}') {
                    pos += 1
                    return
                }
                while (true) {
                    readString()
                    skipWhitespace()
                    expect(':')
                    skipValue()
                    skipWhitespace()
                    if (peek() == ',') {
                        pos += 1
                    } else {
                        expect('}')
                        return
                    }
                }
            }

            '[' -> {
                pos += 1
                skipWhitespace()
                if (peek() == ']') {
                    pos += 1
                    return
                }
                while (true) {
                    skipValue()
                    skipWhitespace()
                    if (peek() == ',') {
                        pos += 1
                    } else {
                        expect(']')
                        return
                    }
                }
            }

            else -> {
                while (pos < input.length && input[pos] !in charArrayOf(',', '}', ']')) {
                    pos += 1
                }
            }
        }
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) {
            pos += 1
        }
    }

    private fun expect(expected: Char) {
        if (pos >= input.length || input[pos] != expected) {
            error("Expected '$expected' at position $pos")
        }
        pos += 1
    }

    private fun peek(): Char? = if (pos < input.length) input[pos] else null
}
