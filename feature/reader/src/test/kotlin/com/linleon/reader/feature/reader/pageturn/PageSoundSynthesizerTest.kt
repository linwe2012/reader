package com.linleon.reader.feature.reader.pageturn

import com.linleon.reader.model.PageTurnStyle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PageSoundSynthesizerTest {
    @Test
    fun clipPlaybackSpecDistinguishesNextAndPreviousByPitchAndStereoPan() {
        val clipStyles =
            listOf(
                PageTurnStyle.PHYSICAL_CURL,
                PageTurnStyle.RIDGE_PUSH,
                PageTurnStyle.PALM_PUSH,
                PageTurnStyle.SAND_GARDEN,
            )
        for (style in clipStyles) {
            val next =
                PageSoundSynthesizer.computeClipPlaybackSpec(
                    style = style,
                    direction = PageTurnDirection.NEXT,
                    volume = 0.6f,
                    jitterUnit = 0.5f,
                )
            val prev =
                PageSoundSynthesizer.computeClipPlaybackSpec(
                    style = style,
                    direction = PageTurnDirection.PREVIOUS,
                    volume = 0.6f,
                    jitterUnit = 0.5f,
                )

            // Next should always be noticeably brighter/higher-pitched than Previous even across worst-case jitter.
            val minNext =
                PageSoundSynthesizer.computeClipPlaybackSpec(style, PageTurnDirection.NEXT, 0.6f, jitterUnit = 0f)
            val maxPrev =
                PageSoundSynthesizer.computeClipPlaybackSpec(style, PageTurnDirection.PREVIOUS, 0.6f, jitterUnit = 1f)
            assertTrue("Expected $style NEXT rate (${minNext.rate}) > PREVIOUS rate (${maxPrev.rate})", minNext.rate > maxPrev.rate)

            // Next leans slightly right; Previous leans slightly left and is slightly softer.
            assertTrue("Expected $style NEXT rightVolume > leftVolume", next.rightVolume > next.leftVolume)
            assertTrue("Expected $style PREVIOUS leftVolume > rightVolume", prev.leftVolume > prev.rightVolume)
            assertTrue("Expected $style PREVIOUS peak volume < NEXT peak volume", prev.leftVolume < next.rightVolume)
        }
    }

    @Test
    fun proceduralSynthesisProducesDistinctAudibleWaveformsForNextAndPrevious() {
        val synth = PageSoundSynthesizer()
        val proceduralStyles =
            listOf(
                PageTurnStyle.PHYSICAL_CURL,
                PageTurnStyle.RIDGE_PUSH,
                PageTurnStyle.PALM_PUSH,
                PageTurnStyle.BURN_THROUGH,
                PageTurnStyle.FLUID_INK_WASH,
                PageTurnStyle.SAND_GARDEN,
                PageTurnStyle.TEAR_STRIP,
            )
        for (style in proceduralStyles) {
            val nextPcm = synth.synthesizePcm(style, seed = 1234L, direction = PageTurnDirection.NEXT)
            val prevPcm = synth.synthesizePcm(style, seed = 1234L, direction = PageTurnDirection.PREVIOUS)

            assertTrue("Expected non-empty NEXT PCM for $style", nextPcm.size >= PageSoundSynthesizer.SAMPLE_RATE / 5)
            assertTrue("Expected non-empty PREVIOUS PCM for $style", prevPcm.size >= PageSoundSynthesizer.SAMPLE_RATE / 5)
            assertTrue("Expected audible NEXT PCM for $style", nextPcm.maxOf { abs(it.toInt()) } > 3000)
            assertTrue("Expected audible PREVIOUS PCM for $style", prevPcm.maxOf { abs(it.toInt()) } > 3000)
            assertFalse(
                "Expected NEXT and PREVIOUS waveforms to differ for $style",
                nextPcm.contentEquals(prevPcm),
            )
        }
    }
}
