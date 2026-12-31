package com.linleon.reader.feature.reader.gaze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GazeScrollStateMachineTest {
    @Test
    fun fitLinearCalibrationRecoversCleanLinearMapping() {
        val samples =
            (0 until 20).map { idx ->
                val targetY = idx / 19f
                val rawSignal = -0.3f + targetY * 0.8f
                rawSignal to targetY
            }
        val cal = fitLinearCalibration(samples)
        assertNotNull(cal)
        cal!!
        assertTrue("Expected high R^2, got ${cal.rSquared}", cal.rSquared > 0.99f)
        assertTrue(cal.isGoodQuality)
        assertEquals(0f, cal.mapToScreenY(-0.3f), 0.02f)
        assertEquals(0.5f, cal.mapToScreenY(0.1f), 0.02f)
        assertEquals(1f, cal.mapToScreenY(0.5f), 0.02f)
    }

    @Test
    fun fitLinearCalibrationRejectsTooFewSamples() {
        val samples = (0 until 5).map { idx -> idx.toFloat() to idx / 4f }
        assertNull(fitLinearCalibration(samples))
    }

    @Test
    fun dwellAdvanceFiresAfterDwellDurationAndEntersCooldown() {
        val sm = GazeScrollStateMachine(emaAlpha = 1f, postAdvanceCooldownMs = 1_200L)
        val cal = GazeCalibration(slope = 1f, intercept = 0f, rSquared = 0.95f, sampleCount = 24)
        val cfg =
            GazeScrollConfig(
                enabled = true,
                mode = GazeScrollMode.DWELL_ADVANCE,
                triggerZoneFraction = 0.25f,
                dwellDurationMs = 800L,
            )

        // Looking at middle -> no dwell
        val mid = sm.step(GazeFrameSample(rawSignal = 0.45f, faceDetected = true, eyesOpen = true, timestampMs = 1000L), cal, cfg)
        assertFalse(mid.isInTriggerZone)
        assertFalse(mid.triggerDiscreteAdvance)
        assertEquals(0f, mid.cueProgress, 0.001f)

        // Enter bottom zone (0.85 >= 0.75) for 400ms -> 50% progress
        val half = sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 1400L), cal, cfg)
        assertTrue(half.isInTriggerZone)
        assertFalse(half.triggerDiscreteAdvance)
        assertEquals(0.5f, half.cueProgress, 0.05f)

        // Reach 800ms -> fires discrete advance
        val fired = sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 1800L), cal, cfg)
        assertTrue(fired.triggerDiscreteAdvance)

        // During cooldown -> does not re-trigger
        val cooling = sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 2200L), cal, cfg)
        assertFalse(cooling.triggerDiscreteAdvance)
        assertFalse(cooling.isInTriggerZone)
    }

    @Test
    fun lookAwayPausesDwellAndTriggersSleepAfterTimeout() {
        val sm = GazeScrollStateMachine(emaAlpha = 1f, lookAwayPauseMs = 500L, cameraSleepMs = 5_000L)
        val cal = GazeCalibration(slope = 1f, intercept = 0f, rSquared = 0.95f, sampleCount = 24)
        val cfg = GazeScrollConfig(enabled = true, mode = GazeScrollMode.DWELL_ADVANCE, dwellDurationMs = 1000L)

        sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 1000L), cal, cfg)
        val paused = sm.step(GazeFrameSample(faceDetected = false, eyesOpen = false, timestampMs = 1600L), cal, cfg)
        assertTrue(paused.isLookAwayPaused)
        assertFalse(paused.shouldSleepCamera)
        assertEquals(0f, paused.cueProgress, 0.001f)

        val asleep = sm.step(GazeFrameSample(faceDetected = false, eyesOpen = false, timestampMs = 6500L), cal, cfg)
        assertTrue(asleep.isLookAwayPaused)
        assertTrue(asleep.shouldSleepCamera)
    }

    @Test
    fun eyeFollowUpScrollsAsEyesMoveUpwardFromBottomZone() {
        val sm = GazeScrollStateMachine(emaAlpha = 1f)
        val cal = GazeCalibration(slope = 1f, intercept = 0f, rSquared = 0.95f, sampleCount = 24)
        val cfg = GazeScrollConfig(enabled = true, mode = GazeScrollMode.EYE_FOLLOW_UP, triggerZoneFraction = 0.25f)

        // Arm by entering bottom zone
        val armed = sm.step(GazeFrameSample(rawSignal = 0.86f, faceDetected = true, eyesOpen = true, timestampMs = 1000L), cal, cfg)
        assertTrue(armed.isInTriggerZone)
        assertEquals(0f, armed.followScrollViewportDelta, 0.001f)

        // Move eyes upward -> emits positive scroll delta
        val follow = sm.step(GazeFrameSample(rawSignal = 0.66f, faceDetected = true, eyesOpen = true, timestampMs = 1150L), cal, cfg)
        assertTrue(follow.isInTriggerZone)
        assertTrue("Expected positive scroll delta, got ${follow.followScrollViewportDelta}", follow.followScrollViewportDelta > 0.15f)

        // Reach upper third -> disarms
        val disarmed = sm.step(GazeFrameSample(rawSignal = 0.25f, faceDetected = true, eyesOpen = true, timestampMs = 1300L), cal, cfg)
        assertFalse(disarmed.isInTriggerZone)
    }

    @Test
    fun autoScrollSpeedScalesWithVerticalGazeAndPausesAtTop() {
        val sm = GazeScrollStateMachine(emaAlpha = 1f)
        val cal = GazeCalibration(slope = 1f, intercept = 0f, rSquared = 0.95f, sampleCount = 24)
        val cfg = GazeScrollConfig(enabled = true, mode = GazeScrollMode.AUTO_SCROLL_SPEED, triggerZoneFraction = 0.25f)

        val top = sm.step(GazeFrameSample(rawSignal = 0.10f, faceDetected = true, eyesOpen = true, timestampMs = 1000L), cal, cfg)
        assertEquals(0f, top.autoScrollSpeedMultiplier, 0.001f)

        val mid = sm.step(GazeFrameSample(rawSignal = 0.50f, faceDetected = true, eyesOpen = true, timestampMs = 1100L), cal, cfg)
        assertTrue("Expected moderate middle speed, got ${mid.autoScrollSpeedMultiplier}", mid.autoScrollSpeedMultiplier in 0.7f..1.1f)

        val bottom = sm.step(GazeFrameSample(rawSignal = 0.95f, faceDetected = true, eyesOpen = true, timestampMs = 1200L), cal, cfg)
        assertTrue("Expected fast bottom speed, got ${bottom.autoScrollSpeedMultiplier}", bottom.autoScrollSpeedMultiplier > 1.7f)
    }
}
