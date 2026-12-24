package com.linleon.reader.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import kotlin.math.roundToInt

/** A curated restrained paper-ink-mineral reading preset from the Quiet Reader palette system. */
@Immutable
data class QuietThemePreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val backgroundHex: String,
    val accentHex: String,
    val textHex: String,
    val baseSliderPos: Float,
    val inkSliderPos: Float,
)

/** A restrained mineral or botanical accent swatch for app chrome. */
@Immutable
data class MineralAccentSwatch(
    val label: String,
    val hex: String?,
    val previewColor: Color,
)

/** Single source of truth for the Quiet Reader 60-30-10 paper, ink, and mineral palette. */
object QuietReaderPalettes {
    private const val HEX_RADIX = 16
    private const val ALPHA_OPAQUE = 0xFF000000L
    private const val CHANNEL_MAX = 255f
    private const val SRGB_THRESHOLD = 0.03928
    private const val SRGB_LINEAR_DIV = 12.92
    private const val SRGB_OFFSET = 0.055
    private const val SRGB_SCALE = 1.055
    private const val SRGB_GAMMA = 2.4
    private const val LUMA_RED = 0.2126
    private const val LUMA_GREEN = 0.7152
    private const val LUMA_BLUE = 0.0722
    private const val CONTRAST_OFFSET = 0.05
    private const val LIGHT_BG_LUMA_THRESHOLD = 0.35
    private const val DARK_INK_BLEND = 0.65f
    private const val LIGHT_INK_BLEND = 0.72f

    /** Curated 6 restrained reading presets (Paper Base · Mineral Accent · Soft Ink). */
    val readingPresets: List<QuietThemePreset> =
        listOf(
            QuietThemePreset(
                id = "mist-blue",
                name = "Mist Morning",
                subtitle = "Quiet cool dawn linen",
                backgroundHex = "#EEE8DE",
                accentHex = "#AAB5BE",
                textHex = "#4A4D54",
                baseSliderPos = 0.12f,
                inkSliderPos = 0.58f,
            ),
            QuietThemePreset(
                id = "oat-ebony",
                name = "Oat Study",
                subtitle = "Warm afternoon paper & ink",
                backgroundHex = "#DCCFBE",
                accentHex = "#8C98A0",
                textHex = "#4E463E",
                baseSliderPos = 0.32f,
                inkSliderPos = 0.32f,
            ),
            QuietThemePreset(
                id = "old-paper",
                name = "Aged Paper",
                subtitle = "Classic eye-care scroll",
                backgroundHex = "#F4F0E7",
                accentHex = "#707A7D",
                textHex = "#342F2B",
                baseSliderPos = 0.04f,
                inkSliderPos = 0.10f,
            ),
            QuietThemePreset(
                id = "ink-night",
                name = "Ink Night",
                subtitle = "Low-glare deep slate",
                backgroundHex = "#2C3439",
                accentHex = "#A59E95",
                textHex = "#EFEAE2",
                baseSliderPos = 0.96f,
                inkSliderPos = 0.95f,
            ),
            QuietThemePreset(
                id = "mist-pink",
                name = "Rose Clay",
                subtitle = "Soft muted terracotta",
                backgroundHex = "#E3D7CE",
                accentHex = "#B59B94",
                textHex = "#574D49",
                baseSliderPos = 0.48f,
                inkSliderPos = 0.42f,
            ),
            QuietThemePreset(
                id = "sage-slate",
                name = "Sage Paper",
                subtitle = "Calm botanical gray",
                backgroundHex = "#F2EDE3",
                accentHex = "#8E9985",
                textHex = "#3C413E",
                baseSliderPos = 0.08f,
                inkSliderPos = 0.22f,
            ),
        )

    /** Restrained mineral & botanical accent colors for Settings and chrome controls. */
    val mineralAccents: List<MineralAccentSwatch> =
        listOf(
            MineralAccentSwatch("Mist Slate", null, Color(0xFF5E6D75)),
            MineralAccentSwatch("Cold Mist", "#707A7D", Color(0xFF707A7D)),
            MineralAccentSwatch("Sage Gray", "#7A8772", Color(0xFF7A8772)),
            MineralAccentSwatch("Clay Brown", "#8F7564", Color(0xFF8F7564)),
            MineralAccentSwatch("Dusty Rose", "#9E827C", Color(0xFF9E827C)),
            MineralAccentSwatch("Ink Slate", "#384248", Color(0xFF384248)),
            MineralAccentSwatch("Ebony", "#4E463E", Color(0xFF4E463E)),
            MineralAccentSwatch("Deep Moss", "#546356", Color(0xFF546356)),
        )

    /** Continuous gradient stops for the Paper Base restrained studio slider. */
    val paperBaseStops: List<Pair<Float, String>> =
        listOf(
            0.00f to "#F5F1E8",
            0.32f to "#DCCFBE",
            0.55f to "#D9CDBD",
            0.78f to "#C8D0D5",
            1.00f to "#283035",
        )

    /** Continuous gradient stops for the Ink Density restrained studio slider. */
    val inkDensityStops: List<Pair<Float, String>> =
        listOf(
            0.00f to "#2B2622",
            0.35f to "#4E463E",
            0.68f to "#6A6C73",
            1.00f to "#EAE4DA",
        )

    /** Curated restrained paper base swatches for quick selection. */
    val paperSwatches: List<String> =
        listOf(
            "#F5F1E8",
            "#F4F0E7",
            "#EEE8DE",
            "#F2EDE3",
            "#DCCFBE",
            "#E3D7CE",
            "#C8D0D5",
            "#384248",
            "#2C3439",
            "#242428",
            "#1F2124",
            "#000000",
        )

    /** Curated restrained ink swatches for quick selection. */
    val inkSwatches: List<String> =
        listOf(
            "#2B2622",
            "#342F2B",
            "#4E463E",
            "#3C413E",
            "#4A4D54",
            "#574D49",
            "#6A6C73",
            "#EFEAE2",
            "#EAE4DA",
            "#E2E4E8",
            "#D8D8D8",
            "#F4F0E7",
        )

    fun parseHexColor(hex: String): Color {
        val clean = hex.trim().removePrefix("#")
        val rgb = clean.toLongOrNull(HEX_RADIX) ?: 0L
        return Color(ALPHA_OPAQUE or rgb)
    }

    fun mixHexColors(
        hex1: String,
        hex2: String,
        fraction: Float,
    ): String {
        val t = fraction.coerceIn(0f, 1f)
        val c1 = parseHexColor(hex1)
        val c2 = parseHexColor(hex2)
        val r = ((c1.red + (c2.red - c1.red) * t) * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
        val g = ((c1.green + (c2.green - c1.green) * t) * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
        val b = ((c1.blue + (c2.blue - c1.blue) * t) * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
        return "#%02X%02X%02X".format(r, g, b)
    }

    fun sampleHexGradient(
        stops: List<Pair<Float, String>>,
        position: Float,
    ): String {
        if (stops.isEmpty()) return "#F4F0E7"
        val p = position.coerceIn(0f, 1f)
        for (i in 0 until stops.lastIndex) {
            val (posA, colA) = stops[i]
            val (posB, colB) = stops[i + 1]
            if (p in posA..posB) {
                val span = (posB - posA).coerceAtLeast(0.0001f)
                return mixHexColors(colA, colB, (p - posA) / span)
            }
        }
        return stops.last().second
    }

    fun relativeLuminance(color: Color): Double {
        fun channel(c: Float): Double {
            val d = c.toDouble()
            return if (d <= SRGB_THRESHOLD) {
                d / SRGB_LINEAR_DIV
            } else {
                ((d + SRGB_OFFSET) / SRGB_SCALE).pow(SRGB_GAMMA)
            }
        }
        return LUMA_RED * channel(color.red) +
            LUMA_GREEN * channel(color.green) +
            LUMA_BLUE * channel(color.blue)
    }

    fun contrastRatio(
        bgHex: String,
        fgHex: String,
    ): Double = contrastRatio(parseHexColor(bgHex), parseHexColor(fgHex))

    fun contrastRatio(
        bg: Color,
        fg: Color,
    ): Double {
        val l1 = relativeLuminance(bg)
        val l2 = relativeLuminance(fg)
        return (maxOf(l1, l2) + CONTRAST_OFFSET) / (minOf(l1, l2) + CONTRAST_OFFSET)
    }

    /** Gently nudges [currentInkHex] toward deep umber or warm paper white for WCAG comfort. */
    fun autoOptimizeInkHex(
        bgHex: String,
        currentInkHex: String,
    ): String {
        val bgLum = relativeLuminance(parseHexColor(bgHex))
        return if (bgLum > LIGHT_BG_LUMA_THRESHOLD) {
            mixHexColors(currentInkHex, "#24201C", DARK_INK_BLEND)
        } else {
            mixHexColors(currentInkHex, "#F4F0E7", LIGHT_INK_BLEND)
        }
    }

    /** Generates a harmonious restrained paper + ink pair. */
    fun randomHarmoniousPair(seedIndex: Int): Pair<String, String> {
        val bases = listOf("#F5F1E8", "#EEE8DE", "#DCCFBE", "#E3D7CE", "#F2EDE3", "#2C3439", "#292420")
        val bg = bases[Math.floorMod(seedIndex, bases.size)]
        val isDark = relativeLuminance(parseHexColor(bg)) < 0.25
        val ink = if (isDark) "#EAE4DA" else "#3A342F"
        return bg to ink
    }
}
