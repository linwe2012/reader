package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Fixed upper-left screen-space directional light vector (normalized). */
internal const val CURL_LIGHT_RAW_X = -0.30f
internal const val CURL_LIGHT_RAW_Y = -0.55f
internal const val CURL_LIGHT_RAW_Z = 0.78f
internal val CURL_LIGHT_LEN =
    sqrt(CURL_LIGHT_RAW_X * CURL_LIGHT_RAW_X + CURL_LIGHT_RAW_Y * CURL_LIGHT_RAW_Y + CURL_LIGHT_RAW_Z * CURL_LIGHT_RAW_Z)
internal val CURL_LIGHT_X = CURL_LIGHT_RAW_X / CURL_LIGHT_LEN
internal val CURL_LIGHT_Y = CURL_LIGHT_RAW_Y / CURL_LIGHT_LEN
internal val CURL_LIGHT_Z = CURL_LIGHT_RAW_Z / CURL_LIGHT_LEN

/** Maximum neutral crest darkening/brightening opacities in light and night modes. */
internal const val CURL_MAX_DARKEN_LIGHT = 0.10f
internal const val CURL_MAX_BRIGHTEN_LIGHT = 0.05f
internal const val CURL_MAX_DARKEN_DARK = 0.06f
internal const val CURL_MAX_BRIGHTEN_DARK = 0.03f

/** Crest bend half-angle scale (radians). */
internal const val CURL_MAX_THETA_RAD = 1.15f

/** Back-face mirrored ink opacity (alpha 0..255). */
internal const val CURL_BACK_FACE_ALPHA_LIGHT = 16 // ~6.3%
internal const val CURL_BACK_FACE_ALPHA_DARK = 9 // ~3.5%

/** Standard smoothstep matching GLSL/AGSL behavior. */
internal fun curlSmoothstep(
    edge0: Float,
    edge1: Float,
    x: Float,
): Float {
    val denom = edge1 - edge0
    if (denom <= 1e-6f) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / denom).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Endpoint fade envelope: zero at p=0 and p=1, plateau across the middle of the turn. */
internal fun curlEndpointFade(p: Float): Float {
    val clamped = p.coerceIn(0f, 1f)
    return curlSmoothstep(0f, 0.08f, clamped) * (1f - curlSmoothstep(0.92f, 1f, clamped))
}

/** Pure Oren-Nayar matte diffuse matching the AGSL shader. */
internal fun orenNayarMatte(
    nx: Float,
    ny: Float,
    nz: Float,
    lx: Float,
    ly: Float,
    lz: Float,
    vx: Float,
    vy: Float,
    vz: Float,
): Float {
    val sigma2 = 0.88f * 0.88f
    val a = 1f - 0.5f * (sigma2 / (sigma2 + 0.33f))
    val b = 0.45f * (sigma2 / (sigma2 + 0.09f))
    val nDotL = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f)
    val nDotV = (nx * vx + ny * vy + nz * vz).coerceIn(0.001f, 1f)
    val lProjX = lx - nx * nDotL
    val lProjY = ly - ny * nDotL
    val vProjX = vx - nx * nDotV
    val vProjY = vy - ny * nDotV
    val denom = max(hypot(lProjX, lProjY) * hypot(vProjX, vProjY), 1e-4f)
    val cosPhiDiff = ((lProjX * vProjX + lProjY * vProjY) / denom).coerceIn(0f, 1f)
    val minDot = min(nDotL, nDotV)
    val maxDot = max(nDotL, nDotV)
    val sinAlpha = sqrt(max(0f, 1f - minDot * minDot))
    val tanBeta = sqrt(max(0f, 1f - maxDot * maxDot)) / max(maxDot, 0.001f)
    return nDotL * (a + b * cosPhiDiff * sinAlpha * tanBeta)
}

/** Pure macro bend normal in viewport space for unit crease normal (nx, ny) and u in [0, 1]. */
internal fun computeCurlCrestNormal(
    nx: Float,
    ny: Float,
    u: Float,
): Triple<Float, Float, Float> {
    val clampedU = u.coerceIn(0f, 1f)
    val theta = CURL_MAX_THETA_RAD * (1f - curlSmoothstep(0f, 1f, clampedU))
    val sinT = sin(theta)
    val cosT = cos(theta)
    return Triple(-nx * sinT, -ny * sinT, cosT)
}

/**
 * Signed crest overlay alpha in `[-maxDarken, +maxBrighten]` where negative darkens and
 * positive brightens. Guaranteed strictly `0f` for `u >= 1f`, `p == 0f`, or `p == 1f`.
 */
internal fun computeCurlCrestOverlayAlpha(
    nx: Float,
    ny: Float,
    u: Float,
    p: Float,
    isDark: Boolean,
): Float {
    val clampedU = u.coerceIn(0f, 1f)
    val edge = 1f - curlSmoothstep(0.75f, 1f, clampedU)
    val weight = edge * curlEndpointFade(p)
    if (weight <= 0f) return 0f
    val (bnx, bny, bnz) = computeCurlCrestNormal(nx, ny, clampedU)
    val diff = orenNayarMatte(bnx, bny, bnz, CURL_LIGHT_X, CURL_LIGHT_Y, CURL_LIGHT_Z, 0f, 0f, 1f)
    val refDiff = orenNayarMatte(0f, 0f, 1f, CURL_LIGHT_X, CURL_LIGHT_Y, CURL_LIGHT_Z, 0f, 0f, 1f)
    val signedDelta = (diff - refDiff) * weight
    val maxDark = if (isDark) CURL_MAX_DARKEN_DARK else CURL_MAX_DARKEN_LIGHT
    val maxBright = if (isDark) CURL_MAX_BRIGHTEN_DARK else CURL_MAX_BRIGHTEN_LIGHT
    return if (signedDelta < 0f) {
        (signedDelta * 0.55f).coerceIn(-maxDark, 0f)
    } else {
        (signedDelta * 0.55f).coerceIn(0f, maxBright)
    }
}

/**
 * Planar-approximation cast shadow offset in pixels for a lifted sheet at height [heightPx]
 * above the receiving page under the fixed upper-left light [CURL_LIGHT_X], [CURL_LIGHT_Y], [CURL_LIGHT_Z].
 */
internal fun computeCurlShadowOffsetPx(heightPx: Float): Offset {
    val denom = max(CURL_LIGHT_Z, 0.1f)
    return Offset(
        x = -heightPx * CURL_LIGHT_X / denom,
        y = -heightPx * CURL_LIGHT_Y / denom,
    )
}

/** Computed shadow dimensions and peak opacities for one frame of Physical Curl. */
internal data class CurlShadowParams(
    val contactWidthPx: Float,
    val broadWidthPx: Float,
    val contactAlpha: Float,
    val broadAlpha: Float,
    val frontFlapAlpha: Float,
    val frontFlapBlurPx: Float,
    val offsetPx: Offset,
    val endpointFade: Float,
)

/** Computes tapered contact, broad receiving-page, and under-flap front-page shadow parameters for [p]. */
internal fun computeCurlShadowParams(
    p: Float,
    density: Float,
    isDark: Boolean,
    distanceFactor: Float = 1f,
): CurlShadowParams {
    val safeDensity = density.coerceAtLeast(1f)
    val clampedP = p.coerceIn(0f, 1f)
    val clampedDistFactor = distanceFactor.coerceIn(0f, 1f)
    val lift = sin(clampedP * PI).toFloat().coerceIn(0f, 1f)
    val endpointFade = curlEndpointFade(clampedP)
    val heightPx = 14f * safeDensity * lift * clampedDistFactor
    val offsetPx = computeCurlShadowOffsetPx(heightPx)

    val contactWidthPx = (2.0f + 3.0f * lift) * safeDensity
    val broadWidthPx = (10f + 26f * lift) * safeDensity
    val frontFlapBlurPx = (6f + 12f * lift) * safeDensity

    val contactPeak = if (isDark) 0.22f else 0.34f
    val broadPeak = if (isDark) (0.14f + 0.08f * lift) else (0.22f + 0.14f * lift)
    val frontFlapPeak = if (isDark) (0.16f + 0.08f * lift) else (0.24f + 0.12f * lift)

    return CurlShadowParams(
        contactWidthPx = contactWidthPx,
        broadWidthPx = broadWidthPx,
        contactAlpha = (contactPeak * endpointFade).coerceIn(0f, 1f),
        broadAlpha = (broadPeak.coerceAtLeast(0f) * endpointFade).coerceIn(0f, 1f),
        frontFlapAlpha = (frontFlapPeak * endpointFade).coerceIn(0f, 1f),
        frontFlapBlurPx = frontFlapBlurPx,
        offsetPx = offsetPx,
        endpointFade = endpointFade,
    )
}

/** Pure fold-line geometry and clipped flap area computed for a single Physical Curl frame. */
internal data class PhysicalCurlGeometry(
    val anchorX: Float,
    val anchorY: Float,
    val peeledX: Float,
    val peeledY: Float,
    val midX: Float,
    val midY: Float,
    val normalX: Float,
    val normalY: Float,
    val dist: Float,
    val clippedFlapAreaPx: Float,
)

/**
 * Computes the peeled corner position, bisector fold line, and exact viewport-clipped flap area
 * for [PhysicalCurlRenderer]. Both normal release and fallback paths converge to `x = -width`,
 * `y = cy` at `p = 1`, where `clippedFlapAreaPx` reaches `0f`.
 */
internal fun computePhysicalCurlGeometry(
    width: Float,
    height: Float,
    params: TurnRenderParams,
): PhysicalCurlGeometry {
    val p = params.progress.coerceIn(0f, 1f)
    val cy = (params.curlAnchorYNorm * height).coerceIn(height * 0.06f, height * 0.94f)
    val anchorX = width
    val anchorY = cy
    val rawP =
        if (params.isDragging) {
            params.pointerPx
        } else if (params.direction == PageTurnDirection.NEXT && params.animMode == PageTurnAnimMode.SPRING_BACK) {
            val t = params.releaseT.coerceIn(0f, 1f)
            val yT = (1f - (1f - t) * (1f - t)).coerceIn(0f, 1f)
            val startX = params.releaseStartPx.x
            val startY = params.releaseStartPx.y
            Offset(
                x = startX + (anchorX - startX) * t,
                y = startY + (anchorY - startY) * yT,
            )
        } else if (params.direction == PageTurnDirection.NEXT && params.animMode == PageTurnAnimMode.FORWARD) {
            val t = params.releaseT.coerceIn(0f, 1f)
            val yT = (1f - (1f - t) * (1f - t)).coerceIn(0f, 1f)
            val startX = params.releaseStartPx.x
            val startY = params.releaseStartPx.y
            val endX = -width
            val verticalFoldFrac = (kotlin.math.abs(startY - anchorY) / max(1f, height * 0.45f)).coerceIn(0f, 1f)
            val liftY =
                sin(t * PI).toFloat() * height * 0.055f *
                    (if (cy > height * 0.5f) -1f else 1f) * (1f - verticalFoldFrac)
            Offset(
                x = startX + (endX - startX) * t,
                y = (startY + (anchorY - startY) * yT + liftY).coerceIn(0f, height),
            )
        } else if (params.direction == PageTurnDirection.PREVIOUS && params.animMode == PageTurnAnimMode.FORWARD) {
            // Reversible backward turn: fromPage = previous page, toPage = current page.
            // Committing PREVIOUS moves peeled point smoothly from releaseStartPx to (anchorX, anchorY).
            val t = params.releaseT.coerceIn(0f, 1f)
            val yT = (1f - (1f - t) * (1f - t)).coerceIn(0f, 1f)
            val startX = params.releaseStartPx.x
            val startY = params.releaseStartPx.y
            val verticalFoldFrac = (kotlin.math.abs(startY - anchorY) / max(1f, height * 0.45f)).coerceIn(0f, 1f)
            val liftY =
                sin(t * PI).toFloat() * height * 0.055f *
                    (if (cy > height * 0.5f) -1f else 1f) * (1f - verticalFoldFrac)
            Offset(
                x = startX + (anchorX - startX) * t,
                y = (startY + (anchorY - startY) * yT + liftY).coerceIn(0f, height),
            )
        } else if (params.direction == PageTurnDirection.PREVIOUS && params.animMode == PageTurnAnimMode.SPRING_BACK) {
            // Cancelling PREVIOUS returns peeled point smoothly from releaseStartPx to (-width, anchorY).
            val t = params.releaseT.coerceIn(0f, 1f)
            val yT = (1f - (1f - t) * (1f - t)).coerceIn(0f, 1f)
            val startX = params.releaseStartPx.x
            val startY = params.releaseStartPx.y
            val endX = -width
            Offset(
                x = startX + (endX - startX) * t,
                y = (startY + (anchorY - startY) * yT).coerceIn(0f, height),
            )
        } else {
            // Fallback path: converge to exactly x = -width and y = cy at p = 1.
            val targetX = width - p * width * 2.0f
            val liftY = sin(p * PI).toFloat() * height * 0.065f * (if (cy > height * 0.5f) -1f else 1f)
            Offset(targetX, (cy + liftY).coerceIn(0f, height))
        }

    val clampedP = clampCurlToSpine(rawP.x, rawP.y, width, height, cy)
    val px = clampedP.x.coerceAtMost(width)
    val py = clampedP.y
    val vx = anchorX - px
    val vy = anchorY - py
    val dist = hypot(vx, vy)
    val nx = if (dist > 1e-5f) vx / dist else 1f
    val ny = if (dist > 1e-5f) vy / dist else 0f
    val mx = (anchorX + px) * 0.5f
    val my = (anchorY + py) * 0.5f
    val flapArea = computeClippedFlapAreaPx(width, height, mx, my, nx, ny)
    return PhysicalCurlGeometry(
        anchorX = anchorX,
        anchorY = anchorY,
        peeledX = px,
        peeledY = py,
        midX = mx,
        midY = my,
        normalX = nx,
        normalY = ny,
        dist = dist,
        clippedFlapAreaPx = flapArea,
    )
}

/**
 * Exact area (in square pixels) of the viewport `[0, width] x [0, height]` lying on the
 * spine/flap side `dot(X - M, n) <= 0` of the fold bisector, via Sutherland-Hodgman clipping.
 */
internal fun computeClippedFlapAreaPx(
    width: Float,
    height: Float,
    mx: Float,
    my: Float,
    nx: Float,
    ny: Float,
): Float {
    if (width <= 0f || height <= 0f) return 0f
    val poly = arrayListOf(Offset(0f, 0f), Offset(width, 0f), Offset(width, height), Offset(0f, height))
    val out = ArrayList<Offset>(6)
    val count = poly.size
    for (i in 0 until count) {
        val a = poly[i]
        val b = poly[(i + 1) % count]
        val da = (a.x - mx) * nx + (a.y - my) * ny
        val db = (b.x - mx) * nx + (b.y - my) * ny
        val aInside = da <= 1e-4f
        val bInside = db <= 1e-4f
        if (aInside) out.add(a)
        if (aInside != bInside) {
            val denom = da - db
            if (kotlin.math.abs(denom) > 1e-6f) {
                val t = (da / denom).coerceIn(0f, 1f)
                out.add(Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
            }
        }
    }
    if (out.size < 3) return 0f
    var area2 = 0f
    for (i in out.indices) {
        val a = out[i]
        val b = out[(i + 1) % out.size]
        area2 += a.x * b.y - b.x * a.y
    }
    return kotlin.math.abs(area2) * 0.5f
}

/**
 * Physical Paper Curl renderer (Skia Canvas + API 33+ AGSL matte paper shader).
 *
 * Implements anywhere-height edge peeling along the right margin with dual spine-endpoint
 * inextensibility clamping ([clampCurlToSpine]), perpendicular-bisector fold clipping,
 * reflected paper-textured back-face with restrained bleed-through, fixed upper-left
 * viewport-space matte crest shading, and offset tapered cast shadows.
 * All mutable drawing objects and fallback gradients are pre-allocated and reused per frame.
 */
class PhysicalCurlRenderer : PageTurnRenderer {
    private val bitmapPaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backFacePaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = CURL_BACK_FACE_ALPHA_LIGHT
        }
    private val versoTexturePaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paperTintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frontFlapShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val crestPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cachedFrontBlurKey: Int = -1
    private var cachedFrontBlurFilter: BlurMaskFilter? = null

    private val frontClipPath = Path()
    private val backClipPath = Path()
    private val reflectMatrix = Matrix()
    private val inverseReflectMatrix = Matrix()
    private val normalLocalMatrix = Matrix()
    private val gradientMatrix = Matrix()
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

    // Pre-allocated unit-space gradients positioned via gradientMatrix (zero per-frame allocations).
    private val contactShadowGradient =
        LinearGradient(
            0f,
            0f,
            1f,
            0f,
            intArrayOf(0xFF000000.toInt(), 0x73000000, 0x00000000),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
    private val broadShadowGradient =
        LinearGradient(
            0f,
            0f,
            1f,
            0f,
            intArrayOf(0xFF000000.toInt(), 0x80000000.toInt(), 0x26000000, 0x00000000),
            floatArrayOf(0f, 0.30f, 0.68f, 1f),
            Shader.TileMode.CLAMP,
        )
    private val crestFallbackGradientLight =
        LinearGradient(
            0f,
            0f,
            1f,
            0f,
            intArrayOf(0x1A000000, 0x0A000000, 0x0AFFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.32f, 0.72f, 1f),
            Shader.TileMode.CLAMP,
        )
    private val crestFallbackGradientDark =
        LinearGradient(
            0f,
            0f,
            1f,
            0f,
            intArrayOf(0x10000000, 0x06000000, 0x06FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.32f, 0.72f, 1f),
            Shader.TileMode.CLAMP,
        )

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
        val isReleaseAnimating = !params.isDragging && params.animMode != PageTurnAnimMode.IDLE
        if (p <= 0.0001f && !isReleaseAnimating) {
            canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)
            return
        }
        if (p >= 0.9995f && (!isReleaseAnimating || params.releaseT >= 0.9995f)) {
            canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)
            return
        }

        val geom = computePhysicalCurlGeometry(width, height, params)
        val dist = geom.dist
        if (dist < 0.75f) {
            canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)
            return
        }
        if (geom.clippedFlapAreaPx <= 0.5f) {
            canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)
            return
        }

        // Unit normal n pointing from P toward C (the revealed receiving-page side of the fold line).
        val nx = geom.normalX
        val ny = geom.normalY
        val mx = geom.midX
        val my = geom.midY
        val tx = -ny
        val ty = nx

        // 1. Base layer: receiving page (revealed behind the curl).
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)

        val bigSpan = hypot(width, height) * 2.2f

        // Half-plane on the spine/flap side: dot(X - M, n) <= 0.
        frontClipPath.rewind()
        frontClipPath.moveTo(mx - tx * bigSpan, my - ty * bigSpan)
        frontClipPath.lineTo(mx + tx * bigSpan, my + ty * bigSpan)
        frontClipPath.lineTo(mx + tx * bigSpan - nx * bigSpan, my + ty * bigSpan - ny * bigSpan)
        frontClipPath.lineTo(mx - tx * bigSpan - nx * bigSpan, my - ty * bigSpan - ny * bigSpan)
        frontClipPath.close()

        // Half-plane on the revealed receiving-page side: dot(X - M, n) >= 0.
        backClipPath.rewind()
        backClipPath.moveTo(mx - tx * bigSpan, my - ty * bigSpan)
        backClipPath.lineTo(mx + tx * bigSpan, my + ty * bigSpan)
        backClipPath.lineTo(mx + tx * bigSpan + nx * bigSpan, my + ty * bigSpan + ny * bigSpan)
        backClipPath.lineTo(mx - tx * bigSpan + nx * bigSpan, my - ty * bigSpan + ny * bigSpan)
        backClipPath.close()

        // Reflection matrix across the perpendicular bisector: R(X) = X - 2 * dot(X - M, n) * n.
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

        // 2. Clipped front side of fromPage (unmodified sharp ink, no full-page darkening).
        canvas.save()
        canvas.clipPath(frontClipPath)
        canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)
        canvas.restore()

        val shadowParams = computeCurlShadowParams(p, params.density, params.isDark)
        if (shadowParams.endpointFade > 0.001f) {
            // 3a. Drop shadow cast by the lifted curled flap onto the first page (fromPage, d <= 0).
            if (shadowParams.frontFlapAlpha > 0.002f) {
                val blurPx = shadowParams.frontFlapBlurPx.coerceAtLeast(1f)
                val blurKey = (blurPx * 2f).roundToInt()
                if (blurKey != cachedFrontBlurKey) {
                    cachedFrontBlurKey = blurKey
                    cachedFrontBlurFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                }
                frontFlapShadowPaint.maskFilter = cachedFrontBlurFilter
                frontFlapShadowPaint.alpha = (shadowParams.frontFlapAlpha * 255f).roundToInt().coerceIn(0, 255)

                canvas.save()
                canvas.clipRect(dstRect)
                canvas.clipPath(frontClipPath)
                canvas.translate(shadowParams.offsetPx.x, shadowParams.offsetPx.y)
                canvas.concat(reflectMatrix)
                canvas.drawRect(dstRect, frontFlapShadowPaint)
                canvas.restore()
            }

            // 3b. Cast shadows onto the revealed second page (toPage, d >= 0) behind the curl.
            canvas.save()
            canvas.clipRect(dstRect)
            canvas.clipPath(backClipPath)

            // Two-band tapered displaced shadow under the fixed upper-left light (mid-lift + full-lift).
            if (shadowParams.broadAlpha > 0.002f) {
                // Full-lift soft outer penumbra (distanceFactor = 1.0).
                val oxOuter = mx + shadowParams.offsetPx.x
                val oyOuter = my + shadowParams.offsetPx.y
                setUnitGradientMatrix(oxOuter, oyOuter, nx, ny, shadowParams.broadWidthPx)
                broadShadowGradient.setLocalMatrix(gradientMatrix)
                shadowPaint.shader = broadShadowGradient
                shadowPaint.alpha = (shadowParams.broadAlpha * 0.72f * 255f).roundToInt().coerceIn(0, 255)
                canvas.drawRect(dstRect, shadowPaint)

                // Mid-lift tighter band bridging contact to lifted sheet (distanceFactor = 0.45).
                val oxMid = mx + shadowParams.offsetPx.x * 0.45f
                val oyMid = my + shadowParams.offsetPx.y * 0.45f
                setUnitGradientMatrix(oxMid, oyMid, nx, ny, shadowParams.broadWidthPx * 0.55f)
                broadShadowGradient.setLocalMatrix(gradientMatrix)
                shadowPaint.shader = broadShadowGradient
                shadowPaint.alpha = (shadowParams.broadAlpha * 0.50f * 255f).roundToInt().coerceIn(0, 255)
                canvas.drawRect(dstRect, shadowPaint)
            }

            // Crisp contact shadow right along the crease.
            if (shadowParams.contactAlpha > 0.002f) {
                setUnitGradientMatrix(mx, my, nx, ny, shadowParams.contactWidthPx)
                contactShadowGradient.setLocalMatrix(gradientMatrix)
                shadowPaint.shader = contactShadowGradient
                shadowPaint.alpha = (shadowParams.contactAlpha * 255f).roundToInt().coerceIn(0, 255)
                canvas.drawRect(dstRect, shadowPaint)
            }

            canvas.restore()
        }

        // 4. Reflected curled back-face (verso) of fromPage with active paper texture locked to sheet.
        canvas.save()
        canvas.clipPath(frontClipPath)
        canvas.concat(reflectMatrix)
        canvas.clipRect(dstRect)

        paperTintPaint.color = blendPaperBackColor(params.paperBackColor)
        canvas.drawRect(dstRect, paperTintPaint)
        drawVersoPaperTexture(canvas, width, height, params)
        if (params.showBackFaceText) {
            backFacePaint.alpha = if (params.isDark) CURL_BACK_FACE_ALPHA_DARK else CURL_BACK_FACE_ALPHA_LIGHT
            canvas.drawBitmap(fromPage, srcRect, dstRect, backFacePaint)
        }
        canvas.restore()

        // 5. Crest shading evaluated in viewport coordinates, clipped to the reflected flap.
        val crestWidth = max((dist * 0.24f).coerceIn(2f, width * 0.20f), 1f)
        val endpointFade = shadowParams.endpointFade
        if (endpointFade > 0.001f) {
            canvas.save()
            canvas.clipPath(frontClipPath)
            canvas.concat(reflectMatrix)
            canvas.clipRect(dstRect)
            // Restore viewport coordinates while keeping the reflected flap clip intact.
            reflectMatrix.invert(inverseReflectMatrix)
            canvas.concat(inverseReflectMatrix)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && matteAgslShader != null) {
                drawAgslMatteCrest(canvas, width, height, mx, my, nx, ny, crestWidth, endpointFade, params)
            } else {
                val fallback = if (params.isDark) crestFallbackGradientDark else crestFallbackGradientLight
                setUnitGradientMatrix(mx, my, -nx, -ny, crestWidth)
                fallback.setLocalMatrix(gradientMatrix)
                crestPaint.shader = fallback
                crestPaint.alpha = (endpointFade * 255f).roundToInt().coerceIn(0, 255)
                canvas.drawRect(dstRect, crestPaint)
            }
            canvas.restore()
        }
    }

    /** Maps canonical gradient `[0, 1]` along `(ox, oy) -> (ox + dirX * span, oy + dirY * span)`. */
    private fun setUnitGradientMatrix(
        ox: Float,
        oy: Float,
        dirX: Float,
        dirY: Float,
        span: Float,
    ) {
        val safeSpan = max(span, 1f)
        matrixValues[0] = dirX * safeSpan
        matrixValues[1] = -dirY * safeSpan
        matrixValues[2] = ox
        matrixValues[3] = dirY * safeSpan
        matrixValues[4] = dirX * safeSpan
        matrixValues[5] = oy
        matrixValues[6] = 0f
        matrixValues[7] = 0f
        matrixValues[8] = 1f
        gradientMatrix.setValues(matrixValues)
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
        endpointFade: Float,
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

        // Use setInputBuffer for numerical tangent-space normal maps on API 33+.
        shader.setInputBuffer("normalMap", activeNormalShader)
        shader.setFloatUniform("uFoldOrigin", mx, my)
        shader.setFloatUniform("uFoldNormal", nx, ny)
        shader.setFloatUniform("uCrestWidth", crestWidth)
        shader.setFloatUniform("uNormalStrength", if (hasNormal) params.paperNormalStrength else 0f)
        shader.setFloatUniform("uHasNormal", if (hasNormal) 1f else 0f)
        shader.setFloatUniform("uEndpointFade", endpointFade)
        shader.setFloatUniform("uMaxDarken", if (params.isDark) CURL_MAX_DARKEN_DARK else CURL_MAX_DARKEN_LIGHT)
        shader.setFloatUniform("uMaxBrighten", if (params.isDark) CURL_MAX_BRIGHTEN_DARK else CURL_MAX_BRIGHTEN_LIGHT)
        crestPaint.alpha = 255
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
        val r = (Color.red(baseColor) * 0.96f).toInt().coerceIn(0, 255)
        val g = (Color.green(baseColor) * 0.955f).toInt().coerceIn(0, 255)
        val b = (Color.blue(baseColor) * 0.945f).toInt().coerceIn(0, 255)
        return Color.argb(255, r, g, b)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createMatteCurlShader(): RuntimeShader? = acquireShader()

    companion object {
        @Volatile
        private var shaderWarmed = false

        @Volatile
        private var prewarmedShader: Any? = null

        fun prewarmShader() {
            if (shaderWarmed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            shaderWarmed = true
            prewarmedShader = runCatching { RuntimeShader(MATTE_CURL_AGSL) }.getOrNull()
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun acquireShader(): RuntimeShader? {
            val warmed = prewarmedShader as? RuntimeShader
            if (warmed != null) {
                synchronized(MATTE_CURL_AGSL) {
                    val taken = prewarmedShader as? RuntimeShader
                    if (taken != null) {
                        prewarmedShader = null
                        return taken
                    }
                }
            }
            return runCatching { RuntimeShader(MATTE_CURL_AGSL) }.getOrNull()
        }

        private const val MATTE_CURL_AGSL = """
            uniform shader normalMap;
            uniform float2 uFoldOrigin;
            uniform float2 uFoldNormal;
            uniform float uCrestWidth;
            uniform float uNormalStrength;
            uniform float uHasNormal;
            uniform float uEndpointFade;
            uniform float uMaxDarken;
            uniform float uMaxBrighten;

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
                float d = dot(fragCoord - uFoldOrigin, uFoldNormal);
                float W = max(uCrestWidth, 1.0);
                float u = clamp(-d / W, 0.0, 1.0);
                float edge = 1.0 - smoothstep(0.75, 1.0, u);
                float weight = edge * uEndpointFade;
                if (weight <= 0.0) {
                    return half4(0.0);
                }

                float s = u * u * (3.0 - 2.0 * u);
                float theta = 1.15 * (1.0 - s);
                float3 macroN = float3(
                    -uFoldNormal.x * sin(theta),
                    -uFoldNormal.y * sin(theta),
                    cos(theta)
                );

                float3 N = macroN;
                if (uHasNormal > 0.5) {
                    half4 nSample = normalMap.eval(fragCoord);
                    float2 slope = float2(nSample.rg) * 2.0 - 1.0;
                    float3 T = float3(-uFoldNormal.y, uFoldNormal.x, 0.0);
                    float3 B = float3(uFoldNormal.x, uFoldNormal.y, 0.0);
                    float perturb = clamp(uNormalStrength, 0.0, 1.0) * 0.05;
                    N = normalize(macroN + (T * slope.x + B * slope.y) * perturb);
                }

                // Fixed upper-left screen-space directional light (never swapped on backward turn).
                float3 L = normalize(float3(-0.30, -0.55, 0.78));
                float3 V = float3(0.0, 0.0, 1.0);
                float delta = (orenNayar(N, L, V) - orenNayar(float3(0.0, 0.0, 1.0), L, V)) * weight;

                if (delta < 0.0) {
                    float a = clamp(-delta * 0.55, 0.0, uMaxDarken);
                    return half4(0.0, 0.0, 0.0, half(a));
                } else if (delta > 0.0) {
                    float a = clamp(delta * 0.55, 0.0, uMaxBrighten);
                    return half4(half3(a), half(a));
                }
                return half4(0.0);
            }
        """
    }
}
