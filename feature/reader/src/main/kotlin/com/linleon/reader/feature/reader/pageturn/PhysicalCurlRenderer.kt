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
import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Physical Paper Curl renderer (Skia Canvas + API 33+ AGSL matte paper shader).
 *
 * Implements anywhere-height edge peeling along the right margin with dual spine-endpoint
 * inextensibility clamping ([clampCurlToSpine]), perpendicular-bisector fold clipping,
 * reflected paper-textured back-face with bleed-through, normal-mapped Oren-Nayar matte
 * crest shading, and cast shadows. All mutable drawing objects are pre-allocated.
 */
class PhysicalCurlRenderer : PageTurnRenderer {
    private val bitmapPaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backFacePaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 48
        }
    private val versoTexturePaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paperTintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val crestPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val frontClipPath = Path()
    private val backClipPath = Path()
    private val reflectMatrix = Matrix()
    private val inverseReflectMatrix = Matrix()
    private val normalLocalMatrix = Matrix()
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val versoSrcRect = Rect()
    private val versoDstRect = RectF()
    private val matrixValues = FloatArray(9)

    private var cachedTextureBitmap: Bitmap? = null
    private var cachedTextureShader: BitmapShader? = null
    private var cachedNormalBitmap: Bitmap? = null
    private var cachedNormalShader: BitmapShader? = null
    private var flatNormalShader: BitmapShader? = null

    private val matteAgslShader: RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            createMatteCurlShader()
        } else {
            null
        }

    private val underShadowColors = intArrayOf(0x6218110A, 0x2418110A, 0x0018110A)
    private val underShadowStops = floatArrayOf(0f, 0.42f, 1f)
    private val crestFallbackColors = intArrayOf(0x361B1209, 0x141B1209, 0x0AFFF7EA, 0x00FFF7EA)
    private val crestFallbackStops = floatArrayOf(0f, 0.28f, 0.64f, 1f)
    private val frontShadowColors = intArrayOf(0x001A120A, 0x201A120A)
    private val frontShadowStops = floatArrayOf(0f, 1f)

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

        val cy = (params.curlAnchorYNorm * height).coerceIn(height * 0.06f, height * 0.94f)
        val anchorX = width
        val anchorY = cy

        // Determine peeled corner position P in viewport pixels.
        val rawP =
            if (params.isDragging && params.direction == PageTurnDirection.NEXT) {
                params.pointerPx
            } else {
                val targetX = width - p * width * 1.92f
                val liftY = sin(p * PI).toFloat() * height * 0.065f * (if (cy > height * 0.5f) -1f else 1f)
                Offset(targetX, (cy + liftY).coerceIn(0f, height))
            }

        val clampedP = clampCurlToSpine(rawP.x, rawP.y, width, height, cy)
        val px = clampedP.x.coerceAtMost(width - 1.5f)
        val py = clampedP.y

        // Perpendicular bisector between anchor C = (anchorX, anchorY) and peeled corner P = (px, py).
        val vx = anchorX - px
        val vy = anchorY - py
        val dist = hypot(vx, vy)
        if (dist < 1.5f) {
            canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)
            return
        }

        // Unit normal pointing from P toward C (the revealed-next-page side of the fold line).
        val nx = vx / dist
        val ny = vy / dist
        val mx = (anchorX + px) * 0.5f
        val my = (anchorY + py) * 0.5f
        val tx = -ny
        val ty = nx

        // 1. Base layer: underlying next page (revealed behind the curl).
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)

        val bigSpan = hypot(width, height) * 2.2f

        // 2. Uncurled front side of fromPage (half-plane on the spine side: dot(X - M, N) <= 0).
        frontClipPath.rewind()
        frontClipPath.moveTo(mx - tx * bigSpan, my - ty * bigSpan)
        frontClipPath.lineTo(mx + tx * bigSpan, my + ty * bigSpan)
        frontClipPath.lineTo(mx + tx * bigSpan - nx * bigSpan, my + ty * bigSpan - ny * bigSpan)
        frontClipPath.lineTo(mx - tx * bigSpan - nx * bigSpan, my - ty * bigSpan - ny * bigSpan)
        frontClipPath.close()

        canvas.save()
        canvas.clipPath(frontClipPath)
        canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)

        // Subtle warm inner crease shadow on the front sheet approaching the fold line.
        val frontShadowWidth = (dist * 0.14f).coerceIn(12f, width * 0.11f)
        shadowPaint.shader =
            LinearGradient(
                mx - nx * frontShadowWidth,
                my - ny * frontShadowWidth,
                mx,
                my,
                frontShadowColors,
                frontShadowStops,
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(dstRect, shadowPaint)
        canvas.restore()

        // 3. Cast shadow onto the revealed underlying next page.
        val underShadowWidth = (dist * 0.24f).coerceIn(18f, width * 0.22f)
        backClipPath.rewind()
        backClipPath.moveTo(mx - tx * bigSpan, my - ty * bigSpan)
        backClipPath.lineTo(mx + tx * bigSpan, my + ty * bigSpan)
        backClipPath.lineTo(mx + tx * bigSpan + nx * bigSpan, my + ty * bigSpan + ny * bigSpan)
        backClipPath.lineTo(mx - tx * bigSpan + nx * bigSpan, my - ty * bigSpan + ny * bigSpan)
        backClipPath.close()

        canvas.save()
        canvas.clipPath(backClipPath)
        shadowPaint.shader =
            LinearGradient(
                mx,
                my,
                mx + nx * underShadowWidth,
                my + ny * underShadowWidth,
                underShadowColors,
                underShadowStops,
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(dstRect, shadowPaint)
        canvas.restore()

        // 4. Reflected curled back-face (verso) of fromPage with active paper texture locked to sheet.
        val dDot = mx * nx + my * ny
        matrixValues[0] = 1f - 2f * nx * nx
        matrixValues[1] = -2f * nx * ny
        matrixValues[2] = 2f * dDot * nx
        matrixValues[3] = -2f * nx * ny
        matrixValues[4] = 1f - 2f * ny * ny
        matrixValues[5] = 2f * dDot * ny
        matrixValues[6] = 0f
        matrixValues[7] = 0f
        matrixValues[8] = 1f
        reflectMatrix.setValues(matrixValues)

        canvas.save()
        canvas.clipPath(frontClipPath)
        canvas.concat(reflectMatrix)
        canvas.clipRect(dstRect)

        // Warm translucent paper backing.
        paperTintPaint.color = blendPaperBackColor(params.paperBackColor)
        canvas.drawRect(dstRect, paperTintPaint)
        // Active paper texture locked to the moving verso face.
        drawVersoPaperTexture(canvas, width, height, params)
        // Bleed-through mirrored typography of fromPage.
        canvas.drawBitmap(fromPage, srcRect, dstRect, backFacePaint)
        canvas.restore()

        // 5. Matte paper Oren-Nayar crest + normal-mapped fiber shading along the curled flap.
        val crestWidth = (dist * 0.24f).coerceIn(18f, width * 0.20f)
        canvas.save()
        canvas.clipPath(frontClipPath)
        canvas.concat(reflectMatrix)
        canvas.clipRect(dstRect)
        reflectMatrix.invert(inverseReflectMatrix)
        canvas.concat(inverseReflectMatrix)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && matteAgslShader != null) {
            drawAgslMatteCrest(canvas, width, height, mx, my, nx, ny, crestWidth, params)
        } else {
            crestPaint.shader =
                LinearGradient(
                    mx,
                    my,
                    mx - nx * crestWidth,
                    my - ny * crestWidth,
                    crestFallbackColors,
                    crestFallbackStops,
                    Shader.TileMode.CLAMP,
                )
            canvas.drawRect(dstRect, crestPaint)
        }
        canvas.restore()
    }

    private fun drawVersoPaperTexture(
        canvas: Canvas,
        width: Float,
        height: Float,
        params: TurnRenderParams,
    ) {
        val texBmp = params.paperTextureBitmap ?: return
        val alphaInt = (params.paperTextureAlpha * 255f).roundToInt().coerceIn(0, 255)
        if (alphaInt <= 0) return
        versoTexturePaint.alpha = alphaInt

        if (params.paperTextureTileRepeat) {
            if (cachedTextureBitmap !== texBmp) {
                cachedTextureBitmap = texBmp
                cachedTextureShader = BitmapShader(texBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }
            versoTexturePaint.shader = cachedTextureShader
            canvas.drawRect(dstRect, versoTexturePaint)
        } else {
            versoTexturePaint.shader = null
            val scale = max(width / texBmp.width.toFloat(), height / texBmp.height.toFloat())
            val dstW = texBmp.width * scale
            val dstH = texBmp.height * scale
            val left = (width - dstW) * 0.5f
            val top = (height - dstH) * 0.5f
            versoSrcRect.set(0, 0, texBmp.width, texBmp.height)
            versoDstRect.set(left, top, left + dstW, top + dstH)
            canvas.drawBitmap(texBmp, versoSrcRect, versoDstRect, versoTexturePaint)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawAgslMatteCrest(
        canvas: Canvas,
        width: Float,
        height: Float,
        mx: Float,
        my: Float,
        nx: Float,
        ny: Float,
        crestWidth: Float,
        params: TurnRenderParams,
    ) {
        val shader = matteAgslShader ?: return
        val normalBmp = params.paperNormalBitmap
        val hasNormal = normalBmp != null && params.paperNormalStrength > 0.001f

        val activeNormalShader =
            if (normalBmp != null && hasNormal) {
                if (cachedNormalBitmap !== normalBmp) {
                    cachedNormalBitmap = normalBmp
                    val mode = if (params.paperTextureTileRepeat) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP
                    cachedNormalShader = BitmapShader(normalBmp, mode, mode)
                }
                val ns = cachedNormalShader ?: return
                if (params.paperTextureTileRepeat) {
                    normalLocalMatrix.set(reflectMatrix)
                } else {
                    val scale = max(width / normalBmp.width.toFloat(), height / normalBmp.height.toFloat())
                    val dstW = normalBmp.width * scale
                    val dstH = normalBmp.height * scale
                    val left = (width - dstW) * 0.5f
                    val top = (height - dstH) * 0.5f
                    normalLocalMatrix.setScale(scale, scale)
                    normalLocalMatrix.postTranslate(left, top)
                    normalLocalMatrix.postConcat(reflectMatrix)
                }
                ns.setLocalMatrix(normalLocalMatrix)
                ns
            } else {
                ensureFlatNormalShader()
            }

        shader.setInputShader("normalMap", activeNormalShader)
        shader.setFloatUniform("uFoldOrigin", mx, my)
        shader.setFloatUniform("uFoldNormal", nx, ny)
        shader.setFloatUniform("uCrestWidth", crestWidth)
        shader.setFloatUniform("uNormalStrength", if (hasNormal) params.paperNormalStrength else 0f)
        shader.setFloatUniform("uHasNormal", if (hasNormal) 1f else 0f)
        crestPaint.shader = shader
        canvas.drawRect(dstRect, crestPaint)
    }

    private fun ensureFlatNormalShader(): BitmapShader {
        flatNormalShader?.let { return it }
        val bmp = Bitmap.createBitmap(intArrayOf(0xFF8080FF.toInt()), 1, 1, Bitmap.Config.ARGB_8888)
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
            flatNormalShader = it
        }
    }

    private fun blendPaperBackColor(baseColor: Int): Int {
        val r = (Color.red(baseColor) * 0.94f).toInt().coerceIn(0, 255)
        val g = (Color.green(baseColor) * 0.93f).toInt().coerceIn(0, 255)
        val b = (Color.blue(baseColor) * 0.91f).toInt().coerceIn(0, 255)
        return Color.argb(246, r, g, b)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createMatteCurlShader(): RuntimeShader? = runCatching { RuntimeShader(MATTE_CURL_AGSL) }.getOrNull()

    companion object {
        private const val MATTE_CURL_AGSL = """
            uniform shader normalMap;
            uniform float2 uFoldOrigin;
            uniform float2 uFoldNormal;
            uniform float uCrestWidth;
            uniform float uNormalStrength;
            uniform float uHasNormal;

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
                float d = dot(fragCoord - uFoldOrigin, -uFoldNormal);
                float u = clamp(d / max(uCrestWidth, 1.0), 0.0, 1.0);
                float smoothU = u * u * (3.0 - 2.0 * u);
                float angle = mix(0.20 * 3.14159265, 0.50 * 3.14159265, smoothU);
                float3 macroN = normalize(float3(
                    cos(angle) * uFoldNormal.x,
                    cos(angle) * uFoldNormal.y,
                    sin(angle)
                ));

                float3 N = macroN;
                if (uHasNormal > 0.5) {
                    half4 nSample = normalMap.eval(fragCoord);
                    float3 tN = float3(nSample.rgb) * 2.0 - 1.0;
                    float3 T = float3(-uFoldNormal.y, uFoldNormal.x, 0.0);
                    float3 B = float3(uFoldNormal.x, uFoldNormal.y, 0.0);
                    N = normalize(macroN + (T * tN.x + B * tN.y) * (uNormalStrength * 0.42));
                }

                float3 L = normalize(float3(-0.34, -0.26, 0.90));
                float3 V = float3(0.0, 0.0, 1.0);
                float diff = orenNayar(N, L, V);
                float refDiff = orenNayar(float3(0.0, 0.0, 1.0), L, V);
                float troughAO = (1.0 - smoothstep(0.0, 0.55, u)) * 0.24;
                float delta = diff - refDiff - troughAO;

                if (delta < 0.0) {
                    float a = clamp(-delta * 0.62, 0.0, 0.46);
                    return half4(half3(0.11, 0.075, 0.045) * half(a), half(a));
                } else {
                    float a = clamp(delta * 0.16, 0.0, 0.10);
                    return half4(half3(1.0, 0.97, 0.91) * half(a), half(a));
                }
            }
        """
    }
}
