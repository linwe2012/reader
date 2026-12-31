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
        assertEquals(GazeSessionState.SLEEPING, asleep.sessionState)
    }

    @Test
    fun eyeFollowUpScrollsAsEyesMoveUpwardFromBottomZone() {
        val sm = GazeScrollStateMachine(emaAlpha = 1f)
        val cal = GazeCalibration(slope = 1f, intercept = 0f, rSquared = 0.95f, sampleCount = 24)
        val cfg = GazeScrollConfig(enabled = true, mode = GazeScrollMode.EYE_FOLLOW_UP, triggerZoneFraction = 0.25f)

        val armed = sm.step(GazeFrameSample(rawSignal = 0.86f, faceDetected = true, eyesOpen = true, timestampMs = 1000L), cal, cfg)
        assertTrue(armed.isInTriggerZone)
        assertEquals(0f, armed.followScrollViewportDelta, 0.001f)

        val follow = sm.step(GazeFrameSample(rawSignal = 0.66f, faceDetected = true, eyesOpen = true, timestampMs = 1150L), cal, cfg)
        assertTrue(follow.isInTriggerZone)
        assertTrue("Expected positive scroll delta, got ${follow.followScrollViewportDelta}", follow.followScrollViewportDelta > 0.15f)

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

    @Test
    fun blinkAndStaleFramesAndOldGenerationCannotEmitScroll() {
        val sm = GazeScrollStateMachine(emaAlpha = 1f, maxSampleAgeMs = 500L)
        sm.reset(sessionGeneration = 2L)
        val cal = GazeCalibration(slope = 1f, intercept = 0f, rSquared = 0.95f, sampleCount = 24)
        val cfg = GazeScrollConfig(enabled = true, mode = GazeScrollMode.AUTO_SCROLL_SPEED, triggerZoneFraction = 0.25f)

        // Late callback from generation 1 is rejected
        val oldGen =
            sm.step(
                GazeFrameSample(rawSignal = 0.95f, faceDetected = true, eyesOpen = true, timestampMs = 1000L, sessionGeneration = 1L),
                cal,
                cfg,
                nowMs = 1000L,
            )
        assertEquals(0f, oldGen.autoScrollSpeedMultiplier, 0.001f)

        // Stale frame (age 800ms > 500ms) is rejected
        val stale =
            sm.step(
                GazeFrameSample(
                    rawSignal = 0.95f,
                    faceDetected = true,
                    eyesOpen = true,
                    timestampMs = 1000L,
                    captureTimestampMs = 1000L,
                    sessionGeneration = 2L,
                ),
                cal,
                cfg,
                nowMs = 1800L,
            )
        assertEquals(0f, stale.autoScrollSpeedMultiplier, 0.001f)
        assertTrue(stale.isLookAwayPaused)

        // Blink immediately stops auto-scroll speed
        val active =
            sm.step(
                GazeFrameSample(rawSignal = 0.90f, faceDetected = true, eyesOpen = true, timestampMs = 2000L, sessionGeneration = 2L),
                cal,
                cfg,
                nowMs = 2000L,
            )
        assertTrue(active.autoScrollSpeedMultiplier > 1.5f)

        val blink =
            sm.step(
                GazeFrameSample(rawSignal = 0.90f, faceDetected = true, eyesOpen = false, timestampMs = 2100L, sessionGeneration = 2L),
                cal,
                cfg,
                nowMs = 2100L,
            )
        assertEquals(0f, blink.autoScrollSpeedMultiplier, 0.001f)
        assertFalse(blink.triggerDiscreteAdvance)
    }

    @Test
    fun profileSwitchWhileArmedRequiresNeutralBeforeRearming() {
        val sm = GazeScrollStateMachine(emaAlpha = 1f)
        val cal = GazeCalibration(slope = 1f, intercept = 0f, rSquared = 0.95f, sampleCount = 24)
        val cfg =
            GazeScrollConfig(
                enabled = true,
                mode = GazeScrollMode.DWELL_ADVANCE,
                triggerZoneFraction = 0.25f,
                dwellDurationMs = 500L,
            )

        // Build dwell in bottom zone
        sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 1000L), cal, cfg)
        val midDwell = sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 1300L), cal, cfg)
        assertTrue(midDwell.cueProgress > 0.5f)

        // Switch profile -> dwell cleared and staying at 0.85 cannot fire until neutral
        sm.onProfileSwitchedOrTakeover()
        val afterSwitch1 = sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 1600L), cal, cfg)
        val afterSwitch2 = sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 2200L), cal, cfg)
        assertFalse(afterSwitch1.triggerDiscreteAdvance)
        assertFalse(afterSwitch2.triggerDiscreteAdvance)
        assertEquals(0f, afterSwitch2.cueProgress, 0.001f)

        // Return to neutral (0.40) -> unlocks rearming
        sm.step(GazeFrameSample(rawSignal = 0.40f, faceDetected = true, eyesOpen = true, timestampMs = 2400L), cal, cfg)
        sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 2600L), cal, cfg)
        val rearmed = sm.step(GazeFrameSample(rawSignal = 0.85f, faceDetected = true, eyesOpen = true, timestampMs = 3150L), cal, cfg)
        assertTrue(rearmed.triggerDiscreteAdvance)
    }

    @Test
    fun manualTakeoverAndNonTrackingStatesBlockCommands() {
        val sm = GazeScrollStateMachine(emaAlpha = 1f)
        val cal = GazeCalibration(slope = 1f, intercept = 0f, rSquared = 0.95f, sampleCount = 24)
        val cfg = GazeScrollConfig(enabled = true, mode = GazeScrollMode.AUTO_SCROLL_SPEED)
        val sample = GazeFrameSample(rawSignal = 0.95f, faceDetected = true, eyesOpen = true, timestampMs = 1000L)

        val duringCal = sm.step(sample, cal, cfg, sessionState = GazeSessionState.CALIBRATING)
        assertEquals(0f, duringCal.autoScrollSpeedMultiplier, 0.001f)

        val duringTakeover = sm.step(sample, cal, cfg, sessionState = GazeSessionState.TRACKING, manualTakeoverActive = true)
        assertEquals(0f, duringTakeover.autoScrollSpeedMultiplier, 0.001f)
        assertEquals(GazeSessionState.PAUSED, duringTakeover.sessionState)
    }

    @Test
    fun oneEuroFilterResetsAfterLongGapAndTracksStep() {
        val filter = OneEuroFilter(minCutoffHz = 1.4f, beta = 4.0f, maxGapMs = 450L)
        val y0 = filter.filter(0.20f, 1000L)
        val y1 = filter.filter(0.22f, 1100L)
        assertEquals(0.20f, y0, 0.001f)
        assertTrue(y1 in 0.20f..0.22f)

        // Long gap (> 450ms) snaps cleanly to new observation without stale lag
        val afterGap = filter.filter(0.85f, 2000L)
        assertEquals(0.85f, afterGap, 0.001f)
    }
}
