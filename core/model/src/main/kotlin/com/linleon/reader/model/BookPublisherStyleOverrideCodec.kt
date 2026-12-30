package com.linleon.reader.model

/**
 * Compact, lossless serialization for `Map<String, Boolean>` storing per-book
 * "Respect publisher styles" overrides (`null` / absent means inherit default).
 *
 * Format: newline-delimited `escapedBookId\ttrue|false` entries.
 */
object BookPublisherStyleOverrideCodec {
    fun encodeMap(overrides: Map<String, Boolean>): String {
        if (overrides.isEmpty()) return ""
        return overrides.entries
            .filter { it.key.isNotBlank() }
            .sortedBy { it.key }
            .joinToString("\n") { (bookId, enabled) ->
                "${escape(bookId)}\t$enabled"
            }
    }

    fun decodeMap(raw: String?): Map<String, Boolean> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, Boolean>()
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val tabIndex = line.indexOf('\t')
            if (tabIndex <= 0) continue
            val bookId = unescape(line.substring(0, tabIndex))
            if (bookId.isBlank()) continue
            val valueToken = line.substring(tabIndex + 1).trim()
            val enabled =
                when (valueToken) {
                    "true" -> true
                    "false" -> false
                    else -> continue
                }
            result[bookId] = enabled
        }
        return result
    }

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
                i++
            }
        }
        return out.toString()
    }
}
