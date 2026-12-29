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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure contour estimator shared between the CPU particle spawner, Canvas fallback, and unit tests.
 * Incorporates upward thermal convection (fire climbs noticeably faster upward than downward)
 * plus multi-harmonic organic lobe deformation so carbon flakes and ash dust detach directly
 * from the active charred perimeter.
 */
internal fun estimateBurnFrontRadiusPx(
    baseRadiusPx: Float,
    angleRad: Float,
    timeSec: Float,
): Float {
    val dirY = sin(angleRad)
    // In screen coordinates, negative Y is up: upward rays expand faster via convection.
    val upwardConvection = 1f - dirY * 0.22f
    val lobeWarp =
        0.095f * sin(angleRad * 3f + 0.7f) +
            0.055f * cos(angleRad * 5f - 1.15f) +
            0.032f * sin(angleRad * 9f + 2.1f) +
            0.016f * cos(angleRad * 15f + timeSec * 1.4f)
    return (baseRadiusPx * (upwardConvection + lobeWarp)).coerceAtLeast(0f)
}

/**
 * Burn-Through renderer: Android 13+ (API 33+) AGSL [RuntimeShader] six-stage thermal
 * combustion with ignition bloom, heat-contracted 3D curled lip lit by the reader's
 * overhead light source, patchy sepia pyrolysis, broken crackling ember front, matte
 * carbonized char with cellular cracks, perforated brittle ash-skeleton shelf, directional
 * cast shadow + ember bounce-light, rising smoke wisps, and contour-synced jagged carbon
 * flakes, ash dust motes, and sparks. Includes a matched multi-layered Skia Canvas fallback
 * for API 26–32.
 */
class BurnThroughRenderer : PageTurnRenderer {
    private class BurnParticle {
        var active: Boolean = false
        var kind: Int = KIND_CHAR_FLAKE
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
        var tumblePhase: Float = 0f
        var tumbleSpeed: Float = 5f
        var shapeSeed: Float = 0f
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
    private val fallbackShadowPath = Path()
    private val flakePath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()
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
            drawAgsl(canvas, width, height, fromPage, toPage, p, ox, oy, elapsedSec, params)
        } else {
            drawFallback(canvas, width, height, fromPage, toPage, p, ox, oy, elapsedSec, params)
        }

        val maxDist =
            max(
                max(hypot(ox, oy), hypot(width - ox, oy)),
                max(hypot(ox, height - oy), hypot(width - ox, height - oy)),
            )
        // Match the shader's ignition bloom delay so flakes begin detaching once the carbonized
        // shelf opens (~0.06 progress) and track the trailing ash-skeleton radius.
        val burnTravel = ((p - 0.04f) / 0.96f).coerceIn(0f, 1f)
        val frontRadius = burnTravel * maxDist * 1.14f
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
        params: TurnRenderParams,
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
        shader.setFloatUniform(
            "uLightPos",
            params.lightX,
            params.lightY,
            params.lightZ.coerceAtLeast(0.4f),
        )
        shader.setFloatUniform(
            "uLightParams",
            params.lightIntensity.coerceIn(0f, 1.5f),
            params.lightWarmth.coerceIn(-1f, 1f),
            if (params.isDark) 1f else 0f,
        )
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
        params: TurnRenderParams,
    ) {
        val maxDist =
            max(
                max(hypot(ox, oy), hypot(width - ox, oy)),
                max(hypot(ox, height - oy), hypot(width - ox, height - oy)),
            )
        val burnTravel = ((progress - 0.04f) / 0.96f).coerceIn(0f, 1f)
        val baseRadius = burnTravel * maxDist * 1.18f

        // 1. Draw old page everywhere.
        canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)

        // 2. Jagged multi-harmonic organic cutout path with upward thermal convection.
        fallbackClipPath.rewind()
        val steps = 84
        for (i in 0..steps) {
            val angle = (i.toFloat() / steps) * (2.0 * PI).toFloat()
            val rad = estimateBurnFrontRadiusPx(baseRadius, angle, timeSec)
            val px = ox + cos(angle) * rad
            val py = oy + sin(angle) * rad
            if (i == 0) fallbackClipPath.moveTo(px, py) else fallbackClipPath.lineTo(px, py)
        }
        fallbackClipPath.close()

        // Heat-scorched toasted sepia outer halo on unburned paper.
        fallbackRimPaint.strokeWidth = max(28f, width * 0.062f)
        fallbackRimPaint.color = Color.argb(92, 114, 62, 24)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Active broken orange ember line ahead of the carbonized shelf.
        fallbackRimPaint.strokeWidth = max(6f, width * 0.012f)
        fallbackRimPaint.color = Color.argb(228, 232, 86, 16)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Reveal destination page inside the burned opening with directional drop shadow.
        canvas.save()
        canvas.clipPath(fallbackClipPath)
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)

        val shadowScale = (width * 0.018f) / params.lightZ.coerceAtLeast(0.6f)
        val shadowDx = -params.lightX * shadowScale
        val shadowDy = -params.lightY * shadowScale + width * 0.008f
        fallbackShadowPath.set(fallbackClipPath)
        fallbackShadowPath.offset(shadowDx, shadowDy)
        fallbackRimPaint.strokeWidth = max(16f, width * 0.032f)
        fallbackRimPaint.color = Color.argb(if (params.isDark) 90 else 120, 14, 10, 8)
        canvas.drawPath(fallbackShadowPath, fallbackRimPaint)
        canvas.restore()

        // Matte black carbonized char crust trailing inside the ember line.
        fallbackRimPaint.strokeWidth = max(14f, width * 0.028f)
        fallbackRimPaint.color = Color.argb(235, 20, 17, 15)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Oxidized ash-grey brittle inner lip.
        fallbackRimPaint.strokeWidth = max(4.5f, width * 0.009f)
        fallbackRimPaint.color = Color.argb(185, 76, 72, 68)
        canvas.drawPath(fallbackClipPath, fallbackRimPaint)

        // Subtle warm incandescent inner highlights.
        fallbackRimPaint.strokeWidth = max(1.8f, width * 0.0038f)
        fallbackRimPaint.color = Color.argb(190, 255, 206, 110)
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
        // Spawn jagged carbon flakes, fine ash dust, and occasional sparks directly along the
        // estimated trailing ash-skeleton contour.
        if (progress in 0.06f..0.90f && frontRadius > 8f) {
            val spawnCount = 6
            var spawned = 0
            for (i in particles.indices) {
                if (spawned >= spawnCount) break
                val pt = particles[i]
                if (!pt.active) {
                    val angle = rng.nextFloat() * (2.0 * PI).toFloat()
                    val contourRadius = estimateBurnFrontRadiusPx(frontRadius, angle, elapsedSec)
                    // Spawn right inside the trailing carbonized/ash-skeleton shelf.
                    val shelfRadius = (contourRadius * (0.91f + rng.nextFloat() * 0.11f)).coerceAtLeast(4f)
                    val sx = ox + cos(angle) * shelfRadius
                    val sy = oy + sin(angle) * shelfRadius
                    if (sx in -28f..(width + 28f) && sy in -28f..(height + 28f)) {
                        val roll = rng.nextFloat()
                        val kind =
                            when {
                                roll < 0.48f -> KIND_CHAR_FLAKE
                                roll < 0.84f -> KIND_ASH_DUST
                                else -> KIND_SPARK
                            }
                        pt.active = true
                        pt.kind = kind
                        pt.x = sx
                        pt.y = sy
                        pt.life = 0f
                        pt.shapeSeed = rng.nextFloat() * 100f
                        pt.swayPhase = rng.nextFloat() * (2.0 * PI).toFloat()
                        pt.rotationDeg = rng.nextFloat() * 360f
                        pt.tumblePhase = rng.nextFloat() * (2.0 * PI).toFloat()

                        when (kind) {
                            KIND_CHAR_FLAKE -> {
                                // Detaches gently inward/upward from the curled carbon rim, then tumbles.
                                val inward = -0.04f * width
                                pt.vx = cos(angle) * inward + (rng.nextFloat() - 0.5f) * width * 0.10f
                                pt.vy = -(height * (0.045f + rng.nextFloat() * 0.095f))
                                pt.maxLife = 0.52f + rng.nextFloat() * 0.58f
                                pt.size =
                                    (width * 0.0062f).coerceIn(2.6f, 9.2f) *
                                    (0.65f + rng.nextFloat() * 0.90f)
                                pt.swayFreq = 3.5f + rng.nextFloat() * 4.5f
                                pt.spinDegPerSec = (rng.nextFloat() - 0.5f) * 210f
                                pt.tumbleSpeed = 4.2f + rng.nextFloat() * 5.0f
                            }
                            KIND_ASH_DUST -> {
                                // Fine crumbling dust motes drifting lazily in thermal draft.
                                pt.vx = (rng.nextFloat() - 0.5f) * width * 0.14f
                                pt.vy = -(height * (0.025f + rng.nextFloat() * 0.065f))
                                pt.maxLife = 0.45f + rng.nextFloat() * 0.65f
                                pt.size =
                                    (width * 0.0022f).coerceIn(1.0f, 3.2f) *
                                    (0.6f + rng.nextFloat() * 0.9f)
                                pt.swayFreq = 5.5f + rng.nextFloat() * 6.5f
                                pt.spinDegPerSec = 0f
                                pt.tumbleSpeed = 0f
                            }
                            else -> {
                                // Crisp, fast-rising incandescent spark.
                                pt.vx = (rng.nextFloat() - 0.5f) * width * 0.09f
                                pt.vy = -(height * (0.13f + rng.nextFloat() * 0.19f))
                                pt.maxLife = 0.20f + rng.nextFloat() * 0.30f
                                pt.size =
                                    (width * 0.0023f).coerceIn(1.4f, 4.4f) *
                                    (0.65f + rng.nextFloat() * 0.75f)
                                pt.swayFreq = 6.0f + rng.nextFloat() * 7.0f
                                pt.spinDegPerSec = 0f
                                pt.tumbleSpeed = 0f
                            }
                        }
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
            val swayAmp =
                when (pt.kind) {
                    KIND_CHAR_FLAKE -> 0.048f
                    KIND_ASH_DUST -> 0.062f
                    else -> 0.028f
                }
            val sway = sin(pt.swayPhase + pt.life * pt.swayFreq) * width * swayAmp
            pt.x += (pt.vx + sway) * dt
            pt.y += pt.vy * dt

            when (pt.kind) {
                KIND_CHAR_FLAKE -> {
                    // Initial upward thermal lift fades into slight settling drag as flake cools.
                    val liftAccel = if (normLife < 0.45f) -0.055f else 0.045f
                    pt.vy += height * liftAccel * dt
                    pt.vx *= 0.96f
                    pt.vy *= 0.975f
                    pt.rotationDeg += pt.spinDegPerSec * dt
                    pt.tumblePhase += pt.tumbleSpeed * dt

                    val alpha = ((1f - normLife * normLife) * 210f).toInt().coerceIn(0, 255)
                    // Oxidize from matte jet-black carbon to fragile ash-grey as the flake cools.
                    val shade = (22f + normLife * 78f).toInt().coerceIn(18, 112)
                    particlePaint.color = Color.argb(alpha, shade, (shade - 2).coerceAtLeast(0), (shade - 4).coerceAtLeast(0))

                    val scale = pt.size * (1f - normLife * 0.30f)
                    val foreshortenY = (0.28f + 0.72f * abs(cos(pt.tumblePhase)))
                    buildCharFlakePath(flakePath, scale, foreshortenY, pt.shapeSeed)

                    canvas.save()
                    canvas.translate(pt.x, pt.y)
                    canvas.rotate(pt.rotationDeg)
                    canvas.drawPath(flakePath, particlePaint)
                    canvas.restore()
                }
                KIND_ASH_DUST -> {
                    pt.vy -= height * 0.015f * dt
                    pt.vx *= 0.94f
                    pt.vy *= 0.96f
                    val alpha = ((1f - normLife) * 145f).toInt().coerceIn(0, 255)
                    val shade = (78f + normLife * 52f).toInt().coerceIn(64, 145)
                    particlePaint.color = Color.argb(alpha, shade, shade - 3, shade - 5)
                    canvas.drawCircle(pt.x, pt.y, pt.size * (1f - normLife * 0.35f), particlePaint)
                }
                else -> {
                    pt.vy -= height * 0.11f * dt
                    pt.vx *= 0.97f
                    val flicker = 0.70f + 0.30f * sin(pt.swayPhase * 3f + pt.life * 32f)
                    val fade = (1f - normLife) * flicker
                    val coreRadius = pt.size * (1f - normLife * 0.50f)

                    val haloAlpha = (fade * 78f).toInt().coerceIn(0, 255)
                    particlePaint.color = Color.argb(haloAlpha, 255, 110, 18)
                    canvas.drawCircle(pt.x, pt.y, coreRadius * 2.2f, particlePaint)

                    val coreAlpha = (fade * 245f).toInt().coerceIn(0, 255)
                    val g = (232f * (1f - normLife * 0.78f)).toInt().coerceIn(48, 245)
                    val b = (130f * (1f - normLife * 0.96f)).toInt().coerceIn(6, 160)
                    particlePaint.color = Color.argb(coreAlpha, 255, g, b)
                    canvas.drawCircle(pt.x, pt.y, coreRadius, particlePaint)
                }
            }
        }
    }

    private fun buildCharFlakePath(
        out: Path,
        radius: Float,
        scaleY: Float,
        seed: Float,
    ) {
        out.rewind()
        val verts = 5
        for (k in 0 until verts) {
            val baseAngle = (k.toFloat() / verts) * (2.0 * PI).toFloat()
            val jitterAngle = baseAngle + 0.28f * sin(seed + k * 2.3f)
            val rad = radius * (0.58f + 0.42f * abs(cos(seed * 1.7f + k * 1.9f)))
            val vx = cos(jitterAngle) * rad
            val vy = sin(jitterAngle) * rad * scaleY
            if (k == 0) out.moveTo(vx, vy) else out.lineTo(vx, vy)
        }
        out.close()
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
            prewarmedShader = runCatching { RuntimeShader(BURN_THROUGH_AGSL) }.getOrNull()
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun acquireShader(): RuntimeShader? {
            val warmed = prewarmedShader as? RuntimeShader
            if (warmed != null) {
                synchronized(BURN_THROUGH_AGSL) {
                    val taken = prewarmedShader as? RuntimeShader
                    if (taken != null) {
                        prewarmedShader = null
                        return taken
                    }
                }
            }
            return runCatching { RuntimeShader(BURN_THROUGH_AGSL) }.getOrNull()
        }

        private const val MAX_PARTICLES = 110
        private const val KIND_CHAR_FLAKE = 0
        private const val KIND_ASH_DUST = 1
        private const val KIND_SPARK = 2

        private const val BURN_THROUGH_AGSL = """
            uniform shader fromPage;
            uniform shader toPage;
            uniform float2 uResolution;
            uniform float2 uOrigin;
            uniform float uProgress;
            uniform float uTime;
            uniform float3 uLightPos;
            uniform float3 uLightParams;

            float hash(float2 p) {
                return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453123);
            }

            float2 hash2(float2 p) {
                return float2(
                    fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453),
                    fract(sin(dot(p, float2(269.5, 183.3))) * 43758.5453)
                );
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

            // Cellular distance for carbonized char cracks and perforated ash-web holes.
            float cellularEdge(float2 p) {
                float2 n = floor(p);
                float2 f = fract(p);
                float md1 = 8.0;
                float md2 = 8.0;
                for (int j = -1; j <= 1; j++) {
                    for (int i = -1; i <= 1; i++) {
                        float2 g = float2(float(i), float(j));
                        float2 o = hash2(n + g);
                        float2 r = g + o - f;
                        float d = dot(r, r);
                        if (d < md1) {
                            md2 = md1;
                            md1 = d;
                        } else if (d < md2) {
                            md2 = d;
                        }
                    }
                }
                return sqrt(md2) - sqrt(md1);
            }

            half4 main(float2 fragCoord) {
                float2 res = max(uResolution, float2(1.0));
                float2 uv = fragCoord / res;
                float aspect = res.x / res.y;
                float2 pSpace = float2(uv.x * aspect, uv.y);

                // Vector from ignition point with upward thermal convection (fire climbs faster upward).
                float2 dVec = (fragCoord - uOrigin) / res.x;
                float upward = max(0.0, -dVec.y);
                float downward = max(0.0, dVec.y);
                float2 thermalVec = float2(dVec.x, dVec.y - upward * 0.24 + downward * 0.06);
                float radial = length(thermalVec);
                float2 radialDir = radial > 0.0005 ? (thermalVec / radial) : float2(0.0, -1.0);

                // Domain-warped organic burn contour: uneven stalling lobes + ragged paper-fiber edge.
                float2 warp = float2(
                    fbm(pSpace * 3.6 + float2(2.1, 5.7)),
                    fbm(pSpace * 3.6 + float2(8.3, 1.4))
                );
                float coarse = fbm(pSpace * 4.8 + (warp - 0.5) * 1.25);
                float fineFiber = fbm(pSpace * 26.0 + warp * 2.4);
                float organicOffset = (coarse - 0.48) * 0.28 + (fineFiber - 0.5) * 0.062;

                // Ignition bloom (0..0.10): tiny dark scorch spot catches ember before punching through.
                float ignitionBloom = smoothstep(0.0, 0.11, uProgress);
                float endFade = 1.0 - smoothstep(0.88, 1.0, uProgress);
                float activeEnv = ignitionBloom * endFade;
                float burnTravel = smoothstep(0.03, 1.0, uProgress);

                float maxR = length(float2(1.0, 1.0 / max(aspect, 0.35))) * 1.32;
                float front = burnTravel * maxR + organicOffset * (0.28 + 0.72 * activeEnv);
                float diff = radial - front;

                // Animated turbulence for flickering embers, rising smoke, and cellular char cracks.
                float2 flameCoord = float2(pSpace.x * 16.0, pSpace.y * 16.0 + uTime * 4.6);
                float flameNoise = fbm(flameCoord + warp * 1.6);
                float emberPulse = fbm(pSpace * 24.0 + float2(uTime * 0.65, uTime * 1.35));
                float cellCrack = cellularEdge(pSpace * 34.0 + warp * 1.8);
                float ashWeb = fbm(pSpace * 20.0 + warp * 2.1);

                // Overhead light vector for curled-lip shading and directional shadow on the next page.
                float3 lightPos = float3(uLightPos.x, uLightPos.y, max(uLightPos.z, 0.4));
                float2 fragNorm = (uv - 0.5) * 2.0;
                float3 toLight = normalize(float3(lightPos.x - fragNorm.x, lightPos.y - fragNorm.y, lightPos.z));
                float lightIntensity = uLightParams.x;
                float lightWarmth = uLightParams.y;
                float isDark = uLightParams.z;
                half3 lightTint = mix(half3(0.92, 0.96, 1.0), half3(1.0, 0.91, 0.78), half(lightWarmth * 0.5 + 0.5));

                // Directional shadow offset cast from the curled carbon lip onto the revealed page.
                float2 shadowOffset = float2(-lightPos.x, -lightPos.y) * (0.018 / lightPos.z) + float2(0.0, 0.008);
                float2 shadowThermal = thermalVec - shadowOffset;
                float shadowDiff = length(shadowThermal) - front;

                half4 nextCol = toPage.eval(fragCoord);

                // Revealed destination page (with directional cast shadow, ember bounce, and smoke).
                half3 revealed = nextCol.rgb;
                float shadowBand = smoothstep(-0.095, -0.025, shadowDiff) * (1.0 - smoothstep(-0.025, 0.012, shadowDiff));
                float shadowStrength = (isDark > 0.5 ? 0.34 : 0.48) * (0.65 + 0.35 * lightIntensity) * activeEnv;
                revealed = mix(revealed, revealed * half3(0.38, 0.32, 0.28), half(clamp(shadowBand * shadowStrength, 0.0, 0.68)));

                // Subtle warm ember bounce-light onto the revealed paper near hot rim pockets.
                float bounceZone = smoothstep(-0.085, -0.005, diff) * (1.0 - smoothstep(-0.005, 0.015, diff));
                float hotPocket = smoothstep(0.45, 0.85, flameNoise);
                revealed += half3(0.28, 0.09, 0.015) * half(bounceZone * hotPocket * activeEnv * (isDark > 0.5 ? 0.55 : 0.32));

                // Translucent rising smoke wisps drifting off the active burn perimeter.
                float smokeZone = smoothstep(-0.17, -0.02, diff) * (1.0 - smoothstep(-0.02, 0.005, diff));
                float smokeWisp = fbm(float2(pSpace.x * 7.2, pSpace.y * 7.2 + uTime * 1.55) + warp * 0.85);
                float smokeAlpha = smoothstep(0.46, 0.84, smokeWisp) * smokeZone * 0.24 * activeEnv;
                half3 smokeCol = isDark > 0.5 ? half3(0.30, 0.28, 0.27) : half3(0.22, 0.20, 0.19);
                revealed = mix(revealed, smokeCol, half(smokeAlpha));

                // Trailing carbonized char + perforated brittle ash-skeleton shelf behind the ember line.
                // Width smoothly collapses to 0 at endFade so final frame reveals 100% clean toPage.
                float ashShelfDepth = (0.068 + 0.032 * coarse) * activeEnv;
                if (diff < -ashShelfDepth) {
                    return half4(revealed, 1.0);
                }

                // Sample old page with heat-contraction / shriveling warp right ahead of the char.
                float buckleMask = 1.0 - smoothstep(-0.015, 0.065, diff);
                float2 curlPull = -radialDir * buckleMask * res.x * 0.009 * activeEnv;
                float2 buckleOffset = (warp - 0.5) * buckleMask * res.x * 0.012 * activeEnv + curlPull;
                half4 oldCol = fromPage.eval(fragCoord + buckleOffset);

                if (diff < 0.0) {
                    // Zone 5 & 4: Behind the active ember front.
                    // tBehind = 0 right at the ember line, 1 at the crumbling outer ash-skeleton edge.
                    float tBehind = clamp(-diff / max(ashShelfDepth, 0.001), 0.0, 1.0);

                    // Cellular perforation eats lace-like holes into the brittle ash shelf until it crumbles.
                    float holeThreshold = smoothstep(0.22, 0.96, tBehind);
                    float ashStructure = ashWeb * 0.68 + smoothstep(0.0, 0.22, cellCrack) * 0.32;
                    float ashCoverage = smoothstep(holeThreshold - 0.08, holeThreshold + 0.08, ashStructure);

                    if (ashCoverage < 0.02) {
                        return half4(revealed, 1.0);
                    }

                    // Matte carbonized char (near-black) oxidizing to fragile ash-grey as it cools.
                    float inkGhost = dot(oldCol.rgb, half3(0.299, 0.587, 0.114));
                    half3 matteCarbon = half3(0.042, 0.037, 0.035) * half(0.70 + 0.45 * fineFiber);
                    // Faint ghost of original printed ink inside freshly carbonized paper.
                    matteCarbon *= half(mix(0.68, 1.0, clamp(inkGhost, 0.0, 1.0)));

                    half3 oxidizedAsh = half3(0.24, 0.225, 0.215) * half(0.75 + 0.45 * ashWeb);
                    float oxidizeMix = smoothstep(0.32, 0.88, tBehind + (ashWeb - 0.5) * 0.25);
                    half3 charCol = mix(matteCarbon, oxidizedAsh, half(oxidizeMix));

                    // Cellular cracks inside the carbonized crust with fading deep-red coal glow.
                    float crackMask = 1.0 - smoothstep(0.02, 0.11, cellCrack);
                    float crackHeat = (1.0 - smoothstep(0.0, 0.58, tBehind)) * smoothstep(0.30, 0.78, emberPulse);
                    half3 crackCoal = mix(half3(0.015, 0.012, 0.012), half3(0.88, 0.22, 0.02), half(crackHeat));
                    charCol = mix(charCol, crackCoal, half(crackMask * 0.85));

                    // Curled-lip rim lighting from overhead light source on the brittle ash shelf.
                    float3 ashNormal = normalize(float3(radialDir.x * 0.55, radialDir.y * 0.55, 0.65));
                    float ashLit = max(0.0, dot(ashNormal, toLight));
                    charCol *= half(0.78 + 0.38 * ashLit * lightIntensity);

                    // Thin glowing ember fringe right where diff approaches 0.
                    float trailingEmber = (1.0 - smoothstep(0.0, 0.22, tBehind)) * smoothstep(0.36, 0.78, flameNoise);
                    half3 coalCol = mix(half3(0.78, 0.14, 0.01), half3(1.0, 0.54, 0.06), half(hotPocket));
                    charCol = mix(charCol, coalCol, half(clamp(trailingEmber * 0.88 * activeEnv, 0.0, 1.0)));

                    return half4(mix(revealed, charCol, half(ashCoverage)), 1.0);
                }

                // Ahead of the ember line (diff >= 0.0):
                // Zone 1: Subtle warm desiccation + 3D curled-lip shading on unburned paper.
                float curlZone = (1.0 - smoothstep(0.0, 0.075, diff)) * activeEnv;
                float3 curlNormal = normalize(float3(-radialDir.x * curlZone * 0.62, -radialDir.y * curlZone * 0.62, 1.0));
                float ndl = max(0.0, dot(curlNormal, toLight));
                float curlShade = mix(1.0, 0.84 + 0.30 * ndl * lightIntensity, curlZone);
                half3 paperCol = oldCol.rgb * half(curlShade) * mix(half3(1.0), lightTint, half(curlZone * 0.16));

                // Zone 2: Patchy sepia pyrolysis scorch following paper grain.
                float scorchSpan = 0.072 + fineFiber * 0.052 + (coarse - 0.5) * 0.024;
                float scorchMask = (1.0 - smoothstep(0.012, max(0.025, scorchSpan), diff)) * activeEnv;
                half3 toasted = paperCol * half3(0.68, 0.44, 0.22);
                paperCol = mix(paperCol, toasted, half(clamp(scorchMask * 0.84, 0.0, 1.0)));

                // Zone 3a: Darkening pre-char carbon rim right behind the sepia scorch.
                float preCharSpan = 0.020 + fineFiber * 0.016;
                float preCharMask = (1.0 - smoothstep(0.002, preCharSpan, diff)) * activeEnv;
                half3 preChar = half3(0.06, 0.045, 0.038) * half(0.75 + 0.45 * fineFiber);
                paperCol = mix(paperCol, preChar, half(clamp(preCharMask * 0.94, 0.0, 1.0)));

                // Zone 3b: Broken, crackling active ignition/ember line (irregular hotspots, not a solid ring).
                float emberWidth = 0.013 * (0.45 + 0.85 * flameNoise);
                float emberLine = (1.0 - smoothstep(0.0, emberWidth, diff)) * activeEnv;
                float activeBreakup = smoothstep(0.26, 0.74, flameNoise * 0.65 + emberPulse * 0.35);
                float emberStrength = emberLine * (0.28 + 0.72 * activeBreakup);
                half3 deepEmber = half3(0.82, 0.16, 0.01);
                half3 hotCore = half3(1.0, 0.92, 0.62);
                half3 emberCol = mix(deepEmber, hotCore, half(smoothstep(0.48, 0.88, flameNoise)));
                paperCol = mix(paperCol, emberCol, half(clamp(emberStrength * 1.10, 0.0, 1.0)));

                return half4(paperCol, 1.0);
            }
        """
    }
}
