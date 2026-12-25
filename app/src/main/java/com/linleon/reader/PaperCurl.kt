package com.linleon.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withMatrix
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Computes a smooth C1 bell curve (0 -> 1 -> 0) for the inward paper curl on close.
 * Starts at exact zero, peaks before the rotating cover occludes the page, and settles by mid-close.
 */
private fun paperCurlAmount(
    v: Float,
    peakAt: Float = PAPER_CURL_PEAK_V,
    endAt: Float = PAPER_CURL_END_V,
): Float {
    if (v <= 0f || v >= endAt) return 0f
    return if (v < peakAt) {
        val u = (v / peakAt).coerceIn(0f, 1f)
        sin(u * (PI * 0.5)).toFloat()
    } else {
        val u = ((v - peakAt) / (endAt - peakAt)).coerceIn(0f, 1f)
        0.5f * (1f + cos(u * PI).toFloat())
    }
}

/**
 * Deforms live reader content visually into a curved paper sheet anchored at the left spine
 * while the free right edge curls inward under the closing rigid cover.
 *
 * Records the live subtree ONCE per frame into a reusable Compose GraphicsLayer (RenderNode)
 * and replays it across clipped perspective-warped vertical strips with zero recomposition
 * and zero bitmap readbacks.
 */
@Composable
internal fun Modifier.paperCurlEffect(
    paperColor: Color,
    isDark: Boolean,
    closingProgress: () -> Float,
    spine: Boolean,
): Modifier {
    val pageLayer = rememberGraphicsLayer()
    val srcPoints = remember { FloatArray(8) }
    val dstPoints = remember { FloatArray(8) }
    val edgeX = remember { FloatArray(PAPER_CURL_STRIP_COUNT + 1) }
    val edgeZ = remember { FloatArray(PAPER_CURL_STRIP_COUNT + 1) }
    val edgeAngle = remember { FloatArray(PAPER_CURL_STRIP_COUNT + 1) }
    val stripMatrix = remember { android.graphics.Matrix() }
    val edgePath = remember { Path() }
    val colorScheme = MaterialTheme.colorScheme
    val underPaperBase =
        remember(paperColor, isDark, colorScheme.scrim) {
            lerp(paperColor, colorScheme.scrim, if (isDark) 0.28f else 0.08f)
        }
    val edgeShadowColor = colorScheme.scrim
    val shadeColor =
        remember(paperColor, isDark, colorScheme.scrim) {
            lerp(paperColor, colorScheme.scrim, if (isDark) 0.78f else 0.72f)
        }
    val highlightColor =
        remember(paperColor, isDark, colorScheme.onSurface, colorScheme.surface) {
            if (isDark) {
                lerp(paperColor, colorScheme.onSurface, 0.14f)
            } else {
                lerp(paperColor, colorScheme.surface, 0.85f)
            }
        }
    val paperEdgeLight =
        remember(paperColor, isDark, colorScheme.onSurface, colorScheme.surface) {
            if (isDark) {
                lerp(paperColor, colorScheme.onSurface, 0.10f)
            } else {
                lerp(paperColor, colorScheme.surface, 0.35f)
            }
        }
    val paperEdgeDark =
        remember(paperColor, isDark, colorScheme.scrim) {
            lerp(paperColor, colorScheme.scrim, if (isDark) 0.35f else 0.18f)
        }

    return this.drawWithContent {
        val curl =
            if (spine) {
                paperCurlAmount(
                    closingProgress(),
                    SPINE_PAPER_CURL_PEAK_T,
                    SPINE_PAPER_CURL_END_T,
                )
            } else {
                paperCurlAmount(closingProgress())
            }
        if (curl <= PAPER_CURL_MIN_THRESHOLD || size.width < 16f || size.height < 16f) {
            drawContent()
            return@drawWithContent
        }

        val w = size.width
        val h = size.height
        val stripCount = PAPER_CURL_STRIP_COUNT
        val ds = w / stripCount
        val maxAngle = curl * PAPER_CURL_MAX_ANGLE_RAD

        // Record the opaque page content once into a reusable GPU layer.
        pageLayer.record {
            drawRect(color = paperColor)
            this@drawWithContent.drawContent()
        }

        // Compute progressive curved profile anchored flat at the left spine (u = 0).
        var accX = 0f
        var accZ = 0f
        edgeX[0] = 0f
        edgeZ[0] = 0f
        edgeAngle[0] = 0f
        for (i in 1..stripCount) {
            val uMid = (i - 0.5f) / stripCount
            val angleMid = maxAngle * uMid.pow(PAPER_CURL_EXPONENT)
            accX += ds * cos(angleMid)
            accZ += ds * sin(angleMid)
            edgeX[i] = accX
            edgeZ[i] = accZ
            val uEnd = i.toFloat() / stripCount
            edgeAngle[i] = maxAngle * uEnd.pow(PAPER_CURL_EXPONENT)
        }

        val freeX = edgeX[stripCount].coerceAtMost(w)

        // Draw receding under-page / page-stack backing so zero gaps ever appear behind the curled edge.
        drawRect(color = underPaperBase, topLeft = Offset.Zero, size = Size(w, h))
        val stackShadowStart = (freeX - ds * 4.5f).coerceAtLeast(0f)
        drawRect(
            brush =
                Brush.horizontalGradient(
                    colors =
                        listOf(
                            Color.Transparent,
                            edgeShadowColor.copy(alpha = (if (isDark) 0.56f else 0.30f) * curl),
                            edgeShadowColor.copy(alpha = (if (isDark) 0.38f else 0.16f) * curl),
                        ),
                    startX = stackShadowStart,
                    endX = w,
                ),
            topLeft = Offset(stackShadowStart, 0f),
            size = Size((w - stackShadowStart).coerceAtLeast(1f), h),
        )

        val nativeCanvas = drawContext.canvas.nativeCanvas
        val overlap = PAPER_CURL_STRIP_OVERLAP_PX

        // Replay the single recorded GraphicsLayer across clipped vertical strips with shading & highlights.
        for (i in 0 until stripCount) {
            val u0 = i.toFloat() / stripCount
            val u1 = (i + 1).toFloat() / stripCount
            val uMid = 0.5f * (u0 + u1)
            val srcX0 = u0 * w
            val srcX1 = u1 * w
            val clipRight = if (i < stripCount - 1) (srcX1 + overlap).coerceAtMost(w) else w

            // Gentle inward vertical bow keeps 100% of the curved sheet inside [0, H] without harsh clipping.
            val bow0 = (edgeZ[i] / w) * h * PAPER_CURL_VERTICAL_BOW_FACTOR
            val bow1 = (edgeZ[i + 1] / w) * h * PAPER_CURL_VERTICAL_BOW_FACTOR

            // Subtle diagonal lead toward the bottom corner mimics natural hand/air curl.
            val lead0 = u0.pow(1.8f) * w * PAPER_CURL_DIAGONAL_LEAD * curl
            val lead1 = u1.pow(1.8f) * w * PAPER_CURL_DIAGONAL_LEAD * curl

            val dstX0Top = edgeX[i]
            val dstX0Bot = (edgeX[i] - lead0).coerceAtLeast(0f)
            val dstX1Top = edgeX[i + 1]
            val dstX1Bot = (edgeX[i + 1] - lead1).coerceAtLeast(0f)

            srcPoints[0] = srcX0
            srcPoints[1] = 0f
            srcPoints[2] = srcX1
            srcPoints[3] = 0f
            srcPoints[4] = srcX1
            srcPoints[5] = h
            srcPoints[6] = srcX0
            srcPoints[7] = h

            dstPoints[0] = dstX0Top
            dstPoints[1] = bow0
            dstPoints[2] = dstX1Top
            dstPoints[3] = bow1
            dstPoints[4] = dstX1Bot
            dstPoints[5] = h - bow1
            dstPoints[6] = dstX0Bot
            dstPoints[7] = h - bow0

            val ok = stripMatrix.setPolyToPoly(srcPoints, 0, dstPoints, 0, 4)
            if (!ok) continue

            val angleMid = 0.5f * (edgeAngle[i] + edgeAngle[i + 1])
            val slopeShade = ((1f - cos(angleMid * 1.15f)) * (if (isDark) 0.58f else 0.42f)).coerceIn(0f, 0.42f)
            val crestPhase = ((uMid - 0.28f) / 0.52f).coerceIn(0f, 1f)
            val crestGlow = sin(crestPhase * PI).toFloat().pow(2) * curl * (if (isDark) 0.05f else 0.12f)

            nativeCanvas.withMatrix(stripMatrix) {
                clipRect(left = srcX0, top = 0f, right = clipRight, bottom = h) {
                    drawLayer(pageLayer)
                    if (slopeShade > 0.004f) {
                        drawRect(
                            color = shadeColor.copy(alpha = slopeShade),
                            topLeft = Offset(srcX0, 0f),
                            size = Size((clipRight - srcX0).coerceAtLeast(1f), h),
                        )
                    }
                    if (crestGlow > 0.004f) {
                        drawRect(
                            color = highlightColor.copy(alpha = crestGlow),
                            topLeft = Offset(srcX0, 0f),
                            size = Size((clipRight - srcX0).coerceAtLeast(1f), h),
                        )
                    }
                }
            }
        }

        // Draw beveled curved paper edge along the lifted free right border.
        val edgeThicknessPx = (2.5.dp.toPx() + 3.dp.toPx() * curl)
        val freeBow = (edgeZ[stripCount] / w) * h * PAPER_CURL_VERTICAL_BOW_FACTOR
        val freeLead = w * PAPER_CURL_DIAGONAL_LEAD * curl
        val topX = edgeX[stripCount]
        val botX = (edgeX[stripCount] - freeLead).coerceAtLeast(0f)
        edgePath.reset()
        edgePath.moveTo(topX, freeBow)
        edgePath.lineTo((topX + edgeThicknessPx).coerceAtMost(w), freeBow + 1.dp.toPx() * curl)
        edgePath.lineTo((botX + edgeThicknessPx).coerceAtMost(w), h - freeBow - 1.dp.toPx() * curl)
        edgePath.lineTo(botX, h - freeBow)
        edgePath.close()
        drawPath(
            path = edgePath,
            brush =
                Brush.horizontalGradient(
                    colors = listOf(paperEdgeLight, paperEdgeDark),
                    startX = topX.coerceAtMost(botX),
                    endX = (topX.coerceAtLeast(botX) + edgeThicknessPx).coerceAtMost(w),
                ),
            alpha = curl.coerceIn(0f, 1f),
        )
    }
}

private const val PAPER_CURL_STRIP_COUNT = 20
private const val PAPER_CURL_MAX_ANGLE_RAD = 1.04f
private const val PAPER_CURL_EXPONENT = 1.6f
private const val PAPER_CURL_VERTICAL_BOW_FACTOR = 0.115f
private const val PAPER_CURL_DIAGONAL_LEAD = 0.036f
private const val PAPER_CURL_STRIP_OVERLAP_PX = 1.5f
private const val PAPER_CURL_MIN_THRESHOLD = 0.004f
private const val PAPER_CURL_PEAK_V = 0.20f
private const val PAPER_CURL_END_V = 0.54f
private const val SPINE_PAPER_CURL_PEAK_T = 0.14f
private const val SPINE_PAPER_CURL_END_T = 0.38f
