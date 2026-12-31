package com.linleon.reader.feature.reader

import android.content.Context
import android.provider.Settings
import kotlin.math.pow

internal const val DEFAULT_EDGE_BRIGHTNESS = 0.5f
internal const val MIN_EDGE_BRIGHTNESS = 0.01f
internal const val EDGE_DRAG_HEIGHT_FRACTION = 0.85f
internal const val MIN_EDGE_DRAG_RANGE_PX = 600f
internal const val PERCEPTUAL_BRIGHTNESS_GAMMA = 2.2f

/**
 * Converts a vertical edge-swipe drag delta (in pixels, where upward drag is negative) into a
 * normalized `[-1, 1]` fraction scaled to [EDGE_DRAG_HEIGHT_FRACTION] of [containerHeightPx].
 */
internal fun computeEdgeDragDelta(
    dragAmountPx: Float,
    containerHeightPx: Int,
): Float {
    val dragRangePx = (containerHeightPx.toFloat() * EDGE_DRAG_HEIGHT_FRACTION).coerceAtLeast(MIN_EDGE_DRAG_RANGE_PX)
    return -dragAmountPx / dragRangePx
}

/**
 * Applies a normalized perceptual [delta] (`-1f..1f`) to a linear screen brightness value in
 * `[minBrightness, 1f]` using a gamma curve so low/nighttime brightness adjusts smoothly with
 * finer resolution while high brightness still ramps comfortably.
 */
internal fun applyPerceptualBrightnessDelta(
    currentBrightness: Float,
    delta: Float,
    minBrightness: Float = MIN_EDGE_BRIGHTNESS,
    gamma: Float = PERCEPTUAL_BRIGHTNESS_GAMMA,
): Float {
    val safeMin = minBrightness.coerceIn(0.001f, 0.5f)
    val span = (1f - safeMin).coerceAtLeast(0.001f)
    val clampedLinear = currentBrightness.coerceIn(safeMin, 1f)
    val normalized = ((clampedLinear - safeMin) / span).coerceIn(0f, 1f)
    val perceptual = normalized.toDouble().pow(1.0 / gamma.toDouble()).toFloat()
    val nextPerceptual = (perceptual + delta).coerceIn(0f, 1f)
    val nextNormalized = nextPerceptual.toDouble().pow(gamma.toDouble()).toFloat()
    return (safeMin + span * nextNormalized).coerceIn(safeMin, 1f)
}

/**
 * Reads the device's current system screen brightness normalized to `[MIN_EDGE_BRIGHTNESS, 1f]`,
 * preferring Android 11+ `screen_brightness_float` and falling back to integer `SCREEN_BRIGHTNESS`
 * normalized by the device's configured maximum (e.g. 255 or 4095).
 */
internal fun readCurrentSystemBrightness(
    context: Context,
    fallback: Float = DEFAULT_EDGE_BRIGHTNESS,
): Float {
    val resolver = context.contentResolver
    val floatBrightness =
        runCatching {
            Settings.System.getFloat(resolver, "screen_brightness_float", -1f)
        }.getOrDefault(-1f)
    if (floatBrightness.isFinite() && floatBrightness in 0f..1f) {
        return floatBrightness.coerceIn(MIN_EDGE_BRIGHTNESS, 1f)
    }
    val rawInt =
        runCatching {
            Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        }.getOrDefault(-1)
    if (rawInt >= 0) {
        val maxResId =
            runCatching {
                context.resources.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
            }.getOrDefault(0)
        val configuredMax =
            if (maxResId != 0) {
                runCatching { context.resources.getInteger(maxResId) }.getOrDefault(255)
            } else {
                255
            }
        val effectiveMax =
            when {
                configuredMax > 0 && rawInt <= configuredMax -> configuredMax
                rawInt > 255 -> 4095
                else -> 255
            }
        return (rawInt.toFloat() / effectiveMax.toFloat()).coerceIn(MIN_EDGE_BRIGHTNESS, 1f)
    }
    return fallback.coerceIn(MIN_EDGE_BRIGHTNESS, 1f)
}
