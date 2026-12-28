package com.linleon.reader.core.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset

/** Semantic spacing scale used across all Reader screens. */
@Immutable
data class ReaderSpacing(
    val xxs: Dp = 4.dp,
    val xs: Dp = 8.dp,
    val sm: Dp = 12.dp,
    val md: Dp = 16.dp,
    val lg: Dp = 24.dp,
    val xl: Dp = 32.dp,
    val minTouchTarget: Dp = 48.dp,
)

/** Semantic accent, status, and typographic cover tokens outside the core Material 3 scheme. */
@Immutable
data class ReaderSemanticColors(
    val localBadgeBg: Color,
    val localBadgeFg: Color,
    val remoteBadgeBg: Color,
    val remoteBadgeFg: Color,
    val warningBg: Color,
    val warningFg: Color,
    val scrim: Color,
    val coverPalette: List<Pair<Color, Color>> = emptyList(),
)

/** Resolved reader surface palette (both Compose Color and canonical CSS hex). */
@Immutable
data class ReaderSurfacePalette(
    val backgroundColor: Color,
    val textColor: Color,
    val backgroundHex: String,
    val textHex: String,
    val isDark: Boolean,
)

val LocalReaderSpacing = staticCompositionLocalOf { ReaderSpacing() }

val LocalReaderIsDark = staticCompositionLocalOf { false }

val LocalReaderSemanticColors =
    staticCompositionLocalOf {
        ReaderSemanticColors(
            localBadgeBg = Color(0xFFE4EAE6),
            localBadgeFg = Color(0xFF3E5245),
            remoteBadgeBg = Color(0xFFEBE6DC),
            remoteBadgeFg = Color(0xFF5D564E),
            warningBg = Color(0xFFF0DDD9),
            warningFg = Color(0xFF8C4339),
            scrim = Color(0x8A1E1A16),
        )
    }

/**
 * Quiet Reader restrained warm paper & mineral light scheme (60% paper, 30% soft ink, 10% mineral slate).
 */
private val LightColorScheme: ColorScheme =
    lightColorScheme(
        primary = Color(0xFF5E6D75),
        onPrimary = Color(0xFFFAF7F2),
        primaryContainer = Color(0xFFE2E7EA),
        onPrimaryContainer = Color(0xFF2C3439),
        secondary = Color(0xFF6D625D),
        onSecondary = Color(0xFFFAF7F2),
        secondaryContainer = Color(0xFFE8DFD3),
        onSecondaryContainer = Color(0xFF342F2B),
        tertiary = Color(0xFF7A8772),
        onTertiary = Color(0xFFFAF7F2),
        tertiaryContainer = Color(0xFFE3E8DF),
        onTertiaryContainer = Color(0xFF353D32),
        background = Color(0xFFF4F0E8),
        onBackground = Color(0xFF2E2A26),
        surface = Color(0xFFFAF7F1),
        onSurface = Color(0xFF2E2A26),
        surfaceVariant = Color(0xFFEFEAE0),
        onSurfaceVariant = Color(0xFF6E665E),
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = Color(0xFFFAF7F1),
        surfaceContainerLow = Color(0xFFF3EEE4),
        surfaceContainer = Color(0xFFEFEAE0),
        surfaceContainerHigh = Color(0xFFEAE3D7),
        surfaceContainerHighest = Color(0xFFE3DBD0),
        outline = Color(0xFF9A9186),
        outlineVariant = Color(0xFFE0D8CA),
        inverseSurface = Color(0xFFFAF7F1),
        inverseOnSurface = Color(0xFF2E2A26),
        error = Color(0xFF9E473D),
        onError = Color(0xFFFAF7F2),
    )

/**
 * Quiet Reader Ink Night (墨青静夜) dark scheme — low-glare slate with warm paper ink.
 */
private val DarkColorScheme: ColorScheme =
    darkColorScheme(
        primary = Color(0xFFA3B1BA),
        onPrimary = Color(0xFF1D2327),
        primaryContainer = Color(0xFF354047),
        onPrimaryContainer = Color(0xFFEAE4DA),
        secondary = Color(0xFFB5ACA2),
        onSecondary = Color(0xFF221E1B),
        secondaryContainer = Color(0xFF383430),
        onSecondaryContainer = Color(0xFFEFEAE2),
        tertiary = Color(0xFFA7B39E),
        onTertiary = Color(0xFF1F241D),
        tertiaryContainer = Color(0xFF323A30),
        onTertiaryContainer = Color(0xFFE6EBE2),
        background = Color(0xFF1F2428),
        onBackground = Color(0xFFEFEAE2),
        surface = Color(0xFF262C31),
        onSurface = Color(0xFFEFEAE2),
        surfaceVariant = Color(0xFF30373D),
        onSurfaceVariant = Color(0xFFA8A198),
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = Color(0xFF1A1F23),
        surfaceContainerLow = Color(0xFF23292E),
        surfaceContainer = Color(0xFF2A3136),
        surfaceContainerHigh = Color(0xFF323A40),
        surfaceContainerHighest = Color(0xFF3B444B),
        outline = Color(0xFF63696E),
        outlineVariant = Color(0xFF394147),
        inverseSurface = Color(0xFF323A40),
        inverseOnSurface = Color(0xFFEFEAE2),
        error = Color(0xFFD98A80),
        onError = Color(0xFF2B1614),
    )

private val LightSemanticColors =
    ReaderSemanticColors(
        localBadgeBg = Color(0xFFE4EAE6),
        localBadgeFg = Color(0xFF3E5245),
        remoteBadgeBg = Color(0xFFEBE6DC),
        remoteBadgeFg = Color(0xFF5D564E),
        warningBg = Color(0xFFF0DDD9),
        warningFg = Color(0xFF8C4339),
        scrim = Color(0x8A1E1A16),
        coverPalette =
            listOf(
                Color(0xFF384248) to Color(0xFFF4F0E7),
                Color(0xFF4E463E) to Color(0xFFF4F0E7),
                Color(0xFF556058) to Color(0xFFF2EDE3),
                Color(0xFF6D5B56) to Color(0xFFF5EFEA),
                Color(0xFF535E67) to Color(0xFFEEE8DE),
            ),
    )

private val DarkSemanticColors =
    ReaderSemanticColors(
        localBadgeBg = Color(0xFF2D3A33),
        localBadgeFg = Color(0xFFB5C7B8),
        remoteBadgeBg = Color(0xFF34393E),
        remoteBadgeFg = Color(0xFFC9C3BA),
        warningBg = Color(0xFF472C2A),
        warningFg = Color(0xFFE8B0A8),
        scrim = Color(0xB3121518),
        coverPalette =
            listOf(
                Color(0xFF2C3439) to Color(0xFFEFEAE2),
                Color(0xFF3D352E) to Color(0xFFEFEAE2),
                Color(0xFF333C35) to Color(0xFFE6EBE2),
                Color(0xFF423532) to Color(0xFFF0E6E2),
                Color(0xFF303840) to Color(0xFFE4E8EC),
            ),
    )

private val ReaderCompactTypography =
    Typography(
        titleLarge =
            TextStyle(
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
            ),
        titleMedium =
            TextStyle(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        titleSmall =
            TextStyle(
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        bodyLarge =
            TextStyle(
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Normal,
            ),
        bodyMedium =
            TextStyle(
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Normal,
            ),
        bodySmall =
            TextStyle(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Normal,
            ),
        labelLarge =
            TextStyle(
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
            ),
        labelMedium =
            TextStyle(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
            ),
        labelSmall =
            TextStyle(
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.3.sp,
            ),
    )

/** Resolves reader preset and user-selected hex colors strictly through the theme layer. */
object ReaderThemeResolver {
    const val DEFAULT_LIGHT_BG_HEX = "#DCCFBE" // Oat Study default for light mode
    const val DEFAULT_LIGHT_TEXT_HEX = "#4E463E"
    private const val SEPIA_BG_HEX = "#F6EFE0"
    private const val SEPIA_TEXT_HEX = "#3D3024"
    const val DEFAULT_DARK_BG_HEX = "#211D24" // Warm Night default for dark mode
    const val DEFAULT_DARK_TEXT_HEX = "#C4B8A2"
    const val OLED_BG_HEX = "#000000"
    const val OLED_TEXT_HEX = "#D8D8D8"
    private const val HEX_RADIX = 16
    private const val ALPHA_OPAQUE = 0xFF000000L
    private const val LUMINANCE_THRESHOLD = 128

    /** Resolves the effective Light / Dark / System mode for the reader surface. */
    fun effectiveThemeMode(settings: ReaderSettings): AppThemeMode {
        settings.readerThemeMode?.let { return it }
        if (settings.followSystemTheme) return AppThemeMode.SYSTEM
        return when (settings.themePreset) {
            ReaderThemePreset.DARK_GRAY, ReaderThemePreset.OLED_TRUE_BLACK -> AppThemeMode.DARK
            ReaderThemePreset.LIGHT, ReaderThemePreset.WARM_SEPIA -> AppThemeMode.LIGHT
            ReaderThemePreset.CUSTOM ->
                if (isHexDark(settings.customBackgroundHex)) AppThemeMode.DARK else AppThemeMode.LIGHT
        }
    }

    /** Returns the remembered light-mode (background, text) hex pair. */
    fun resolvedLightPair(settings: ReaderSettings): Pair<String, String> {
        val explicitBg = settings.lightBackgroundHex?.takeIf { ReaderSettings.isValidHexColor(it) }
        val explicitFg = settings.lightTextHex?.takeIf { ReaderSettings.isValidHexColor(it) }
        val bg =
            explicitBg
                ?: when (settings.themePreset) {
                    ReaderThemePreset.WARM_SEPIA -> SEPIA_BG_HEX
                    ReaderThemePreset.CUSTOM ->
                        settings.customBackgroundHex
                            .takeIf { ReaderSettings.isValidHexColor(it) && !isHexDark(it) }
                            ?: DEFAULT_LIGHT_BG_HEX
                    else -> DEFAULT_LIGHT_BG_HEX
                }
        val rawFg =
            explicitFg
                ?: when (settings.themePreset) {
                    ReaderThemePreset.WARM_SEPIA -> SEPIA_TEXT_HEX
                    ReaderThemePreset.CUSTOM ->
                        if (bg.equals(settings.customBackgroundHex, ignoreCase = true)) {
                            settings.customTextHex
                        } else {
                            DEFAULT_LIGHT_TEXT_HEX
                        }
                    else -> DEFAULT_LIGHT_TEXT_HEX
                }
        val normalizedBg = ReaderSettings.normalizeHexColor(bg, DEFAULT_LIGHT_BG_HEX)
        val normalizedFg = ReaderSettings.normalizeHexColor(rawFg, DEFAULT_LIGHT_TEXT_HEX)
        val safeFg =
            if (explicitFg != null) {
                normalizedFg
            } else if (!isHexDark(normalizedFg)) {
                DEFAULT_LIGHT_TEXT_HEX
            } else {
                normalizedFg
            }
        return normalizedBg to safeFg
    }

    /** Returns the remembered dark-mode (background, text) hex pair. */
    fun resolvedDarkPair(settings: ReaderSettings): Pair<String, String> {
        val explicitBg = settings.darkBackgroundHex?.takeIf { ReaderSettings.isValidHexColor(it) }
        val explicitFg = settings.darkTextHex?.takeIf { ReaderSettings.isValidHexColor(it) }
        val bg =
            explicitBg
                ?: when (settings.themePreset) {
                    ReaderThemePreset.OLED_TRUE_BLACK -> OLED_BG_HEX
                    ReaderThemePreset.CUSTOM ->
                        settings.customBackgroundHex
                            .takeIf { ReaderSettings.isValidHexColor(it) && isHexDark(it) }
                            ?: DEFAULT_DARK_BG_HEX
                    else -> DEFAULT_DARK_BG_HEX
                }
        val rawFg =
            explicitFg
                ?: when (settings.themePreset) {
                    ReaderThemePreset.OLED_TRUE_BLACK -> OLED_TEXT_HEX
                    ReaderThemePreset.CUSTOM ->
                        if (bg.equals(settings.customBackgroundHex, ignoreCase = true)) {
                            settings.customTextHex
                        } else {
                            DEFAULT_DARK_TEXT_HEX
                        }
                    else -> DEFAULT_DARK_TEXT_HEX
                }
        val normalizedBg = ReaderSettings.normalizeHexColor(bg, DEFAULT_DARK_BG_HEX)
        val normalizedFg = ReaderSettings.normalizeHexColor(rawFg, DEFAULT_DARK_TEXT_HEX)
        val safeFg =
            if (explicitFg != null) {
                normalizedFg
            } else if (isHexDark(normalizedFg)) {
                DEFAULT_DARK_TEXT_HEX
            } else {
                normalizedFg
            }
        return normalizedBg to safeFg
    }

    fun resolve(
        settings: ReaderSettings,
        systemIsDark: Boolean = false,
    ): ReaderSurfacePalette {
        val explicitMode = settings.readerThemeMode
        val (bgHex, textHex, isDark) =
            if (explicitMode != null) {
                val wantDark =
                    when (explicitMode) {
                        AppThemeMode.DARK -> true
                        AppThemeMode.LIGHT -> false
                        AppThemeMode.SYSTEM -> systemIsDark
                    }
                val (bg, fg) = if (wantDark) resolvedDarkPair(settings) else resolvedLightPair(settings)
                Triple(bg, fg, wantDark)
            } else if (settings.followSystemTheme) {
                val (bg, fg) =
                    if (systemIsDark) {
                        val darkBg =
                            settings.darkBackgroundHex
                                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                                ?.uppercase()
                                ?: DEFAULT_DARK_BG_HEX
                        val darkFg =
                            settings.darkTextHex
                                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                                ?.uppercase()
                                ?: DEFAULT_DARK_TEXT_HEX
                        darkBg to darkFg
                    } else {
                        val lightBg =
                            settings.lightBackgroundHex
                                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                                ?.uppercase()
                                ?: DEFAULT_LIGHT_BG_HEX
                        val lightFg =
                            settings.lightTextHex
                                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                                ?.uppercase()
                                ?: DEFAULT_LIGHT_TEXT_HEX
                        lightBg to lightFg
                    }
                Triple(bg, fg, systemIsDark)
            } else {
                when (settings.themePreset) {
                    ReaderThemePreset.LIGHT -> Triple(DEFAULT_LIGHT_BG_HEX, DEFAULT_LIGHT_TEXT_HEX, false)
                    ReaderThemePreset.WARM_SEPIA -> Triple(SEPIA_BG_HEX, SEPIA_TEXT_HEX, false)
                    ReaderThemePreset.DARK_GRAY -> Triple(DEFAULT_DARK_BG_HEX, DEFAULT_DARK_TEXT_HEX, true)
                    ReaderThemePreset.OLED_TRUE_BLACK -> Triple(OLED_BG_HEX, OLED_TEXT_HEX, true)
                    ReaderThemePreset.CUSTOM -> {
                        val bg = ReaderSettings.normalizeHexColor(settings.customBackgroundHex, DEFAULT_LIGHT_BG_HEX)
                        val rawFg = ReaderSettings.normalizeHexColor(settings.customTextHex, DEFAULT_LIGHT_TEXT_HEX)
                        val bgDark = isHexDark(bg)
                        val fg =
                            if (bgDark == isHexDark(rawFg)) {
                                if (bgDark) DEFAULT_DARK_TEXT_HEX else DEFAULT_LIGHT_TEXT_HEX
                            } else {
                                rawFg
                            }
                        Triple(bg, fg, bgDark)
                    }
                }
            }
        val effectiveBgHex =
            if (isDark && settings.oledPureBlack) OLED_BG_HEX else bgHex
        return ReaderSurfacePalette(
            backgroundColor = parseHexColor(effectiveBgHex),
            textColor = parseHexColor(textHex),
            backgroundHex = effectiveBgHex,
            textHex = textHex,
            isDark = isDark,
        )
    }

    private fun parseHexColor(hex: String): Color {
        val clean = hex.removePrefix("#")
        val rgb = clean.toLongOrNull(HEX_RADIX) ?: 0L
        return Color(ALPHA_OPAQUE or rgb)
    }

    fun isHexDark(hex: String): Boolean {
        val clean = hex.removePrefix("#")
        val rgb = clean.toIntOrNull(HEX_RADIX) ?: return false
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val luma = (299 * r + 587 * g + 114 * b) / 1000
        return luma < LUMINANCE_THRESHOLD
    }
}

private val OledDarkColorScheme: ColorScheme =
    DarkColorScheme.copy(
        background = Color(0xFF000000),
        surface = Color(0xFF000000),
        surfaceVariant = Color(0xFF141414),
        surfaceContainerLowest = Color(0xFF000000),
        surfaceContainerLow = Color(0xFF0A0A0A),
        surfaceContainer = Color(0xFF111111),
        surfaceContainerHigh = Color(0xFF181818),
        surfaceContainerHighest = Color(0xFF222222),
        outline = Color(0xFF525252),
        outlineVariant = Color(0xFF242424),
        inverseSurface = Color(0xFF181818),
    )

@Composable
fun ReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    oledBlack: Boolean = false,
    accentColorHex: String? = null,
    extraDimAlpha: Float = 0f,
    nightWarmthLevel: Float = 0f,
    content: @Composable () -> Unit,
) {
    val baseColorScheme =
        when {
            darkTheme && oledBlack -> OledDarkColorScheme
            darkTheme -> DarkColorScheme
            else -> LightColorScheme
        }
    val colorScheme =
        if (accentColorHex != null && ReaderSettings.isValidHexColor(accentColorHex)) {
            applyAccentColor(baseColorScheme, accentColorHex, darkTheme)
        } else {
            baseColorScheme
        }
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors
    val clampedDimAlpha = extraDimAlpha.coerceIn(0f, ReaderSettings.MAX_EXTRA_DIM_LEVEL)
    val clampedWarmth = nightWarmthLevel.coerceIn(0f, ReaderSettings.MAX_NIGHT_WARMTH_LEVEL)
    val warmthTint = if (darkTheme) Color(0xFFFF9828) else Color(0xFFFFB450)
    val warmthAlpha = if (darkTheme) clampedWarmth * 0.22f else clampedWarmth * 0.38f
    CompositionLocalProvider(
        LocalReaderSpacing provides ReaderSpacing(),
        LocalReaderSemanticColors provides semanticColors,
        LocalReaderIsDark provides darkTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ReaderCompactTypography,
        ) {
            Box {
                content()
                if (clampedDimAlpha > 0f) {
                    Box(
                        modifier =
                            Modifier
                                .matchParentSize()
                                .background(Color.Black.copy(alpha = clampedDimAlpha)),
                    )
                }
                if (warmthAlpha > 0f) {
                    Box(
                        modifier =
                            Modifier
                                .matchParentSize()
                                .background(warmthTint.copy(alpha = warmthAlpha)),
                    )
                }
            }
        }
    }
}

private fun applyAccentColor(
    base: ColorScheme,
    hex: String,
    darkTheme: Boolean,
): ColorScheme {
    val clean = hex.trim().removePrefix("#")
    val rgb = clean.toLongOrNull(16) ?: return base
    val raw = Color(0xFF000000L or rgb)
    val luma = 0.299f * raw.red + 0.587f * raw.green + 0.114f * raw.blue
    val primary =
        if (darkTheme && luma < 0.35f) {
            // Gently lift very dark custom accents on dark surfaces so icons/text stay crisp.
            Color(
                red = (raw.red * 0.55f + 0.45f).coerceIn(0f, 1f),
                green = (raw.green * 0.55f + 0.45f).coerceIn(0f, 1f),
                blue = (raw.blue * 0.55f + 0.45f).coerceIn(0f, 1f),
            )
        } else {
            raw
        }
    val primaryLuma = 0.299f * primary.red + 0.587f * primary.green + 0.114f * primary.blue
    val onPrimary = if (primaryLuma > 0.55f) Color(0xFF1F2428) else Color(0xFFFAF7F2)
    val container =
        if (darkTheme) {
            Color(
                red = primary.red * 0.26f + 0.12f,
                green = primary.green * 0.26f + 0.14f,
                blue = primary.blue * 0.26f + 0.16f,
            )
        } else {
            Color(
                red = primary.red * 0.16f + 0.82f,
                green = primary.green * 0.16f + 0.80f,
                blue = primary.blue * 0.16f + 0.77f,
            )
        }
    val onContainer = if (darkTheme) Color(0xFFEFEAE2) else Color(0xFF2E2A26)
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
    )
}
