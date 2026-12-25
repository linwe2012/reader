package com.linleon.reader.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin image pixel processor that detects whether an imported background texture
 * is light or dark and synthesizes a comfortable reading-friendly counterpart theme variant
 * while preserving hue and subtle tactile grain.
 */
object CustomTextureProcessor {
    private const val LIGHT_LUMINANCE_THRESHOLD = 0.45f

    // Target compressed lightness bands keep both generated variants easy to read over.
    private const val DARK_MIN_L = 0.07f
    private const val DARK_MAX_L = 0.24f
    private const val DARK_SATURATION_SCALE = 0.55f

    private const val LIGHT_MIN_L = 0.85f
    private const val LIGHT_MAX_L = 0.96f
    private const val LIGHT_SATURATION_SCALE = 0.45f

    /** Returns true if the average perceptual luminance of [pixels] (ARGB ints) is >= 0.45. */
    fun isLightImage(pixels: IntArray): Boolean {
        if (pixels.isEmpty()) return true
        var sum = 0.0
        val step = max(1, pixels.size / 4096)
        var count = 0
        var i = 0
        while (i < pixels.size) {
            val argb = pixels[i]
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
            count += 1
            i += step
        }
        return (sum / count) >= LIGHT_LUMINANCE_THRESHOLD
    }

    /**
     * Synthesizes the opposite theme variant from [pixels] (ARGB ints):
     * - Light source -> warm/cool dark surface (lightness 0.07..0.24, softened saturation)
     * - Dark source -> calm light paper surface (lightness 0.85..0.96, softened saturation)
     */
    fun generateCounterpartVariant(
        pixels: IntArray,
        sourceIsLight: Boolean,
    ): IntArray {
        val out = IntArray(pixels.size)
        val hsl = FloatArray(3)
        for (i in pixels.indices) {
            val argb = pixels[i]
            val a = argb and 0xFF000000.toInt()
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            rgbToHsl(r, g, b, hsl)
            val invertedL = (1f - hsl[2]).coerceIn(0f, 1f)
            if (sourceIsLight) {
                hsl[1] = (hsl[1] * DARK_SATURATION_SCALE).coerceIn(0f, 1f)
                hsl[2] = DARK_MIN_L + invertedL * (DARK_MAX_L - DARK_MIN_L)
            } else {
                hsl[1] = (hsl[1] * LIGHT_SATURATION_SCALE).coerceIn(0f, 1f)
                hsl[2] = LIGHT_MIN_L + invertedL * (LIGHT_MAX_L - LIGHT_MIN_L)
            }
            out[i] = a or hslToRgb(hsl[0], hsl[1], hsl[2])
        }
        return out
    }

    private fun rgbToHsl(
        r: Float,
        g: Float,
        b: Float,
        out: FloatArray,
    ) {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) * 0.5f
        val s =
            if (delta == 0f) {
                0f
            } else {
                delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
            }
        val h =
            when {
                delta == 0f -> 0f
                maxC == r -> (((g - b) / delta) % 6f + 6f) % 6f
                maxC == g -> ((b - r) / delta) + 2f
                else -> ((r - g) / delta) + 4f
            } * 60f
        out[0] = h
        out[1] = s.coerceIn(0f, 1f)
        out[2] = l.coerceIn(0f, 1f)
    }

    private fun hslToRgb(
        h: Float,
        s: Float,
        l: Float,
    ): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val (r1, g1, b1) =
            when {
                h < 60f -> Triple(c, x, 0f)
                h < 120f -> Triple(x, c, 0f)
                h < 180f -> Triple(0f, c, x)
                h < 240f -> Triple(0f, x, c)
                h < 300f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }
}
