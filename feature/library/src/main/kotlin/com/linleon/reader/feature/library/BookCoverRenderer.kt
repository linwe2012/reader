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
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookCoverTextLayout
import java.util.Locale
import kotlin.math.min

/**
 * Offscreen `android.graphics.Canvas` renderer producing complete, cached customizable covers
 * layered over the existing [CoverMaterialCache] relief shader (`BOOK_CLOTH`, `BINDERY_WEAVE`,
 * `MATTE_BOARD`).
 */
internal object BookCoverRenderer {
    private const val GOLD_LIGHT_BG = 0xFF8C6239.toInt()
    private const val GOLD_DARK_BG = 0xFFDFC28C.toInt()
    private const val TRIBAND_PAPER = 0xFFFAF6EE.toInt()
    private const val TRIBAND_INK = 0xFF1E1B18.toInt()
    private const val VERMILION_SEAL = 0xFFB83B2A.toInt()
    private const val RIBBON_LEFT = 0xFFB26B5C.toInt()
    private const val RIBBON_MID = 0xFFC78273.toInt()
    private const val RIBBON_RIGHT = 0xFF9F5D4E.toInt()
    private const val LIGHT_BG_LUMA_THRESHOLD = 0.45f
    private const val DEFAULT_ACCENT_DARK = 0xFF93C5FD.toInt()
    private const val DEFAULT_ACCENT_LIGHT = 0xFF8C6239.toInt()

    fun render(
        request: CoverRenderRequest,
        includeRelief: Boolean = true,
        materialShaderProvider: (isDarkBg: Boolean) -> BitmapShader? = { null },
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

        // 4. Decorative frame & finish
        drawFrameLayer(canvas, wf, hf, style.frame, style.binding, request.bgColorArgb, accentColor, isLightBg)

        // 5. Physical book binding silhouette
        drawBindingOverlay(canvas, wf, hf, style.binding, request.bgColorArgb, request.fgColorArgb, isLightBg)

        // 6. Content (Typography + Motif)
        val ctx = CoverDrawContext(canvas, wf, hf, request, accentColor, isLightBg)
        when (style.textLayout) {
            BookCoverTextLayout.CLASSIC -> drawClassicLayout(ctx)
            BookCoverTextLayout.CENTERED -> drawCenteredLayout(ctx)
            BookCoverTextLayout.TOP_SPLIT -> drawTopSplitLayout(ctx)
            BookCoverTextLayout.VERTICAL_SLIP -> drawVerticalSlipLayout(ctx)
            BookCoverTextLayout.PLAQUE -> drawPlaqueLayout(ctx)
            BookCoverTextLayout.EDITORIAL -> drawEditorialLayout(ctx)
            BookCoverTextLayout.OBI -> drawObiLayout(ctx)
        }

        // 7. Optional dusty-clay hanging bookmark ribbon (always on top of cover & band)
        if (style.showRibbon) {
            drawBookmarkRibbon(canvas, wf, hf, request.compact)
        }

        return bmp
    }

    /** Draws aligned grayscale masks for PBR synthesis (gilt foil, Spot-UV title ink, blind emboss pattern). */
    internal fun renderPbrMasks(request: CoverRenderRequest): CoverPbrMasks {
        val w = request.widthPx.coerceAtLeast(64)
        val h = request.heightPx.coerceAtLeast(96)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val style = request.style
        val isLightBg = relativeLuminance(request.bgColorArgb) >= LIGHT_BG_LUMA_THRESHOLD

        val giltBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val giltCanvas = Canvas(giltBmp)
        if (style.goldFoilEnabled) {
            val edgeLeft =
                when (style.binding) {
                    BookCoverBinding.STITCHED -> wf * 0.13f
                    BookCoverBinding.HARDCOVER -> wf * 0.095f
                    BookCoverBinding.FLAT -> wf * 0.045f
                }
            when (style.frame) {
                BookCoverFrame.ORNATE -> drawOrnateFrame(giltCanvas, wf, hf, edgeLeft, Color.WHITE)
                BookCoverFrame.LEATHER -> drawLeatherFrame(giltCanvas, wf, hf, style.binding, edgeLeft, Color.WHITE)
                else -> Unit
            }
            if (style.motifTint == com.linleon.reader.model.BookCoverMotifTint.GOLD &&
                style.motif != BookCoverMotif.NONE
            ) {
                val giltCtx = CoverDrawContext(giltCanvas, wf, hf, request, Color.WHITE, isLightBg)
                drawMotifForMask(giltCtx)
            }
        }

        val titleBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val titleCanvas = Canvas(titleBmp)
        val titleCtx = CoverDrawContext(titleCanvas, wf, hf, request, Color.WHITE, isLightBg)
        drawTitleOnlyMask(titleCtx)

        val patternBmp =
            if (style.blindEmbossPattern && style.pattern != com.linleon.reader.model.BookCoverPattern.NONE) {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                    val patScale = if (request.compact) wf / 320f else wf / 360f
                    BookCoverPatternsAndMotifs.drawPattern(
                        canvas = Canvas(bmp),
                        width = wf,
                        height = hf,
                        pattern = style.pattern,
                        intensity = com.linleon.reader.model.BookCoverPatternIntensity.BOLD,
                        placement = style.patternPlacement,
                        isLightBg = false,
                        scaleFactor = patScale.coerceAtLeast(0.45f),
                    )
                }
            } else {
                null
            }

        return CoverPbrMasks(
            giltMask = giltBmp,
            titleMask = titleBmp,
            patternMask = patternBmp,
            isGiltTextLayout =
                style.goldFoilEnabled &&
                    (style.frame == BookCoverFrame.ORNATE || style.frame == BookCoverFrame.LEATHER),
        )
    }

    private fun drawMotifForMask(ctx: CoverDrawContext) {
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f
        val my =
            when (ctx.style.motifPosition) {
                BookCoverMotifPosition.TOP -> ctx.h * 0.25f
                BookCoverMotifPosition.CENTER -> ctx.h * 0.52f
                BookCoverMotifPosition.BOTTOM -> ctx.h * 0.74f
            }
        val sizePx = ctx.motifSizePx
        BookCoverPatternsAndMotifs.drawMotif(
            canvas = ctx.canvas,
            motif = ctx.style.motif,
            centerX = cx,
            centerY = my,
            sizePx = sizePx,
            primaryColor = Color.WHITE,
            accentColor = Color.WHITE,
            isLightBg = false,
            tint = com.linleon.reader.model.BookCoverMotifTint.GOLD,
        )
    }

    private fun drawTitleOnlyMask(ctx: CoverDrawContext) {
        val textCtx =
            ctx.copy(
                req = ctx.req.copy(fgColorArgb = Color.WHITE),
                isLightBg = false,
            )
        val cx = textCtx.padLeft + textCtx.contentWidth * 0.5f
        when (textCtx.style.textLayout) {
            BookCoverTextLayout.CLASSIC -> {
                val labelPx = textCtx.w * 0.068f
                val titlePx = textCtx.w * if (textCtx.req.compact) 0.115f else 0.105f
                val titleLayout =
                    buildStaticLayout(
                        textCtx.req.title,
                        textCtx.contentWidth.toInt(),
                        titlePx,
                        Color.WHITE,
                        textCtx.typeface(bold = true),
                        Layout.Alignment.ALIGN_NORMAL,
                        maxLines = if (textCtx.req.compact) 3 else 4,
                    )
                val centerTop = textCtx.padTop + labelPx * 1.8f
                val authorTop = textCtx.h - textCtx.padBottom - labelPx * 1.2f
                val centerBot = if (textCtx.req.compact) textCtx.h - textCtx.padBottom else authorTop - labelPx * 0.8f
                val ty =
                    if (textCtx.hasMotif && textCtx.style.motifPosition == BookCoverMotifPosition.TOP) {
                        (centerTop + textCtx.motifSizePx * 1.12f).coerceAtLeast(centerTop)
                    } else if (textCtx.hasMotif) {
                        centerTop + textCtx.h * 0.05f
                    } else {
                        centerTop + ((centerBot - centerTop - titleLayout.height) * 0.45f).coerceAtLeast(0f)
                    }
                drawStaticLayout(textCtx.canvas, titleLayout, textCtx.padLeft, ty)
            }
            BookCoverTextLayout.CENTERED -> {
                val titleLayout =
                    buildStaticLayout(
                        textCtx.req.title,
                        textCtx.contentWidth.toInt(),
                        textCtx.w * 0.095f,
                        Color.WHITE,
                        textCtx.typeface(bold = true),
                        Layout.Alignment.ALIGN_CENTER,
                        maxLines = 3,
                    )
                val topBound = if (textCtx.isTriband) textCtx.h * 0.27f else textCtx.padTop
                val botBound = if (textCtx.isTriband) textCtx.h * 0.75f else textCtx.h - textCtx.padBottom
                val authorPx = textCtx.w * 0.052f
                val y =
                    when {
                        textCtx.hasMotif && textCtx.style.motifPosition == BookCoverMotifPosition.TOP -> {
                            val mSize = textCtx.motifSizePx * 0.85f
                            val totalH = mSize + authorPx + titleLayout.height + authorPx * 2.4f
                            topBound + ((botBound - topBound - totalH) * 0.5f).coerceAtLeast(0f) + mSize + authorPx
                        }
                        textCtx.hasMotif -> topBound
                        else -> {
                            val rem = botBound - topBound - titleLayout.height - authorPx * 2.5f
                            topBound + (rem * 0.5f).coerceAtLeast(0f)
                        }
                    }
                drawStaticLayout(textCtx.canvas, titleLayout, textCtx.padLeft, y)
            }
            BookCoverTextLayout.TOP_SPLIT -> {
                val leftAligned =
                    textCtx.style.frame == BookCoverFrame.BAUHAUS ||
                        textCtx.style.frame == BookCoverFrame.ACCENT_BAR
                val align = if (leftAligned) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER
                val titleLayout =
                    buildStaticLayout(
                        textCtx.req.title,
                        textCtx.contentWidth.toInt(),
                        textCtx.w * 0.098f,
                        Color.WHITE,
                        textCtx.typeface(bold = true),
                        align,
                        maxLines = 3,
                    )
                val topY = if (textCtx.isTriband) textCtx.h * 0.28f else textCtx.padTop
                val ty =
                    if (textCtx.hasMotif && textCtx.style.motifPosition == BookCoverMotifPosition.TOP) {
                        topY + textCtx.motifSizePx * 0.85f + textCtx.w * 0.036f
                    } else {
                        topY
                    }
                drawStaticLayout(textCtx.canvas, titleLayout, textCtx.padLeft, ty)
            }
            BookCoverTextLayout.VERTICAL_SLIP -> {
                val slipW = textCtx.w * 0.16f
                val slipH = textCtx.h * 0.62f
                val slipRight = textCtx.w - textCtx.w * 0.09f
                val slipLeft = slipRight - slipW
                val slipTop = textCtx.h * 0.09f
                val titleChars =
                    textCtx.req.title
                        .trim()
                        .take(10)
                val count = titleChars.length.coerceAtLeast(1)
                val charSize = min(slipW * 0.58f, (slipH * 0.84f) / count).coerceAtLeast(textCtx.w * 0.048f)
                val charPaint =
                    makeTextPaint(
                        Color.WHITE,
                        charSize,
                        Typeface.create(Typeface.SERIF, Typeface.BOLD),
                        Paint.Align.CENTER,
                    )
                val step = (slipH * 0.86f) / count
                var cy = slipTop + slipH * 0.07f + charSize * 0.85f
                for (ch in titleChars) {
                    textCtx.canvas.drawText(ch.toString(), slipLeft + slipW * 0.5f, cy, charPaint)
                    cy += step
                }
            }
            BookCoverTextLayout.PLAQUE -> {
                val plaquePad = textCtx.w * 0.055f
                val innerW = (textCtx.contentWidth - plaquePad * 2f).coerceAtLeast(24f)
                val authorPx = textCtx.w * 0.050f
                val titleLayout =
                    buildStaticLayout(
                        textCtx.req.title,
                        innerW.toInt(),
                        textCtx.w * 0.088f,
                        Color.WHITE,
                        textCtx.typeface(bold = true),
                        Layout.Alignment.ALIGN_CENTER,
                        maxLines = 3,
                    )
                val insideMotif =
                    if (textCtx.hasMotif && textCtx.style.motifPosition == BookCoverMotifPosition.CENTER) {
                        textCtx.motifSizePx * 0.62f
                    } else {
                        0f
                    }
                val cardH = plaquePad * 2f + insideMotif + titleLayout.height + authorPx * 2.4f
                val topShift =
                    if (textCtx.style.motifPosition == BookCoverMotifPosition.TOP && textCtx.hasMotif) {
                        textCtx.h * 0.10f
                    } else {
                        0f
                    }
                val cardTop = (textCtx.h - cardH) * 0.5f + topShift
                val ty = cardTop + plaquePad + if (insideMotif > 0f) insideMotif + authorPx * 0.5f else 0f
                drawStaticLayout(textCtx.canvas, titleLayout, cx - innerW * 0.5f, ty)
            }
            BookCoverTextLayout.EDITORIAL -> {
                val metaPx = textCtx.w * 0.042f
                val topMetaY = if (textCtx.isTriband) textCtx.h * 0.19f else textCtx.padTop + metaPx
                val titleY = if (textCtx.isTriband) textCtx.h * 0.31f else topMetaY + metaPx * 1.6f
                val titleLayout =
                    buildStaticLayout(
                        textCtx.req.title,
                        textCtx.contentWidth.toInt(),
                        textCtx.w * 0.105f,
                        Color.WHITE,
                        textCtx.typeface(bold = true),
                        Layout.Alignment.ALIGN_NORMAL,
                        maxLines = 3,
                    )
                drawStaticLayout(textCtx.canvas, titleLayout, textCtx.padLeft, titleY)
            }
            BookCoverTextLayout.OBI -> {
                val bandTop = textCtx.h * 0.68f
                val titleLayout =
                    buildStaticLayout(
                        textCtx.req.title,
                        textCtx.contentWidth.toInt(),
                        textCtx.w * 0.095f,
                        Color.WHITE,
                        textCtx.typeface(bold = true),
                        Layout.Alignment.ALIGN_NORMAL,
                        maxLines = 3,
                    )
                val ty =
                    if (textCtx.hasMotif && textCtx.style.motifPosition == BookCoverMotifPosition.TOP) {
                        textCtx.padTop + textCtx.motifSizePx * 0.85f + textCtx.h * 0.04f
                    } else {
                        textCtx.padTop + (bandTop - textCtx.padTop - titleLayout.height) * 0.42f
                    }
                drawStaticLayout(textCtx.canvas, titleLayout, textCtx.padLeft, ty)
            }
        }
    }

    internal data class CoverPbrMasks(
        val giltMask: Bitmap,
        val titleMask: Bitmap,
        val patternMask: Bitmap?,
        val isGiltTextLayout: Boolean,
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

        val padLeft: Float
            get() {
                val base =
                    when (style.binding) {
                        BookCoverBinding.STITCHED -> w * 0.16f
                        BookCoverBinding.HARDCOVER -> w * 0.125f
                        BookCoverBinding.FLAT -> w * 0.08f
                    }
                val frameExtra =
                    when (style.frame) {
                        BookCoverFrame.ORNATE, BookCoverFrame.LEATHER -> w * 0.045f
                        BookCoverFrame.ACCENT_BAR -> w * 0.03f
                        else -> 0f
                    }
                return base + frameExtra
            }

        val padRight: Float
            get() =
                when (style.frame) {
                    BookCoverFrame.ORNATE, BookCoverFrame.LEATHER -> w * 0.11f
                    else -> w * 0.08f
                }

        val padTop: Float
            get() =
                if (style.frame == BookCoverFrame.ORNATE || style.frame == BookCoverFrame.LEATHER) {
                    h * 0.095f
                } else {
                    h * 0.07f
                }

        val padBottom: Float get() = padTop

        val contentWidth: Float get() = (w - padLeft - padRight).coerceAtLeast(24f)

        val motifSizePx: Float
            get() {
                val frac =
                    when (style.motifSize) {
                        BookCoverMotifSize.SMALL -> 0.24f
                        BookCoverMotifSize.MEDIUM -> 0.34f
                        BookCoverMotifSize.LARGE -> 0.44f
                    }
                return min(contentWidth * 0.92f, w * frac)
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
                shader =
                    LinearGradient(
                        0f,
                        0f,
                        w,
                        h,
                        bgColor,
                        darker,
                        Shader.TileMode.CLAMP,
                    )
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
        val edgeLeft =
            when (binding) {
                BookCoverBinding.STITCHED -> w * 0.13f
                BookCoverBinding.HARDCOVER -> w * 0.095f
                BookCoverBinding.FLAT -> w * 0.045f
            }
        when (frame) {
            BookCoverFrame.CLEAN, BookCoverFrame.GLASS -> Unit
            BookCoverFrame.ACCENT_BAR -> {
                val barX = if (binding == BookCoverBinding.STITCHED) w * 0.15f else w * 0.11f
                val paint = Paint().apply { color = accent }
                canvas.drawRect(barX, 0f, barX + (w * 0.013f).coerceAtLeast(2f), h, paint)
            }
            BookCoverFrame.ORNATE -> drawOrnateFrame(canvas, w, h, edgeLeft, gold)
            BookCoverFrame.LINEN -> drawLinenCrossWeave(canvas, w, h)
            BookCoverFrame.LEATHER -> drawLeatherFrame(canvas, w, h, binding, edgeLeft, gold)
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

    private fun drawOrnateFrame(
        canvas: Canvas,
        w: Float,
        h: Float,
        edgeLeft: Float,
        gold: Int,
    ) {
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = withAlpha(gold, 0.68f)
                strokeWidth = (w * 0.005f).coerceAtLeast(1.2f)
            }
        val m = w * 0.045f
        val outer = RectF(edgeLeft, m, w - m, h - m)
        canvas.drawRect(outer, stroke)
        stroke.color = withAlpha(gold, 0.36f)
        val innerGap = w * 0.018f
        val inner = RectF(outer.left + innerGap, outer.top + innerGap, outer.right - innerGap, outer.bottom - innerGap)
        canvas.drawRect(inner, stroke)
        val cSize = w * 0.10f
        drawCornerFiligree(canvas, inner.left, inner.top, cSize, 0f, gold)
        drawCornerFiligree(canvas, inner.right, inner.top, cSize, 90f, gold)
        drawCornerFiligree(canvas, inner.right, inner.bottom, cSize, 180f, gold)
        drawCornerFiligree(canvas, inner.left, inner.bottom, cSize, 270f, gold)
    }

    @Suppress("LongParameterList")
    private fun drawCornerFiligree(
        canvas: Canvas,
        x: Float,
        y: Float,
        size: Float,
        angleDeg: Float,
        gold: Int,
    ) {
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angleDeg)
        val sc = size / 32f
        canvas.scale(sc, sc)
        val p =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = withAlpha(gold, 0.85f)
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
        canvas.drawCircle(5.5f, 5.5f, 1.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold })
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

    @Suppress("LongParameterList")
    private fun drawLeatherFrame(
        canvas: Canvas,
        w: Float,
        h: Float,
        binding: BookCoverBinding,
        edgeLeft: Float,
        gold: Int,
    ) {
        val vignette =
            Paint().apply {
                shader =
                    RadialGradient(
                        w * 0.5f,
                        h * 0.42f,
                        h * 0.65f,
                        Color.TRANSPARENT,
                        withAlpha(Color.BLACK, 0.40f),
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
                        withAlpha(Color.WHITE, 0.22f),
                        withAlpha(Color.BLACK, 0.35f),
                        Shader.TileMode.CLAMP,
                    )
                canvas.drawRect(0f, ry, ribW, ry + ribH, ribPaint)
            }
        }
        val m = w * 0.048f
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = withAlpha(gold, 0.60f)
                strokeWidth = (w * 0.005f).coerceAtLeast(1.2f)
            }
        canvas.drawRect(edgeLeft, m, w - m, h - m, stroke)
        stroke.color = withAlpha(gold, 0.30f)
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
        // Subtle bevel hairlines around board edges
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
        val shadowPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(Color.BLACK, 0.25f)
            }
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
    // TEXT LAYOUTS (7 total)
    // -------------------------------------------------------------------------

    private fun drawClassicLayout(ctx: CoverDrawContext) {
        val labelPx = ctx.w * 0.068f
        val titlePx = ctx.w * if (ctx.req.compact) 0.115f else 0.105f
        val formatPaint =
            makeTextPaint(
                color = withAlpha(ctx.req.fgColorArgb, 0.82f),
                sizePx = labelPx,
                tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
            )
        ctx.canvas.drawText(ctx.req.formatLabel, ctx.padLeft, ctx.padTop + labelPx, formatPaint)

        val titleLayout =
            buildStaticLayout(
                text = ctx.req.title,
                width = ctx.contentWidth.toInt(),
                sizePx = titlePx,
                color = ctx.req.fgColorArgb,
                tf = ctx.typeface(bold = true),
                align = Layout.Alignment.ALIGN_NORMAL,
                maxLines = if (ctx.req.compact) 3 else 4,
            )
        val authorTopY = ctx.h - ctx.padBottom - labelPx * 1.2f
        val centerAreaTop = ctx.padTop + labelPx * 1.8f
        val centerAreaBottom = if (ctx.req.compact) ctx.h - ctx.padBottom else authorTopY - labelPx * 0.8f
        if (ctx.hasMotif) {
            val mSize = ctx.motifSizePx
            val (motifY, titleY) =
                when (ctx.style.motifPosition) {
                    BookCoverMotifPosition.TOP ->
                        (centerAreaTop + mSize * 0.52f) to (centerAreaTop + mSize * 1.12f)
                    BookCoverMotifPosition.BOTTOM ->
                        (centerAreaBottom - mSize * 0.52f) to (centerAreaTop + ctx.h * 0.05f)
                    BookCoverMotifPosition.CENTER ->
                        ((centerAreaTop + centerAreaBottom) * 0.54f) to centerAreaTop
                }
            drawMotif(ctx, ctx.padLeft + ctx.contentWidth * 0.5f, motifY, mSize, ctx.req.fgColorArgb, ctx.isLightBg)
            drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, titleY.coerceAtLeast(centerAreaTop))
        } else {
            val ty = centerAreaTop + ((centerAreaBottom - centerAreaTop - titleLayout.height) * 0.45f).coerceAtLeast(0f)
            drawDebossedLayout(ctx, titleLayout, ctx.padLeft, ty)
        }
        if (!ctx.req.compact && ctx.req.author.isNotBlank()) {
            val authorPaint =
                makeTextPaint(
                    color = withAlpha(ctx.req.fgColorArgb, 0.82f),
                    sizePx = labelPx,
                    tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                )
            val clipped = TextUtils.ellipsize(ctx.req.author, authorPaint, ctx.contentWidth, TextUtils.TruncateAt.END)
            ctx.canvas.drawText(clipped.toString(), ctx.padLeft, ctx.h - ctx.padBottom, authorPaint)
        }
    }

    private fun drawCenteredLayout(ctx: CoverDrawContext) {
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f
        val titleColor =
            if (ctx.style.frame == BookCoverFrame.LEATHER && !ctx.isLightBg) {
                0xFFF5E9D3.toInt()
            } else {
                ctx.centerTextColor
            }
        val authorColor =
            if (ctx.style.frame == BookCoverFrame.LEATHER || ctx.style.frame == BookCoverFrame.ORNATE) {
                ctx.gold
            } else {
                ctx.centerTextColor
            }
        val titlePx = ctx.w * 0.095f
        val authorPx = ctx.w * 0.052f
        val titleLayout =
            buildStaticLayout(
                ctx.req.title,
                ctx.contentWidth.toInt(),
                titlePx,
                titleColor,
                ctx.typeface(bold = true),
                Layout.Alignment.ALIGN_CENTER,
                maxLines = 3,
            )
        val authorText = ctx.req.author.uppercase(Locale.getDefault())
        val authorLayout =
            buildStaticLayout(
                authorText,
                ctx.contentWidth.toInt(),
                authorPx,
                withAlpha(authorColor, 0.88f),
                ctx.typeface(italic = ctx.style.frame == BookCoverFrame.ORNATE),
                Layout.Alignment.ALIGN_CENTER,
                maxLines = 1,
            )
        val topBound = if (ctx.isTriband) ctx.h * 0.27f else ctx.padTop
        val botBound = if (ctx.isTriband) ctx.h * 0.75f else ctx.h - ctx.padBottom
        val ruleW = ctx.w * 0.14f
        val rulePaint =
            Paint().apply {
                color = withAlpha(authorColor, 0.55f)
                strokeWidth = (ctx.h * 0.0025f).coerceAtLeast(1f)
            }

        if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.CENTER) {
            drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, topBound)
            val mSize = ctx.motifSizePx
            val my = (topBound + titleLayout.height + botBound - authorLayout.height - authorPx) * 0.5f
            drawMotif(ctx, cx, my, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            val ay = botBound - authorLayout.height
            val ry = ay - authorPx * 0.6f
            ctx.canvas.drawLine(cx - ruleW * 0.5f, ry, cx + ruleW * 0.5f, ry, rulePaint)
            drawStaticLayout(ctx.canvas, authorLayout, ctx.padLeft, ay)
        } else if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.TOP) {
            val mSize = ctx.motifSizePx * 0.85f
            val totalH = mSize + authorPx + titleLayout.height + authorPx * 1.4f + authorLayout.height
            var y = topBound + ((botBound - topBound - totalH) * 0.5f).coerceAtLeast(0f)
            drawMotif(ctx, cx, y + mSize * 0.5f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            y += mSize + authorPx
            drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, y)
            y += titleLayout.height + authorPx * 0.7f
            ctx.canvas.drawLine(cx - ruleW * 0.5f, y, cx + ruleW * 0.5f, y, rulePaint)
            drawStaticLayout(ctx.canvas, authorLayout, ctx.padLeft, y + authorPx * 0.5f)
        } else if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.BOTTOM) {
            drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, topBound)
            val ry = topBound + titleLayout.height + authorPx * 0.7f
            ctx.canvas.drawLine(cx - ruleW * 0.5f, ry, cx + ruleW * 0.5f, ry, rulePaint)
            drawStaticLayout(ctx.canvas, authorLayout, ctx.padLeft, ry + authorPx * 0.5f)
            val mSize = ctx.motifSizePx * 0.88f
            drawMotif(ctx, cx, botBound - mSize * 0.5f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
        } else {
            val totalH = titleLayout.height + authorPx * 1.5f + authorLayout.height
            var y = topBound + ((botBound - topBound - totalH) * 0.5f).coerceAtLeast(0f)
            drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, y)
            y += titleLayout.height + authorPx * 0.7f
            ctx.canvas.drawLine(cx - ruleW * 0.5f, y, cx + ruleW * 0.5f, y, rulePaint)
            drawStaticLayout(ctx.canvas, authorLayout, ctx.padLeft, y + authorPx * 0.5f)
        }
    }

    private fun drawTopSplitLayout(ctx: CoverDrawContext) {
        val leftAligned = ctx.style.frame == BookCoverFrame.BAUHAUS || ctx.style.frame == BookCoverFrame.ACCENT_BAR
        val align = if (leftAligned) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f
        val titlePx = ctx.w * 0.098f
        val authorPx = ctx.w * 0.052f
        val titleLayout =
            buildStaticLayout(
                ctx.req.title,
                ctx.contentWidth.toInt(),
                titlePx,
                ctx.centerTextColor,
                ctx.typeface(bold = true),
                align,
                maxLines = 3,
            )
        val authorColor = if (ctx.isTriband) ctx.req.fgColorArgb else ctx.centerTextColor
        val authorLayout =
            buildStaticLayout(
                ctx.req.author.uppercase(Locale.getDefault()),
                ctx.contentWidth.toInt(),
                authorPx,
                withAlpha(authorColor, 0.88f),
                Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                align,
                maxLines = 1,
            )
        val topY = if (ctx.isTriband) ctx.h * 0.28f else ctx.padTop
        val authorY = if (ctx.isTriband) ctx.h * 0.86f else ctx.h - ctx.padBottom - authorLayout.height
        val rulePaint =
            Paint().apply {
                color = withAlpha(authorColor, 0.28f)
                strokeWidth = (ctx.h * 0.002f).coerceAtLeast(1f)
            }
        val ruleY = authorY - authorPx * 0.5f
        ctx.canvas.drawLine(ctx.padLeft, ruleY, ctx.padLeft + ctx.contentWidth, ruleY, rulePaint)
        drawStaticLayout(ctx.canvas, authorLayout, ctx.padLeft, authorY)

        if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.TOP) {
            val mSize = ctx.motifSizePx * 0.85f
            drawMotif(ctx, cx, topY + mSize * 0.5f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, topY + mSize + authorPx * 0.7f)
        } else {
            drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, topY)
            if (ctx.hasMotif) {
                val availTop = topY + titleLayout.height
                val availBot = if (ctx.isTriband) ctx.h * 0.76f else authorY - authorPx
                val mSize = min(ctx.motifSizePx, (availBot - availTop) * 0.92f)
                val my =
                    if (ctx.style.motifPosition == BookCoverMotifPosition.BOTTOM) {
                        availBot - mSize * 0.52f
                    } else {
                        (availTop + availBot) * 0.5f
                    }
                drawMotif(ctx, cx, my, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            }
        }
    }

    private fun drawVerticalSlipLayout(ctx: CoverDrawContext) {
        val slipW = ctx.w * 0.16f
        val slipH = ctx.h * 0.62f
        val slipRight = ctx.w - ctx.w * 0.09f
        val slipLeft = slipRight - slipW
        val slipTop = ctx.h * 0.09f
        val slipRect = RectF(slipLeft, slipTop, slipRight, slipTop + slipH)

        if (ctx.hasMotif) {
            val (mx, my) =
                when (ctx.style.motifPosition) {
                    BookCoverMotifPosition.TOP -> (ctx.w * 0.42f) to (ctx.h * 0.25f)
                    BookCoverMotifPosition.CENTER -> (ctx.w * 0.42f) to (ctx.h * 0.50f)
                    BookCoverMotifPosition.BOTTOM -> (ctx.w * 0.56f) to (ctx.h * 0.79f)
                }
            drawMotif(ctx, mx, my, ctx.motifSizePx * 0.95f, ctx.req.fgColorArgb, ctx.isLightBg)
        }

        // Paper title cartouche (古籍题签)
        ctx.canvas.drawRect(slipRect, Paint().apply { color = 0xFFF6F1E3.toInt() })
        val borderPaint =
            Paint().apply {
                style = Paint.Style.STROKE
                color = 0xFF231F1B.toInt()
                strokeWidth = (ctx.w * 0.004f).coerceAtLeast(1.2f)
            }
        ctx.canvas.drawRect(slipRect, borderPaint)
        val inset = ctx.w * 0.014f
        borderPaint.alpha = 140
        ctx.canvas.drawRect(
            slipRect.left + inset,
            slipRect.top + inset,
            slipRect.right - inset,
            slipRect.bottom - inset,
            borderPaint,
        )

        // Draw upright characters vertically inside slip
        val titleChars =
            ctx.req.title
                .trim()
                .take(10)
        val charCount = titleChars.length.coerceAtLeast(1)
        val charSize = min(slipW * 0.58f, (slipH * 0.84f) / charCount).coerceAtLeast(ctx.w * 0.048f)
        val charPaint =
            makeTextPaint(
                color = 0xFF231F1B.toInt(),
                sizePx = charSize,
                tf = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                align = Paint.Align.CENTER,
            )
        val step = (slipH * 0.86f) / charCount
        var cy = slipTop + slipH * 0.07f + charSize * 0.85f
        for (ch in titleChars) {
            ctx.canvas.drawText(ch.toString(), slipRect.centerX(), cy, charPaint)
            cy += step
        }

        // Vermilion seal stamp + author bottom left
        val sealSize = ctx.w * 0.09f
        val sealX = ctx.padLeft
        val sealY = ctx.h - ctx.padBottom - sealSize
        val sealRect = RectF(sealX, sealY, sealX + sealSize, sealY + sealSize)
        val sealPaintBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VERMILION_SEAL }
        ctx.canvas.drawRoundRect(sealRect, sealSize * 0.14f, sealSize * 0.14f, sealPaintBg)
        val sealPaint =
            makeTextPaint(
                color = 0xFFFAF5EE.toInt(),
                sizePx = sealSize * 0.56f,
                tf = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                align = Paint.Align.CENTER,
            )
        ctx.canvas.drawText("印", sealRect.centerX(), sealRect.centerY() + sealSize * 0.2f, sealPaint)

        val authorPaint =
            makeTextPaint(
                color = withAlpha(ctx.req.fgColorArgb, 0.90f),
                sizePx = ctx.w * 0.052f,
                tf = Typeface.create(Typeface.SERIF, Typeface.NORMAL),
            )
        val maxAuthorW = (ctx.w - (sealRect.right + sealSize * 0.3f) - ctx.padRight).coerceAtLeast(16f)
        val clipped = TextUtils.ellipsize(ctx.req.author, authorPaint, maxAuthorW, TextUtils.TruncateAt.END)
        val authorX = sealRect.right + sealSize * 0.3f
        val authorBaselineY = sealRect.centerY() + sealSize * 0.18f
        ctx.canvas.drawText(clipped.toString(), authorX, authorBaselineY, authorPaint)
    }

    private fun drawPlaqueLayout(ctx: CoverDrawContext) {
        val isGlass = ctx.style.frame == BookCoverFrame.GLASS
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f
        val titlePx = ctx.w * 0.088f
        val authorPx = ctx.w * 0.050f
        val plaquePad = ctx.w * 0.055f
        val innerW = (ctx.contentWidth - plaquePad * 2f).coerceAtLeast(24f)
        val titleLayout =
            buildStaticLayout(
                ctx.req.title,
                innerW.toInt(),
                titlePx,
                ctx.centerTextColor,
                ctx.typeface(bold = true),
                Layout.Alignment.ALIGN_CENTER,
                maxLines = 3,
            )
        val authorLayout =
            buildStaticLayout(
                ctx.req.author,
                innerW.toInt(),
                authorPx,
                withAlpha(ctx.centerTextColor, 0.85f),
                Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
                Layout.Alignment.ALIGN_CENTER,
                maxLines = 1,
            )
        val insideMotif =
            if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.CENTER) {
                ctx.motifSizePx * 0.62f
            } else {
                0f
            }
        val cardH = plaquePad * 2f + insideMotif + titleLayout.height + authorPx * 1.4f + authorLayout.height
        val topShift = if (ctx.style.motifPosition == BookCoverMotifPosition.TOP && ctx.hasMotif) ctx.h * 0.10f else 0f
        val cardTop = (ctx.h - cardH) * 0.5f + topShift
        val cardRect = RectF(ctx.padLeft, cardTop, ctx.padLeft + ctx.contentWidth, cardTop + cardH)
        val radius = if (isGlass) ctx.w * 0.045f else ctx.w * 0.012f
        val cardFill =
            if (isGlass) {
                if (ctx.centerBgIsLight) withAlpha(Color.WHITE, 0.64f) else withAlpha(Color.WHITE, 0.16f)
            } else {
                if (ctx.centerBgIsLight) withAlpha(Color.WHITE, 0.44f) else withAlpha(Color.BLACK, 0.24f)
            }
        val cardBorder =
            if (ctx.centerBgIsLight) withAlpha(0xFF2A241E.toInt(), 0.30f) else withAlpha(Color.WHITE, 0.30f)
        ctx.canvas.drawRoundRect(cardRect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardFill })
        val bPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = cardBorder
                strokeWidth = (ctx.w * 0.004f).coerceAtLeast(1.2f)
            }
        ctx.canvas.drawRoundRect(cardRect, radius, radius, bPaint)

        var y = cardTop + plaquePad
        if (insideMotif > 0f) {
            drawMotif(ctx, cx, y + insideMotif * 0.5f, insideMotif, ctx.centerTextColor, ctx.centerBgIsLight)
            y += insideMotif + authorPx * 0.5f
        }
        drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft + plaquePad, y)
        y += titleLayout.height + authorPx * 0.65f
        val rw = ctx.w * 0.12f
        val divPaint =
            Paint().apply {
                color = withAlpha(ctx.centerTextColor, 0.42f)
                strokeWidth = 1.2f
            }
        ctx.canvas.drawLine(cx - rw * 0.5f, y, cx + rw * 0.5f, y, divPaint)
        drawStaticLayout(ctx.canvas, authorLayout, ctx.padLeft + plaquePad, y + authorPx * 0.45f)

        if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.TOP) {
            val topSize = min(ctx.motifSizePx * 0.8f, cardTop * 0.72f)
            drawMotif(ctx, cx, cardTop * 0.52f, topSize, ctx.centerTextColor, ctx.centerBgIsLight)
        } else if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.BOTTOM) {
            val avail = ctx.h - cardRect.bottom
            val botSize = min(ctx.motifSizePx * 0.8f, avail * 0.72f)
            drawMotif(ctx, cx, cardRect.bottom + avail * 0.5f, botSize, ctx.centerTextColor, ctx.centerBgIsLight)
        }
    }

    private fun drawEditorialLayout(ctx: CoverDrawContext) {
        val initial =
            ctx.req.title
                .trim()
                .firstOrNull()
                ?.uppercaseChar()
                ?.toString()
                ?: "B"
        val wmPaint =
            makeTextPaint(
                color = withAlpha(ctx.req.fgColorArgb, 0.11f),
                sizePx = ctx.w * 0.72f,
                tf = Typeface.create(Typeface.SERIF, Typeface.BOLD),
                align = Paint.Align.RIGHT,
            )
        ctx.canvas.drawText(initial, ctx.w * 1.03f, ctx.h * 0.99f, wmPaint)

        val metaPx = ctx.w * 0.042f
        val metaPaint =
            makeTextPaint(
                color = withAlpha(ctx.req.fgColorArgb, 0.76f),
                sizePx = metaPx,
                tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
            )
        val topMetaY = if (ctx.isTriband) ctx.h * 0.19f else ctx.padTop + metaPx
        ctx.canvas.drawText("VOL. I", ctx.padLeft, topMetaY, metaPaint)
        metaPaint.textAlign = Paint.Align.RIGHT
        ctx.canvas.drawText("EDITION", ctx.padLeft + ctx.contentWidth, topMetaY, metaPaint)
        val rulePaint =
            Paint().apply {
                color = withAlpha(ctx.req.fgColorArgb, 0.5f)
                strokeWidth = (ctx.h * 0.002f).coerceAtLeast(1f)
            }
        val topRuleY = topMetaY + metaPx * 0.55f
        ctx.canvas.drawLine(ctx.padLeft, topRuleY, ctx.padLeft + ctx.contentWidth, topRuleY, rulePaint)

        val titleY = if (ctx.isTriband) ctx.h * 0.31f else topMetaY + metaPx * 1.6f
        val titleLayout =
            buildStaticLayout(
                ctx.req.title,
                ctx.contentWidth.toInt(),
                ctx.w * 0.105f,
                ctx.centerTextColor,
                ctx.typeface(bold = true),
                Layout.Alignment.ALIGN_NORMAL,
                maxLines = 3,
            )
        drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, titleY)

        val authorPx = ctx.w * 0.052f
        val authorY = ctx.h - ctx.padBottom
        val authorRuleY = authorY - authorPx * 1.35f
        ctx.canvas.drawLine(ctx.padLeft, authorRuleY, ctx.padLeft + ctx.contentWidth, authorRuleY, rulePaint)
        val authorPaint =
            makeTextPaint(
                color = withAlpha(ctx.req.fgColorArgb, 0.90f),
                sizePx = authorPx,
                tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
            )
        val upperAuthor = ctx.req.author.uppercase(Locale.getDefault())
        val clipped = TextUtils.ellipsize(upperAuthor, authorPaint, ctx.contentWidth, TextUtils.TruncateAt.END)
        ctx.canvas.drawText(clipped.toString(), ctx.padLeft, authorY, authorPaint)

        if (ctx.hasMotif) {
            val mSize = ctx.motifSizePx
            val my =
                when (ctx.style.motifPosition) {
                    BookCoverMotifPosition.TOP -> titleY + titleLayout.height + mSize * 0.65f
                    BookCoverMotifPosition.CENTER -> (titleY + titleLayout.height + authorY - authorPx * 1.5f) * 0.5f
                    BookCoverMotifPosition.BOTTOM -> authorY - authorPx * 1.8f - mSize * 0.5f
                }
            drawMotif(ctx, ctx.padLeft + ctx.contentWidth * 0.5f, my, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
        }
    }

    private fun drawObiLayout(ctx: CoverDrawContext) {
        val bandTop = ctx.h * 0.68f
        val bandBg = if (ctx.isLightBg) 0xFF2D3A3A.toInt() else 0xFFF4EFE4.toInt()
        val bandInk = if (ctx.isLightBg) 0xFFF5F2EB.toInt() else 0xFF24201C.toInt()
        val cx = ctx.padLeft + ctx.contentWidth * 0.5f

        val titleLayout =
            buildStaticLayout(
                ctx.req.title,
                ctx.contentWidth.toInt(),
                ctx.w * 0.095f,
                ctx.centerTextColor,
                ctx.typeface(bold = true),
                Layout.Alignment.ALIGN_NORMAL,
                maxLines = 3,
            )
        val titleY =
            if (ctx.hasMotif && ctx.style.motifPosition == BookCoverMotifPosition.TOP) {
                val mSize = ctx.motifSizePx * 0.85f
                drawMotif(ctx, cx, ctx.padTop + mSize * 0.5f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
                ctx.padTop + mSize + ctx.h * 0.04f
            } else {
                ctx.padTop + (bandTop - ctx.padTop - titleLayout.height) * 0.42f
            }
        drawStaticLayout(ctx.canvas, titleLayout, ctx.padLeft, titleY)
        ctx.canvas.drawLine(
            ctx.padLeft,
            titleY + titleLayout.height + ctx.h * 0.025f,
            ctx.padLeft + ctx.w * 0.10f,
            titleY + titleLayout.height + ctx.h * 0.025f,
            Paint().apply {
                color = withAlpha(ctx.centerTextColor, 0.45f)
                strokeWidth = 1.5f
            },
        )
        if (ctx.hasMotif && ctx.style.motifPosition != BookCoverMotifPosition.TOP) {
            val mSize = min(ctx.motifSizePx * 0.78f, (bandTop - (titleY + titleLayout.height)) * 0.82f)
            if (mSize > 16f) {
                drawMotif(ctx, cx, bandTop - mSize * 0.58f, mSize, ctx.centerTextColor, ctx.centerBgIsLight)
            }
        }

        // Paper belly-band (sits smooth above spine ridge)
        ctx.canvas.drawRect(0f, bandTop, ctx.w, ctx.h, Paint().apply { color = bandBg })
        val bandTopRule =
            Paint().apply {
                color = withAlpha(Color.BLACK, 0.14f)
                strokeWidth = 1.5f
            }
        ctx.canvas.drawLine(0f, bandTop, ctx.w, bandTop, bandTopRule)
        val authorPx = ctx.w * 0.055f
        val authorPaint = makeTextPaint(bandInk, authorPx, Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL))
        val tagW = ctx.w * 0.14f
        val maxAuthorW = (ctx.contentWidth - tagW - 8f).coerceAtLeast(16f)
        val clipped = TextUtils.ellipsize(ctx.req.author, authorPaint, maxAuthorW, TextUtils.TruncateAt.END)
        val bandTextY = bandTop + (ctx.h - bandTop) * 0.36f
        ctx.canvas.drawText(clipped.toString(), ctx.padLeft, bandTextY, authorPaint)

        val tagLeft = ctx.w - ctx.padRight - tagW
        val tagRect = RectF(tagLeft, bandTextY - authorPx * 0.9f, ctx.w - ctx.padRight, bandTextY + authorPx * 0.25f)
        ctx.canvas.drawRoundRect(
            tagRect,
            3f,
            3f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = withAlpha(bandInk, 0.65f)
                strokeWidth = 1.1f
            },
        )
        val tagPaint =
            makeTextPaint(
                color = withAlpha(bandInk, 0.80f),
                sizePx = authorPx * 0.62f,
                tf = Typeface.create(Typeface.SERIF, Typeface.NORMAL),
                align = Paint.Align.CENTER,
            )
        ctx.canvas.drawText("文庫", tagRect.centerX(), tagRect.centerY() + authorPx * 0.22f, tagPaint)

        val divY = bandTop + (ctx.h - bandTop) * 0.60f
        val divPaint =
            Paint().apply {
                color = withAlpha(bandInk, 0.20f)
                strokeWidth = 1f
            }
        ctx.canvas.drawLine(ctx.padLeft, divY, ctx.w - ctx.padRight, divY, divPaint)
        val subPaint =
            makeTextPaint(
                color = withAlpha(bandInk, 0.72f),
                sizePx = ctx.w * 0.038f,
                tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
            )
        ctx.canvas.drawText("EDITION", ctx.padLeft, bandTop + (ctx.h - bandTop) * 0.82f, subPaint)
    }

    private fun drawDebossedLayout(
        ctx: CoverDrawContext,
        layout: StaticLayout,
        x: Float,
        y: Float,
    ) {
        val bevel = (ctx.w * 0.004f).coerceAtLeast(1f)
        val inset =
            buildStaticLayout(
                ctx.req.title,
                ctx.contentWidth.toInt(),
                ctx.w * if (ctx.req.compact) 0.115f else 0.105f,
                withAlpha(mixColors(ctx.req.bgColorArgb, Color.BLACK, 0.48f), 0.68f),
                ctx.typeface(bold = true),
                Layout.Alignment.ALIGN_NORMAL,
                maxLines = if (ctx.req.compact) 3 else 4,
            )
        drawStaticLayout(ctx.canvas, inset, x, y - bevel)
        drawStaticLayout(ctx.canvas, layout, x, y)
    }

    @Suppress("LongParameterList")
    private fun drawMotif(
        ctx: CoverDrawContext,
        cx: Float,
        cy: Float,
        sizePx: Float,
        primaryColor: Int,
        isLightBg: Boolean,
    ) {
        BookCoverPatternsAndMotifs.drawMotif(
            canvas = ctx.canvas,
            motif = ctx.style.motif,
            centerX = cx,
            centerY = cy,
            sizePx = sizePx,
            primaryColor = primaryColor,
            accentColor = ctx.accent,
            isLightBg = isLightBg,
            tint = ctx.style.motifTint,
        )
    }

    private fun makeTextPaint(
        color: Int,
        sizePx: Float,
        tf: Typeface,
        align: Paint.Align = Paint.Align.LEFT,
    ): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            textSize = sizePx
            typeface = tf
            textAlign = align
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
    ): StaticLayout {
        val paint = makeTextPaint(color, sizePx, tf)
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
