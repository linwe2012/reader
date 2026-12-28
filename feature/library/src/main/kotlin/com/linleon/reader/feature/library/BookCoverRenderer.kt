package com.linleon.reader.feature.library

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.linleon.reader.feature.library.BookCoverPatternsAndMotifs.withAlpha
import com.linleon.reader.model.BookCoverBinding
import com.linleon.reader.model.BookCoverFontStyle
import com.linleon.reader.model.BookCoverFrame
import com.linleon.reader.model.BookCoverMotif
import com.linleon.reader.model.BookCoverMotifPosition
import com.linleon.reader.model.BookCoverMotifSize
import com.linleon.reader.model.BookCoverMotifTint
import com.linleon.reader.model.BookCoverPattern
import com.linleon.reader.model.BookCoverPatternIntensity
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookCoverTextLayout
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Offscreen `android.graphics.Canvas` renderer producing complete, cached customizable covers
 * layered over the existing [CoverMaterialCache] relief shader (`BOOK_CLOTH`, `BINDERY_WEAVE`,
 * `MATTE_BOARD`, `BURNISHED_LEATHER`, `MULBERRY_PAPER`, `GLOSSY_JACKET`).
 *
 * Uses a single shared layout resolver ([resolveLayout]) for both [render] and [renderPbrMasks]
 * so foil masks, deboss masks, and Spot-UV masks align pixel-for-pixel with the drawn cover.
 */
internal object BookCoverRenderer {
    private const val GOLD_LIGHT_BG = 0xFF8C6239.toInt()
    private const val GOLD_DARK_BG = 0xFFE2BE79.toInt()
    private const val TRIBAND_PAPER = 0xFFFAF6EE.toInt()
    private const val TRIBAND_INK = 0xFF1E1B18.toInt()
    private const val VERMILION_SEAL = 0xFFB83B2A.toInt()
    private const val FIELD_NOTES_RULE_RED = 0xFFA54130.toInt()
    private const val SIGNAL_SUN_APRICOT = 0xFFF4B478.toInt()
    private const val RIBBON_LEFT = 0xFFB26B5C.toInt()
    private const val RIBBON_MID = 0xFFC78273.toInt()
    private const val RIBBON_RIGHT = 0xFF9F5D4E.toInt()
    private const val LIGHT_BG_LUMA_THRESHOLD = 0.45f
    private const val DEFAULT_ACCENT_DARK = 0xFF93C5FD.toInt()
    private const val DEFAULT_ACCENT_LIGHT = 0xFF8C6239.toInt()
    private const val MAX_VERTICAL_CJK_GRAPHEMES = 10
    private const val SHORT_LATIN_MAX_CHARS = 26

    fun render(
        request: CoverRenderRequest,
        materialShaderProvider: (isDarkBg: Boolean) -> BitmapShader? = { null },
        includeRelief: Boolean = true,
    ): Bitmap {
        val w = request.widthPx.coerceAtLeast(64)
        val h = request.heightPx.coerceAtLeast(96)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val style = request.style
        val isLightBg = relativeLuminance(request.bgColorArgb) >= LIGHT_BG_LUMA_THRESHOLD
        val accentColor = deriveAccentColor(request.bgColorArgb, isLightBg)

        // 1. Base surface or frosted mesh gradient
        drawBaseBackground(canvas, wf, hf, request.bgColorArgb, accentColor, style.frame)

        // 2. Repeating vector pattern overlay
        val patScale = if (request.compact) wf / 320f else wf / 360f
        BookCoverPatternsAndMotifs.drawPattern(
            canvas = canvas,
            width = wf,
            height = hf,
            pattern = style.pattern,
            intensity = style.patternIntensity,
            placement = style.patternPlacement,
            isLightBg = isLightBg,
            scaleFactor = patScale.coerceAtLeast(0.45f),
        )

        // 3. Existing tactile material relief shader (skipped for pure unlit PBR albedo pass)
        if (includeRelief) {
            drawReliefPass(canvas, wf, hf, request, isLightBg, materialShaderProvider)
        }

        // 4. Decorative frame & finish
        drawFrameLayer(canvas, wf, hf, style.frame, style.binding, request.bgColorArgb, accentColor, isLightBg)

        // 5. Physical book binding silhouette
        drawBindingOverlay(canvas, wf, hf, style.binding, request.bgColorArgb, request.fgColorArgb, isLightBg)

        // 6. Content (Typography + Motif) using shared resolved geometry
        val ctx = CoverDrawContext(canvas, wf, hf, request, accentColor, isLightBg)
        val resolved = resolveLayout(ctx)
        drawResolvedContent(ctx, resolved)

        // 7. Optional dusty-clay hanging bookmark ribbon (always on top of cover & band)
        if (style.showRibbon) {
            drawBookmarkRibbon(canvas, wf, hf, request.compact)
        }

        return bmp
    }

    /**
     * Draws aligned grayscale masks for PBR synthesis (gilt foil, Spot-UV/deboss title ink, blind emboss pattern).
     *
     * Foil purity guarantee: `giltMask` contains ONLY explicit solid-white gilt rules, gold-tinted motifs,
     * and (via `isGiltTextLayout`) gilt title glyphs — never vignette, spine shadows, grain, or leather ribs.
     * When `goldFoilEnabled` is false, `giltMask` is completely transparent.
     */
    internal fun renderPbrMasks(request: CoverRenderRequest): CoverPbrMasks {
        val w = request.widthPx.coerceAtLeast(64)
        val h = request.heightPx.coerceAtLeast(96)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val style = request.style
        val isLightBg = relativeLuminance(request.bgColorArgb) >= LIGHT_BG_LUMA_THRESHOLD
        val accentColor = deriveAccentColor(request.bgColorArgb, isLightBg)

        val giltBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val titleBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val titleCanvas = Canvas(titleBmp)
        val resolved = resolveLayout(CoverDrawContext(titleCanvas, wf, hf, request, accentColor, isLightBg))

        // Draw exact title geometry into titleMask (solid white) for deboss / Spot-UV / gilt text.
        drawTitleOnly(titleCanvas, resolved)

        // Draw ONLY explicit gold foil geometry into giltMask when goldFoilEnabled is true.
        if (style.goldFoilEnabled) {
            val giltCanvas = Canvas(giltBmp)
            val edgeLeft = frameEdgeLeft(wf, style.binding)
            when (style.frame) {
                BookCoverFrame.ORNATE -> drawOrnateFrame(giltCanvas, wf, hf, edgeLeft, Color.WHITE, forMask = true)
                BookCoverFrame.LEATHER -> drawLeatherGiltRules(giltCanvas, wf, hf, edgeLeft, Color.WHITE, forMask = true)
                BookCoverFrame.HAIRLINE -> drawHairlineFrame(giltCanvas, wf, hf, edgeLeft, Color.WHITE, forMask = true)
                else -> Unit
            }
            val motif = resolved.motif
            if (motif != null && style.motifTint == BookCoverMotifTint.GOLD) {
                BookCoverPatternsAndMotifs.drawMotif(
                    canvas = giltCanvas,
                    motif = style.motif,
                    centerX = motif.cx,
                    centerY = motif.cy,
                    sizePx = motif.sizePx,
                    primaryColor = Color.WHITE,
                    accentColor = Color.WHITE,
                    isLightBg = false,
                    tint = BookCoverMotifTint.GOLD,
                    forMask = true,
                )
            }
        }

        val patternBmp =
            if (style.blindEmbossPattern && style.pattern != BookCoverPattern.NONE) {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                    val patScale = if (request.compact) wf / 320f else wf / 360f
                    BookCoverPatternsAndMotifs.drawPattern(
                        canvas = Canvas(bmp),
                        width = wf,
                        height = hf,
                        pattern = style.pattern,
                        intensity = BookCoverPatternIntensity.BOLD,
                        placement = style.patternPlacement,
                        isLightBg = false,
                        scaleFactor = patScale.coerceAtLeast(0.45f),
                    )
                }
            } else {
                null
            }

        val isGiltTextLayout =
            style.goldFoilEnabled &&
                (
                    style.frame == BookCoverFrame.ORNATE ||
                        style.frame == BookCoverFrame.LEATHER ||
                        style.frame == BookCoverFrame.HAIRLINE
                )

        return CoverPbrMasks(
            giltMask = giltBmp,
            titleMask = titleBmp,
            patternMask = patternBmp,
            isGiltTextLayout = isGiltTextLayout,
        )
    }

    internal data class CoverPbrMasks(
        val giltMask: Bitmap,
        val titleMask: Bitmap,
        val patternMask: Bitmap?,
        val isGiltTextLayout: Boolean,
    )

    private data class MotifPlacement(
        val cx: Float,
        val cy: Float,
        val sizePx: Float,
        val primaryColor: Int,
        val isLightBg: Boolean,
    )

    private data class VerticalTitlePlacement(
        val graphemes: List<String>,
        val centerX: Float,
        val startY: Float,
        val stepY: Float,
        val charSizePx: Float,
        val color: Int,
        val slipRect: RectF?,
    )

    private data class HorizontalTitlePlacement(
        val layout: StaticLayout,
        val x: Float,
        val y: Float,
        val text: String,
        val widthPx: Int,
        val sizePx: Float,
        val typeface: Typeface,
        val alignment: Layout.Alignment,
        val maxLines: Int,
        val letterSpacing: Float,
        val deboss: Boolean,
    )

    private data class ResolvedCoverLayout(
        val horizontalTitle: HorizontalTitlePlacement? = null,
        val verticalTitle: VerticalTitlePlacement? = null,
        val motif: MotifPlacement? = null,
        val extraDraw: ((CoverDrawContext) -> Unit)? = null,
    )

    private data class CoverDrawContext(
        val canvas: Canvas,
        val w: Float,
        val h: Float,
        val req: CoverRenderRequest,
        val accent: Int,
        val isLightBg: Boolean,
    ) {
        val style: BookCoverStyle get() = req.style
        val gold: Int get() = if (isLightBg) GOLD_LIGHT_BG else GOLD_DARK_BG
        val isTriband: Boolean get() = style.frame == BookCoverFrame.TRIBAND
        val centerBgIsLight: Boolean get() = if (isTriband) true else isLightBg
        val centerTextColor: Int get() = if (isTriband) TRIBAND_INK else req.fgColorArgb
        val hasMotif: Boolean get() = style.motif != BookCoverMotif.NONE
        val hasAuthor: Boolean get() = req.author.isNotBlank()

        val padLeft: Float
            get() {
                val base =
                    when (style.binding) {
                        BookCoverBinding.STITCHED -> w * 0.16f
                        BookCoverBinding.HARDCOVER -> w * 0.135f
                        BookCoverBinding.FLAT -> w * 0.105f
                    }
                val frameExtra =
                    when (style.frame) {
                        BookCoverFrame.ORNATE, BookCoverFrame.LEATHER -> w * 0.04f
                        BookCoverFrame.HAIRLINE -> w * 0.025f
                        BookCoverFrame.ACCENT_BAR -> w * 0.03f
                        else -> 0f
                    }
                return base + frameExtra
            }

        val padRight: Float
            get() =
                when (style.frame) {
                    BookCoverFrame.ORNATE, BookCoverFrame.LEATHER -> w * 0.12f
                    BookCoverFrame.HAIRLINE -> w * 0.115f
                    else -> w * 0.105f
                }

        val padTop: Float
            get() =
                when (style.frame) {
                    BookCoverFrame.ORNATE, BookCoverFrame.LEATHER -> h * 0.10f
                    BookCoverFrame.HAIRLINE -> h * 0.11f
                    else -> h * 0.085f
                }

        val padBottom: Float get() = padTop

        val contentWidth: Float get() = (w - padLeft - padRight).coerceAtLeast(24f)

        val motifSizePx: Float
            get() {
                val frac =
                    when (style.motifSize) {
                        BookCoverMotifSize.SMALL -> 0.20f
                        BookCoverMotifSize.MEDIUM -> 0.34f
                        BookCoverMotifSize.LARGE -> 0.44f
                    }
                return min(contentWidth * 0.90f, w * frac)
            }

        fun typeface(
            bold: Boolean = false,
            italic: Boolean = false,
        ): Typeface {
            val useSans =
                when (style.fontStyle) {
                    BookCoverFontStyle.SANS -> true
                    BookCoverFontStyle.SERIF -> false
                    BookCoverFontStyle.AUTO -> style.textLayout == BookCoverTextLayout.TOP_SPLIT
                }
            val family = if (useSans) Typeface.SANS_SERIF else Typeface.SERIF
            val tfStyle =
                when {
                    bold && italic -> Typeface.BOLD_ITALIC
                    bold -> Typeface.BOLD
                    italic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
            return Typeface.create(family, tfStyle)
        }
    }

    private fun drawReliefPass(
        canvas: Canvas,
        wf: Float,
        hf: Float,
        request: CoverRenderRequest,
        isLightBg: Boolean,
        materialShaderProvider: (isDarkBg: Boolean) -> BitmapShader?,
    ) {
        val bevelHighlight =
            mixColors(request.bgColorArgb, if (isLightBg) Color.WHITE else request.fgColorArgb, 0.24f)
        val bevelShadow = mixColors(request.bgColorArgb, Color.BLACK, 0.36f)
        val sheenPaint =
            Paint().apply {
                shader =
                    LinearGradient(
                        0f,
                        0f,
                        wf,
                        hf,
                        intArrayOf(
                            withAlpha(bevelHighlight, if (isLightBg) 0.22f else 0.16f),
                            Color.TRANSPARENT,
                            withAlpha(bevelShadow, if (isLightBg) 0.16f else 0.26f),
                        ),
                        floatArrayOf(0f, 0.48f, 1f),
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawRect(0f, 0f, wf, hf, sheenPaint)
        materialShaderProvider(!isLightBg)?.let { shader ->
            val matPaint =
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    this.shader = shader
                }
            canvas.drawRect(0f, 0f, wf, hf, matPaint)
        }
    }

    private fun drawBaseBackground(
        canvas: Canvas,
        w: Float,
        h: Float,
        bgColor: Int,
        accentColor: Int,
        frame: BookCoverFrame,
    ) {
        if (frame != BookCoverFrame.GLASS) {
            canvas.drawColor(bgColor)
            return
        }
        val darker = mixColors(bgColor, Color.BLACK, 0.38f)
        val basePaint =
            Paint().apply {
                shader = LinearGradient(0f, 0f, w, h, bgColor, darker, Shader.TileMode.CLAMP)
            }
        canvas.drawRect(0f, 0f, w, h, basePaint)
        val glowTop =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    RadialGradient(
                        w * 0.18f,
                        h * 0.20f,
                        w * 0.78f,
                        withAlpha(accentColor, 0.55f),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawRect(0f, 0f, w, h, glowTop)
        val glowBottom =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    RadialGradient(
                        w * 0.85f,
                        h * 0.82f,
                        w * 0.72f,
                        withAlpha(darker, 0.75f),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawRect(0f, 0f, w, h, glowBottom)
    }

    private fun frameEdgeLeft(
        w: Float,
        binding: BookCoverBinding,
    ): Float =
        when (binding) {
            BookCoverBinding.STITCHED -> w * 0.13f
            BookCoverBinding.HARDCOVER -> w * 0.10f
            BookCoverBinding.FLAT -> w * 0.065f
        }

    @Suppress("LongParameterList")
    private fun drawFrameLayer(
        canvas: Canvas,
        w: Float,
        h: Float,
        frame: BookCoverFrame,
        binding: BookCoverBinding,
        bgColor: Int,
        accent: Int,
        isLightBg: Boolean,
    ) {
        val gold = if (isLightBg) GOLD_LIGHT_BG else GOLD_DARK_BG
        val edgeLeft = frameEdgeLeft(w, binding)
        when (frame) {
            BookCoverFrame.CLEAN, BookCoverFrame.GLASS, BookCoverFrame.RULE_ACCENT -> Unit
            BookCoverFrame.ACCENT_BAR -> {
                val barX = if (binding == BookCoverBinding.STITCHED) w * 0.15f else w * 0.11f
                canvas.drawRect(barX, 0f, barX + (w * 0.013f).coerceAtLeast(2f), h, Paint().apply { color = accent })
            }
            BookCoverFrame.ORNATE -> drawOrnateFrame(canvas, w, h, edgeLeft, gold, forMask = false)
            BookCoverFrame.LINEN -> drawLinenCrossWeave(canvas, w, h)
            BookCoverFrame.LEATHER -> {
                drawLeatherSurfaceShading(canvas, w, h, binding)
                drawLeatherGiltRules(canvas, w, h, edgeLeft, gold, forMask = false)
            }
            BookCoverFrame.HAIRLINE -> drawHairlineFrame(canvas, w, h, edgeLeft, gold, forMask = false)
            BookCoverFrame.RISING_SUN -> drawRisingSunFrame(canvas, w, h)
            BookCoverFrame.TRIBAND -> {
                val top = h * 0.24f
                val bottom = h * 0.78f
                canvas.drawRect(0f, top, w, bottom, Paint().apply { color = TRIBAND_PAPER })
                val rule =
                    Paint().apply {
                        color = withAlpha(Color.BLACK, 0.10f)
                        strokeWidth = (h * 0.004f).coerceAtLeast(1.5f)
                    }
                canvas.drawLine(0f, top, w, top, rule)
                canvas.drawLine(0f, bottom, w, bottom, rule)
            }
            BookCoverFrame.BAUHAUS -> drawBauhausShapes(canvas, w, h, accent, bgColor, isLightBg)
        }
    }

    /** Single crisp inset hairline ~6.5% inside top/right/bottom edges, respecting hinge clearance on left. */
    @Suppress("LongParameterList")
    private fun drawHairlineFrame(
        canvas: Canvas,
        w: Float,
        h: Float,
        edgeLeft: Float,
        gold: Int,
        forMask: Boolean,
    ) {
        val inset = w * 0.065f
        val left = max(edgeLeft, inset)
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = if (forMask) Color.WHITE else withAlpha(gold, 0.78f)
                strokeWidth = (w * 0.0042f).coerceAtLeast(1.2f)
            }
        canvas.drawRect(left, inset, w - inset, h - inset, stroke)
    }

    /** Cropped warm apricot rising circle at lower right for Signal preset. */
    private fun drawRisingSunFrame(
        canvas: Canvas,
        w: Float,
        h: Float,
    ) {
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = SIGNAL_SUN_APRICOT
            }
        val radius = w * 0.50f
        canvas.drawCircle(w * 0.86f, h * 0.88f, radius, paint)
    }

    @Suppress("LongParameterList")
    private fun drawOrnateFrame(
        canvas: Canvas,
        w: Float,
        h: Float,
        edgeLeft: Float,
        gold: Int,
        forMask: Boolean,
    ) {
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = if (forMask) Color.WHITE else withAlpha(gold, 0.72f)
                strokeWidth = (w * 0.0062f).coerceAtLeast(1.5f)
            }
        val m = w * 0.045f
        val outer = RectF(edgeLeft, m, w - m, h - m)
        canvas.drawRect(outer, stroke)
        stroke.color = if (forMask) Color.WHITE else withAlpha(gold, 0.36f)
        val innerGap = w * 0.018f
        val inner = RectF(outer.left + innerGap, outer.top + innerGap, outer.right - innerGap, outer.bottom - innerGap)
        canvas.drawRect(inner, stroke)
        val cSize = w * 0.10f
        drawCornerFiligree(canvas, inner.left, inner.top, cSize, 0f, gold, forMask)
        drawCornerFiligree(canvas, inner.right, inner.top, cSize, 90f, gold, forMask)
        drawCornerFiligree(canvas, inner.right, inner.bottom, cSize, 180f, gold, forMask)
        drawCornerFiligree(canvas, inner.left, inner.bottom, cSize, 270f, gold, forMask)
    }

    @Suppress("LongParameterList")
    private fun drawCornerFiligree(
        canvas: Canvas,
        x: Float,
        y: Float,
        size: Float,
        angleDeg: Float,
        gold: Int,
        forMask: Boolean,
    ) {
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angleDeg)
        val sc = size / 32f
        canvas.scale(sc, sc)
        val p =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = if (forMask) Color.WHITE else withAlpha(gold, 0.85f)
                strokeWidth = 1.6f
                strokeCap = Paint.Cap.ROUND
            }
        val path =
            Path().apply {
                moveTo(2f, 2f)
                lineTo(18f, 2f)
                cubicTo(12f, 2f, 8f, 6f, 8f, 12f)
                moveTo(2f, 2f)
                lineTo(2f, 18f)
                cubicTo(2f, 12f, 6f, 8f, 12f, 8f)
            }
        canvas.drawPath(path, p)
        canvas.drawCircle(5.5f, 5.5f, 1.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (forMask) Color.WHITE else gold })
        canvas.restoreToCount(save)
    }

    private fun drawLinenCrossWeave(
        canvas: Canvas,
        w: Float,
        h: Float,
    ) {
        val step = 6f
        val lightLine =
            Paint().apply {
                color = withAlpha(Color.WHITE, 0.045f)
                strokeWidth = 1f
            }
        val darkLine =
            Paint().apply {
                color = withAlpha(Color.BLACK, 0.055f)
                strokeWidth = 1f
            }
        var y = 0f
        while (y < h) {
            canvas.drawLine(0f, y, w, y, lightLine)
            y += step
        }
        var x = 0f
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, darkLine)
            x += step
        }
    }

    /** Albedo-only vignette and spine ribs for legacy LEATHER frame (never drawn into giltMask). */
    private fun drawLeatherSurfaceShading(
        canvas: Canvas,
        w: Float,
        h: Float,
        binding: BookCoverBinding,
    ) {
        val vignette =
            Paint().apply {
                shader =
                    RadialGradient(
                        w * 0.5f,
                        h * 0.42f,
                        h * 0.65f,
                        Color.TRANSPARENT,
                        withAlpha(Color.BLACK, 0.34f),
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawRect(0f, 0f, w, h, vignette)
        if (binding == BookCoverBinding.HARDCOVER) {
            val ribPaint = Paint()
            val ribW = w * 0.085f
            val ribH = (h * 0.011f).coerceAtLeast(3f)
            for (i in 1..4) {
                val ry = h * i / 5f
                ribPaint.shader =
                    LinearGradient(
                        0f,
                        ry,
                        0f,
                        ry + ribH,
                        withAlpha(Color.WHITE, 0.18f),
                        withAlpha(Color.BLACK, 0.30f),
                        Shader.TileMode.CLAMP,
                    )
                canvas.drawRect(0f, ry, ribW, ry + ribH, ribPaint)
            }
        }
    }

    /** Crisp gilt border rules for legacy LEATHER frame (safe for both albedo and solid-white giltMask). */
    @Suppress("LongParameterList")
    private fun drawLeatherGiltRules(
        canvas: Canvas,
        w: Float,
        h: Float,
        edgeLeft: Float,
        gold: Int,
        forMask: Boolean,
    ) {
        val m = w * 0.048f
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = if (forMask) Color.WHITE else withAlpha(gold, 0.65f)
                strokeWidth = (w * 0.005f).coerceAtLeast(1.2f)
            }
        canvas.drawRect(edgeLeft, m, w - m, h - m, stroke)
        stroke.color = if (forMask) Color.WHITE else withAlpha(gold, 0.35f)
        val g = w * 0.016f
        canvas.drawRect(edgeLeft + g, m + g, w - m - g, h - m - g, stroke)
    }

    @Suppress("LongParameterList")
    private fun drawBauhausShapes(
        canvas: Canvas,
        w: Float,
        h: Float,
        accent: Int,
        bgColor: Int,
        isLightBg: Boolean,
    ) {
        val shape1 = if (isLightBg) 0xFFC05640.toInt() else accent
        val shape2 = if (isLightBg) 0xFF1E3A5F.toInt() else mixColors(bgColor, Color.WHITE, 0.35f)
        val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(shape1, if (isLightBg) 0.34f else 0.28f) }
        val r = w * 0.68f
        canvas.drawArc(w - r, h - r, w + r, h + r, 180f, 90f, true, arcPaint)
        val barPaint = Paint().apply { color = withAlpha(shape2, if (isLightBg) 0.68f else 0.30f) }
        canvas.drawRect(0f, 0f, w * 0.11f, h, barPaint)
        val circPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(shape2, if (isLightBg) 0.26f else 0.20f)
            }
        canvas.drawCircle(w * 0.76f, h * 0.22f, w * 0.11f, circPaint)
        val linePaint =
            Paint().apply {
                color = withAlpha(if (isLightBg) Color.BLACK else Color.WHITE, 0.22f)
                strokeWidth = 1.5f
            }
        canvas.drawLine(w * 0.11f, h * 0.527f, w, h * 0.527f, linePaint)
    }

    @Suppress("LongParameterList")
    private fun drawBindingOverlay(
        canvas: Canvas,
        w: Float,
        h: Float,
        binding: BookCoverBinding,
        bgColor: Int,
        fgColor: Int,
        isLightBg: Boolean,
    ) {
        val lightTone = mixColors(bgColor, if (isLightBg) Color.WHITE else fgColor, if (isLightBg) 0.30f else 0.18f)
        val shadowTone = mixColors(bgColor, Color.BLACK, if (isLightBg) 0.30f else 0.48f)
        when (binding) {
            BookCoverBinding.FLAT -> {
                val edge =
                    Paint().apply {
                        shader =
                            LinearGradient(
                                0f,
                                0f,
                                w * 0.03f,
                                0f,
                                withAlpha(Color.WHITE, 0.14f),
                                Color.TRANSPARENT,
                                Shader.TileMode.CLAMP,
                            )
                    }
                canvas.drawRect(0f, 0f, w * 0.03f, h, edge)
            }
            BookCoverBinding.HARDCOVER -> {
                val shoulderW = w * 0.068f
                val shoulder =
                    Paint().apply {
                        shader =
                            LinearGradient(
                                0f,
                                0f,
                                shoulderW,
                                0f,
                                intArrayOf(
                                    withAlpha(shadowTone, 0.42f),
                                    withAlpha(lightTone, 0.26f),
                                    Color.TRANSPARENT,
                                    withAlpha(shadowTone, 0.22f),
                                ),
                                floatArrayOf(0f, 0.30f, 0.72f, 1f),
                                Shader.TileMode.CLAMP,
                            )
                    }
                canvas.drawRect(0f, 0f, shoulderW, h, shoulder)
                val grooveW = (w * 0.006f).coerceAtLeast(1.2f)
                val darkGroovePaint = Paint().apply { color = withAlpha(shadowTone, 0.56f) }
                canvas.drawRect(shoulderW, 0f, shoulderW + grooveW, h, darkGroovePaint)
                canvas.drawRect(
                    shoulderW + grooveW,
                    0f,
                    shoulderW + grooveW * 1.7f,
                    h,
                    Paint().apply { color = withAlpha(lightTone, if (isLightBg) 0.38f else 0.28f) },
                )
            }
            BookCoverBinding.STITCHED -> {
                val stitchX = w * 0.11f
                val stitchColor =
                    if (isLightBg) {
                        withAlpha(0xFF37281A.toInt(), 0.62f)
                    } else {
                        withAlpha(0xFFF2EBDA.toInt(), 0.76f)
                    }
                val edge =
                    Paint().apply {
                        shader =
                            LinearGradient(
                                0f,
                                0f,
                                w * 0.045f,
                                0f,
                                withAlpha(Color.BLACK, 0.24f),
                                Color.TRANSPARENT,
                                Shader.TileMode.CLAMP,
                            )
                    }
                canvas.drawRect(0f, 0f, w * 0.045f, h, edge)
                val threadPaint =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = stitchColor
                        strokeWidth = (w * 0.006f).coerceAtLeast(1.4f)
                    }
                threadPaint.alpha = (255 * 0.45f).toInt()
                canvas.drawLine(stitchX, 0f, stitchX, h, threadPaint)
                threadPaint.color = stitchColor
                val knotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stitchColor }
                for (i in 1..4) {
                    val sy = h * i / 5f
                    canvas.drawLine(0f, sy, stitchX, sy, threadPaint)
                    canvas.drawCircle(stitchX, sy, (w * 0.011f).coerceAtLeast(2f), knotPaint)
                }
            }
        }
        val bevel = (w * 0.003f).coerceAtLeast(1f)
        val topPaint =
            Paint().apply {
                color = withAlpha(lightTone, 0.34f)
                strokeWidth = bevel
            }
        val botPaint =
            Paint().apply {
                color = withAlpha(shadowTone, 0.36f)
                strokeWidth = bevel
            }
        canvas.drawLine(0f, bevel * 0.5f, w, bevel * 0.5f, topPaint)
        canvas.drawLine(0f, h - bevel * 0.5f, w, h - bevel * 0.5f, botPaint)
        canvas.drawLine(w - bevel * 0.5f, 0f, w - bevel * 0.5f, h, botPaint)
    }

    private fun drawBookmarkRibbon(
        canvas: Canvas,
        w: Float,
        h: Float,
        compact: Boolean,
    ) {
        val rw = w * if (compact) 0.085f else 0.072f
        val rh = h * if (compact) 0.165f else 0.155f
        val rx = w * 0.78f
        val path =
            Path().apply {
                moveTo(rx, 0f)
                lineTo(rx + rw, 0f)
                lineTo(rx + rw, rh)
                lineTo(rx + rw * 0.5f, rh * 0.78f)
                lineTo(rx, rh)
                close()
            }
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(Color.BLACK, 0.25f) }
        canvas.save()
        canvas.translate(rw * 0.08f, rw * 0.08f)
        canvas.drawPath(path, shadowPaint)
        canvas.restore()
        val ribbonPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    LinearGradient(
                        rx,
                        0f,
                        rx + rw,
                        0f,
                        intArrayOf(RIBBON_LEFT, RIBBON_MID, RIBBON_RIGHT),
                        floatArrayOf(0f, 0.48f, 1f),
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawPath(path, ribbonPaint)
    }

    // -------------------------------------------------------------------------
    // SHARED TITLE-FIRST LAYOUT RESOLVER (pixel-for-pixel shared by render & PBR masks)
    // -------------------------------------------------------------------------

    private fun resolveLayout(ctx: CoverDrawContext): ResolvedCoverLayout =
        when (ctx.style.textLayout) {
            BookCoverTextLayout.CLASSIC -> resolveClassicLayout(ctx)
            BookCoverTextLayout.CENTERED -> resolveCenteredLayout(ctx)
            BookCoverTextLayout.TOP_SPLIT -> resolveTopSplitLayout(ctx)
            BookCoverTextLayout.VERTICAL_SLIP -> resolveVerticalSlipLayout(ctx)
            BookCoverTextLayout.PLAQUE -> resolvePlaqueLayout(ctx)
            BookCoverTextLayout.EDITORIAL -> resolveEditorialLayout(ctx)
            BookCoverTextLayout.OBI -> resolveObiLayout(ctx)
        }

    private fun drawResolvedContent(
        ctx: CoverDrawContext,
        resolved: ResolvedCoverLayout,
    ) {
        resolved.extraDraw?.invoke(ctx)
        resolved.motif?.let { m ->
            BookCoverPatternsAndMotifs.drawMotif(
                canvas = ctx.canvas,
                motif = ctx.style.motif,
                centerX = m.cx,
                centerY = m.cy,
                sizePx = m.sizePx,
                primaryColor = m.primaryColor,
                accentColor = ctx.accent,
                isLightBg = m.isLightBg,
                tint = ctx.style.motifTint,
                forMask = false,
            )
        }
        resolved.horizontalTitle?.let { t ->
            if (t.deboss) {
                val bevel = (ctx.w * 0.004f).coerceAtLeast(1f)
                val inset =
                    buildStaticLayout(
                        text = t.text,
                        width = t.widthPx,
                        sizePx = t.sizePx,
                        color = withAlpha(mixColors(ctx.req.bgColorArgb, Color.BLACK, 0.48f), 0.68f),
                        tf = t.typeface,
                        align = t.alignment,
                        maxLines = t.maxLines,
                        letterSpacing = t.letterSpacing,
                    )
                drawStaticLayout(ctx.canvas, inset, t.x, t.y - bevel)
            }
            drawStaticLayout(ctx.canvas, t.layout, t.x, t.y)
        }
        resolved.verticalTitle?.let { vt ->
            vt.slipRect?.let { rect ->
                ctx.canvas.drawRect(rect, Paint().apply { color = 0xFFF6F1E3.toInt() })
                val borderPaint =
                    Paint().apply {
                        style = Paint.Style.STROKE
                        color = 0xFF231F1B.toInt()
                        strokeWidth = (ctx.w * 0.004f).coerceAtLeast(1.2f)
                    }
                ctx.canvas.drawRect(rect, borderPaint)
                val inset = ctx.w * 0.014f
                borderPaint.alpha = 140
                ctx.canvas.drawRect(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset, borderPaint)
            }
            val charPaint =
                makeTextPaint(
                    color = vt.color,
                    sizePx = vt.charSizePx,
                    tf = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                    align = Paint.Align.CENTER,
                )
            var cy = vt.startY
            for (cluster in vt.graphemes) {
                ctx.canvas.drawText(cluster, vt.centerX, cy, charPaint)
                cy += vt.stepY
            }
        }
    }

    private fun drawTitleOnly(
        canvas: Canvas,
        resolved: ResolvedCoverLayout,
    ) {
        resolved.horizontalTitle?.let { t ->
            val whiteLayout =
                buildStaticLayout(
                    text = t.text,
                    width = t.widthPx,
                    sizePx = t.sizePx,
                    color = Color.WHITE,
                    tf = t.typeface,
                    align = t.alignment,
                    maxLines = t.maxLines,
                    letterSpacing = t.letterSpacing,
                )
            drawStaticLayout(canvas, whiteLayout, t.x, t.y)
        }
        resolved.verticalTitle?.let { vt ->
            val charPaint =
                makeTextPaint(
                    color = Color.WHITE,
                    sizePx = vt.charSizePx,
                    tf = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                    align = Paint.Align.CENTER,
                )
            var cy = vt.startY
            for (cluster in vt.graphemes) {
                canvas.drawText(cluster, vt.centerX, cy, charPaint)
                cy += vt.stepY
            }
        }
    }

    private fun resolveClassicLayout(ctx: CoverDrawContext): ResolvedCoverLayout {
        val labelPx = ctx.w * 0.062f
        val maxLines = if (ctx.req.compact) 3 else 4
        val tf = ctx.typeface(bold = true)
        val (titleLayout, titlePx) =
            measureTitleLayout(
                text = ctx.req.title,
                widthPx = ctx.contentWidth.toInt(),
                baseSizePx = ctx.w * if (ctx.req.compact) 0.122f else 0.115f,
                minSizePx = ctx.w * 0.072f,
                color = ctx.req.fgColorArgb,
                tf = tf,
                align = Layout.Alignment.ALIGN_NORMAL,
                maxLines = maxLines,
                maxHeightPx = ctx.h * 0.44f,
            )
        val authorReserve = if (!ctx.req.compact && ctx.hasAuthor) labelPx * 2.0f else 0f
        val centerAreaTop = ctx.padTop + labelPx * 1.8f
        val centerAreaBottom = ctx.h - ctx.padBottom - authorReserve
        val availH = (centerAreaBottom - centerAreaTop).coerceAtLeast(titleLayout.height.toFloat())

        // Drop ornament before crowding a long title
        val showMotif = ctx.hasMotif && (availH - titleLayout.height) >= ctx.motifSizePx * 0.90f
        val motifPlacement: MotifPlacement?
        val titleY: Float
        if (showMotif) {
            val mSize = min(ctx.motifSizePx, (availH - titleLayout.height) * 0.72f)
            val (my, ty) =
                when (ctx.style.motifPosition) {
                    BookCoverMotifPosition.TOP ->
                        (centerAreaTop + mSize * 0.52f) to (centerAreaTop + mSize * 1.12f)
                    BookCoverMotifPosition.BOTTOM ->
                        (centerAreaBottom - mSize * 0.52f) to (centerAreaTop + ctx.h * 0.04f)
                    BookCoverMotifPosition.CENTER ->
                        ((centerAreaTop + centerAreaBottom) * 0.54f) to centerAreaTop
                }
            motifPlacement =
                MotifPlacement(
                    cx = ctx.padLeft + ctx.contentWidth * 0.5f,
                    cy = my,
                    sizePx = mSize,
                    primaryColor = ctx.req.fgColorArgb,
                    isLightBg = ctx.isLightBg,
                )
            titleY = ty.coerceAtLeast(centerAreaTop)
        } else {
            motifPlacement = null
            titleY = centerAreaTop + ((availH - titleLayout.height) * 0.42f).coerceAtLeast(0f)
        }

        return ResolvedCoverLayout(
            horizontalTitle =
                HorizontalTitlePlacement(
                    layout = titleLayout,
                    x = ctx.padLeft,
                    y = titleY,
                    text = ctx.req.title,
                    widthPx = ctx.contentWidth.toInt(),
                    sizePx = titlePx,
                    typeface = tf,
                    alignment = Layout.Alignment.ALIGN_NORMAL,
                    maxLines = maxLines,
                    letterSpacing = 0f,
                    deboss = !showMotif,
                ),
            motif = motifPlacement,
            extraDraw = { drawCtx ->
                val formatPaint =
                    makeTextPaint(
                        color = withAlpha(drawCtx.req.fgColorArgb, 0.78f),
                        sizePx = labelPx,
                        tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                    )
                drawCtx.canvas.drawText(drawCtx.req.formatLabel, drawCtx.padLeft, drawCtx.padTop + labelPx, formatPaint)
                if (!drawCtx.req.compact && drawCtx.hasAuthor) {
                    val authorPaint =
                        makeTextPaint(
                            color = withAlpha(drawCtx.req.fgColorArgb, 0.82f),
                            sizePx = labelPx,
                            tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                        )
                    val clipped = TextUtils.ellipsize(drawCtx.req.author, authorPaint, drawCtx.contentWidth, TextUtils.TruncateAt.END)
                    drawCtx.canvas.drawText(clipped.toString(), drawCtx.padLeft, drawCtx.h - drawCtx.padBottom, authorPaint)
                }
            },
        )
    }

    private fun resolveCenteredLayout(ctx: CoverDrawContext): ResolvedCoverLayout {
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f
        val isHairline = ctx.style.frame == BookCoverFrame.HAIRLINE
        val isOxbloodStyle = isHairline || ctx.style.frame == BookCoverFrame.LEATHER
        val useSmallCaps = isHairline && isShortLatinTitle(ctx.req.title)
        val displayTitle =
            if (useSmallCaps) {
                ctx.req.title
                    .trim()
                    .uppercase(Locale.getDefault())
            } else {
                ctx.req.title
            }
        val letterSpacing = if (useSmallCaps) 0.08f else 0f

        val titleColor =
            if (ctx.style.frame == BookCoverFrame.LEATHER && !ctx.isLightBg) {
                0xFFF5E9D3.toInt()
            } else {
                ctx.centerTextColor
            }
        val authorColor =
            if (isOxbloodStyle || ctx.style.frame == BookCoverFrame.ORNATE) {
                ctx.gold
            } else {
                ctx.centerTextColor
            }

        val baseSize =
            when {
                useSmallCaps -> ctx.w * 0.118f
                ctx.req.title.length <= 16 -> ctx.w * 0.125f
                else -> ctx.w * 0.105f
            }
        val tf = ctx.typeface(bold = !isHairline)
        val (titleLayout, titlePx) =
            measureTitleLayout(
                text = displayTitle,
                widthPx = ctx.contentWidth.toInt(),
                baseSizePx = baseSize,
                minSizePx = ctx.w * 0.068f,
                color = titleColor,
                tf = tf,
                align = Layout.Alignment.ALIGN_CENTER,
                maxLines = 4,
                maxHeightPx = ctx.h * 0.42f,
                letterSpacing = letterSpacing,
            )

        val authorPx = ctx.w * if (isHairline) 0.044f else 0.050f
        val authorLayout =
            if (ctx.hasAuthor) {
                val authorText =
                    if (isHairline || ctx.style.frame == BookCoverFrame.LEATHER || ctx.style.frame == BookCoverFrame.ORNATE) {
                        ctx.req.author
                            .trim()
                            .uppercase(Locale.getDefault())
                    } else {
                        ctx.req.author.trim()
                    }
                buildStaticLayout(
                    text = authorText,
                    width = ctx.contentWidth.toInt(),
                    sizePx = authorPx,
                    color = withAlpha(authorColor, if (isHairline) 0.78f else 0.86f),
                    tf = ctx.typeface(italic = ctx.style.frame == BookCoverFrame.ORNATE),
                    align = Layout.Alignment.ALIGN_CENTER,
                    maxLines = 1,
                    letterSpacing = if (isHairline) 0.10f else 0.04f,
                )
            } else {
                null
            }

        val topBound = if (ctx.isTriband) ctx.h * 0.27f else ctx.padTop
        val botBound = if (ctx.isTriband) ctx.h * 0.75f else ctx.h - ctx.padBottom
        val availH = (botBound - topBound).coerceAtLeast(titleLayout.height.toFloat())
        val authorH = authorLayout?.height?.toFloat() ?: 0f

        // Drop ornament before crowding long titles
        val showMotif = ctx.hasMotif && (availH - titleLayout.height - authorH) >= ctx.motifSizePx * 0.85f
        val motifPlacement: MotifPlacement?
        val titleY: Float
        val authorY: Float?
        val ruleY: Float?

        if (isHairline && !showMotif) {
            // Oxblood: title in upper-middle, quiet author anchored low
            titleY =
                if (authorLayout != null) {
                    topBound + ((availH - authorH - titleLayout.height) * 0.36f).coerceAtLeast(0f)
                } else {
                    topBound + ((availH - titleLayout.height) * 0.42f).coerceAtLeast(0f)
                }
            authorY = authorLayout?.let { botBound - it.height - ctx.h * 0.02f }
            ruleY = null
            motifPlacement = null
        } else if (showMotif && ctx.style.motifPosition == BookCoverMotifPosition.BOTTOM) {
            // Midnight: serif title near upper third, one small gold 8-point star below, quiet author low
            val mSize = ctx.motifSizePx * 0.82f
            titleY = topBound + ((availH - titleLayout.height - mSize - authorH) * 0.26f).coerceAtLeast(0f)
            val starCenterY = titleY + titleLayout.height + ctx.h * 0.075f + mSize * 0.5f
            motifPlacement = MotifPlacement(cx, starCenterY, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            authorY = authorLayout?.let { botBound - it.height }
            ruleY = null
        } else if (showMotif && ctx.style.motifPosition == BookCoverMotifPosition.TOP) {
            val mSize = ctx.motifSizePx * 0.85f
            val totalH = mSize + authorPx + titleLayout.height + if (authorLayout != null) authorPx * 1.4f + authorH else 0f
            val startY = topBound + ((availH - totalH) * 0.45f).coerceAtLeast(0f)
            motifPlacement = MotifPlacement(cx, startY + mSize * 0.5f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            titleY = startY + mSize + authorPx
            ruleY = authorLayout?.let { titleY + titleLayout.height + authorPx * 0.7f }
            authorY = ruleY?.let { it + authorPx * 0.5f }
        } else if (showMotif) {
            // CENTER motif
            titleY = topBound
            val mSize = min(ctx.motifSizePx, (botBound - topBound - titleLayout.height - authorH) * 0.78f)
            val my = (topBound + titleLayout.height + botBound - authorH - authorPx) * 0.5f
            motifPlacement = MotifPlacement(cx, my, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            authorY = authorLayout?.let { botBound - it.height }
            ruleY = authorY?.let { it - authorPx * 0.6f }
        } else {
            motifPlacement = null
            val totalH = titleLayout.height + if (authorLayout != null) authorPx * 1.5f + authorH else 0f
            titleY = topBound + ((availH - totalH) * 0.45f).coerceAtLeast(0f)
            ruleY = authorLayout?.let { titleY + titleLayout.height + authorPx * 0.7f }
            authorY = ruleY?.let { it + authorPx * 0.5f }
        }

        return ResolvedCoverLayout(
            horizontalTitle =
                HorizontalTitlePlacement(
                    layout = titleLayout,
                    x = ctx.padLeft,
                    y = titleY,
                    text = displayTitle,
                    widthPx = ctx.contentWidth.toInt(),
                    sizePx = titlePx,
                    typeface = tf,
                    alignment = Layout.Alignment.ALIGN_CENTER,
                    maxLines = 4,
                    letterSpacing = letterSpacing,
                    deboss = false,
                ),
            motif = motifPlacement,
            extraDraw = { drawCtx ->
                if (ruleY != null) {
                    val ruleW = drawCtx.w * 0.14f
                    val rulePaint =
                        Paint().apply {
                            color = withAlpha(authorColor, 0.52f)
                            strokeWidth = (drawCtx.h * 0.0025f).coerceAtLeast(1f)
                        }
                    drawCtx.canvas.drawLine(cx - ruleW * 0.5f, ruleY, cx + ruleW * 0.5f, ruleY, rulePaint)
                }
                if (authorLayout != null && authorY != null) {
                    drawStaticLayout(drawCtx.canvas, authorLayout, drawCtx.padLeft, authorY)
                }
            },
        )
    }

    private fun resolveTopSplitLayout(ctx: CoverDrawContext): ResolvedCoverLayout {
        val isSignal = ctx.style.frame == BookCoverFrame.RISING_SUN
        val leftAligned =
            isSignal ||
                ctx.style.frame == BookCoverFrame.BAUHAUS ||
                ctx.style.frame == BookCoverFrame.ACCENT_BAR ||
                ctx.style.frame == BookCoverFrame.RULE_ACCENT
        val align = if (leftAligned) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f
        val tf = ctx.typeface(bold = true)
        val baseTitlePx = ctx.w * if (isSignal) 0.132f else 0.108f
        val (titleLayout, titlePx) =
            measureTitleLayout(
                text = ctx.req.title,
                widthPx = ctx.contentWidth.toInt(),
                baseSizePx = baseTitlePx,
                minSizePx = ctx.w * 0.072f,
                color = ctx.centerTextColor,
                tf = tf,
                align = align,
                maxLines = 4,
                maxHeightPx = ctx.h * 0.44f,
            )

        val authorPx = ctx.w * 0.050f
        val authorColor = if (ctx.isTriband) ctx.req.fgColorArgb else ctx.centerTextColor
        val authorLayout =
            if (ctx.hasAuthor) {
                buildStaticLayout(
                    text =
                        if (isSignal) {
                            ctx.req.author.trim()
                        } else {
                            ctx.req.author
                                .trim()
                                .uppercase(Locale.getDefault())
                        },
                    width = ctx.contentWidth.toInt(),
                    sizePx = authorPx,
                    color = withAlpha(authorColor, 0.88f),
                    tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                    align = align,
                    maxLines = 1,
                )
            } else {
                null
            }

        val topY = if (ctx.isTriband) ctx.h * 0.28f else ctx.padTop + if (isSignal) ctx.h * 0.02f else 0f
        val authorY =
            authorLayout?.let {
                when {
                    isSignal -> topY + titleLayout.height + ctx.h * 0.045f
                    ctx.isTriband -> ctx.h * 0.86f
                    else -> ctx.h - ctx.padBottom - it.height
                }
            }

        val motifPlacement: MotifPlacement?
        val titleY: Float
        if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.TOP) {
            val mSize = ctx.motifSizePx * 0.85f
            motifPlacement = MotifPlacement(cx, topY + mSize * 0.5f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            titleY = topY + mSize + authorPx * 0.7f
        } else {
            titleY = topY
            val availTop = titleY + titleLayout.height + if (isSignal && authorLayout != null) authorLayout.height + ctx.h * 0.06f else 0f
            val availBot =
                when {
                    ctx.isTriband -> ctx.h * 0.76f
                    authorY != null && !isSignal -> authorY - authorPx
                    else -> ctx.h - ctx.padBottom
                }
            val space = availBot - availTop
            motifPlacement =
                if (ctx.hasMotif && space >= ctx.motifSizePx * 0.75f) {
                    val mSize = min(ctx.motifSizePx, space * 0.90f)
                    val my =
                        if (ctx.style.motifPosition == BookCoverMotifPosition.BOTTOM) {
                            availBot - mSize * 0.52f
                        } else {
                            (availTop + availBot) * 0.5f
                        }
                    MotifPlacement(cx, my, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
                } else {
                    null
                }
        }

        return ResolvedCoverLayout(
            horizontalTitle =
                HorizontalTitlePlacement(
                    layout = titleLayout,
                    x = ctx.padLeft,
                    y = titleY,
                    text = ctx.req.title,
                    widthPx = ctx.contentWidth.toInt(),
                    sizePx = titlePx,
                    typeface = tf,
                    alignment = align,
                    maxLines = 4,
                    letterSpacing = 0f,
                    deboss = false,
                ),
            motif = motifPlacement,
            extraDraw = { drawCtx ->
                if (authorLayout != null && authorY != null) {
                    if (!isSignal) {
                        val rulePaint =
                            Paint().apply {
                                color = withAlpha(authorColor, 0.28f)
                                strokeWidth = (drawCtx.h * 0.002f).coerceAtLeast(1f)
                            }
                        val ruleY = authorY - authorPx * 0.5f
                        drawCtx.canvas.drawLine(drawCtx.padLeft, ruleY, drawCtx.padLeft + drawCtx.contentWidth, ruleY, rulePaint)
                    }
                    drawStaticLayout(drawCtx.canvas, authorLayout, drawCtx.padLeft, authorY)
                }
            },
        )
    }

    private fun resolveVerticalSlipLayout(ctx: CoverDrawContext): ResolvedCoverLayout {
        val useCartouche = ctx.style.pattern != BookCoverPattern.NONE || ctx.style.frame != BookCoverFrame.CLEAN
        val graphemes = splitGraphemes(ctx.req.title.trim())
        val canSetVertically = isShortCjkTitle(ctx.req.title, graphemes)

        val motifPlacement =
            if (ctx.hasMotif) {
                val (mx, my, size) =
                    if (!useCartouche && ctx.style.motifPosition == BookCoverMotifPosition.BOTTOM) {
                        // Ink Wash: serene shanshui landscape spanning bottom third
                        Triple(ctx.padLeft + ctx.contentWidth * 0.5f, ctx.h * 0.80f, min(ctx.contentWidth * 0.96f, ctx.w * 0.58f))
                    } else {
                        val pos =
                            when (ctx.style.motifPosition) {
                                BookCoverMotifPosition.TOP -> (ctx.w * 0.42f) to (ctx.h * 0.25f)
                                BookCoverMotifPosition.CENTER -> (ctx.w * 0.42f) to (ctx.h * 0.50f)
                                BookCoverMotifPosition.BOTTOM -> (ctx.w * 0.56f) to (ctx.h * 0.79f)
                            }
                        Triple(pos.first, pos.second, ctx.motifSizePx * 0.95f)
                    }
                MotifPlacement(mx, my, size, ctx.req.fgColorArgb, ctx.isLightBg)
            } else {
                null
            }

        if (canSetVertically) {
            val slipW = ctx.w * 0.16f
            val slipH = ctx.h * if (useCartouche) 0.62f else 0.54f
            val slipRight = ctx.w - ctx.w * 0.10f
            val slipLeft = slipRight - slipW
            val slipTop = ctx.h * 0.095f
            val slipRect = if (useCartouche) RectF(slipLeft, slipTop, slipRight, slipTop + slipH) else null
            val displayGraphemes = graphemes.take(MAX_VERTICAL_CJK_GRAPHEMES)
            val count = displayGraphemes.size.coerceAtLeast(1)
            val charSize = min(slipW * 0.58f, (slipH * 0.84f) / count).coerceAtLeast(ctx.w * 0.048f)
            val step = (slipH * 0.84f) / count
            val startY = slipTop + slipH * 0.08f + charSize * 0.85f
            val textColor = if (useCartouche) 0xFF231F1B.toInt() else ctx.req.fgColorArgb

            return ResolvedCoverLayout(
                verticalTitle =
                    VerticalTitlePlacement(
                        graphemes = displayGraphemes,
                        centerX = slipLeft + slipW * 0.5f,
                        startY = startY,
                        stepY = step,
                        charSizePx = charSize,
                        color = textColor,
                        slipRect = slipRect,
                    ),
                motif = motifPlacement,
                extraDraw = { drawCtx -> drawVerticalSlipFooter(drawCtx, useCartouche) },
            )
        }

        // Latin, mixed-script, or long titles: set horizontally in upper open sky (never stack Latin vertically)
        val tf = ctx.typeface(bold = false)
        val (titleLayout, titlePx) =
            measureTitleLayout(
                text = ctx.req.title,
                widthPx = ctx.contentWidth.toInt(),
                baseSizePx = ctx.w * 0.112f,
                minSizePx = ctx.w * 0.068f,
                color = ctx.req.fgColorArgb,
                tf = tf,
                align = Layout.Alignment.ALIGN_NORMAL,
                maxLines = 4,
                maxHeightPx = ctx.h * 0.38f,
            )
        val titleY = ctx.padTop + ctx.h * 0.03f
        return ResolvedCoverLayout(
            horizontalTitle =
                HorizontalTitlePlacement(
                    layout = titleLayout,
                    x = ctx.padLeft,
                    y = titleY,
                    text = ctx.req.title,
                    widthPx = ctx.contentWidth.toInt(),
                    sizePx = titlePx,
                    typeface = tf,
                    alignment = Layout.Alignment.ALIGN_NORMAL,
                    maxLines = 4,
                    letterSpacing = 0f,
                    deboss = false,
                ),
            motif = motifPlacement,
            extraDraw = { drawCtx ->
                if (drawCtx.hasAuthor) {
                    val authorPaint =
                        makeTextPaint(
                            color = withAlpha(drawCtx.req.fgColorArgb, 0.78f),
                            sizePx = drawCtx.w * 0.048f,
                            tf = Typeface.create(Typeface.SERIF, Typeface.NORMAL),
                        )
                    val clipped = TextUtils.ellipsize(drawCtx.req.author, authorPaint, drawCtx.contentWidth, TextUtils.TruncateAt.END)
                    val ay = titleY + titleLayout.height + drawCtx.h * 0.04f
                    drawCtx.canvas.drawText(clipped.toString(), drawCtx.padLeft, ay, authorPaint)
                }
            },
        )
    }

    private fun drawVerticalSlipFooter(
        ctx: CoverDrawContext,
        useCartouche: Boolean,
    ) {
        if (useCartouche) {
            val sealSize = ctx.w * 0.09f
            val sealX = ctx.padLeft
            val sealY = ctx.h - ctx.padBottom - sealSize
            val sealRect = RectF(sealX, sealY, sealX + sealSize, sealY + sealSize)
            ctx.canvas.drawRoundRect(
                sealRect,
                sealSize * 0.14f,
                sealSize * 0.14f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color =
                        VERMILION_SEAL
                },
            )
            val sealPaint =
                makeTextPaint(
                    color = 0xFFFAF5EE.toInt(),
                    sizePx = sealSize * 0.56f,
                    tf = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                    align = Paint.Align.CENTER,
                )
            ctx.canvas.drawText("印", sealRect.centerX(), sealRect.centerY() + sealSize * 0.2f, sealPaint)

            if (ctx.hasAuthor) {
                val authorPaint =
                    makeTextPaint(
                        color = withAlpha(ctx.req.fgColorArgb, 0.90f),
                        sizePx = ctx.w * 0.050f,
                        tf = Typeface.create(Typeface.SERIF, Typeface.NORMAL),
                    )
                val maxAuthorW = (ctx.w - (sealRect.right + sealSize * 0.3f) - ctx.padRight).coerceAtLeast(16f)
                val clipped = TextUtils.ellipsize(ctx.req.author, authorPaint, maxAuthorW, TextUtils.TruncateAt.END)
                ctx.canvas.drawText(
                    clipped.toString(),
                    sealRect.right + sealSize * 0.3f,
                    sealRect.centerY() + sealSize * 0.18f,
                    authorPaint,
                )
            }
        } else if (ctx.hasAuthor) {
            val authorPaint =
                makeTextPaint(
                    color = withAlpha(ctx.req.fgColorArgb, 0.78f),
                    sizePx = ctx.w * 0.046f,
                    tf = Typeface.create(Typeface.SERIF, Typeface.NORMAL),
                )
            val clipped = TextUtils.ellipsize(ctx.req.author, authorPaint, ctx.contentWidth * 0.65f, TextUtils.TruncateAt.END)
            ctx.canvas.drawText(clipped.toString(), ctx.padLeft, ctx.h * 0.16f, authorPaint)
        }
    }

    private fun resolvePlaqueLayout(ctx: CoverDrawContext): ResolvedCoverLayout {
        val isGlass = ctx.style.frame == BookCoverFrame.GLASS
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f
        val authorPx = ctx.w * 0.048f
        val plaquePad = ctx.w * 0.055f
        val innerW = (ctx.contentWidth - plaquePad * 2f).coerceAtLeast(24f)
        val tf = ctx.typeface(bold = true)
        val (titleLayout, titlePx) =
            measureTitleLayout(
                text = ctx.req.title,
                widthPx = innerW.toInt(),
                baseSizePx = ctx.w * 0.094f,
                minSizePx = ctx.w * 0.064f,
                color = ctx.centerTextColor,
                tf = tf,
                align = Layout.Alignment.ALIGN_CENTER,
                maxLines = 4,
                maxHeightPx = ctx.h * 0.38f,
            )
        val authorLayout =
            if (ctx.hasAuthor) {
                buildStaticLayout(
                    text = ctx.req.author,
                    width = innerW.toInt(),
                    sizePx = authorPx,
                    color = withAlpha(ctx.centerTextColor, 0.85f),
                    tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                    align = Layout.Alignment.ALIGN_CENTER,
                    maxLines = 1,
                )
            } else {
                null
            }

        val insideMotif =
            if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.CENTER) {
                ctx.motifSizePx * 0.62f
            } else {
                0f
            }
        val authorBlockH = authorLayout?.let { authorPx * 1.4f + it.height } ?: 0f
        val cardH = plaquePad * 2f + insideMotif + titleLayout.height + authorBlockH
        val topShift = if (ctx.style.motifPosition == BookCoverMotifPosition.TOP && ctx.hasMotif) ctx.h * 0.10f else 0f
        val cardTop = (ctx.h - cardH) * 0.5f + topShift
        val cardRect = RectF(ctx.padLeft, cardTop, ctx.padLeft + ctx.contentWidth, cardTop + cardH)
        val ty = cardTop + plaquePad + if (insideMotif > 0f) insideMotif + authorPx * 0.5f else 0f

        val motifPlacement =
            when {
                insideMotif > 0f ->
                    MotifPlacement(cx, cardTop + plaquePad + insideMotif * 0.5f, insideMotif, ctx.centerTextColor, ctx.centerBgIsLight)
                ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.TOP -> {
                    val topSize = min(ctx.motifSizePx * 0.8f, cardTop * 0.72f)
                    if (topSize > 16f) MotifPlacement(cx, cardTop * 0.52f, topSize, ctx.centerTextColor, ctx.centerBgIsLight) else null
                }
                ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.BOTTOM -> {
                    val avail = ctx.h - cardRect.bottom
                    val botSize = min(ctx.motifSizePx * 0.8f, avail * 0.72f)
                    if (botSize >
                        16f
                    ) {
                        MotifPlacement(cx, cardRect.bottom + avail * 0.5f, botSize, ctx.centerTextColor, ctx.centerBgIsLight)
                    } else {
                        null
                    }
                }
                else -> null
            }

        return ResolvedCoverLayout(
            horizontalTitle =
                HorizontalTitlePlacement(
                    layout = titleLayout,
                    x = ctx.padLeft + plaquePad,
                    y = ty,
                    text = ctx.req.title,
                    widthPx = innerW.toInt(),
                    sizePx = titlePx,
                    typeface = tf,
                    alignment = Layout.Alignment.ALIGN_CENTER,
                    maxLines = 4,
                    letterSpacing = 0f,
                    deboss = false,
                ),
            motif = motifPlacement,
            extraDraw = { drawCtx ->
                val radius = if (isGlass) drawCtx.w * 0.045f else drawCtx.w * 0.012f
                val cardFill =
                    if (isGlass) {
                        if (drawCtx.centerBgIsLight) withAlpha(Color.WHITE, 0.64f) else withAlpha(Color.WHITE, 0.16f)
                    } else {
                        if (drawCtx.centerBgIsLight) withAlpha(Color.WHITE, 0.44f) else withAlpha(Color.BLACK, 0.24f)
                    }
                val cardBorder =
                    if (drawCtx.centerBgIsLight) withAlpha(0xFF2A241E.toInt(), 0.30f) else withAlpha(Color.WHITE, 0.30f)
                drawCtx.canvas.drawRoundRect(cardRect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardFill })
                val bPaint =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        color = cardBorder
                        strokeWidth = (drawCtx.w * 0.004f).coerceAtLeast(1.2f)
                    }
                drawCtx.canvas.drawRoundRect(cardRect, radius, radius, bPaint)
                if (authorLayout != null) {
                    val divY = ty + titleLayout.height + authorPx * 0.65f
                    val rw = drawCtx.w * 0.12f
                    val divPaint =
                        Paint().apply {
                            color = withAlpha(drawCtx.centerTextColor, 0.42f)
                            strokeWidth = 1.2f
                        }
                    drawCtx.canvas.drawLine(cx - rw * 0.5f, divY, cx + rw * 0.5f, divY, divPaint)
                    drawStaticLayout(drawCtx.canvas, authorLayout, drawCtx.padLeft + plaquePad, divY + authorPx * 0.45f)
                }
            },
        )
    }

    /**
     * Editorial layout (used by Field Notes with `RULE_ACCENT`, and legacy editorial presets).
     * Never invents "VOL. I" or "EDITION" metadata.
     */
    private fun resolveEditorialLayout(ctx: CoverDrawContext): ResolvedCoverLayout {
        val isFieldNotes = ctx.style.frame == BookCoverFrame.RULE_ACCENT
        val tf = ctx.typeface(bold = !isFieldNotes)
        val (titleLayout, titlePx) =
            measureTitleLayout(
                text = ctx.req.title,
                widthPx = ctx.contentWidth.toInt(),
                baseSizePx = ctx.w * if (isFieldNotes) 0.118f else 0.108f,
                minSizePx = ctx.w * 0.070f,
                color = ctx.centerTextColor,
                tf = tf,
                align = Layout.Alignment.ALIGN_NORMAL,
                maxLines = 4,
                maxHeightPx = ctx.h * 0.44f,
            )

        val titleY =
            when {
                ctx.isTriband -> ctx.h * 0.30f
                isFieldNotes -> ctx.h * 0.18f
                else -> ctx.padTop + ctx.h * 0.05f
            }

        val authorPx = ctx.w * if (isFieldNotes) 0.048f else 0.050f
        val ruleY = titleY + titleLayout.height + ctx.h * 0.042f
        val authorY =
            if (isFieldNotes) {
                ruleY + ctx.h * 0.048f
            } else {
                ctx.h - ctx.padBottom
            }

        val motifPlacement =
            if (ctx.hasMotif && !isFieldNotes) {
                val availTop = titleY + titleLayout.height + ctx.h * 0.03f
                val availBot = if (ctx.hasAuthor) authorY - authorPx * 1.8f else ctx.h - ctx.padBottom
                val space = availBot - availTop
                if (space >= ctx.motifSizePx * 0.8f) {
                    val mSize = min(ctx.motifSizePx, space * 0.85f)
                    val my =
                        when (ctx.style.motifPosition) {
                            BookCoverMotifPosition.TOP -> availTop + mSize * 0.5f
                            BookCoverMotifPosition.CENTER -> (availTop + availBot) * 0.5f
                            BookCoverMotifPosition.BOTTOM -> availBot - mSize * 0.5f
                        }
                    MotifPlacement(ctx.padLeft + ctx.contentWidth * 0.5f, my, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
                } else {
                    null
                }
            } else {
                null
            }

        return ResolvedCoverLayout(
            horizontalTitle =
                HorizontalTitlePlacement(
                    layout = titleLayout,
                    x = ctx.padLeft,
                    y = titleY,
                    text = ctx.req.title,
                    widthPx = ctx.contentWidth.toInt(),
                    sizePx = titlePx,
                    typeface = tf,
                    alignment = Layout.Alignment.ALIGN_NORMAL,
                    maxLines = 4,
                    letterSpacing = 0f,
                    deboss = false,
                ),
            motif = motifPlacement,
            extraDraw = { drawCtx ->
                if (isFieldNotes) {
                    // Short red accent rule (#A54130) below title
                    val redRulePaint =
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = FIELD_NOTES_RULE_RED
                            strokeWidth = (drawCtx.h * 0.0055f).coerceAtLeast(2f)
                            strokeCap = Paint.Cap.SQUARE
                        }
                    drawCtx.canvas.drawLine(drawCtx.padLeft, ruleY, drawCtx.padLeft + drawCtx.w * 0.16f, ruleY, redRulePaint)
                    if (drawCtx.hasAuthor) {
                        val authorPaint =
                            makeTextPaint(
                                color = withAlpha(drawCtx.req.fgColorArgb, 0.82f),
                                sizePx = authorPx,
                                tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                            )
                        val clipped =
                            TextUtils.ellipsize(
                                drawCtx.req.author.trim(),
                                authorPaint,
                                drawCtx.contentWidth,
                                TextUtils.TruncateAt.END,
                            )
                        drawCtx.canvas.drawText(clipped.toString(), drawCtx.padLeft, authorY, authorPaint)
                    }
                } else {
                    val rulePaint =
                        Paint().apply {
                            color = withAlpha(drawCtx.req.fgColorArgb, 0.40f)
                            strokeWidth = (drawCtx.h * 0.002f).coerceAtLeast(1f)
                        }
                    val topRuleY = titleY - drawCtx.h * 0.03f
                    drawCtx.canvas.drawLine(drawCtx.padLeft, topRuleY, drawCtx.padLeft + drawCtx.contentWidth, topRuleY, rulePaint)
                    if (drawCtx.hasAuthor) {
                        val authorRuleY = authorY - authorPx * 1.35f
                        drawCtx.canvas.drawLine(
                            drawCtx.padLeft,
                            authorRuleY,
                            drawCtx.padLeft + drawCtx.contentWidth,
                            authorRuleY,
                            rulePaint,
                        )
                        val authorPaint =
                            makeTextPaint(
                                color = withAlpha(drawCtx.req.fgColorArgb, 0.90f),
                                sizePx = authorPx,
                                tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                            )
                        val clipped =
                            TextUtils.ellipsize(
                                drawCtx.req.author
                                    .trim()
                                    .uppercase(Locale.getDefault()),
                                authorPaint,
                                drawCtx.contentWidth,
                                TextUtils.TruncateAt.END,
                            )
                        drawCtx.canvas.drawText(clipped.toString(), drawCtx.padLeft, authorY, authorPaint)
                    }
                }
            },
        )
    }

    /** Obi belly-band layout (never invents "EDITION" text). */
    private fun resolveObiLayout(ctx: CoverDrawContext): ResolvedCoverLayout {
        val bandTop = ctx.h * 0.68f
        val bandBg = if (ctx.isLightBg) 0xFF2D3A3A.toInt() else 0xFFF4EFE4.toInt()
        val bandInk = if (ctx.isLightBg) 0xFFF5F2EB.toInt() else 0xFF24201C.toInt()
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f
        val tf = ctx.typeface(bold = true)
        val (titleLayout, titlePx) =
            measureTitleLayout(
                text = ctx.req.title,
                widthPx = ctx.contentWidth.toInt(),
                baseSizePx = ctx.w * 0.102f,
                minSizePx = ctx.w * 0.068f,
                color = ctx.centerTextColor,
                tf = tf,
                align = Layout.Alignment.ALIGN_NORMAL,
                maxLines = 4,
                maxHeightPx = (bandTop - ctx.padTop) * 0.68f,
            )

        val motifPlacement: MotifPlacement?
        val titleY: Float
        if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.TOP) {
            val mSize = ctx.motifSizePx * 0.85f
            motifPlacement = MotifPlacement(cx, ctx.padTop + mSize * 0.5f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            titleY = ctx.padTop + mSize + ctx.h * 0.04f
        } else {
            titleY = ctx.padTop + ((bandTop - ctx.padTop - titleLayout.height) * 0.42f).coerceAtLeast(0f)
            val avail = bandTop - (titleY + titleLayout.height)
            motifPlacement =
                if (ctx.hasMotif && avail >= ctx.motifSizePx * 0.65f) {
                    val mSize = min(ctx.motifSizePx * 0.78f, avail * 0.82f)
                    MotifPlacement(cx, bandTop - mSize * 0.58f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
                } else {
                    null
                }
        }

        return ResolvedCoverLayout(
            horizontalTitle =
                HorizontalTitlePlacement(
                    layout = titleLayout,
                    x = ctx.padLeft,
                    y = titleY,
                    text = ctx.req.title,
                    widthPx = ctx.contentWidth.toInt(),
                    sizePx = titlePx,
                    typeface = tf,
                    alignment = Layout.Alignment.ALIGN_NORMAL,
                    maxLines = 4,
                    letterSpacing = 0f,
                    deboss = false,
                ),
            motif = motifPlacement,
            extraDraw = { drawCtx ->
                drawCtx.canvas.drawLine(
                    drawCtx.padLeft,
                    titleY + titleLayout.height + drawCtx.h * 0.025f,
                    drawCtx.padLeft + drawCtx.w * 0.10f,
                    titleY + titleLayout.height + drawCtx.h * 0.025f,
                    Paint().apply {
                        color = withAlpha(drawCtx.centerTextColor, 0.45f)
                        strokeWidth = 1.5f
                    },
                )
                drawCtx.canvas.drawRect(0f, bandTop, drawCtx.w, drawCtx.h, Paint().apply { color = bandBg })
                val bandTopRule =
                    Paint().apply {
                        color = withAlpha(Color.BLACK, 0.14f)
                        strokeWidth = 1.5f
                    }
                drawCtx.canvas.drawLine(0f, bandTop, drawCtx.w, bandTop, bandTopRule)
                if (drawCtx.hasAuthor) {
                    val authorPx = drawCtx.w * 0.054f
                    val authorPaint = makeTextPaint(bandInk, authorPx, Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL))
                    val clipped =
                        TextUtils.ellipsize(
                            drawCtx.req.author.trim(),
                            authorPaint,
                            drawCtx.contentWidth,
                            TextUtils.TruncateAt.END,
                        )
                    val bandTextY = bandTop + (drawCtx.h - bandTop) * 0.54f
                    drawCtx.canvas.drawText(clipped.toString(), drawCtx.padLeft, bandTextY, authorPaint)
                }
            },
        )
    }

    // -------------------------------------------------------------------------
    // TEXT MEASUREMENT & SCRIPT HELPERS
    // -------------------------------------------------------------------------

    @Suppress("LongParameterList")
    private fun measureTitleLayout(
        text: String,
        widthPx: Int,
        baseSizePx: Float,
        minSizePx: Float,
        color: Int,
        tf: Typeface,
        align: Layout.Alignment,
        maxLines: Int,
        maxHeightPx: Float,
        letterSpacing: Float = 0f,
    ): Pair<StaticLayout, Float> {
        var sizePx = baseSizePx
        var layout = buildStaticLayout(text, widthPx, sizePx, color, tf, align, maxLines, letterSpacing)
        var attempts = 0
        while (attempts < 6 && sizePx > minSizePx) {
            val truncated = layout.lineCount > 0 && layout.getEllipsisCount(layout.lineCount - 1) > 0
            val tooTall = layout.height > maxHeightPx
            if (!truncated && !tooTall) break
            sizePx = (sizePx * 0.88f).coerceAtLeast(minSizePx)
            layout = buildStaticLayout(text, widthPx, sizePx, color, tf, align, maxLines, letterSpacing)
            attempts++
        }
        return layout to sizePx
    }

    internal fun splitGraphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        val result = mutableListOf<String>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            val cluster = text.substring(start, end)
            if (cluster.isNotBlank()) {
                result.add(cluster)
            }
            start = end
            end = iterator.next()
        }
        return result
    }

    internal fun isShortCjkTitle(
        title: String,
        graphemes: List<String> = splitGraphemes(title.trim()),
    ): Boolean {
        if (graphemes.isEmpty() || graphemes.size > MAX_VERTICAL_CJK_GRAPHEMES) return false
        var hasCjk = false
        for (ch in title) {
            if (ch in 'A'..'Z' || ch in 'a'..'z') return false
            val block = Character.UnicodeBlock.of(ch)
            if (
                block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
                block == Character.UnicodeBlock.HIRAGANA ||
                block == Character.UnicodeBlock.KATAKANA ||
                block == Character.UnicodeBlock.HANGUL_SYLLABLES
            ) {
                hasCjk = true
            }
        }
        return hasCjk
    }

    private fun isShortLatinTitle(title: String): Boolean {
        val trimmed = title.trim()
        if (trimmed.isEmpty() || trimmed.length > SHORT_LATIN_MAX_CHARS) return false
        var hasLatin = false
        for (ch in trimmed) {
            if (ch.isLetter()) {
                if (ch.code <= 0x024F) {
                    hasLatin = true
                } else {
                    return false
                }
            }
        }
        return hasLatin
    }

    private fun makeTextPaint(
        color: Int,
        sizePx: Float,
        tf: Typeface,
        align: Paint.Align = Paint.Align.LEFT,
        letterSpacing: Float = 0f,
    ): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            textSize = sizePx
            typeface = tf
            textAlign = align
            if (letterSpacing != 0f) {
                this.letterSpacing = letterSpacing
            }
        }

    @Suppress("LongParameterList")
    private fun buildStaticLayout(
        text: String,
        width: Int,
        sizePx: Float,
        color: Int,
        tf: Typeface,
        align: Layout.Alignment,
        maxLines: Int,
        letterSpacing: Float = 0f,
    ): StaticLayout {
        val paint = makeTextPaint(color, sizePx, tf, letterSpacing = letterSpacing)
        return StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.coerceAtLeast(16))
            .setAlignment(align)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.15f)
            .build()
    }

    private fun drawStaticLayout(
        canvas: Canvas,
        layout: StaticLayout,
        x: Float,
        y: Float,
    ) {
        val save = canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun deriveAccentColor(
        bgColor: Int,
        isLightBg: Boolean,
    ): Int {
        val fallback = if (isLightBg) DEFAULT_ACCENT_LIGHT else DEFAULT_ACCENT_DARK
        return mixColors(bgColor, fallback, if (isLightBg) 0.55f else 0.72f)
    }

    private fun relativeLuminance(color: Int): Float {
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val b = Color.blue(color) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    private fun mixColors(
        a: Int,
        b: Int,
        fraction: Float,
    ): Int {
        val f = fraction.coerceIn(0f, 1f)
        val inv = 1f - f
        val r = (Color.red(a) * inv + Color.red(b) * f).toInt().coerceIn(0, 255)
        val g = (Color.green(a) * inv + Color.green(b) * f).toInt().coerceIn(0, 255)
        val bl = (Color.blue(a) * inv + Color.blue(b) * f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, bl)
    }
}
