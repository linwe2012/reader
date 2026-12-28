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
import com.linleon.reader.model.IrMathFormat
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.flattenIrInlines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.nio.charset.StandardCharsets

/** Result of opening a book via the Rust Book IR engine. */
sealed interface NativeIrOpenOutcome {
    data class Ready(
        val session: NativeBookIrSession,
        val analyzedBook: AnalyzedTextBook,
        val manifest: BookIrManifest,
    ) : NativeIrOpenOutcome

    data class FallbackToWebView(
        val reason: IrFallbackReason,
        val detail: String,
    ) : NativeIrOpenOutcome
}

/**
 * Manages a live Rust book handle (`libreader_ir.so`), decodes RBIR chapters into the native
 * Compose/Canvas `AnalyzedTextBook` pipeline, and lazily decodes/caches embedded images,
 * `resvg`-rasterized SVGs, and themed MathML/LaTeX equation bitmaps.
 */
class NativeBookIrSession private constructor(
    private var handle: Long,
    val manifest: BookIrManifest,
    val format: BookFormat,
) : Closeable {
    private val imageCache =
        object : LruCache<String, Bitmap>(IMAGE_CACHE_BYTES) {
            override fun sizeOf(
                key: String,
                value: Bitmap,
            ): Int = value.allocationByteCount
        }

    @Volatile
    private var closed = false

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
        }
    }

    companion object {
        private const val IMAGE_CACHE_BYTES = 24 * 1024 * 1024 // 24 MB LRU
        private const val MAX_IMAGE_DIM_PX = 1600
        private const val MAX_PARAGRAPH_CHARS = 1200
        private const val DEFAULT_INK_ARGB = 0xFF1A1A1A.toInt()
        private const val DEFAULT_MAX_TABLE_COLUMNS = 5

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

        /**
         * Opens [filePath] in the Rust IR engine with capability negotiation and builds a
         * ready-to-render [AnalyzedTextBook].
         * In [BookRenderEngineMode.AUTO], returns [NativeIrOpenOutcome.FallbackToWebView] whenever
         * the Rust parser flags a layout unsupported by the negotiated capabilities.
         */
        suspend fun open(
            filePath: String,
            format: BookFormat,
            mode: BookRenderEngineMode,
            supportsSvg: Boolean = true,
            supportsMath: Boolean = true,
            maxTableColumns: Int = DEFAULT_MAX_TABLE_COLUMNS,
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
                    val manifestBytes = NativeBookIrBridge.nativeGetManifest(handle)
                    val manifest =
                        manifestBytes
                            ?.let { BookIrBinaryCodec.decodeManifest(it).getOrNull() }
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

                    val decodedChapters = ArrayList<BookIrChapter>(manifest.chapters.size)
                    for (chRef in manifest.chapters) {
                        coroutineContext.ensureActive()
                        val chBytes = NativeBookIrBridge.nativeLoadChapter(handle, chRef.index)
                        if (chBytes == null) {
                            return@withContext NativeIrOpenOutcome.FallbackToWebView(
                                reason = IrFallbackReason.PARSE_ERROR,
                                detail = "Failed to load chapter ${chRef.index} (${chRef.href})",
                            )
                        }
                        val ch = BookIrBinaryCodec.decodeChapter(chBytes).getOrNull()
                        if (ch == null) {
                            return@withContext NativeIrOpenOutcome.FallbackToWebView(
                                reason = IrFallbackReason.PARSE_ERROR,
                                detail = "Failed to decode chapter ${chRef.index} (${chRef.href})",
                            )
                        }
                        if (ch.fallbackReason.requiresFallback && mode == BookRenderEngineMode.AUTO) {
                            return@withContext NativeIrOpenOutcome.FallbackToWebView(
                                reason = ch.fallbackReason,
                                detail = ch.fallbackDetail.ifBlank { "Complex chapter layout detected" },
                            )
                        }
                        decodedChapters += ch
                    }

                    val analyzed = buildAnalyzedTextBook(manifest, decodedChapters)
                    if (analyzed.blocks.isEmpty()) {
                        return@withContext NativeIrOpenOutcome.FallbackToWebView(
                            reason = IrFallbackReason.PARSE_ERROR,
                            detail = "No renderable blocks extracted",
                        )
                    }

                    val session = NativeBookIrSession(handle, manifest, format)
                    committed = true
                    NativeIrOpenOutcome.Ready(
                        session = session,
                        analyzedBook = analyzed,
                        manifest = manifest,
                    )
                } finally {
                    if (!committed) {
                        NativeBookIrBridge.nativeCloseBook(handle)
                    }
                }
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
                                        val end = minOf(text.length, start + MAX_PARAGRAPH_CHARS)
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
