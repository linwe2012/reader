package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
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
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure elastica profile generator for Ridge Push Buckling.
 *
 * Computes [segments] + 1 vertices `(xOut[i], zOut[i])` for an inextensible sheet of
 * width [width] buckled with peak tangent angle [alpha] using `theta(u) = alpha * cos(pi * u)`
 * evaluated at segment midpoints `u = (i + 0.5) / N`.
 *
 * Midpoint symmetry guarantees:
 * 1. Exact arc-length conservation: `sum(hypot(dx_i, dz_i)) == width`.
 * 2. Exact right-edge desk contact: `zOut[segments] == 0` (within floating-point epsilon).
 */
internal fun computeElasticaProfile(
    width: Float,
    alpha: Float,
    segments: Int,
    xOut: FloatArray,
    zOut: FloatArray,
) {
    val ds = width / segments.toFloat()
    var x = 0f
    var z = 0f
    xOut[0] = 0f
    zOut[0] = 0f
    for (i in 0 until segments) {
        val uMid = (i + 0.5f) / segments.toFloat()
        val theta = alpha * cos(PI * uMid).toFloat()
        x += ds * cos(theta)
        z += ds * sin(theta)
        xOut[i + 1] = x
        zOut[i + 1] = z
    }
}

/**
 * Ridge Push Buckling renderer (Skia Canvas + API 33+ AGSL matte paper shader).
 *
 * Side-push compression buckles an inextensible 76-strip elastica arch upward off the desk
 * with an arched shadow tunnel underneath, both-sides paper texture mapping, Oren-Nayar matte
 * paper shading (with tangent-space micro-normal relief on API 33+), back-to-front painter
 * sorting for overhang self-occlusion, and elastic snap-over past `p = 0.62`.
 */
class RidgePushRenderer : PageTurnRenderer {
    private class StripRef {
        var index: Int = 0
        var avgZ: Float = 0f
        var normalX: Float = 0f
        var normalZ: Float = 1f
        var backFacing: Boolean = false
    }

    private val xLocal = FloatArray(STRIPS + 1)
    private val zLocal = FloatArray(STRIPS + 1)
    private val projTopX = FloatArray(STRIPS + 1)
    private val projTopY = FloatArray(STRIPS + 1)
    private val projBotX = FloatArray(STRIPS + 1)
    private val projBotY = FloatArray(STRIPS + 1)
    private val worldZ = FloatArray(STRIPS + 1)

    private val stripRefs = Array(STRIPS) { StripRef() }
    private val srcQuad = FloatArray(8)
    private val dstQuad = FloatArray(8)
    private val polyMatrix = Matrix()
    private val textureLocalMatrix = Matrix()
    private val normalLocalMatrix = Matrix()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backFacePaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 44
        }
    private val versoTexturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tunnelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stripPath = Path()
    private val tunnelPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()

    private var cachedTextureBitmap: Bitmap? = null
    private var cachedTextureShader: BitmapShader? = null
    private var cachedNormalBitmap: Bitmap? = null
    private var cachedNormalShader: BitmapShader? = null

    private val matteStripShader: RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            createMatteStripShader()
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

        // 1. Base layer: revealed next page underneath the buckled arch.
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)

        // 2. Compute elastica buckling angle alpha & global spine rotation phi.
        val alpha: Float
        val phi: Float
        if (p <= TIP_THRESHOLD) {
            val t = (p / TIP_THRESHOLD).coerceIn(0f, 1f)
            alpha = MAX_ALPHA * t.pow(0.78f)
            phi = 0f
        } else {
            val snapT = ((p - TIP_THRESHOLD) / (1f - TIP_THRESHOLD)).coerceIn(0f, 1f)
            val easedSnap = 1f - (1f - snapT).pow(2.35f)
            alpha = MAX_ALPHA * (1f - easedSnap)
            phi = (easedSnap * PI).toFloat()
        }

        computeElasticaProfile(width, alpha, STRIPS, xLocal, zLocal)

        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        val camDist = width * 2.35f
        val cx = width * 0.5f
        val cy = height * 0.5f

        var maxArchZ = 0f
        var rightContactScreenX = width

        // 3. Rotate profile around left spine (x = 0, z = 0) and project top/bottom edges.
        for (i in 0..STRIPS) {
            val lx = xLocal[i]
            val lz = zLocal[i]
            val rx = lx * cosPhi - lz * sinPhi
            val rz = lx * sinPhi + lz * cosPhi
            worldZ[i] = rz
            if (rz > maxArchZ) maxArchZ = rz

            val persp = camDist / max(camDist * 0.25f, camDist - rz)
            val sx = cx + (rx - cx) * persp
            val topY = cy + (0f - cy) * persp
            val botY = cy + (height - cy) * persp

            projTopX[i] = sx
            projTopY[i] = topY
            projBotX[i] = sx
            projBotY[i] = botY
            if (i == STRIPS) rightContactScreenX = sx
        }

        // 4. Draw directional shadow tunnel cast leftward underneath the buckled arch onto toPage (right->left light).
        if (maxArchZ > 2f) {
            val tunnelAlpha = ((maxArchZ / (width * 0.34f)).coerceIn(0f, 1f) * 145f).toInt()
            val shadowRight = rightContactScreenX.coerceIn(0f, width)
            if (shadowRight > 4f) {
                tunnelPaint.shader =
                    LinearGradient(
                        0f,
                        0f,
                        shadowRight,
                        0f,
                        intArrayOf(
                            Color.argb((tunnelAlpha * 0.65f).toInt(), 20, 14, 8),
                            Color.argb(tunnelAlpha, 20, 14, 8),
                            Color.argb((tunnelAlpha * 0.42f).toInt(), 20, 14, 8),
                            0x00140E08,
                        ),
                        floatArrayOf(0f, 0.28f, 0.68f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                tunnelPath.rewind()
                tunnelPath.moveTo(0f, 0f)
                tunnelPath.lineTo(shadowRight, 0f)
                tunnelPath.lineTo(shadowRight, height)
                tunnelPath.lineTo(0f, height)
                tunnelPath.close()
                canvas.drawPath(tunnelPath, tunnelPaint)
            }
        }

        // 5. Populate strip descriptors and painter-sort back-to-front by avgZ.
        for (i in 0 until STRIPS) {
            val ref = stripRefs[i]
            ref.index = i
            ref.avgZ = (worldZ[i] + worldZ[i + 1]) * 0.5f

            val dx = projTopX[i + 1] - projTopX[i]
            val dz = worldZ[i + 1] - worldZ[i]
            val len = max(1e-4f, hypot(dx, dz))
            ref.normalX = -dz / len
            ref.normalZ = dx / len
            ref.backFacing = dx < 0f
        }

        for (i in 1 until STRIPS) {
            val key = stripRefs[i]
            val keyZ = key.avgZ
            var j = i - 1
            while (j >= 0 && stripRefs[j].avgZ > keyZ) {
                stripRefs[j + 1] = stripRefs[j]
                j--
            }
            stripRefs[j + 1] = key
        }

        val bmpW = fromPage.width.toFloat()
        val bmpH = fromPage.height.toFloat()
        val stripBmpW = bmpW / STRIPS.toFloat()
        val backPaperColor = blendPaperBackColor(params.paperBackColor)
        val useAgslNormal =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                matteStripShader != null &&
                params.paperNormalBitmap != null &&
                params.paperNormalStrength > 0.001f

        // 6. Draw painter-sorted trapezoidal strips with both-sides texture & Oren-Nayar matte shading.
        for (k in 0 until STRIPS) {
            val ref = stripRefs[k]
            val i = ref.index
            val x0 = projTopX[i]
            val x1 = projTopX[i + 1]
            if (max(x0, x1) < -2f || min(x0, x1) > width + 2f) continue

            val tY0 = projTopY[i]
            val tY1 = projTopY[i + 1]
            val bY0 = projBotY[i]
            val bY1 = projBotY[i + 1]

            val u0 = i * stripBmpW
            val u1 = (i + 1) * stripBmpW

            val overlap = if (x1 >= x0) 0.6f else -0.6f
            srcQuad[0] = u0
            srcQuad[1] = 0f
            srcQuad[2] = u1
            srcQuad[3] = 0f
            srcQuad[4] = u1
            srcQuad[5] = bmpH
            srcQuad[6] = u0
            srcQuad[7] = bmpH

            dstQuad[0] = x0
            dstQuad[1] = tY0
            dstQuad[2] = x1 + overlap
            dstQuad[3] = tY1
            dstQuad[4] = x1 + overlap
            dstQuad[5] = bY1
            dstQuad[6] = x0
            dstQuad[7] = bY0

            stripPath.rewind()
            stripPath.moveTo(dstQuad[0], dstQuad[1])
            stripPath.lineTo(dstQuad[2], dstQuad[3])
            stripPath.lineTo(dstQuad[4], dstQuad[5])
            stripPath.lineTo(dstQuad[6], dstQuad[7])
            stripPath.close()

            if (!polyMatrix.setPolyToPoly(srcQuad, 0, dstQuad, 0, 4)) continue

            canvas.save()
            canvas.clipPath(stripPath)
            if (ref.backFacing) {
                shadePaint.shader = null
                shadePaint.color = backPaperColor
                canvas.drawPath(stripPath, shadePaint)
                drawVersoStripTexture(canvas, bmpW, bmpH, params)
                if (params.showBackFaceText) {
                    canvas.drawBitmap(fromPage, polyMatrix, backFacePaint)
                }
            } else {
                canvas.drawBitmap(fromPage, polyMatrix, bitmapPaint)
            }

            val nx = if (ref.backFacing) -ref.normalX else ref.normalX
            val nz = if (ref.backFacing) -ref.normalZ else ref.normalZ
            if (useAgslNormal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                drawAgslMatteStripShading(canvas, bmpW, bmpH, nx, nz, params)
            } else {
                drawFallbackMatteStripShading(canvas, nx, nz)
            }
            canvas.restore()
        }
    }

    private fun drawVersoStripTexture(
        canvas: Canvas,
        bmpW: Float,
        bmpH: Float,
        params: TurnRenderParams,
    ) {
        val texBmp = params.paperTextureBitmap ?: return
        val alphaInt = (params.paperTextureAlpha * 255f).roundToInt().coerceIn(0, 255)
        if (alphaInt <= 0) return

        if (cachedTextureBitmap !== texBmp) {
            cachedTextureBitmap = texBmp
            val mode = if (params.paperTextureTileRepeat) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP
            cachedTextureShader = BitmapShader(texBmp, mode, mode)
        }
        val shader = cachedTextureShader ?: return
        if (params.paperTextureTileRepeat) {
            textureLocalMatrix.set(polyMatrix)
        } else {
            val scale = max(bmpW / texBmp.width.toFloat(), bmpH / texBmp.height.toFloat())
            val left = (bmpW - texBmp.width * scale) * 0.5f
            val top = (bmpH - texBmp.height * scale) * 0.5f
            textureLocalMatrix.setScale(scale, scale)
            textureLocalMatrix.postTranslate(left, top)
            textureLocalMatrix.postConcat(polyMatrix)
        }
        shader.setLocalMatrix(textureLocalMatrix)
        versoTexturePaint.shader = shader
        versoTexturePaint.alpha = alphaInt
        canvas.drawPath(stripPath, versoTexturePaint)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawAgslMatteStripShading(
        canvas: Canvas,
        bmpW: Float,
        bmpH: Float,
        nx: Float,
        nz: Float,
        params: TurnRenderParams,
    ) {
        val shader = matteStripShader ?: return
        val normalBmp = params.paperNormalBitmap ?: return
        if (cachedNormalBitmap !== normalBmp) {
            cachedNormalBitmap = normalBmp
            val mode = if (params.paperTextureTileRepeat) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP
            cachedNormalShader = BitmapShader(normalBmp, mode, mode)
        }
        val ns = cachedNormalShader ?: return
        if (params.paperTextureTileRepeat) {
            normalLocalMatrix.set(polyMatrix)
        } else {
            val scale = max(bmpW / normalBmp.width.toFloat(), bmpH / normalBmp.height.toFloat())
            val left = (bmpW - normalBmp.width * scale) * 0.5f
            val top = (bmpH - normalBmp.height * scale) * 0.5f
            normalLocalMatrix.setScale(scale, scale)
            normalLocalMatrix.postTranslate(left, top)
            normalLocalMatrix.postConcat(polyMatrix)
        }
        ns.setLocalMatrix(normalLocalMatrix)

        shader.setInputShader("normalMap", ns)
        shader.setFloatUniform("uMacroNormal", nx, 0f, nz)
        shader.setFloatUniform("uNormalStrength", params.paperNormalStrength)
        shadePaint.shader = shader
        canvas.drawPath(stripPath, shadePaint)
    }

    private fun drawFallbackMatteStripShading(
        canvas: Canvas,
        nx: Float,
        nz: Float,
    ) {
        val diff = orenNayarMatteDiffuse(nx, nz)
        val delta = diff - FLAT_OREN_NAYAR_REF
        shadePaint.shader = null
        if (delta < -0.008f) {
            val shadowAlpha = ((-delta) * 0.68f).coerceIn(0f, 0.50f)
            shadePaint.color = Color.argb((shadowAlpha * 255f).roundToInt(), 24, 16, 9)
            canvas.drawPath(stripPath, shadePaint)
        } else if (delta > 0.012f) {
            val liftAlpha = (delta * 0.22f).coerceIn(0f, 0.14f)
            shadePaint.color = Color.argb((liftAlpha * 255f).roundToInt(), 255, 248, 234)
            canvas.drawPath(stripPath, shadePaint)
        }
    }

    private fun orenNayarMatteDiffuse(
        nx: Float,
        nz: Float,
    ): Float {
        val nDotL = (nx * LIGHT_X + nz * LIGHT_Z).coerceIn(0f, 1f)
        val nDotV = nz.coerceIn(0.001f, 1f)
        val lProjX = LIGHT_X - nx * nDotL
        val vProjX = -nx * nDotV
        val cosPhiDiff =
            if (lProjX * vProjX > 0f) {
                1f
            } else {
                0f
            }
        val minDot = min(nDotL, nDotV)
        val maxDot = max(nDotL, nDotV)
        val sinAlpha = sqrt(max(0f, 1f - minDot * minDot))
        val tanBeta = sqrt(max(0f, 1f - maxDot * maxDot)) / max(maxDot, 0.001f)
        return nDotL * (OREN_NAYAR_A + OREN_NAYAR_B * cosPhiDiff * sinAlpha * tanBeta)
    }

    private fun blendPaperBackColor(baseColor: Int): Int {
        val r = (Color.red(baseColor) * 0.93f).toInt().coerceIn(0, 255)
        val g = (Color.green(baseColor) * 0.92f).toInt().coerceIn(0, 255)
        val b = (Color.blue(baseColor) * 0.90f).toInt().coerceIn(0, 255)
        return Color.argb(255, r, g, b)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createMatteStripShader(): RuntimeShader? = acquireShader()

    companion object {
        @Volatile
        private var shaderWarmed = false

        @Volatile
        private var prewarmedShader: Any? = null

        fun prewarmShader() {
            if (shaderWarmed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            shaderWarmed = true
            prewarmedShader = runCatching { RuntimeShader(MATTE_STRIP_AGSL) }.getOrNull()
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun acquireShader(): RuntimeShader? {
            val warmed = prewarmedShader as? RuntimeShader
            if (warmed != null) {
                synchronized(MATTE_STRIP_AGSL) {
                    val taken = prewarmedShader as? RuntimeShader
                    if (taken != null) {
                        prewarmedShader = null
                        return taken
                    }
                }
            }
            return runCatching { RuntimeShader(MATTE_STRIP_AGSL) }.getOrNull()
        }

        const val STRIPS = 76
        const val TIP_THRESHOLD = 0.62f
        const val MAX_ALPHA = 1.98f

        private const val LIGHT_X = 0.597f
        private const val LIGHT_Z = 0.802f
        private const val SIGMA2 = 0.88f * 0.88f
        private const val OREN_NAYAR_A = 1f - 0.5f * (SIGMA2 / (SIGMA2 + 0.33f))
        private const val OREN_NAYAR_B = 0.45f * (SIGMA2 / (SIGMA2 + 0.09f))
        private const val FLAT_OREN_NAYAR_REF = 0.72f

        private const val MATTE_STRIP_AGSL = """
            uniform shader normalMap;
            uniform float3 uMacroNormal;
            uniform float uNormalStrength;

            float orenNayar(float3 N, float3 L, float3 V) {
                float sigma2 = 0.88 * 0.88;
                float A = 1.0 - 0.5 * (sigma2 / (sigma2 + 0.33));
                float B = 0.45 * (sigma2 / (sigma2 + 0.09));
                float NdotL = clamp(dot(N, L), 0.0, 1.0);
                float NdotV = clamp(dot(N, V), 0.001, 1.0);
                float2 lProj = L.xy - N.xy * NdotL;
                float2 vProj = V.xy - N.xy * NdotV;
                float denom = max(length(lProj) * length(vProj), 1e-4);
                float cosPhiDiff = clamp(dot(lProj, vProj) / denom, 0.0, 1.0);
                float minDot = min(NdotL, NdotV);
                float maxDot = max(NdotL, NdotV);
                float sinAlpha = sqrt(max(0.0, 1.0 - minDot * minDot));
                float tanBeta = sqrt(max(0.0, 1.0 - maxDot * maxDot)) / max(maxDot, 0.001);
                return NdotL * (A + B * cosPhiDiff * sinAlpha * tanBeta);
            }

            half4 main(float2 fragCoord) {
                float3 macroN = normalize(uMacroNormal);
                half4 nSample = normalMap.eval(fragCoord);
                float3 tN = float3(nSample.rgb) * 2.0 - 1.0;
                float3 T = normalize(float3(macroN.z, 0.0, -macroN.x));
                float3 B = float3(0.0, 1.0, 0.0);
                float3 N = normalize(macroN + (T * tN.x + B * tN.y) * (uNormalStrength * 0.40));

                // Upper-right directional light shining left across the buckled arch.
                float3 L = normalize(float3(0.58, -0.24, 0.78));
                float3 V = float3(0.0, 0.0, 1.0);
                float diff = orenNayar(N, L, V);
                float refDiff = orenNayar(float3(0.0, 0.0, 1.0), L, V);
                float delta = diff - refDiff;

                if (delta < 0.0) {
                    float a = clamp(-delta * 0.68, 0.0, 0.50);
                    return half4(half3(0.10, 0.068, 0.040) * half(a), half(a));
                } else {
                    float a = clamp(delta * 0.22, 0.0, 0.14);
                    return half4(half3(1.0, 0.97, 0.90) * half(a), half(a));
                }
            }
        """
    }
}
