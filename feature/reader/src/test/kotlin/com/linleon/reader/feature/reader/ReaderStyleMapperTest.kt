package com.linleon.reader.feature.reader

import com.linleon.reader.feature.reader.style.ReaderStyleMapper
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReaderStyleMapperTest {
    @Test
    fun publisherStylesTrueSuppressesOverridePreferencesAndCss() {
        val settings =
            ReaderSettings(
                publisherStyles = true,
                fontFamily = "Literata",
                lineHeight = 2.0f,
                hyphenation = false,
                textAlignment = TextAlignment.CENTER,
            )
        val prefs = ReaderStyleMapper.toEpubPreferences(settings)
        assertEquals(true, prefs.publisherStyles)
        assertNull(prefs.fontFamily)
        assertNull(prefs.lineHeight)
        assertNull(prefs.hyphens)

        val css = ReaderStyleMapper.generateScopedCss(settings)
        assertFalse(css.contains("font-family:"))
        assertFalse(css.contains("line-height:"))
    }

    @Test
    fun publisherStylesFalseEmitsEscapedCustomFontAndVariableWeight() {
        val variableFont =
            CustomFont(
                id = "f1",
                displayName = "My \"Custom\" Serif",
                fileName = "f1.woff2",
                filePath = "file:///data/fonts/my font (1).woff2",
                format = "woff2",
                supportsVariableWeight = true,
            )
        val settings =
            ReaderSettings(
                themePreset = ReaderThemePreset.OLED_TRUE_BLACK,
                followSystemTheme = false,
                publisherStyles = false,
                customFontId = "f1",
                customFonts = listOf(variableFont),
                fontWeight = 600,
                lineHeight = 1.75f,
                paragraphSpacingEm = 0.8f,
                letterSpacingEm = 0.05f,
                horizontalMarginDp = 24,
                verticalMarginDp = 18,
                textAlignment = TextAlignment.JUSTIFIED,
                hyphenation = true,
                columnMode = ColumnMode.TWO_COLUMNS,
                readingMode = ReadingMode.PAGINATED_HORIZONTAL,
            )
        val css = ReaderStyleMapper.generateScopedCss(settings, isFixedLayout = false, isLandscape = true)
        assertTrue(css.contains("#000000"))
        assertTrue(css.contains("My \\\"Custom\\\" Serif"))
        assertTrue(css.contains("my%20font%20\\(1\\).woff2"))
        assertTrue(css.contains("format(\"woff2\")"))
        assertTrue(css.contains("font-weight: 100 900;"))
        assertTrue(css.contains("font-weight: 600 !important;"))
        assertTrue(css.contains("--reader-pad-x: 24px;"))
        assertTrue(css.contains("--reader-pad-y: 18px;"))
        assertTrue(css.contains("column-count: 2;"))
    }

    @Test
    fun staticCustomFontFallsBackToNormalWeight400() {
        val staticFont =
            CustomFont(
                id = "f2",
                displayName = "StaticBook",
                fileName = "f2.ttf",
                filePath = "file:///data/fonts/f2.ttf",
                format = "ttf",
                supportsVariableWeight = false,
            )
        val settings =
            ReaderSettings(
                publisherStyles = false,
                customFontId = "f2",
                customFonts = listOf(staticFont),
                fontWeight = 800,
            )
        assertEquals(400, ReaderStyleMapper.resolveFontWeight(settings, staticFont))
        val css = ReaderStyleMapper.generateScopedCss(settings)
        assertTrue(css.contains("font-weight: normal;"))
        assertTrue(css.contains("font-weight: 400 !important;"))
    }

    @Test
    fun fixedLayoutCssOnlySetsBackground() {
        val settings =
            ReaderSettings(
                themePreset = ReaderThemePreset.WARM_SEPIA,
                followSystemTheme = false,
                publisherStyles = false,
                lineHeight = 2.2f,
            )
        val css = ReaderStyleMapper.generateScopedCss(settings, isFixedLayout = true)
        assertTrue(css.contains("#F6EFE0"))
        assertFalse(css.contains("line-height"))
    }

    @Test
    fun reflowableEpubGetsTextureLayerWithResolvedReaderPalette() {
        val settings =
            ReaderSettings(
                themePreset = ReaderThemePreset.OLED_TRUE_BLACK,
                followSystemTheme = false,
                backgroundTexture = BackgroundTexture.PAPER_GRAIN,
                backgroundTextureIntensity = 0.45f,
            )

        val css = ReaderStyleMapper.generateScopedCss(settings)

        assertTrue(css.contains("background-image: url(\"data:image/png;base64,"))
        assertTrue(css.contains("background-repeat: repeat !important;"))
        assertTrue(css.contains("background-size: 384px 384px !important;"))
        assertTrue(css.contains("#000000"))

        val fullScaleCss =
            ReaderStyleMapper.generateScopedCss(
                settings.copy(paperTextureOptions = com.linleon.reader.model.PaperTextureOptions(scale = 1.0f)),
            )
        assertTrue(fullScaleCss.contains("background-size: 512px 512px !important;"))
    }

    @Test
    fun noTextureAndFixedLayoutDoNotAddTextureImage() {
        val solidCss = ReaderStyleMapper.generateScopedCss(ReaderSettings(backgroundTexture = BackgroundTexture.NONE))
        val fixedLayoutCss =
            ReaderStyleMapper.generateScopedCss(
                ReaderSettings(backgroundTexture = BackgroundTexture.PARCHMENT_VIGNETTE),
                isFixedLayout = true,
            )

        assertTrue(solidCss.contains("background-image: none !important;"))
        assertFalse(fixedLayoutCss.contains("background-image:"))
    }

    @Test
    fun verticalScrollTextureRespectsScrollWithTextSetting() {
        val fixedCss =
            ReaderStyleMapper.generateScopedCss(
                ReaderSettings(
                    readingMode = ReadingMode.CONTINUOUS_VERTICAL,
                    backgroundTexture = BackgroundTexture.PAPER_GRAIN,
                    paperTextureOptions = com.linleon.reader.model.PaperTextureOptions(scrollWithText = false),
                ),
            )
        val scrollingCss =
            ReaderStyleMapper.generateScopedCss(
                ReaderSettings(
                    readingMode = ReadingMode.CONTINUOUS_VERTICAL,
                    backgroundTexture = BackgroundTexture.PAPER_GRAIN,
                    paperTextureOptions = com.linleon.reader.model.PaperTextureOptions(scrollWithText = true),
                ),
            )
        assertTrue(fixedCss.contains("background-attachment: fixed !important;"))
        assertTrue(scrollingCss.contains("background-attachment: local !important;"))
    }

    @Test
    fun allThemePresetsResolveDistinctBackgrounds() {
        val presets =
            listOf(
                ReaderThemePreset.LIGHT to "#DCCFBE",
                ReaderThemePreset.WARM_SEPIA to "#F6EFE0",
                ReaderThemePreset.DARK_GRAY to "#211D24",
                ReaderThemePreset.OLED_TRUE_BLACK to "#000000",
            )
        for ((preset, expectedBg) in presets) {
            val css = ReaderStyleMapper.generateScopedCss(ReaderSettings(themePreset = preset, followSystemTheme = false))
            assertTrue("Expected $expectedBg for $preset", css.contains(expectedBg))
        }
    }

    @Test
    fun inlinesCustomFontDataUriAndBuildsStyleInjectionScript() {
        val customFont =
            CustomFont(
                id = "f3",
                displayName = "InlineSerif",
                fileName = "f3.ttf",
                filePath = "/data/fonts/f3.ttf",
                format = "ttf",
                supportsVariableWeight = false,
            )
        val settings =
            ReaderSettings(
                publisherStyles = false,
                customFontId = "f3",
                customFonts = listOf(customFont),
            )
        val css =
            ReaderStyleMapper.generateScopedCss(
                settings = settings,
                inlineFontDataUriProvider = { "data:font/ttf;base64,QUJD" },
            )
        assertTrue(css.contains("url(\"data:font/ttf;base64,QUJD\")"))

        val script = ReaderStyleMapper.buildStyleInjectionScript(css)
        assertTrue(script.contains("reader-scoped-style"))
        assertTrue(script.contains("InlineSerif"))
    }

    @Test
    fun followSystemThemeOverridesPresetBasedOnSystemDarkFlag() {
        val settings =
            ReaderSettings(
                themePreset = ReaderThemePreset.WARM_SEPIA,
                followSystemTheme = true,
            )
        assertEquals(
            "#211D24",
            com.linleon.reader.core.ui.theme.ReaderThemeResolver
                .resolve(settings, systemIsDark = true)
                .backgroundHex,
        )
        assertEquals(
            "#DCCFBE",
            com.linleon.reader.core.ui.theme.ReaderThemeResolver
                .resolve(settings, systemIsDark = false)
                .backgroundHex,
        )
    }

    @Test
    fun readerThemeModePreservesSeparateLightAndDarkPalettesWithoutFlash() {
        val settings =
            ReaderSettings(
                themePreset = ReaderThemePreset.CUSTOM,
                readerThemeMode = com.linleon.reader.model.AppThemeMode.SYSTEM,
                followSystemTheme = true,
                lightBackgroundHex = "#EDF1EA",
                lightTextHex = "#243026",
                darkBackgroundHex = "#1B221C",
                darkTextHex = "#C2CDC2",
            )
        val lightResolved =
            com.linleon.reader.core.ui.theme.ReaderThemeResolver
                .resolve(settings, systemIsDark = false)
        assertFalse(lightResolved.isDark)
        assertEquals("#EDF1EA", lightResolved.backgroundHex)

        val darkResolved =
            com.linleon.reader.core.ui.theme.ReaderThemeResolver
                .resolve(settings, systemIsDark = true)
        assertTrue(darkResolved.isDark)
        assertEquals("#1B221C", darkResolved.backgroundHex)

        val forcedDark =
            com.linleon.reader.core.ui.theme.ReaderThemeResolver.resolve(
                settings.copy(readerThemeMode = com.linleon.reader.model.AppThemeMode.DARK),
                systemIsDark = false,
            )
        assertTrue(forcedDark.isDark)
        assertEquals("#1B221C", forcedDark.backgroundHex)
    }

    @Test
    fun allReadingPresetsProvideValidLightAndDarkVariants() {
        for (preset in com.linleon.reader.core.ui.theme.QuietReaderPalettes.readingPresets) {
            assertFalse(
                "Preset ${preset.id} light variant should be light",
                com.linleon.reader.core.ui.theme.ReaderThemeResolver
                    .isHexDark(preset.backgroundHexFor(dark = false)),
            )
            assertTrue(
                "Preset ${preset.id} dark variant should be dark",
                com.linleon.reader.core.ui.theme.ReaderThemeResolver
                    .isHexDark(preset.backgroundHexFor(dark = true)),
            )
        }
    }

    @Test
    fun customThemePresetResolvesPairedLightAndDarkColorsWithLegacyFallback() {
        val paired =
            com.linleon.reader.model.CustomThemePreset(
                id = "paired-1",
                name = "Paired Custom",
                backgroundHex = "#F5EFE6",
                textHex = "#2E2A26",
                darkBackgroundHex = "#1A1E24",
                darkTextHex = "#D8D4CC",
            )
        assertTrue(paired.hasPairedDarkVariant)
        assertEquals("#F5EFE6", paired.backgroundHexFor(dark = false))
        assertEquals("#2E2A26", paired.textHexFor(dark = false))
        assertEquals("#1A1E24", paired.backgroundHexFor(dark = true))
        assertEquals("#D8D4CC", paired.textHexFor(dark = true))

        val legacy =
            com.linleon.reader.model.CustomThemePreset(
                id = "legacy-1",
                name = "Legacy Custom",
                backgroundHex = "#EFE8DC",
                textHex = "#3A332C",
            )
        assertFalse(legacy.hasPairedDarkVariant)
        assertEquals("#EFE8DC", legacy.backgroundHexFor(dark = false))
        assertEquals("#EFE8DC", legacy.backgroundHexFor(dark = true))
        assertEquals("#3A332C", legacy.textHexFor(dark = true))
    }

    @Test
    fun customLightAndDarkSlotsFollowSystemThemeIndependently() {
        val settings =
            ReaderSettings(
                themePreset = ReaderThemePreset.CUSTOM,
                readerThemeMode = com.linleon.reader.model.AppThemeMode.SYSTEM,
                followSystemTheme = true,
                lightBackgroundHex = "#FFFDF7",
                lightTextHex = "#33302B",
                darkBackgroundHex = "#12161C",
                darkTextHex = "#D6DEE8",
            )
        val light =
            com.linleon.reader.core.ui.theme.ReaderThemeResolver
                .resolve(settings, systemIsDark = false)
        assertFalse(light.isDark)
        assertEquals("#FFFDF7", light.backgroundHex)
        assertEquals("#33302B", light.textHex)

        val dark =
            com.linleon.reader.core.ui.theme.ReaderThemeResolver
                .resolve(settings, systemIsDark = true)
        assertTrue(dark.isDark)
        assertEquals("#12161C", dark.backgroundHex)
        assertEquals("#D6DEE8", dark.textHex)
    }
}
