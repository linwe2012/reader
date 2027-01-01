package com.linleon.reader.feature.reader.style

import androidx.compose.ui.graphics.Color
import com.linleon.reader.model.PublisherColorMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class PublisherColorMapperTest {
    private val lightBg = Color(0xFFFDFBF7)
    private val lightInk = Color(0xFF1F1F1F)
    private val darkBg = Color(0xFF121212)
    private val darkInk = Color(0xFFE4E4E4)

    @Test
    fun `off mode always returns unspecified`() {
        val result =
            PublisherColorMapper.mapTextColor(
                rawArgb = 0xFFCC0000.toInt(),
                mode = PublisherColorMode.OFF,
                backgroundColor = darkBg,
                defaultTextColor = darkInk,
                isDarkTheme = true,
            )
        assertEquals(Color.Unspecified, result)
    }

    @Test
    fun `original mode preserves exact argb color`() {
        val navy = 0xFF001F5B.toInt()
        val result =
            PublisherColorMapper.mapTextColor(
                rawArgb = navy,
                mode = PublisherColorMode.ORIGINAL,
                backgroundColor = darkBg,
                defaultTextColor = darkInk,
                isDarkTheme = true,
            )
        assertEquals(Color(navy), result)
    }

    @Test
    fun `adapt mode maps near-black publisher ink to theme default`() {
        for (raw in listOf(0xFF000000.toInt(), 0xFF222222.toInt(), 0xFF333333.toInt())) {
            val darkResult =
                PublisherColorMapper.mapTextColor(
                    rawArgb = raw,
                    mode = PublisherColorMode.ADAPT_TO_THEME,
                    backgroundColor = darkBg,
                    defaultTextColor = darkInk,
                    isDarkTheme = true,
                )
            assertEquals(Color.Unspecified, darkResult)
        }
    }

    @Test
    fun `adapt mode lifts dark chromatic colors in dark theme while preserving hue`() {
        val darkColors =
            listOf(
                0xFF8B0000.toInt(), // dark red
                0xFF003366.toInt(), // dark navy
                0xFF006400.toInt(), // dark green
                0xFF4B0082.toInt(), // indigo
            )
        for (raw in darkColors) {
            val adapted =
                PublisherColorMapper.mapTextColor(
                    rawArgb = raw,
                    mode = PublisherColorMode.ADAPT_TO_THEME,
                    backgroundColor = darkBg,
                    defaultTextColor = darkInk,
                    isDarkTheme = true,
                )
            assertNotEquals(Color.Unspecified, adapted)
            val contrast = PublisherColorMapper.contrastRatio(adapted, darkBg)
            assertTrue("Expected contrast >= 4.5 for ${Integer.toHexString(raw)}, got $contrast", contrast >= 4.45)

            val srcOklch = PublisherColorMapper.argbToOklch(raw)
            val dstOklch = PublisherColorMapper.colorToOklch(adapted)
            val hueDelta = angularDeltaRadians(srcOklch.h, dstOklch.h)
            assertTrue("Expected hue preserved within 0.12 rad, got $hueDelta", hueDelta < 0.12)
        }
    }

    @Test
    fun `adapt mode darkens low-contrast bright colors on light theme`() {
        val yellow = 0xFFFFEE00.toInt()
        val adapted =
            PublisherColorMapper.mapTextColor(
                rawArgb = yellow,
                mode = PublisherColorMode.ADAPT_TO_THEME,
                backgroundColor = lightBg,
                defaultTextColor = lightInk,
                isDarkTheme = false,
            )
        val contrast = PublisherColorMapper.contrastRatio(adapted, lightBg)
        assertTrue("Expected contrast >= 4.5 on light bg, got $contrast", contrast >= 4.45)
    }

    @Test
    fun `adapt mode keeps already readable chromatic colors unchanged on light theme`() {
        val crimson = 0xFF990000.toInt()
        val adapted =
            PublisherColorMapper.mapTextColor(
                rawArgb = crimson,
                mode = PublisherColorMode.ADAPT_TO_THEME,
                backgroundColor = lightBg,
                defaultTextColor = lightInk,
                isDarkTheme = false,
            )
        assertEquals(Color(crimson), adapted)
    }

    @Test
    fun `adapt mode remaps light container backgrounds into dark surfaces in dark theme`() {
        val paleYellowBox = 0xFFFFF8DC.toInt()
        val adapted =
            PublisherColorMapper.mapContainerColor(
                rawArgb = paleYellowBox,
                mode = PublisherColorMode.ADAPT_TO_THEME,
                pageBackground = darkBg,
                isDarkTheme = true,
                isBorder = false,
            )
        val oklch = PublisherColorMapper.colorToOklch(adapted)
        assertTrue("Expected dark surface L <= 0.31, got ${oklch.l}", oklch.l <= 0.31)
    }

    @Test
    fun `adapt mode uses large-text contrast threshold on light theme to keep bright warm headings vivid`() {
        val warmAmber = 0xFFE28726.toInt()
        val paperBg = Color(0xFFFBF9F5)
        val bodyAdapted =
            PublisherColorMapper.mapTextColor(
                rawArgb = warmAmber,
                mode = PublisherColorMode.ADAPT_TO_THEME,
                backgroundColor = paperBg,
                defaultTextColor = lightInk,
                isDarkTheme = false,
                isLargeText = false,
            )
        val headingAdapted =
            PublisherColorMapper.mapTextColor(
                rawArgb = warmAmber,
                mode = PublisherColorMode.ADAPT_TO_THEME,
                backgroundColor = paperBg,
                defaultTextColor = lightInk,
                isDarkTheme = false,
                isLargeText = true,
            )
        val headingContrast = PublisherColorMapper.contrastRatio(headingAdapted, paperBg)
        assertTrue("Expected large-text contrast >= 3.0, got $headingContrast", headingContrast >= 2.95)
        val bodyL = PublisherColorMapper.colorToOklch(bodyAdapted).l
        val headingL = PublisherColorMapper.colorToOklch(headingAdapted).l
        assertTrue("Expected large-text amber L ($headingL) > body L ($bodyL)", headingL > bodyL + 0.08)
    }

    @Test
    fun `adapt mode lifts muted dark colors gently in dark theme without overshooting bright accents`() {
        val brightAmber = 0xFFE28726.toInt()
        val mutedBrown = 0xFF754B42.toInt()
        val nightBg = Color(0xFF1C1B19)
        val brightAdapted =
            PublisherColorMapper.mapTextColor(
                rawArgb = brightAmber,
                mode = PublisherColorMode.ADAPT_TO_THEME,
                backgroundColor = nightBg,
                defaultTextColor = darkInk,
                isDarkTheme = true,
                isLargeText = true,
            )
        val mutedBodyAdapted =
            PublisherColorMapper.mapTextColor(
                rawArgb = mutedBrown,
                mode = PublisherColorMode.ADAPT_TO_THEME,
                backgroundColor = nightBg,
                defaultTextColor = darkInk,
                isDarkTheme = true,
                isLargeText = false,
            )
        val mutedHeadingAdapted =
            PublisherColorMapper.mapTextColor(
                rawArgb = mutedBrown,
                mode = PublisherColorMode.ADAPT_TO_THEME,
                backgroundColor = nightBg,
                defaultTextColor = darkInk,
                isDarkTheme = true,
                isLargeText = true,
            )
        assertTrue(
            "Expected muted body contrast >= 4.5, got ${PublisherColorMapper.contrastRatio(mutedBodyAdapted, nightBg)}",
            PublisherColorMapper.contrastRatio(mutedBodyAdapted, nightBg) >= 4.45,
        )
        assertTrue(
            "Expected muted heading contrast >= 3.0, got ${PublisherColorMapper.contrastRatio(mutedHeadingAdapted, nightBg)}",
            PublisherColorMapper.contrastRatio(mutedHeadingAdapted, nightBg) >= 2.95,
        )
        val brightL = PublisherColorMapper.colorToOklch(brightAdapted).l
        val mutedHeadingL = PublisherColorMapper.colorToOklch(mutedHeadingAdapted).l
        assertTrue(
            "Expected muted heading L ($mutedHeadingL) to remain clearly below bright amber L ($brightL)",
            mutedHeadingL < brightL - 0.08,
        )
    }

    private fun angularDeltaRadians(
        a: Double,
        b: Double,
    ): Double {
        var diff = abs(a - b) % (2.0 * PI)
        if (diff > PI) diff = 2.0 * PI - diff
        return diff
    }
}
