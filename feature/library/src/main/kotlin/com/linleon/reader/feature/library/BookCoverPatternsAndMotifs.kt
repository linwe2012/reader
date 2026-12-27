package com.linleon.reader.feature.library

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import com.linleon.reader.model.BookCoverMotif
import com.linleon.reader.model.BookCoverMotifTint
import com.linleon.reader.model.BookCoverPattern
import com.linleon.reader.model.BookCoverPatternIntensity
import com.linleon.reader.model.BookCoverPatternPlacement

/** Renders tileable repeating background patterns and 120×120 vector motifs onto Android [Canvas]. */
internal object BookCoverPatternsAndMotifs {
    private const val INK_DARK_ARGB = 0xFF2B2219.toInt()
    private const val INK_LIGHT_ARGB = 0xFFF6EFE2.toInt()
    private const val GOLD_LIGHT_BG_ARGB = 0xFF8C6239.toInt()
    private const val GOLD_DARK_BG_ARGB = 0xFFDFC28C.toInt()
    private const val DUOTONE_DARK_STROKE_ARGB = 0xFF2C251F.toInt()
    private const val DUOTONE_LIGHT_STROKE_ARGB = 0xFFF6EFE4.toInt()
    private const val DUOTONE_ACCENT_ARGB = 0xFFC8553D.toInt()
    private const val MOTIF_VIEWPORT = 120f

    fun drawPattern(
        canvas: Canvas,
        width: Float,
        height: Float,
        pattern: BookCoverPattern,
        intensity: BookCoverPatternIntensity,
        placement: BookCoverPatternPlacement,
        isLightBg: Boolean,
        scaleFactor: Float,
    ) {
        if (pattern == BookCoverPattern.NONE) return
        val ink = if (isLightBg) INK_DARK_ARGB else INK_LIGHT_ARGB
        val tile = buildPatternTile(pattern, ink)
        val shader =
            BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                setLocalMatrix(Matrix().apply { setScale(scaleFactor, scaleFactor) })
            }
        val fillPaint =
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                this.shader = shader
                alpha = (255 * intensity.alpha).toInt().coerceIn(0, 255)
            }
        when (placement) {
            BookCoverPatternPlacement.FULL -> canvas.drawRect(0f, 0f, width, height, fillPaint)
            BookCoverPatternPlacement.BORDER -> drawBorderPattern(canvas, width, height, fillPaint)
            BookCoverPatternPlacement.BAND -> drawBandPattern(canvas, width, height, fillPaint, ink, intensity.alpha)
        }
        tile.recycle()
    }

    private fun drawBorderPattern(
        canvas: Canvas,
        width: Float,
        height: Float,
        fillPaint: Paint,
    ) {
        val layer = canvas.saveLayer(0f, 0f, width, height, null)
        canvas.drawRect(0f, 0f, width, height, fillPaint)
        val clearPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
        val inner = RectF(width * 0.12f, height * 0.09f, width * 0.88f, height * 0.91f)
        val radius = width * 0.025f
        canvas.drawRoundRect(inner, radius, radius, clearPaint)
        canvas.restoreToCount(layer)
    }

    private fun drawBandPattern(
        canvas: Canvas,
        width: Float,
        height: Float,
        fillPaint: Paint,
        ink: Int,
        alpha: Float,
    ) {
        val top = height * 0.64f
        val bottom = height * 0.86f
        canvas.drawRect(0f, top, width, bottom, fillPaint)
        val linePaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink
                strokeWidth = (width * 0.004f).coerceAtLeast(1f)
                this.alpha = (255 * alpha * 0.5f).toInt().coerceIn(0, 255)
            }
        canvas.drawLine(0f, top, width, top, linePaint)
        canvas.drawLine(0f, bottom, width, bottom, linePaint)
    }

    private fun buildPatternTile(
        pattern: BookCoverPattern,
        ink: Int,
    ): Bitmap {
        val (tw, th) =
            when (pattern) {
                BookCoverPattern.SEIGAIHA -> 80 to 40
                BookCoverPattern.ART_DECO -> 72 to 72
                BookCoverPattern.CLOUD -> 104 to 64
                BookCoverPattern.BOTANICAL -> 88 to 88
                BookCoverPattern.FRETWORK -> 64 to 64
                BookCoverPattern.CELESTIAL -> 96 to 96
                BookCoverPattern.HERRINGBONE -> 48 to 48
                BookCoverPattern.NONE -> 16 to 16
            }
        val bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(2f, 2f)
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = ink
                strokeWidth = 1.15f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
        val fill =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = ink
            }
        when (pattern) {
            BookCoverPattern.SEIGAIHA -> drawSeigaihaTile(c, stroke)
            BookCoverPattern.ART_DECO -> drawArtDecoTile(c, stroke)
            BookCoverPattern.CLOUD -> drawCloudTile(c, stroke)
            BookCoverPattern.BOTANICAL -> drawBotanicalTile(c, stroke, fill)
            BookCoverPattern.FRETWORK -> drawFretworkTile(c, stroke)
            BookCoverPattern.CELESTIAL -> drawCelestialTile(c, stroke, fill)
            BookCoverPattern.HERRINGBONE -> drawHerringboneTile(c, stroke)
            BookCoverPattern.NONE -> Unit
        }
        return bmp
    }

    private fun drawSeigaihaTile(
        c: Canvas,
        stroke: Paint,
    ) {
        for (r in floatArrayOf(20f, 14f, 8f)) {
            c.drawArc(20f - r, 20f - r, 20f + r, 20f + r, 180f, 180f, false, stroke)
            c.drawArc(-r, 10f - r, r, 10f + r, 180f, 180f, false, stroke)
            c.drawArc(40f - r, 10f - r, 40f + r, 10f + r, 180f, 180f, false, stroke)
        }
    }

    private fun drawArtDecoTile(
        c: Canvas,
        stroke: Paint,
    ) {
        stroke.strokeWidth = 1.1f
        for (r in floatArrayOf(18f, 12f, 6f)) {
            c.drawArc(18f - r, 36f - r, 18f + r, 36f + r, 180f, 180f, false, stroke)
        }
        c.drawLine(18f, 36f, 18f, 18f, stroke)
        c.drawLine(18f, 36f, 6f, 23f, stroke)
        c.drawLine(18f, 36f, 30f, 23f, stroke)
        c.drawArc(-18f, 0f, 18f, 36f, 180f, 180f, false, stroke)
        c.drawArc(18f, 0f, 54f, 36f, 180f, 180f, false, stroke)
    }

    private fun drawCloudTile(
        c: Canvas,
        stroke: Paint,
    ) {
        val path =
            Path().apply {
                moveTo(6f, 22f)
                cubicTo(6f, 16f, 14f, 15f, 17f, 18f)
                cubicTo(19f, 11f, 29f, 10f, 32f, 16f)
                cubicTo(37f, 14f, 44f, 17f, 43f, 22f)
                cubicTo(41f, 26f, 33f, 25f, 31f, 23f)
                moveTo(12f, 22f)
                cubicTo(15f, 25f, 22f, 25f, 25f, 22f)
                moveTo(32f, 6f)
                cubicTo(35f, 2f, 43f, 2f, 46f, 6f)
                moveTo(0f, 8f)
                cubicTo(4f, 5f, 10f, 5f, 13f, 8f)
            }
        c.drawPath(path, stroke)
    }

    private fun drawBotanicalTile(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
    ) {
        val path =
            Path().apply {
                moveTo(22f, 0f)
                cubicTo(15f, 11f, 29f, 33f, 22f, 44f)
                moveTo(20f, 12f)
                cubicTo(12f, 9f, 8f, 13f, 12f, 18f)
                cubicTo(16f, 19f, 19f, 16f, 20f, 12f)
                close()
                moveTo(24f, 28f)
                cubicTo(32f, 25f, 36f, 29f, 32f, 34f)
                cubicTo(28f, 35f, 25f, 32f, 24f, 28f)
                close()
            }
        c.drawPath(path, stroke)
        c.drawCircle(11f, 31f, 1.3f, fill)
        c.drawCircle(34f, 13f, 1.3f, fill)
    }

    private fun drawFretworkTile(
        c: Canvas,
        stroke: Paint,
    ) {
        val path =
            Path().apply {
                moveTo(0f, 4f)
                lineTo(28f, 4f)
                lineTo(28f, 28f)
                lineTo(4f, 28f)
                lineTo(4f, 8f)
                lineTo(24f, 8f)
                lineTo(24f, 24f)
                lineTo(8f, 24f)
                lineTo(8f, 12f)
                lineTo(20f, 12f)
                lineTo(20f, 20f)
                lineTo(12f, 20f)
                lineTo(12f, 16f)
                lineTo(16f, 16f)
                moveTo(0f, 32f)
                lineTo(32f, 32f)
                lineTo(32f, 0f)
            }
        c.drawPath(path, stroke)
    }

    private fun drawCelestialTile(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
    ) {
        stroke.strokeWidth = 0.95f
        stroke.pathEffect = DashPathEffect(floatArrayOf(2f, 3f), 0f)
        c.drawCircle(24f, 24f, 16f, stroke)
        stroke.pathEffect = null
        c.drawCircle(24f, 24f, 7f, stroke)
        val star =
            Path().apply {
                moveTo(24f, 18f)
                lineTo(25.2f, 22.8f)
                lineTo(30f, 24f)
                lineTo(25.2f, 25.2f)
                lineTo(24f, 30f)
                lineTo(22.8f, 25.2f)
                lineTo(18f, 24f)
                lineTo(22.8f, 22.8f)
                close()
            }
        c.drawPath(star, fill)
        c.drawCircle(8f, 10f, 1.2f, fill)
        c.drawCircle(40f, 38f, 1.4f, fill)
        c.drawCircle(40f, 10f, 0.9f, fill)
    }

    private fun drawHerringboneTile(
        c: Canvas,
        stroke: Paint,
    ) {
        val path =
            Path().apply {
                moveTo(0f, 6f)
                lineTo(12f, 18f)
                lineTo(24f, 6f)
                moveTo(0f, 18f)
                lineTo(12f, 30f)
                lineTo(24f, 18f)
                moveTo(0f, -6f)
                lineTo(12f, 6f)
                lineTo(24f, -6f)
            }
        c.drawPath(path, stroke)
    }

    @Suppress("LongParameterList")
    fun drawMotif(
        canvas: Canvas,
        motif: BookCoverMotif,
        centerX: Float,
        centerY: Float,
        sizePx: Float,
        primaryColor: Int,
        accentColor: Int,
        isLightBg: Boolean,
        tint: BookCoverMotifTint,
        forMask: Boolean = false,
    ) {
        if (motif == BookCoverMotif.NONE || sizePx <= 2f) return
        val gold =
            if (forMask) {
                android.graphics.Color.WHITE
            } else if (isLightBg) {
                GOLD_LIGHT_BG_ARGB
            } else {
                GOLD_DARK_BG_ARGB
            }
        val strokeCol =
            if (forMask) {
                android.graphics.Color.WHITE
            } else {
                when (tint) {
                    BookCoverMotifTint.GOLD -> gold
                    BookCoverMotifTint.DUOTONE -> if (isLightBg) DUOTONE_DARK_STROKE_ARGB else DUOTONE_LIGHT_STROKE_ARGB
                    BookCoverMotifTint.AUTO -> primaryColor
                }
            }
        val fillAcc =
            if (forMask) {
                android.graphics.Color.WHITE
            } else {
                when (tint) {
                    BookCoverMotifTint.GOLD -> gold
                    BookCoverMotifTint.DUOTONE -> DUOTONE_ACCENT_ARGB
                    BookCoverMotifTint.AUTO -> accentColor
                }
            }
        val save = canvas.save()
        canvas.translate(centerX - sizePx * 0.5f, centerY - sizePx * 0.5f)
        val sc = sizePx / MOTIF_VIEWPORT
        canvas.scale(sc, sc)
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = strokeCol
                strokeWidth = 1.6f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
        val fill =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = strokeCol
            }
        when (motif) {
            BookCoverMotif.FLORAL -> drawFloral(canvas, stroke, fill, tint)
            BookCoverMotif.PENCIL_PEAK -> drawPencilPeak(canvas, stroke, fill, fillAcc, gold, isLightBg, tint)
            BookCoverMotif.CRIMSON_SUN -> drawCrimsonSun(canvas, stroke, fill, fillAcc, gold, isLightBg, tint)
            BookCoverMotif.QUILL -> drawQuill(canvas, stroke, fill, fillAcc)
            BookCoverMotif.MOON_STARS -> drawMoonStars(canvas, stroke, fill, fillAcc)
            BookCoverMotif.BAMBOO -> drawBamboo(canvas, stroke, fill)
            BookCoverMotif.SHANSHUI -> drawShanshui(canvas, stroke, fill, fillAcc, tint)
            BookCoverMotif.COMPASS -> drawCompass(canvas, stroke, fill, fillAcc)
            BookCoverMotif.OPEN_BOOK -> drawOpenBook(canvas, stroke, fill, fillAcc)
            BookCoverMotif.ARCH_LAMP -> drawArchLamp(canvas, stroke, fill, fillAcc, tint)
            BookCoverMotif.CRANE -> drawCrane(canvas, stroke, fill, fillAcc, tint)
            BookCoverMotif.EIGHT_POINT_STAR -> drawEightPointStar(canvas, fill, strokeCol)
            BookCoverMotif.NONE -> Unit
        }
        canvas.restoreToCount(save)
    }

    private fun drawEightPointStar(
        c: Canvas,
        fill: Paint,
        color: Int,
    ) {
        fill.color = color
        val cx = 60f
        val cy = 60f
        val outerMajor = 46f
        val outerMinor = 28f
        val inner = 9.5f
        val star = Path()
        for (i in 0 until 16) {
            val angle = Math.toRadians(i * 22.5 - 90.0)
            val r =
                when {
                    i % 4 == 0 -> outerMajor
                    i % 2 == 0 -> outerMinor
                    else -> inner
                }
            val x = cx + (kotlin.math.cos(angle) * r).toFloat()
            val y = cy + (kotlin.math.sin(angle) * r).toFloat()
            if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
        }
        star.close()
        c.drawPath(star, fill)
    }

    private fun drawFloral(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        tint: BookCoverMotifTint,
    ) {
        val stems =
            Path().apply {
                moveTo(60f, 106f)
                cubicTo(60f, 88f, 59f, 74f, 60f, 56f)
                moveTo(60f, 92f)
                cubicTo(48f, 84f, 38f, 74f, 32f, 62f)
                moveTo(60f, 88f)
                cubicTo(72f, 80f, 82f, 70f, 88f, 58f)
                moveTo(59f, 72f)
                cubicTo(46f, 64f, 42f, 50f, 46f, 38f)
                moveTo(61f, 70f)
                cubicTo(74f, 62f, 78f, 48f, 74f, 36f)
            }
        stroke.strokeWidth = 1.5f
        c.drawPath(stems, stroke)
        if (tint == BookCoverMotifTint.DUOTONE) {
            fill.color = withAlpha(0xFFD98A6C.toInt(), 0.24f)
            c.drawCircle(60f, 48f, 11f, fill)
        }
        val bloom =
            Path().apply {
                moveTo(60f, 32f)
                cubicTo(66f, 34f, 70f, 40f, 68f, 46f)
                cubicTo(75f, 46f, 77f, 54f, 71f, 58f)
                cubicTo(73f, 64f, 65f, 68f, 60f, 63f)
                cubicTo(55f, 68f, 47f, 64f, 49f, 58f)
                cubicTo(43f, 54f, 45f, 46f, 52f, 46f)
                cubicTo(50f, 40f, 54f, 34f, 60f, 32f)
                close()
            }
        c.drawPath(bloom, stroke)
        c.drawCircle(60f, 48f, 11f, stroke)
        fill.color = stroke.color
        c.drawCircle(60f, 48f, 2.5f, fill)
        c.drawCircle(44f, 30f, 6f, stroke)
        c.drawCircle(44f, 30f, 1.5f, fill)
        c.drawCircle(78f, 32f, 5.5f, stroke)
        c.drawCircle(78f, 32f, 1.5f, fill)
        val leaves =
            Path().apply {
                moveTo(32f, 62f)
                cubicTo(22f, 58f, 20f, 48f, 30f, 48f)
                cubicTo(36f, 48f, 38f, 56f, 32f, 62f)
                close()
                moveTo(88f, 58f)
                cubicTo(98f, 54f, 100f, 44f, 90f, 44f)
                cubicTo(84f, 44f, 82f, 52f, 88f, 58f)
                close()
                moveTo(44f, 82f)
                cubicTo(33f, 84f, 29f, 76f, 37f, 72f)
                cubicTo(43f, 69f, 48f, 76f, 44f, 82f)
                close()
                moveTo(76f, 80f)
                cubicTo(87f, 82f, 91f, 74f, 83f, 70f)
                cubicTo(77f, 67f, 72f, 74f, 76f, 80f)
                close()
            }
        if (tint == BookCoverMotifTint.DUOTONE) {
            fill.color = withAlpha(0xFF5A7D6B.toInt(), 0.30f)
            c.drawPath(leaves, fill)
        }
        c.drawPath(leaves, stroke)
        fill.color = stroke.color
        c.drawCircle(28f, 38f, 1.6f, fill)
        c.drawCircle(92f, 36f, 1.6f, fill)
        c.drawCircle(52f, 20f, 1.3f, fill)
        c.drawCircle(69f, 21f, 1.3f, fill)
    }

    @Suppress("LongParameterList")
    private fun drawPencilPeak(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
        gold: Int,
        isLightBg: Boolean,
        tint: BookCoverMotifTint,
    ) {
        val woodCol =
            when (tint) {
                BookCoverMotifTint.DUOTONE -> 0xFFE8A849.toInt()
                BookCoverMotifTint.GOLD -> gold
                BookCoverMotifTint.AUTO -> fillAcc
            }
        val ridgeCol = if (tint == BookCoverMotifTint.DUOTONE) 0xFFB22E27.toInt() else stroke.color
        val tipCol = if (tint == BookCoverMotifTint.DUOTONE) 0xFF2A211C.toInt() else stroke.color
        val cone =
            Path().apply {
                moveTo(60f, 8f)
                lineTo(94f, 112f)
                lineTo(26f, 112f)
                close()
            }
        fill.color = withAlpha(woodCol, if (tint == BookCoverMotifTint.DUOTONE) 0.9f else 0.3f)
        c.drawPath(cone, fill)
        stroke.strokeWidth = 1.4f
        c.drawPath(cone, stroke)
        val tip =
            Path().apply {
                moveTo(60f, 8f)
                lineTo(69f, 34f)
                lineTo(64f, 31f)
                lineTo(60f, 36f)
                lineTo(55f, 30f)
                lineTo(51f, 34f)
                close()
            }
        fill.color = withAlpha(tipCol, 0.9f)
        c.drawPath(tip, fill)
        val ridge =
            Path().apply {
                moveTo(35f, 84f)
                lineTo(48f, 70f)
                lineTo(58f, 76f)
                lineTo(72f, 66f)
                lineTo(85f, 84f)
                lineTo(94f, 112f)
                lineTo(26f, 112f)
                close()
            }
        fill.color = withAlpha(ridgeCol, if (tint == BookCoverMotifTint.DUOTONE) 0.92f else 0.45f)
        c.drawPath(ridge, fill)
        val hikerColor = if (isLightBg) 0xFF2A211C.toInt() else 0xFFFAF6EE.toInt()
        stroke.color = hikerColor
        c.drawLine(58f, 68f, 58f, 75f, stroke)
        fill.color = hikerColor
        c.drawCircle(58f, 66f, 1.5f, fill)
    }

    @Suppress("LongParameterList")
    private fun drawCrimsonSun(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
        gold: Int,
        isLightBg: Boolean,
        tint: BookCoverMotifTint,
    ) {
        val sunCol =
            when (tint) {
                BookCoverMotifTint.DUOTONE -> 0xFFD94326.toInt()
                BookCoverMotifTint.GOLD -> gold
                BookCoverMotifTint.AUTO -> fillAcc
            }
        fill.color = withAlpha(sunCol, if (tint == BookCoverMotifTint.DUOTONE) 0.9f else 0.34f)
        c.drawCircle(60f, 56f, 34f, fill)
        c.drawCircle(60f, 56f, 34f, stroke)
        c.drawLine(16f, 74f, 104f, 74f, stroke)
        stroke.alpha = 180
        c.drawLine(28f, 82f, 92f, 82f, stroke)
        stroke.alpha = 115
        c.drawLine(40f, 90f, 80f, 90f, stroke)
        stroke.color = withAlpha(if (isLightBg) 0xFFFAF6EE.toInt() else 0xFF141414.toInt(), 0.55f)
        val hill =
            Path().apply {
                moveTo(38f, 74f)
                cubicTo(48f, 64f, 72f, 64f, 82f, 74f)
            }
        c.drawPath(hill, stroke)
    }

    private fun drawQuill(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
    ) {
        val vane =
            Path().apply {
                moveTo(88f, 18f)
                cubicTo(64f, 24f, 42f, 46f, 30f, 88f)
                cubicTo(52f, 78f, 76f, 58f, 88f, 18f)
                close()
            }
        fill.color = withAlpha(fillAcc, 0.2f)
        c.drawPath(vane, fill)
        c.drawPath(vane, stroke)
        val shaft =
            Path().apply {
                moveTo(84f, 22f)
                cubicTo(66f, 44f, 48f, 68f, 24f, 102f)
            }
        c.drawPath(shaft, stroke)
        c.drawLine(52f, 46f, 44f, 42f, stroke)
        c.drawLine(62f, 36f, 55f, 32f, stroke)
        c.drawLine(44f, 60f, 37f, 57f, stroke)
        val flourish =
            Path().apply {
                moveTo(22f, 102f)
                cubicTo(36f, 98f, 56f, 106f, 86f, 98f)
            }
        stroke.alpha = 180
        c.drawPath(flourish, stroke)
    }

    private fun drawMoonStars(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
    ) {
        val outer =
            Path().apply {
                addCircle(60f, 58f, 34f, Path.Direction.CW)
            }
        val cut =
            Path().apply {
                addCircle(76f, 48f, 27f, Path.Direction.CW)
            }
        outer.op(cut, Path.Op.DIFFERENCE)
        fill.color = withAlpha(fillAcc, 0.25f)
        c.drawPath(outer, fill)
        c.drawPath(outer, stroke)
        val star =
            Path().apply {
                moveTo(82f, 32f)
                lineTo(84.5f, 39f)
                lineTo(91.5f, 41.5f)
                lineTo(84.5f, 44f)
                lineTo(82f, 51f)
                lineTo(79.5f, 44f)
                lineTo(72.5f, 41.5f)
                lineTo(79.5f, 39f)
                close()
            }
        fill.color = stroke.color
        c.drawPath(star, fill)
        c.drawCircle(94f, 58f, 2.2f, fill)
        c.drawCircle(64f, 24f, 1.6f, fill)
        c.drawCircle(30f, 36f, 1.5f, fill)
    }

    private fun drawBamboo(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
    ) {
        stroke.strokeWidth = 2.6f
        c.drawLine(56f, 106f, 58f, 76f, stroke)
        c.drawLine(58f, 72f, 61f, 44f, stroke)
        c.drawLine(61f, 40f, 64f, 16f, stroke)
        stroke.strokeWidth = 1.6f
        c.drawLine(54f, 74f, 62f, 74f, stroke)
        c.drawLine(57f, 42f, 65f, 42f, stroke)
        val leaves =
            Path().apply {
                moveTo(59f, 62f)
                cubicTo(72f, 56f, 86f, 54f, 96f, 58f)
                cubicTo(84f, 62f, 72f, 64f, 59f, 62f)
                close()
                moveTo(60f, 58f)
                cubicTo(70f, 46f, 80f, 38f, 92f, 36f)
                cubicTo(82f, 46f, 72f, 52f, 60f, 58f)
                close()
                moveTo(57f, 48f)
                cubicTo(44f, 42f, 32f, 42f, 24f, 47f)
                cubicTo(34f, 50f, 46f, 51f, 57f, 48f)
                close()
                moveTo(62f, 32f)
                cubicTo(48f, 24f, 38f, 22f, 28f, 24f)
                cubicTo(38f, 30f, 48f, 33f, 62f, 32f)
                close()
            }
        fill.color = withAlpha(stroke.color, 0.78f)
        c.drawPath(leaves, fill)
    }

    private fun drawShanshui(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
        tint: BookCoverMotifTint,
    ) {
        val peaks =
            Path().apply {
                moveTo(12f, 88f)
                cubicTo(24f, 62f, 36f, 44f, 48f, 54f)
                cubicTo(58f, 32f, 70f, 22f, 82f, 52f)
                cubicTo(92f, 44f, 100f, 60f, 108f, 88f)
            }
        fill.color = withAlpha(fillAcc, 0.16f)
        c.drawPath(peaks, fill)
        c.drawPath(peaks, stroke)
        val front =
            Path().apply {
                moveTo(24f, 94f)
                cubicTo(42f, 74f, 58f, 64f, 72f, 78f)
                cubicTo(84f, 66f, 94f, 74f, 104f, 94f)
            }
        stroke.alpha = 200
        c.drawPath(front, stroke)
        val mist =
            Path().apply {
                moveTo(18f, 76f)
                cubicTo(32f, 72f, 46f, 76f, 62f, 72f)
                cubicTo(76f, 68f, 90f, 72f, 102f, 70f)
            }
        stroke.pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
        stroke.alpha = 155
        c.drawPath(mist, stroke)
        stroke.pathEffect = null
        stroke.alpha = 255
        if (tint == BookCoverMotifTint.DUOTONE) {
            fill.color = withAlpha(0xFFC84B31.toInt(), 0.78f)
            c.drawCircle(88f, 28f, 6f, fill)
        }
        c.drawCircle(88f, 28f, 6f, stroke)
    }

    private fun drawCompass(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
    ) {
        c.drawCircle(60f, 60f, 36f, stroke)
        stroke.pathEffect = DashPathEffect(floatArrayOf(2f, 3f), 0f)
        c.drawCircle(60f, 60f, 30f, stroke)
        stroke.pathEffect = null
        val star =
            Path().apply {
                moveTo(60f, 14f)
                lineTo(68f, 52f)
                lineTo(106f, 60f)
                lineTo(68f, 68f)
                lineTo(60f, 106f)
                lineTo(52f, 68f)
                lineTo(14f, 60f)
                lineTo(52f, 52f)
                close()
            }
        fill.color = withAlpha(fillAcc, 0.22f)
        c.drawPath(star, fill)
        c.drawPath(star, stroke)
        fill.color = stroke.color
        c.drawCircle(60f, 60f, 4f, fill)
    }

    private fun drawOpenBook(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
    ) {
        val pages =
            Path().apply {
                moveTo(60f, 44f)
                cubicTo(50f, 38f, 34f, 38f, 22f, 44f)
                lineTo(22f, 82f)
                cubicTo(34f, 76f, 50f, 76f, 60f, 82f)
                cubicTo(70f, 76f, 86f, 76f, 98f, 82f)
                lineTo(98f, 44f)
                cubicTo(86f, 38f, 70f, 38f, 60f, 44f)
                close()
            }
        fill.color = withAlpha(fillAcc, 0.18f)
        c.drawPath(pages, fill)
        c.drawPath(pages, stroke)
        c.drawLine(60f, 44f, 60f, 82f, stroke)
        val lines =
            Path().apply {
                moveTo(30f, 54f)
                cubicTo(38f, 51f, 46f, 51f, 52f, 54f)
                moveTo(30f, 64f)
                cubicTo(38f, 61f, 46f, 61f, 52f, 64f)
                moveTo(68f, 54f)
                cubicTo(74f, 51f, 82f, 51f, 90f, 54f)
                moveTo(68f, 64f)
                cubicTo(74f, 61f, 82f, 61f, 90f, 64f)
            }
        stroke.alpha = 180
        c.drawPath(lines, stroke)
        stroke.alpha = 255
        val laurel =
            Path().apply {
                moveTo(36f, 96f)
                cubicTo(48f, 102f, 72f, 102f, 84f, 96f)
            }
        c.drawPath(laurel, stroke)
        fill.color = stroke.color
        c.drawCircle(60f, 28f, 3f, fill)
    }

    private fun drawArchLamp(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
        tint: BookCoverMotifTint,
    ) {
        val arch =
            Path().apply {
                moveTo(30f, 100f)
                lineTo(30f, 54f)
                arcTo(30f, 24f, 90f, 84f, 180f, 180f, false)
                lineTo(90f, 100f)
                close()
            }
        fill.color = withAlpha(fillAcc, 0.16f)
        c.drawPath(arch, fill)
        c.drawPath(arch, stroke)
        c.drawLine(60f, 26f, 60f, 48f, stroke)
        val lamp =
            Path().apply {
                moveTo(60f, 48f)
                lineTo(68f, 58f)
                lineTo(60f, 68f)
                lineTo(52f, 58f)
                close()
            }
        fill.color = withAlpha(if (tint == BookCoverMotifTint.DUOTONE) 0xFFE8A849.toInt() else fillAcc, 0.48f)
        c.drawPath(lamp, fill)
        c.drawPath(lamp, stroke)
        c.drawLine(22f, 100f, 98f, 100f, stroke)
    }

    private fun drawCrane(
        c: Canvas,
        stroke: Paint,
        fill: Paint,
        fillAcc: Int,
        tint: BookCoverMotifTint,
    ) {
        val body =
            Path().apply {
                moveTo(22f, 66f)
                cubicTo(40f, 58f, 56f, 54f, 76f, 58f)
                cubicTo(86f, 52f, 94f, 46f, 102f, 44f)
                cubicTo(96f, 52f, 88f, 58f, 80f, 62f)
                cubicTo(62f, 66f, 44f, 70f, 22f, 66f)
                close()
            }
        fill.color = withAlpha(fillAcc, 0.22f)
        c.drawPath(body, fill)
        c.drawPath(body, stroke)
        val wingTop =
            Path().apply {
                moveTo(56f, 56f)
                cubicTo(46f, 38f, 34f, 26f, 20f, 24f)
                cubicTo(30f, 38f, 38f, 48f, 48f, 58f)
            }
        val wingBottom =
            Path().apply {
                moveTo(66f, 64f)
                cubicTo(58f, 80f, 50f, 90f, 38f, 96f)
                cubicTo(52f, 92f, 66f, 80f, 74f, 63f)
            }
        c.drawPath(wingTop, stroke)
        c.drawPath(wingBottom, stroke)
        fill.color = if (tint == BookCoverMotifTint.DUOTONE) 0xFFC84B31.toInt() else stroke.color
        c.drawCircle(90f, 48f, 1.8f, fill)
    }

    internal fun withAlpha(
        color: Int,
        fraction: Float,
    ): Int {
        val alpha = (255 * fraction).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }
}
