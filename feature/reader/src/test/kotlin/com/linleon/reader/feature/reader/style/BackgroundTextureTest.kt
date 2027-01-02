package com.linleon.reader.feature.reader.style

import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.ReaderSettings
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BackgroundTextureTest {
    @Test
    fun paperGrainAndNewsprintAreVisuallyDistinct() {
        val paper = synthesizeBaseFieldPixels(BackgroundTexture.PAPER_GRAIN, scale = 1f, isDark = false, size = 128)
        val newsprint = synthesizeBaseFieldPixels(BackgroundTexture.NEWSPRINT, scale = 1f, isDark = false, size = 128)

        // Different tones: newsprint uses a cooler slate shadow than warm matte book paper.
        val paperTone = toneFor(BackgroundTexture.PAPER_GRAIN, isDark = false)
        val newsTone = toneFor(BackgroundTexture.NEWSPRINT, isDark = false)
        assertNotEquals(paperTone.shadow, newsTone.shadow)

        // Substantially different pixel fields (not just a minor blend tweak).
        var differing = 0
        var alphaDiffSum = 0L
        for (i in paper.indices) {
            if (paper[i] != newsprint[i]) differing++
            val a1 = (paper[i] ushr 24) and 0xFF
            val a2 = (newsprint[i] ushr 24) and 0xFF
            alphaDiffSum += abs(a1 - a2)
        }
        val diffRatio = differing.toFloat() / paper.size.toFloat()
        assertTrue("Expected >90% differing pixels, got $diffRatio", diffRatio > 0.90f)
        assertTrue("Expected noticeable alpha profile difference, got avg ${alphaDiffSum.toFloat() / paper.size}", alphaDiffSum > paper.size * 3L)
    }

    @Test
    fun allProceduralPaperTypesProduceDistinctNonEmptyFields() {
        val procedural =
            listOf(
                BackgroundTexture.PAPER_GRAIN,
                BackgroundTexture.WASHI,
                BackgroundTexture.COTTON,
                BackgroundTexture.LAID,
                BackgroundTexture.NEWSPRINT,
                BackgroundTexture.KRAFT,
                BackgroundTexture.LINEN,
                BackgroundTexture.PARCHMENT_VIGNETTE,
            )
        val fields = procedural.associateWith { synthesizeBaseFieldPixels(it, scale = 1f, isDark = false, size = 64) }
        fields.forEach { (tex, px) ->
            val nonTransparent = px.count { ((it ushr 24) and 0xFF) > 0 }
            assertTrue("Expected non-empty pixels for $tex", nonTransparent > px.size / 2)
        }
        for (i in procedural.indices) {
            for (j in i + 1 until procedural.size) {
                val a = fields.getValue(procedural[i])
                val b = fields.getValue(procedural[j])
                val diff = a.indices.count { a[it] != b[it] }.toFloat() / a.size.toFloat()
                assertTrue(
                    "Expected ${procedural[i]} and ${procedural[j]} to differ, got diffRatio=$diff",
                    diff > 0.70f,
                )
            }
        }
    }

    @Test
    fun effectiveTextureAlphaIsGentleAtLowStrengths() {
        val low = effectiveTextureAlpha(0.10f)
        val def = effectiveTextureAlpha(ReaderSettings.DEFAULT_TEXTURE_INTENSITY)
        val full = effectiveTextureAlpha(1.0f)
        assertTrue("Expected low strength alpha < 0.08, got $low", low < 0.08f)
        assertTrue("Expected default strength alpha < 0.30, got $def", def < 0.30f)
        assertTrue("Expected full strength alpha ~1.0, got $full", full > 0.99f)
        assertTrue("Expected strictly increasing curve", low < def && def < full)
    }
}
