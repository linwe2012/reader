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
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.flattenIrInlines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable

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
 * Compose/Canvas `AnalyzedTextBook` pipeline, and lazily decodes/caches embedded images.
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

    /** Loads and decodes an embedded book image (EPUB/AZW3/MOBI) with bounded LRU caching. */
    suspend fun loadBitmap(resourcePath: String): Bitmap? {
        if (closed || resourcePath.isBlank()) return null
        imageCache.get(resourcePath)?.let { return it }
        return withContext(Dispatchers.IO) {
            if (closed) return@withContext null
            val bytes =
                synchronized(this@NativeBookIrSession) {
                    if (closed || handle == 0L) null else NativeBookIrBridge.nativeLoadResource(handle, resourcePath)
                } ?: return@withContext null
            val decoded = decodeSampledBitmap(bytes, maxDimPx = MAX_IMAGE_DIM_PX) ?: return@withContext null
            imageCache.put(resourcePath, decoded)
            decoded
        }
    }

    /** Synchronous cache lookup for procedural Canvas/Bitmap page-turn renderers. */
    fun getCachedBitmap(resourcePath: String): Bitmap? = if (closed || resourcePath.isBlank()) null else imageCache.get(resourcePath)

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

        /**
         * Opens [filePath] in the Rust IR engine and builds a ready-to-render [AnalyzedTextBook].
         * In [BookRenderEngineMode.AUTO], returns [NativeIrOpenOutcome.FallbackToWebView] whenever
         * the Rust parser flags a complex layout (FixedLayout, MathML, ComplexSvg, ComplexTable, DRM).
         */
        suspend fun open(
            filePath: String,
            format: BookFormat,
            mode: BookRenderEngineMode,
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

                val handle = NativeBookIrBridge.nativeOpenBook(filePath, format.extension)
                if (handle == 0L) {
                    val err = NativeBookIrBridge.nativeLastError().ifBlank { "Rust parser failed to open file" }
                    return@withContext NativeIrOpenOutcome.FallbackToWebView(
                        reason = IrFallbackReason.PARSE_ERROR,
                        detail = err,
                    )
                }

                val manifestBytes = NativeBookIrBridge.nativeGetManifest(handle)
                val manifest =
                    manifestBytes
                        ?.let { BookIrBinaryCodec.decodeManifest(it).getOrNull() }
                if (manifest == null) {
                    NativeBookIrBridge.nativeCloseBook(handle)
                    return@withContext NativeIrOpenOutcome.FallbackToWebView(
                        reason = IrFallbackReason.PARSE_ERROR,
                        detail = "Failed to decode RBIR manifest",
                    )
                }

                if (manifest.fallbackReason.requiresFallback &&
                    (mode == BookRenderEngineMode.AUTO || manifest.fallbackReason == IrFallbackReason.DRM_ENCRYPTED)
                ) {
                    NativeBookIrBridge.nativeCloseBook(handle)
                    return@withContext NativeIrOpenOutcome.FallbackToWebView(
                        reason = manifest.fallbackReason,
                        detail = manifest.fallbackDetail,
                    )
                }

                if (manifest.chapters.isEmpty()) {
                    NativeBookIrBridge.nativeCloseBook(handle)
                    return@withContext NativeIrOpenOutcome.FallbackToWebView(
                        reason = IrFallbackReason.PARSE_ERROR,
                        detail = "No readable chapters found in IR manifest",
                    )
                }

                val decodedChapters = ArrayList<BookIrChapter>(manifest.chapters.size)
                for (chRef in manifest.chapters) {
                    val chBytes = NativeBookIrBridge.nativeLoadChapter(handle, chRef.index) ?: continue
                    val ch = BookIrBinaryCodec.decodeChapter(chBytes).getOrNull() ?: continue
                    if (ch.fallbackReason.requiresFallback && mode == BookRenderEngineMode.AUTO) {
                        NativeBookIrBridge.nativeCloseBook(handle)
                        return@withContext NativeIrOpenOutcome.FallbackToWebView(
                            reason = ch.fallbackReason,
                            detail = ch.fallbackDetail.ifBlank { "Complex chapter layout detected" },
                        )
                    }
                    decodedChapters += ch
                }

                val analyzed = buildAnalyzedTextBook(manifest, decodedChapters)
                if (analyzed.blocks.isEmpty()) {
                    NativeBookIrBridge.nativeCloseBook(handle)
                    return@withContext NativeIrOpenOutcome.FallbackToWebView(
                        reason = IrFallbackReason.PARSE_ERROR,
                        detail = "No renderable blocks extracted",
                    )
                }

                val session = NativeBookIrSession(handle, manifest, format)
                NativeIrOpenOutcome.Ready(
                    session = session,
                    analyzedBook = analyzed,
                    manifest = manifest,
                )
            }

        internal fun buildAnalyzedTextBook(
            manifest: BookIrManifest,
            chapters: List<BookIrChapter>,
        ): AnalyzedTextBook {
            val rawBlocks = mutableListOf<TextBlock>()
            val headings = mutableListOf<DetectedHeading>()
            val chapterStartLine = HashMap<Int, Int>(chapters.size)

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
                        is TextBlock.ThematicBreak -> block.copy(progression = prog)
                    }
                }

            val tocItems =
                if (manifest.toc.isNotEmpty()) {
                    manifest.toc.mapNotNull { node ->
                        val startLine = chapterStartLine[node.chapterIndex] ?: return@mapNotNull null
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
