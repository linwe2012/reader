package com.linleon.reader.feature.reader.ir

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookIrBinaryCodec
import com.linleon.reader.model.BookIrChapter
import com.linleon.reader.model.BookIrManifest
import com.linleon.reader.model.BookRenderEngineMode
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.HeadingSource
import com.linleon.reader.model.IrBlock
import com.linleon.reader.model.IrFallbackReason
import com.linleon.reader.model.IrInline
import com.linleon.reader.model.IrMathFormat
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBookSearchHit
import com.linleon.reader.model.TextBookWindow
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.flattenIrInlines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** Result of opening a book via the Rust Book IR engine. */
sealed interface NativeIrOpenOutcome {
    data class Ready(
        val session: NativeBookIrSession,
        val analyzedBook: AnalyzedTextBook,
        val manifest: BookIrManifest,
        val initialWindow: TextBookWindow? = null,
    ) : NativeIrOpenOutcome

    data class FallbackToWebView(
        val reason: IrFallbackReason,
        val detail: String,
    ) : NativeIrOpenOutcome
}

/**
 * Manages a live Rust book handle (`libreader_ir.so`), lazily decodes & disk-caches RBIR chapters
 * into bounded [TextBookWindow] slices for the native Compose/Canvas pipeline, and caches embedded
 * images, `resvg`-rasterized SVGs, and themed MathML/LaTeX equation bitmaps.
 */
class NativeBookIrSession private constructor(
    private var handle: Long,
    val manifest: BookIrManifest,
    val format: BookFormat,
    private val chapterCacheDir: File?,
    private val chapterStartLines: IntArray,
    val totalVirtualLines: Int,
) : Closeable {
    private val imageCache =
        object : LruCache<String, Bitmap>(IMAGE_CACHE_BYTES) {
            override fun sizeOf(
                key: String,
                value: Bitmap,
            ): Int = value.allocationByteCount
        }

    private val chapterCache = LruCache<Int, BookIrChapter>(CHAPTER_MEMORY_CACHE_COUNT)

    @Volatile
    private var closed = false

    val chapterCount: Int get() = manifest.chapters.size

    /** Maps a chapter index to its deterministic virtual start line. */
    fun chapterStartLine(chapterIndex: Int): Int {
        if (chapterStartLines.isEmpty()) return 0
        return chapterStartLines[chapterIndex.coerceIn(0, chapterStartLines.lastIndex)]
    }

    /** Maps a chapter index to its deterministic exclusive virtual end line. */
    fun chapterEndLineExclusive(chapterIndex: Int): Int {
        if (chapterStartLines.isEmpty()) return totalVirtualLines
        val idx = chapterIndex.coerceIn(0, chapterStartLines.lastIndex)
        return if (idx + 1 < chapterStartLines.size) chapterStartLines[idx + 1] else totalVirtualLines
    }

    /** Binary-searches the chapter containing [lineIndex]. */
    fun findChapterForLine(lineIndex: Int): Int {
        if (chapterStartLines.size <= 1) return 0
        val target = lineIndex.coerceIn(0, (totalVirtualLines - 1).coerceAtLeast(0))
        val idx = chapterStartLines.binarySearch(target)
        return if (idx >= 0) idx else (-idx - 2).coerceIn(0, chapterStartLines.lastIndex)
    }

    /** Maps a 0..1 book progression to its chapter index using character-weighted spans. */
    fun findChapterForProgression(progression: Double): Int {
        val targetLine = (progression.coerceIn(0.0, 1.0) * (totalVirtualLines - 1).coerceAtLeast(1)).toInt()
        return findChapterForLine(targetLine)
    }

    /** Returns true when a saved `line:` index is consistent with the saved progression (same or adjacent chapter). */
    fun isLineConsistentWithProgression(
        lineIndex: Int,
        progression: Double,
    ): Boolean {
        if (chapterCount <= 1 || progression <= 0.0) return true
        val lineChapter = findChapterForLine(lineIndex)
        val progChapter = findChapterForProgression(progression)
        return kotlin.math.abs(lineChapter - progChapter) <= 1
    }

    /** Loads a single chapter from memory LRU, persistent disk RBIR cache, or Rust JNI. */
    fun loadChapterSync(chapterIndex: Int): BookIrChapter? {
        if (closed || chapterIndex !in manifest.chapters.indices) return null
        chapterCache.get(chapterIndex)?.let { return it }

        val chRef = manifest.chapters[chapterIndex]
        val diskFile = chapterCacheDir?.let { File(it, "ch_${chRef.index}.rbir") }
        if (diskFile != null && diskFile.isFile) {
            val cachedBytes = runCatching { diskFile.readBytes() }.getOrNull()
            val decoded = cachedBytes?.let { BookIrBinaryCodec.decodeChapter(it).getOrNull() }
            if (decoded != null) {
                chapterCache.put(chapterIndex, decoded)
                return decoded
            }
        }

        val freshBytes =
            synchronized(this) {
                if (closed || handle == 0L) null else NativeBookIrBridge.nativeLoadChapter(handle, chRef.index)
            } ?: return null

        val decoded = BookIrBinaryCodec.decodeChapter(freshBytes).getOrNull() ?: return null
        chapterCache.put(chapterIndex, decoded)
        if (diskFile != null) {
            writeBytesAtomically(diskFile, freshBytes)
        }
        return decoded
    }

    /** Builds a bounded [TextBookWindow] around [centerChapter] (radius ±[DEFAULT_WINDOW_RADIUS] chapters). */
    fun openWindowForChapter(centerChapter: Int): TextBookWindow {
        val lastIdx = (chapterCount - 1).coerceAtLeast(0)
        val safeCenter = centerChapter.coerceIn(0, lastIdx)
        val start = (safeCenter - DEFAULT_WINDOW_RADIUS).coerceAtLeast(0)
        val end = (safeCenter + DEFAULT_WINDOW_RADIUS).coerceAtMost(lastIdx)
        return buildWindow(start, end)
    }

    fun openWindowForLine(lineIndex: Int): TextBookWindow = openWindowForChapter(findChapterForLine(lineIndex))

    fun openWindowForProgression(progression: Double): TextBookWindow = openWindowForChapter(findChapterForProgression(progression))

    /** Slides or extends the active chapter window toward [direction] (`+1` forward, `-1` backward). */
    fun shiftWindow(
        current: TextBookWindow,
        direction: Int,
        anchorLine: Int,
    ): TextBookWindow {
        val lastIdx = (chapterCount - 1).coerceAtLeast(0)
        val anchorChapter = findChapterForLine(anchorLine)
        return if (direction > 0) {
            val newEnd = (current.endChunkInclusive + WINDOW_SHIFT_STEP).coerceAtMost(lastIdx)
            val newStart =
                maxOf(
                    current.startChunk,
                    (newEnd - MAX_WINDOW_CHAPTERS + 1).coerceAtLeast(0),
                ).coerceAtMost(anchorChapter)
            buildWindow(newStart, newEnd)
        } else {
            val newStart = (current.startChunk - WINDOW_SHIFT_STEP).coerceAtLeast(0)
            val newEnd =
                minOf(
                    current.endChunkInclusive,
                    (newStart + MAX_WINDOW_CHAPTERS - 1).coerceAtMost(lastIdx),
                ).coerceAtLeast(anchorChapter)
            buildWindow(newStart, newEnd)
        }
    }

    /** Searches across all chapters (using disk/memory cache) with bounded memory. */
    fun searchAll(
        query: String,
        maxResults: Int = DEFAULT_SEARCH_MAX_RESULTS,
        snippetRadius: Int = DEFAULT_SEARCH_SNIPPET_RADIUS,
        isCancelled: () -> Boolean = { false },
    ): List<TextBookSearchHit> {
        val needle = query.trim()
        if (needle.isEmpty() || maxResults <= 0 || closed) return emptyList()
        val hasNonAscii = needle.any { it.code > 0x7F }
        if (!hasNonAscii && needle.length < 2) return emptyList()

        val hits = mutableListOf<TextBookSearchHit>()
        val denom = (totalVirtualLines - 1).coerceAtLeast(1).toDouble()
        for (chIdx in manifest.chapters.indices) {
            if (isCancelled() || hits.size >= maxResults || closed) break
            val chapter = loadChapterSync(chIdx) ?: continue
            val startLine = chapterStartLine(chIdx)
            val endLine = chapterEndLineExclusive(chIdx)
            hits +=
                searchChapter(
                    manifest,
                    chapter,
                    chIdx,
                    startLine,
                    endLine,
                    denom,
                    needle,
                    maxResults - hits.size,
                    snippetRadius,
                    isCancelled,
                )
        }
        return hits
    }

    private fun buildWindow(
        startChapter: Int,
        endChapterInclusive: Int,
    ): TextBookWindow {
        val lastIdx = (chapterCount - 1).coerceAtLeast(0)
        val safeStart = startChapter.coerceIn(0, lastIdx)
        val safeEnd = endChapterInclusive.coerceIn(safeStart, lastIdx)
        val loaded = ArrayList<Pair<Int, BookIrChapter>>(safeEnd - safeStart + 1)
        for (idx in safeStart..safeEnd) {
            val ch = loadChapterSync(idx) ?: continue
            loaded += idx to ch
        }
        val analyzed =
            buildWindowAnalyzedTextBook(
                manifest = manifest,
                indexedChapters = loaded,
                chapterStartLines = chapterStartLines,
                totalVirtualLines = totalVirtualLines,
            )
        val startLine = chapterStartLine(safeStart)
        val endLineExclusive = chapterEndLineExclusive(safeEnd)
        return TextBookWindow(
            startChunk = safeStart,
            endChunkInclusive = safeEnd,
            totalChunks = chapterCount.coerceAtLeast(1),
            startByteOffset = startLine.toLong(),
            endByteOffset = endLineExclusive.toLong(),
            fileSizeBytes = totalVirtualLines.toLong(),
            startLineIndex = startLine,
            endLineIndexExclusive = endLineExclusive,
            totalLines = totalVirtualLines,
            analyzedBook = analyzed,
        )
    }

    /** Loads and decodes an embedded book image (including `.svg` via `resvg`) with LRU caching. */
    suspend fun loadBitmap(
        resourcePath: String,
        inkColorArgb: Int = DEFAULT_INK_ARGB,
    ): Bitmap? {
        if (closed || resourcePath.isBlank()) return null
        val isSvgExt = resourcePath.endsWith(".svg", ignoreCase = true)
        val cacheKey = if (isSvgExt) "$resourcePath#$inkColorArgb" else resourcePath
        imageCache.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            if (closed) return@withContext null
            val bytes =
                synchronized(this@NativeBookIrSession) {
                    if (closed || handle == 0L) null else NativeBookIrBridge.nativeLoadResource(handle, resourcePath)
                } ?: return@withContext null
            val effectiveBytes =
                if (isSvgExt || looksLikeSvg(bytes)) {
                    val svgXml = String(bytes, StandardCharsets.UTF_8)
                    NativeBookIrBridge.nativeRenderSvg(svgXml, MAX_IMAGE_DIM_PX, inkColorArgb)
                        ?: return@withContext null
                } else {
                    bytes
                }
            val decoded = decodeSampledBitmap(effectiveBytes, maxDimPx = MAX_IMAGE_DIM_PX) ?: return@withContext null
            imageCache.put(cacheKey, decoded)
            decoded
        }
    }

    /** Rasterizes an inline `<svg>` XML block to a themed Bitmap via Rust `resvg`. */
    suspend fun renderSvgBitmap(
        svgXml: String,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): Bitmap? {
        if (closed || svgXml.isBlank() || !NativeBookIrBridge.isAvailable) return null
        val key = svgCacheKey(svgXml, maxWidthPx, inkColorArgb)
        imageCache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            if (closed) return@withContext null
            val pngBytes =
                NativeBookIrBridge.nativeRenderSvg(svgXml, maxWidthPx.coerceIn(64, MAX_IMAGE_DIM_PX), inkColorArgb)
                    ?: return@withContext null
            val decoded = decodeSampledBitmap(pngBytes, maxDimPx = MAX_IMAGE_DIM_PX) ?: return@withContext null
            imageCache.put(key, decoded)
            decoded
        }
    }

    /** Rasterizes a MathML or LaTeX equation to a themed Bitmap via Rust SVG + `resvg`. */
    suspend fun renderMathBitmap(
        source: String,
        format: IrMathFormat,
        display: Boolean,
        fontSizePx: Float,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): Bitmap? {
        if (closed || source.isBlank() || !NativeBookIrBridge.isAvailable) return null
        val key = mathCacheKey(source, format, display, fontSizePx, maxWidthPx, inkColorArgb)
        imageCache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            if (closed) return@withContext null
            val pngBytes =
                NativeBookIrBridge.nativeRenderMath(
                    source = source,
                    formatCode = format.code,
                    display = display,
                    fontSizePx = fontSizePx.coerceIn(14f, 96f),
                    maxWidthPx = maxWidthPx.coerceIn(64, MAX_IMAGE_DIM_PX),
                    inkColorArgb = inkColorArgb,
                ) ?: return@withContext null
            val decoded = decodeSampledBitmap(pngBytes, maxDimPx = MAX_IMAGE_DIM_PX) ?: return@withContext null
            imageCache.put(key, decoded)
            decoded
        }
    }

    /** Synchronous cache lookup for procedural Canvas/Bitmap page-turn renderers. */
    fun getCachedBitmap(resourcePath: String): Bitmap? = if (closed || resourcePath.isBlank()) null else imageCache.get(resourcePath)

    fun getCachedSvgBitmap(
        svgXml: String,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): Bitmap? = if (closed || svgXml.isBlank()) null else imageCache.get(svgCacheKey(svgXml, maxWidthPx, inkColorArgb))

    fun getCachedMathBitmap(
        source: String,
        format: IrMathFormat,
        display: Boolean,
        fontSizePx: Float,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): Bitmap? =
        if (closed ||
            source.isBlank()
        ) {
            null
        } else {
            imageCache.get(mathCacheKey(source, format, display, fontSizePx, maxWidthPx, inkColorArgb))
        }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            val h = handle
            handle = 0L
            if (h != 0L && NativeBookIrBridge.isAvailable) {
                NativeBookIrBridge.nativeCloseBook(h)
            }
            imageCache.evictAll()
            chapterCache.evictAll()
        }
    }

    companion object {
        private const val IMAGE_CACHE_BYTES = 24 * 1024 * 1024 // 24 MB LRU
        private const val CHAPTER_MEMORY_CACHE_COUNT = 16
        private const val MAX_IMAGE_DIM_PX = 1600
        private const val MAX_PARAGRAPH_CHARS = 1200
        private const val DEFAULT_INK_ARGB = 0xFF1A1A1A.toInt()
        private const val DEFAULT_MAX_TABLE_COLUMNS = 5
        private const val MIN_CHAPTER_VIRTUAL_LINES = 1_000
        private const val DEFAULT_WINDOW_RADIUS = 1 // 3 chapters loaded on open
        private const val WINDOW_SHIFT_STEP = 2
        private const val MAX_WINDOW_CHAPTERS = 7
        private const val IR_CHAPTER_CACHE_DIR = "ir_chapters"
        private const val IR_CACHE_VERSION = 1
        private const val DEFAULT_SEARCH_MAX_RESULTS = 200
        private const val DEFAULT_SEARCH_SNIPPET_RADIUS = 36

        private fun svgCacheKey(
            svgXml: String,
            maxWidthPx: Int,
            inkColorArgb: Int,
        ): String = "svg:${svgXml.hashCode()}:${svgXml.length}:$maxWidthPx:$inkColorArgb"

        private fun mathCacheKey(
            source: String,
            format: IrMathFormat,
            display: Boolean,
            fontSizePx: Float,
            maxWidthPx: Int,
            inkColorArgb: Int,
        ): String = "math:${format.code}:$display:${fontSizePx.toInt()}:$maxWidthPx:$inkColorArgb:${source.hashCode()}:${source.length}"

        private fun looksLikeSvg(bytes: ByteArray): Boolean {
            if (bytes.size < 8) return false
            val head = String(bytes, 0, minOf(bytes.size, 256), StandardCharsets.UTF_8).trimStart()
            return head.startsWith("<svg", ignoreCase = true) ||
                (head.startsWith("<?xml", ignoreCase = true) && head.contains("<svg", ignoreCase = true))
        }

        internal fun searchChapter(
            manifest: BookIrManifest,
            chapter: BookIrChapter,
            chIdx: Int,
            startLine: Int,
            endLine: Int,
            denom: Double,
            needle: String,
            maxResults: Int,
            snippetRadius: Int,
            isCancelled: () -> Boolean,
        ): List<TextBookSearchHit> {
            val hits = mutableListOf<TextBookSearchHit>()
            val span = (endLine - startLine).coerceAtLeast(1)
            val chapterTitle = chapter.title.ifBlank { manifest.chapters[chIdx].title }
            // Store local slots until we know the denominator, retaining only one block of text.
            var slotCount = 0
            // The window inserts a title before block zero when the chapter has no leading heading.
            val firstIndex = if (needsChapterHeading(manifest, chapter)) -1 else 0
            for (index in firstIndex until chapter.blocks.size) {
                if (isCancelled()) return emptyList()
                val text =
                    if (index < 0) {
                        chapter.title.trim()
                    } else {
                        searchSlot(chapter.blocks[index], hits.size >= maxResults, isCancelled)
                    }
                if (isCancelled()) return emptyList()
                if (text == null) continue
                val slot = slotCount++
                if (text.isEmpty() || hits.size >= maxResults) continue
                var searchFrom = 0
                while (hits.size < maxResults) {
                    if (isCancelled()) return emptyList()
                    var idx = searchFrom
                    val last = text.length - needle.length
                    while (idx <= last && !text.regionMatches(idx, needle, 0, needle.length, ignoreCase = true)) {
                        idx++
                        if (idx % 4096 == 0 && isCancelled()) return emptyList()
                    }
                    if (idx > last) break
                    var start = (idx - snippetRadius).coerceAtLeast(0)
                    var end = (idx + needle.length + snippetRadius).coerceAtMost(text.length)
                    if (start > 0 && text[start].isLowSurrogate()) start--
                    if (end < text.length && text[end].isLowSurrogate()) end++
                    val prefix = if (start > 0) "…" else ""
                    val suffix = if (end < text.length) "…" else ""
                    val rawSlice = text.substring(start, end).replace('\n', ' ')
                    val leadingTrim = rawSlice.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                    val body = rawSlice.trim()
                    val snippet = prefix + body + suffix
                    val matchStart = (prefix.length + (idx - start) - leadingTrim).coerceIn(0, snippet.length)
                    val matchEnd = (matchStart + needle.length).coerceIn(matchStart, snippet.length)
                    hits +=
                        TextBookSearchHit(
                            lineIndex = slot,
                            snippet = snippet,
                            chapterTitle = chapterTitle,
                            progression = 0.0,
                            matchStartInSnippet = matchStart,
                            matchEndInSnippet = matchEnd,
                            charOffsetInLine = idx,
                        )
                    searchFrom = idx + needle.length.coerceAtLeast(1)
                }
            }
            return hits.map { hit ->
                val line = startLine + (hit.lineIndex.toLong() * span / slotCount).toInt()
                hit.copy(lineIndex = line, progression = (line.toDouble() / denom).coerceIn(0.0, 1.0))
            }
        }

        private fun needsChapterHeading(
            manifest: BookIrManifest,
            chapter: BookIrChapter,
        ): Boolean = manifest.chapters.size > 1 && chapter.title.isNotBlank() && chapter.blocks.firstOrNull() !is IrBlock.Heading

        // Null means omitted from the window. Empty text reserves a visible, unsearchable line.
        private fun searchSlot(
            block: IrBlock,
            countOnly: Boolean,
            isCancelled: () -> Boolean,
        ): String? =
            when (block) {
                is IrBlock.Heading -> searchText(block.inlines, countOnly, isCancelled)?.trim()
                is IrBlock.Paragraph -> searchText(block.inlines, countOnly, isCancelled)
                is IrBlock.BlockQuote -> searchText(block.inlines, countOnly, isCancelled)
                is IrBlock.ListItem -> searchText(block.inlines, countOnly, isCancelled)
                is IrBlock.CodeBlock -> block.code.takeIf { it.isNotBlank() }
                is IrBlock.Table ->
                    block.rows.takeIf { it.isNotEmpty() }?.let { rows ->
                        if (countOnly) "" else searchTableText(rows, isCancelled)
                    }
                is IrBlock.Image -> if (block.resourcePath.isNotBlank()) "" else null
                is IrBlock.Svg -> if (block.svgXml.isNotBlank()) "" else null
                is IrBlock.Math -> if (block.source.isNotBlank()) "" else null
                IrBlock.ThematicBreak, IrBlock.PageBreak -> ""
            }

        private fun searchTableText(
            rows: List<List<String>>,
            isCancelled: () -> Boolean,
        ): String? =
            buildString {
                var cells = 0
                rows.forEachIndexed { rowIndex, row ->
                    if (rowIndex % 256 == 0 && isCancelled()) return null
                    if (rowIndex > 0) append(' ')
                    row.forEachIndexed { columnIndex, cell ->
                        if (cells++ % 256 == 0 && isCancelled()) return null
                        if (columnIndex > 0) append(' ')
                        append(cell)
                    }
                }
            }

        private fun searchText(
            inlines: List<IrInline>,
            countOnly: Boolean,
            isCancelled: () -> Boolean,
        ): String? {
            // Inline text concatenates without separators. Bound temporary style spans per batch.
            val batchSize = 256
            if (!countOnly) {
                if (inlines.size <= batchSize) return flattenIrInlines(inlines).first.takeIf { it.isNotBlank() }
                val text = StringBuilder()
                for (start in inlines.indices step batchSize) {
                    if (isCancelled()) return null
                    text.append(flattenIrInlines(inlines.subList(start, minOf(start + batchSize, inlines.size))).first)
                }
                return text.toString().takeIf { it.isNotBlank() }
            }
            for ((index, inline) in inlines.withIndex()) {
                if (index % batchSize == 0 && isCancelled()) return null
                val visible =
                    when (inline) {
                        is IrInline.Text -> inline.text.isNotBlank()
                        is IrInline.Link -> inline.text.isNotBlank()
                        is IrInline.Ruby -> inline.base.isNotBlank() || inline.annotation.isNotBlank()
                        is IrInline.InlineImage -> inline.alt.isNotBlank()
                        is IrInline.Math -> flattenIrInlines(listOf(inline)).first.isNotBlank()
                        IrInline.LineBreak -> false
                    }
                if (visible) return ""
            }
            return null
        }

        private fun paragraphEnd(
            text: String,
            start: Int,
        ): Int {
            val end = minOf(text.length, start + MAX_PARAGRAPH_CHARS)
            return if (end < text.length && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end - 1 else end
        }

        private fun computeChapterVirtualLayout(manifest: BookIrManifest): Pair<IntArray, Int> {
            val count = manifest.chapters.size
            if (count == 0) return IntArray(0) to 1
            val starts = IntArray(count)
            var cursor = 0L
            for (i in 0 until count) {
                starts[i] = cursor.coerceAtMost(Int.MAX_VALUE.toLong() - 1L).toInt()
                val weight =
                    manifest.chapters[i]
                        .estimatedChars
                        .coerceAtLeast(MIN_CHAPTER_VIRTUAL_LINES)
                        .toLong()
                cursor += weight
            }
            val total = cursor.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
            return starts to total
        }

        private fun prepareChapterCacheDir(
            baseCacheDir: File?,
            filePath: String,
            supportsSvg: Boolean,
            supportsMath: Boolean,
            maxTableColumns: Int,
        ): File? {
            if (baseCacheDir == null) return null
            val sourceFile = File(filePath)
            if (!sourceFile.isFile) return null
            val digest =
                MessageDigest
                    .getInstance("SHA-256")
                    .digest(filePath.toByteArray(StandardCharsets.UTF_8))
                    .take(12)
                    .joinToString("") { "%02x".format(it) }
            val bookDir = File(File(baseCacheDir, IR_CHAPTER_CACHE_DIR), digest)
            val expectedMeta =
                "$IR_CACHE_VERSION|${sourceFile.length()}|${sourceFile.lastModified()}|$supportsSvg|$supportsMath|$maxTableColumns"
            val metaFile = File(bookDir, "meta.txt")
            val currentMeta = runCatching { if (metaFile.isFile) metaFile.readText() else null }.getOrNull()
            if (currentMeta != expectedMeta) {
                if (bookDir.exists()) {
                    bookDir.listFiles()?.forEach { runCatching { it.delete() } }
                }
                bookDir.mkdirs()
                runCatching { metaFile.writeText(expectedMeta) }
            }
            return bookDir
        }

        private fun writeBytesAtomically(
            target: File,
            bytes: ByteArray,
        ) {
            runCatching {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, ".${target.name}.tmp")
                tmp.writeBytes(bytes)
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }
        }

        /**
         * Opens [filePath] in the Rust IR engine with capability negotiation, persistent disk
         * chapter caching, and lazy windowed chapter loading so opening any size EPUB/AZW3/MOBI
         * only decodes the chapters around the active reading position.
         */
        suspend fun open(
            filePath: String,
            format: BookFormat,
            mode: BookRenderEngineMode,
            supportsSvg: Boolean = true,
            supportsMath: Boolean = true,
            maxTableColumns: Int = DEFAULT_MAX_TABLE_COLUMNS,
            cacheDir: File? = null,
            initialLine: Int? = null,
            initialProgression: Double = 0.0,
        ): NativeIrOpenOutcome =
            withContext(Dispatchers.IO) {
                if (mode == BookRenderEngineMode.COMPATIBILITY_WEBVIEW) {
                    return@withContext NativeIrOpenOutcome.FallbackToWebView(
                        reason = IrFallbackReason.NONE,
                        detail = "Compatibility mode selected",
                    )
                }
                if (!NativeBookIrBridge.isAvailable) {
                    return@withContext NativeIrOpenOutcome.FallbackToWebView(
                        reason = IrFallbackReason.UNSUPPORTED_LAYOUT,
                        detail = "Native Rust IR library unavailable on this ABI",
                    )
                }

                val handle =
                    NativeBookIrBridge.nativeOpenBookWithCaps(
                        path = filePath,
                        formatHint = format.extension,
                        supportsSvg = supportsSvg,
                        supportsMath = supportsMath,
                        maxTableColumns = maxTableColumns,
                    )
                if (handle == 0L) {
                    val err = NativeBookIrBridge.nativeLastError().ifBlank { "Rust parser failed to open file" }
                    return@withContext NativeIrOpenOutcome.FallbackToWebView(
                        reason = IrFallbackReason.PARSE_ERROR,
                        detail = err,
                    )
                }

                var committed = false
                try {
                    val bookCacheDir =
                        prepareChapterCacheDir(
                            baseCacheDir = cacheDir,
                            filePath = filePath,
                            supportsSvg = supportsSvg,
                            supportsMath = supportsMath,
                            maxTableColumns = maxTableColumns,
                        )
                    val manifestFile = bookCacheDir?.let { File(it, "manifest.rbir") }
                    val cachedManifest =
                        manifestFile
                            ?.takeIf { it.isFile }
                            ?.let { runCatching { it.readBytes() }.getOrNull() }
                            ?.let { BookIrBinaryCodec.decodeManifest(it).getOrNull() }
                    val manifest =
                        cachedManifest ?: run {
                            val manifestBytes = NativeBookIrBridge.nativeGetManifest(handle)
                            val decoded = manifestBytes?.let { BookIrBinaryCodec.decodeManifest(it).getOrNull() }
                            if (decoded != null && manifestFile != null && manifestBytes != null) {
                                writeBytesAtomically(manifestFile, manifestBytes)
                            }
                            decoded
                        }
                    if (manifest == null) {
                        return@withContext NativeIrOpenOutcome.FallbackToWebView(
                            reason = IrFallbackReason.PARSE_ERROR,
                            detail = "Failed to decode RBIR manifest",
                        )
                    }

                    if (manifest.fallbackReason.requiresFallback &&
                        (mode == BookRenderEngineMode.AUTO || manifest.fallbackReason == IrFallbackReason.DRM_ENCRYPTED)
                    ) {
                        return@withContext NativeIrOpenOutcome.FallbackToWebView(
                            reason = manifest.fallbackReason,
                            detail = manifest.fallbackDetail,
                        )
                    }

                    if (manifest.chapters.isEmpty()) {
                        return@withContext NativeIrOpenOutcome.FallbackToWebView(
                            reason = IrFallbackReason.PARSE_ERROR,
                            detail = "No readable chapters found in IR manifest",
                        )
                    }

                    val (chapterStartLines, totalVirtualLines) = computeChapterVirtualLayout(manifest)
                    val session =
                        NativeBookIrSession(
                            handle = handle,
                            manifest = manifest,
                            format = format,
                            chapterCacheDir = bookCacheDir,
                            chapterStartLines = chapterStartLines,
                            totalVirtualLines = totalVirtualLines,
                        )

                    val centerChapter =
                        when {
                            initialLine != null && session.isLineConsistentWithProgression(initialLine, initialProgression) ->
                                session.findChapterForLine(initialLine)
                            initialProgression > 0.0 -> session.findChapterForProgression(initialProgression)
                            else -> 0
                        }
                    val lastIdx = manifest.chapters.lastIndex
                    val startCh = (centerChapter - DEFAULT_WINDOW_RADIUS).coerceAtLeast(0)
                    val endCh = (centerChapter + DEFAULT_WINDOW_RADIUS).coerceAtMost(lastIdx)
                    for (idx in startCh..endCh) {
                        coroutineContext.ensureActive()
                        val ch = session.loadChapterSync(idx)
                        if (ch == null) {
                            return@withContext NativeIrOpenOutcome.FallbackToWebView(
                                reason = IrFallbackReason.PARSE_ERROR,
                                detail = "Failed to load chapter ${manifest.chapters[idx].index} (${manifest.chapters[idx].href})",
                            )
                        }
                        if (ch.fallbackReason.requiresFallback && mode == BookRenderEngineMode.AUTO) {
                            return@withContext NativeIrOpenOutcome.FallbackToWebView(
                                reason = ch.fallbackReason,
                                detail = ch.fallbackDetail.ifBlank { "Complex chapter layout detected" },
                            )
                        }
                    }

                    val window = session.openWindowForChapter(centerChapter)
                    if (window.analyzedBook.blocks.isEmpty()) {
                        // Initial chapter(s) might be an empty cover/spacer; try chapter 0..min(lastIdx, 4) before falling back.
                        val probeWindow = session.buildWindow(0, minOf(lastIdx, 4))
                        if (probeWindow.analyzedBook.blocks.isEmpty()) {
                            return@withContext NativeIrOpenOutcome.FallbackToWebView(
                                reason = IrFallbackReason.PARSE_ERROR,
                                detail = "No renderable blocks extracted",
                            )
                        }
                        committed = true
                        return@withContext NativeIrOpenOutcome.Ready(
                            session = session,
                            analyzedBook = probeWindow.analyzedBook,
                            manifest = manifest,
                            initialWindow = probeWindow,
                        )
                    }

                    committed = true
                    NativeIrOpenOutcome.Ready(
                        session = session,
                        analyzedBook = window.analyzedBook,
                        manifest = manifest,
                        initialWindow = window,
                    )
                } finally {
                    if (!committed) {
                        NativeBookIrBridge.nativeCloseBook(handle)
                    }
                }
            }

        internal fun buildWindowAnalyzedTextBook(
            manifest: BookIrManifest,
            indexedChapters: List<Pair<Int, BookIrChapter>>,
            chapterStartLines: IntArray,
            totalVirtualLines: Int,
        ): AnalyzedTextBook {
            val rawBlocks = mutableListOf<TextBlock>()
            val headings = mutableListOf<DetectedHeading>()
            val anchorToLine = HashMap<Pair<Int, String>, Int>()
            val denom = (totalVirtualLines - 1).coerceAtLeast(1).toDouble()
            var blockIndex = 0

            for ((manifestIdx, chapter) in indexedChapters) {
                val startLine = chapterStartLines.getOrElse(manifestIdx) { 0 }
                val endLineExclusive =
                    if (manifestIdx + 1 < chapterStartLines.size) chapterStartLines[manifestIdx + 1] else totalVirtualLines
                val chapterSpan = (endLineExclusive - startLine).coerceAtLeast(1)

                val chapterBlocks = mutableListOf<TextBlock>()
                val chapterHeadings = mutableListOf<DetectedHeading>()
                var localSlot = 0

                val chapterTitle = chapter.title.trim()
                if (needsChapterHeading(manifest, chapter)) {
                    chapterHeadings +=
                        DetectedHeading(
                            lineIndex = localSlot,
                            text = chapterTitle,
                            level = 1,
                            source = HeadingSource.EXPLICIT_MARKDOWN,
                        )
                    chapterBlocks +=
                        TextBlock.Heading(
                            index = blockIndex++,
                            lineIndex = localSlot++,
                            progression = 0.0,
                            level = 1,
                            text = chapterTitle,
                            source = HeadingSource.EXPLICIT_MARKDOWN,
                        )
                }

                val localAnchorSlots = mutableListOf<Pair<String, Int>>()
                for (irBlock in chapter.blocks) {
                    val blockAnchorId =
                        when (irBlock) {
                            is IrBlock.Heading -> irBlock.id
                            is IrBlock.Paragraph -> irBlock.id
                            is IrBlock.BlockQuote -> irBlock.id
                            is IrBlock.ListItem -> irBlock.id
                            is IrBlock.CodeBlock -> irBlock.id
                            is IrBlock.Image -> irBlock.id
                            is IrBlock.Table -> irBlock.id
                            is IrBlock.Svg -> irBlock.id
                            is IrBlock.Math -> irBlock.id
                            IrBlock.ThematicBreak, IrBlock.PageBreak -> ""
                        }
                    if (blockAnchorId.isNotBlank()) {
                        localAnchorSlots += blockAnchorId to localSlot
                    }
                    when (irBlock) {
                        is IrBlock.Heading -> {
                            val (text, spans) = flattenIrInlines(irBlock.inlines)
                            val trimmed = text.trim()
                            if (trimmed.isNotEmpty()) {
                                chapterHeadings +=
                                    DetectedHeading(
                                        lineIndex = localSlot,
                                        text = trimmed,
                                        level = irBlock.level.coerceIn(1, 6),
                                        source = HeadingSource.EXPLICIT_MARKDOWN,
                                    )
                                chapterBlocks +=
                                    TextBlock.Heading(
                                        index = blockIndex++,
                                        lineIndex = localSlot++,
                                        progression = 0.0,
                                        level = irBlock.level.coerceIn(1, 6),
                                        text = trimmed,
                                        source = HeadingSource.EXPLICIT_MARKDOWN,
                                        spans = spans,
                                    )
                            }
                        }
                        is IrBlock.Paragraph -> {
                            val (text, spans) = flattenIrInlines(irBlock.inlines)
                            if (text.isNotBlank()) {
                                if (text.length <= MAX_PARAGRAPH_CHARS || spans.isNotEmpty()) {
                                    chapterBlocks +=
                                        TextBlock.Paragraph(
                                            index = blockIndex++,
                                            lineIndex = localSlot++,
                                            progression = 0.0,
                                            text = text,
                                            spans = spans,
                                            align = irBlock.style.align,
                                        )
                                } else {
                                    val baseSlot = localSlot++
                                    var start = 0
                                    while (start < text.length) {
                                        val end = paragraphEnd(text, start)
                                        chapterBlocks +=
                                            TextBlock.Paragraph(
                                                index = blockIndex++,
                                                lineIndex = baseSlot,
                                                progression = 0.0,
                                                text = text.substring(start, end),
                                                align = irBlock.style.align,
                                            )
                                        start = end
                                    }
                                }
                            }
                        }
                        is IrBlock.BlockQuote -> {
                            val (text, spans) = flattenIrInlines(irBlock.inlines)
                            if (text.isNotBlank()) {
                                chapterBlocks +=
                                    TextBlock.BlockQuote(
                                        index = blockIndex++,
                                        lineIndex = localSlot++,
                                        progression = 0.0,
                                        text = text,
                                        spans = spans,
                                    )
                            }
                        }
                        is IrBlock.ListItem -> {
                            val (text, spans) = flattenIrInlines(irBlock.inlines)
                            if (text.isNotBlank()) {
                                chapterBlocks +=
                                    TextBlock.ListItem(
                                        index = blockIndex++,
                                        lineIndex = localSlot++,
                                        progression = 0.0,
                                        marker = irBlock.marker.ifBlank { "•" },
                                        text = text,
                                        spans = spans,
                                    )
                            }
                        }
                        is IrBlock.CodeBlock -> {
                            if (irBlock.code.isNotBlank()) {
                                chapterBlocks +=
                                    TextBlock.CodeBlock(
                                        index = blockIndex++,
                                        lineIndex = localSlot++,
                                        progression = 0.0,
                                        language = irBlock.language,
                                        code = irBlock.code,
                                    )
                            }
                        }
                        is IrBlock.Image -> {
                            if (irBlock.resourcePath.isNotBlank()) {
                                chapterBlocks +=
                                    TextBlock.Image(
                                        index = blockIndex++,
                                        lineIndex = localSlot++,
                                        progression = 0.0,
                                        resourcePath = irBlock.resourcePath,
                                        alt = irBlock.alt,
                                        caption = irBlock.caption,
                                        widthPx = irBlock.widthPx,
                                        heightPx = irBlock.heightPx,
                                    )
                            }
                        }
                        is IrBlock.Table -> {
                            if (irBlock.rows.isNotEmpty()) {
                                chapterBlocks +=
                                    TextBlock.Table(
                                        index = blockIndex++,
                                        lineIndex = localSlot++,
                                        progression = 0.0,
                                        rows = irBlock.rows,
                                    )
                            }
                        }
                        is IrBlock.Svg -> {
                            if (irBlock.svgXml.isNotBlank()) {
                                chapterBlocks +=
                                    TextBlock.Svg(
                                        index = blockIndex++,
                                        lineIndex = localSlot++,
                                        progression = 0.0,
                                        svgXml = irBlock.svgXml,
                                        widthPx = irBlock.widthPx,
                                        heightPx = irBlock.heightPx,
                                        alt = irBlock.alt,
                                    )
                            }
                        }
                        is IrBlock.Math -> {
                            if (irBlock.source.isNotBlank()) {
                                chapterBlocks +=
                                    TextBlock.Math(
                                        index = blockIndex++,
                                        lineIndex = localSlot++,
                                        progression = 0.0,
                                        format = irBlock.format,
                                        display = irBlock.display,
                                        source = irBlock.source,
                                    )
                            }
                        }
                        IrBlock.ThematicBreak, IrBlock.PageBreak -> {
                            chapterBlocks +=
                                TextBlock.ThematicBreak(
                                    index = blockIndex++,
                                    lineIndex = localSlot++,
                                    progression = 0.0,
                                )
                        }
                    }
                }

                val totalLocal = localSlot.coerceAtLeast(1)

                fun mapLocalToVirtual(slot: Int): Int =
                    (startLine + ((slot.toLong() * chapterSpan) / totalLocal).toInt())
                        .coerceIn(startLine, (endLineExclusive - 1).coerceAtLeast(startLine))

                for ((anchorId, slot) in localAnchorSlots) {
                    anchorToLine.putIfAbsent(chapter.chapterIndex to anchorId, mapLocalToVirtual(slot))
                }
                for (h in chapterHeadings) {
                    headings += h.copy(lineIndex = mapLocalToVirtual(h.lineIndex))
                }
                for (b in chapterBlocks) {
                    val vLine = mapLocalToVirtual(b.lineIndex)
                    val prog = (vLine.toDouble() / denom).coerceIn(0.0, 1.0)
                    rawBlocks +=
                        when (b) {
                            is TextBlock.Heading -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.Paragraph -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.ListItem -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.CodeBlock -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.BlockQuote -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.Image -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.Table -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.Svg -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.Math -> b.copy(lineIndex = vLine, progression = prog)
                            is TextBlock.ThematicBreak -> b.copy(lineIndex = vLine, progression = prog)
                        }
                }
            }

            val chapterIndexToStartLine = HashMap<Int, Int>(manifest.chapters.size)
            manifest.chapters.forEachIndexed { idx, ref ->
                chapterIndexToStartLine[ref.index] = chapterStartLines.getOrElse(idx) { 0 }
            }
            val tocItems =
                if (manifest.toc.isNotEmpty()) {
                    manifest.toc.mapNotNull { node ->
                        val anchorLine =
                            node.anchorId
                                .takeIf { it.isNotBlank() }
                                ?.let { anchorToLine[node.chapterIndex to it] }
                        val startLine = anchorLine ?: chapterIndexToStartLine[node.chapterIndex] ?: return@mapNotNull null
                        TocItem(
                            href = "line:$startLine",
                            title = node.title,
                            level = node.level,
                        )
                    }
                } else {
                    manifest.chapters.mapIndexed { idx, ref ->
                        TocItem(
                            href = "line:${chapterStartLines.getOrElse(idx) { 0 }}",
                            title = ref.title.ifBlank { "Chapter ${idx + 1}" },
                            level = 0,
                        )
                    }
                }

            return AnalyzedTextBook(
                blocks = rawBlocks,
                tocItems = tocItems,
                headings = headings,
                suggestedTitle = manifest.title.takeIf { it.isNotBlank() },
            )
        }

        internal fun buildAnalyzedTextBook(
            manifest: BookIrManifest,
            chapters: List<BookIrChapter>,
        ): AnalyzedTextBook {
            val rawBlocks = mutableListOf<TextBlock>()
            val headings = mutableListOf<DetectedHeading>()
            val chapterStartLine = HashMap<Int, Int>(chapters.size)
            val anchorToLine = HashMap<Pair<Int, String>, Int>()

            var blockIndex = 0
            var lineIndex = 0

            for (chapter in chapters) {
                chapterStartLine[chapter.chapterIndex] = lineIndex
                val chapterTitle = chapter.title.trim()
                val firstBlockIsHeading = chapter.blocks.firstOrNull() is IrBlock.Heading
                if (chapterTitle.isNotEmpty() && !firstBlockIsHeading && chapters.size > 1) {
                    headings +=
                        DetectedHeading(
                            lineIndex = lineIndex,
                            text = chapterTitle,
                            level = 1,
                            source = HeadingSource.EXPLICIT_MARKDOWN,
                        )
                    rawBlocks +=
                        TextBlock.Heading(
                            index = blockIndex++,
                            lineIndex = lineIndex++,
                            progression = 0.0,
                            level = 1,
                            text = chapterTitle,
                            source = HeadingSource.EXPLICIT_MARKDOWN,
                        )
                }

                for (irBlock in chapter.blocks) {
                    val blockAnchorId =
                        when (irBlock) {
                            is IrBlock.Heading -> irBlock.id
                            is IrBlock.Paragraph -> irBlock.id
                            is IrBlock.BlockQuote -> irBlock.id
                            is IrBlock.ListItem -> irBlock.id
                            is IrBlock.CodeBlock -> irBlock.id
                            is IrBlock.Image -> irBlock.id
                            is IrBlock.Table -> irBlock.id
                            is IrBlock.Svg -> irBlock.id
                            is IrBlock.Math -> irBlock.id
                            IrBlock.ThematicBreak, IrBlock.PageBreak -> ""
                        }
                    if (blockAnchorId.isNotBlank()) {
                        anchorToLine.putIfAbsent(chapter.chapterIndex to blockAnchorId, lineIndex)
                    }
                    when (irBlock) {
                        is IrBlock.Heading -> {
                            val (text, spans) = flattenIrInlines(irBlock.inlines)
                            val trimmed = text.trim()
                            if (trimmed.isNotEmpty()) {
                                headings +=
                                    DetectedHeading(
                                        lineIndex = lineIndex,
                                        text = trimmed,
                                        level = irBlock.level.coerceIn(1, 6),
                                        source = HeadingSource.EXPLICIT_MARKDOWN,
                                    )
                                rawBlocks +=
                                    TextBlock.Heading(
                                        index = blockIndex++,
                                        lineIndex = lineIndex++,
                                        progression = 0.0,
                                        level = irBlock.level.coerceIn(1, 6),
                                        text = trimmed,
                                        source = HeadingSource.EXPLICIT_MARKDOWN,
                                        spans = spans,
                                    )
                            }
                        }
                        is IrBlock.Paragraph -> {
                            val (text, spans) = flattenIrInlines(irBlock.inlines)
                            if (text.isNotBlank()) {
                                if (text.length <= MAX_PARAGRAPH_CHARS || spans.isNotEmpty()) {
                                    rawBlocks +=
                                        TextBlock.Paragraph(
                                            index = blockIndex++,
                                            lineIndex = lineIndex++,
                                            progression = 0.0,
                                            text = text,
                                            spans = spans,
                                            align = irBlock.style.align,
                                        )
                                } else {
                                    val baseLine = lineIndex++
                                    var start = 0
                                    while (start < text.length) {
                                        val end = paragraphEnd(text, start)
                                        rawBlocks +=
                                            TextBlock.Paragraph(
                                                index = blockIndex++,
                                                lineIndex = baseLine,
                                                progression = 0.0,
                                                text = text.substring(start, end),
                                                align = irBlock.style.align,
                                            )
                                        start = end
                                    }
                                }
                            }
                        }
                        is IrBlock.BlockQuote -> {
                            val (text, spans) = flattenIrInlines(irBlock.inlines)
                            if (text.isNotBlank()) {
                                rawBlocks +=
                                    TextBlock.BlockQuote(
                                        index = blockIndex++,
                                        lineIndex = lineIndex++,
                                        progression = 0.0,
                                        text = text,
                                        spans = spans,
                                    )
                            }
                        }
                        is IrBlock.ListItem -> {
                            val (text, spans) = flattenIrInlines(irBlock.inlines)
                            if (text.isNotBlank()) {
                                rawBlocks +=
                                    TextBlock.ListItem(
                                        index = blockIndex++,
                                        lineIndex = lineIndex++,
                                        progression = 0.0,
                                        marker = irBlock.marker.ifBlank { "•" },
                                        text = text,
                                        spans = spans,
                                    )
                            }
                        }
                        is IrBlock.CodeBlock -> {
                            if (irBlock.code.isNotBlank()) {
                                rawBlocks +=
                                    TextBlock.CodeBlock(
                                        index = blockIndex++,
                                        lineIndex = lineIndex++,
                                        progression = 0.0,
                                        language = irBlock.language,
                                        code = irBlock.code,
                                    )
                            }
                        }
                        is IrBlock.Image -> {
                            if (irBlock.resourcePath.isNotBlank()) {
                                rawBlocks +=
                                    TextBlock.Image(
                                        index = blockIndex++,
                                        lineIndex = lineIndex++,
                                        progression = 0.0,
                                        resourcePath = irBlock.resourcePath,
                                        alt = irBlock.alt,
                                        caption = irBlock.caption,
                                        widthPx = irBlock.widthPx,
                                        heightPx = irBlock.heightPx,
                                    )
                            }
                        }
                        is IrBlock.Table -> {
                            if (irBlock.rows.isNotEmpty()) {
                                rawBlocks +=
                                    TextBlock.Table(
                                        index = blockIndex++,
                                        lineIndex = lineIndex++,
                                        progression = 0.0,
                                        rows = irBlock.rows,
                                    )
                            }
                        }
                        is IrBlock.Svg -> {
                            if (irBlock.svgXml.isNotBlank()) {
                                rawBlocks +=
                                    TextBlock.Svg(
                                        index = blockIndex++,
                                        lineIndex = lineIndex++,
                                        progression = 0.0,
                                        svgXml = irBlock.svgXml,
                                        widthPx = irBlock.widthPx,
                                        heightPx = irBlock.heightPx,
                                        alt = irBlock.alt,
                                    )
                            }
                        }
                        is IrBlock.Math -> {
                            if (irBlock.source.isNotBlank()) {
                                rawBlocks +=
                                    TextBlock.Math(
                                        index = blockIndex++,
                                        lineIndex = lineIndex++,
                                        progression = 0.0,
                                        format = irBlock.format,
                                        display = irBlock.display,
                                        source = irBlock.source,
                                    )
                            }
                        }
                        IrBlock.ThematicBreak, IrBlock.PageBreak -> {
                            rawBlocks +=
                                TextBlock.ThematicBreak(
                                    index = blockIndex++,
                                    lineIndex = lineIndex++,
                                    progression = 0.0,
                                )
                        }
                    }
                }
            }

            val totalLines = lineIndex.coerceAtLeast(1)
            val blocksWithProgression =
                rawBlocks.map { block ->
                    val prog = (block.lineIndex.toDouble() / totalLines).coerceIn(0.0, 1.0)
                    when (block) {
                        is TextBlock.Heading -> block.copy(progression = prog)
                        is TextBlock.Paragraph -> block.copy(progression = prog)
                        is TextBlock.ListItem -> block.copy(progression = prog)
                        is TextBlock.CodeBlock -> block.copy(progression = prog)
                        is TextBlock.BlockQuote -> block.copy(progression = prog)
                        is TextBlock.Image -> block.copy(progression = prog)
                        is TextBlock.Table -> block.copy(progression = prog)
                        is TextBlock.Svg -> block.copy(progression = prog)
                        is TextBlock.Math -> block.copy(progression = prog)
                        is TextBlock.ThematicBreak -> block.copy(progression = prog)
                    }
                }

            val tocItems =
                if (manifest.toc.isNotEmpty()) {
                    manifest.toc.mapNotNull { node ->
                        val anchorLine =
                            node.anchorId
                                .takeIf { it.isNotBlank() }
                                ?.let { anchorToLine[node.chapterIndex to it] }
                        val startLine = anchorLine ?: chapterStartLine[node.chapterIndex] ?: return@mapNotNull null
                        TocItem(
                            href = "line:$startLine",
                            title = node.title,
                            level = node.level,
                        )
                    }
                } else {
                    headings.map { h ->
                        TocItem(
                            href = "line:${h.lineIndex}",
                            title = h.text,
                            level = (h.level - 1).coerceAtLeast(0),
                        )
                    }
                }

            return AnalyzedTextBook(
                blocks = blocksWithProgression,
                tocItems = tocItems,
                headings = headings,
                suggestedTitle = manifest.title.takeIf { it.isNotBlank() },
            )
        }

        private fun decodeSampledBitmap(
            bytes: ByteArray,
            maxDimPx: Int,
        ): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while (w / sample > maxDimPx || h / sample > maxDimPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull()
        }
    }
}
