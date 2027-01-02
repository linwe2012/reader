package com.linleon.reader.feature.reader.ir

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.linleon.reader.feature.reader.ColdLaunchPerf
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookIrBinaryCodec
import com.linleon.reader.model.BookIrChapter
import com.linleon.reader.model.BookIrManifest
import com.linleon.reader.model.BookRenderEngineMode
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.HeadingSource
import com.linleon.reader.model.IrBlock
import com.linleon.reader.model.IrChapterLayoutExt
import com.linleon.reader.model.IrFallbackReason
import com.linleon.reader.model.IrGroupRecord
import com.linleon.reader.model.IrImageSizeRecord
import com.linleon.reader.model.IrInline
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.IrLayoutFeatures
import com.linleon.reader.model.IrMathFormat
import com.linleon.reader.model.IrTableHeaderRecord
import com.linleon.reader.model.IrTableHeaderScope
import com.linleon.reader.model.IrTableRow
import com.linleon.reader.model.IrTextSpan
import com.linleon.reader.model.IrTypographyRecord
import com.linleon.reader.model.IrUnsupportedLayoutFlags
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBlockGroupInfo
import com.linleon.reader.model.TextBookSearchHit
import com.linleon.reader.model.TextBookWindow
import com.linleon.reader.model.TextTableCell
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.computeChapterBaselineFingerprint
import com.linleon.reader.model.flattenIrInlines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
 * and optional RBEX layout extensions into bounded [TextBookWindow] slices for the native
 * Compose/Canvas pipeline, and caches embedded images, `resvg`-rasterized SVGs, and themed
 * MathML/LaTeX equation bitmaps.
 */
class NativeBookIrSession private constructor(
    private var handle: Long,
    private val filePath: String,
    private val supportsSvg: Boolean,
    private val supportsMath: Boolean,
    private val maxTableColumns: Int,
    val manifest: BookIrManifest,
    val format: BookFormat,
    val renderMode: BookRenderEngineMode,
    private val chapterCacheDir: File?,
    private val baseCacheDir: File?,
    private val chapterStartLines: IntArray,
    val totalVirtualLines: Int,
    private val requestedLayoutFeatures: Int,
    private val appliedLayoutFeatures: Int,
) : Closeable {
    private val imageCache =
        object : LruCache<String, Bitmap>(computeImageCacheBytes()) {
            override fun sizeOf(
                key: String,
                value: Bitmap,
            ): Int = value.allocationByteCount
        }

    private val imageLoads = SharedImageLoads<String, Bitmap>(parallelism = IMAGE_DECODE_PARALLELISM)
    private val chapterCache = LruCache<Int, BookIrChapter>(CHAPTER_MEMORY_CACHE_COUNT)
    private val imageDimensionsCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Int>>()
    private val foregroundWaitingCount =
        java.util.concurrent.atomic
            .AtomicInteger(0)
    private val foregroundGate = Object()
    private val paginationLock = Any()

    @Volatile
    private var paginationHandle: Long = 0L

    /**
     * Runs a background-pagination JNI call on a dedicated secondary Rust book handle so it never
     * contends with foreground page turns, chapter skips, or image decodes on the primary handle.
     * Falls back to the primary handle only if opening the secondary handle fails.
     */
    private inline fun <T> withPaginationNativeHandle(block: (Long) -> T): T? {
        if (closed) return null
        var usedDedicatedHandle = false
        val dedicatedResult =
            synchronized(paginationLock) {
                if (closed) return null
                var h = paginationHandle
                if (h == 0L && NativeBookIrBridge.isAvailable) {
                    h =
                        NativeBookIrBridge.nativeOpenBookWithCaps(
                            path = filePath,
                            formatHint = format.extension,
                            supportsSvg = supportsSvg,
                            supportsMath = supportsMath,
                            maxTableColumns = maxTableColumns,
                        )
                    if (h != 0L) {
                        paginationHandle = h
                    }
                }
                if (h != 0L) {
                    usedDedicatedHandle = true
                    block(h)
                } else {
                    null
                }
            }
        if (usedDedicatedHandle) return dedicatedResult
        awaitForegroundIdle()
        return synchronized(this) {
            if (closed || handle == 0L) null else block(handle)
        }
    }

    /** Closes and releases the dedicated background pagination Rust handle once pagination is idle or complete. */
    fun releasePaginationHandle() {
        synchronized(paginationLock) {
            val h = paginationHandle
            paginationHandle = 0L
            if (h != 0L && NativeBookIrBridge.isAvailable) {
                NativeBookIrBridge.nativeCloseBook(h)
            }
        }
    }

    private inline fun <T> withForegroundNativeLock(block: () -> T): T {
        foregroundWaitingCount.incrementAndGet()
        try {
            return synchronized(this) { block() }
        } finally {
            if (foregroundWaitingCount.decrementAndGet() <= 0) {
                synchronized(foregroundGate) { foregroundGate.notifyAll() }
            }
        }
    }

    private fun awaitForegroundIdle() {
        while (foregroundWaitingCount.get() > 0 && !closed) {
            synchronized(foregroundGate) {
                if (foregroundWaitingCount.get() > 0 && !closed) {
                    runCatching { foregroundGate.wait(15L) }
                }
            }
        }
    }

    @Volatile
    var lateFallbackReason: IrFallbackReason = IrFallbackReason.NONE
        private set

    @Volatile
    var lateFallbackDetail: String = ""
        private set

    private val _unsupportedLayoutFlags = kotlinx.coroutines.flow.MutableStateFlow(0)
    val unsupportedLayoutFlagsFlow: kotlinx.coroutines.flow.StateFlow<Int> = _unsupportedLayoutFlags
    val unsupportedLayoutFlags: Int get() = _unsupportedLayoutFlags.value

    @Volatile
    private var closed = false

    @Volatile
    private var cachedEmbeddedFonts: Map<String, FontFamily>? = null

    val chapterCount: Int get() = manifest.chapters.size

    /** Live native Rust book handle for direct render calls; returns 0 when closed. */
    val bookHandle: Long
        get() = synchronized(this) { if (closed) 0L else handle }

    private val tocTitleByChapter: Map<Int, String> by lazy {
        val exact = HashMap<Int, Pair<Int, String>>()
        for (node in manifest.toc) {
            val title = node.title.trim()
            if (title.isEmpty() || node.chapterIndex !in manifest.chapters.indices) continue
            val existing = exact[node.chapterIndex]
            if (existing == null || node.level < existing.first) {
                exact[node.chapterIndex] = node.level to title
            }
        }
        exact.mapValues { it.value.second }
    }

    /** Returns the TOC title for [chapterIndex], falling back to the nearest preceding TOC entry. */
    fun resolveTocTitleForChapter(chapterIndex: Int): String? {
        tocTitleByChapter[chapterIndex]?.let { return it }
        for (idx in (chapterIndex - 1) downTo 0) {
            tocTitleByChapter[idx]?.let { return it }
        }
        return null
    }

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

    /**
     * Loads a single RBIR v4 chapter (baseline + optional presentation sections) from memory LRU,
     * persistent disk cache (`ch_<idx>_m<mask>.rbir`), or single-parse Rust JNI.
     */
    fun loadChapterSync(
        chapterIndex: Int,
        isBackground: Boolean = false,
    ): BookIrChapter? {
        if (closed || chapterIndex !in manifest.chapters.indices) return null
        chapterCache.get(chapterIndex)?.let { cached ->
            recordLateFallbackIfNeeded(cached.fallbackReason, cached.fallbackDetail)
            cached.layoutExt?.let { recordLateLayoutFlagsIfNeeded(it.unsupportedLayoutFlags) }
            return cached
        }

        val tLoad = ColdLaunchPerf.nowMs()
        val chRef = manifest.chapters[chapterIndex]
        val diskFile = chapterCacheDir?.let { File(it, "ch_${chRef.index}_m$requestedLayoutFeatures.rbir") }
        if (diskFile != null && diskFile.isFile) {
            val cachedBytes = runCatching { diskFile.readBytes() }.getOrNull()
            val tDecode = ColdLaunchPerf.nowMs()
            val decoded = cachedBytes?.let { BookIrBinaryCodec.decodeChapterFull(it, appliedLayoutFeatures).getOrNull() }
            if (decoded != null) {
                val decodeMs = ColdLaunchPerf.nowMs() - tDecode
                val chapter = decoded.chapter
                chapterCache.put(chapterIndex, chapter)
                recordLateFallbackIfNeeded(chapter.fallbackReason, chapter.fallbackDetail)
                chapter.layoutExt?.let { recordLateLayoutFlagsIfNeeded(it.unsupportedLayoutFlags) }
                runCatching {
                    ColdLaunchPerf.mark("ir_chapter_load", "ch=$chapterIndex hit=disk ms=${ColdLaunchPerf.nowMs() - tLoad}")
                    ColdLaunchPerf.mark("ir_v4_decode", "ch=$chapterIndex bytes=${cachedBytes.size} ms=$decodeMs")
                    ColdLaunchPerf.mark(
                        "ir_layout_ext",
                        "ch=$chapterIndex mask=$appliedLayoutFeatures discarded=${decoded.discardedPresentationSections}",
                    )
                }
                return chapter
            } else {
                // Delete corrupt or incompatible cached file and re-extract cleanly from Rust JNI.
                runCatching { diskFile.delete() }
            }
        }

        val freshBytes =
            if (isBackground) {
                withPaginationNativeHandle { h ->
                    NativeBookIrBridge.nativeLoadChapter(h, chRef.index, requestedLayoutFeatures)
                }
            } else {
                withForegroundNativeLock {
                    if (closed || handle == 0L) {
                        null
                    } else {
                        NativeBookIrBridge.nativeLoadChapter(handle, chRef.index, requestedLayoutFeatures)
                    }
                }
            } ?: return null

        val tDecode = ColdLaunchPerf.nowMs()
        val decoded = BookIrBinaryCodec.decodeChapterFull(freshBytes, appliedLayoutFeatures).getOrNull() ?: return null
        val decodeMs = ColdLaunchPerf.nowMs() - tDecode
        val chapter = decoded.chapter
        chapterCache.put(chapterIndex, chapter)
        recordLateFallbackIfNeeded(chapter.fallbackReason, chapter.fallbackDetail)
        chapter.layoutExt?.let { recordLateLayoutFlagsIfNeeded(it.unsupportedLayoutFlags) }
        if (diskFile != null) {
            writeBytesAtomically(diskFile, freshBytes)
        }
        runCatching {
            ColdLaunchPerf.mark("ir_chapter_load", "ch=$chapterIndex hit=jni ms=${ColdLaunchPerf.nowMs() - tLoad}")
            ColdLaunchPerf.mark("ir_v4_decode", "ch=$chapterIndex bytes=${freshBytes.size} ms=$decodeMs")
            ColdLaunchPerf.mark(
                "ir_layout_ext",
                "ch=$chapterIndex mask=$appliedLayoutFeatures discarded=${decoded.discardedPresentationSections}",
            )
        }
        return chapter
    }

    private fun recordLateFallbackIfNeeded(
        reason: IrFallbackReason,
        detail: String,
    ) {
        if (renderMode == BookRenderEngineMode.AUTO &&
            reason.requiresFallback &&
            lateFallbackReason == IrFallbackReason.NONE
        ) {
            lateFallbackReason = reason
            lateFallbackDetail = detail.ifBlank { "Complex chapter layout detected" }
        }
    }

    private fun recordLateLayoutFlagsIfNeeded(flags: Int) {
        if (flags != 0) {
            // Soft-ignore unsupported CSS layout (grid/flex/position/float/multicol/transform)
            // and expose the bitmask so the UI shows a small non-blocking hint with a Details dialog
            // instead of forcing a hard WebView fallback.
            _unsupportedLayoutFlags.value = _unsupportedLayoutFlags.value or flags
        }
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
            val maxStart = (anchorChapter - 1).coerceAtLeast(0)
            val newStart =
                maxOf(
                    current.startChunk,
                    (newEnd - MAX_WINDOW_CHAPTERS + 1).coerceAtLeast(0),
                ).coerceAtMost(maxStart)
            buildWindow(newStart, newEnd)
        } else {
            val newStart = (current.startChunk - WINDOW_SHIFT_STEP).coerceAtLeast(0)
            val minEnd = (anchorChapter + 1).coerceAtMost(lastIdx)
            val newEnd =
                minOf(
                    current.endChunkInclusive,
                    maxOf(
                        (newStart + MAX_WINDOW_CHAPTERS - 1).coerceAtMost(lastIdx),
                        minEnd,
                    ),
                ).coerceAtLeast(minEnd)
            buildWindow(newStart, newEnd)
        }
    }

    /**
     * Resolves a durable or quote-context [LocatorData] against the target chapter on demand
     * without materializing the rest of the book:
     * 1. `(chapterIndex, blockId, utf16Offset)` with optional snippet verification
     * 2. `(chapterIndex, blockIndex, utf16Offset)` with optional snippet verification
     * 3. Quote-context fallback (`highlightText` / `textBefore` / `textAfter`) inside the same chapter
     */
    fun resolveDurableAnchor(locator: LocatorData): DurableAnchorResolution? {
        if (closed || manifest.chapters.isEmpty()) return null
        val targetChapterIdx =
            resolveTargetChapterIndex(locator) ?: return null
        val manifestIdx =
            manifest.chapters
                .indexOfFirst { it.index == targetChapterIdx }
                .takeIf { it >= 0 }
                ?: targetChapterIdx.takeIf { it in manifest.chapters.indices }
                ?: return null
        val chapter = loadChapterSync(manifestIdx) ?: return null
        val startLine = chapterStartLine(manifestIdx)
        val endLineExclusive = chapterEndLineExclusive(manifestIdx)
        return resolveAnchorInChapter(
            chapter = chapter,
            locator = locator,
            hasSynthesizedHeading = needsChapterHeading(manifest, chapter),
            chapterStartLine = startLine,
            chapterEndLineExclusive = endLineExclusive,
        )
    }

    private fun resolveTargetChapterIndex(locator: LocatorData): Int? {
        locator.chapterIndex?.takeIf { it >= 0 }?.let { chIdx ->
            if (manifest.chapters.any { it.index == chIdx } || chIdx in manifest.chapters.indices) {
                return chIdx
            }
        }
        val lineIdx =
            locator.href
                .takeIf { it.startsWith("line:") }
                ?.removePrefix("line:")
                ?.toIntOrNull()
        if (lineIdx != null) {
            return findChapterForLine(lineIdx)
        }
        if (locator.href.isNotBlank()) {
            val cleanHref = locator.href.substringBefore('#').trimStart('/')
            val byHref =
                manifest.chapters.firstOrNull { ref ->
                    val refHref = ref.href.substringBefore('#').trimStart('/')
                    refHref == cleanHref || (cleanHref.isNotEmpty() && refHref.endsWith("/$cleanHref"))
                }
            if (byHref != null) return byHref.index
        }
        val prog = locator.totalProgression ?: locator.progression
        if (prog != null && prog >= 0.0) {
            return findChapterForProgression(prog)
        }
        return null
    }

    /**
     * Resolves an internal link (`chapterIndex`, `anchorId`) to its virtual line index.
     * Loads the target chapter if needed to locate a specific block anchor; falls back to chapter start.
     */
    fun resolveInternalLink(
        chapterIndex: Int,
        anchorId: String,
    ): Int? {
        if (closed || chapterIndex !in manifest.chapters.indices) return null
        val startLine = chapterStartLine(chapterIndex)
        if (anchorId.isBlank()) return startLine
        val chapter = loadChapterSync(chapterIndex) ?: return startLine
        val endLineExclusive = chapterEndLineExclusive(chapterIndex)
        val chapterSpan = (endLineExclusive - startLine).coerceAtLeast(1)
        var slot = if (needsChapterHeading(manifest, chapter)) 1 else 0
        var targetSlot: Int? = null
        for (block in chapter.blocks) {
            val blockId = blockAnchorId(block)
            if (targetSlot == null && blockId == anchorId) {
                targetSlot = slot
            }
            if (searchSlot(block, countOnly = true) { false } != null) {
                slot++
            }
        }
        val found = targetSlot ?: return startLine
        val totalLocal = slot.coerceAtLeast(1)
        return (startLine + ((found.toLong() * chapterSpan) / totalLocal).toInt())
            .coerceIn(startLine, (endLineExclusive - 1).coerceAtLeast(startLine))
    }

    /**
     * Resolves a footnote or internal anchor reference (`chapterIndex`, `anchorId`) into
     * previewable [TextBlock]s and its target virtual line index so the UI can show an
     * in-place popup with a "Go to" action for both footnotes and internal links (e.g.
     * `#section`, `ch2.xhtml#tables`, or chapter-level `ch2.xhtml`).
     */
    fun resolveFootnotePreview(
        chapterIndex: Int,
        anchorId: String,
    ): IrFootnotePreview? {
        if (closed || chapterIndex !in manifest.chapters.indices) return null
        val chapter = loadChapterSync(chapterIndex) ?: return null
        val normalizedAnchor = anchorId.trim().removePrefix("#")
        val startLine = chapterStartLine(chapterIndex)
        val endLineExclusive = chapterEndLineExclusive(chapterIndex)
        val chapterSpan = (endLineExclusive - startLine).coerceAtLeast(1)
        var slot = if (needsChapterHeading(manifest, chapter)) 1 else 0
        var targetSlot: Int? = null
        var matchedBlockIdx = -1
        if (normalizedAnchor.isNotEmpty()) {
            chapter.blocks.forEachIndexed { idx, block ->
                val blockId = blockAnchorId(block)
                if (targetSlot == null && blockId == normalizedAnchor) {
                    targetSlot = slot
                    matchedBlockIdx = idx
                }
                if (searchSlot(block, countOnly = true) { false } != null) {
                    slot++
                }
            }
        } else {
            slot = slot.coerceAtLeast(1)
        }
        val exactMatch = matchedBlockIdx >= 0
        val foundIdx = if (exactMatch) matchedBlockIdx else 0
        val foundBlock = chapter.blocks.getOrNull(foundIdx) ?: return null
        val foundSlot = targetSlot ?: 0
        val totalLocal = slot.coerceAtLeast(1)
        val targetLineIndex =
            (startLine + ((foundSlot.toLong() * chapterSpan) / totalLocal).toInt())
                .coerceIn(startLine, (endLineExclusive - 1).coerceAtLeast(startLine))
        val chapterTitle =
            chapter.title.ifBlank { manifest.chapters[chapterIndex].title }.trim()
        val label =
            resolvePreviewLabel(
                foundBlock = foundBlock,
                anchorId = normalizedAnchor,
                exactMatch = exactMatch,
                chapterTitle = chapterTitle,
            )
        val includeNeighbors =
            foundBlock !is IrBlock.Table &&
                (!exactMatch || foundBlock is IrBlock.Heading || foundBlock is IrBlock.Image)
        val maxBlocks = if (includeNeighbors) 3 else 1
        val maxChars = 420
        val previewBlocks = mutableListOf<TextBlock>()
        var totalChars = 0
        var nextIdx = foundIdx
        while (nextIdx < chapter.blocks.size && previewBlocks.size < maxBlocks) {
            val converted = convertIrBlockToPreview(chapter.blocks[nextIdx], previewBlocks.size, targetLineIndex)
            if (converted != null) {
                val len = previewCharCount(converted)
                if (previewBlocks.isNotEmpty() && totalChars + len > maxChars) break
                previewBlocks += converted
                totalChars += len
            }
            nextIdx++
        }
        if (previewBlocks.isEmpty()) return null
        return IrFootnotePreview(
            label = label,
            blocks = previewBlocks,
            targetLineIndex = targetLineIndex,
        )
    }

    private fun resolvePreviewLabel(
        foundBlock: IrBlock,
        anchorId: String,
        exactMatch: Boolean,
        chapterTitle: String,
    ): String {
        if (foundBlock is IrBlock.Footnote) {
            return foundBlock.label.ifBlank { anchorId.removePrefix("fn-") }.ifBlank { "Note" }
        }
        if (anchorId.isEmpty()) {
            return chapterTitle.ifBlank { "Section" }
        }
        val lower = anchorId.lowercase()
        return when {
            lower.contains("fig") || lower.contains("ils") -> "Image credit"
            exactMatch && foundBlock is IrBlock.Heading -> {
                val headingText = flattenIrInlines(foundBlock.inlines).first.trim()
                when {
                    headingText.length in 1..48 -> headingText
                    chapterTitle.isNotBlank() -> chapterTitle
                    else -> formatInternalAnchorLabel(anchorId)
                }
            }
            exactMatch && foundBlock is IrBlock.Table -> "Table"
            exactMatch && (lower.startsWith("fn-") || lower.startsWith("note-")) ->
                anchorId.removePrefix("fn-").ifBlank { "Note" }
            exactMatch -> chapterTitle.ifBlank { formatInternalAnchorLabel(anchorId) }
            chapterTitle.isNotBlank() -> chapterTitle
            else -> formatInternalAnchorLabel(anchorId)
        }.ifBlank { "Note" }
    }

    private fun formatInternalAnchorLabel(anchorId: String): String {
        val cleaned =
            anchorId
                .removePrefix("fn-")
                .replace('_', ' ')
                .replace('-', ' ')
                .trim()
        return if (cleaned.isEmpty()) {
            "Section"
        } else {
            cleaned.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    private fun previewCharCount(block: TextBlock): Int =
        when (block) {
            is TextBlock.Paragraph -> block.text.length
            is TextBlock.Heading -> block.text.length
            is TextBlock.BlockQuote -> block.text.length
            is TextBlock.ListItem -> block.text.length
            is TextBlock.CodeBlock -> block.code.length
            is TextBlock.Table -> block.rows.sumOf { row -> row.sumOf { it.length } }
            else -> 0
        }

    private fun convertIrBlockToPreview(
        block: IrBlock,
        index: Int,
        targetLineIndex: Int,
    ): TextBlock? =
        when (block) {
            is IrBlock.Footnote -> {
                val (text, spans) = flattenIrInlines(block.inlines)
                text.takeIf { it.isNotBlank() }?.let {
                    TextBlock.Paragraph(index = index, lineIndex = targetLineIndex, progression = 0.0, text = it, spans = spans)
                }
            }
            is IrBlock.Paragraph -> {
                val (text, spans) = flattenIrInlines(block.inlines)
                text.takeIf { it.isNotBlank() }?.let {
                    TextBlock.Paragraph(index = index, lineIndex = targetLineIndex, progression = 0.0, text = it, spans = spans)
                }
            }
            is IrBlock.BlockQuote -> {
                val (text, spans) = flattenIrInlines(block.inlines)
                text.takeIf { it.isNotBlank() }?.let {
                    TextBlock.BlockQuote(index = index, lineIndex = targetLineIndex, progression = 0.0, text = it, spans = spans)
                }
            }
            is IrBlock.ListItem -> {
                val (text, spans) = flattenIrInlines(block.inlines)
                text.takeIf { it.isNotBlank() }?.let {
                    TextBlock.ListItem(
                        index = index,
                        lineIndex = targetLineIndex,
                        progression = 0.0,
                        marker = block.marker.ifBlank { "•" },
                        text = it,
                        spans = spans,
                    )
                }
            }
            is IrBlock.Heading -> {
                val (text, spans) = flattenIrInlines(block.inlines)
                text.takeIf { it.isNotBlank() }?.let {
                    TextBlock.Heading(
                        index = index,
                        lineIndex = targetLineIndex,
                        progression = 0.0,
                        level = block.level.coerceIn(1, 6),
                        text = it,
                        source = HeadingSource.EXPLICIT_MARKDOWN,
                        spans = spans,
                    )
                }
            }
            is IrBlock.Math -> {
                block.source.takeIf { it.isNotBlank() }?.let {
                    TextBlock.Math(
                        index = index,
                        lineIndex = targetLineIndex,
                        progression = 0.0,
                        format = block.format,
                        display = block.display,
                        source = it,
                    )
                }
            }
            is IrBlock.CodeBlock -> {
                block.code.takeIf { it.isNotBlank() }?.let {
                    TextBlock.CodeBlock(index = index, lineIndex = targetLineIndex, progression = 0.0, language = block.language, code = it)
                }
            }
            is IrBlock.Table -> {
                block.rows.takeIf { it.isNotEmpty() }?.let { rows ->
                    TextBlock.Table(
                        index = index,
                        lineIndex = targetLineIndex,
                        progression = 0.0,
                        rows = block.plainRows,
                        richRows = block.toRichTextTableRows(null),
                        hasExplicitHeader = rows.any { it.isHeader },
                    )
                }
            }
            is IrBlock.Image -> {
                block.resourcePath.takeIf { it.isNotBlank() }?.let {
                    TextBlock.Image(
                        index = index,
                        lineIndex = targetLineIndex,
                        progression = 0.0,
                        resourcePath = it,
                        alt = block.alt,
                        caption = block.caption,
                        widthPx = block.widthPx,
                        heightPx = block.heightPx,
                    )
                }
            }
            is IrBlock.Svg -> {
                block.svgXml.takeIf { it.isNotBlank() }?.let {
                    TextBlock.Svg(
                        index = index,
                        lineIndex = targetLineIndex,
                        progression = 0.0,
                        svgXml = it,
                        widthPx = block.widthPx,
                        heightPx = block.heightPx,
                        alt = block.alt,
                    )
                }
            }
            IrBlock.ThematicBreak, IrBlock.PageBreak -> null
        }

    /**
     * Runs a customizable search (literal, whole-word, regex, title-only or block-scoped,
     * chapter-ranged, and field-masked) directly inside the Rust IR engine using its
     * persistent per-book in-memory search index.
     */
    fun search(query: IrSearchQuery): IrSearchResponse {
        val trimmed = query.query.trim()
        if (trimmed.isEmpty() || query.maxResults <= 0 || closed) return IrSearchResponse()
        if (handle == 0L || !NativeBookIrBridge.isAvailable) {
            return IrSearchResponse(errorMessage = "Native IR search unavailable")
        }
        val json =
            synchronized(this) {
                if (closed || handle == 0L) {
                    null
                } else {
                    NativeBookIrBridge.nativeSearchBook(
                        handle = handle,
                        query = trimmed,
                        mode = query.mode.code,
                        caseSensitive = query.caseSensitive,
                        wholeWord = query.wholeWord,
                        scopeMask = query.scopeMask,
                        includeFields = query.includeFields,
                        chapterStart = query.chapterStart ?: -1,
                        chapterEnd = query.chapterEnd ?: -1,
                        maxResults = query.maxResults,
                        snippetRadius = query.snippetRadius,
                        charsPerPage = query.charsPerPage,
                    )
                }
            } ?: return IrSearchResponse()
        return parseNativeSearchResponse(
            json = json,
            chapterStartLine = ::chapterStartLine,
            chapterEndLineExclusive = ::chapterEndLineExclusive,
            totalVirtualLines = totalVirtualLines,
        )
    }

    /**
     * Starts a stateful streaming search cursor in the Rust engine and returns the first
     * batch of hits (default 50). Subsequent batches are fetched via [fetchNextSearchBatch].
     */
    fun startSearchCursor(
        query: IrSearchQuery,
        batchSize: Int = DEFAULT_SEARCH_BATCH_SIZE,
    ): IrSearchBatchResponse {
        val trimmed = query.query.trim()
        if (trimmed.isEmpty() || batchSize <= 0 || closed) return IrSearchBatchResponse()
        if (handle == 0L || !NativeBookIrBridge.isAvailable) {
            return IrSearchBatchResponse(errorMessage = "Native IR search unavailable")
        }
        val tStart = ColdLaunchPerf.nowMs()
        val binaryBytes =
            synchronized(this) {
                if (closed || handle == 0L) {
                    null
                } else {
                    runCatching {
                        NativeBookIrBridge.nativeStartSearchBinary(
                            handle = handle,
                            query = trimmed,
                            mode = query.mode.code,
                            caseSensitive = query.caseSensitive,
                            wholeWord = query.wholeWord,
                            scopeMask = query.scopeMask,
                            includeFields = query.includeFields,
                            chapterStart = query.chapterStart ?: -1,
                            chapterEnd = query.chapterEnd ?: -1,
                            batchSize = batchSize,
                            snippetRadius = query.snippetRadius,
                            charsPerPage = query.charsPerPage,
                        )
                    }.getOrNull()
                }
            }
        val nativeMs = ColdLaunchPerf.nowMs() - tStart
        val tParse = ColdLaunchPerf.nowMs()
        val binaryResponse =
            binaryBytes?.let {
                parseNativeSearchBatchRbsr(
                    bytes = it,
                    chapterStartLine = ::chapterStartLine,
                    chapterEndLineExclusive = ::chapterEndLineExclusive,
                    totalVirtualLines = totalVirtualLines,
                )
            }
        if (binaryResponse != null) {
            val parseMs = ColdLaunchPerf.nowMs() - tParse
            runCatching {
                ColdLaunchPerf.mark(
                    "ir_search_start",
                    "qLen=${trimmed.length} fmt=rbsr nativeMs=$nativeMs loadMs=${binaryResponse.loadMs} " +
                        "scanMs=${binaryResponse.scanMs} parseMs=$parseMs bytes=${binaryBytes.size} " +
                        "hits=${binaryResponse.hits.size} ch=${binaryResponse.chaptersSearched} " +
                        "cached=${binaryResponse.cachedChapters} hasMore=${binaryResponse.hasMore} done=${binaryResponse.isComplete}",
                )
            }
            return binaryResponse
        }
        val json =
            synchronized(this) {
                if (closed || handle == 0L) {
                    null
                } else {
                    NativeBookIrBridge.nativeStartSearch(
                        handle = handle,
                        query = trimmed,
                        mode = query.mode.code,
                        caseSensitive = query.caseSensitive,
                        wholeWord = query.wholeWord,
                        scopeMask = query.scopeMask,
                        includeFields = query.includeFields,
                        chapterStart = query.chapterStart ?: -1,
                        chapterEnd = query.chapterEnd ?: -1,
                        batchSize = batchSize,
                        snippetRadius = query.snippetRadius,
                        charsPerPage = query.charsPerPage,
                    )
                }
            } ?: return IrSearchBatchResponse()
        val response =
            parseNativeSearchBatchResponse(
                json = json,
                chapterStartLine = ::chapterStartLine,
                chapterEndLineExclusive = ::chapterEndLineExclusive,
                totalVirtualLines = totalVirtualLines,
            )
        val parseMs = ColdLaunchPerf.nowMs() - tParse
        runCatching {
            ColdLaunchPerf.mark(
                "ir_search_start",
                "qLen=${trimmed.length} fmt=json nativeMs=$nativeMs loadMs=${response.loadMs} scanMs=${response.scanMs} " +
                    "parseMs=$parseMs jsonBytes=${json.length} hits=${response.hits.size} " +
                    "ch=${response.chaptersSearched} cached=${response.cachedChapters} " +
                    "hasMore=${response.hasMore} done=${response.isComplete}",
            )
        }
        return response
    }

    /** Counts exact total matches across the book in Rust with zero snippet/JSON allocation. */
    fun countSearchMatches(query: IrSearchQuery): Int? {
        val trimmed = query.query.trim()
        if (trimmed.isEmpty() || closed || handle == 0L || !NativeBookIrBridge.isAvailable) return null
        return synchronized(this) {
            if (closed || handle == 0L) {
                null
            } else {
                runCatching {
                    NativeBookIrBridge.nativeCountSearchMatches(
                        handle = handle,
                        query = trimmed,
                        mode = query.mode.code,
                        caseSensitive = query.caseSensitive,
                        wholeWord = query.wholeWord,
                        scopeMask = query.scopeMask,
                        chapterStart = query.chapterStart ?: -1,
                        chapterEnd = query.chapterEnd ?: -1,
                    )
                }.getOrNull()?.takeIf { it >= 0 }
            }
        }
    }

    /** Fetches the next [batchSize] hits from an active Rust search cursor. */
    fun fetchNextSearchBatch(
        searchId: Long,
        batchSize: Int = DEFAULT_SEARCH_BATCH_SIZE,
    ): IrSearchBatchResponse {
        if (searchId == 0L || batchSize <= 0 || closed || handle == 0L || !NativeBookIrBridge.isAvailable) {
            return IrSearchBatchResponse()
        }
        val tStart = ColdLaunchPerf.nowMs()
        val binaryBytes =
            synchronized(this) {
                if (closed || handle == 0L) {
                    null
                } else {
                    runCatching {
                        NativeBookIrBridge.nativeFetchNextSearchBatchBinary(
                            handle = handle,
                            searchId = searchId,
                            batchSize = batchSize,
                        )
                    }.getOrNull()
                }
            }
        val nativeMs = ColdLaunchPerf.nowMs() - tStart
        val tParse = ColdLaunchPerf.nowMs()
        val binaryResponse =
            binaryBytes?.let {
                parseNativeSearchBatchRbsr(
                    bytes = it,
                    chapterStartLine = ::chapterStartLine,
                    chapterEndLineExclusive = ::chapterEndLineExclusive,
                    totalVirtualLines = totalVirtualLines,
                )
            }
        if (binaryResponse != null) {
            val parseMs = ColdLaunchPerf.nowMs() - tParse
            runCatching {
                ColdLaunchPerf.mark(
                    "ir_search_batch",
                    "fmt=rbsr nativeMs=$nativeMs loadMs=${binaryResponse.loadMs} scanMs=${binaryResponse.scanMs} " +
                        "parseMs=$parseMs bytes=${binaryBytes.size} hits=${binaryResponse.hits.size} " +
                        "ch=${binaryResponse.chaptersSearched} cached=${binaryResponse.cachedChapters} " +
                        "hasMore=${binaryResponse.hasMore} done=${binaryResponse.isComplete}",
                )
            }
            return binaryResponse
        }
        val json =
            synchronized(this) {
                if (closed || handle == 0L) {
                    null
                } else {
                    NativeBookIrBridge.nativeFetchNextSearchBatch(
                        handle = handle,
                        searchId = searchId,
                        batchSize = batchSize,
                    )
                }
            } ?: return IrSearchBatchResponse()
        val response =
            parseNativeSearchBatchResponse(
                json = json,
                chapterStartLine = ::chapterStartLine,
                chapterEndLineExclusive = ::chapterEndLineExclusive,
                totalVirtualLines = totalVirtualLines,
            )
        val parseMs = ColdLaunchPerf.nowMs() - tParse
        runCatching {
            ColdLaunchPerf.mark(
                "ir_search_batch",
                "fmt=json nativeMs=$nativeMs loadMs=${response.loadMs} scanMs=${response.scanMs} " +
                    "parseMs=$parseMs jsonBytes=${json.length} hits=${response.hits.size} " +
                    "ch=${response.chaptersSearched} cached=${response.cachedChapters} " +
                    "hasMore=${response.hasMore} done=${response.isComplete}",
            )
        }
        return response
    }

    /** Releases any active streaming search cursor on the native side. */
    fun clearSearchCursor() {
        if (closed || handle == 0L || !NativeBookIrBridge.isAvailable) return
        synchronized(this) {
            if (!closed && handle != 0L) {
                NativeBookIrBridge.nativeClearSearch(handle)
            }
        }
    }

    /**
     * Loads the persisted `search_index.rbidx` sidecar if present; otherwise pre-warms
     * the search index on a low-priority background thread (one chapter at a time,
     * releasing the lock between chapters) and persists the sidecar atomically.
     */
    fun loadOrPrewarmSearchIndex() {
        val dir = chapterCacheDir ?: return
        if (closed || handle == 0L || !NativeBookIrBridge.isAvailable) return
        val sidecar = File(dir, SEARCH_INDEX_FILENAME)
        if (sidecar.isFile) {
            awaitForegroundIdle()
            val tLoad = ColdLaunchPerf.nowMs()
            val ok =
                synchronized(this) {
                    if (closed || handle == 0L) {
                        false
                    } else {
                        NativeBookIrBridge.nativeLoadSearchIndex(handle, sidecar.absolutePath)
                    }
                }
            if (ok) {
                runCatching {
                    ColdLaunchPerf.mark(
                        "ir_search_idx_load",
                        "bytes=${sidecar.length()} ms=${ColdLaunchPerf.nowMs() - tLoad}",
                    )
                }
                return
            } else {
                runCatching { sidecar.delete() }
            }
        }
        val t =
            Thread({
                val tWarm = ColdLaunchPerf.nowMs()
                var indexed = 0
                for (chIdx in manifest.chapters.indices) {
                    if (closed) return@Thread
                    awaitForegroundIdle()
                    val ok =
                        synchronized(this) {
                            if (closed || handle == 0L) {
                                false
                            } else {
                                NativeBookIrBridge.nativeIndexSearchChapter(handle, chIdx)
                            }
                        }
                    if (ok) indexed++
                    Thread.yield()
                }
                if (!closed && indexed > 0) {
                    awaitForegroundIdle()
                    val saved =
                        synchronized(this) {
                            if (closed || handle == 0L) {
                                false
                            } else {
                                NativeBookIrBridge.nativeSaveSearchIndex(handle, sidecar.absolutePath)
                            }
                        }
                    runCatching {
                        ColdLaunchPerf.mark(
                            "ir_search_idx_warm",
                            "chapters=$indexed saved=$saved bytes=${sidecar.length()} ms=${ColdLaunchPerf.nowMs() - tWarm}",
                        )
                    }
                }
            }, "ir-search-prewarm")
        t.isDaemon = true
        t.priority = Thread.MIN_PRIORITY
        t.start()
    }

    /** Searches across all chapters via the Rust IR engine (with Kotlin fallback if JNI is unavailable). */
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
        if (isCancelled()) return emptyList()

        if (handle != 0L && NativeBookIrBridge.isAvailable) {
            val response =
                search(
                    IrSearchQuery(
                        query = needle,
                        mode = IrSearchMode.LITERAL,
                        scopeMask = IrSearchScope.ALL_TEXT,
                        includeFields = IrSearchFields.DEFAULT_UI,
                        maxResults = maxResults,
                        snippetRadius = snippetRadius,
                    ),
                )
            if (response.errorMessage == null) {
                return response.hits.map(IrSearchHit::toTextBookSearchHit)
            }
        }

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
        val layouts = HashMap<Int, IrChapterLayoutExt>(safeEnd - safeStart + 1)
        for (idx in safeStart..safeEnd) {
            val ch = loadChapterSync(idx) ?: continue
            loaded += idx to ch
            if (appliedLayoutFeatures != IrLayoutFeatures.NONE) {
                ch.layoutExt?.takeIf { isLayoutMatchingChapter(it, ch) }?.let { ext ->
                    layouts[ch.chapterIndex] = ext
                }
            }
        }
        val tBuild = ColdLaunchPerf.nowMs()
        val analyzed =
            buildWindowAnalyzedTextBook(
                manifest = manifest,
                indexedChapters = loaded,
                chapterStartLines = chapterStartLines,
                totalVirtualLines = totalVirtualLines,
                chapterLayouts = layouts,
                appliedFeatureMask = appliedLayoutFeatures,
                imageDimensionResolver = ::probeImageDimensions,
            )
        runCatching {
            ColdLaunchPerf.mark(
                "ir_block_build",
                "chapters=${loaded.size} blocks=${analyzed.blocks.size} ms=${ColdLaunchPerf.nowMs() - tBuild}",
            )
        }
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

    /**
     * Loads and converts a single chapter into [TextBlock]s with resolved image bounds for
     * background pagination without disturbing the foreground [TextBookWindow].
     */
    fun loadSingleChapterForPagination(chapterIndex: Int): List<TextBlock>? {
        if (closed || chapterIndex !in manifest.chapters.indices) return null
        val chapter = loadChapterSync(chapterIndex, isBackground = true) ?: return null
        val layouts =
            if (appliedLayoutFeatures != IrLayoutFeatures.NONE) {
                chapter.layoutExt
                    ?.takeIf { isLayoutMatchingChapter(it, chapter) }
                    ?.let { mapOf(chapter.chapterIndex to it) }
                    .orEmpty()
            } else {
                emptyMap()
            }
        val analyzed =
            buildWindowAnalyzedTextBook(
                manifest = manifest,
                indexedChapters = listOf(chapterIndex to chapter),
                chapterStartLines = chapterStartLines,
                totalVirtualLines = totalVirtualLines,
                chapterLayouts = layouts,
                appliedFeatureMask = appliedLayoutFeatures,
                imageDimensionResolver = { path -> probeImageDimensions(path, isBackground = true) },
            )
        return analyzed.blocks
    }

    /** Probes intrinsic display dimensions of an embedded image (raster + EXIF rotation + SVG), cached per session. */
    private fun probeImageDimensions(
        resourcePath: String,
        isBackground: Boolean = false,
    ): Pair<Int, Int>? {
        if (closed || resourcePath.isBlank()) return null
        imageDimensionsCache[resourcePath]?.let { (w, h) ->
            return if (w > 0 && h > 0) w to h else null
        }
        val bytes =
            if (isBackground) {
                withPaginationNativeHandle { h ->
                    NativeBookIrBridge.nativeLoadResource(h, resourcePath)
                }
            } else {
                withForegroundNativeLock {
                    if (closed || handle == 0L) null else NativeBookIrBridge.nativeLoadResource(handle, resourcePath)
                }
            } ?: return null
        val dims = probeImageDimensionsFromBytes(bytes, resourcePath)
        if (dims != null) {
            imageDimensionsCache[resourcePath] = dims
            return dims
        }
        // Only cache definitive non-dimension results (valid SVG without size info), never transient errors.
        if (resourcePath.endsWith(".svg", ignoreCase = true) || looksLikeSvg(bytes)) {
            imageDimensionsCache[resourcePath] = 0 to 0
        }
        return null
    }

    /** Loads and decodes an embedded book image (including `.svg` via `resvg`) with LRU caching. */
    suspend fun loadBitmap(
        resourcePath: String,
        inkColorArgb: Int = DEFAULT_INK_ARGB,
    ): Bitmap? {
        if (closed || resourcePath.isBlank()) return null
        val isSvgExt = resourcePath.endsWith(".svg", ignoreCase = true)
        val cacheKey = imageCacheKey(resourcePath, inkColorArgb)
        imageCache.get(cacheKey)?.let { return it }
        return imageLoads.load(cacheKey) {
            // Another caller may have populated the cache while this decode waited for a slot.
            imageCache.get(cacheKey)?.let { return@load it }
            withContext(Dispatchers.IO) {
                if (closed) return@withContext null
                val bytes =
                    withForegroundNativeLock {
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
                val decoded = decodeNativeRgbaOrSampledBitmap(effectiveBytes, maxDimPx = MAX_IMAGE_DIM_PX) ?: return@withContext null
                if (!isSvgExt && decoded.width > 0 && decoded.height > 0) {
                    imageDimensionsCache.putIfAbsent(resourcePath, decoded.width to decoded.height)
                }
                synchronized(this@NativeBookIrSession) {
                    if (closed) return@withContext null
                    imageCache.put(cacheKey, decoded)
                }
                decoded
            }
        }
    }

    /**
     * Loads and decodes an embedded book image at original full resolution (up to 4096px GPU
     * texture limit; SVGs re-rasterized at up to 4096px) for interactive zoom inspection.
     * Intentionally bypasses the inline LRU cache so high-res bitmaps do not evict page assets.
     */
    suspend fun loadOriginalBitmap(
        resourcePath: String,
        inkColorArgb: Int = DEFAULT_INK_ARGB,
    ): Bitmap? {
        if (closed || resourcePath.isBlank()) return null
        val isSvgExt = resourcePath.endsWith(".svg", ignoreCase = true)
        return withContext(Dispatchers.IO) {
            if (closed) return@withContext null
            val bytes =
                withForegroundNativeLock {
                    if (closed || handle == 0L) null else NativeBookIrBridge.nativeLoadResource(handle, resourcePath)
                } ?: return@withContext null
            val effectiveBytes =
                if (isSvgExt || looksLikeSvg(bytes)) {
                    val svgXml = String(bytes, StandardCharsets.UTF_8)
                    NativeBookIrBridge.nativeRenderSvg(svgXml, FULL_RES_IMAGE_MAX_DIM_PX, inkColorArgb)
                        ?: return@withContext null
                } else {
                    bytes
                }
            decodeNativeRgbaOrSampledBitmap(effectiveBytes, maxDimPx = FULL_RES_IMAGE_MAX_DIM_PX)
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
        return imageLoads.load(key) {
            imageCache.get(key)?.let { return@load it }
            withContext(Dispatchers.IO) {
                if (closed) return@withContext null
                val rawBytes =
                    NativeBookIrBridge.nativeRenderSvg(svgXml, maxWidthPx.coerceIn(64, MAX_IMAGE_DIM_PX), inkColorArgb)
                        ?: return@withContext null
                val decoded = decodeNativeRgbaOrSampledBitmap(rawBytes, maxDimPx = MAX_IMAGE_DIM_PX) ?: return@withContext null
                synchronized(this@NativeBookIrSession) {
                    if (closed) return@withContext null
                    imageCache.put(key, decoded)
                }
                decoded
            }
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
        return imageLoads.load(key) {
            imageCache.get(key)?.let { return@load it }
            withContext(Dispatchers.IO) {
                if (closed) return@withContext null
                val rawBytes =
                    NativeBookIrBridge.nativeRenderMath(
                        source = source,
                        formatCode = format.code,
                        display = display,
                        fontSizePx = fontSizePx.coerceIn(14f, 96f),
                        maxWidthPx = maxWidthPx.coerceIn(64, MAX_IMAGE_DIM_PX),
                        inkColorArgb = inkColorArgb,
                    ) ?: return@withContext null
                val decoded = decodeNativeRgbaOrSampledBitmap(rawBytes, maxDimPx = MAX_IMAGE_DIM_PX) ?: return@withContext null
                synchronized(this@NativeBookIrSession) {
                    if (closed) return@withContext null
                    imageCache.put(key, decoded)
                }
                decoded
            }
        }
    }

    /** Synchronous cache lookup for procedural Canvas/Bitmap page-turn renderers. */
    fun getCachedBitmap(
        resourcePath: String,
        inkColorArgb: Int = DEFAULT_INK_ARGB,
    ): Bitmap? {
        if (closed || resourcePath.isBlank()) return null
        return imageCache.get(imageCacheKey(resourcePath, inkColorArgb))
    }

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

    /**
     * Extracts an embedded `<audio>` / `<video>` resource via `nativeLoadResource` into a
     * bounded `cacheDir/ir_media/` directory (with path-traversal sanitization and oldest-first
     * eviction) so native `MediaPlayer` / `VideoView` playback cards can read it directly.
     * Accepts either a raw archive resource path or a `media:audio:<path>` / `media:video:<path>`
     * marker emitted by the IR parser.
     */
    suspend fun loadMediaOverlays(): List<IrMediaOverlaySyncPoint> {
        if (closed || handle == 0L || !NativeBookIrBridge.isAvailable) return emptyList()
        return withContext(Dispatchers.IO) {
            if (closed) return@withContext emptyList()
            awaitForegroundIdle()
            val bytes =
                synchronized(this@NativeBookIrSession) {
                    if (closed || handle == 0L) {
                        null
                    } else {
                        runCatching {
                            NativeBookIrBridge.nativeLoadMediaOverlaysBinary(handle)
                        }.getOrNull()
                    }
                } ?: return@withContext emptyList()
            parseMediaOverlaysRbsm(bytes)
        }
    }

    suspend fun extractMediaToCache(resourcePath: String): File? {
        if (closed) return null
        val sanitizedPath = sanitizeMediaResourcePath(resourcePath) ?: return null
        val cacheRoot = baseCacheDir ?: return null
        return withContext(Dispatchers.IO) {
            if (closed) return@withContext null
            val mediaDir = File(cacheRoot, IR_MEDIA_CACHE_DIR)
            if (!mediaDir.exists() && !mediaDir.mkdirs()) return@withContext null
            val ext = safeMediaExtension(sanitizedPath)
            val cacheKey = "${sha256HexPrefix("$filePath|$sanitizedPath")}.$ext"
            val targetFile = File(mediaDir, cacheKey)
            val canonicalDir = runCatching { mediaDir.canonicalFile }.getOrNull() ?: return@withContext null
            val canonicalTarget = runCatching { targetFile.canonicalFile }.getOrNull() ?: return@withContext null
            if (canonicalTarget.parentFile != canonicalDir) return@withContext null

            synchronized(mediaCacheLock) {
                if (canonicalTarget.isFile && canonicalTarget.length() > 0L) {
                    runCatching { canonicalTarget.setLastModified(System.currentTimeMillis()) }
                    return@withContext canonicalTarget
                }
            }

            val bytes =
                withForegroundNativeLock {
                    if (closed || handle == 0L) {
                        null
                    } else {
                        NativeBookIrBridge.nativeLoadResource(handle, sanitizedPath)
                    }
                } ?: return@withContext null
            if (bytes.isEmpty() || bytes.size.toLong() > MAX_MEDIA_CACHE_FILE_BYTES) {
                return@withContext null
            }

            synchronized(mediaCacheLock) {
                if (closed) return@withContext null
                pruneMediaCache(canonicalDir, incomingBytes = bytes.size.toLong())
                writeBytesAtomically(canonicalTarget, bytes)
                if (canonicalTarget.isFile && canonicalTarget.length() == bytes.size.toLong()) {
                    canonicalTarget
                } else {
                    null
                }
            }
        }
    }

    /**
     * Extracts and caches embedded EPUB `@font-face` fonts (with WOFF 1.0 unwrapped to SFNT in
     * Rust) into Compose [FontFamily] objects keyed by normalized lowercase `font-family` name.
     */
    suspend fun loadEmbeddedFontFamilies(): Map<String, FontFamily> {
        if (closed) return emptyMap()
        cachedEmbeddedFonts?.let { return it }
        return withContext(Dispatchers.IO) {
            if (closed) return@withContext emptyMap()
            awaitForegroundIdle()
            val rbfnBytes =
                synchronized(this@NativeBookIrSession) {
                    if (closed || handle == 0L || !NativeBookIrBridge.isAvailable) {
                        null
                    } else {
                        NativeBookIrBridge.nativeListFontFacesBinary(handle)
                    }
                } ?: return@withContext emptyMap()
            val specs = parseEmbeddedFontFaceSpecsRbfn(rbfnBytes)
            if (specs.isEmpty()) {
                cachedEmbeddedFonts = emptyMap()
                return@withContext emptyMap()
            }
            val fontsDir =
                chapterCacheDir?.let { File(it, "fonts") }?.also { it.mkdirs() }
                    ?: return@withContext emptyMap()
            val byFamily = LinkedHashMap<String, MutableList<Font>>()
            val seenVariants = HashSet<String>()
            for (spec in specs) {
                if (closed) break
                val normalizedFamily = spec.family.trim().lowercase()
                if (normalizedFamily.isEmpty() || spec.resourcePath.isBlank()) continue
                val weight = FontWeight(spec.weight.coerceIn(100, 900))
                val style = if (spec.italic) FontStyle.Italic else FontStyle.Normal
                val dedupeKey = "$normalizedFamily|${weight.weight}|${spec.italic}"
                if (!seenVariants.add(dedupeKey)) continue
                val fontFile = File(fontsDir, "${sha256HexPrefix(spec.resourcePath)}.ttf")
                if (!fontFile.isFile || fontFile.length() < 12L) {
                    awaitForegroundIdle()
                    val bytes =
                        synchronized(this@NativeBookIrSession) {
                            if (closed || handle == 0L) {
                                null
                            } else {
                                NativeBookIrBridge.nativeLoadResource(handle, spec.resourcePath)
                            }
                        } ?: continue
                    if (!isValidSfntFont(bytes)) continue
                    writeBytesAtomically(fontFile, bytes)
                } else {
                    val header =
                        runCatching {
                            fontFile.inputStream().use { inp ->
                                ByteArray(12).also { buf -> inp.read(buf) }
                            }
                        }.getOrNull()
                    if (header == null || !isValidSfntFont(header)) {
                        runCatching { fontFile.delete() }
                        continue
                    }
                }
                if (fontFile.isFile) {
                    byFamily
                        .getOrPut(normalizedFamily) { mutableListOf() }
                        .add(Font(file = fontFile, weight = weight, style = style))
                }
            }
            val families = byFamily.mapValues { (_, fontList) -> FontFamily(fontList) }
            cachedEmbeddedFonts = families
            families
        }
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
            cachedEmbeddedFonts = null
            imageCache.evictAll()
            chapterCache.evictAll()
            imageDimensionsCache.clear()
        }
        imageLoads.close()
        releasePaginationHandle()
        synchronized(foregroundGate) { foregroundGate.notifyAll() }
    }

    companion object {
        internal const val MIN_IMAGE_CACHE_BYTES = 64 * 1024 * 1024 // 64 MiB floor
        internal const val MAX_IMAGE_CACHE_BYTES = 128 * 1024 * 1024 // 128 MiB ceiling
        private const val IMAGE_DECODE_PARALLELISM = 4

        internal fun computeImageCacheBytes(maxHeapBytes: Long = Runtime.getRuntime().maxMemory()): Int {
            if (maxHeapBytes <= 0L) return MIN_IMAGE_CACHE_BYTES
            val target = (maxHeapBytes / 5L).coerceIn(MIN_IMAGE_CACHE_BYTES.toLong(), MAX_IMAGE_CACHE_BYTES.toLong())
            return target.toInt()
        }

        internal fun imageCacheKey(
            resourcePath: String,
            inkColorArgb: Int = DEFAULT_INK_ARGB,
        ): String = if (resourcePath.endsWith(".svg", ignoreCase = true)) "$resourcePath#$inkColorArgb" else resourcePath

        private const val CHAPTER_MEMORY_CACHE_COUNT = 16
        private const val MAX_IMAGE_DIM_PX = 1600
        private const val FULL_RES_IMAGE_MAX_DIM_PX = 4096
        private const val MAX_PARAGRAPH_CHARS = 1200
        private const val DEFAULT_INK_ARGB = 0xFF1A1A1A.toInt()
        private const val DEFAULT_MAX_TABLE_COLUMNS = 0
        private const val MIN_CHAPTER_VIRTUAL_LINES = 1_000
        private const val DEFAULT_WINDOW_RADIUS = 1 // 3 chapters loaded on open
        private const val WINDOW_SHIFT_STEP = 2
        private const val MAX_WINDOW_CHAPTERS = 7
        private const val IR_CHAPTER_CACHE_DIR = "ir_chapters"
        private const val IR_MEDIA_CACHE_DIR = "ir_media"
        private const val MAX_MEDIA_CACHE_FILE_BYTES = 64L * 1024L * 1024L // 64 MiB per clip
        private const val MAX_MEDIA_CACHE_TOTAL_BYTES = 128L * 1024L * 1024L // 128 MiB total cache
        private const val MEDIA_TEMP_STALE_MS = 5L * 60L * 1000L
        private const val SEARCH_INDEX_FILENAME = "search_index.rbidx"
        private const val IR_CACHE_VERSION = 7
        private const val DEFAULT_SEARCH_MAX_RESULTS = 200
        private const val DEFAULT_SEARCH_SNIPPET_RADIUS = 36
        const val DEFAULT_SEARCH_BATCH_SIZE = 50
        private val mediaCacheLock = Any()

        /**
         * Strips optional `media:audio:` / `media:video:` prefixes and rejects remote, inline,
         * empty, or path-traversal resource paths.
         */
        internal fun sanitizeMediaResourcePath(raw: String): String? {
            var cleaned = raw.trim()
            if (cleaned.startsWith("media:audio:", ignoreCase = true)) {
                cleaned = cleaned.substring("media:audio:".length)
            } else if (cleaned.startsWith("media:video:", ignoreCase = true)) {
                cleaned = cleaned.substring("media:video:".length)
            }
            cleaned = cleaned.split('#', '?').first().trim()
            if (cleaned.isEmpty() || cleaned.indexOf('\u0000') >= 0 || cleaned.contains('\\')) {
                return null
            }
            if (cleaned.startsWith("http://", ignoreCase = true) ||
                cleaned.startsWith("https://", ignoreCase = true) ||
                cleaned.startsWith("data:", ignoreCase = true)
            ) {
                return null
            }
            val normalized = cleaned.trimStart('/')
            if (normalized.isEmpty()) return null
            val segments = normalized.split('/')
            if (segments.any { it == ".." || it == "." || it.isEmpty() }) return null
            return normalized
        }

        internal fun safeMediaExtension(sanitizedPath: String): String {
            val fileName = sanitizedPath.substringAfterLast('/')
            val rawExt = fileName.substringAfterLast('.', "").lowercase()
            return if (rawExt.matches(Regex("[a-z0-9]{1,8}"))) rawExt else "bin"
        }

        private fun pruneMediaCache(
            mediaDir: File,
            incomingBytes: Long,
        ) {
            val now = System.currentTimeMillis()
            val files = mediaDir.listFiles() ?: return
            val cachedFiles = mutableListOf<File>()
            var totalBytes = 0L
            for (file in files) {
                if (!file.isFile) continue
                if (file.name.startsWith('.') && file.name.endsWith(".tmp")) {
                    if (now - file.lastModified() > MEDIA_TEMP_STALE_MS) {
                        runCatching { file.delete() }
                    }
                    continue
                }
                cachedFiles += file
                totalBytes += file.length()
            }
            if (totalBytes + incomingBytes <= MAX_MEDIA_CACHE_TOTAL_BYTES) return
            cachedFiles.sortBy { it.lastModified() }
            for (file in cachedFiles) {
                if (totalBytes + incomingBytes <= MAX_MEDIA_CACHE_TOTAL_BYTES) break
                val size = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    totalBytes = (totalBytes - size).coerceAtLeast(0L)
                }
            }
        }

        internal fun isLayoutMatchingChapter(
            ext: IrChapterLayoutExt,
            chapter: BookIrChapter,
        ): Boolean =
            ext.chapterIndex == chapter.chapterIndex &&
                ext.blockCount == chapter.blocks.size &&
                ext.baselineFingerprint == computeChapterBaselineFingerprint(chapter)

        internal fun svgCacheKey(
            svgXml: String,
            maxWidthPx: Int,
            inkColorArgb: Int,
        ): String {
            val trimmed = svgXml.trim()
            val hash = fnv1a64Hex(trimmed)
            return "svg:$hash:${trimmed.length}:$maxWidthPx:$inkColorArgb"
        }

        private fun fnv1a64Hex(input: String): String {
            var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
            for (i in input.indices) {
                h = h xor input[i].code.toLong()
                h *= 0x100000001b3L
            }
            return java.lang.Long.toUnsignedString(h, 16)
        }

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

        private val SVG_TAG_REGEX = Regex("""<svg\b[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val SVG_VIEWBOX_REGEX =
            Regex(
                """\bviewBox\s*=\s*["']\s*[-+]?\d*\.?\d+[\s,]+[-+]?\d*\.?\d+[\s,]+(\d*\.?\d+)[\s,]+(\d*\.?\d+)\s*["']""",
                RegexOption.IGNORE_CASE,
            )
        private val SVG_WIDTH_REGEX =
            Regex("""\bwidth\s*=\s*["']\s*(\d*\.?\d+)\s*(px|pt|pc|in|cm|mm|em|rem)?\s*["']""", RegexOption.IGNORE_CASE)
        private val SVG_HEIGHT_REGEX =
            Regex("""\bheight\s*=\s*["']\s*(\d*\.?\d+)\s*(px|pt|pc|in|cm|mm|em|rem)?\s*["']""", RegexOption.IGNORE_CASE)

        /**
         * Resolves effective image dimensions preserving aspect ratio when the publisher declares
         * only width or only height.
         */
        internal fun resolveImageDimensions(
            declaredWidthPx: Int,
            declaredHeightPx: Int,
            probedDimensions: Pair<Int, Int>?,
        ): Pair<Int, Int> {
            val probedW = probedDimensions?.first ?: 0
            val probedH = probedDimensions?.second ?: 0
            val hasProbed = probedW > 0 && probedH > 0
            return when {
                declaredWidthPx > 0 && declaredHeightPx > 0 -> declaredWidthPx to declaredHeightPx
                declaredWidthPx > 0 && hasProbed -> {
                    val h = ((declaredWidthPx.toDouble() * probedH) / probedW).toInt().coerceAtLeast(1)
                    declaredWidthPx to h
                }
                declaredHeightPx > 0 && hasProbed -> {
                    val w = ((declaredHeightPx.toDouble() * probedW) / probedH).toInt().coerceAtLeast(1)
                    w to declaredHeightPx
                }
                hasProbed -> probedW to probedH
                else -> declaredWidthPx.coerceAtLeast(0) to declaredHeightPx.coerceAtLeast(0)
            }
        }

        /** Probes intrinsic display dimensions from raw image bytes (SVG viewBox/size, raster bounds, JPEG EXIF swap). */
        internal fun probeImageDimensionsFromBytes(
            bytes: ByteArray,
            resourcePath: String = "",
        ): Pair<Int, Int>? {
            if (bytes.isEmpty()) return null
            if (resourcePath.endsWith(".svg", ignoreCase = true) || looksLikeSvg(bytes)) {
                return parseSvgDimensions(bytes)
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val orientation = readJpegExifOrientation(bytes)
            return if (orientation in 5..8) {
                bounds.outHeight to bounds.outWidth
            } else {
                bounds.outWidth to bounds.outHeight
            }
        }

        /** Extracts intrinsic width/height from an SVG root tag's `viewBox` or explicit `width`/`height` attributes. */
        internal fun parseSvgDimensions(bytes: ByteArray): Pair<Int, Int>? {
            if (bytes.isEmpty()) return null
            val head = String(bytes, 0, minOf(bytes.size, 2048), StandardCharsets.UTF_8)
            val svgTag = SVG_TAG_REGEX.find(head)?.value ?: return null
            val widthMatch = SVG_WIDTH_REGEX.find(svgTag)
            val heightMatch = SVG_HEIGHT_REGEX.find(svgTag)
            val wAttr = widthMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            val hAttr = heightMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            if (wAttr != null && wAttr > 0.0 && hAttr != null && hAttr > 0.0) {
                val wPx = svgUnitToPx(wAttr, widthMatch.groupValues.getOrNull(2).orEmpty())
                val hPx = svgUnitToPx(hAttr, heightMatch.groupValues.getOrNull(2).orEmpty())
                if (wPx > 0 && hPx > 0) return wPx to hPx
            }
            val vb = SVG_VIEWBOX_REGEX.find(svgTag) ?: return null
            val vbW = vb.groupValues.getOrNull(1)?.toDoubleOrNull() ?: return null
            val vbH = vb.groupValues.getOrNull(2)?.toDoubleOrNull() ?: return null
            if (vbW <= 0.0 || vbH <= 0.0) return null
            return vbW.toInt().coerceAtLeast(1) to vbH.toInt().coerceAtLeast(1)
        }

        private fun svgUnitToPx(
            value: Double,
            unit: String,
        ): Int {
            val scale =
                when (unit.lowercase()) {
                    "pt" -> 96.0 / 72.0
                    "pc" -> 16.0
                    "in" -> 96.0
                    "cm" -> 96.0 / 2.54
                    "mm" -> 96.0 / 25.4
                    "em", "rem" -> 16.0
                    else -> 1.0
                }
            return (value * scale).toInt().coerceAtLeast(1)
        }

        /**
         * Minimal dependency-free JPEG EXIF orientation reader (returns 1 for normal/non-JPEG,
         * 5..8 when width and height should be swapped for display).
         */
        internal fun readJpegExifOrientation(bytes: ByteArray): Int {
            if (bytes.size < 4 || (bytes[0].toInt() and 0xFF) != 0xFF || (bytes[1].toInt() and 0xFF) != 0xD8) {
                return 1
            }
            var offset = 2
            while (offset + 4 <= bytes.size) {
                if ((bytes[offset].toInt() and 0xFF) != 0xFF) return 1
                val marker = bytes[offset + 1].toInt() and 0xFF
                offset += 2
                if (marker == 0xD9 || marker == 0xDA) return 1 // EOI / SOS
                if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) continue
                val segLen = readU16BE(bytes, offset)
                if (segLen < 2 || offset + segLen > bytes.size) return 1
                if (marker == 0xE1 && segLen >= 14) {
                    val exifStart = offset + 2
                    val isExif =
                        bytes[exifStart] == 'E'.code.toByte() &&
                            bytes[exifStart + 1] == 'x'.code.toByte() &&
                            bytes[exifStart + 2] == 'i'.code.toByte() &&
                            bytes[exifStart + 3] == 'f'.code.toByte() &&
                            bytes[exifStart + 4] == 0.toByte() &&
                            bytes[exifStart + 5] == 0.toByte()
                    if (isExif) {
                        val tiffStart = exifStart + 6
                        val tiffEnd = offset + segLen
                        return readTiffOrientation(bytes, tiffStart, tiffEnd)
                    }
                }
                offset += segLen
            }
            return 1
        }

        private fun readTiffOrientation(
            bytes: ByteArray,
            tiffStart: Int,
            tiffEnd: Int,
        ): Int {
            if (tiffStart + 8 > tiffEnd) return 1
            val littleEndian =
                when {
                    bytes[tiffStart] == 'I'.code.toByte() && bytes[tiffStart + 1] == 'I'.code.toByte() -> true
                    bytes[tiffStart] == 'M'.code.toByte() && bytes[tiffStart + 1] == 'M'.code.toByte() -> false
                    else -> return 1
                }
            val ifdOffset = readU32(bytes, tiffStart + 4, littleEndian)
            val ifdPos = tiffStart + ifdOffset
            if (ifdPos < tiffStart || ifdPos + 2 > tiffEnd) return 1
            val entryCount = readU16(bytes, ifdPos, littleEndian)
            var entryPos = ifdPos + 2
            for (i in 0 until entryCount) {
                if (entryPos + 12 > tiffEnd) return 1
                val tag = readU16(bytes, entryPos, littleEndian)
                if (tag == 0x0112) {
                    val value = readU16(bytes, entryPos + 8, littleEndian)
                    return if (value in 1..8) value else 1
                }
                entryPos += 12
            }
            return 1
        }

        private fun readU16BE(
            bytes: ByteArray,
            pos: Int,
        ): Int = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)

        private fun readU16(
            bytes: ByteArray,
            pos: Int,
            littleEndian: Boolean,
        ): Int {
            val b0 = bytes[pos].toInt() and 0xFF
            val b1 = bytes[pos + 1].toInt() and 0xFF
            return if (littleEndian) (b1 shl 8) or b0 else (b0 shl 8) or b1
        }

        private fun readU32(
            bytes: ByteArray,
            pos: Int,
            littleEndian: Boolean,
        ): Int {
            val b0 = bytes[pos].toInt() and 0xFF
            val b1 = bytes[pos + 1].toInt() and 0xFF
            val b2 = bytes[pos + 2].toInt() and 0xFF
            val b3 = bytes[pos + 3].toInt() and 0xFF
            return if (littleEndian) {
                (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
            } else {
                (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
            }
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
            var slotCount = 0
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
        ): Boolean {
            if (manifest.chapters.size <= 1 || chapter.title.isBlank() || chapter.blocks.firstOrNull() is IrBlock.Heading) {
                return false
            }
            val prevTitle =
                manifest.chapters
                    .getOrNull(chapter.chapterIndex - 1)
                    ?.title
                    ?.trim()
            return prevTitle == null || prevTitle != chapter.title.trim()
        }

        private fun blockAnchorId(block: IrBlock): String =
            when (block) {
                is IrBlock.Heading -> block.id
                is IrBlock.Paragraph -> block.id
                is IrBlock.BlockQuote -> block.id
                is IrBlock.ListItem -> block.id
                is IrBlock.CodeBlock -> block.id
                is IrBlock.Image -> block.id
                is IrBlock.Table -> block.id
                is IrBlock.Svg -> block.id
                is IrBlock.Math -> block.id
                is IrBlock.Footnote -> block.id
                IrBlock.ThematicBreak, IrBlock.PageBreak -> ""
            }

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
                is IrBlock.Footnote -> searchText(block.inlines, countOnly, isCancelled)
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
            rows: List<IrTableRow>,
            isCancelled: () -> Boolean,
        ): String? =
            buildString {
                var cells = 0
                rows.forEachIndexed { rowIndex, row ->
                    if (rowIndex % 256 == 0 && isCancelled()) return null
                    if (rowIndex > 0) append(' ')
                    row.cells.forEachIndexed { columnIndex, cell ->
                        if (cells++ % 256 == 0 && isCancelled()) return null
                        if (columnIndex > 0) append(' ')
                        append(cell.plainText)
                    }
                }
            }

        private fun searchText(
            inlines: List<IrInline>,
            countOnly: Boolean,
            isCancelled: () -> Boolean,
        ): String? {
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
                        is IrInline.InternalLink -> inline.text.isNotBlank()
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
            layoutFeatureMask: Int,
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
                "$IR_CACHE_VERSION|${sourceFile.length()}|${sourceFile.lastModified()}|" +
                    "$supportsSvg|$supportsMath|$maxTableColumns|$layoutFeatureMask"
            val metaFile = File(bookDir, "meta.txt")
            val currentMeta = runCatching { if (metaFile.isFile) metaFile.readText() else null }.getOrNull()
            if (currentMeta != expectedMeta) {
                if (bookDir.exists()) {
                    bookDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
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
                val tmp =
                    File(
                        target.parentFile,
                        ".${target.name}.${System.identityHashCode(Thread.currentThread())}.${System.nanoTime()}.tmp",
                    )
                try {
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                    }
                } finally {
                    if (tmp.exists()) tmp.delete()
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
            initialChapterIndex: Int? = null,
            requestedLayoutFeatures: Int = IrLayoutFeatures.ALL,
            appliedLayoutFeatures: Int = requestedLayoutFeatures,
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
                            layoutFeatureMask = requestedLayoutFeatures,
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
                            filePath = filePath,
                            supportsSvg = supportsSvg,
                            supportsMath = supportsMath,
                            maxTableColumns = maxTableColumns,
                            manifest = manifest,
                            format = format,
                            renderMode = mode,
                            chapterCacheDir = bookCacheDir,
                            baseCacheDir = cacheDir,
                            chapterStartLines = chapterStartLines,
                            totalVirtualLines = totalVirtualLines,
                            requestedLayoutFeatures = requestedLayoutFeatures,
                            appliedLayoutFeatures = appliedLayoutFeatures,
                        )

                    val centerChapter =
                        when {
                            initialChapterIndex != null && initialChapterIndex >= 0 -> {
                                manifest.chapters
                                    .indexOfFirst { it.index == initialChapterIndex }
                                    .takeIf { it >= 0 }
                                    ?: initialChapterIndex.takeIf { it in manifest.chapters.indices }
                                    ?: 0
                            }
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
                    if (mode == BookRenderEngineMode.AUTO && session.lateFallbackReason.requiresFallback) {
                        return@withContext NativeIrOpenOutcome.FallbackToWebView(
                            reason = session.lateFallbackReason,
                            detail = session.lateFallbackDetail.ifBlank { "Complex chapter layout detected" },
                        )
                    }
                    if (window.analyzedBook.blocks.isEmpty()) {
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
                    Thread({ session.loadOrPrewarmSearchIndex() }, "ir-search-init").apply {
                        isDaemon = true
                        priority = Thread.MIN_PRIORITY
                        start()
                    }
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

        private class ChapterLayoutLookup(
            val typographyByBlock: Map<Int, IrTypographyRecord>,
            val groupsByBlock: Map<Int, TextBlockGroupInfo>,
            val imageSizeByBlock: Map<Int, IrImageSizeRecord>,
            val tableHeadersByBlock: Map<Int, IrTableHeaderRecord>,
        )

        private fun buildChapterLayoutLookup(
            chapter: BookIrChapter,
            ext: IrChapterLayoutExt?,
            appliedFeatureMask: Int,
        ): ChapterLayoutLookup {
            if (ext == null || appliedFeatureMask == IrLayoutFeatures.NONE || !isLayoutMatchingChapter(ext, chapter)) {
                return ChapterLayoutLookup(emptyMap(), emptyMap(), emptyMap(), emptyMap())
            }
            val applyTypo = (appliedFeatureMask and IrLayoutFeatures.TYPOGRAPHY) != 0
            val applyGroups = (appliedFeatureMask and IrLayoutFeatures.GROUPS) != 0
            val applyImageSize = (appliedFeatureMask and IrLayoutFeatures.IMAGE_SIZE) != 0
            val applyTableHeaders = (appliedFeatureMask and IrLayoutFeatures.TABLE_HEADERS) != 0

            val typoMap =
                if (applyTypo) ext.typography.associateBy { it.blockIndex } else emptyMap()
            val groupMap =
                if (applyGroups && ext.groups.isNotEmpty()) {
                    buildBlockGroupMap(ext.groups)
                } else {
                    emptyMap()
                }
            val imageMap =
                if (applyImageSize) {
                    ext.imageSizes.associateBy { it.blockIndex }
                } else {
                    emptyMap()
                }
            val tableMap =
                if (applyTableHeaders) ext.tableHeaders.associateBy { it.blockIndex } else emptyMap()
            return ChapterLayoutLookup(typoMap, groupMap, imageMap, tableMap)
        }

        private fun buildBlockGroupMap(groups: List<IrGroupRecord>): Map<Int, TextBlockGroupInfo> {
            // Pick innermost enclosing group per block (smallest span wins when nested).
            val bestByBlock = HashMap<Int, IrGroupRecord>()
            for (g in groups) {
                val span = g.endBlockExclusive - g.startBlock
                for (bIdx in g.startBlock until g.endBlockExclusive) {
                    val prev = bestByBlock[bIdx]
                    if (prev == null || span < (prev.endBlockExclusive - prev.startBlock)) {
                        bestByBlock[bIdx] = g
                    }
                }
            }
            return bestByBlock.mapValues { (bIdx, g) ->
                TextBlockGroupInfo(
                    groupId = g.groupId,
                    kind = g.kind,
                    isFirstInGroup = bIdx == g.startBlock,
                    isLastInGroup = bIdx == g.endBlockExclusive - 1,
                    isCaption = g.captionBlockIndex == bIdx,
                    align = g.align,
                    width = g.width,
                    maxWidth = g.maxWidth,
                    paddingTop = g.paddingTop,
                    paddingBottom = g.paddingBottom,
                    paddingStart = g.paddingStart,
                    paddingEnd = g.paddingEnd,
                    marginTop = g.marginTop,
                    marginBottom = g.marginBottom,
                    borderWidthPxX100 = g.borderWidthPxX100,
                    borderStyle = g.borderStyle,
                    borderColorArgb = g.borderColorArgb,
                    backgroundColorArgb = g.backgroundColorArgb,
                )
            }
        }

        private fun convertIrBlock(
            irBlock: IrBlock,
            irBlockIndex: Int,
            sourceChapterIndex: Int,
            lookup: ChapterLayoutLookup,
            nextBlockIndex: () -> Int,
            nextSlot: () -> Int,
            outBlocks: MutableList<TextBlock>,
            outHeadings: MutableList<DetectedHeading>,
            imageDimensionResolver: ((String) -> Pair<Int, Int>?)? = null,
        ) {
            val typo = lookup.typographyByBlock[irBlockIndex]
            val group = lookup.groupsByBlock[irBlockIndex]
            val srcId = blockAnchorId(irBlock)
            when (irBlock) {
                is IrBlock.Heading -> {
                    val (text, spans) = flattenIrInlines(irBlock.inlines)
                    val trimmed = text.trim()
                    if (trimmed.isNotEmpty()) {
                        val slot = nextSlot()
                        outHeadings +=
                            DetectedHeading(
                                lineIndex = slot,
                                text = trimmed,
                                level = irBlock.level.coerceIn(1, 6),
                                source = HeadingSource.EXPLICIT_MARKDOWN,
                            )
                        outBlocks +=
                            TextBlock.Heading(
                                index = nextBlockIndex(),
                                lineIndex = slot,
                                progression = 0.0,
                                level = irBlock.level.coerceIn(1, 6),
                                text = trimmed,
                                source = HeadingSource.EXPLICIT_MARKDOWN,
                                spans = spans,
                                typography = typo,
                                layoutGroup = group,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                is IrBlock.Paragraph -> {
                    val (text, spans) = flattenIrInlines(irBlock.inlines)
                    if (text.isNotBlank()) {
                        val effectiveAlign =
                            if (typo != null && typo.hasFlag(com.linleon.reader.model.IrTypographyFlags.TEXT_ALIGN)) {
                                typo.textAlign
                            } else {
                                irBlock.style.align
                            }
                        if (text.length <= MAX_PARAGRAPH_CHARS || spans.isNotEmpty()) {
                            outBlocks +=
                                TextBlock.Paragraph(
                                    index = nextBlockIndex(),
                                    lineIndex = nextSlot(),
                                    progression = 0.0,
                                    text = text,
                                    spans = spans,
                                    align = effectiveAlign,
                                    typography = typo,
                                    layoutGroup = group,
                                    sourceChapterIndex = sourceChapterIndex,
                                    sourceBlockIndex = irBlockIndex,
                                    sourceBlockId = srcId,
                                )
                        } else {
                            val baseSlot = nextSlot()
                            var start = 0
                            var chunkIdx = 0
                            while (start < text.length) {
                                val end = paragraphEnd(text, start)
                                val isLastChunk = end >= text.length
                                val chunkGroup =
                                    group?.copy(
                                        isFirstInGroup = group.isFirstInGroup && chunkIdx == 0,
                                        isLastInGroup = group.isLastInGroup && isLastChunk,
                                    )
                                outBlocks +=
                                    TextBlock.Paragraph(
                                        index = nextBlockIndex(),
                                        lineIndex = baseSlot,
                                        progression = 0.0,
                                        text = text.substring(start, end),
                                        align = effectiveAlign,
                                        lineOffset = start.takeIf { it > 0 },
                                        typography = typo,
                                        layoutGroup = chunkGroup,
                                        sourceChapterIndex = sourceChapterIndex,
                                        sourceBlockIndex = irBlockIndex,
                                        sourceBlockId = srcId,
                                    )
                                start = end
                                chunkIdx++
                            }
                        }
                    }
                }
                is IrBlock.BlockQuote -> {
                    val (text, spans) = flattenIrInlines(irBlock.inlines)
                    if (text.isNotBlank()) {
                        outBlocks +=
                            TextBlock.BlockQuote(
                                index = nextBlockIndex(),
                                lineIndex = nextSlot(),
                                progression = 0.0,
                                text = text,
                                spans = spans,
                                typography = typo,
                                layoutGroup = group,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                is IrBlock.ListItem -> {
                    val (text, spans) = flattenIrInlines(irBlock.inlines)
                    if (text.isNotBlank()) {
                        outBlocks +=
                            TextBlock.ListItem(
                                index = nextBlockIndex(),
                                lineIndex = nextSlot(),
                                progression = 0.0,
                                marker = irBlock.marker.ifBlank { "•" },
                                text = text,
                                spans = spans,
                                typography = typo,
                                layoutGroup = group,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                is IrBlock.CodeBlock -> {
                    if (irBlock.code.isNotBlank()) {
                        outBlocks +=
                            TextBlock.CodeBlock(
                                index = nextBlockIndex(),
                                lineIndex = nextSlot(),
                                progression = 0.0,
                                language = irBlock.language,
                                code = irBlock.code,
                                layoutGroup = group,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                is IrBlock.Image -> {
                    if (irBlock.resourcePath.isNotBlank()) {
                        val probed =
                            if (irBlock.widthPx <= 0 || irBlock.heightPx <= 0) {
                                imageDimensionResolver?.invoke(irBlock.resourcePath)
                            } else {
                                null
                            }
                        val (resolvedW, resolvedH) =
                            resolveImageDimensions(
                                declaredWidthPx = irBlock.widthPx,
                                declaredHeightPx = irBlock.heightPx,
                                probedDimensions = probed,
                            )
                        outBlocks +=
                            TextBlock.Image(
                                index = nextBlockIndex(),
                                lineIndex = nextSlot(),
                                progression = 0.0,
                                resourcePath = irBlock.resourcePath,
                                alt = irBlock.alt,
                                caption = irBlock.caption,
                                widthPx = resolvedW,
                                heightPx = resolvedH,
                                sizeHint = lookup.imageSizeByBlock[irBlockIndex],
                                layoutGroup = group,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                is IrBlock.Table -> {
                    if (irBlock.rows.isNotEmpty()) {
                        val headerRec = lookup.tableHeadersByBlock[irBlockIndex]
                        val hasExplicitHeader =
                            headerRec?.hasAnyHeader ?: irBlock.rows.any { it.isHeader }
                        outBlocks +=
                            TextBlock.Table(
                                index = nextBlockIndex(),
                                lineIndex = nextSlot(),
                                progression = 0.0,
                                rows = irBlock.plainRows,
                                richRows = irBlock.toRichTextTableRows(headerRec),
                                hasExplicitHeader = hasExplicitHeader,
                                layoutGroup = group,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                is IrBlock.Footnote -> {
                    val (text, spans) = flattenIrInlines(irBlock.inlines)
                    if (text.isNotBlank()) {
                        val prefix = if (irBlock.label.isNotBlank()) "[${irBlock.label}] " else ""
                        val shiftedSpans =
                            if (prefix.isEmpty()) {
                                spans
                            } else {
                                listOf(IrTextSpan(0, prefix.length, IrInlineStyle(flags = IrInlineStyle.FLAG_BOLD))) +
                                    spans.map { it.copy(start = it.start + prefix.length, end = it.end + prefix.length) }
                            }
                        outBlocks +=
                            TextBlock.BlockQuote(
                                index = nextBlockIndex(),
                                lineIndex = nextSlot(),
                                progression = 0.0,
                                text = prefix + text,
                                spans = shiftedSpans,
                                typography = typo,
                                layoutGroup = group,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                is IrBlock.Svg -> {
                    if (irBlock.svgXml.isNotBlank()) {
                        outBlocks +=
                            TextBlock.Svg(
                                index = nextBlockIndex(),
                                lineIndex = nextSlot(),
                                progression = 0.0,
                                svgXml = irBlock.svgXml,
                                widthPx = irBlock.widthPx,
                                heightPx = irBlock.heightPx,
                                alt = irBlock.alt,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                is IrBlock.Math -> {
                    if (irBlock.source.isNotBlank()) {
                        outBlocks +=
                            TextBlock.Math(
                                index = nextBlockIndex(),
                                lineIndex = nextSlot(),
                                progression = 0.0,
                                format = irBlock.format,
                                display = irBlock.display,
                                source = irBlock.source,
                                sourceChapterIndex = sourceChapterIndex,
                                sourceBlockIndex = irBlockIndex,
                                sourceBlockId = srcId,
                            )
                    }
                }
                IrBlock.ThematicBreak -> {
                    outBlocks +=
                        TextBlock.ThematicBreak(
                            index = nextBlockIndex(),
                            lineIndex = nextSlot(),
                            progression = 0.0,
                            sourceChapterIndex = sourceChapterIndex,
                            sourceBlockIndex = irBlockIndex,
                            sourceBlockId = srcId,
                        )
                }
                IrBlock.PageBreak -> {
                    outBlocks +=
                        TextBlock.PageBreak(
                            index = nextBlockIndex(),
                            lineIndex = nextSlot(),
                            progression = 0.0,
                            sourceChapterIndex = sourceChapterIndex,
                            sourceBlockIndex = irBlockIndex,
                            sourceBlockId = srcId,
                        )
                }
            }
        }

        internal fun buildWindowAnalyzedTextBook(
            manifest: BookIrManifest,
            indexedChapters: List<Pair<Int, BookIrChapter>>,
            chapterStartLines: IntArray,
            totalVirtualLines: Int,
            chapterLayouts: Map<Int, IrChapterLayoutExt> = emptyMap(),
            appliedFeatureMask: Int = IrLayoutFeatures.ALL,
            imageDimensionResolver: ((String) -> Pair<Int, Int>?)? = null,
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
                            sourceChapterIndex = chapter.chapterIndex,
                        )
                }

                val lookup =
                    buildChapterLayoutLookup(
                        chapter = chapter,
                        ext = chapterLayouts[chapter.chapterIndex],
                        appliedFeatureMask = appliedFeatureMask,
                    )
                val localAnchorSlots = mutableListOf<Pair<String, Int>>()
                chapter.blocks.forEachIndexed { irIdx, irBlock ->
                    val blockAnchorId = blockAnchorId(irBlock)
                    if (blockAnchorId.isNotBlank()) {
                        localAnchorSlots += blockAnchorId to localSlot
                    }
                    convertIrBlock(
                        irBlock = irBlock,
                        irBlockIndex = irIdx,
                        sourceChapterIndex = chapter.chapterIndex,
                        lookup = lookup,
                        nextBlockIndex = { blockIndex++ },
                        nextSlot = { localSlot++ },
                        outBlocks = chapterBlocks,
                        outHeadings = chapterHeadings,
                        imageDimensionResolver = imageDimensionResolver,
                    )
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
                if (rawBlocks.isNotEmpty() && chapterBlocks.isNotEmpty() && rawBlocks.last() !is TextBlock.PageBreak) {
                    val breakLine = mapLocalToVirtual(chapterBlocks.first().lineIndex)
                    val breakProg = (breakLine.toDouble() / denom).coerceIn(0.0, 1.0)
                    rawBlocks +=
                        TextBlock.PageBreak(
                            index = blockIndex++,
                            lineIndex = breakLine,
                            progression = breakProg,
                        )
                }
                for (b in chapterBlocks) {
                    val vLine = mapLocalToVirtual(b.lineIndex)
                    val prog = (vLine.toDouble() / denom).coerceIn(0.0, 1.0)
                    rawBlocks += copyBlockLocation(b, vLine, prog)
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
            chapterLayouts: Map<Int, IrChapterLayoutExt> = emptyMap(),
            appliedFeatureMask: Int = IrLayoutFeatures.ALL,
        ): AnalyzedTextBook {
            val rawBlocks = mutableListOf<TextBlock>()
            val headings = mutableListOf<DetectedHeading>()
            val chapterStartLine = HashMap<Int, Int>(chapters.size)
            val anchorToLine = HashMap<Pair<Int, String>, Int>()

            var blockIndex = 0
            var lineIndex = 0

            for (chapter in chapters) {
                if (rawBlocks.isNotEmpty() && rawBlocks.last() !is TextBlock.PageBreak) {
                    rawBlocks +=
                        TextBlock.PageBreak(
                            index = blockIndex++,
                            lineIndex = lineIndex,
                            progression = 0.0,
                        )
                }
                chapterStartLine[chapter.chapterIndex] = lineIndex
                val chapterTitle = chapter.title.trim()
                if (needsChapterHeading(manifest, chapter)) {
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
                            sourceChapterIndex = chapter.chapterIndex,
                        )
                }

                val lookup =
                    buildChapterLayoutLookup(
                        chapter = chapter,
                        ext = chapterLayouts[chapter.chapterIndex],
                        appliedFeatureMask = appliedFeatureMask,
                    )
                chapter.blocks.forEachIndexed { irIdx, irBlock ->
                    val blockAnchorId = blockAnchorId(irBlock)
                    if (blockAnchorId.isNotBlank()) {
                        anchorToLine.putIfAbsent(chapter.chapterIndex to blockAnchorId, lineIndex)
                    }
                    convertIrBlock(
                        irBlock = irBlock,
                        irBlockIndex = irIdx,
                        sourceChapterIndex = chapter.chapterIndex,
                        lookup = lookup,
                        nextBlockIndex = { blockIndex++ },
                        nextSlot = { lineIndex++ },
                        outBlocks = rawBlocks,
                        outHeadings = headings,
                    )
                }
            }

            val totalLines = lineIndex.coerceAtLeast(1)
            val blocksWithProgression =
                rawBlocks.map { block ->
                    val prog = (block.lineIndex.toDouble() / totalLines).coerceIn(0.0, 1.0)
                    copyBlockLocation(block, block.lineIndex, prog)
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

        private fun copyBlockLocation(
            block: TextBlock,
            lineIndex: Int,
            progression: Double,
        ): TextBlock =
            when (block) {
                is TextBlock.Heading -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.Paragraph -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.ListItem -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.CodeBlock -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.BlockQuote -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.Image -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.Table -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.Svg -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.Math -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.ThematicBreak -> block.copy(lineIndex = lineIndex, progression = progression)
                is TextBlock.PageBreak -> block.copy(lineIndex = lineIndex, progression = progression)
            }

        private fun decodeNativeRgbaOrSampledBitmap(
            bytes: ByteArray,
            maxDimPx: Int,
        ): Bitmap? {
            if (bytes.size > 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'G'.code.toByte() &&
                bytes[2] == 'B'.code.toByte() &&
                bytes[3] == 'A'.code.toByte()
            ) {
                val header = ByteBuffer.wrap(bytes, 4, 8).order(ByteOrder.LITTLE_ENDIAN)
                val w = header.int
                val h = header.int
                val pixelBytes = w.toLong() * h.toLong() * 4L
                if (w in 1..4096 && h in 1..4096 && bytes.size.toLong() == 12L + pixelBytes) {
                    return runCatching {
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(bytes, 12, pixelBytes.toInt()))
                        bmp
                    }.getOrNull()
                }
            }
            return decodeSampledBitmap(bytes, maxDimPx)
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

        internal data class EmbeddedFontFaceSpec(
            val family: String,
            val resourcePath: String,
            val weight: Int,
            val italic: Boolean,
        )

        internal fun parseEmbeddedFontFaceSpecsRbfn(bytes: ByteArray): List<EmbeddedFontFaceSpec> {
            if (bytes.size < 12) return emptyList()
            if (bytes[0] != 'R'.code.toByte() ||
                bytes[1] != 'B'.code.toByte() ||
                bytes[2] != 'F'.code.toByte() ||
                bytes[3] != 'N'.code.toByte()
            ) {
                return emptyList()
            }
            return runCatching {
                val buf =
                    java.nio.ByteBuffer
                        .wrap(bytes)
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                buf.position(4)
                val version = buf.short.toInt() and 0xFFFF
                if (version != 1) return@runCatching emptyList()
                buf.short
                val count = buf.int.coerceIn(0, 1024)

                fun readStr(): String {
                    if (buf.remaining() < 4) return ""
                    val len = buf.int
                    if (len <= 0 || len > buf.remaining()) return ""
                    val arr = ByteArray(len)
                    buf.get(arr)
                    return String(arr, Charsets.UTF_8)
                }
                buildList(count) {
                    repeat(count) {
                        if (buf.remaining() < 11) return@repeat
                        val family = readStr()
                        val path = readStr()
                        if (buf.remaining() < 3) return@repeat
                        val weight = buf.short.toInt() and 0xFFFF
                        val italic = buf.get().toInt() != 0
                        if (family.isNotBlank() && path.isNotBlank()) {
                            add(
                                EmbeddedFontFaceSpec(
                                    family = family,
                                    resourcePath = path,
                                    weight = weight.coerceIn(100, 900),
                                    italic = italic,
                                ),
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

        internal fun parseMediaOverlaysRbsm(bytes: ByteArray): List<IrMediaOverlaySyncPoint> {
            if (bytes.size < 12) return emptyList()
            if (bytes[0] != 'R'.code.toByte() ||
                bytes[1] != 'B'.code.toByte() ||
                bytes[2] != 'S'.code.toByte() ||
                bytes[3] != 'M'.code.toByte()
            ) {
                return emptyList()
            }
            return runCatching {
                val buf =
                    java.nio.ByteBuffer
                        .wrap(bytes)
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                buf.position(4)
                val version = buf.short.toInt() and 0xFFFF
                if (version != 1) return@runCatching emptyList()
                buf.short
                val count = buf.int.coerceIn(0, 50_000)

                fun readStr(): String {
                    if (buf.remaining() < 4) return ""
                    val len = buf.int
                    if (len <= 0 || len > buf.remaining()) return ""
                    val arr = ByteArray(len)
                    buf.get(arr)
                    return String(arr, Charsets.UTF_8)
                }
                buildList(count) {
                    repeat(count) {
                        if (buf.remaining() < 28) return@repeat
                        val textHref = readStr()
                        val anchorId = readStr()
                        val audioHref = readStr()
                        if (buf.remaining() < 16) return@repeat
                        val clipBeginMs = buf.long
                        val clipEndMs = buf.long
                        if (textHref.isNotBlank() && audioHref.isNotBlank()) {
                            add(
                                IrMediaOverlaySyncPoint(
                                    textHref = textHref,
                                    anchorId = anchorId,
                                    audioHref = audioHref,
                                    clipBeginMs = clipBeginMs.coerceAtLeast(0L),
                                    clipEndMs = clipEndMs.coerceAtLeast(clipBeginMs.coerceAtLeast(0L)),
                                ),
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

        data class IrMediaOverlaySyncPoint(
            val textHref: String,
            val anchorId: String,
            val audioHref: String,
            val clipBeginMs: Long,
            val clipEndMs: Long,
        )

        internal fun parseEmbeddedFontFaceSpecs(json: String): List<EmbeddedFontFaceSpec> =
            runCatching {
                val arr = JSONArray(json)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val family = obj.optString("family", "").trim()
                        val path = obj.optString("path", "").trim()
                        if (family.isEmpty() || path.isEmpty()) continue
                        add(
                            EmbeddedFontFaceSpec(
                                family = family,
                                resourcePath = path,
                                weight = obj.optInt("weight", 400),
                                italic = obj.optBoolean("italic", false),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())

        internal fun isValidSfntFont(bytes: ByteArray): Boolean {
            if (bytes.size < 12) return false
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            val isTtf = b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00
            val isOtf = b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code
            val isAppleTrue = b0 == 't'.code && b1 == 'r'.code && b2 == 'u'.code && b3 == 'e'.code
            val isTtc = b0 == 't'.code && b1 == 't'.code && b2 == 'c'.code && b3 == 'f'.code
            return isTtf || isOtf || isAppleTrue || isTtc
        }

        private fun sha256HexPrefix(input: String): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(input.toByteArray(StandardCharsets.UTF_8))
                .take(12)
                .joinToString("") { "%02x".format(it) }
    }
}

data class IrFootnotePreview(
    val label: String,
    val blocks: List<TextBlock>,
    val targetLineIndex: Int,
)

enum class AnchorMatchKind {
    BLOCK_ID,
    BLOCK_INDEX,
    QUOTE_CONTEXT,
}

data class DurableAnchorResolution(
    val chapterIndex: Int,
    val blockIndex: Int,
    val blockId: String,
    val utf16Offset: Int,
    val virtualLineIndex: Int,
    val matchKind: AnchorMatchKind,
)

internal fun clampUtf16Offset(
    text: String,
    rawOffset: Int,
): Int {
    if (text.isEmpty()) return 0
    val clamped = rawOffset.coerceIn(0, text.length)
    return if (clamped in 1 until text.length &&
        text[clamped].isLowSurrogate() &&
        text[clamped - 1].isHighSurrogate()
    ) {
        clamped - 1
    } else {
        clamped
    }
}

internal fun normalizeAnchorText(value: String): String =
    buildString(value.length) {
        var lastWasSpace = true
        for (ch in value) {
            if (ch.isWhitespace()) {
                if (!lastWasSpace) {
                    append(' ')
                    lastWasSpace = true
                }
            } else {
                append(ch.lowercaseChar())
                lastWasSpace = false
            }
        }
    }.trim()

internal fun isAnchorSnippetCompatible(
    blockText: String,
    utf16Offset: Int,
    highlightText: String?,
): Boolean {
    val normHighlight = highlightText?.let(::normalizeAnchorText).orEmpty()
    if (normHighlight.isEmpty()) return true
    val normBlock = normalizeAnchorText(blockText)
    if (normBlock.isEmpty()) return false
    val safeOffset = clampUtf16Offset(blockText, utf16Offset)
    val tail =
        if (safeOffset in 1 until blockText.length) {
            normalizeAnchorText(blockText.substring((safeOffset - 24).coerceAtLeast(0)))
        } else {
            normBlock
        }
    val probeLen = minOf(normHighlight.length, 32)
    val probe = normHighlight.substring(0, probeLen)
    if (tail.contains(probe) || normBlock.contains(probe)) return true
    if (normHighlight.contains(normBlock.take(minOf(normBlock.length, 32)))) return true
    return characterBigramOverlap(normHighlight, tail) >= ANCHOR_MIN_SIMILARITY ||
        characterBigramOverlap(normHighlight, normBlock) >= ANCHOR_MIN_SIMILARITY
}

internal fun scoreQuoteContextMatch(
    blockText: String,
    highlightText: String?,
    textBefore: String?,
    textAfter: String?,
): Pair<Int, Int>? {
    val normHighlight = highlightText?.let(::normalizeAnchorText).orEmpty()
    if (normHighlight.isEmpty()) return null
    val normBlock = normalizeAnchorText(blockText)
    if (normBlock.isEmpty()) return null

    // Prefer exact normalized highlight substring match inside the candidate block.
    val matchIdx = normBlock.indexOf(normHighlight)
    val foundIdx: Int
    var score: Int
    if (matchIdx >= 0) {
        foundIdx = matchIdx
        score = 100
    } else {
        val probeLen = minOf(normHighlight.length, 24)
        if (probeLen < 6) return null
        val probe = normHighlight.substring(0, probeLen)
        val prefixIdx = normBlock.indexOf(probe)
        if (prefixIdx >= 0) {
            foundIdx = prefixIdx
            score = 60
        } else {
            val overlap = characterBigramOverlap(normHighlight, normBlock)
            if (overlap < 0.60) return null
            return (overlap * 50.0).toInt() to 0
        }
    }

    val normBefore = textBefore?.let(::normalizeAnchorText).orEmpty()
    if (normBefore.isNotEmpty()) {
        val beforeTail = normBefore.takeLast(minOf(normBefore.length, 24))
        val sliceStart = (foundIdx - beforeTail.length - 8).coerceAtLeast(0)
        val windowBefore = normBlock.substring(sliceStart, foundIdx)
        if (windowBefore.contains(beforeTail) ||
            beforeTail.endsWith(windowBefore.takeLast(minOf(windowBefore.length, 12)).ifEmpty { "\u0000" })
        ) {
            score += 40
        }
    }

    val normAfter = textAfter?.let(::normalizeAnchorText).orEmpty()
    if (normAfter.isNotEmpty()) {
        val afterHead = normAfter.take(minOf(normAfter.length, 24))
        val matchEnd = (foundIdx + normHighlight.length).coerceAtMost(normBlock.length)
        val sliceEnd = (matchEnd + afterHead.length + 8).coerceAtMost(normBlock.length)
        val windowAfter = normBlock.substring(matchEnd, sliceEnd)
        if (windowAfter.contains(afterHead) || afterHead.startsWith(windowAfter.take(minOf(windowAfter.length, 12)).ifEmpty { "\u0000" })) {
            score += 40
        }
    }

    val approxRawOffset = mapNormalizedOffsetToRaw(blockText, foundIdx)
    return score to approxRawOffset
}

private const val ANCHOR_MIN_SIMILARITY = 0.45

private fun characterBigramOverlap(
    needle: String,
    haystack: String,
): Double {
    if (needle.length < 2 || haystack.length < 2) {
        return if (needle.isNotEmpty() && haystack.contains(needle)) 1.0 else 0.0
    }
    val needleBigrams = HashSet<Int>(needle.length)
    for (i in 0 until needle.length - 1) {
        needleBigrams.add((needle[i].code shl 16) or needle[i + 1].code)
    }
    if (needleBigrams.isEmpty()) return 0.0
    var hits = 0
    val matched = HashSet<Int>(needleBigrams.size)
    for (i in 0 until haystack.length - 1) {
        val bg = (haystack[i].code shl 16) or haystack[i + 1].code
        if (bg in needleBigrams && matched.add(bg)) {
            hits++
        }
    }
    return hits.toDouble() / needleBigrams.size.toDouble()
}

private fun mapNormalizedOffsetToRaw(
    raw: String,
    normalizedOffset: Int,
): Int {
    if (normalizedOffset <= 0 || raw.isEmpty()) return 0
    var normPos = 0
    var lastWasSpace = true
    for (i in raw.indices) {
        val ch = raw[i]
        if (ch.isWhitespace()) {
            if (!lastWasSpace) {
                if (normPos >= normalizedOffset) return clampUtf16Offset(raw, i)
                normPos++
                lastWasSpace = true
            }
        } else {
            if (normPos >= normalizedOffset) return clampUtf16Offset(raw, i)
            normPos++
            lastWasSpace = false
        }
    }
    return raw.length
}

internal fun resolveAnchorInChapter(
    chapter: BookIrChapter,
    locator: LocatorData,
    hasSynthesizedHeading: Boolean,
    chapterStartLine: Int,
    chapterEndLineExclusive: Int,
): DurableAnchorResolution? {
    val chapterSpan = (chapterEndLineExclusive - chapterStartLine).coerceAtLeast(1)
    var slot = if (hasSynthesizedHeading) 1 else 0
    val slotByBlockIndex = IntArray(chapter.blocks.size)
    val textByBlockIndex = arrayOfNulls<String>(chapter.blocks.size)
    val idByBlockIndex = arrayOfNulls<String>(chapter.blocks.size)

    for (i in chapter.blocks.indices) {
        val block = chapter.blocks[i]
        slotByBlockIndex[i] = slot
        textByBlockIndex[i] = extractIrBlockSourceText(block)
        idByBlockIndex[i] = extractIrBlockAnchorId(block)
        if (isVisibleIrBlock(block)) {
            slot++
        }
    }
    val totalSlots = slot.coerceAtLeast(1)

    fun toVirtualLine(localSlot: Int): Int =
        (chapterStartLine + ((localSlot.toLong() * chapterSpan) / totalSlots).toInt())
            .coerceIn(chapterStartLine, (chapterEndLineExclusive - 1).coerceAtLeast(chapterStartLine))

    val rawOffset = locator.utf16Offset ?: locator.position ?: 0
    val targetBlockId = locator.blockId?.takeIf { it.isNotBlank() }

    // Priority 1: chapterIndex + blockId + utf16Offset (with snippet verification).
    if (targetBlockId != null) {
        val matchedIdx = idByBlockIndex.indexOfFirst { it == targetBlockId }
        if (matchedIdx >= 0) {
            val text = textByBlockIndex[matchedIdx].orEmpty()
            if (isAnchorSnippetCompatible(text, rawOffset, locator.highlightText)) {
                return DurableAnchorResolution(
                    chapterIndex = chapter.chapterIndex,
                    blockIndex = matchedIdx,
                    blockId = targetBlockId,
                    utf16Offset = clampUtf16Offset(text, rawOffset),
                    virtualLineIndex = toVirtualLine(slotByBlockIndex[matchedIdx]),
                    matchKind = AnchorMatchKind.BLOCK_ID,
                )
            }
        }
    }

    // Priority 2: chapterIndex + blockIndex + utf16Offset (with snippet verification).
    val targetBlockIndex = locator.blockIndex
    if (targetBlockIndex != null && targetBlockIndex in chapter.blocks.indices) {
        val text = textByBlockIndex[targetBlockIndex].orEmpty()
        if (isAnchorSnippetCompatible(text, rawOffset, locator.highlightText)) {
            return DurableAnchorResolution(
                chapterIndex = chapter.chapterIndex,
                blockIndex = targetBlockIndex,
                blockId = idByBlockIndex[targetBlockIndex].orEmpty(),
                utf16Offset = clampUtf16Offset(text, rawOffset),
                virtualLineIndex = toVirtualLine(slotByBlockIndex[targetBlockIndex]),
                matchKind = AnchorMatchKind.BLOCK_INDEX,
            )
        }
    }

    // Priority 3: quote-context fallback inside the same chapter (handles parser renumbering).
    var bestIdx = -1
    var bestScore = 0
    var bestOffset = 0
    for (i in chapter.blocks.indices) {
        val text = textByBlockIndex[i].orEmpty()
        if (text.isEmpty()) continue
        val scored =
            scoreQuoteContextMatch(
                blockText = text,
                highlightText = locator.highlightText,
                textBefore = locator.textBefore,
                textAfter = locator.textAfter,
            ) ?: continue
        val (score, offset) = scored
        val better =
            score > bestScore ||
                (
                    score == bestScore &&
                        bestIdx >= 0 &&
                        targetBlockIndex != null &&
                        kotlin.math.abs(i - targetBlockIndex) < kotlin.math.abs(bestIdx - targetBlockIndex)
                )
        if (better) {
            bestIdx = i
            bestScore = score
            bestOffset = offset
        }
    }
    if (bestIdx >= 0 && bestScore >= 50) {
        return DurableAnchorResolution(
            chapterIndex = chapter.chapterIndex,
            blockIndex = bestIdx,
            blockId = idByBlockIndex[bestIdx].orEmpty(),
            utf16Offset = bestOffset,
            virtualLineIndex = toVirtualLine(slotByBlockIndex[bestIdx]),
            matchKind = AnchorMatchKind.QUOTE_CONTEXT,
        )
    }

    return null
}

private fun extractIrBlockAnchorId(block: IrBlock): String =
    when (block) {
        is IrBlock.Heading -> block.id
        is IrBlock.Paragraph -> block.id
        is IrBlock.BlockQuote -> block.id
        is IrBlock.ListItem -> block.id
        is IrBlock.CodeBlock -> block.id
        is IrBlock.Image -> block.id
        is IrBlock.Table -> block.id
        is IrBlock.Svg -> block.id
        is IrBlock.Math -> block.id
        is IrBlock.Footnote -> block.id
        IrBlock.ThematicBreak, IrBlock.PageBreak -> ""
    }

private fun extractIrBlockSourceText(block: IrBlock): String =
    when (block) {
        is IrBlock.Heading -> flattenIrInlines(block.inlines).first.trim()
        is IrBlock.Paragraph -> flattenIrInlines(block.inlines).first
        is IrBlock.BlockQuote -> flattenIrInlines(block.inlines).first
        is IrBlock.ListItem -> flattenIrInlines(block.inlines).first
        is IrBlock.Footnote -> flattenIrInlines(block.inlines).first
        is IrBlock.CodeBlock -> block.code
        is IrBlock.Image -> block.caption.ifBlank { block.alt }
        is IrBlock.Table -> block.plainRows.joinToString("\n") { it.joinToString(" | ") }
        is IrBlock.Svg -> block.alt
        is IrBlock.Math -> block.source
        IrBlock.ThematicBreak, IrBlock.PageBreak -> ""
    }

private fun isVisibleIrBlock(block: IrBlock): Boolean =
    when (block) {
        is IrBlock.Heading -> flattenIrInlines(block.inlines).first.isNotBlank()
        is IrBlock.Paragraph -> flattenIrInlines(block.inlines).first.isNotBlank()
        is IrBlock.BlockQuote -> flattenIrInlines(block.inlines).first.isNotBlank()
        is IrBlock.ListItem -> flattenIrInlines(block.inlines).first.isNotBlank()
        is IrBlock.Footnote -> flattenIrInlines(block.inlines).first.isNotBlank()
        is IrBlock.CodeBlock -> block.code.isNotBlank()
        is IrBlock.Table -> block.rows.isNotEmpty()
        is IrBlock.Image -> block.resourcePath.isNotBlank()
        is IrBlock.Svg -> block.svgXml.isNotBlank()
        is IrBlock.Math -> block.source.isNotBlank()
        IrBlock.ThematicBreak, IrBlock.PageBreak -> true
    }

private fun IrBlock.Table.toRichTextTableRows(headerRec: IrTableHeaderRecord?): List<List<TextTableCell>> {
    val cellHeaderMap =
        headerRec?.cells?.associateBy { it.rowIndex to it.colIndex }
    return rows.mapIndexed { rowIdx, row ->
        row.cells.mapIndexed { colIdx, cell ->
            val (text, spans) = flattenIrInlines(cell.inlines)
            val meta = cellHeaderMap?.get(rowIdx to colIdx)
            val isHdr =
                when {
                    meta != null -> meta.isHeader
                    headerRec != null -> false
                    else -> row.isHeader
                }
            val scope = meta?.scope ?: IrTableHeaderScope.NONE
            TextTableCell(
                text = text,
                spans = spans,
                align = cell.align,
                isHeader = isHdr,
                headerScope = scope,
                colSpan = cell.colSpan.coerceAtLeast(1),
                rowSpan = cell.rowSpan.coerceAtLeast(1),
            )
        }
    }
}
