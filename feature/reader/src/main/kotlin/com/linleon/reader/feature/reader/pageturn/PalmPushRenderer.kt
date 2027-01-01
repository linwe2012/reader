package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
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
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure 2D row weight for Palm Push localized buckling.
 *
 * Returns a coupling factor in `[ROW_MIN_WEIGHT, 1.0]` peaking at `v == contactV` with a broad
 * palm-sized Gaussian profile (`sigmaV = PALM_SIGMA_V`) so pressing near the top, middle, or
 * bottom of the page creates a distinct localized bulge while keeping the sheet continuous.
 */
internal fun computePalmPushRowWeight(
    v: Float,
    contactV: Float,
    sigmaV: Float = PalmPushRenderer.PALM_SIGMA_V,
): Float {
    val dv = (v - contactV) / sigmaV
    val gaussian = exp(-0.5f * dv * dv)
    return PalmPushRenderer.ROW_MIN_WEIGHT + (1f - PalmPushRenderer.ROW_MIN_WEIGHT) * gaussian
}

/**
 * Smoothly compress the outer fifths into the interior of the sheet. The quadratic joins the
 * identity with unit slope, preserving ordinary contact positions and separating edge touches.
 */
internal fun palmPushContactU(rawX: Float): Float {
    if (!rawX.isFinite()) return PalmPushRenderer.DEFAULT_CONTACT_U
    val x = rawX.coerceIn(0f, 1f)
    val edge = 0.20f
    return when {
        x < edge -> edge * 0.5f + x * x / (2f * edge)
        x > 1f - edge -> 1f - edge * 0.5f - (1f - x) * (1f - x) / (2f * edge)
        else -> x
    }
}

/** A narrower palm footprint near either edge, with a broad central press. */
internal fun palmPushSigmaV(contactU: Float): Float {
    val edgeDistance = (kotlin.math.abs(contactU - 0.5f) * 2f).coerceIn(0f, 1f)
    return 0.38f - 0.13f * edgeDistance * edgeDistance
}

/**
 * Smoothly ramps Palm Push shading from `0f` at `progress = 0` to `1f` by
 * [PalmPushRenderer.SHADING_RAMP_END] so the initial touch never flashes or dims.
 */
internal fun computePalmPushShadingGain(progress: Float): Float {
    val t = (progress / PalmPushRenderer.SHADING_RAMP_END).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Computes the unit front-facing normal `u x v` for a screen-space quad whose `u` tangent points
 * rightward (`+X`) and `v` tangent points downward (`+Y`). In this coordinate frame, `u x v`
 * points toward `+Z` (toward the viewer) for flat front-facing paper.
 */
internal fun computePalmPushQuadNormal(
    ux: Float,
    uy: Float,
    uz: Float,
    vx: Float,
    vy: Float,
    vz: Float,
): Triple<Float, Float, Float> {
    val rawNx = uy * vz - uz * vy
    val rawNy = uz * vx - ux * vz
    val rawNz = ux * vy - uy * vx
    val nLen = max(1e-4f, sqrt(rawNx * rawNx + rawNy * rawNy + rawNz * rawNz))
    return Triple(rawNx / nLen, rawNy / nLen, rawNz / nLen)
}

/**
 * Computes one row's inextensible 2D Palm Push profile `(xOut[c], zOut[c])` across
 * `TOTAL_COLS + 1` vertices:
 * - Columns `0..BUCKLE_COLS` span `[0, contactU * width]` and buckle upward as an exact
 *   arc-length-preserving clamped elastica arch (`theta(u) = alpha * CLAMPED_ELASTICA_NORM *
 *   sin(2*pi*u) * sin(pi*u)`), so both slope and curvature vanish smoothly at the separation
 *   line (`u = 1`) instead of forming a sharp folded crease.
 * - Columns `BUCKLE_COLS..TOTAL_COLS` span `[contactU * width, width]` and slide flat on the
 *   desk (`z = 0`) behind the palm patch, seamlessly joined to the buckled arch with C2 continuity.
 */
internal fun computePalmPushRowProfile(
    width: Float,
    contactU: Float,
    rowAlpha: Float,
    buckleCols: Int,
    tailCols: Int,
    xOut: FloatArray,
    zOut: FloatArray,
) {
    val buckleSpan = width * contactU
    val tailSpan = width * (1f - contactU)
    val ds = buckleSpan / buckleCols.toFloat()
    var x = 0f
    var z = 0f
    xOut[0] = 0f
    zOut[0] = 0f
    for (i in 0 until buckleCols) {
        val uMid = (i + 0.5f) / buckleCols.toFloat()
        val theta =
            rowAlpha *
                PalmPushRenderer.CLAMPED_ELASTICA_NORM *
                sin(2.0 * PI * uMid).toFloat() *
                sin(PI * uMid).toFloat()
        x += ds * cos(theta)
        z += ds * sin(theta)
        xOut[i + 1] = x
        zOut[i + 1] = z
    }
    val creaseX = xOut[buckleCols]
    val tailStep = tailSpan / tailCols.toFloat()
    for (t in 1..tailCols) {
        xOut[buckleCols + t] = creaseX + tailStep * t
        zOut[buckleCols + t] = 0f
    }
}

/**
 * Palm Push Buckling renderer (2D Skia quad mesh + API 33+ AGSL matte paper shader).
 *
 * Unlike [RidgePushRenderer] (which pushes uniformly from the far right edge), Palm Push models
 * pressing a broad palm/thumb contact patch onto the face of the page at `(originNorm.x, ridgePushYNorm)`
 * and pushing leftward:
 * - The trailing paper behind the contact patch slides flat across the desk, revealing the next page.
 * - The paper ahead of the contact patch buckles upward into a localized 2D ridge/arch that peaks
 *   at the user's vertical tap position and slopes smoothly toward the top and bottom edges.
 * - Past `TIP_THRESHOLD`, the buckled sheet snaps elastically over the spine with true 3D normals,
 *   painter-sorted self-occlusion, verso paper texture, and Oren-Nayar matte shading.
 */
class PalmPushRenderer : PageTurnRenderer {
    private class QuadRef {
        var col: Int = 0
        var row: Int = 0
        var avgZ: Float = 0f
        var normalX: Float = 0f
        var normalY: Float = 0f
        var normalZ: Float = 1f
        var backFacing: Boolean = false
    }

    private val vertexStride = TOTAL_COLS + 1
    private val rowXLocal = FloatArray(vertexStride)
    private val rowZLocal = FloatArray(vertexStride)

    private val worldX = FloatArray((ROWS + 1) * vertexStride)
    private val worldY = FloatArray((ROWS + 1) * vertexStride)
    private val worldZ = FloatArray((ROWS + 1) * vertexStride)
    private val projX = FloatArray((ROWS + 1) * vertexStride)
    private val projY = FloatArray((ROWS + 1) * vertexStride)
    private val uCoords = FloatArray(vertexStride)

    private val quadRefs = Array(TOTAL_COLS * ROWS) { QuadRef() }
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
    private val palmShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val quadPath = Path()
    private val tunnelPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()

    private var cachedTextureBitmap: Bitmap? = null
    private var cachedTextureShader: BitmapShader? = null
    private var cachedNormalBitmap: Bitmap? = null
    private var cachedNormalShader: BitmapShader? = null

    private val matteQuadShader: RuntimeShader? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            createMatteQuadShader()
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

        // 1. Base layer: revealed next page underneath the sliding/buckled sheet.
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)

        // 2. Contact patch coordinates: interior horizontal contact + live vertical tap position.
        val contactU = palmPushContactU(params.originNorm.x)
        val contactV = params.ridgePushYNorm.coerceIn(0.12f, 0.88f)

        // Precompute normalized u coordinates for the buckled span [0..contactU] and flat tail [contactU..1].
        for (c in 0..BUCKLE_COLS) {
            uCoords[c] = contactU * (c.toFloat() / BUCKLE_COLS.toFloat())
        }
        for (t in 1..TAIL_COLS) {
            uCoords[BUCKLE_COLS + t] = contactU + (1f - contactU) * (t.toFloat() / TAIL_COLS.toFloat())
        }

        // 3. Compute peak buckling angle alpha and elastic snap-over spine rotation phi.
        val peakAlpha: Float
        val phi: Float
        val snapPhase: Float
        if (p <= TIP_THRESHOLD) {
            val t = (p / TIP_THRESHOLD).coerceIn(0f, 1f)
            peakAlpha = MAX_ALPHA * t.pow(0.76f)
            phi = 0f
            snapPhase = 0f
        } else {
            val snapT = ((p - TIP_THRESHOLD) / (1f - TIP_THRESHOLD)).coerceIn(0f, 1f)
            val smoothSnap = snapT * snapT * (3f - 2f * snapT)
            val elasticSnap = 1f - (1f - snapT).pow(1.75f)
            val easedSnap = 0.35f * elasticSnap + 0.65f * smoothSnap
            peakAlpha = MAX_ALPHA * (1f - easedSnap)
            phi = (easedSnap * PI).toFloat()
            snapPhase = easedSnap
        }

        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        val camDist = width * 2.35f
        val cx = width * 0.5f
        val cy = height * 0.5f

        var maxArchZ = 0f
        var maxCreaseScreenX = 0f
        var palmScreenX = width * contactU
        var palmScreenY = height * contactV

        // 4. Populate 2D vertex grid with per-row localized elastica buckle + flat sliding tail.
        val sigmaV = palmPushSigmaV(contactU)
        for (r in 0..ROWS) {
            val v = r.toFloat() / ROWS.toFloat()
            // Restore the original footprint during the snap-over.
            val effectiveSigma = sigmaV + (PALM_SIGMA_V - sigmaV) * snapPhase
            val rowWeight = computePalmPushRowWeight(v, contactV, effectiveSigma)
            // During snap-over, equalize rows smoothly so the flipped sheet settles cleanly.
            val effectiveWeight = rowWeight + (1f - rowWeight) * snapPhase
            val rowAlpha = peakAlpha * effectiveWeight

            computePalmPushRowProfile(
                width = width,
                contactU = contactU,
                rowAlpha = rowAlpha,
                buckleCols = BUCKLE_COLS,
                tailCols = TAIL_COLS,
                xOut = rowXLocal,
                zOut = rowZLocal,
            )

            val yBase = v * height
            val rowOffset = r * vertexStride
            for (c in 0..TOTAL_COLS) {
                val lx = rowXLocal[c]
                // Subtle natural paper curl lift on the trailing edge only once the sheet snaps over.
                val tailFraction =
                    if (c > BUCKLE_COLS) {
                        (c - BUCKLE_COLS).toFloat() / TAIL_COLS.toFloat()
                    } else {
                        0f
                    }
                val lz = rowZLocal[c] + tailFraction * tailFraction * snapPhase * (1f - snapPhase) * width * 0.06f

                val rx = lx * cosPhi - lz * sinPhi
                val rz = lx * sinPhi + lz * cosPhi
                val ry = yBase

                val idx = rowOffset + c
                worldX[idx] = rx
                worldY[idx] = ry
                worldZ[idx] = rz
                if (rz > maxArchZ) maxArchZ = rz

                val persp = camDist / max(camDist * 0.25f, camDist - rz)
                val sx = cx + (rx - cx) * persp
                val sy = cy + (ry - cy) * persp
                projX[idx] = sx
                projY[idx] = sy

                if (c == BUCKLE_COLS && sx > maxCreaseScreenX) {
                    maxCreaseScreenX = sx
                }
            }
            if ((v - contactV).let { it * it } <= (0.55f / ROWS).let { it * it }) {
                val contactIdx = rowOffset + BUCKLE_COLS
                palmScreenX = projX[contactIdx]
                palmScreenY = projY[contactIdx]
            }
        }

        // 5. Draw localized shadow tunnel underneath the buckled arch onto toPage.
        if (maxArchZ > 2f && maxCreaseScreenX > 4f) {
            val tunnelAlpha = ((maxArchZ / (width * 0.30f)).coerceIn(0f, 1f) * 140f).toInt()
            val shadowRight = maxCreaseScreenX.coerceIn(4f, width)
            tunnelPaint.shader =
                LinearGradient(
                    0f,
                    0f,
                    shadowRight,
                    0f,
                    intArrayOf(
                        Color.argb((tunnelAlpha * 0.55f).toInt(), 20, 14, 8),
                        Color.argb(tunnelAlpha, 20, 14, 8),
                        Color.argb((tunnelAlpha * 0.45f).toInt(), 20, 14, 8),
                        0x00140E08,
                    ),
                    floatArrayOf(0f, 0.30f, 0.72f, 1f),
                    Shader.TileMode.CLAMP,
                )
            tunnelPath.rewind()
            tunnelPath.moveTo(0f, 0f)
            for (r in 0..ROWS) {
                val idx = r * vertexStride + BUCKLE_COLS
                tunnelPath.lineTo(projX[idx].coerceIn(0f, width), projY[idx])
            }
            tunnelPath.lineTo(0f, height)
            tunnelPath.close()
            canvas.drawPath(tunnelPath, tunnelPaint)
        }

        // 6. Populate 2D quad descriptors with true 3D surface normals and back-face test.
        var quadCount = 0
        for (r in 0 until ROWS) {
            val r0 = r * vertexStride
            val r1 = (r + 1) * vertexStride
            for (c in 0 until TOTAL_COLS) {
                val i00 = r0 + c
                val i10 = r0 + c + 1
                val i11 = r1 + c + 1
                val i01 = r1 + c

                val ref = quadRefs[quadCount++]
                ref.col = c
                ref.row = r
                ref.avgZ = (worldZ[i00] + worldZ[i10] + worldZ[i11] + worldZ[i01]) * 0.25f

                // World-space tangents along u (column) and v (row).
                val ux = (worldX[i10] - worldX[i00] + worldX[i11] - worldX[i01]) * 0.5f
                val uy = (worldY[i10] - worldY[i00] + worldY[i11] - worldY[i01]) * 0.5f
                val uz = (worldZ[i10] - worldZ[i00] + worldZ[i11] - worldZ[i01]) * 0.5f

                val vx = (worldX[i01] - worldX[i00] + worldX[i11] - worldX[i10]) * 0.5f
                val vy = (worldY[i01] - worldY[i00] + worldY[i11] - worldY[i10]) * 0.5f
                val vz = (worldZ[i01] - worldZ[i00] + worldZ[i11] - worldZ[i10]) * 0.5f

                // u (+X) x v (+Y) points toward +Z (viewer) for front-facing quads.
                val rawNx = uy * vz - uz * vy
                val rawNy = uz * vx - ux * vz
                val rawNz = ux * vy - uy * vx
                val nLen = max(1e-4f, sqrt(rawNx * rawNx + rawNy * rawNy + rawNz * rawNz))
                ref.normalX = rawNx / nLen
                ref.normalY = rawNy / nLen
                ref.normalZ = rawNz / nLen

                // Screen-space 2D cross product of (p10 - p00) and (p01 - p00): positive = front-facing.
                val sUx = projX[i10] - projX[i00]
                val sUy = projY[i10] - projY[i00]
                val sVx = projX[i01] - projX[i00]
                val sVy = projY[i01] - projY[i00]
                ref.backFacing = (sUx * sVy - sUy * sVx) < 0f
            }
        }

        // Insertion sort back-to-front by avgZ (nearly sorted, zero allocations).
        for (i in 1 until quadCount) {
            val key = quadRefs[i]
            val keyZ = key.avgZ
            var j = i - 1
            while (j >= 0 && quadRefs[j].avgZ > keyZ) {
                quadRefs[j + 1] = quadRefs[j]
                j--
            }
            quadRefs[j + 1] = key
        }

        val bmpW = fromPage.width.toFloat()
        val bmpH = fromPage.height.toFloat()
        val rowBmpH = bmpH / ROWS.toFloat()
        val backPaperColor = blendPaperBackColor(params.paperBackColor)
        val shadingGain = computePalmPushShadingGain(p)
        val useAgslNormal =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                matteQuadShader != null &&
                params.paperNormalBitmap != null &&
                params.paperNormalStrength > 0.001f

        // 7. Draw painter-sorted 2D quads with both-sides texture & 3D Oren-Nayar matte shading.
        for (k in 0 until quadCount) {
            val ref = quadRefs[k]
            val c = ref.col
            val r = ref.row
            val i00 = r * vertexStride + c
            val i10 = i00 + 1
            val i01 = (r + 1) * vertexStride + c
            val i11 = i01 + 1

            val x00 = projX[i00]
            val y00 = projY[i00]
            val x10 = projX[i10]
            val y10 = projY[i10]
            val x11 = projX[i11]
            val y11 = projY[i11]
            val x01 = projX[i01]
            val y01 = projY[i01]

            val minX = min(min(x00, x10), min(x11, x01))
            val maxX = max(max(x00, x10), max(x11, x01))
            if (maxX < -2f || minX > width + 2f) continue

            val u0 = uCoords[c] * bmpW
            val u1 = uCoords[c + 1] * bmpW
            val v0 = r * rowBmpH
            val v1 = (r + 1) * rowBmpH

            val hPad = if (x10 >= x00) 0.55f else -0.55f
            val vPad = 0.55f

            srcQuad[0] = u0
            srcQuad[1] = v0
            srcQuad[2] = u1
            srcQuad[3] = v0
            srcQuad[4] = u1
            srcQuad[5] = v1
            srcQuad[6] = u0
            srcQuad[7] = v1

            dstQuad[0] = x00
            dstQuad[1] = y00
            dstQuad[2] = x10 + hPad
            dstQuad[3] = y10
            dstQuad[4] = x11 + hPad
            dstQuad[5] = y11 + vPad
            dstQuad[6] = x01
            dstQuad[7] = y01 + vPad

            quadPath.rewind()
            quadPath.moveTo(dstQuad[0], dstQuad[1])
            quadPath.lineTo(dstQuad[2], dstQuad[3])
            quadPath.lineTo(dstQuad[4], dstQuad[5])
            quadPath.lineTo(dstQuad[6], dstQuad[7])
            quadPath.close()

            if (!polyMatrix.setPolyToPoly(srcQuad, 0, dstQuad, 0, 4)) continue

            canvas.save()
            canvas.clipPath(quadPath)
            if (ref.backFacing) {
                shadePaint.shader = null
                shadePaint.color = backPaperColor
                canvas.drawPath(quadPath, shadePaint)
                drawVersoQuadTexture(canvas, bmpW, bmpH, params)
                if (params.showBackFaceText) {
                    canvas.drawBitmap(fromPage, polyMatrix, backFacePaint)
                }
            } else {
                canvas.drawBitmap(fromPage, polyMatrix, bitmapPaint)
            }

            if (shadingGain > 0.001f) {
                val nx = if (ref.backFacing) -ref.normalX else ref.normalX
                val ny = if (ref.backFacing) -ref.normalY else ref.normalY
                val nz = if (ref.backFacing) -ref.normalZ else ref.normalZ
                if (useAgslNormal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    drawAgslMatteQuadShading(canvas, bmpW, bmpH, nx, ny, nz, shadingGain, params)
                } else {
                    drawFallbackMatteQuadShading(canvas, nx, ny, nz, shadingGain)
                }
            }
            canvas.restore()
        }

        // 8. Subtle soft palm contact shading along the pressed footprint while pushing (before snap-over).
        if (p <= TIP_THRESHOLD && peakAlpha > 0.08f) {
            val pressStrength = ((p / TIP_THRESHOLD).coerceIn(0f, 1f) * (1f - snapPhase) * shadingGain).coerceIn(0f, 1f)
            val contactRadius = height * PALM_SIGMA_V * 0.62f
            val alphaInt = (pressStrength * 26f).roundToInt().coerceIn(0, 28)
            if (alphaInt > 0 && contactRadius > 4f) {
                val centerX = (palmScreenX + width * 0.06f).coerceIn(0f, width)
                palmShadowPaint.shader =
                    RadialGradient(
                        centerX,
                        palmScreenY,
                        contactRadius,
                        intArrayOf(
                            Color.argb(alphaInt, 24, 18, 12),
                            Color.argb((alphaInt * 0.45f).roundToInt(), 24, 18, 12),
                            0x0018120C,
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                canvas.drawCircle(centerX, palmScreenY, contactRadius, palmShadowPaint)
            }
        }
    }

    private fun drawVersoQuadTexture(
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
        canvas.drawPath(quadPath, versoTexturePaint)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawAgslMatteQuadShading(
        canvas: Canvas,
        bmpW: Float,
        bmpH: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        shadingGain: Float,
        params: TurnRenderParams,
    ) {
        val shader = matteQuadShader ?: return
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
        shader.setFloatUniform("uMacroNormal", nx, ny, nz)
        shader.setFloatUniform("uNormalStrength", params.paperNormalStrength)
        shader.setFloatUniform("uShadingGain", shadingGain)
        shadePaint.shader = shader
        canvas.drawPath(quadPath, shadePaint)
    }

    private fun drawFallbackMatteQuadShading(
        canvas: Canvas,
        nx: Float,
        ny: Float,
        nz: Float,
        shadingGain: Float,
    ) {
        val diff = orenNayarMatteDiffuse(nx, ny, nz)
        val delta = (diff - FLAT_OREN_NAYAR_REF) * shadingGain
        shadePaint.shader = null
        if (delta < -0.008f) {
            val shadowAlpha = ((-delta) * 0.68f).coerceIn(0f, 0.50f)
            shadePaint.color = Color.argb((shadowAlpha * 255f).roundToInt(), 24, 16, 9)
            canvas.drawPath(quadPath, shadePaint)
        } else if (delta > 0.012f) {
            val liftAlpha = (delta * 0.22f).coerceIn(0f, 0.14f)
            shadePaint.color = Color.argb((liftAlpha * 255f).roundToInt(), 255, 248, 234)
            canvas.drawPath(quadPath, shadePaint)
        }
    }

    private fun orenNayarMatteDiffuse(
        nx: Float,
        ny: Float,
        nz: Float,
    ): Float {
        val nDotL = (nx * LIGHT_X + ny * LIGHT_Y + nz * LIGHT_Z).coerceIn(0f, 1f)
        val nDotV = nz.coerceIn(0.001f, 1f)
        val lProjX = LIGHT_X - nx * nDotL
        val lProjY = LIGHT_Y - ny * nDotL
        val vProjX = -nx * nDotV
        val vProjY = -ny * nDotV
        val denom = max(1e-4f, hypot(lProjX, lProjY) * hypot(vProjX, vProjY))
        val cosPhiDiff = ((lProjX * vProjX + lProjY * vProjY) / denom).coerceIn(0f, 1f)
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
    private fun createMatteQuadShader(): RuntimeShader? = acquireShader()

    companion object {
        @Volatile
        private var shaderWarmed = false

        @Volatile
        private var prewarmedShader: Any? = null

        fun prewarmShader() {
            if (shaderWarmed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            shaderWarmed = true
            prewarmedShader = runCatching { RuntimeShader(MATTE_QUAD_AGSL) }.getOrNull()
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun acquireShader(): RuntimeShader? {
            val warmed = prewarmedShader as? RuntimeShader
            if (warmed != null) {
                synchronized(MATTE_QUAD_AGSL) {
                    val taken = prewarmedShader as? RuntimeShader
                    if (taken != null) {
                        prewarmedShader = null
                        return taken
                    }
                }
            }
            return runCatching { RuntimeShader(MATTE_QUAD_AGSL) }.getOrNull()
        }

        const val BUCKLE_COLS = 28
        const val TAIL_COLS = 8
        const val TOTAL_COLS = BUCKLE_COLS + TAIL_COLS
        const val ROWS = 14
        const val TIP_THRESHOLD = 0.54f
<<<<<<< Updated upstream
        const val MAX_ALPHA = 2.04f
=======
        const val MAX_ALPHA = 2.08f
        const val CLAMPED_ELASTICA_NORM = 1.2990381f
>>>>>>> Stashed changes
        const val DEFAULT_CONTACT_U = 0.68f
        const val PALM_SIGMA_V = 0.34f
        const val ROW_MIN_WEIGHT = 0.56f
        const val SHADING_RAMP_END = 0.14f

        private const val LIGHT_X = 0.58f
        private const val LIGHT_Y = -0.24f
        private const val LIGHT_Z = 0.78f
        private const val SIGMA2 = 0.88f * 0.88f
        private const val OREN_NAYAR_A = 1f - 0.5f * (SIGMA2 / (SIGMA2 + 0.33f))
        private const val OREN_NAYAR_B = 0.45f * (SIGMA2 / (SIGMA2 + 0.09f))
<<<<<<< Updated upstream
=======

>>>>>>> Stashed changes
        // Exact Oren-Nayar diffuse value for a flat sheet N = (0, 0, 1), V = (0, 0, 1)
        // where maxDot = 1.0 -> tanBeta = 0, so diff = LIGHT_Z * OREN_NAYAR_A.
        private const val FLAT_OREN_NAYAR_REF = LIGHT_Z * OREN_NAYAR_A

        private const val MATTE_QUAD_AGSL = """
            uniform shader normalMap;
            uniform float3 uMacroNormal;
            uniform float uNormalStrength;
            uniform float uShadingGain;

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
                float3 B = normalize(cross(macroN, T));
                float3 N = normalize(macroN + (T * tN.x + B * tN.y) * (uNormalStrength * 0.40));

                float3 L = normalize(float3(0.58, -0.24, 0.78));
                float3 V = float3(0.0, 0.0, 1.0);
                float diff = orenNayar(N, L, V);
                float refDiff = orenNayar(float3(0.0, 0.0, 1.0), L, V);
                float delta = (diff - refDiff) * uShadingGain;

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
