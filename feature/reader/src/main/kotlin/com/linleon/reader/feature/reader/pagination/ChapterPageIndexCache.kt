package com.linleon.reader.feature.reader.pagination

import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.ChapterPageSummary
import com.linleon.reader.model.PageStartAnchor
import java.io.File
import java.security.MessageDigest

/**
 * Compact atomic disk cache for per-chapter pagination summaries (`pageCount` + start anchors).
 *
 * Uses a simple line-oriented format (no JSON dependency) so it runs identically in JVM unit tests
 * and on Android. Validates layout key, chapter bounds, and anchor monotonicity on load; corrupt
 * chapter lines are discarded individually without losing valid chapters or book data.
 */
class ChapterPageIndexCache(
    private val cacheRootDir: File,
    private val maxCachedFiles: Int = DEFAULT_MAX_CACHED_FILES,
) {
    private val lock = Any()

    fun load(
        layoutKey: String,
        totalChapters: Int,
    ): BookPageIndexState {
        if (layoutKey.isBlank() || totalChapters <= 0) {
            return BookPageIndexState.empty(layoutKey, totalChapters)
        }
        val file = fileFor(layoutKey)
        synchronized(lock) {
            if (!file.isFile) return BookPageIndexState.empty(layoutKey, totalChapters)
            val lines =
                runCatching { file.readLines(Charsets.UTF_8) }.getOrNull()
                    ?: return BookPageIndexState.empty(layoutKey, totalChapters)
            if (lines.size < 2 || lines[0] != MAGIC_HEADER) {
                runCatching { file.delete() }
                return BookPageIndexState.empty(layoutKey, totalChapters)
            }
            val storedKey = lines[1]
            if (storedKey != layoutKey) {
                return BookPageIndexState.empty(layoutKey, totalChapters)
            }
            val chapters = LinkedHashMap<Int, ChapterPageSummary>()
            for (i in 2 until lines.size) {
                val summary = parseSummaryLine(lines[i], totalChapters) ?: continue
                chapters[summary.chapterIndex] = summary
            }
            runCatching { file.setLastModified(System.currentTimeMillis()) }
            return BookPageIndexState(
                layoutKey = layoutKey,
                totalChapters = totalChapters,
                chapters = chapters,
            )
        }
    }

    fun save(state: BookPageIndexState) {
        if (state.layoutKey.isBlank() || state.totalChapters <= 0) return
        val file = fileFor(state.layoutKey)
        synchronized(lock) {
            runCatching {
                cacheRootDir.mkdirs()
                val tmp = File(cacheRootDir, "${file.name}.tmp")
                tmp.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(MAGIC_HEADER)
                    writer.newLine()
                    writer.write(state.layoutKey)
                    writer.newLine()
                    state.chapters.entries
                        .sortedBy { it.key }
                        .forEach { (_, summary) ->
                            if (summary.isValid(state.totalChapters)) {
                                writer.write(formatSummaryLine(summary))
                                writer.newLine()
                            }
                        }
                }
                if (file.exists()) {
                    file.delete()
                }
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
                pruneIfNeededLocked()
            }
        }
    }

    fun clearLayout(layoutKey: String) {
        val file = fileFor(layoutKey)
        synchronized(lock) {
            runCatching { file.delete() }
        }
    }

    private fun pruneIfNeededLocked() {
        val files =
            cacheRootDir
                .listFiles { f -> f.isFile && f.name.endsWith(FILE_EXT) }
                ?: return
        if (files.size <= maxCachedFiles) return
        val toDelete = files.sortedBy { it.lastModified() }.take(files.size - maxCachedFiles)
        for (old in toDelete) {
            runCatching { old.delete() }
        }
    }

    private fun fileFor(layoutKey: String): File = File(cacheRootDir, "${sha256Hex(layoutKey)}$FILE_EXT")

    companion object {
        private const val MAGIC_HEADER = "PI1"
        private const val FILE_EXT = ".pidx"
        private const val DEFAULT_MAX_CACHED_FILES = 32

        internal fun formatSummaryLine(summary: ChapterPageSummary): String =
            buildString {
                append(summary.chapterIndex)
                append('\t')
                append(summary.pageCount)
                if (summary.pageStarts.isNotEmpty()) {
                    append('\t')
                    summary.pageStarts.forEachIndexed { idx, anchor ->
                        if (idx > 0) append(';')
                        append(anchor.blockIndex).append(':').append(anchor.charOffset)
                    }
                }
            }

        internal fun parseSummaryLine(
            line: String,
            totalChapters: Int,
        ): ChapterPageSummary? {
            if (line.isBlank()) return null
            val parts = line.split('\t')
            if (parts.size < 2) return null
            val chapterIndex = parts[0].toIntOrNull() ?: return null
            val pageCount = parts[1].toIntOrNull() ?: return null
            val starts =
                if (parts.size >= 3 && parts[2].isNotBlank()) {
                    val parsed = ArrayList<PageStartAnchor>()
                    for (token in parts[2].split(';')) {
                        val colon = token.indexOf(':')
                        if (colon <= 0) return null
                        val blockIdx = token.substring(0, colon).toIntOrNull() ?: return null
                        val charOff = token.substring(colon + 1).toIntOrNull() ?: return null
                        parsed += PageStartAnchor(chapterIndex, blockIdx, charOff)
                    }
                    parsed
                } else {
                    emptyList()
                }
            val summary = ChapterPageSummary(chapterIndex, pageCount, starts)
            return if (summary.isValid(totalChapters)) summary else null
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            val hex = CharArray(digest.size * 2)
            val chars = "0123456789abcdef"
            for (i in digest.indices) {
                val v = digest[i].toInt() and 0xFF
                hex[i * 2] = chars[v ushr 4]
                hex[i * 2 + 1] = chars[v and 0x0F]
            }
            return String(hex)
        }
    }
}
