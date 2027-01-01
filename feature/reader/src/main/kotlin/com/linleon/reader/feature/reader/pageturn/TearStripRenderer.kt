package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Perforated Tear-Strip procedural 2.5D page-turn renderer.
 *
 * Mirrors the tactile mechanics of a perforated paper tear strip:
 * - Dragging peels a horizontal strip at the user's thumb height along two deterministic jagged
 *   cellulose-fiber edges, revealing the next page underneath through the opening channel.
 * - Dashed perforation guides appear ahead of the tear front while a 3D cylindrical paper roll
 *   coils tightly at the leading edge, thickening as more paper is peeled.
 * - Releasing before the commit threshold heals the strip smoothly back into place.
 * - Committing zips the remaining strip rapidly to the far margin, then lets the severed upper
 *   and lower halves part and tumble away under gravity alongside the detached paper roll.
 * - Going to the previous page lays a fresh paper board back down onto the existing stack from
 *   the left with subtle elevation, tilt, and a tightening cast shadow.
 */
class TearStripRenderer : PageTurnRenderer {
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
    private val perfPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    private val shadowPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
    private val rollTexturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val slotPath = Path()
    private val pageClipPath = Path()
    private val edgePath = Path()
    private val halfPath = Path()
    private val rollPath = Path()

    private val srcRect = Rect()
    private val dstRect = RectF()
    private val rollRect = RectF()

    private var edgeStepPx = 6f
    private var edgeCount = 0
    private var topEdge = FloatArray(0)
    private var botEdge = FloatArray(0)
    private var generatedWidth = 0f
    private var generatedStripY = -1f
    private var generatedStripHeight = 0f
    private var turnSeed = 1337
    private var turnActive = false
    private var activeTurnId = -1

    // Captured at the instant FORWARD starts so the zip phase starts seamlessly from the drag position.
    private var commitStartTear = 0f
    private var commitCaptured = false
    private var cachedForward = true

    // Per-turn seeded rigid-body parameters for the falling halves and detached roll.
    private var topVxDp = -24f
    private var topVrot = -0.40f
    private var botVxDp = 22f
    private var botVrot = 0.36f
    private var rollVxDp = -560f

    // Cached paper texture shader for the curled roll.
    private var lastTextureBitmap: Bitmap? = null
    private var textureShader: BitmapShader? = null

    // Cached dash effect per density to avoid per-frame allocations.
    private var lastDashDensity = -1f

    override fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        toPage: Bitmap,
        params: TurnRenderParams,
    ) {
        if (width <= 1f || height <= 1f) return
        val density = params.density.coerceIn(1f, 5f)
        val p = params.progress.coerceIn(0f, 1f)
        dstRect.set(0f, 0f, width, height)

        if (p <= 0f || p >= 1f) {
            resetTurnGeometry()
            val page = if (p <= 0f) fromPage else toPage
            srcRect.set(0, 0, page.width, page.height)
            canvas.drawBitmap(page, srcRect, dstRect, bitmapPaint)
            return
        }

        val forward = params.direction == PageTurnDirection.NEXT
        val palette = derivePalette(params.paperBackColor, params.isDark)
        if (!forward) {
            if (activeTurnId != params.turnId || cachedForward) {
                turnActive = true
                activeTurnId = params.turnId
                commitCaptured = false
                cachedForward = false
            }
            drawStackingPreviousFrame(
                canvas = canvas,
                width = width,
                height = height,
                fromPage = fromPage,
                toPage = toPage,
                progress = p,
                anchorYNorm = params.curlAnchorYNorm,
                density = density,
                palette = palette,
            )
            return
        }

        val stripHeight = computeTearStripHeight(height, density)
        val stripY = computeTearStripY(params.curlAnchorYNorm, height, stripHeight, density)

        if (shouldRegenerateTearGeometry(
                turnActive = turnActive,
                activeTurnId = activeTurnId,
                paramsTurnId = params.turnId,
                generatedWidth = generatedWidth,
                width = width,
                generatedStripHeight = generatedStripHeight,
                stripHeight = stripHeight,
                generatedStripY = generatedStripY,
                stripY = stripY,
                cachedForward = cachedForward,
                forward = forward,
            )
        ) {
            turnActive = true
            activeTurnId = params.turnId
            commitCaptured = false
            cachedForward = forward
            turnSeed = nextSeed(turnSeed)
            generateJaggedEdges(width, stripY, stripHeight, density, turnSeed)
            seedFallKinematics(turnSeed)
        }

        ensureDashEffect(density)
        ensureTextureShader(params.paperTextureBitmap)

        // Always draw the revealed next page underneath.
        srcRect.set(0, 0, toPage.width, toPage.height)
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)

        if (params.animMode == PageTurnAnimMode.FORWARD) {
            if (!commitCaptured) {
                commitCaptured = true
                commitStartTear = p.coerceIn(0f, 0.98f)
            }
            val releaseT = params.releaseT.coerceIn(0f, 1f)
            val remainingTear = (1f - commitStartTear).coerceIn(0f, 1f)
            val zipSplit = (0.14f + 0.36f * remainingTear).coerceIn(0.14f, 0.50f)

            if (releaseT < zipSplit) {
                val zipRaw = (releaseT / zipSplit).coerceIn(0f, 1f)
                val zipEased = 1f - (1f - zipRaw).pow(2.2f)
                val tearFraction = (commitStartTear + remainingTear * zipEased).coerceIn(0f, 1f)
                val perfAlpha = (1f - tearFraction).coerceIn(0f, 1f)
                drawTearingFrame(
                    canvas = canvas,
                    width = width,
                    height = height,
                    fromPage = fromPage,
                    tearFraction = tearFraction,
                    perfAlpha = perfAlpha,
                    forward = forward,
                    density = density,
                    palette = palette,
                    textureAlpha = params.paperTextureAlpha,
                )
            } else {
                val fallT = ((releaseT - zipSplit) / max(0.01f, 1f - zipSplit)).coerceIn(0f, 1f)
                drawFallingFrame(
                    canvas = canvas,
                    width = width,
                    height = height,
                    fromPage = fromPage,
                    fallT = fallT,
                    forward = forward,
                    density = density,
                    palette = palette,
                    textureAlpha = params.paperTextureAlpha,
                )
            }
        } else {
            commitCaptured = false
            val perfAlpha =
                if (params.animMode == PageTurnAnimMode.SPRING_BACK) {
                    (p * 1.8f).coerceIn(0f, 1f)
                } else {
                    (p * 5f).coerceIn(0.25f, 1f)
                }
            drawTearingFrame(
                canvas = canvas,
                width = width,
                height = height,
                fromPage = fromPage,
                tearFraction = p,
                perfAlpha = perfAlpha,
                forward = forward,
                density = density,
                palette = palette,
                textureAlpha = params.paperTextureAlpha,
            )
        }
    }

    override fun reset() {
        resetTurnGeometry()
        lastTextureBitmap = null
        textureShader = null
        rollTexturePaint.shader = null
    }

    private fun resetTurnGeometry() {
        turnActive = false
        activeTurnId = -1
        commitCaptured = false
        generatedWidth = 0f
    }

    /**
     * Renders the physical inverse of tearing away a sheet: laying the previous page ([toPage])
     * back down onto the stationary current stack ([fromPage]) as a slightly elevated paper board.
     */
    private fun drawStackingPreviousFrame(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        toPage: Bitmap,
        progress: Float,
        anchorYNorm: Float,
        density: Float,
        palette: TearPalette,
    ) {
        // 1. Stationary existing stack underneath.
        srcRect.set(0, 0, fromPage.width, fromPage.height)
        canvas.drawBitmap(fromPage, srcRect, dstRect, bitmapPaint)

        val xform = computePreviousSheetTransform(progress, width, height, anchorYNorm, density)
        val pivotX = width * 0.5f
        val pivotY = height * 0.5f

        // 2. Subtle ambient dimming on the underlying sheet as the new board descends over it.
        val dimAlpha = ((if (palette.isDark) 58f else 34f) * (1f - xform.lift) * xform.lift * 4f).toInt().coerceIn(0, 64)
        if (dimAlpha > 0) {
            fillPaint.shader = null
            fillPaint.color = Color.argb(dimAlpha, 0, 0, 0)
            canvas.drawRect(0f, 0f, width, height, fillPaint)
        }

        // 3. Elevated incoming paper board with cast shadow & crisp paper-thickness edge.
        canvas.save()
        canvas.translate(pivotX + xform.translateX, pivotY + xform.translateY)
        canvas.rotate(xform.rotationDeg)
        canvas.scale(xform.scale, xform.scale)
        canvas.translate(-pivotX, -pivotY)

        if (xform.lift > 0.005f) {
            // Layered drop shadow cast onto the underlying stack, tightening as the sheet lands.
            val broadAlpha = ((if (palette.isDark) 115f else 62f) * xform.shadowAlpha).toInt().coerceIn(0, 140)
            val contactAlpha = ((if (palette.isDark) 145f else 84f) * xform.shadowAlpha).toInt().coerceIn(0, 165)
            fillPaint.shader = null
            fillPaint.color = Color.argb(broadAlpha, 0, 0, 0)
            canvas.drawRect(
                xform.shadowDxPx * 0.65f,
                xform.shadowDyPx * 0.65f,
                width + xform.shadowDxPx,
                height + xform.shadowDyPx,
                fillPaint,
            )
            fillPaint.color = Color.argb(contactAlpha, 0, 0, 0)
            canvas.drawRect(
                xform.shadowDxPx * 0.25f,
                xform.shadowDyPx * 0.25f,
                width + xform.shadowDxPx * 0.35f,
                height + xform.shadowDyPx * 0.35f,
                fillPaint,
            )

            // Soft gradient penumbra extending past the leading right edge.
            val penumbraW = (10f + 26f * xform.lift) * density
            fillPaint.shader =
                LinearGradient(
                    width,
                    0f,
                    width + penumbraW,
                    0f,
                    intArrayOf(
                        Color.argb(contactAlpha, 0, 0, 0),
                        Color.argb((broadAlpha * 0.45f).toInt(), 0, 0, 0),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            canvas.drawRect(width, 0f, width + penumbraW, height, fillPaint)
            fillPaint.shader = null
        }

        // Previous page face.
        srcRect.set(0, 0, toPage.width, toPage.height)
        canvas.drawBitmap(toPage, srcRect, dstRect, bitmapPaint)

        // Crisp paper-board thickness rim along the leading right & bottom edges while elevated.
        if (xform.lift > 0.01f) {
            val rimAlpha = (220f * xform.shadowAlpha).toInt().coerceIn(0, 235)
            strokePaint.color = withAlpha(palette.fiberRim, rimAlpha)
            strokePaint.strokeWidth = 1.8f * density
            canvas.drawLine(width - 0.9f * density, 0f, width - 0.9f * density, height, strokePaint)
            canvas.drawLine(0f, height - 0.9f * density, width, height - 0.9f * density, strokePaint)

            val bevelAlpha = ((if (palette.isDark) 95f else 55f) * xform.shadowAlpha).toInt().coerceIn(0, 120)
            strokePaint.color = Color.argb(bevelAlpha, 0, 0, 0)
            strokePaint.strokeWidth = 0.8f * density
            canvas.drawLine(width, 0f, width, height, strokePaint)
        }

        canvas.restore()
    }

    private fun drawTearingFrame(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        tearFraction: Float,
        perfAlpha: Float,
        forward: Boolean,
        density: Float,
        palette: TearPalette,
        textureAlpha: Float,
    ) {
        // Canonical tearX runs from width (intact) to 0 (fully torn); mirror canvas for backward turn.
        val clamped = tearFraction.coerceIn(0f, 1f)
        val tearX = width * (1f - clamped)
        val peeledLen = width - tearX

        canvas.save()
        if (!forward) {
            canvas.translate(width, 0f)
            canvas.scale(-1f, 1f)
        }

        drawTornCurrentPage(
            canvas = canvas,
            width = width,
            height = height,
            fromPage = fromPage,
            tearX = tearX,
            forward = forward,
            density = density,
            palette = palette,
        )
        drawPerforationGuides(
            canvas = canvas,
            tearX = tearX,
            perfAlpha = perfAlpha,
            density = density,
            palette = palette,
        )
        if (peeledLen > density) {
            val peeledDp = peeledLen / density
            val radius = min(26f, 7f + sqrt(peeledDp) * 0.98f) * density
            val yTop = sampleEdge(topEdge, tearX, width)
            val yBot = sampleEdge(botEdge, tearX, width)
            drawCurledRoll(
                canvas = canvas,
                x = tearX,
                yTop = yTop,
                yBot = yBot,
                radius = radius,
                angleDeg = 0f,
                density = density,
                palette = palette,
                textureAlpha = textureAlpha,
            )
        }
        canvas.restore()
    }

    private fun drawFallingFrame(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        fallT: Float,
        forward: Boolean,
        density: Float,
        palette: TearPalette,
        textureAlpha: Float,
    ) {
        val tSec = fallT * FALL_DURATION_VIRTUAL_SEC
        val gravityPx = GRAVITY_DP_PER_SEC2 * density

        val topX = topVxDp * density * tSec
        val topY = (-35f * density) * tSec + 0.5f * gravityPx * tSec * tSec
        val topRotDeg = Math.toDegrees((topVrot * tSec).toDouble()).toFloat()

        val botX = botVxDp * density * tSec
        val botY = (45f * density) * tSec + 0.5f * gravityPx * 1.08f * tSec * tSec
        val botRotDeg = Math.toDegrees((botVrot * tSec).toDouble()).toFloat()

        canvas.save()
        if (!forward) {
            canvas.translate(width, 0f)
            canvas.scale(-1f, 1f)
        }

        drawFallingHalf(
            canvas = canvas,
            width = width,
            height = height,
            fromPage = fromPage,
            isTop = true,
            offsetX = topX,
            offsetY = topY,
            rotDeg = topRotDeg,
            forward = forward,
            density = density,
            palette = palette,
        )
        drawFallingHalf(
            canvas = canvas,
            width = width,
            height = height,
            fromPage = fromPage,
            isTop = false,
            offsetX = botX,
            offsetY = botY,
            rotDeg = botRotDeg,
            forward = forward,
            density = density,
            palette = palette,
        )

        // Detached curled paper roll flying off past the left edge.
        val rollX = rollVxDp * density * tSec
        val rollY = (-90f * density) * tSec + 0.5f * gravityPx * 0.75f * tSec * tSec
        val rollRotDeg = Math.toDegrees((-5.5f * tSec).toDouble()).toFloat()
        val rollRadius = min(26f, 8f + sqrt(width / density) * 0.95f) * density
        if (rollX > -rollRadius * 4f && rollY < height + rollRadius * 4f) {
            val yTop = sampleEdge(topEdge, 0f, width) + rollY
            val yBot = sampleEdge(botEdge, 0f, width) + rollY
            drawCurledRoll(
                canvas = canvas,
                x = rollX,
                yTop = yTop,
                yBot = yBot,
                radius = rollRadius,
                angleDeg = rollRotDeg,
                density = density,
                palette = palette,
                textureAlpha = textureAlpha,
            )
        }
        canvas.restore()
    }

    private fun drawPerforationGuides(
        canvas: Canvas,
        tearX: Float,
        perfAlpha: Float,
        density: Float,
        palette: TearPalette,
    ) {
        if (perfAlpha <= 0.01f || tearX <= 4f * density) return
        val half = generatedStripHeight * 0.5f
        val topY = generatedStripY - half
        val botY = generatedStripY + half
        perfPaint.color = withAlpha(palette.perfLine, (Color.alpha(palette.perfLine) * perfAlpha).toInt())
        perfPaint.strokeWidth = 1.25f * density
        canvas.drawLine(0f, topY, tearX, topY, perfPaint)
        canvas.drawLine(0f, botY, tearX, botY, perfPaint)
    }

    private fun drawTornCurrentPage(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        tearX: Float,
        forward: Boolean,
        density: Float,
        palette: TearPalette,
    ) {
        // 1. Cast layered soft drop shadows from the torn upper & lower edges onto the revealed page.
        slotPath.rewind()
        slotPath.moveTo(tearX, sampleEdge(topEdge, tearX, width))
        traceJaggedSegment(slotPath, topEdge, tearX, width, reverse = false, width = width)
        slotPath.lineTo(width, sampleEdge(botEdge, width, width))
        traceJaggedSegment(slotPath, botEdge, tearX, width, reverse = true, width = width)
        slotPath.close()

        canvas.save()
        canvas.clipPath(slotPath)

        // Layered shadow along top torn edge.
        edgePath.rewind()
        edgePath.moveTo(tearX, sampleEdge(topEdge, tearX, width) + 1.8f * density)
        traceJaggedSegment(edgePath, topEdge, tearX, width, reverse = false, width = width, yOffset = 1.8f * density)
        shadowPaint.color = Color.argb(if (palette.isDark) 115 else 68, 0, 0, 0)
        shadowPaint.strokeWidth = 7f * density
        canvas.drawPath(edgePath, shadowPaint)
        shadowPaint.color = Color.argb(if (palette.isDark) 90 else 48, 0, 0, 0)
        shadowPaint.strokeWidth = 3.2f * density
        canvas.drawPath(edgePath, shadowPaint)

        // Subtle shadow along bottom torn edge.
        edgePath.rewind()
        edgePath.moveTo(tearX, sampleEdge(botEdge, tearX, width) - 1.0f * density)
        traceJaggedSegment(edgePath, botEdge, tearX, width, reverse = false, width = width, yOffset = -1.0f * density)
        shadowPaint.color = Color.argb(if (palette.isDark) 72 else 36, 0, 0, 0)
        shadowPaint.strokeWidth = 4.5f * density
        canvas.drawPath(edgePath, shadowPaint)
        canvas.restore()

        // 2. Clip and draw intact fromPage (everything EXCEPT the peeled slot [tearX, width]).
        pageClipPath.rewind()
        pageClipPath.moveTo(0f, 0f)
        pageClipPath.lineTo(width, 0f)
        pageClipPath.lineTo(width, sampleEdge(topEdge, width, width))
        traceJaggedSegment(pageClipPath, topEdge, tearX, width, reverse = true, width = width)
        pageClipPath.lineTo(tearX, sampleEdge(botEdge, tearX, width))
        traceJaggedSegment(pageClipPath, botEdge, tearX, width, reverse = false, width = width)
        pageClipPath.lineTo(width, height)
        pageClipPath.lineTo(0f, height)
        pageClipPath.close()

        canvas.save()
        canvas.clipPath(pageClipPath)
        drawUnmirroredPageBitmap(canvas, fromPage, width, height, forward)
        canvas.restore()

        // 3. Draw light fibrous inner rim along both jagged torn edges.
        strokePaint.color = palette.fiberRim
        strokePaint.strokeWidth = 1.6f * density
        edgePath.rewind()
        edgePath.moveTo(tearX, sampleEdge(topEdge, tearX, width))
        traceJaggedSegment(edgePath, topEdge, tearX, width, reverse = false, width = width)
        canvas.drawPath(edgePath, strokePaint)

        edgePath.rewind()
        edgePath.moveTo(tearX, sampleEdge(botEdge, tearX, width))
        traceJaggedSegment(edgePath, botEdge, tearX, width, reverse = false, width = width)
        canvas.drawPath(edgePath, strokePaint)
    }

    private fun drawFallingHalf(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        isTop: Boolean,
        offsetX: Float,
        offsetY: Float,
        rotDeg: Float,
        forward: Boolean,
        density: Float,
        palette: TearPalette,
    ) {
        val pivotX = width * 0.5f
        val pivotY = if (isTop) generatedStripY * 0.5f else generatedStripY + (height - generatedStripY) * 0.5f

        halfPath.rewind()
        if (isTop) {
            halfPath.moveTo(0f, 0f)
            halfPath.lineTo(width, 0f)
            halfPath.lineTo(width, sampleEdge(topEdge, width, width))
            traceJaggedSegment(halfPath, topEdge, 0f, width, reverse = true, width = width)
        } else {
            halfPath.moveTo(0f, sampleEdge(botEdge, 0f, width))
            traceJaggedSegment(halfPath, botEdge, 0f, width, reverse = false, width = width)
            halfPath.lineTo(width, height)
            halfPath.lineTo(0f, height)
        }
        halfPath.close()

        canvas.save()
        canvas.translate(pivotX + offsetX, pivotY + offsetY)
        canvas.rotate(rotDeg)
        canvas.translate(-pivotX, -pivotY)

        // Soft drop shadow behind the falling sheet.
        canvas.save()
        canvas.translate(0f, 6f * density)
        fillPaint.shader = null
        fillPaint.color = Color.argb(if (palette.isDark) 105 else 62, 0, 0, 0)
        canvas.drawPath(halfPath, fillPaint)
        canvas.restore()

        // Clipped page content.
        canvas.save()
        canvas.clipPath(halfPath)
        drawUnmirroredPageBitmap(canvas, fromPage, width, height, forward)
        canvas.restore()

        // Fibrous rim along the severed jagged edge.
        strokePaint.color = palette.fiberRim
        strokePaint.strokeWidth = 1.6f * density
        edgePath.rewind()
        val edge = if (isTop) topEdge else botEdge
        edgePath.moveTo(0f, sampleEdge(edge, 0f, width))
        traceJaggedSegment(edgePath, edge, 0f, width, reverse = false, width = width)
        canvas.drawPath(edgePath, strokePaint)

        canvas.restore()
    }

    private fun drawCurledRoll(
        canvas: Canvas,
        x: Float,
        yTop: Float,
        yBot: Float,
        radius: Float,
        angleDeg: Float,
        density: Float,
        palette: TearPalette,
        textureAlpha: Float,
    ) {
        if (radius < 2f * density) return
        val height = yBot - yTop
        if (height <= 2f) return
        val rollW = radius * 1.95f
        val leftX = x - radius * 0.45f

        canvas.save()
        if (angleDeg != 0f) {
            val cx = leftX + rollW * 0.5f
            val cy = yTop + height * 0.5f
            canvas.rotate(angleDeg, cx, cy)
        }

        // 1. Soft ambient occlusion shadow cast onto the page surface.
        val shadowLeft = leftX - radius * 1.3f
        val shadowRight = leftX + rollW + radius * 0.9f
        fillPaint.shader =
            LinearGradient(
                shadowLeft,
                0f,
                shadowRight,
                0f,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb(if (palette.isDark) 130 else 78, 0, 0, 0),
                    Color.argb(if (palette.isDark) 105 else 60, 0, 0, 0),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.35f, 0.65f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(shadowLeft, yTop - 3f * density, shadowRight, yBot + 7f * density, fillPaint)

        // 2. Cylindrical body with 3D lighting (dark contact, highlight crest, backside tone).
        fillPaint.shader =
            LinearGradient(
                leftX,
                0f,
                leftX + rollW,
                0f,
                intArrayOf(
                    palette.rollDark,
                    palette.rollBack,
                    palette.fiberRim,
                    palette.rollFront,
                    palette.rollBack,
                    palette.rollDark,
                ),
                floatArrayOf(0f, 0.18f, 0.42f, 0.72f, 0.92f, 1f),
                Shader.TileMode.CLAMP,
            )
        val corner = radius * 0.42f
        rollRect.set(leftX, yTop - density, leftX + rollW, yBot + density)
        rollPath.rewind()
        rollPath.addRoundRect(rollRect, corner, corner, Path.Direction.CW)
        canvas.drawPath(rollPath, fillPaint)
        fillPaint.shader = null

        // Optional subtle paper texture clipped inside the cylinder.
        val texShader = textureShader
        if (texShader != null && textureAlpha > 0.01f) {
            rollTexturePaint.shader = texShader
            rollTexturePaint.alpha = (textureAlpha.coerceIn(0f, 1f) * 140f).toInt()
            canvas.save()
            canvas.clipPath(rollPath)
            canvas.drawRect(rollRect, rollTexturePaint)
            canvas.restore()
        }

        // 3. Spiral layer lines near the edge to accentuate rolled paper thickness.
        val spirals = min(3, max(1, (radius / (7f * density)).toInt()))
        strokePaint.color = Color.argb(if (palette.isDark) 72 else 44, 0, 0, 0)
        strokePaint.strokeWidth = 0.9f * density
        for (s in 1..spirals) {
            val inset = rollW * 0.16f * s
            if (inset < rollW * 0.42f) {
                canvas.drawLine(leftX + inset, yTop + density, leftX + inset, yBot - density, strokePaint)
            }
        }

        // 4. Crisp specular rim highlight around cylinder.
        strokePaint.color = Color.argb(if (palette.isDark) 42 else 64, 255, 255, 255)
        strokePaint.strokeWidth = 1f * density
        canvas.drawPath(rollPath, strokePaint)

        canvas.restore()
    }

    private fun drawUnmirroredPageBitmap(
        canvas: Canvas,
        bitmap: Bitmap,
        width: Float,
        height: Float,
        forward: Boolean,
    ) {
        srcRect.set(0, 0, bitmap.width, bitmap.height)
        if (forward) {
            canvas.drawBitmap(bitmap, srcRect, dstRect, bitmapPaint)
        } else {
            // Undo horizontal mirror so text on fromPage stays right-reading during backward tear.
            canvas.save()
            canvas.translate(width, 0f)
            canvas.scale(-1f, 1f)
            canvas.drawBitmap(bitmap, srcRect, dstRect, bitmapPaint)
            canvas.restore()
        }
    }

    private fun generateJaggedEdges(
        width: Float,
        stripY: Float,
        stripHeight: Float,
        density: Float,
        seed: Int,
    ) {
        edgeStepPx = max(2f, 3f * density)
        val count = ceil(width / edgeStepPx).toInt() + 2
        if (topEdge.size < count) {
            topEdge = FloatArray(count)
            botEdge = FloatArray(count)
        }
        edgeCount = count
        generatedWidth = width
        generatedStripY = stripY
        generatedStripHeight = stripHeight

        val half = stripHeight * 0.5f
        val topBase = stripY - half
        val botBase = stripY + half
        val ampScale = density * 0.85f

        var s = seed

        fun rand(): Float {
            s = nextSeed(s)
            return ((s ushr 8) and 0xFFFFFF) / 16777216f
        }

        val p1 = rand() * 50f
        val p2 = rand() * 50f
        val p3 = rand() * 50f
        val p4 = rand() * 50f

        for (i in 0 until count) {
            val t = i * 0.28f
            val nTop =
                (sin(t * 0.8f + p1) * 1.9f + sin(t * 2.4f + p2) * 1.15f + (rand() - 0.5f) * 2.4f) * ampScale
            val nBot =
                (sin(t * 0.75f + p3) * 1.9f + sin(t * 2.6f + p4) * 1.15f + (rand() - 0.5f) * 2.4f) * ampScale
            topEdge[i] = topBase + nTop
            botEdge[i] = botBase + nBot
        }
    }

    private fun seedFallKinematics(seed: Int) {
        var s = nextSeed(seed xor 0x5A3C91)

        fun rand(): Float {
            s = nextSeed(s)
            return ((s ushr 8) and 0xFFFFFF) / 16777216f
        }
        topVxDp = -(18f + rand() * 14f)
        topVrot = -(0.32f + rand() * 0.18f)
        botVxDp = 14f + rand() * 16f
        botVrot = 0.28f + rand() * 0.18f
        rollVxDp = -(480f + rand() * 160f)
    }

    private fun sampleEdge(
        arr: FloatArray,
        x: Float,
        width: Float,
    ): Float {
        if (edgeCount <= 0) return generatedStripY
        val clamped = x.coerceIn(0f, width)
        val idx = clamped / edgeStepPx
        val i0 = floor(idx).toInt().coerceIn(0, edgeCount - 1)
        val i1 = min(edgeCount - 1, i0 + 1)
        val f = (idx - i0).coerceIn(0f, 1f)
        return arr[i0] * (1f - f) + arr[i1] * f
    }

    private fun traceJaggedSegment(
        path: Path,
        arr: FloatArray,
        xStart: Float,
        xEnd: Float,
        reverse: Boolean,
        width: Float,
        yOffset: Float = 0f,
    ) {
        val step = edgeStepPx
        if (!reverse) {
            val iStart = max(0, ceil(xStart / step).toInt())
            val iEnd = min(edgeCount - 1, floor(xEnd / step).toInt())
            path.lineTo(xStart, sampleEdge(arr, xStart, width) + yOffset)
            for (i in iStart..iEnd) {
                path.lineTo(i * step, arr[i] + yOffset)
            }
            path.lineTo(xEnd, sampleEdge(arr, xEnd, width) + yOffset)
        } else {
            val iStart = min(edgeCount - 1, floor(xEnd / step).toInt())
            val iEnd = max(0, ceil(xStart / step).toInt())
            path.lineTo(xEnd, sampleEdge(arr, xEnd, width) + yOffset)
            for (i in iStart downTo iEnd) {
                path.lineTo(i * step, arr[i] + yOffset)
            }
            path.lineTo(xStart, sampleEdge(arr, xStart, width) + yOffset)
        }
    }

    private fun ensureDashEffect(density: Float) {
        if (kotlin.math.abs(density - lastDashDensity) > 0.01f) {
            lastDashDensity = density
            perfPaint.pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
        }
    }

    private fun ensureTextureShader(texture: Bitmap?) {
        if (texture !== lastTextureBitmap) {
            lastTextureBitmap = texture
            textureShader =
                if (texture != null && !texture.isRecycled) {
                    BitmapShader(texture, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                } else {
                    null
                }
        }
    }

    private data class TearPalette(
        val isDark: Boolean,
        val fiberRim: Int,
        val rollFront: Int,
        val rollBack: Int,
        val rollDark: Int,
        val perfLine: Int,
    )

    private fun derivePalette(
        paperBackColor: Int,
        isDark: Boolean,
    ): TearPalette {
        val r = Color.red(paperBackColor)
        val g = Color.green(paperBackColor)
        val b = Color.blue(paperBackColor)
        return if (isDark) {
            TearPalette(
                isDark = true,
                fiberRim = Color.rgb(min(255, r + 62), min(255, g + 60), min(255, b + 56)),
                rollFront = Color.rgb(min(255, r + 26), min(255, g + 26), min(255, b + 28)),
                rollBack = Color.rgb(min(255, r + 10), min(255, g + 10), min(255, b + 12)),
                rollDark = Color.rgb(max(0, r - 12), max(0, g - 12), max(0, b - 10)),
                perfLine = Color.argb(120, min(255, r + 120), min(255, g + 115), min(255, b + 105)),
            )
        } else {
            TearPalette(
                isDark = false,
                fiberRim = Color.rgb(min(255, r + 18), min(255, g + 18), min(255, b + 16)),
                rollFront = Color.rgb(max(0, r - 4), max(0, g - 4), max(0, b - 5)),
                rollBack = Color.rgb(max(0, r - 18), max(0, g - 20), max(0, b - 24)),
                rollDark = Color.rgb(max(0, r - 56), max(0, g - 60), max(0, b - 68)),
                perfLine = Color.argb(115, max(0, r - 140), max(0, g - 140), max(0, b - 140)),
            )
        }
    }

    companion object {
        private const val STRIP_HEIGHT_FRACTION = 0.088f
        private const val GRAVITY_DP_PER_SEC2 = 1950f
        private const val FALL_DURATION_VIRTUAL_SEC = 0.72f

        internal fun computeTearStripHeight(
            height: Float,
            density: Float,
        ): Float = (height * STRIP_HEIGHT_FRACTION).coerceIn(48f * density, 82f * density)

        internal fun computeTearStripY(
            curlAnchorYNorm: Float,
            height: Float,
            stripHeight: Float,
            density: Float,
        ): Float {
            val margin = stripHeight * 0.5f + 24f * density
            return (curlAnchorYNorm * height).coerceIn(margin, max(margin, height - margin))
        }

        internal data class PreviousSheetTransform(
            val translateX: Float,
            val translateY: Float,
            val scale: Float,
            val rotationDeg: Float,
            val lift: Float,
            val shadowAlpha: Float,
            val shadowDxPx: Float,
            val shadowDyPx: Float,
        )

        internal fun computePreviousSheetTransform(
            progress: Float,
            width: Float,
            height: Float,
            anchorYNorm: Float,
            density: Float,
        ): PreviousSheetTransform {
            val t = progress.coerceIn(0f, 1f)
            val remaining = 1f - t
            val lift = remaining.pow(1.45f)
            val clampedAnchorY = anchorYNorm.coerceIn(0.05f, 0.95f)
            val translateX = -width * remaining
            val translateY = -28f * density * lift * (0.4f + 0.6f * (1f - clampedAnchorY))
            val scale = 1f + 0.045f * lift
            val tiltSign = if (clampedAnchorY < 0.5f) -1f else 0.65f
            val rotationDeg = 2.6f * lift * tiltSign
            val shadowAlpha = lift.pow(0.75f).coerceIn(0f, 1f)
            val shadowDxPx = (6f + 22f * lift) * density
            val shadowDyPx = (4f + 16f * lift) * density
            return PreviousSheetTransform(
                translateX = translateX,
                translateY = translateY,
                scale = scale,
                rotationDeg = rotationDeg,
                lift = lift,
                shadowAlpha = shadowAlpha,
                shadowDxPx = shadowDxPx,
                shadowDyPx = shadowDyPx,
            )
        }

        internal fun shouldRegenerateTearGeometry(
            turnActive: Boolean,
            activeTurnId: Int,
            paramsTurnId: Int,
            generatedWidth: Float,
            width: Float,
            generatedStripHeight: Float,
            stripHeight: Float,
            generatedStripY: Float,
            stripY: Float,
            cachedForward: Boolean,
            forward: Boolean,
        ): Boolean =
            !turnActive ||
                activeTurnId != paramsTurnId ||
                generatedWidth != width ||
                kotlin.math.abs(generatedStripHeight - stripHeight) > 1f ||
                kotlin.math.abs(generatedStripY - stripY) > 1f ||
                cachedForward != forward

        private fun nextSeed(state: Int): Int {
            var x = state
            if (x == 0) x = 0x9E3779B9.toInt()
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            return x
        }

        private fun withAlpha(
            color: Int,
            alpha: Int,
        ): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
    }
}
