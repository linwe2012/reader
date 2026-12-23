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

val LocalReaderSemanticColors =
    staticCompositionLocalOf {
        ReaderSemanticColors(
            localBadgeBg = Color(0xFFE0F2F4),
            localBadgeFg = Color(0xFF0E5A63),
            remoteBadgeBg = Color(0xFFFBEEDC),
            remoteBadgeFg = Color(0xFF8C4E00),
            warningBg = Color(0xFFFCE8E6),
            warningFg = Color(0xFFA62B1F),
            scrim = Color(0x99000000),
        )
    }

private val LightColorScheme: ColorScheme =
    lightColorScheme(
        primary = Color(0xFF0E5A63),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD3ECEF),
        onPrimaryContainer = Color(0xFF062C31),
        secondary = Color(0xFFB57214),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFFBEAD2),
        onSecondaryContainer = Color(0xFF472900),
        background = Color(0xFFF7F4EE),
        onBackground = Color(0xFF1A2026),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1A2026),
        surfaceVariant = Color(0xFFEDE8DF),
        onSurfaceVariant = Color(0xFF555E67),
        outline = Color(0xFF8C867B),
        outlineVariant = Color(0xFFDCD6C9),
    )

private val DarkColorScheme: ColorScheme =
    darkColorScheme(
        primary = Color(0xFF69C5CF),
        onPrimary = Color(0xFF042D33),
        primaryContainer = Color(0xFF14464E),
        onPrimaryContainer = Color(0xFFC2EFF4),
        secondary = Color(0xFFE8B454),
        onSecondary = Color(0xFF3A2400),
        secondaryContainer = Color(0xFF4A3512),
        onSecondaryContainer = Color(0xFFF8DFAA),
        background = Color(0xFF0F151A),
        onBackground = Color(0xFFEAEEF2),
        surface = Color(0xFF151E25),
        onSurface = Color(0xFFEAEEF2),
        surfaceVariant = Color(0xFF1F2B35),
        onSurfaceVariant = Color(0xFFAAB6C2),
        outline = Color(0xFF546473),
        outlineVariant = Color(0xFF283642),
    )

private val LightSemanticColors =
    ReaderSemanticColors(
        localBadgeBg = Color(0xFFE0F2F4),
        localBadgeFg = Color(0xFF0E5A63),
        remoteBadgeBg = Color(0xFFFBEEDC),
        remoteBadgeFg = Color(0xFF8C4E00),
        warningBg = Color(0xFFFCE8E6),
        warningFg = Color(0xFFA62B1F),
        scrim = Color(0x8A000000),
        coverPalette =
            listOf(
                Color(0xFF1B4D54) to Color(0xFFEAF5F6),
                Color(0xFF6A3D2F) to Color(0xFFFBF1EC),
                Color(0xFF2C3E57) to Color(0xFFEEF2F8),
                Color(0xFF4A5335) to Color(0xFFF2F4EB),
                Color(0xFF5A3B5C) to Color(0xFFF6EFF7),
            ),
    )

private val DarkSemanticColors =
    ReaderSemanticColors(
        localBadgeBg = Color(0xFF143C42),
        localBadgeFg = Color(0xFF9EE2E9),
        remoteBadgeBg = Color(0xFF453013),
        remoteBadgeFg = Color(0xFFF5D18B),
        warningBg = Color(0xFF4A201D),
        warningFg = Color(0xFFFFB4AB),
        scrim = Color(0xB3000000),
        coverPalette =
            listOf(
                Color(0xFF193C44) to Color(0xFFD6EEF2),
                Color(0xFF452C26) to Color(0xFFF3DDD6),
                Color(0xFF213146) to Color(0xFFDCE7F5),
                Color(0xFF2F3B27) to Color(0xFFE3ECDB),
                Color(0xFF392942) to Color(0xFFEBDCF2),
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

    fun resolve(settings: ReaderSettings): ReaderSurfacePalette {
        val (bgHex, textHex, isDark) =
            when (settings.themePreset) {
                ReaderThemePreset.LIGHT -> Triple(LIGHT_BG_HEX, LIGHT_TEXT_HEX, false)
                ReaderThemePreset.WARM_SEPIA -> Triple(SEPIA_BG_HEX, SEPIA_TEXT_HEX, false)
                ReaderThemePreset.DARK_GRAY -> Triple(DARK_GRAY_BG_HEX, DARK_GRAY_TEXT_HEX, true)
                ReaderThemePreset.OLED_TRUE_BLACK -> Triple(OLED_BG_HEX, OLED_TEXT_HEX, true)
                ReaderThemePreset.CUSTOM -> {
                    val bg = ReaderSettings.normalizeHexColor(settings.customBackgroundHex, LIGHT_BG_HEX)
                    val fg = ReaderSettings.normalizeHexColor(settings.customTextHex, LIGHT_TEXT_HEX)
                    Triple(bg, fg, isHexDark(bg))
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
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors
    CompositionLocalProvider(
        LocalReaderSpacing provides ReaderSpacing(),
        LocalReaderSemanticColors provides semanticColors,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ReaderCompactTypography,
            content = content,
        )
    }
}
