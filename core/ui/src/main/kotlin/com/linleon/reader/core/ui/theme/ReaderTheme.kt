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

/** Semantic accent and status colors outside the core Material 3 scheme. */
@Immutable
data class ReaderSemanticColors(
    val localBadgeBg: Color,
    val localBadgeFg: Color,
    val remoteBadgeBg: Color,
    val remoteBadgeFg: Color,
    val warningBg: Color,
    val warningFg: Color,
    val scrim: Color,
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
            localBadgeBg = Color(0xFFE3F2FD),
            localBadgeFg = Color(0xFF0D47A1),
            remoteBadgeBg = Color(0xFFF3E5F5),
            remoteBadgeFg = Color(0xFF4A148C),
            warningBg = Color(0xFFFFF3E0),
            warningFg = Color(0xFFE65100),
            scrim = Color(0x99000000),
        )
    }

private val LightColorScheme: ColorScheme =
    lightColorScheme(
        primary = Color(0xFF1B5E20),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFC8E6C9),
        onPrimaryContainer = Color(0xFF0A2E0D),
        secondary = Color(0xFF4E6352),
        onSecondary = Color(0xFFFFFFFF),
        background = Color(0xFFFAFAFA),
        onBackground = Color(0xFF1A1C1A),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1A1C1A),
        surfaceVariant = Color(0xFFEDF1ED),
        onSurfaceVariant = Color(0xFF424943),
        outline = Color(0xFF727973),
    )

private val DarkColorScheme: ColorScheme =
    darkColorScheme(
        primary = Color(0xFF81C784),
        onPrimary = Color(0xFF003308),
        primaryContainer = Color(0xFF1B5E20),
        onPrimaryContainer = Color(0xFFC8E6C9),
        secondary = Color(0xFFB5CCB7),
        onSecondary = Color(0xFF213526),
        background = Color(0xFF121412),
        onBackground = Color(0xFFE3E5E3),
        surface = Color(0xFF191C19),
        onSurface = Color(0xFFE3E5E3),
        surfaceVariant = Color(0xFF252A26),
        onSurfaceVariant = Color(0xFFC1C9C1),
        outline = Color(0xFF8B938B),
    )

private val LightSemanticColors =
    ReaderSemanticColors(
        localBadgeBg = Color(0xFFE0F2F1),
        localBadgeFg = Color(0xFF004D40),
        remoteBadgeBg = Color(0xFFE8EAF6),
        remoteBadgeFg = Color(0xFF1A237E),
        warningBg = Color(0xFFFFF3E0),
        warningFg = Color(0xFFBF360C),
        scrim = Color(0x8A000000),
    )

private val DarkSemanticColors =
    ReaderSemanticColors(
        localBadgeBg = Color(0xFF004D40),
        localBadgeFg = Color(0xFFB2DFDB),
        remoteBadgeBg = Color(0xFF283593),
        remoteBadgeFg = Color(0xFFC5CAE9),
        warningBg = Color(0xFF4E2600),
        warningFg = Color(0xFFFFCC80),
        scrim = Color(0xB3000000),
    )

private val ReaderCompactTypography =
    Typography(
        titleLarge =
            TextStyle(
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        titleMedium =
            TextStyle(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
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
                fontWeight = FontWeight.Medium,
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
