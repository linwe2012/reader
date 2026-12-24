package com.linleon.reader.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
            localBadgeBg = Color(0xFFE8F0FE),
            localBadgeFg = Color(0xFF1D4ED8),
            remoteBadgeBg = Color(0xFFF3F4F6),
            remoteBadgeFg = Color(0xFF4B5563),
            warningBg = Color(0xFFFEE2E2),
            warningFg = Color(0xFFB91C1C),
            scrim = Color(0x8A000000),
        )
    }

private val LightColorScheme: ColorScheme =
    lightColorScheme(
        primary = Color(0xFF2563EB),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDCE7FF),
        onPrimaryContainer = Color(0xFF102A63),
        secondary = Color(0xFF52525E),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE8E8EE),
        onSecondaryContainer = Color(0xFF1F1F26),
        background = Color(0xFFF7F7F9),
        onBackground = Color(0xFF18181B),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF18181B),
        surfaceVariant = Color(0xFFECECF0),
        onSurfaceVariant = Color(0xFF62626B),
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF4F4F7),
        surfaceContainer = Color(0xFFEFEFF3),
        surfaceContainerHigh = Color(0xFFE9E9EE),
        surfaceContainerHighest = Color(0xFFE2E2E8),
        outline = Color(0xFFA1A1AA),
        outlineVariant = Color(0xFFDFDFE5),
    )

private val DarkColorScheme: ColorScheme =
    darkColorScheme(
        primary = Color(0xFF6CA0FF),
        onPrimary = Color(0xFF0B1F42),
        primaryContainer = Color(0xFF1E3254),
        onPrimaryContainer = Color(0xFFD8E6FF),
        secondary = Color(0xFFB8B8C7),
        onSecondary = Color(0xFF1D1D24),
        secondaryContainer = Color(0xFF2C2C35),
        onSecondaryContainer = Color(0xFFE8E8EF),
        background = Color(0xFF111113),
        onBackground = Color(0xFFF2F2F5),
        surface = Color(0xFF1A1A1E),
        onSurface = Color(0xFFF2F2F5),
        surfaceVariant = Color(0xFF25252B),
        onSurfaceVariant = Color(0xFF9A9AA6),
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = Color(0xFF0C0C0E),
        surfaceContainerLow = Color(0xFF16161A),
        surfaceContainer = Color(0xFF1C1C21),
        surfaceContainerHigh = Color(0xFF232329),
        surfaceContainerHighest = Color(0xFF2C2C33),
        outline = Color(0xFF555562),
        outlineVariant = Color(0xFF2F2F38),
    )

private val LightSemanticColors =
    ReaderSemanticColors(
        localBadgeBg = Color(0xFFE8F0FE),
        localBadgeFg = Color(0xFF1D4ED8),
        remoteBadgeBg = Color(0xFFF3F4F6),
        remoteBadgeFg = Color(0xFF4B5563),
        warningBg = Color(0xFFFEE2E2),
        warningFg = Color(0xFFB91C1C),
        scrim = Color(0x8A000000),
        coverPalette =
            listOf(
                Color(0xFF1E3A5F) to Color(0xFFEEF4FC),
                Color(0xFF5B3A42) to Color(0xFFFBF0F2),
                Color(0xFF2F3447) to Color(0xFFF0F2F7),
                Color(0xFF4A4358) to Color(0xFFF5F2F9),
                Color(0xFF3E4652) to Color(0xFFF2F4F7),
            ),
    )

private val DarkSemanticColors =
    ReaderSemanticColors(
        localBadgeBg = Color(0xFF1E2B44),
        localBadgeFg = Color(0xFFA6C8FF),
        remoteBadgeBg = Color(0xFF2A2A32),
        remoteBadgeFg = Color(0xFFD1D1DC),
        warningBg = Color(0xFF441D20),
        warningFg = Color(0xFFFFB4AB),
        scrim = Color(0xB3000000),
        coverPalette =
            listOf(
                Color(0xFF1E2E4A) to Color(0xFFDCE8FC),
                Color(0xFF3E2830) to Color(0xFFF4DFE4),
                Color(0xFF282B3A) to Color(0xFFE2E5F0),
                Color(0xFF332D42) to Color(0xFFEAE4F5),
                Color(0xFF2B2F36) to Color(0xFFE4E7EC),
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
    private const val LIGHT_BG_HEX = "#FFFFFF"
    private const val LIGHT_TEXT_HEX = "#1A1A1A"
    private const val SEPIA_BG_HEX = "#F6EFE0"
    private const val SEPIA_TEXT_HEX = "#3D3024"
    private const val DARK_GRAY_BG_HEX = "#1F2124"
    private const val DARK_GRAY_TEXT_HEX = "#E2E4E8"
    private const val OLED_BG_HEX = "#000000"
    private const val OLED_TEXT_HEX = "#D8D8D8"
    private const val HEX_RADIX = 16
    private const val ALPHA_OPAQUE = 0xFF000000L
    private const val LUMINANCE_THRESHOLD = 128

    fun resolve(
        settings: ReaderSettings,
        systemIsDark: Boolean = false,
    ): ReaderSurfacePalette {
        val effectivePreset =
            if (settings.followSystemTheme) {
                if (systemIsDark) ReaderThemePreset.DARK_GRAY else ReaderThemePreset.LIGHT
            } else {
                settings.themePreset
            }
        val (bgHex, textHex, isDark) =
            when (effectivePreset) {
                ReaderThemePreset.LIGHT -> Triple(LIGHT_BG_HEX, LIGHT_TEXT_HEX, false)
                ReaderThemePreset.WARM_SEPIA -> Triple(SEPIA_BG_HEX, SEPIA_TEXT_HEX, false)
                ReaderThemePreset.DARK_GRAY -> Triple(DARK_GRAY_BG_HEX, DARK_GRAY_TEXT_HEX, true)
                ReaderThemePreset.OLED_TRUE_BLACK -> Triple(OLED_BG_HEX, OLED_TEXT_HEX, true)
                ReaderThemePreset.CUSTOM -> {
                    val bg = ReaderSettings.normalizeHexColor(settings.customBackgroundHex, LIGHT_BG_HEX)
                    val rawFg = ReaderSettings.normalizeHexColor(settings.customTextHex, LIGHT_TEXT_HEX)
                    val bgDark = isHexDark(bg)
                    // Guarantee readable contrast if custom foreground matches background luminance.
                    val fg = if (bgDark == isHexDark(rawFg)) (if (bgDark) DARK_GRAY_TEXT_HEX else LIGHT_TEXT_HEX) else rawFg
                    Triple(bg, fg, bgDark)
                }
            }
        return ReaderSurfacePalette(
            backgroundColor = parseHexColor(bgHex),
            textColor = parseHexColor(textHex),
            backgroundHex = bgHex,
            textHex = textHex,
            isDark = isDark,
        )
    }

    private fun parseHexColor(hex: String): Color {
        val clean = hex.removePrefix("#")
        val rgb = clean.toLongOrNull(HEX_RADIX) ?: 0L
        return Color(ALPHA_OPAQUE or rgb)
    }

    private fun isHexDark(hex: String): Boolean {
        val clean = hex.removePrefix("#")
        val rgb = clean.toIntOrNull(HEX_RADIX) ?: return false
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val luma = (299 * r + 587 * g + 114 * b) / 1000
        return luma < LUMINANCE_THRESHOLD
    }
}

@Composable
fun ReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accentColorHex: String? = null,
    content: @Composable () -> Unit,
) {
    val baseColorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val colorScheme =
        if (accentColorHex != null && ReaderSettings.isValidHexColor(accentColorHex)) {
            applyAccentColor(baseColorScheme, accentColorHex, darkTheme)
        } else {
            baseColorScheme
        }
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors
    CompositionLocalProvider(
        LocalReaderSpacing provides ReaderSpacing(),
        LocalReaderSemanticColors provides semanticColors,
        LocalReaderIsDark provides darkTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ReaderCompactTypography,
            content = content,
        )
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
    val onPrimary = if (primaryLuma > 0.55f) Color(0xFF111113) else Color(0xFFFFFFFF)
    val container =
        if (darkTheme) {
            Color(
                red = primary.red * 0.28f + 0.08f,
                green = primary.green * 0.28f + 0.08f,
                blue = primary.blue * 0.28f + 0.08f,
            )
        } else {
            Color(
                red = primary.red * 0.16f + 0.84f,
                green = primary.green * 0.16f + 0.84f,
                blue = primary.blue * 0.16f + 0.84f,
            )
        }
    val onContainer = if (darkTheme) Color(0xFFF2F2F5) else Color(0xFF18181B)
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
    )
}
