package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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

/**
 * Fluid Ink Wash renderer: Android 13+ (API 33+) AGSL [RuntimeShader] running domain-warped
 * FBM fluid advection, anisotropic gravity capillary drips, and a two-stage translucent
 * Prussian-indigo watercolor glaze, paired with Skia Canvas expanding water-drop ripples.
 * Includes a Skia Canvas fallback for API 26–32.
 */
class FluidInkWashRenderer : PageTurnRenderer {
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
    private val fallbackGlazePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
    private val fallbackClipPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()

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
            canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)
            return
        }
        if (p >= 0.999f) {
            canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)
            return
        }

        val ox = params.originNorm.x * width
        val oy = params.originNorm.y * height

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
            drawAgsl(canvas, width, height, fromPage, toPage, p, ox, oy)
        } else {
            drawFallback(canvas, width, height, fromPage, toPage, p, ox, oy)
        }

        // Expanding concentric water-drop impact ripples around the tap origin.
        drawWaterRipples(canvas, width, ox, oy, p)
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
        val baseR = progress * maxDist * 1.18f

        canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)

        // Organic fluid contour with downward gravity capillary bias.
        fallbackClipPath.rewind()
        val steps = 56
        for (i in 0..steps) {
            val angle = (i.toFloat() / steps) * (2.0 * PI).toFloat()
            val gravityBias = if (sin(angle) > 0f) 1f + 0.14f * sin(angle) else 1f
            val warp =
                1f +
                    0.06f * sin(angle * 4f + progress * 3f) +
                    0.04f * cos(angle * 7f - progress * 2.5f)
            val rad = baseR * warp * gravityBias
            val px = ox + cos(angle) * rad
            val py = oy + sin(angle) * rad
            if (i == 0) fallbackClipPath.moveTo(px, py) else fallbackClipPath.lineTo(px, py)
        }
        fallbackClipPath.close()

        // Stage 1: wide translucent Prussian-indigo watercolor bleed halo.
        fallbackGlazePaint.strokeWidth = max(22f, width * 0.055f)
        fallbackGlazePaint.color = Color.argb(72, 24, 52, 86)
        canvas.drawPath(fallbackClipPath, fallbackGlazePaint)

        // Stage 2: concentrated pigment tide-line edge.
        fallbackGlazePaint.strokeWidth = max(7f, width * 0.016f)
        fallbackGlazePaint.color = Color.argb(135, 16, 38, 68)
        canvas.drawPath(fallbackClipPath, fallbackGlazePaint)

        canvas.save()
        canvas.clipPath(fallbackClipPath)
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)
        canvas.restore()
    }

    private fun drawWaterRipples(
        canvas: Canvas,
        width: Float,
        ox: Float,
        oy: Float,
        progress: Float,
    ) {
        if (progress > 0.65f) return
        val fade = (1f - (progress / 0.65f)).coerceIn(0f, 1f)
        for (ring in 0..1) {
            val localP = (progress - ring * 0.09f).coerceAtLeast(0f)
            if (localP <= 0f) continue
            val radius = localP * width * 0.95f
            val alpha = (fade * (1f - ring * 0.35f) * 85f).toInt().coerceIn(0, 120)
            ripplePaint.strokeWidth = max(1.8f, width * (0.0045f - ring * 0.0014f))
            ripplePaint.color = Color.argb(alpha, 34, 68, 108)
            canvas.drawCircle(ox, oy, radius, ripplePaint)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createAgslShader(): RuntimeShader? = acquireShader()

    companion object {
        @Volatile
        private var shaderWarmed = false

        @Volatile
        private var prewarmedShader: Any? = null

        fun prewarmShader() {
            if (shaderWarmed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            shaderWarmed = true
            prewarmedShader = runCatching { RuntimeShader(FLUID_INK_WASH_AGSL) }.getOrNull()
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun acquireShader(): RuntimeShader? {
            val warmed = prewarmedShader as? RuntimeShader
            if (warmed != null) {
                synchronized(FLUID_INK_WASH_AGSL) {
                    val taken = prewarmedShader as? RuntimeShader
                    if (taken != null) {
                        prewarmedShader = null
                        return taken
                    }
                }
            }
            return runCatching { RuntimeShader(FLUID_INK_WASH_AGSL) }.getOrNull()
        }

        private const val FLUID_INK_WASH_AGSL = """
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
                    p = p * 2.02 + float2(13.7, 29.4);
                    a *= 0.5;
                }
                return v;
            }

            half4 main(float2 fragCoord) {
                float2 uv = fragCoord / max(uResolution, float2(1.0));
                float aspect = uResolution.x / max(uResolution.y, 1.0);
                float2 pNorm = float2(uv.x * aspect, uv.y);

                // Domain-warped fluid advection field.
                float2 q = float2(
                    fbm(pNorm * 3.2 + float2(0.0, -uProgress * 0.8)),
                    fbm(pNorm * 3.2 + float2(5.2, 1.3))
                );
                float warp = fbm(pNorm * 4.0 + q * 1.45);

                // Anisotropic gravity capillary drips (elongated downward along +Y).
                float2 dVec = (fragCoord - uOrigin) / max(uResolution.x, 1.0);
                float gravityPull = max(0.0, dVec.y) * 0.22;
                float dripStreak = fbm(float2(uv.x * 18.0, uv.y * 3.2 - uProgress * 1.6));
                float radial = length(dVec) - gravityPull * (0.4 + dripStreak);

                float maxR = length(float2(1.0, 1.0 / max(aspect, 0.35))) * 1.20;
                float front = uProgress * maxR + (warp - 0.48) * 0.30;
                float diff = radial - front;

                half4 oldCol = fromPage.eval(fragCoord);
                half4 nextCol = toPage.eval(fragCoord);

                // Smooth paper-wetting blend across the ink wash frontier.
                float reveal = 1.0 - smoothstep(-0.045, 0.025, diff);
                half4 baseMix = mix(oldCol, nextCol, half(reveal));

                // Stage 1: wide translucent Prussian-indigo watercolor glaze.
                float glazeHalo = exp(-pow(diff / 0.075, 2.0)) * (1.0 - uProgress * 0.35);
                // Stage 2: sharper pigment tide-line concentrated along the capillary boundary.
                float tideLine = exp(-pow((diff - 0.012) / 0.018, 2.0)) * (1.0 - uProgress * 0.25);

                half3 indigoWash = half3(0.09, 0.21, 0.36);
                half3 deepPigment = half3(0.05, 0.12, 0.24);
                half3 glazed = mix(baseMix.rgb, indigoWash, half(clamp(glazeHalo * 0.36, 0.0, 0.42)));
                glazed = mix(glazed, deepPigment, half(clamp(tideLine * 0.48, 0.0, 0.52)));

                return half4(glazed, 1.0);
            }
        """
    }
}
