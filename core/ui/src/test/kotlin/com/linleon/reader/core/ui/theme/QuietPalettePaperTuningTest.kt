package com.linleon.reader.core.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietPalettePaperTuningTest {
    @Test
    fun oatStudyDarkLightnessPreservesWarmBrownHueAndNeverTurnsPurple() {
        val oatStudyDark = "#241F1A"
        val samples = listOf(0.0f, 0.25f, 0.5f, 0.75f, 0.9f, 1.0f)
        samples.forEach { pos ->
            val adjusted = QuietReaderPalettes.adjustPaperLightness(oatStudyDark, pos, isDark = true)
            val color = QuietReaderPalettes.parseHexColor(adjusted)
            assertTrue(
                "Expected warm/neutral brown at pos=$pos, got $adjusted (r=${color.red}, g=${color.green}, b=${color.blue})",
                color.red >= color.green - 0.01f && color.green >= color.blue - 0.01f,
            )
        }
    }

    @Test
    fun oatStudyLightLightnessPreservesWarmHue() {
        val oatStudyLight = "#DCCFBE"
        val lighter = QuietReaderPalettes.parseHexColor(QuietReaderPalettes.adjustPaperLightness(oatStudyLight, 0.1f, isDark = false))
        val darker = QuietReaderPalettes.parseHexColor(QuietReaderPalettes.adjustPaperLightness(oatStudyLight, 0.9f, isDark = false))
        assertTrue(lighter.red >= lighter.blue)
        assertTrue(darker.red >= darker.blue)
        assertTrue(lighter.red > darker.red)
    }

    @Test
    fun paperWarmthShiftsCoolToNeutralToWarmAtConstantLightness() {
        val anchor = "#241F1A"
        val cool = QuietReaderPalettes.parseHexColor(QuietReaderPalettes.adjustPaperWarmth(anchor, 0.0f, isDark = true))
        val neutral = QuietReaderPalettes.parseHexColor(QuietReaderPalettes.adjustPaperWarmth(anchor, 0.5f, isDark = true))
        val warm = QuietReaderPalettes.parseHexColor(QuietReaderPalettes.adjustPaperWarmth(anchor, 1.0f, isDark = true))

        assertTrue("Cool should have B > R", cool.blue > cool.red)
        assertEquals(neutral.red, neutral.green, 0.01f)
        assertEquals(neutral.green, neutral.blue, 0.01f)
        assertTrue("Warm should have R > B", warm.red > warm.blue)
    }

    @Test
    fun estimatePaperLightnessAndWarmthRoundTrip() {
        val anchor = "#241F1A"
        val pos = QuietReaderPalettes.estimatePaperLightness(anchor, isDark = true)
        val roundTripped = QuietReaderPalettes.adjustPaperLightness(anchor, pos, isDark = true)
        assertEquals(anchor, roundTripped)

        val warmEst = QuietReaderPalettes.estimatePaperWarmth(anchor, isDark = true)
        assertTrue("Warm dark brown should estimate > 0.55, got $warmEst", warmEst > 0.55f)
        val coolEst = QuietReaderPalettes.estimatePaperWarmth("#1E2429", isDark = true)
        assertTrue("Cool dark slate should estimate < 0.45, got $coolEst", coolEst < 0.45f)
    }
}
