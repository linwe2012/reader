package com.linleon.reader.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeBrightnessControlTest {
    @Test
    fun edgeDragDeltaScalesWithContainerHeight() {
        val fullSweepTall = computeEdgeDragDelta(dragAmountPx = -2720f, containerHeightPx = 3200)
        assertEquals(1.0f, fullSweepTall, 0.001f)

        val smallSwipeTall = computeEdgeDragDelta(dragAmountPx = -300f, containerHeightPx = 3200)
        val smallSwipeShort = computeEdgeDragDelta(dragAmountPx = -300f, containerHeightPx = 1600)
        assertTrue(smallSwipeTall < smallSwipeShort)
        assertEquals(smallSwipeShort / 2f, smallSwipeTall, 0.001f)
    }

    @Test
    fun edgeDragDeltaFallsBackToMinimumRangeWhenHeightIsZero() {
        val delta = computeEdgeDragDelta(dragAmountPx = -300f, containerHeightPx = 0)
        assertEquals(0.5f, delta, 0.001f)
    }

    @Test
    fun perceptualCurveIsFinerAtLowBrightnessThanHighBrightness() {
        val lowStep = applyPerceptualBrightnessDelta(currentBrightness = 0.05f, delta = 0.10f) - 0.05f
        val highStep = applyPerceptualBrightnessDelta(currentBrightness = 0.70f, delta = 0.10f) - 0.70f
        assertTrue("Expected finer low-brightness step ($lowStep) than high-brightness step ($highStep)", lowStep < highStep)
    }

    @Test
    fun perceptualCurveRoundTripsAndClamps() {
        val raised = applyPerceptualBrightnessDelta(currentBrightness = 0.25f, delta = 0.15f)
        val restored = applyPerceptualBrightnessDelta(currentBrightness = raised, delta = -0.15f)
        assertEquals(0.25f, restored, 0.001f)

        assertEquals(MIN_EDGE_BRIGHTNESS, applyPerceptualBrightnessDelta(currentBrightness = 0.10f, delta = -2.0f), 0.0001f)
        assertEquals(1.0f, applyPerceptualBrightnessDelta(currentBrightness = 0.50f, delta = 2.0f), 0.0001f)
    }
}
