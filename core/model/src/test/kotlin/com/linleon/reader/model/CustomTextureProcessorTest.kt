package com.linleon.reader.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomTextureProcessorTest {
    @Test
    fun convertsLightWarmPaperToCalmDarkVariantPreservingGrainContrast() {
        val lightPaper =
            intArrayOf(
                0xFFF4EFE4.toInt(), // warm cream
                0xFFEAE2D3.toInt(), // slightly darker fiber
                0xFFFAF6EE.toInt(), // lighter fleck
            )
        assertTrue(CustomTextureProcessor.isLightImage(lightPaper))

        val darkVariant = CustomTextureProcessor.generateCounterpartVariant(lightPaper, sourceIsLight = true)
        assertFalse(CustomTextureProcessor.isLightImage(darkVariant))

        // Relative ordering of luminance inverts cleanly while staying inside comfortable dark range.
        val l0 = luminance(darkVariant[0])
        val l1 = luminance(darkVariant[1])
        val l2 = luminance(darkVariant[2])
        assertTrue("Expected dark background luminance, got $l0", l0 in 0.05f..0.30f)
        assertTrue("Expected grain contrast preserved", l1 != l0 && l2 != l0)
        assertTrue("Expected warm tint preserved (R >= B)", red(darkVariant[0]) >= blue(darkVariant[0]))
    }

    @Test
    fun convertsDarkTextureToCalmLightVariant() {
        val darkSlate =
            intArrayOf(
                0xFF1F2529.toInt(),
                0xFF2B3238.toInt(),
                0xFF181D20.toInt(),
            )
        assertFalse(CustomTextureProcessor.isLightImage(darkSlate))

        val lightVariant = CustomTextureProcessor.generateCounterpartVariant(darkSlate, sourceIsLight = false)
        assertTrue(CustomTextureProcessor.isLightImage(lightVariant))

        val l0 = luminance(lightVariant[0])
        assertTrue("Expected light paper luminance, got $l0", l0 in 0.80f..0.98f)
    }

    private fun red(argb: Int): Int = (argb shr 16) and 0xFF

    private fun blue(argb: Int): Int = argb and 0xFF

    private fun luminance(argb: Int): Float {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}
