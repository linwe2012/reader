package com.linleon.reader.feature.reader.style

import androidx.compose.ui.graphics.Color
import com.linleon.reader.model.PublisherColorMode
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Maps EPUB/CSS publisher colors to display-ready Compose colors according to [PublisherColorMode],
 * using OKLCH perceptual color space and WCAG 2.1 contrast guarantees.
 */
internal object PublisherColorMapper {
    private const val ACHROMATIC_CHROMA_THRESHOLD = 0.035
    private const val DARK_INK_LIGHTNESS_THRESHOLD = 0.35
    private const val MIN_CHROMATIC_CONTRAST = 4.5
    private const val MIN_LARGE_CHROMATIC_CONTRAST = 3.0
    private const val MIN_GRAY_CONTRAST = 4.0
    private const val MIN_LARGE_GRAY_CONTRAST = 3.0
    private const val MAX_DARK_MODE_CHROMA = 0.19
    private const val GAMUT_EPS = 0.0005

    internal data class Oklch(
        val l: Double,
        val c: Double,
        val h: Double,
    )

    fun mapTextColor(
        rawArgb: Int,
        mode: PublisherColorMode,
        backgroundColor: Color,
        defaultTextColor: Color,
        isDarkTheme: Boolean,
        isLargeText: Boolean = false,
    ): Color {
        if (rawArgb == 0 || mode == PublisherColorMode.OFF) return Color.Unspecified
        val alpha = ((rawArgb ushr 24) and 0xFF) / 255f
        if (alpha <= 0f) return Color.Unspecified
        if (mode == PublisherColorMode.ORIGINAL) return Color(rawArgb)

        val src = argbToOklch(rawArgb)
        val bgLum = relativeLuminance(backgroundColor)
        val bgOklch = colorToOklch(backgroundColor)
        val inkOklch = colorToOklch(defaultTextColor)
        val minGrayContrast = if (isLargeText) MIN_LARGE_GRAY_CONTRAST else MIN_GRAY_CONTRAST
        val minChromaticContrast = if (isLargeText) MIN_LARGE_CHROMATIC_CONTRAST else MIN_CHROMATIC_CONTRAST

        // Near-achromatic dark colors (e.g. #000, #222, #333) are almost always body ink defaults.
        if (src.c < ACHROMATIC_CHROMA_THRESHOLD && src.l <= DARK_INK_LIGHTNESS_THRESHOLD) {
            return if (alpha >= 0.99f) {
                Color.Unspecified
            } else {
                defaultTextColor.copy(alpha = (alpha * defaultTextColor.alpha).coerceIn(0f, 1f))
            }
        }

        // Near-achromatic mid/light grays (captions, secondary text).
        if (src.c < ACHROMATIC_CHROMA_THRESHOLD) {
            val initialL =
                if (isDarkTheme) {
                    (1.0 - src.l).coerceIn((bgOklch.l + 0.32).coerceAtMost(inkOklch.l), inkOklch.l)
                } else {
                    src.l.coerceIn(0.18, 0.65)
                }
            val targetC = min(src.c, 0.015)
            val resolvedL =
                enforceContrast(
                    initialL = initialL,
                    chroma = targetC,
                    hue = src.h,
                    bgLum = bgLum,
                    isDarkTheme = isDarkTheme,
                    minContrast = minGrayContrast,
                )
            return oklchToColor(resolvedL, targetC, src.h, alpha)
        }

        // Chromatic colors: preserve OKLCH hue while adapting lightness/chroma for readability.
        if (!isDarkTheme) {
            val srcLum = relativeLuminance(Color(rawArgb))
            if (contrastRatio(srcLum, bgLum) >= minChromaticContrast) {
                return Color(rawArgb)
            }
            val resolvedL =
                enforceContrast(
                    initialL = src.l,
                    chroma = src.c,
                    hue = src.h,
                    bgLum = bgLum,
                    isDarkTheme = false,
                    minContrast = minChromaticContrast,
                )
            return oklchToColor(resolvedL, src.c, src.h, alpha)
        }

        // Dark mode chromatic adaptation: monotonic lift that preserves relative hierarchy
        // between bright and subdued publisher colors, letting enforceContrast guarantee WCAG AA.
        val liftedL =
            if (src.l >= 0.66) {
                src.l.coerceAtMost(0.90)
            } else {
                max(src.l, (0.44 + src.l * 0.33).coerceIn(0.55, 0.68))
            }
        val cappedC = min(src.c, MAX_DARK_MODE_CHROMA)
        val resolvedL =
            enforceContrast(
                initialL = liftedL,
                chroma = cappedC,
                hue = src.h,
                bgLum = bgLum,
                isDarkTheme = true,
                minContrast = minChromaticContrast,
            )
        return oklchToColor(resolvedL, cappedC, src.h, alpha)
    }

    fun mapContainerColor(
        rawArgb: Int,
        mode: PublisherColorMode,
        pageBackground: Color,
        isDarkTheme: Boolean,
        isBorder: Boolean,
    ): Color {
        if (rawArgb == 0 || mode == PublisherColorMode.OFF) return Color.Unspecified
        val alpha = ((rawArgb ushr 24) and 0xFF) / 255f
        if (alpha <= 0f) return Color.Unspecified
        if (mode == PublisherColorMode.ORIGINAL || !isDarkTheme) return Color(rawArgb)

        val src = argbToOklch(rawArgb)
        val bgOklch = colorToOklch(pageBackground)

        return if (isBorder) {
            val targetL = (bgOklch.l + 0.22 + (1.0 - src.l) * 0.15).coerceIn(0.32, 0.65)
            val targetC = min(src.c, 0.12)
            oklchToColor(targetL, targetC, src.h, alpha)
        } else {
            val targetL =
                if (src.l > 0.45) {
                    (bgOklch.l + 0.06 + (1.0 - src.l) * 0.12).coerceIn(bgOklch.l + 0.04, 0.30)
                } else {
                    src.l.coerceIn(bgOklch.l + 0.03, 0.30)
                }
            val targetC = min(src.c, 0.08)
            oklchToColor(targetL, targetC, src.h, alpha)
        }
    }

    internal fun contrastRatio(
        colorA: Color,
        colorB: Color,
    ): Double = contrastRatio(relativeLuminance(colorA), relativeLuminance(colorB))

    internal fun contrastRatio(
        lumA: Double,
        lumB: Double,
    ): Double {
        val hi = max(lumA, lumB)
        val lo = min(lumA, lumB)
        return (hi + 0.05) / (lo + 0.05)
    }

    internal fun relativeLuminance(color: Color): Double {
        val r = srgbToLinear(color.red.toDouble())
        val g = srgbToLinear(color.green.toDouble())
        val b = srgbToLinear(color.blue.toDouble())
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    internal fun argbToOklch(argb: Int): Oklch {
        val r = ((argb ushr 16) and 0xFF) / 255.0
        val g = ((argb ushr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return srgbToOklch(r, g, b)
    }

    internal fun colorToOklch(color: Color): Oklch = srgbToOklch(color.red.toDouble(), color.green.toDouble(), color.blue.toDouble())

    private fun enforceContrast(
        initialL: Double,
        chroma: Double,
        hue: Double,
        bgLum: Double,
        isDarkTheme: Boolean,
        minContrast: Double,
    ): Double {
        val initialColor = oklchToColor(initialL, chroma, hue, 1f)
        if (contrastRatio(relativeLuminance(initialColor), bgLum) >= minContrast) {
            return initialL
        }
        return if (isDarkTheme) {
            var lo = initialL
            var hi = 0.97
            repeat(12) {
                val mid = (lo + hi) * 0.5
                val lum = relativeLuminance(oklchToColor(mid, chroma, hue, 1f))
                if (contrastRatio(lum, bgLum) >= minContrast) {
                    hi = mid
                } else {
                    lo = mid
                }
            }
            hi
        } else {
            var lo = 0.14
            var hi = initialL
            repeat(12) {
                val mid = (lo + hi) * 0.5
                val lum = relativeLuminance(oklchToColor(mid, chroma, hue, 1f))
                if (contrastRatio(lum, bgLum) >= minContrast) {
                    lo = mid
                } else {
                    hi = mid
                }
            }
            lo
        }
    }

    private fun srgbToOklch(
        rSrgb: Double,
        gSrgb: Double,
        bSrgb: Double,
    ): Oklch {
        val r = srgbToLinear(rSrgb)
        val g = srgbToLinear(gSrgb)
        val b = srgbToLinear(bSrgb)

        val l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b
        val m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b
        val s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b

        val lCbrt = cbrt(l)
        val mCbrt = cbrt(m)
        val sCbrt = cbrt(s)

        val okL = 0.2104542553 * lCbrt + 0.7936177850 * mCbrt - 0.0040720468 * sCbrt
        val okA = 1.9779984951 * lCbrt - 2.4285922050 * mCbrt + 0.4505937099 * sCbrt
        val okB = 0.0259040371 * lCbrt + 0.7827717662 * mCbrt - 0.8086757660 * sCbrt

        val c = hypot(okA, okB)
        val h = atan2(okB, okA)
        return Oklch(okL, c, h)
    }

    internal fun oklchToColor(
        l: Double,
        c: Double,
        h: Double,
        alpha: Float = 1f,
    ): Color {
        val clampedL = l.coerceIn(0.0, 1.0)
        val cosH = cos(h)
        val sinH = sin(h)

        var linR: Double
        var linG: Double
        var linB: Double

        fun evalLinear(chroma: Double): Triple<Double, Double, Double> {
            val a = chroma * cosH
            val b = chroma * sinH
            val lCbrt = clampedL + 0.3963377774 * a + 0.2158037573 * b
            val mCbrt = clampedL - 0.1055613458 * a - 0.0638541728 * b
            val sCbrt = clampedL - 0.0894841775 * a - 1.2914855480 * b

            val l3 = lCbrt * lCbrt * lCbrt
            val m3 = mCbrt * mCbrt * mCbrt
            val s3 = sCbrt * sCbrt * sCbrt

            val r = 4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3
            val g = -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3
            val bVal = -0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3
            return Triple(r, g, bVal)
        }

        val initial = evalLinear(c)
        if (isInGamut(initial.first, initial.second, initial.third)) {
            linR = initial.first
            linG = initial.second
            linB = initial.third
        } else {
            var lo = 0.0
            var hi = c
            repeat(14) {
                val mid = (lo + hi) * 0.5
                val cand = evalLinear(mid)
                if (isInGamut(cand.first, cand.second, cand.third)) {
                    lo = mid
                } else {
                    hi = mid
                }
            }
            val clamped = evalLinear(lo)
            linR = clamped.first
            linG = clamped.second
            linB = clamped.third
        }

        return Color(
            red = linearToSrgb(linR).toFloat(),
            green = linearToSrgb(linG).toFloat(),
            blue = linearToSrgb(linB).toFloat(),
            alpha = alpha.coerceIn(0f, 1f),
        )
    }

    private fun isInGamut(
        r: Double,
        g: Double,
        b: Double,
    ): Boolean =
        r in -GAMUT_EPS..(1.0 + GAMUT_EPS) &&
            g in -GAMUT_EPS..(1.0 + GAMUT_EPS) &&
            b in -GAMUT_EPS..(1.0 + GAMUT_EPS)

    private fun srgbToLinear(c: Double): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun linearToSrgb(c: Double): Double {
        val clamped = c.coerceIn(0.0, 1.0)
        return if (clamped <= 0.0031308) {
            12.92 * clamped
        } else {
            1.055 * clamped.pow(1.0 / 2.4) - 0.055
        }
    }
}
