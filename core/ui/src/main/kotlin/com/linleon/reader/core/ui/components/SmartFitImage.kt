package com.linleon.reader.core.ui.components

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.linleon.reader.model.BookCoverFitMode
import com.linleon.reader.model.SmartImageFitMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private const val EDGE_CACHE_MAX_ENTRIES = 256
private const val EDGE_SAMPLE_POINTS = 32
private const val EDGE_STRIP_THICKNESS_PX = 3
private const val EDGE_INSET_MAX_PX = 2
private const val EDGE_UNIFORMITY_THRESHOLD = 0.90f
private const val EDGE_COLOR_TOLERANCE = 22
private const val EDGE_PAIR_TOLERANCE = 24
private const val BLUR_BACKDROP_ALPHA = 0.72f
private const val BLUR_BACKDROP_SCALE = 1.08f
private val BLUR_RADIUS_DP = 18.dp

/** Result of sampling the four outer edges of an image for uniform matte colors. */
data class ImageEdgeAnalysis(
    val fillColor: Color? = null,
    val topColor: Color? = null,
    val bottomColor: Color? = null,
    val leftColor: Color? = null,
    val rightColor: Color? = null,
    val uniformAllEdges: Boolean = false,
    val uniformVerticalEdges: Boolean = false,
    val uniformHorizontalEdges: Boolean = false,
) {
    val hasAnyUniformFill: Boolean
        get() = uniformAllEdges || uniformVerticalEdges || uniformHorizontalEdges
}

private data class EdgeStats(
    val isUniform: Boolean,
    val red: Int,
    val green: Int,
    val blue: Int,
) {
    fun toColor(): Color = Color(red, green, blue)

    fun isCloseTo(
        other: EdgeStats,
        tolerance: Int = EDGE_PAIR_TOLERANCE,
    ): Boolean =
        abs(red - other.red) <= tolerance &&
            abs(green - other.green) <= tolerance &&
            abs(blue - other.blue) <= tolerance
}

/**
 * Thread-safe LRU cache for [ImageEdgeAnalysis] results.
 * Call [precompute] from background import or decode threads so [SmartFitImage] gets an
 * immediate O(1) cache hit with zero main-thread pixel sampling.
 */
object ImageEdgeAnalysisCache {
    private val cache = LruCache<String, ImageEdgeAnalysis>(EDGE_CACHE_MAX_ENTRIES)

    fun get(key: String?): ImageEdgeAnalysis? = key?.takeIf { it.isNotBlank() }?.let { cache.get(it) }

    fun put(
        key: String?,
        analysis: ImageEdgeAnalysis,
    ) {
        if (!key.isNullOrBlank()) {
            cache.put(key, analysis)
        }
    }

    fun precompute(
        key: String?,
        bitmap: ImageBitmap,
    ): ImageEdgeAnalysis {
        get(key)?.let { return it }
        val result = analyzeBitmapEdges(bitmap)
        put(key, result)
        return result
    }

    fun precompute(
        key: String?,
        bitmap: Bitmap,
    ): ImageEdgeAnalysis {
        get(key)?.let { return it }
        val result = analyzeAndroidBitmapEdges(bitmap)
        put(key, result)
        return result
    }
}

private fun analyzeBitmapEdges(imageBitmap: ImageBitmap): ImageEdgeAnalysis {
    val bmp =
        runCatching { imageBitmap.asAndroidBitmap() }
            .getOrNull()
            ?: return ImageEdgeAnalysis()
    return analyzeAndroidBitmapEdges(bmp)
}

fun analyzeAndroidBitmapEdges(bmp: Bitmap): ImageEdgeAnalysis {
    if (bmp.isRecycled || bmp.width < 4 || bmp.height < 4) return ImageEdgeAnalysis()
    val readable =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
            return ImageEdgeAnalysis()
        } else {
            bmp
        }
    val w = readable.width
    val h = readable.height
    val insetX = minOf(EDGE_INSET_MAX_PX, (w / 16).coerceAtLeast(0))
    val insetY = minOf(EDGE_INSET_MAX_PX, (h / 16).coerceAtLeast(0))
    val stripX = minOf(EDGE_STRIP_THICKNESS_PX, (w - insetX * 2).coerceAtLeast(1))
    val stripY = minOf(EDGE_STRIP_THICKNESS_PX, (h - insetY * 2).coerceAtLeast(1))

    val topSamples = sampleHorizontalBand(readable, insetX, w - 1 - insetX, insetY, insetY + stripY - 1)
    val bottomSamples = sampleHorizontalBand(readable, insetX, w - 1 - insetX, h - 1 - insetY - stripY + 1, h - 1 - insetY)
    val leftSamples = sampleVerticalBand(readable, insetY, h - 1 - insetY, insetX, insetX + stripX - 1)
    val rightSamples = sampleVerticalBand(readable, insetY, h - 1 - insetY, w - 1 - insetX - stripX + 1, w - 1 - insetX)

    val top = computeEdgeStats(topSamples)
    val bottom = computeEdgeStats(bottomSamples)
    val left = computeEdgeStats(leftSamples)
    val right = computeEdgeStats(rightSamples)

    val allUniformAndClose =
        top.isUniform &&
            bottom.isUniform &&
            left.isUniform &&
            right.isUniform &&
            top.isCloseTo(bottom) &&
            top.isCloseTo(left) &&
            top.isCloseTo(right)

    if (allUniformAndClose) {
        val avgColor =
            Color(
                red = (top.red + bottom.red + left.red + right.red) / 4,
                green = (top.green + bottom.green + left.green + right.green) / 4,
                blue = (top.blue + bottom.blue + left.blue + right.blue) / 4,
            )
        return ImageEdgeAnalysis(
            fillColor = avgColor,
            topColor = top.toColor(),
            bottomColor = bottom.toColor(),
            leftColor = left.toColor(),
            rightColor = right.toColor(),
            uniformAllEdges = true,
        )
    }

    val verticalUniform = top.isUniform && bottom.isUniform
    val horizontalUniform = left.isUniform && right.isUniform
    return ImageEdgeAnalysis(
        topColor = if (top.isUniform) top.toColor() else null,
        bottomColor = if (bottom.isUniform) bottom.toColor() else null,
        leftColor = if (left.isUniform) left.toColor() else null,
        rightColor = if (right.isUniform) right.toColor() else null,
        uniformVerticalEdges = verticalUniform,
        uniformHorizontalEdges = horizontalUniform,
    )
}

private fun sampleHorizontalBand(
    bitmap: Bitmap,
    startX: Int,
    endX: Int,
    startY: Int,
    endY: Int,
): IntArray {
    val spanX = (endX - startX).coerceAtLeast(0)
    val points = minOf(EDGE_SAMPLE_POINTS, spanX + 1)
    val rows = (endY - startY + 1).coerceAtLeast(1)
    val out = IntArray(points * rows)
    var idx = 0
    for (r in 0 until rows) {
        val y = (startY + r).coerceIn(0, bitmap.height - 1)
        for (i in 0 until points) {
            val x =
                if (points <= 1) {
                    startX.coerceIn(0, bitmap.width - 1)
                } else {
                    (startX + (spanX * i) / (points - 1)).coerceIn(0, bitmap.width - 1)
                }
            out[idx++] = bitmap.getPixel(x, y)
        }
    }
    return out
}

private fun sampleVerticalBand(
    bitmap: Bitmap,
    startY: Int,
    endY: Int,
    startX: Int,
    endX: Int,
): IntArray {
    val spanY = (endY - startY).coerceAtLeast(0)
    val points = minOf(EDGE_SAMPLE_POINTS, spanY + 1)
    val cols = (endX - startX + 1).coerceAtLeast(1)
    val out = IntArray(points * cols)
    var idx = 0
    for (c in 0 until cols) {
        val x = (startX + c).coerceIn(0, bitmap.width - 1)
        for (i in 0 until points) {
            val y =
                if (points <= 1) {
                    startY.coerceIn(0, bitmap.height - 1)
                } else {
                    (startY + (spanY * i) / (points - 1)).coerceIn(0, bitmap.height - 1)
                }
            out[idx++] = bitmap.getPixel(x, y)
        }
    }
    return out
}

private fun computeEdgeStats(pixels: IntArray): EdgeStats {
    if (pixels.isEmpty()) return EdgeStats(false, 0, 0, 0)
    var sumR = 0L
    var sumG = 0L
    var sumB = 0L
    val reds = IntArray(pixels.size)
    val greens = IntArray(pixels.size)
    val blues = IntArray(pixels.size)
    for (i in pixels.indices) {
        val px = pixels[i]
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        reds[i] = r
        greens[i] = g
        blues[i] = b
    }
    reds.sort()
    greens.sort()
    blues.sort()
    val mid = pixels.size / 2
    val medR = reds[mid]
    val medG = greens[mid]
    val medB = blues[mid]

    var inliers = 0
    for (i in pixels.indices) {
        val px = pixels[i]
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        if (
            abs(r - medR) <= EDGE_COLOR_TOLERANCE &&
            abs(g - medG) <= EDGE_COLOR_TOLERANCE &&
            abs(b - medB) <= EDGE_COLOR_TOLERANCE
        ) {
            inliers++
            sumR += r
            sumG += g
            sumB += b
        }
    }
    val uniformity = inliers.toFloat() / pixels.size.toFloat()
    val isUniform = uniformity >= EDGE_UNIFORMITY_THRESHOLD && inliers > 0
    return if (inliers > 0) {
        EdgeStats(
            isUniform = isUniform,
            red = (sumR.toFloat() / inliers).roundToInt().coerceIn(0, 255),
            green = (sumG.toFloat() / inliers).roundToInt().coerceIn(0, 255),
            blue = (sumB.toFloat() / inliers).roundToInt().coerceIn(0, 255),
        )
    } else {
        EdgeStats(isUniform = false, red = medR, green = medG, blue = medB)
    }
}

/**
 * Renders [bitmap] using [fitMode] with smart gap handling:
 * - [BookCoverFitMode.AUTO]: crops when the aspect mismatch is within [maxAutoCropFraction],
 *   otherwise extends uniform edge colors/gradients, and optionally falls back to a blurred
 *   backdrop on busy photographic edges.
 * - [BookCoverFitMode.FIT]: fits cleanly over [fallbackBackgroundColor].
 * - [BookCoverFitMode.COVER]: center-crops edge-to-edge.
 * - [BookCoverFitMode.EDGE_FILL]: always fits and fills uniform edge colors when detected.
 * - [BookCoverFitMode.BLUR_FILL]: always fits over a soft blurred copy of the image.
 */
@Composable
fun SmartFitImage(
    bitmap: ImageBitmap,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fitMode: BookCoverFitMode = BookCoverFitMode.AUTO,
    fallbackBackgroundColor: Color = Color.Transparent,
    maxAutoCropFraction: Float = SmartImageFitMath.DEFAULT_AUTO_COVER_MAX_CROP_FRACTION,
    blurFallbackOnBusyEdges: Boolean = true,
    edgeCacheKey: String? = null,
    filterQuality: FilterQuality = FilterQuality.Medium,
    imageModifier: Modifier = Modifier,
) {
    val needsEdgeAnalysis = fitMode == BookCoverFitMode.AUTO || fitMode == BookCoverFitMode.EDGE_FILL
    var edgeAnalysis by remember(edgeCacheKey, bitmap, needsEdgeAnalysis) {
        mutableStateOf(
            if (needsEdgeAnalysis) {
                ImageEdgeAnalysisCache.get(edgeCacheKey) ?: ImageEdgeAnalysis()
            } else {
                ImageEdgeAnalysis()
            },
        )
    }
    LaunchedEffect(edgeCacheKey, bitmap, needsEdgeAnalysis) {
        if (!needsEdgeAnalysis) return@LaunchedEffect
        val cached = ImageEdgeAnalysisCache.get(edgeCacheKey)
        if (cached != null) {
            edgeAnalysis = cached
            return@LaunchedEffect
        }
        val computed =
            withContext(Dispatchers.Default) {
                ImageEdgeAnalysisCache.precompute(edgeCacheKey, bitmap)
            }
        edgeAnalysis = computed
    }
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val containerW = with(density) { maxWidth.toPx() }
        val containerH = with(density) { maxHeight.toPx() }
        val useCrop =
            when (fitMode) {
                BookCoverFitMode.COVER -> true
                BookCoverFitMode.AUTO -> {
                    SmartImageFitMath.shouldAutoCrop(
                        imageWidth = bitmap.width.toFloat(),
                        imageHeight = bitmap.height.toFloat(),
                        containerWidth = containerW,
                        containerHeight = containerH,
                        maxCropFraction = maxAutoCropFraction,
                    )
                }
                else -> false
            }

        if (useCrop) {
            Image(
                bitmap = bitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                filterQuality = filterQuality,
                modifier = Modifier.fillMaxSize().then(imageModifier),
            )
        } else {
            val useBlurBackdrop =
                fitMode == BookCoverFitMode.BLUR_FILL ||
                    (fitMode == BookCoverFitMode.AUTO && blurFallbackOnBusyEdges && !edgeAnalysis.hasAnyUniformFill)
            val fillColor = edgeAnalysis.fillColor
            val topColor = edgeAnalysis.topColor
            val bottomColor = edgeAnalysis.bottomColor
            val leftColor = edgeAnalysis.leftColor
            val rightColor = edgeAnalysis.rightColor
            val backgroundModifier =
                when {
                    (fitMode == BookCoverFitMode.AUTO || fitMode == BookCoverFitMode.EDGE_FILL) &&
                        edgeAnalysis.uniformAllEdges &&
                        fillColor != null -> {
                        Modifier.background(fillColor)
                    }
                    (fitMode == BookCoverFitMode.AUTO || fitMode == BookCoverFitMode.EDGE_FILL) &&
                        edgeAnalysis.uniformVerticalEdges &&
                        topColor != null &&
                        bottomColor != null -> {
                        Modifier.background(
                            Brush.verticalGradient(listOf(topColor, bottomColor)),
                        )
                    }
                    (fitMode == BookCoverFitMode.AUTO || fitMode == BookCoverFitMode.EDGE_FILL) &&
                        edgeAnalysis.uniformHorizontalEdges &&
                        leftColor != null &&
                        rightColor != null -> {
                        Modifier.background(
                            Brush.horizontalGradient(listOf(leftColor, rightColor)),
                        )
                    }
                    else -> Modifier.background(fallbackBackgroundColor)
                }

            Box(
                modifier = Modifier.fillMaxSize().then(backgroundModifier),
                contentAlignment = Alignment.Center,
            ) {
                if (useBlurBackdrop) {
                    val blurModifier =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = BLUR_BACKDROP_SCALE
                                    scaleY = BLUR_BACKDROP_SCALE
                                    alpha = BLUR_BACKDROP_ALPHA
                                }.blur(BLUR_RADIUS_DP)
                        } else {
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = BLUR_BACKDROP_SCALE
                                    scaleY = BLUR_BACKDROP_SCALE
                                    alpha = 0.28f
                                }
                        }
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Low,
                        modifier = blurModifier,
                    )
                }
                Image(
                    bitmap = bitmap,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Fit,
                    filterQuality = filterQuality,
                    modifier = Modifier.fillMaxSize().then(imageModifier),
                )
            }
        }
    }
}
