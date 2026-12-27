package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Burn-Through renderer: Android 13+ (API 33+) AGSL [RuntimeShader] fractal thermal cutout
 * with charred ash halo, blackbody incandescent ember rim, and Skia Canvas buoyant rising
 * spark particles. Includes a smooth Skia Canvas fallback for API 26–32.
 */
class BurnThroughRenderer : PageTurnRenderer {
    private class Spark {
        var active: Boolean = false
        var x: Float = 0f
        var y: Float = 0f
        var vx: Float = 0f
        var vy: Float = 0f
        var life: Float = 0f
        var maxLife: Float = 0.6f
        var size: Float = 3f
    }

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackRimPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
    private val fallbackClipPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()

    private val sparks = Array(MAX_SPARKS) { Spark() }
    private val rng = Random(42)
    private var lastProgress: Float = 0f

    private var cachedFrom: Bitmap? = null
    private var cachedTo: Bitmap? = null
    private var fromShader: BitmapShader? = null
    private var toShader: BitmapShader? = null

    private val agslShader: RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            createAgslShader()
        } else {
            null
        }

    override fun reset() {
        for (i in sparks.indices) {
            sparks[i].active = false
        }
        lastProgress = 0f
    }

    override fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        toPage: Bitmap,
        params: TurnRenderParams,
    ) {
        if (width <= 1f || height <= 1f) return
        srcRect.set(0, 0, fromPage.width, fromPage.height)
        dstRect.set(0f, 0f, width, height)

        val p = params.progress.coerceIn(0f, 1f)
        if (p <= 0.001f) {
            reset()
            canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)
            return
        }
        if (p >= 0.999f) {
            canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)
            return
        }

        if (p < lastProgress - 0.1f) {
            reset()
        }
        lastProgress = p

        val ox = params.originNorm.x * width
        val oy = params.originNorm.y * height

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
            drawAgsl(canvas, width, height, fromPage, toPage, p, ox, oy)
        } else {
            drawFallback(canvas, width, height, fromPage, toPage, p, ox, oy)
        }

        // Emit and step buoyant rising spark particles along the burning perimeter.
        val maxDist =
            max(
                max(hypot(ox, oy), hypot(width - ox, oy)),
                max(hypot(ox, height - oy), hypot(width - ox, height - oy)),
            )
        val frontRadius = p * maxDist * 1.18f
        updateAndDrawSparks(canvas, width, height, ox, oy, frontRadius, p, params.deltaSec)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawAgsl(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        toPage: Bitmap,
        progress: Float,
        ox: Float,
        oy: Float,
    ) {
        val shader = agslShader ?: return
        if (cachedFrom !== fromPage) {
            cachedFrom = fromPage
            fromShader = BitmapShader(fromPage, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        if (cachedTo !== toPage) {
            cachedTo = toPage
            toShader = BitmapShader(toPage, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        shader.setInputShader("fromPage", fromShader ?: return)
        shader.setInputShader("toPage", toShader ?: return)
        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uOrigin", ox, oy)
        shader.setFloatUniform("uProgress", progress)
        shaderPaint.shader = shader
        canvas.drawRect(0f, 0f, width, height, shaderPaint)
    }

    private fun drawFallback(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        toPage: Bitmap,
        progress: Float,
        ox: Float,
        oy: Float,
    ) {
        val maxDist =
            max(
                max(hypot(ox, oy), hypot(width - ox, oy)),
                max(hypot(ox, height - oy), hypot(width - ox, height - oy)),
            )
        val r = progress * maxDist * 1.18f

        // 1. Draw old page everywhere.
        canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)

        // 2. Jagged organic cutout path for the burned hole revealing toPage.
        fallbackClipPath.rewind()
        val steps = 48
        for (i in 0..steps) {
            val angle = (i.toFloat() / steps) * (2.0 * PI).toFloat()
            val wobble =
                1f +
                    0.07f * sin(angle * 5f + progress * 4f) +
                    0.045f * cos(angle * 9f - progress * 3f)
            val rad = r * wobble
            val px = ox + cos(angle) * rad
            val py = oy + sin(angle) * rad
            if (i == 0) fallbackClipPath.moveTo(px, py) else fallbackClipPath.lineTo(px, py)
        }
        fallbackClipPath.close()

        // Charred ash halo just outside the cutout.
        fallbackRimPaint.strokeWidth = max(14f, width * 0.032f)
        fallbackRimPaint.color = Color.argb(180, 28, 18, 12)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Incandescent orange-gold ember rim.
        fallbackRimPaint.strokeWidth = max(6f, width * 0.013f)
        fallbackRimPaint.color = Color.argb(235, 255, 118, 22)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Reveal destination page inside the cutout.
        canvas.save()
        canvas.clipPath(fallbackClipPath)
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)
        canvas.restore()

        // Inner white-hot rim highlight.
        fallbackRimPaint.strokeWidth = max(2.5f, width * 0.005f)
        fallbackRimPaint.color = Color.argb(220, 255, 238, 165)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)
    }

    private fun updateAndDrawSparks(
        canvas: Canvas,
        width: Float,
        height: Float,
        ox: Float,
        oy: Float,
        frontRadius: Float,
        progress: Float,
        deltaSec: Float,
    ) {
        val dt = deltaSec.coerceIn(0.004f, 0.045f)

        // Spawn fresh sparks along the active incandescent perimeter while burning.
        if (progress in 0.03f..0.92f) {
            val spawnCount = 3
            var spawned = 0
            for (i in sparks.indices) {
                if (spawned >= spawnCount) break
                val s = sparks[i]
                if (!s.active) {
                    val angle = rng.nextFloat() * (2.0 * PI).toFloat()
                    val jitter = 0.92f + rng.nextFloat() * 0.16f
                    val sx = ox + cos(angle) * frontRadius * jitter
                    val sy = oy + sin(angle) * frontRadius * jitter
                    if (sx in -20f..(width + 20f) && sy in -20f..(height + 20f)) {
                        s.active = true
                        s.x = sx
                        s.y = sy
                        s.vx = (rng.nextFloat() - 0.5f) * width * 0.14f
                        s.vy = -(height * (0.09f + rng.nextFloat() * 0.16f))
                        s.life = 0f
                        s.maxLife = 0.28f + rng.nextFloat() * 0.42f
                        s.size = (width * 0.0032f).coerceIn(2f, 5.5f) * (0.65f + rng.nextFloat() * 0.9f)
                        spawned++
                    }
                }
            }
        }

        // Step physics & render sparks.
        for (i in sparks.indices) {
            val s = sparks[i]
            if (!s.active) continue
            s.life += dt
            if (s.life >= s.maxLife) {
                s.active = false
                continue
            }
            val normLife = (s.life / s.maxLife).coerceIn(0f, 1f)
            s.x += s.vx * dt
            s.y += s.vy * dt
            s.vy -= height * 0.08f * dt // Thermal buoyancy upward acceleration.
            s.vx *= 0.97f

            val alpha = ((1f - normLife) * 240f).toInt().coerceIn(0, 255)
            val r = 255
            val g = (235f * (1f - normLife * 0.72f)).toInt().coerceIn(60, 255)
            val b = (140f * (1f - normLife * 0.95f)).toInt().coerceIn(10, 200)
            sparkPaint.color = Color.argb(alpha, r, g, b)
            canvas.drawCircle(s.x, s.y, s.size * (1f - normLife * 0.45f), sparkPaint)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createAgslShader(): RuntimeShader? = runCatching { RuntimeShader(BURN_THROUGH_AGSL) }.getOrNull()

    companion object {
        private const val MAX_SPARKS = 54

        private const val BURN_THROUGH_AGSL = """
            uniform shader fromPage;
            uniform shader toPage;
            uniform float2 uResolution;
            uniform float2 uOrigin;
            uniform float uProgress;

            float hash(float2 p) {
                return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453123);
            }

            float noise(float2 p) {
                float2 i = floor(p);
                float2 f = fract(p);
                float2 u = f * f * (3.0 - 2.0 * f);
                return mix(
                    mix(hash(i + float2(0.0, 0.0)), hash(i + float2(1.0, 0.0)), u.x),
                    mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x),
                    u.y
                );
            }

            float fbm(float2 p) {
                float v = 0.0;
                float a = 0.5;
                for (int i = 0; i < 4; i++) {
                    v += a * noise(p);
                    p = p * 2.04 + float2(17.3, 9.1);
                    a *= 0.5;
                }
                return v;
            }

            half4 main(float2 fragCoord) {
                float2 uv = fragCoord / max(uResolution, float2(1.0));
                float aspect = uResolution.x / max(uResolution.y, 1.0);
                float2 dVec = (fragCoord - uOrigin) / max(uResolution.x, 1.0);
                float radial = length(dVec);

                float n = fbm(float2(uv.x * aspect, uv.y) * 5.8);
                float maxR = length(float2(1.0, 1.0 / max(aspect, 0.35))) * 1.18;
                float front = uProgress * maxR + (n - 0.45) * 0.28;
                float diff = radial - front;

                half4 nextCol = toPage.eval(fragCoord);
                if (diff < 0.0) {
                    // Subtle warm cast shadow right inside the burned opening.
                    float innerGlow = smoothstep(-0.045, 0.0, diff);
                    return mix(nextCol, half4(0.18, 0.07, 0.02, 1.0), half(innerGlow * 0.32));
                }

                half4 oldCol = fromPage.eval(fragCoord);

                // Charred dark ash halo ahead of the ember front.
                float ashMask = 1.0 - smoothstep(0.0, 0.085, diff);
                half4 ashCol = mix(oldCol, half4(0.09, 0.06, 0.04, 1.0), half(ashMask * 0.88));

                // Incandescent blackbody rim (orange-red -> white-hot inner edge).
                float emberBand = 1.0 - smoothstep(0.0, 0.038, diff);
                float hotCore = 1.0 - smoothstep(0.0, 0.013, diff);
                half3 emberColor = mix(half3(0.95, 0.24, 0.03), half3(1.0, 0.92, 0.56), half(hotCore));
                half3 lit = mix(ashCol.rgb, emberColor, half(clamp(emberBand * 1.15, 0.0, 1.0)));

                return half4(lit, 1.0);
            }
        """
    }
}
