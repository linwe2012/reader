package com.linleon.reader.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.linleon.reader.core.ui.R
import com.linleon.reader.model.BackgroundTexture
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
    val recommendedTexture: BackgroundTexture? = null,
    val lightBackgroundHex: String = backgroundHex,
    val lightAccentHex: String = accentHex,
    val lightTextHex: String = textHex,
    val darkBackgroundHex: String = backgroundHex,
    val darkAccentHex: String = accentHex,
    val darkTextHex: String = textHex,
) {
    fun backgroundHexFor(dark: Boolean): String = if (dark) darkBackgroundHex else lightBackgroundHex

    fun textHexFor(dark: Boolean): String = if (dark) darkTextHex else lightTextHex

    fun accentHexFor(dark: Boolean): String = if (dark) darkAccentHex else lightAccentHex
}

/** A restrained mineral or botanical accent swatch for app chrome. */
@Immutable
data class MineralAccentSwatch(
    val label: String,
    val hex: String?,
    val previewColor: Color,
)

/**
 * Harmonized semantic chrome colors derived directly from the active reading (bg, ink, accent).
 * Used across the Reader overlay, unified 3-tab bottom drawer, Voice panel, and Theme Studio.
 */
@Immutable
data class QuietChromeTokens(
    val bg: Color,
    val surface: Color,
    val card: Color,
    val groupBg: Color,
    val ink: Color,
    val inkMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val border: Color,
    val borderSubtle: Color,
    val isDark: Boolean,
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
    private const val DARK_CHROME_LUMA_THRESHOLD = 0.24
    private const val DARK_INK_BLEND = 0.65f
    private const val LIGHT_INK_BLEND = 0.72f
    private const val DEFAULT_ACCENT_HEX = "#8C98A0"

    /** Curated restrained reading presets (Paper Base · Mineral Accent · Soft Ink) with paired Light & Dark variants. */
    val readingPresets: List<QuietThemePreset> =
        listOf(
            QuietThemePreset(
                id = "oat-ebony",
                name = "Oat Study",
                subtitle = "Warm afternoon paper & ebony ink", // i18n-ignore // i18n-ignore
                backgroundHex = "#DCCFBE",
                accentHex = "#8C98A0",
                textHex = "#4E463E",
                baseSliderPos = 0.36f,
                inkSliderPos = 0.56f,
                darkBackgroundHex = "#241F1A",
                darkAccentHex = "#B29A78",
                darkTextHex = "#D2C6B4",
            ),
            QuietThemePreset(
                id = "mist-blue",
                name = "Mist Morning",
                subtitle = "Clear linen white & cool mist blue", // i18n-ignore // i18n-ignore
                backgroundHex = "#EEE8DE",
                accentHex = "#AAB5BE",
                textHex = "#484B52",
                baseSliderPos = 0.18f,
                inkSliderPos = 0.52f,
                darkBackgroundHex = "#1E2429",
                darkAccentHex = "#8FA3B2",
                darkTextHex = "#D6DCE2",
            ),
            QuietThemePreset(
                id = "old-paper",
                name = "Aged Paper",
                subtitle = "Classic archival paper & slate accent", // i18n-ignore // i18n-ignore
                backgroundHex = "#F4F0E7",
                accentHex = "#707A7D",
                textHex = "#342F2B",
                baseSliderPos = 0.04f,
                inkSliderPos = 0.28f,
                darkBackgroundHex = "#201E1B",
                darkAccentHex = "#939C9E",
                darkTextHex = "#DDD7CC",
            ),
            QuietThemePreset(
                id = "warm-night",
                name = "Warm Night",
                subtitle = "Muted dusk plum & soft lavender ink", // i18n-ignore // i18n-ignore
                backgroundHex = "#211D24",
                accentHex = "#A493B0",
                textHex = "#DAD2DF",
                baseSliderPos = 0.98f,
                inkSliderPos = 0.62f,
                recommendedTexture = BackgroundTexture.PAPER_GRAIN,
                lightBackgroundHex = "#EFEBF1",
                lightAccentHex = "#7E6E8A",
                lightTextHex = "#3E3645",
            ),
            QuietThemePreset(
                id = "ink-night",
                name = "Ink Night",
                subtitle = "Low-blue-light deep ink slate", // i18n-ignore // i18n-ignore
                backgroundHex = "#2B3338",
                accentHex = "#8C98A0",
                textHex = "#E6E0D6",
                baseSliderPos = 0.86f,
                inkSliderPos = 0.32f,
                lightBackgroundHex = "#E9ECEF",
                lightAccentHex = "#6F7E88",
                lightTextHex = "#333C42",
            ),
            QuietThemePreset(
                id = "mist-pink",
                name = "Rose Clay",
                subtitle = "Soft sandstone & muted cocoa", // i18n-ignore // i18n-ignore
                backgroundHex = "#EAE2DC",
                accentHex = "#C8B7B2",
                textHex = "#574E4A",
                baseSliderPos = 0.44f,
                inkSliderPos = 0.64f,
                darkBackgroundHex = "#251E1E",
                darkAccentHex = "#BFA6A0",
                darkTextHex = "#DFD3CF",
            ),
            QuietThemePreset(
                id = "sage-slate",
                name = "Sage Paper",
                subtitle = "Calm botanical sage & charcoal", // i18n-ignore // i18n-ignore
                backgroundHex = "#F2EDE3",
                accentHex = "#829285",
                textHex = "#363B34",
                baseSliderPos = 0.08f,
                inkSliderPos = 0.30f,
                darkBackgroundHex = "#1D231E",
                darkAccentHex = "#8EA392",
                darkTextHex = "#D4DDD5",
            ),
        )

    /** Restrained mineral & botanical accent colors for Settings and chrome controls. */
    val mineralAccents: List<MineralAccentSwatch> =
        listOf(
            MineralAccentSwatch("Mist Slate", null, Color(0xFF8C98A0)),
            MineralAccentSwatch("Cold Mist", "#AAB5BE", Color(0xFFAAB5BE)),
            MineralAccentSwatch("Slate Tile", "#707A7D", Color(0xFF707A7D)),
            MineralAccentSwatch("Sage Gray", "#9CA394", Color(0xFF9CA394)),
            MineralAccentSwatch("Dusty Rose", "#C8B7B2", Color(0xFFC8B7B2)),
            MineralAccentSwatch("Clay Brown", "#8F7564", Color(0xFF8F7564)),
            MineralAccentSwatch("Ink Slate", "#384248", Color(0xFF384248)),
            MineralAccentSwatch("Deep Moss", "#546356", Color(0xFF546356)),
        )

    /** Continuous gradient stops for the Paper Base restrained studio slider. */
    val paperBaseStops: List<Pair<Float, String>> =
        listOf(
            0.00f to "#F5F1E8",
            0.18f to "#EEE8DE",
            0.36f to "#DCCFBE",
            0.54f to "#C8B7B2",
            0.70f to "#9CA394",
            0.86f to "#2B3338",
            1.00f to "#211D24",
        )

    /** Continuous gradient stops for the Light-mode Paper Base slider. */
    val paperLightStops: List<Pair<Float, String>> =
        listOf(
            0.00f to "#FFFFFF",
            0.25f to "#F5F1E8",
            0.50f to "#EEE8DE",
            0.75f to "#DCCFBE",
            1.00f to "#C8B7B2",
        )

    /** Continuous gradient stops for the Dark-mode Paper Base slider. */
    val paperDarkStops: List<Pair<Float, String>> =
        listOf(
            0.00f to "#343B40",
            0.35f to "#241F1A",
            0.68f to "#1A1918",
            1.00f to "#0F0F0F",
        )

    /** Continuous gradient stops for the Ink Density slider on light paper. */
    val inkLightStops: List<Pair<Float, String>> =
        listOf(
            0.00f to "#2B2724",
            0.28f to "#342F2B",
            0.56f to "#4E463E",
            0.82f to "#6A6C73",
            1.00f to "#8A8680",
        )

    /** Continuous gradient stops for the Ink Density slider on dark paper. */
    val inkDarkStops: List<Pair<Float, String>> =
        listOf(
            0.00f to "#EFE7D8",
            0.35f to "#DCD1BC",
            0.65f to "#C4B8A2",
            1.00f to "#9E9381",
        )

    /** Continuous gradient stops for the Mineral Accent slider. */
    val accentStops: List<Pair<Float, String>> =
        listOf(
            0.00f to "#AAB5BE",
            0.25f to "#8C98A0",
            0.45f to "#707A7D",
            0.65f to "#9CA394",
            0.84f to "#C8B7B2",
            1.00f to "#8F7564",
        )

    /** Backward-compatible alias for light ink stops. */
    val inkDensityStops: List<Pair<Float, String>> = inkLightStops

    /** Derives harmonized UI chrome tokens from any reading paper, ink, and mineral accent. */
    fun deriveChrome(
        bgHex: String,
        inkHex: String,
        accentHex: String? = null,
    ): QuietChromeTokens {
        val bg = parseHexColor(bgHex)
        val ink = parseHexColor(inkHex)
        val accent = parseHexColor(accentHex?.takeIf { it.isNotBlank() } ?: DEFAULT_ACCENT_HEX)
        return deriveChrome(bg = bg, ink = ink, accent = accent)
    }

    /** Derives harmonized UI chrome tokens from Compose [Color] values. */
    fun deriveChrome(
        bg: Color,
        ink: Color,
        accent: Color = parseHexColor(DEFAULT_ACCENT_HEX),
    ): QuietChromeTokens {
        val isDark = relativeLuminance(bg) < DARK_CHROME_LUMA_THRESHOLD
        val surface = if (isDark) mixColor(bg, Color.White, 0.07f) else mixColor(bg, Color.White, 0.44f)
        val card = if (isDark) mixColor(bg, Color.White, 0.11f) else mixColor(bg, Color.White, 0.62f)
        val groupBg = if (isDark) Color(0x0BFFFFFF) else Color(0x0A342F2B)
        val inkMuted = mixColor(ink, bg, 0.38f)
        val accentSoft = accent.copy(alpha = if (isDark) 0.24f else 0.15f)
        val border = if (isDark) Color(0x1AF4F0E7) else Color(0x17342F2B)
        val borderSubtle = if (isDark) Color(0x0EF4F0E7) else Color(0x0E342F2B)
        return QuietChromeTokens(
            bg = bg,
            surface = surface,
            card = card,
            groupBg = groupBg,
            ink = ink,
            inkMuted = inkMuted,
            accent = accent,
            accentSoft = accentSoft,
            border = border,
            borderSubtle = borderSubtle,
            isDark = isDark,
        )
    }

    fun parseHexColor(hex: String): Color {
        val clean = hex.trim().removePrefix("#")
        val rgb = clean.toLongOrNull(HEX_RADIX) ?: 0L
        return Color(ALPHA_OPAQUE or rgb)
    }

    fun mixColor(
        c1: Color,
        c2: Color,
        fraction: Float,
    ): Color {
        val t = fraction.coerceIn(0f, 1f)
        return Color(
            red = (c1.red + (c2.red - c1.red) * t).coerceIn(0f, 1f),
            green = (c1.green + (c2.green - c1.green) * t).coerceIn(0f, 1f),
            blue = (c1.blue + (c2.blue - c1.blue) * t).coerceIn(0f, 1f),
            alpha = (c1.alpha + (c2.alpha - c1.alpha) * t).coerceIn(0f, 1f),
        )
    }

    fun mixHexColors(
        hex1: String,
        hex2: String,
        fraction: Float,
    ): String {
        val mixed = mixColor(parseHexColor(hex1), parseHexColor(hex2), fraction)
        val r = (mixed.red * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
        val g = (mixed.green * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
        val b = (mixed.blue * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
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

    /** Finds the approximate slider position [0..1] whose sampled color is closest to [targetHex]. */
    fun estimateSliderPosition(
        stops: List<Pair<Float, String>>,
        targetHex: String,
    ): Float {
        val target = parseHexColor(targetHex)
        var bestPos = 0.35f
        var bestDist = Float.MAX_VALUE
        val samples = 40
        for (i in 0..samples) {
            val pos = i / samples.toFloat()
            val sampled = parseHexColor(sampleHexGradient(stops, pos))
            val dr = sampled.red - target.red
            val dg = sampled.green - target.green
            val db = sampled.blue - target.blue
            val dist = dr * dr + dg * dg + db * db
            if (dist < bestDist) {
                bestDist = dist
                bestPos = pos
            }
        }
        return bestPos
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

    private const val PAPER_LIGHT_MAX_L = 0.99f
    private const val PAPER_LIGHT_MIN_L = 0.72f
    private const val PAPER_DARK_MAX_L = 0.26f
    private const val PAPER_DARK_MIN_L = 0.03f
    private const val PAPER_DARK_TAPER_L = 0.06f
    private const val WARM_PAPER_HUE_DEG = 34f
    private const val COOL_PAPER_HUE_DEG = 208f
    private const val PAPER_LIGHT_MAX_WARM_SAT = 0.36f
    private const val PAPER_LIGHT_MAX_COOL_SAT = 0.28f
    private const val PAPER_DARK_MAX_WARM_SAT = 0.30f
    private const val PAPER_DARK_MAX_COOL_SAT = 0.26f
    private const val PAPER_STOP_COUNT = 4

    /**
     * Adjusts paper lightness along [position] in `0f..1f` (`0f` = lighter, `1f` = darker) while
     * preserving the hue and saturation of [anchorHex].
     */
    fun adjustPaperLightness(
        anchorHex: String,
        position: Float,
        isDark: Boolean,
    ): String {
        val (h, s, _) = rgbToHsl(parseHexColor(anchorHex))
        val p = position.coerceIn(0f, 1f)
        val maxL = if (isDark) PAPER_DARK_MAX_L else PAPER_LIGHT_MAX_L
        val minL = if (isDark) PAPER_DARK_MIN_L else PAPER_LIGHT_MIN_L
        val targetL = maxL + (minL - maxL) * p
        val adjustedS =
            if (isDark && targetL < PAPER_DARK_TAPER_L) {
                s * ((targetL - PAPER_DARK_MIN_L) / (PAPER_DARK_TAPER_L - PAPER_DARK_MIN_L)).coerceIn(0f, 1f)
            } else {
                s
            }
        return hslToHex(h, adjustedS, targetL)
    }

    /** Estimates the [adjustPaperLightness] slider position (`0f` = lighter, `1f` = darker) for [hex]. */
    fun estimatePaperLightness(
        hex: String,
        isDark: Boolean,
    ): Float {
        val (_, _, l) = rgbToHsl(parseHexColor(hex))
        val maxL = if (isDark) PAPER_DARK_MAX_L else PAPER_LIGHT_MAX_L
        val minL = if (isDark) PAPER_DARK_MIN_L else PAPER_LIGHT_MIN_L
        val span = (maxL - minL).coerceAtLeast(0.0001f)
        return ((maxL - l) / span).coerceIn(0f, 1f)
    }

    /** Builds hue-preserving gradient stops for the Paper Base (lightness) slider anchored on [anchorHex]. */
    fun paperLightnessStopsFor(
        anchorHex: String,
        isDark: Boolean,
    ): List<Pair<Float, String>> =
        (0..PAPER_STOP_COUNT).map { idx ->
            val pos = idx / PAPER_STOP_COUNT.toFloat()
            pos to adjustPaperLightness(anchorHex, pos, isDark)
        }

    /**
     * Adjusts paper color temperature along [position] in `0f..1f` (`0f` = cool slate, `0.5f` = neutral,
     * `1f` = warm oat/sepia) while preserving the HSL lightness of [anchorHex].
     */
    fun adjustPaperWarmth(
        anchorHex: String,
        position: Float,
        isDark: Boolean,
    ): String {
        val (_, _, l) = rgbToHsl(parseHexColor(anchorHex))
        val signed = ((position.coerceIn(0f, 1f) - 0.5f) * 2f).coerceIn(-1f, 1f)
        val maxWarm = if (isDark) PAPER_DARK_MAX_WARM_SAT else PAPER_LIGHT_MAX_WARM_SAT
        val maxCool = if (isDark) PAPER_DARK_MAX_COOL_SAT else PAPER_LIGHT_MAX_COOL_SAT
        val targetH = if (signed >= 0f) WARM_PAPER_HUE_DEG else COOL_PAPER_HUE_DEG
        val targetS = if (signed >= 0f) signed * maxWarm else (-signed) * maxCool
        return hslToHex(targetH, targetS, l)
    }

    /** Estimates the [adjustPaperWarmth] slider position (`0f` = cool, `0.5f` = neutral, `1f` = warm). */
    fun estimatePaperWarmth(
        hex: String,
        isDark: Boolean,
    ): Float {
        val color = parseHexColor(hex)
        val (_, s, _) = rgbToHsl(color)
        if (s < 0.005f) return 0.5f
        val rbDelta = color.red - color.blue
        val maxSat =
            if (rbDelta >= 0f) {
                if (isDark) PAPER_DARK_MAX_WARM_SAT else PAPER_LIGHT_MAX_WARM_SAT
            } else {
                if (isDark) PAPER_DARK_MAX_COOL_SAT else PAPER_LIGHT_MAX_COOL_SAT
            }
        val sign =
            when {
                rbDelta > 0.002f -> 1f
                rbDelta < -0.002f -> -1f
                else -> 0f
            }
        val normalized = (s / maxSat).coerceIn(0f, 1f)
        return (0.5f + sign * normalized * 0.5f).coerceIn(0f, 1f)
    }

    /** Builds Cool → Neutral → Warm gradient stops at the current lightness of [anchorHex]. */
    fun paperWarmthStopsFor(
        anchorHex: String,
        isDark: Boolean,
    ): List<Pair<Float, String>> =
        (0..PAPER_STOP_COUNT).map { idx ->
            val pos = idx / PAPER_STOP_COUNT.toFloat()
            pos to adjustPaperWarmth(anchorHex, pos, isDark)
        }

    private fun rgbToHsl(color: Color): FloatArray {
        val r = color.red.coerceIn(0f, 1f)
        val g = color.green.coerceIn(0f, 1f)
        val b = color.blue.coerceIn(0f, 1f)
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val l = (max + min) / 2f
        val s =
            if (delta < 0.0001f) {
                0f
            } else {
                delta / (1f - kotlin.math.abs(2f * l - 1f)).coerceAtLeast(0.0001f)
            }
        val h =
            when {
                delta < 0.0001f -> 0f
                max == r -> 60f * (((g - b) / delta) % 6f)
                max == g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    private fun hslToHex(
        hueDeg: Float,
        saturation: Float,
        lightness: Float,
    ): String {
        val h = ((hueDeg % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)
        val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
        val x = c * (1f - kotlin.math.abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) =
            when {
                h < 60f -> Triple(c, x, 0f)
                h < 120f -> Triple(x, c, 0f)
                h < 180f -> Triple(0f, c, x)
                h < 240f -> Triple(0f, x, c)
                h < 300f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
        val r = ((r1 + m) * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * CHANNEL_MAX).roundToInt().coerceIn(0, 255)
        return "#%02X%02X%02X".format(r, g, b)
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
}

/** Localized display name for a curated [QuietThemePreset]. */
@Composable
fun QuietThemePreset.localizedName(): String =
    when (id) {
        "oat-ebony" -> stringResource(R.string.theme_preset_oat_ebony_name)
        "mist-blue" -> stringResource(R.string.theme_preset_mist_blue_name)
        "old-paper" -> stringResource(R.string.theme_preset_old_paper_name)
        "warm-night" -> stringResource(R.string.theme_preset_warm_night_name)
        "ink-night" -> stringResource(R.string.theme_preset_ink_night_name)
        "mist-pink" -> stringResource(R.string.theme_preset_mist_pink_name)
        "sage-slate" -> stringResource(R.string.theme_preset_sage_slate_name)
        else -> name
    }

/** Localized subtitle for a curated [QuietThemePreset]. */
@Composable
fun QuietThemePreset.localizedSubtitle(): String =
    when (id) {
        "oat-ebony" -> stringResource(R.string.theme_preset_oat_ebony_sub)
        "mist-blue" -> stringResource(R.string.theme_preset_mist_blue_sub)
        "old-paper" -> stringResource(R.string.theme_preset_old_paper_sub)
        "warm-night" -> stringResource(R.string.theme_preset_warm_night_sub)
        "ink-night" -> stringResource(R.string.theme_preset_ink_night_sub)
        "mist-pink" -> stringResource(R.string.theme_preset_mist_pink_sub)
        "sage-slate" -> stringResource(R.string.theme_preset_sage_slate_sub)
        else -> subtitle
    }

/** Localized label for a [BackgroundTexture] option. */
@Composable
fun BackgroundTexture.localizedLabel(): String =
    when (this) {
        BackgroundTexture.NONE -> stringResource(R.string.texture_none)
        BackgroundTexture.PAPER_GRAIN -> stringResource(R.string.texture_paper_grain)
        BackgroundTexture.WASHI -> stringResource(R.string.texture_washi)
        BackgroundTexture.COTTON -> stringResource(R.string.texture_cotton)
        BackgroundTexture.LAID -> stringResource(R.string.texture_laid)
        BackgroundTexture.NEWSPRINT -> stringResource(R.string.texture_newsprint)
        BackgroundTexture.KRAFT -> stringResource(R.string.texture_kraft)
        BackgroundTexture.LINEN -> stringResource(R.string.texture_linen)
        BackgroundTexture.PARCHMENT_VIGNETTE -> stringResource(R.string.texture_parchment_vignette)
        BackgroundTexture.RULED -> stringResource(R.string.texture_ruled)
        BackgroundTexture.DOT_GRID -> stringResource(R.string.texture_dot_grid)
        BackgroundTexture.CUSTOM -> stringResource(R.string.theme_studio_tab_custom)
    }
