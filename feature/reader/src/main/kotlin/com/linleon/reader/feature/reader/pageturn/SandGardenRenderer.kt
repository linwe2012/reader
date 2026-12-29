package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A moving band gathers departing ink into a school and lays down the incoming page. */
class SandGardenRenderer : PageTurnRenderer {
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val clip = Path()
    private val body = Path()
    private val fins = Path()
    private val tail = Path()
    private val detail = Path()
    private val src = Rect()
    private val dst = RectF()
    private val sample = RectF()
    private val bodyRect = RectF(-0.5f, -0.18f, 0.42f, 0.18f)
    private val matrix = Matrix()
    private val mesh = FloatArray((MESH_X + 1) * (MESH_Y + 1) * 2)
    private var source: Bitmap? = null
    private var shader: BitmapShader? = null
    private val lightInk = pigmentFilter(false)
    private val darkInk = pigmentFilter(true)
    private val school = Array(20) { FishSeed(it) }
    private val grains = Array(420) { GrainSeed(it) }
    private val fishX = FloatArray(school.size)
    private val fishY = FloatArray(school.size)
    private val fishLife = FloatArray(school.size)

    override fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        toPage: Bitmap,
        params: TurnRenderParams,
    ) {
        if (width <= 1f || height <= 1f) return
        val p = params.progress.coerceIn(0f, 1f)
        dst.set(0f, 0f, width, height)
        if (p <= 0f || p >= 1f) {
            reset()
            val page = if (p <= 0f) fromPage else toPage
            src.set(0, 0, page.width, page.height)
            canvas.drawBitmap(page, src, dst, bitmapPaint)
            return
        }
        val forward = params.direction == PageTurnDirection.NEXT
        val front = width * (1.04f - 1.28f * p)
        val gap = width * 0.105f * min(1f, min(p, 1f - p) * 12f)
        paint.color = params.paperBackColor
        canvas.drawRect(dst, paint)
        val paper = params.paperTextureBitmap
        if (paper != null && params.paperTextureAlpha > 0f) {
            src.set(0, 0, paper.width, paper.height)
            bitmapPaint.alpha = (255 * params.paperTextureAlpha.coerceIn(0f, 1f)).toInt()
            canvas.drawBitmap(paper, src, dst, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        drawPageBand(canvas, fromPage, width, height, front, forward, false)
        drawPageBand(canvas, toPage, width, height, front + gap, forward, true)
        if (source !== fromPage) {
            source = fromPage
            shader = BitmapShader(fromPage, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        inkPaint.shader = shader
        inkPaint.colorFilter = if (params.isDark) darkInk else lightInk
        val pigment = if (params.isDark) Color.rgb(133, 204, 193) else Color.rgb(39, 91, 91)
        val accent = if (params.isDark) Color.rgb(231, 174, 103) else Color.rgb(181, 90, 49)
        for (i in school.indices) {
            val fish = school[i]
            val start = ((1.04f - fish.x) / 1.28f - 0.055f + fish.jitter * 0.018f).coerceIn(0.01f, 0.85f)
            val life = ((p - start) / min(0.48f, 1f - start)).coerceIn(0f, 1f)
            val duration = min(0.48f, 1f - start)
            val x = (fish.x - life * duration * (1.00f + fish.jitter * 0.10f)) * width
            fishX[i] = if (forward) x else width - x
            fishY[i] = height * (fish.y + sin(life * PI.toFloat()) * fish.bend * 0.045f)
            fishLife[i] = life
        }
        drawOriginRipple(canvas, width, height, p, params)
        drawSand(canvas, width, height, front, gap, forward, p, params.isDark)
        drawDepartingInk(canvas, fromPage, width, height, front, forward, p)
        drawArrivingInk(canvas, toPage, width, height, front + gap, forward, p)
        for (i in school.indices) {
            val life = fishLife[i]
            if (life <= 0f || life >= 1f) continue
            val fish = school[i]
            val envelope = min(1f, min(life * 6f, (1f - life) * 5f))
            drawWake(canvas, fishX[i], fishY[i], width, life, envelope, params.isDark)
            val length =
                width * (0.155f + fish.jitter * 0.035f) * (0.35f + 0.65f * smooth(min(1f, life * 4f))) *
                    min(1f, (1f - life) * 5f)
            if (length < 1f) continue
            val wobble = sin(life * 16f + fish.phase)
            val angle = cos(life * 9f + fish.phase) * 7f + fish.bend * cos(life * PI.toFloat()) * 13f
            canvas.save()
            canvas.translate(fishX[i], fishY[i])
            canvas.scale(if (forward) 1f else -1f, 1f)
            canvas.rotate(angle)
            canvas.scale(length, length * fish.thickness)
            drawFish(canvas, wobble, pigment, accent, envelope, params.isDark, fromPage, fish, forward)
            canvas.restore()
        }
    }

    override fun reset() {
        inkPaint.shader = null
        shader = null
        source = null
    }

    private fun drawPageBand(
        canvas: Canvas,
        page: Bitmap,
        w: Float,
        h: Float,
        front: Float,
        forward: Boolean,
        incoming: Boolean,
    ) {
        clip.rewind()
        val edge = if (incoming) w * 2f else -w
        clip.moveTo(if (forward) edge else w - edge, 0f)
        for (j in 0..40) {
            val y = h * j / 40f
            val ripple = w * (0.015f * sin(j * 0.55f) + 0.009f * sin(j * 1.31f + 0.8f))
            val x = front + ripple
            clip.lineTo(if (forward) x else w - x, y)
        }
        clip.lineTo(if (forward) edge else w - edge, h)
        clip.close()
        canvas.save()
        canvas.clipPath(clip)
        if (front > -w * 0.12f && front < w * 1.12f) {
            var index = 0
            for (row in 0..MESH_Y) {
                val y = h * row / MESH_Y
                val wave = sin(row * 0.71f + front / w * 5f) * sin(row * PI.toFloat() / MESH_Y)
                for (col in 0..MESH_X) {
                    val screenX = w * col / MESH_X
                    val x = if (forward) screenX else w - screenX
                    val strength = (1f - abs(front - x) / (w * 0.13f)).coerceIn(0f, 1f)
                    val gather = strength * strength * 0.84f
                    val shifted = x + (front - x) * gather
                    mesh[index++] = if (forward) shifted else w - shifted
                    mesh[index++] = y + wave * h * 0.012f * gather
                }
            }
            canvas.drawBitmapMesh(page, MESH_X, MESH_Y, mesh, 0, null, 0, bitmapPaint)
        } else {
            src.set(0, 0, page.width, page.height)
            canvas.drawBitmap(page, src, dst, bitmapPaint)
        }
        canvas.restore()
    }

    private fun drawFish(
        canvas: Canvas,
        wave: Float,
        pigment: Int,
        accent: Int,
        opacity: Float,
        dark: Boolean,
        page: Bitmap,
        fish: FishSeed,
        forward: Boolean,
    ) {
        val a = (opacity * 255f).toInt()
        val tailY = wave * 0.115f
        tail.rewind()
        tail.moveTo(0.25f, 0f)
        tail.cubicTo(0.37f, -0.035f, 0.43f, tailY - 0.13f, 0.55f, tailY - 0.19f)
        tail.quadTo(0.50f, tailY - 0.055f, 0.44f, tailY)
        tail.quadTo(0.52f, tailY + 0.08f, 0.55f, tailY + 0.19f)
        tail.cubicTo(0.40f, tailY + 0.13f, 0.37f, 0.04f, 0.25f, 0f)
        tail.close()
        paint.color = withAlpha(pigment, (a * 0.64f).toInt())
        canvas.drawPath(tail, paint)

        fins.rewind()
        fins.moveTo(-0.18f, -0.09f)
        fins.quadTo(-0.06f, -0.29f, 0.14f, -0.22f)
        fins.quadTo(0.07f, -0.11f, 0.20f, -0.06f)
        fins.close()
        fins.moveTo(-0.13f, 0.055f)
        fins.quadTo(-0.10f, 0.27f, 0.10f, 0.24f)
        fins.quadTo(0.04f, 0.16f, 0.06f, 0.07f)
        fins.close()
        paint.color = withAlpha(accent, (a * 0.63f).toInt())
        canvas.drawPath(fins, paint)

        body.rewind()
        body.moveTo(-0.5f, 0f)
        body.cubicTo(-0.46f, -0.13f, -0.27f, -0.20f, -0.10f, -0.155f)
        body.cubicTo(0.06f, -0.13f, 0.18f, wave * 0.035f - 0.075f, 0.34f, wave * 0.045f - 0.035f)
        body.quadTo(0.39f, wave * 0.05f, 0.34f, wave * 0.045f + 0.035f)
        body.cubicTo(0.14f, wave * 0.035f + 0.075f, 0.04f, 0.15f, -0.12f, 0.16f)
        body.cubicTo(-0.31f, 0.19f, -0.46f, 0.11f, -0.5f, 0f)
        body.close()
        paint.color = withAlpha(pigment, (a * 0.66f).toInt())
        canvas.drawPath(body, paint)

        // Project this fish's source patch into its moving silhouette.
        val sx = if (forward) fish.x else 1f - fish.x
        val sw = page.width / 8f
        val sh = page.height / 8f
        val cx = sx * page.width
        val cy = fish.y * page.height
        sample.set(max(0f, cx - sw), max(0f, cy - sh), min(page.width.toFloat(), cx + sw), min(page.height.toFloat(), cy + sh))
        matrix.setRectToRect(sample, bodyRect, Matrix.ScaleToFit.FILL)
        shader?.setLocalMatrix(matrix)
        inkPaint.alpha = a
        canvas.drawPath(body, inkPaint)

        detail.rewind()
        detail.moveTo(-0.30f, -0.105f)
        detail.quadTo(-0.21f, 0f, -0.29f, 0.105f)
        detail.moveTo(-0.14f, -0.09f)
        detail.quadTo(0.03f, -0.07f, 0.20f, wave * 0.025f)
        linePaint.color = withAlpha(if (dark) Color.WHITE else Color.rgb(224, 212, 170), (a * 0.65f).toInt())
        linePaint.strokeWidth = 0.012f
        canvas.drawPath(detail, linePaint)
        paint.color = withAlpha(if (dark) Color.WHITE else Color.rgb(232, 222, 193), a)
        canvas.drawCircle(-0.39f, -0.026f, 0.034f, paint)
        paint.color = withAlpha(Color.rgb(24, 42, 42), a)
        canvas.drawCircle(-0.395f, -0.026f, 0.017f, paint)
    }

    private fun drawOriginRipple(
        canvas: Canvas,
        w: Float,
        h: Float,
        p: Float,
        params: TurnRenderParams,
    ) {
        if (p >= 0.45f) return
        val x = params.originNorm.x * w
        val y = params.originNorm.y * h
        val color = if (params.isDark) Color.rgb(145, 200, 183) else Color.rgb(115, 142, 119)
        linePaint.strokeWidth = max(0.8f, w * 0.0014f)
        for (j in 0..2) {
            val t = ((p - j * 0.055f) / 0.45f).coerceIn(0f, 1f)
            if (t <= 0f) continue
            val r = w * t * 0.28f
            linePaint.color = withAlpha(color, ((1f - t) * 100f).toInt())
            canvas.drawOval(x - r, y - r * 0.36f, x + r, y + r * 0.36f, linePaint)
        }
    }

    private fun drawWake(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        life: Float,
        opacity: Float,
        dark: Boolean,
    ) {
        val color = if (dark) Color.rgb(145, 200, 183) else Color.rgb(115, 142, 119)
        linePaint.strokeWidth = max(0.8f, w * 0.0012f)
        for (j in 0..1) {
            val t = (life * 2.7f + j * 0.45f) % 1f
            linePaint.color = withAlpha(color, (opacity * (1f - t) * 90f).toInt())
            val r = w * (0.025f + t * 0.065f)
            canvas.drawOval(x - r, y - r * 0.30f, x + r, y + r * 0.30f, linePaint)
        }
    }

    private fun drawSand(
        canvas: Canvas,
        w: Float,
        h: Float,
        front: Float,
        gap: Float,
        forward: Boolean,
        p: Float,
        dark: Boolean,
    ) {
        val base = if (dark) Color.rgb(182, 163, 121) else Color.rgb(142, 113, 70)
        for (grain in grains) {
            val y = grain.y * h
            val canonical = front + gap * grain.x + w * sin(grain.phase + p * 12f) * 0.009f
            val x = if (forward) canonical else w - canonical
            if (x < 0f || x > w) continue
            var displacement = 0f
            for (i in fishX.indices) {
                val life = fishLife[i]
                if (life <= 0f || life >= 1f) continue
                val dx = (x - fishX[i]) / w
                val dy = (y - fishY[i]) / w
                val distance = abs(dx) + abs(dy) * 2f
                if (distance < 0.11f) displacement += sin(distance * 135f - life * 18f) * (0.11f - distance) * w * 0.045f
            }
            paint.color = withAlpha(base, (35f + grain.size * 92f).toInt())
            canvas.drawCircle(x, y + displacement, max(0.65f, w * (0.00045f + grain.size * 0.0008f)), paint)
        }
    }

    // Carry small pieces of the departing glyphs off the page edge.
    private fun drawDepartingInk(
        canvas: Canvas,
        page: Bitmap,
        w: Float,
        h: Float,
        edge: Float,
        forward: Boolean,
        p: Float,
    ) {
        for (i in 72 until 240) {
            val grain = grains[i]
            val distance = grain.x * grain.x * w * 0.045f
            val sourceX = if (forward) edge - distance else w - edge + distance
            val targetX = if (forward) edge + distance * 0.75f else w - edge - distance * 0.75f
            val y = grain.y * h
            if (sourceX <= 0f || sourceX >= w || targetX <= 0f || targetX >= w) continue
            val bx = (sourceX / w * page.width).toInt().coerceIn(0, page.width - 1)
            val by = (y / h * page.height).toInt().coerceIn(0, page.height - 1)
            val size = 1 + (grain.size * 5f).toInt()
            src.set(bx, by, min(page.width, bx + size), min(page.height, by + size))
            val driftY = sin(grain.phase + p * 14f) * distance * 0.20f
            dst.set(targetX, y + driftY, targetX + src.width() * w / page.width, y + driftY + src.height() * h / page.height)
            bitmapPaint.alpha = (210f * (1f - grain.x)).toInt()
            canvas.drawBitmap(page, src, dst, bitmapPaint)
        }
        bitmapPaint.alpha = 255
    }

    // Sample tiny fragments of the incoming page just ahead of the wet edge.
    private fun drawArrivingInk(
        canvas: Canvas,
        page: Bitmap,
        w: Float,
        h: Float,
        edge: Float,
        forward: Boolean,
        p: Float,
    ) {
        for (i in 0 until 72) {
            val grain = grains[i]
            val canonical = edge - w * (0.012f + grain.x * 0.065f)
            val x = if (forward) canonical else w - canonical
            val y = grain.y * h
            if (x <= 0f || x >= w || y <= 0f || y >= h) continue
            val bx = (x / w * page.width).toInt().coerceIn(0, page.width - 1)
            val by = (y / h * page.height).toInt().coerceIn(0, page.height - 1)
            val size = 1 + (grain.size * 3f).toInt()
            src.set(bx, by, min(page.width, bx + size), min(page.height, by + size))
            val drift = sin(grain.phase + p * 17f) * w * 0.005f
            dst.set(x + drift, y, x + drift + src.width() * w / page.width, y + src.height() * h / page.height)
            bitmapPaint.alpha = (190f * (1f - grain.x)).toInt()
            canvas.drawBitmap(page, src, dst, bitmapPaint)
        }
        bitmapPaint.alpha = 255
    }

    private fun pigmentFilter(dark: Boolean): ColorMatrixColorFilter {
        val sign = if (dark) 1f else -1f
        return ColorMatrixColorFilter(
            floatArrayOf(
                0f,
                0f,
                0f,
                0f,
                if (dark) 172f else 24f,
                0f,
                0f,
                0f,
                0f,
                if (dark) 218f else 65f,
                0f,
                0f,
                0f,
                0f,
                if (dark) 200f else 64f,
                0.299f * sign,
                0.587f * sign,
                0.114f * sign,
                0f,
                if (dark) -24f else 250f,
            ),
        )
    }

    private class FishSeed(
        i: Int,
    ) {
        val x = ((i % 5) + 0.5f) / 5f + (random(i + 19) - 0.5f) * 0.09f
        val y = ((i / 5) + 0.5f) / 4f + (random(i + 31) - 0.5f) * 0.10f
        val jitter = random(i + 71)
        val bend = random(i + 101) * 2f - 1f
        val phase = random(i + 131) * 6.2831855f
        val thickness = 0.77f + random(i + 151) * 0.36f
    }

    private class GrainSeed(
        i: Int,
    ) {
        val x = random(i * 3 + 401)
        val y = random(i * 3 + 402)
        val size = random(i * 3 + 403)
        val phase = random(i + 2401) * 6.2831855f
    }

    companion object {
        private const val MESH_X = 36
        private const val MESH_Y = 32

        private fun random(seed: Int): Float {
            var n = seed * 747796405 + 289133645
            n = ((n ushr ((n ushr 28) + 4)) xor n) * 277803737
            return (((n ushr 22) xor n) ushr 8) / 16777216f
        }

        private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

        private fun withAlpha(
            color: Int,
            alpha: Int,
        ): Int = (color and 0x00ffffff) or (alpha.coerceIn(0, 255) shl 24)
    }
}
