package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookThemeOverrideTest {
    @Test
    fun `effectiveThemeForBook returns default settings when no override exists`() {
        val base =
            ReaderSettings(
                readerThemeMode = AppThemeMode.DARK,
                followSystemTheme = false,
                themePreset = ReaderThemePreset.CUSTOM,
                customBackgroundHex = "#F7F4EC",
                customTextHex = "#24221F",
                lightBackgroundHex = "#F7F4EC",
                lightTextHex = "#24221F",
                darkBackgroundHex = "#1B1E23",
                darkTextHex = "#E4E6EB",
                accentColorHex = "#3E6B48",
                oledPureBlack = false,
                backgroundTexture = BackgroundTexture.PAPER_GRAIN,
                backgroundTextureIntensity = 0.45f,
            )

        assertFalse(base.hasBookThemeOverride("book-1"))
        assertFalse(base.hasBookThemeOverride(null))
        assertFalse(base.hasBookThemeOverride(""))
        assertEquals(base, base.effectiveThemeForBook("book-1"))
        assertEquals(base, base.effectiveThemeForBook(null))
    }

    @Test
    fun `effectiveThemeForBook applies per-book override while preserving global mode`() {
        val base =
            ReaderSettings(
                readerThemeMode = AppThemeMode.DARK,
                followSystemTheme = false,
                themePreset = ReaderThemePreset.LIGHT,
                customBackgroundHex = "#FFFFFF",
                customTextHex = "#1A1A1A",
                lightBackgroundHex = "#FFFFFF",
                lightTextHex = "#1A1A1A",
                darkBackgroundHex = "#14161A",
                darkTextHex = "#E6E8EC",
                accentColorHex = "#3E6B48",
                oledPureBlack = false,
                backgroundTexture = BackgroundTexture.NONE,
                backgroundTextureIntensity = 0.35f,
            )
        val override =
            BookThemeOverride(
                themePreset = ReaderThemePreset.CUSTOM,
                customBackgroundHex = "#241E29",
                customTextHex = "#EFE8F5",
                lightBackgroundHex = "#F5ECE6",
                lightTextHex = "#332824",
                darkBackgroundHex = "#241E29",
                darkTextHex = "#EFE8F5",
                accentColorHex = "#9B6BB0",
                activeCustomPresetId = "custom-1",
                oledPureBlack = true,
                backgroundTexture = BackgroundTexture.LINEN,
                backgroundTextureIntensity = 0.62f,
                backgroundTextureScale = 1.25f,
                scrollBackgroundTextureWithText = true,
                activeCustomTextureId = "tex-42",
            )

        val updated = base.withBookThemeOverride("book-1", override)
        assertTrue(updated.hasBookThemeOverride("book-1"))
        assertFalse(updated.hasBookThemeOverride("book-2"))

        val resolved = updated.effectiveThemeForBook("book-1")
        // Global mode & followSystemTheme remain global
        assertEquals(AppThemeMode.DARK, resolved.readerThemeMode)
        assertFalse(resolved.followSystemTheme)
        // Per-book fields come from override
        assertEquals(ReaderThemePreset.CUSTOM, resolved.themePreset)
        assertEquals("#241E29", resolved.customBackgroundHex)
        assertEquals("#EFE8F5", resolved.customTextHex)
        assertEquals("#F5ECE6", resolved.lightBackgroundHex)
        assertEquals("#332824", resolved.lightTextHex)
        assertEquals("#241E29", resolved.darkBackgroundHex)
        assertEquals("#EFE8F5", resolved.darkTextHex)
        assertEquals("#9B6BB0", resolved.accentColorHex)
        assertEquals("custom-1", resolved.activeCustomPresetId)
        assertTrue(resolved.oledPureBlack)
        assertEquals(BackgroundTexture.LINEN, resolved.backgroundTexture)
        assertEquals(0.62f, resolved.backgroundTextureIntensity, 0.0001f)
        assertEquals(1.25f, resolved.backgroundTextureScale, 0.0001f)
        assertTrue(resolved.scrollBackgroundTextureWithText)
        assertEquals("tex-42", resolved.activeCustomTextureId)

        // Resetting restores default cleanly
        val reset = updated.withoutBookThemeOverride("book-1")
        assertFalse(reset.hasBookThemeOverride("book-1"))
        assertEquals(base, reset.effectiveThemeForBook("book-1"))
    }

    @Test
    fun `fromSettings captures theme fields and codec round-trips map with escaping`() {
        val sample =
            ReaderSettings(
                themePreset = ReaderThemePreset.WARM_SEPIA,
                customBackgroundHex = "#F4ECD8",
                customTextHex = "#3D3122",
                lightBackgroundHex = "#F4ECD8",
                lightTextHex = "#3D3122",
                darkBackgroundHex = "#1E1914",
                darkTextHex = "#E4D7C5",
                accentColorHex = "#8A5A2B",
                activeCustomPresetId = "preset\twith\\special\nchars",
                oledPureBlack = true,
                backgroundTexture = BackgroundTexture.WASHI,
                backgroundTextureIntensity = 0.72f,
                paperTextureOptions =
                    PaperTextureOptions(
                        scale = 0.55f,
                        scrollWithText = true,
                    ),
                activeCustomTextureId = "tex\\id",
            )
        val firstOverride = BookThemeOverride.fromSettings(sample)
        val secondOverride =
            BookThemeOverride(
                themePreset = ReaderThemePreset.DARK_GRAY,
                customBackgroundHex = "#121212",
                customTextHex = "#EEEEEE",
            )
        val input =
            linkedMapOf(
                "book\\1\talpha" to firstOverride,
                "book-2" to secondOverride,
            )

        val encoded = BookThemeOverrideCodec.encodeMap(input)
        val decoded = BookThemeOverrideCodec.decodeMap(encoded)

        assertEquals(2, decoded.size)
        assertEquals(firstOverride, decoded["book\\1\talpha"])
        assertEquals(secondOverride, decoded["book-2"])
    }

    @Test
    fun `codec skips malformed lines and clamps invalid intensity`() {
        val raw =
            listOf(
                "",
                "too\tfew\tfields",
                "bad-preset\tNOT_A_PRESET\t#FFFFFF\t#111111\t\t\t\t\t\t\tfalse\tNONE\t0.5\tfalse\t",
                "good-book\tCUSTOM\t#f0e8dc\t#222222\t#f0e8dc\t#222222\tnothex\t#eeeeee\t#336699\t\ttrue\tUNKNOWN_TEX\t9.5\ttrue\t",
            ).joinToString("\n")

        val decoded = BookThemeOverrideCodec.decodeMap(raw)
        assertEquals(1, decoded.size)
        val entry = decoded["good-book"]!!
        assertEquals(ReaderThemePreset.CUSTOM, entry.themePreset)
        assertEquals("#F0E8DC", entry.customBackgroundHex)
        assertEquals("#222222", entry.customTextHex)
        assertEquals("#F0E8DC", entry.lightBackgroundHex)
        assertNull(entry.darkBackgroundHex)
        assertEquals("#EEEEEE", entry.darkTextHex)
        assertEquals("#336699", entry.accentColorHex)
        assertTrue(entry.oledPureBlack)
        assertEquals(BackgroundTexture.NONE, entry.backgroundTexture)
        assertEquals(ReaderSettings.MAX_TEXTURE_INTENSITY, entry.backgroundTextureIntensity, 0.0001f)
        assertEquals(ReaderSettings.DEFAULT_TEXTURE_SCALE, entry.backgroundTextureScale, 0.0001f)
        assertTrue(entry.scrollBackgroundTextureWithText)
        assertNull(entry.activeCustomTextureId)
    }
}
