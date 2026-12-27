package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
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
import kotlin.random.Random

/**
 * Burn-Through renderer: Android 13+ (API 33+) AGSL [RuntimeShader] domain-warped thermal
 * burn with heat-buckled paper fibers, toasted sepia scorching, cracked charcoal crust,
 * pulsing ember veins, flickering flame edge, cast shadow, rising smoke wisps, and
 * buoyant ember + ash-flake particles. Includes a multi-layered Skia Canvas fallback for API 26–32.
 */
class BurnThroughRenderer : PageTurnRenderer {
    private class BurnParticle {
        var active: Boolean = false
        var isAsh: Boolean = false
        var x: Float = 0f
        var y: Float = 0f
        var vx: Float = 0f
        var vy: Float = 0f
        var life: Float = 0f
        var maxLife: Float = 0.6f
        var size: Float = 3f
        var swayPhase: Float = 0f
        var swayFreq: Float = 6f
        var rotationDeg: Float = 0f
        var spinDegPerSec: Float = 0f
    }

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackRimPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
    private val fallbackClipPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val ashRect = RectF()
    private val fromMatrix = Matrix()
    private val toMatrix = Matrix()

    private val particles = Array(MAX_PARTICLES) { BurnParticle() }
    private val rng = Random(42)
    private var lastProgress: Float = 0f
    private var elapsedSec: Float = 0f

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
        for (i in particles.indices) {
            particles[i].active = false
        }
        lastProgress = 0f
        elapsedSec = 0f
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
        val dt = params.deltaSec.coerceIn(0.004f, 0.045f)
        elapsedSec += dt

        val ox = params.originNorm.x * width
        val oy = params.originNorm.y * height

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
            drawAgsl(canvas, width, height, fromPage, toPage, p, ox, oy, elapsedSec)
        } else {
            drawFallback(canvas, width, height, fromPage, toPage, p, ox, oy, elapsedSec)
        }

        val maxDist =
            max(
                max(hypot(ox, oy), hypot(width - ox, oy)),
                max(hypot(ox, height - oy), hypot(width - ox, height - oy)),
            )
        val frontRadius = p * maxDist * 1.18f
        updateAndDrawParticles(canvas, width, height, ox, oy, frontRadius, p, dt)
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
        timeSec: Float,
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
        val activeFrom = fromShader ?: return
        val activeTo = toShader ?: return
        if (fromPage.width > 0 && fromPage.height > 0) {
            fromMatrix.setScale(width / fromPage.width.toFloat(), height / fromPage.height.toFloat())
            activeFrom.setLocalMatrix(fromMatrix)
        }
        if (toPage.width > 0 && toPage.height > 0) {
            toMatrix.setScale(width / toPage.width.toFloat(), height / toPage.height.toFloat())
            activeTo.setLocalMatrix(toMatrix)
        }
        shader.setInputShader("fromPage", activeFrom)
        shader.setInputShader("toPage", activeTo)
        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uOrigin", ox, oy)
        shader.setFloatUniform("uProgress", progress)
        shader.setFloatUniform("uTime", timeSec)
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
        timeSec: Float,
    ) {
        val maxDist =
            max(
                max(hypot(ox, oy), hypot(width - ox, oy)),
                max(hypot(ox, height - oy), hypot(width - ox, height - oy)),
            )
        val r = progress * maxDist * 1.18f

        // 1. Draw old page everywhere.
        canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)

        // 2. Jagged multi-harmonic organic cutout path with slight upward thermal bias.
        fallbackClipPath.rewind()
        val steps = 72
        for (i in 0..steps) {
            val angle = (i.toFloat() / steps) * (2.0 * PI).toFloat()
            val dirY = sin(angle)
            val upwardBias = 1f - dirY * 0.08f
            val wobble =
                upwardBias +
                    0.075f * sin(angle * 4f + 0.9f) +
                    0.045f * cos(angle * 9f - 1.3f) +
                    0.022f * sin(angle * 17f + timeSec * 1.8f)
            val rad = r * wobble
            val px = ox + cos(angle) * rad
            val py = oy + dirY * rad
            if (i == 0) fallbackClipPath.moveTo(px, py) else fallbackClipPath.lineTo(px, py)
        }
        fallbackClipPath.close()

        // Heat-scorched toasted sepia outer halo.
        fallbackRimPaint.strokeWidth = max(24f, width * 0.055f)
        fallbackRimPaint.color = Color.argb(95, 112, 62, 24)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Brittle charcoal ash crust.
        fallbackRimPaint.strokeWidth = max(13f, width * 0.028f)
        fallbackRimPaint.color = Color.argb(225, 22, 16, 12)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Glowing cherry-orange ember vein rim.
        fallbackRimPaint.strokeWidth = max(5.5f, width * 0.011f)
        fallbackRimPaint.color = Color.argb(235, 232, 82, 14)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Reveal destination page inside the burned opening.
        canvas.save()
        canvas.clipPath(fallbackClipPath)
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)
        canvas.restore()

        // Crisp inner incandescent highlight.
        fallbackRimPaint.strokeWidth = max(2f, width * 0.0042f)
        fallbackRimPaint.color = Color.argb(215, 255, 218, 122)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)
    }

    private fun updateAndDrawParticles(
        canvas: Canvas,
        width: Float,
        height: Float,
        ox: Float,
        oy: Float,
        frontRadius: Float,
        progress: Float,
        dt: Float,
    ) {
        // Spawn fresh embers and charred ash flakes along the active burn perimeter.
        if (progress in 0.02f..0.90f) {
            val spawnCount = 4
            var spawned = 0
            for (i in particles.indices) {
                if (spawned >= spawnCount) break
                val pt = particles[i]
                if (!pt.active) {
                    val angle = rng.nextFloat() * (2.0 * PI).toFloat()
                    val jitter = 0.86f + rng.nextFloat() * 0.28f
                    val sx = ox + cos(angle) * frontRadius * jitter
                    val sy = oy + sin(angle) * frontRadius * jitter
                    if (sx in -24f..(width + 24f) && sy in -24f..(height + 24f)) {
                        val isAsh = rng.nextFloat() < 0.42f
                        pt.active = true
                        pt.isAsh = isAsh
                        pt.x = sx
                        pt.y = sy
                        pt.vx = (rng.nextFloat() - 0.5f) * width * (if (isAsh) 0.16f else 0.11f)
                        pt.vy = -(height * (if (isAsh) 0.06f + rng.nextFloat() * 0.10f else 0.11f + rng.nextFloat() * 0.18f))
                        pt.life = 0f
                        pt.maxLife = if (isAsh) 0.45f + rng.nextFloat() * 0.55f else 0.24f + rng.nextFloat() * 0.38f
                        pt.size =
                            (width * (if (isAsh) 0.0046f else 0.0026f)).coerceIn(1.8f, 6.5f) *
                            (0.65f + rng.nextFloat() * 0.85f)
                        pt.swayPhase = rng.nextFloat() * (2.0 * PI).toFloat()
                        pt.swayFreq = 4.5f + rng.nextFloat() * 6.5f
                        pt.rotationDeg = rng.nextFloat() * 360f
                        pt.spinDegPerSec = (rng.nextFloat() - 0.5f) * 260f
                        spawned++
                    }
                }
            }
        }

        // Step physics & render particles.
        for (i in particles.indices) {
            val pt = particles[i]
            if (!pt.active) continue
            pt.life += dt
            if (pt.life >= pt.maxLife) {
                pt.active = false
                continue
            }
            val normLife = (pt.life / pt.maxLife).coerceIn(0f, 1f)
            val sway = sin(pt.swayPhase + pt.life * pt.swayFreq) * width * (if (pt.isAsh) 0.055f else 0.032f)
            pt.x += (pt.vx + sway) * dt
            pt.y += pt.vy * dt
            pt.vy -= height * (if (pt.isAsh) 0.035f else 0.10f) * dt
            pt.vx *= 0.965f
            pt.rotationDeg += pt.spinDegPerSec * dt

            if (pt.isAsh) {
                val alpha = ((1f - normLife) * 165f).toInt().coerceIn(0, 255)
                val shade = (38f + normLife * 26f).toInt().coerceIn(24, 72)
                particlePaint.color = Color.argb(alpha, shade, shade - 4, shade - 6)
                val rx = pt.size * (1f - normLife * 0.25f)
                val ry = rx * 0.55f
                canvas.save()
                canvas.translate(pt.x, pt.y)
                canvas.rotate(pt.rotationDeg)
                ashRect.set(-rx, -ry, rx, ry)
                canvas.drawOval(ashRect, particlePaint)
                canvas.restore()
            } else {
                val flicker = 0.72f + 0.28f * sin(pt.swayPhase * 3f + pt.life * 28f)
                val fade = (1f - normLife) * flicker
                val coreRadius = pt.size * (1f - normLife * 0.45f)

                // Soft warm glow halo.
                val haloAlpha = (fade * 88f).toInt().coerceIn(0, 255)
                particlePaint.color = Color.argb(haloAlpha, 255, 118, 22)
                canvas.drawCircle(pt.x, pt.y, coreRadius * 2.4f, particlePaint)

                // Incandescent ember core cooling from gold-white to deep orange-red.
                val coreAlpha = (fade * 245f).toInt().coerceIn(0, 255)
                val g = (232f * (1f - normLife * 0.74f)).toInt().coerceIn(52, 245)
                val b = (135f * (1f - normLife * 0.96f)).toInt().coerceIn(8, 170)
                particlePaint.color = Color.argb(coreAlpha, 255, g, b)
                canvas.drawCircle(pt.x, pt.y, coreRadius, particlePaint)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createAgslShader(): RuntimeShader? = runCatching { RuntimeShader(BURN_THROUGH_AGSL) }.getOrNull()

    companion object {
        private const val MAX_PARTICLES = 72

        private const val BURN_THROUGH_AGSL = """
            uniform shader fromPage;
            uniform shader toPage;
            uniform float2 uResolution;
            uniform float2 uOrigin;
            uniform float uProgress;
            uniform float uTime;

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
                    p = p * 2.03 + float2(17.3, 9.1);
                    a *= 0.5;
                }
                return v;
            }

            half4 main(float2 fragCoord) {
                float2 res = max(uResolution, float2(1.0));
                float2 uv = fragCoord / res;
                float aspect = res.x / res.y;
                float2 pSpace = float2(uv.x * aspect, uv.y);

                // Vector from ignition point with subtle upward thermal drift (fire climbs faster upward).
                float2 dVec = (fragCoord - uOrigin) / res.x;
                float2 thermalVec = float2(dVec.x, dVec.y + max(0.0, -dVec.y) * -0.14);
                float radial = length(thermalVec);

                // Domain-warped multi-scale burn contour: organic lobes + fibrous ragged paper edge.
                float2 warp = float2(
                    fbm(pSpace * 3.8 + float2(2.1, 5.7)),
                    fbm(pSpace * 3.8 + float2(8.3, 1.4))
                );
                float coarse = fbm(pSpace * 5.2 + (warp - 0.5) * 1.15);
                float fineFiber = fbm(pSpace * 24.0 + warp * 2.2);
                float organicOffset = (coarse - 0.48) * 0.26 + (fineFiber - 0.5) * 0.055;

                float maxR = length(float2(1.0, 1.0 / max(aspect, 0.35))) * 1.24;
                // Smoothly fade noise offset at progress extremes so burn starts cleanly and finishes 100%.
                float activeEnv = smoothstep(0.0, 0.08, uProgress) * (1.0 - smoothstep(0.90, 1.0, uProgress));
                float front = uProgress * maxR + organicOffset * (0.35 + 0.65 * activeEnv);
                float diff = radial - front;

                half4 nextCol = toPage.eval(fragCoord);

                // Animated rising turbulence for flame licks, pulsing ember veins, and smoke wisps.
                float2 flameCoord = float2(pSpace.x * 16.0, pSpace.y * 16.0 + uTime * 4.8);
                float flameNoise = fbm(flameCoord + warp * 1.6);
                float emberPulse = fbm(pSpace * 28.0 + float2(uTime * 0.7, uTime * 1.4));

                if (diff < 0.0) {
                    // 1. Cast shadow right inside the curled charred rim onto the newly revealed page.
                    float edgeShadow = smoothstep(-0.042, 0.0, diff) * (0.42 + 0.25 * coarse);
                    half3 revealed = mix(nextCol.rgb, nextCol.rgb * half3(0.45, 0.36, 0.30), half(edgeShadow * activeEnv));

                    // 2. Subtle translucent rising smoke wisps near the active burn perimeter.
                    float smokeZone = smoothstep(-0.13, -0.008, diff) * (1.0 - smoothstep(-0.012, 0.0, diff));
                    float smokeWisp = fbm(float2(pSpace.x * 7.5, pSpace.y * 7.5 + uTime * 1.65) + warp * 0.8);
                    float smokeAlpha = smoothstep(0.46, 0.82, smokeWisp) * smokeZone * 0.22 * activeEnv;
                    revealed = mix(revealed, half3(0.24, 0.22, 0.21), half(smokeAlpha));

                    // 3. Thin flickering flame tongues licking slightly over the inner edge.
                    float innerFlameZone = smoothstep(-0.016 * (0.4 + flameNoise), 0.0, diff);
                    float tongue = smoothstep(0.42, 0.78, flameNoise) * innerFlameZone * activeEnv;
                    half3 flameCol = mix(half3(0.96, 0.30, 0.02), half3(1.0, 0.90, 0.50), half(smoothstep(0.55, 0.90, flameNoise)));
                    revealed = mix(revealed, flameCol, half(clamp(tongue * 0.92, 0.0, 1.0)));

                    return half4(revealed, 1.0);
                }

                // Heat-buckling / shriveling distortion on the unburned paper right ahead of the char.
                float buckleMask = 1.0 - smoothstep(0.0, 0.045, diff);
                float2 buckleOffset = (warp - 0.5) * buckleMask * res.x * 0.012 * activeEnv;
                half4 oldCol = fromPage.eval(fragCoord + buckleOffset);

                // Zone 1: Heat-scorched / toasted sepia browning ahead of the char.
                float scorchSpan = 0.075 + fineFiber * 0.055;
                float scorchMask = (1.0 - smoothstep(0.018, scorchSpan, diff)) * activeEnv;
                half3 toasted = oldCol.rgb * half3(0.74, 0.50, 0.27);
                half3 paperCol = mix(oldCol.rgb, toasted, half(scorchMask * 0.78));

                // Zone 2: Brittle dark charcoal / ash crust right behind the scorch.
                float charSpan = 0.026 + fineFiber * 0.022;
                float charMask = 1.0 - smoothstep(0.004, charSpan, diff);
                float ashGrain = 0.75 + 0.5 * fineFiber;
                half3 charcoal = half3(0.055, 0.042, 0.036) * half(ashGrain);
                paperCol = mix(paperCol, charcoal, half(clamp(charMask * 0.96, 0.0, 1.0)));

                // Zone 3: Pulsing incandescent ember veins glowing through cracks in the charcoal.
                float emberBand = (1.0 - smoothstep(0.0, 0.032, diff)) * activeEnv;
                float cracks = smoothstep(0.42, 0.76, emberPulse * 0.65 + fineFiber * 0.35);
                float hotSpots = smoothstep(0.35, 0.85, flameNoise);
                float emberIntensity = emberBand * (0.30 + 0.70 * cracks) * (0.45 + 0.55 * hotSpots);
                half3 deepCoal = half3(0.72, 0.09, 0.01);
                half3 brightEmber = half3(1.0, 0.42, 0.04);
                half3 emberCol = mix(deepCoal, brightEmber, half(hotSpots));
                paperCol = mix(paperCol, emberCol, half(clamp(emberIntensity * 1.15, 0.0, 1.0)));

                // Zone 4: White-hot active ignition rim where flames eat the paper fiber.
                float rimMask = (1.0 - smoothstep(0.0, 0.009 * (0.5 + flameNoise), diff)) * activeEnv;
                float rimHeat = rimMask * (0.55 + 0.45 * flameNoise);
                half3 hotCore = mix(half3(1.0, 0.58, 0.08), half3(1.0, 0.95, 0.70), half(smoothstep(0.45, 0.85, flameNoise)));
                paperCol = mix(paperCol, hotCore, half(clamp(rimHeat, 0.0, 1.0)));

                return half4(paperCol, 1.0);
            }
        """
    }
}
