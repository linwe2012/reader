package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.LruCache
import com.linleon.reader.feature.reader.AnnotationKind
import com.linleon.reader.feature.reader.TextInlineAnnotation
import com.linleon.reader.feature.reader.style.drawReaderPaperBackground
import com.linleon.reader.feature.reader.text.ChineseScriptConverter
import com.linleon.reader.feature.reader.text.RenderedPage
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.IrTextSpan
import com.linleon.reader.model.TextAlignment
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Immutable visual configuration key used to invalidate cached page bitmaps on any style change. */
data class PageBitmapRenderConfig(
    val backgroundArgb: Int,
    val textArgb: Int,
    val accentArgb: Int,
    val codeBgArgb: Int,
    val highlightArgb: Int,
    val fontFamilyName: String,
    val customFontPath: String?,
    val fontSizePx: Float,
    val fontWeight: Int,
    val lineHeightMultiplier: Float,
    val paragraphGapPx: Float,
    val letterSpacingEm: Float,
    val horizontalMarginPx: Float,
    val verticalMarginPx: Float,
    val safeLeftPx: Float,
    val safeTopPx: Float,
    val safeRightPx: Float,
    val safeBottomPx: Float,
    val textAlignment: TextAlignment,
    val headingBold: Boolean,
    val headingSizeScale: Float,
    val chapterTitleTopMarginLines: Float,
    val chapterTitleBottomMarginLines: Float,
    val chineseScriptMode: ChineseScriptMode,
    val showFooterBar: Boolean,
    val showFooterChapter: Boolean,
    val showFooterProgress: Boolean,
    val showFooterPageNumber: Boolean,
    val showFooterSeparator: Boolean,
    val footerHeightPx: Float,
    val annotationsVersion: Int,
    val backgroundTexture: BackgroundTexture = BackgroundTexture.NONE,
    val textureIntensity: Float = 0.45f,
    val isDark: Boolean = false,
    val customTexturePath: String? = null,
    val customTextureTileRepeat: Boolean = true,
)

/**
 * Offscreen exact-viewport [Bitmap] pool (`ARGB_8888`, 5-slot LRU) rendering [RenderedPage]
 * content via Android [StaticLayout] on [Dispatchers.Default].
 */
internal class TextPageBitmapCache {
    private val cache = LruCache<Int, Bitmap>(5)
    private var widthPx: Int = 0
    private var heightPx: Int = 0
    private var activeConfig: PageBitmapRenderConfig? = null
    private var activePagesRef: List<RenderedPage>? = null

    @Volatile
    var renderGeneration: Long = 0L
        private set

    @Synchronized
    fun configure(
        width: Int,
        height: Int,
        config: PageBitmapRenderConfig,
        pages: List<RenderedPage>,
    ) {
        if (width <= 0 || height <= 0) return
        if (width != widthPx || height != heightPx || config != activeConfig || pages !== activePagesRef) {
            widthPx = width
            heightPx = height
            activeConfig = config
            activePagesRef = pages
            cache.evictAll()
            renderGeneration++
        }
    }

    @Synchronized
    fun getCached(pageIndex: Int): Bitmap? = cache.get(pageIndex)

    @Synchronized
    fun evictAll() {
        cache.evictAll()
        renderGeneration++
    }

    suspend fun ensurePage(
        pageIndex: Int,
        pages: List<RenderedPage>,
        config: PageBitmapRenderConfig,
        chapterTitleProvider: (Int) -> String,
        footerRightProvider: (Int) -> String,
        annotationsByLine: Map<Int, List<TextInlineAnnotation>>,
    ): Bitmap? {
        if (pages.isEmpty()) return null
        val safeIdx = pageIndex.coerceIn(0, pages.lastIndex)
        getCached(safeIdx)?.let { return it }

        val w = widthPx
        val h = heightPx
        if (w <= 0 || h <= 0) return null

        val page = pages[safeIdx]
        val chapterTitle = if (config.showFooterBar && config.showFooterChapter) chapterTitleProvider(safeIdx) else ""
        val footerRight = if (config.showFooterBar) footerRightProvider(safeIdx) else ""

        return withContext(Dispatchers.Default) {
            getCached(safeIdx)?.let { return@withContext it }
            val bmp =
                renderPageBitmap(
                    page = page,
                    widthPx = w,
                    heightPx = h,
                    config = config,
                    chapterTitle = chapterTitle,
                    footerRight = footerRight,
                    annotationsByLine = annotationsByLine,
                )
            synchronized(this@TextPageBitmapCache) {
                if (widthPx == w && heightPx == h && activeConfig == config && activePagesRef === pages) {
                    cache.put(safeIdx, bmp)
                }
            }
            bmp
        }
    }

    private fun renderPageBitmap(
        page: RenderedPage,
        widthPx: Int,
        heightPx: Int,
        config: PageBitmapRenderConfig,
        chapterTitle: String,
        footerRight: String,
        annotationsByLine: Map<Int, List<TextInlineAnnotation>>,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. Theme paper fill + active procedural or custom background texture.
        drawReaderPaperBackground(
            canvas = canvas,
            width = widthPx.toFloat(),
            height = heightPx.toFloat(),
            baseColorArgb = config.backgroundArgb,
            texture = config.backgroundTexture,
            intensity = config.textureIntensity,
            isDark = config.isDark,
            customTexturePath = config.customTexturePath,
            customTextureTileRepeat = config.customTextureTileRepeat,
        )

        val baseTypeface = resolveTypeface(config.fontFamilyName, config.customFontPath, config.fontWeight, italic = false)
        val boldTypeface = resolveTypeface(config.fontFamilyName, config.customFontPath, max(700, config.fontWeight), italic = false)
        val italicTypeface = resolveTypeface(config.fontFamilyName, config.customFontPath, config.fontWeight, italic = true)

        val bodyPaint =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = config.textArgb
                textSize = config.fontSizePx
                typeface = baseTypeface
                letterSpacing = config.letterSpacingEm
            }

        val left = config.safeLeftPx + config.horizontalMarginPx
        val right = widthPx - config.safeRightPx - config.horizontalMarginPx
        val contentW = (right - left).roundToInt().coerceAtLeast(64)
        val topStart = config.safeTopPx + config.verticalMarginPx
        val footerReserve = if (config.showFooterBar) config.footerHeightPx else 0f
        val contentBottom = (heightPx - config.safeBottomPx - config.verticalMarginPx - footerReserve).coerceAtLeast(topStart + 64f)

        val layoutAlign =
            when (config.textAlignment) {
                TextAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                TextAlignment.END -> Layout.Alignment.ALIGN_OPPOSITE
                TextAlignment.START, TextAlignment.JUSTIFIED -> Layout.Alignment.ALIGN_NORMAL
            }
        val useJustification =
            config.textAlignment == TextAlignment.JUSTIFIED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

        val bodyLineHeightPx = (config.fontSizePx * config.lineHeightMultiplier).coerceAtLeast(16f)
        var cursorY = topStart

        val codeBgPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = config.codeBgArgb
            }
        val dividerPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(90, Color.red(config.accentArgb), Color.green(config.accentArgb), Color.blue(config.accentArgb))
                strokeWidth = max(1f, widthPx * 0.0018f)
            }

        for ((idx, block) in page.blocks.withIndex()) {
            if (cursorY >= contentBottom) break
            if (idx > 0) cursorY += config.paragraphGapPx

            val lineAnnotations = annotationsByLine[block.lineIndex].orEmpty()
            when (block) {
                is TextBlock.Heading -> {
                    val scale = headingScaleForLevel(block.level, config.headingSizeScale)
                    val headingPaint =
                        TextPaint(bodyPaint).apply {
                            textSize = config.fontSizePx * scale
                            typeface = if (config.headingBold) boldTypeface else baseTypeface
                        }
                    cursorY += bodyLineHeightPx * config.chapterTitleTopMarginLines
                    val text = convertAndDecorate(block.text, block.spans, config.chineseScriptMode, lineAnnotations, config.highlightArgb)
                    val layout = buildStaticLayout(text, headingPaint, contentW, layoutAlign, 1.28f, justify = false)
                    canvas.save()
                    canvas.translate(left, cursorY)
                    layout.draw(canvas)
                    canvas.restore()
                    cursorY += layout.height + bodyLineHeightPx * config.chapterTitleBottomMarginLines
                }
                is TextBlock.Paragraph -> {
                    val text = convertAndDecorate(block.text, block.spans, config.chineseScriptMode, lineAnnotations, config.highlightArgb)
                    val layout =
                        buildStaticLayout(
                            text = text,
                            paint = bodyPaint,
                            width = contentW,
                            align = layoutAlign,
                            lineMult = config.lineHeightMultiplier,
                            justify = useJustification,
                        )
                    canvas.save()
                    canvas.translate(left, cursorY)
                    layout.draw(canvas)
                    canvas.restore()
                    cursorY += layout.height
                }
                is TextBlock.ListItem -> {
                    val indent = config.fontSizePx * 1.15f
                    canvas.drawText(block.marker, left + config.fontSizePx * 0.25f, cursorY + config.fontSizePx, bodyPaint)
                    val text = convertAndDecorate(block.text, block.spans, config.chineseScriptMode, lineAnnotations, config.highlightArgb)
                    val itemW = (contentW - indent.roundToInt()).coerceAtLeast(48)
                    val layout =
                        buildStaticLayout(text, bodyPaint, itemW, layoutAlign, config.lineHeightMultiplier, justify = useJustification)
                    canvas.save()
                    canvas.translate(left + indent, cursorY)
                    layout.draw(canvas)
                    canvas.restore()
                    cursorY += layout.height
                }
                is TextBlock.BlockQuote -> {
                    val indent = config.fontSizePx * 0.9f
                    val quotePaint =
                        TextPaint(bodyPaint).apply {
                            color = config.accentArgb
                            typeface = italicTypeface
                        }
                    val text = convertAndDecorate(block.text, block.spans, config.chineseScriptMode, lineAnnotations, config.highlightArgb)
                    val quoteW = (contentW - indent.roundToInt()).coerceAtLeast(48)
                    val layout = buildStaticLayout(text, quotePaint, quoteW, layoutAlign, config.lineHeightMultiplier, justify = false)
                    canvas.save()
                    canvas.translate(left + indent, cursorY)
                    layout.draw(canvas)
                    canvas.restore()
                    cursorY += layout.height
                }
                is TextBlock.CodeBlock -> {
                    val codePaint =
                        TextPaint(bodyPaint).apply {
                            typeface = Typeface.MONOSPACE
                            textSize = config.fontSizePx * 0.86f
                        }
                    val pad = config.fontSizePx * 0.55f
                    val codeW = (contentW - (pad * 2f).roundToInt()).coerceAtLeast(48)
                    val layout = buildStaticLayout(block.code, codePaint, codeW, Layout.Alignment.ALIGN_NORMAL, 1.25f, justify = false)
                    val rect = RectF(left, cursorY, right, cursorY + layout.height + pad * 2f)
                    canvas.drawRoundRect(rect, 12f, 12f, codeBgPaint)
                    canvas.save()
                    canvas.translate(left + pad, cursorY + pad)
                    layout.draw(canvas)
                    canvas.restore()
                    cursorY += layout.height + pad * 2f
                }
                is TextBlock.Image -> {
                    val boxH = (bodyLineHeightPx * 5.5f).coerceAtMost((contentBottom - cursorY).coerceAtLeast(bodyLineHeightPx * 2f))
                    val rect = RectF(left, cursorY, right, cursorY + boxH)
                    canvas.drawRoundRect(rect, 14f, 14f, codeBgPaint)
                    val label = block.caption.ifBlank { block.alt }.ifBlank { "Image" }
                    val labelPaint =
                        TextPaint(bodyPaint).apply {
                            color = config.accentArgb
                            textSize = config.fontSizePx * 0.82f
                        }
                    val lw = labelPaint.measureText(label)
                    canvas.drawText(label, left + ((contentW - lw) * 0.5f).coerceAtLeast(8f), cursorY + boxH * 0.54f, labelPaint)
                    cursorY += boxH
                }
                is TextBlock.Table -> {
                    val tablePaint = TextPaint(bodyPaint).apply { textSize = config.fontSizePx * 0.88f }
                    val joined = block.rows.joinToString("\n") { it.joinToString("  |  ") }
                    val layout = buildStaticLayout(joined, tablePaint, contentW, Layout.Alignment.ALIGN_NORMAL, 1.3f, justify = false)
                    canvas.save()
                    canvas.translate(left, cursorY)
                    layout.draw(canvas)
                    canvas.restore()
                    cursorY += layout.height
                }
                is TextBlock.ThematicBreak -> {
                    val lineY = cursorY + bodyLineHeightPx * 0.4f
                    canvas.drawLine(left, lineY, right, lineY, dividerPaint)
                    cursorY += bodyLineHeightPx * 0.8f
                }
            }
        }

        // 2. Render subtle reader footer bar matching Compose footer.
        if (config.showFooterBar && (chapterTitle.isNotBlank() || footerRight.isNotBlank() || config.showFooterSeparator)) {
            val footerTop = heightPx - config.safeBottomPx - config.verticalMarginPx - config.footerHeightPx
            val subtleColor =
                Color.argb(140, Color.red(config.textArgb), Color.green(config.textArgb), Color.blue(config.textArgb))
            if (config.showFooterSeparator) {
                val sepPaint =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(42, Color.red(config.textArgb), Color.green(config.textArgb), Color.blue(config.textArgb))
                        strokeWidth = max(1f, widthPx * 0.0014f)
                    }
                canvas.drawLine(left, footerTop, right, footerTop, sepPaint)
            }
            val footerPaint =
                TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = subtleColor
                    textSize = (config.fontSizePx * 0.68f).coerceIn(22f, 36f)
                    typeface = Typeface.SANS_SERIF
                }
            val baselineY = heightPx - config.safeBottomPx - config.verticalMarginPx - footerPaint.descent()
            if (chapterTitle.isNotBlank()) {
                val maxTitleW = (right - left) * 0.62f
                val clippedTitle = ellipsizeText(chapterTitle, footerPaint, maxTitleW)
                canvas.drawText(clippedTitle, left, baselineY, footerPaint)
            }
            if (footerRight.isNotBlank()) {
                val rw = footerPaint.measureText(footerRight)
                canvas.drawText(footerRight, (right - rw).coerceAtLeast(left), baselineY, footerPaint)
            }
        }

        return bitmap
    }

    private fun convertAndDecorate(
        rawText: String,
        irSpans: List<IrTextSpan>,
        scriptMode: ChineseScriptMode,
        annotations: List<TextInlineAnnotation>,
        highlightArgb: Int,
    ): CharSequence {
        val converted = ChineseScriptConverter.convert(rawText, scriptMode)
        if (annotations.isEmpty() && irSpans.isEmpty()) return converted
        val ssb = SpannableStringBuilder(converted)
        for (span in irSpans) {
            val s = span.start.coerceIn(0, converted.length)
            val e = span.end.coerceIn(s, converted.length)
            if (e <= s) continue
            val st = span.style
            if (st.isBold && st.isItalic) {
                ssb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else if (st.isBold) {
                ssb.setSpan(StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else if (st.isItalic) {
                ssb.setSpan(StyleSpan(Typeface.ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (st.isUnderline) {
                ssb.setSpan(UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (st.isStrike) {
                ssb.setSpan(StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (st.isCode) {
                ssb.setSpan(TypefaceSpan("monospace"), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (st.scaleX100 in 50..180 && st.scaleX100 != 100) {
                ssb.setSpan(RelativeSizeSpan(st.scaleX100 / 100f), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        for (ann in annotations) {
            val snippet = ann.text.trim()
            if (snippet.isEmpty()) continue
            var from = 0
            while (true) {
                val start = converted.indexOf(snippet, startIndex = from, ignoreCase = false)
                if (start < 0) break
                val end = (start + snippet.length).coerceAtMost(converted.length)
                if (ann.kind == AnnotationKind.HIGHLIGHT || ann.kind == AnnotationKind.HIGHLIGHT_UNDERLINE ||
                    ann.kind == AnnotationKind.NOTE
                ) {
                    ssb.setSpan(BackgroundColorSpan(highlightArgb), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (ann.kind == AnnotationKind.UNDERLINE || ann.kind == AnnotationKind.HIGHLIGHT_UNDERLINE ||
                    ann.kind == AnnotationKind.NOTE
                ) {
                    ssb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                from = end
            }
        }
        return ssb
    }

    private fun buildStaticLayout(
        text: CharSequence,
        paint: TextPaint,
        width: Int,
        align: Layout.Alignment,
        lineMult: Float,
        justify: Boolean,
    ): StaticLayout {
        val builder =
            StaticLayout.Builder
                .obtain(text, 0, text.length, paint, width)
                .setAlignment(align)
                .setLineSpacing(0f, lineMult)
                .setIncludePad(false)
        if (justify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setJustificationMode(LineBreaker.JUSTIFICATION_MODE_INTER_WORD)
        }
        return builder.build()
    }

    private fun resolveTypeface(
        familyName: String,
        customFontPath: String?,
        weight: Int,
        italic: Boolean,
    ): Typeface {
        val base =
            if (!customFontPath.isNullOrBlank()) {
                runCatching {
                    val file = File(customFontPath)
                    if (file.exists()) Typeface.createFromFile(file) else null
                }.getOrNull()
            } else {
                null
            } ?: when {
                familyName.contains("Sans", ignoreCase = true) -> Typeface.SANS_SERIF
                familyName.contains("Mono", ignoreCase = true) -> Typeface.MONOSPACE
                else -> Typeface.SERIF
            }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Typeface.create(base, weight.coerceIn(100, 900), italic)
        } else {
            val style =
                when {
                    weight >= 600 && italic -> Typeface.BOLD_ITALIC
                    weight >= 600 -> Typeface.BOLD
                    italic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
            Typeface.create(base, style)
        }
    }

    private fun headingScaleForLevel(
        level: Int,
        baseScale: Float,
    ): Float =
        when (level) {
            1 -> (baseScale * 1.13f).coerceAtLeast(1.0f)
            2 -> baseScale
            3 -> (baseScale * 0.90f).coerceAtLeast(1.0f)
            else -> (baseScale * 0.83f).coerceAtLeast(1.0f)
        }

    private fun ellipsizeText(
        text: String,
        paint: TextPaint,
        maxWidth: Float,
    ): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + paint.measureText(ellipsis) > maxWidth) {
            end--
        }
        return text.substring(0, end) + ellipsis
    }
}
