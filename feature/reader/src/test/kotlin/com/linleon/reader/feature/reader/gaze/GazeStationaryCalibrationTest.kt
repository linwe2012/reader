package com.linleon.reader.feature.reader.gaze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GazeStationaryCalibrationTest {
    private fun poseAt(
        pitch: Float = -0.12f,
        yaw: Float = 0.01f,
        roll: Float = 0f,
    ): GazePoseFeatures =
        GazePoseFeatures(
            pitchRad = pitch,
            yawRad = yaw,
            rollRad = roll,
            hasHeadPose = true,
            relativeIrisScale = 0.030f,
            interEyeSeparation = 0.22f,
            hasRelativeScale = true,
            gravityX = 0f,
            gravityY = 0.90f,
            gravityZ = 0.43f,
            hasGravity = true,
            faceCenterX = 0.50f,
            faceCenterY = 0.48f,
            hasFaceCenter = true,
        )

    private fun sampleFor(
        signal: Float,
        captureMs: Long,
        eyesOpen: Boolean = true,
        pose: GazePoseFeatures = poseAt(),
    ): GazeFrameSample =
        GazeFrameSample(
            rawSignal = signal,
            faceDetected = true,
            eyesOpen = eyesOpen,
            confidence = if (eyesOpen) 0.95f else 0.2f,
            eyeQuality = if (eyesOpen) 0.92f else 0.1f,
            timestampMs = captureMs,
            captureTimestampMs = captureMs,
            poseFeatures = pose,
            cameraId = "1",
            displayRotationDegrees = 0,
        )

    @Test
    fun delayedFrameFromPreviousTargetCannotContaminateNextTarget() {
        var nowMs = 1000L
        val coordinator =
            StationaryCalibrationCoordinator(
                clockMs = { nowMs },
                transitionDurationMs = 150L,
                settleDurationMs = 250L,
                minCollectDurationMs = 400L,
                minSamplesPerPoint = 5,
            )

        // Acquire face
        coordinator.onSample(sampleFor(signal = 0.10f, captureMs = nowMs), nowMs)
        // Finish settle -> collecting target 0
        nowMs += 300L
        coordinator.tick(nowMs)
        assertEquals(StationaryCalibrationPhase.COLLECTING, coordinator.currentState().phase)
        val target0CollectStart = nowMs

        // Feed 5 clean samples over 450ms for target 0 -> advances to target 1 (TRANSITIONING)
        repeat(5) { idx ->
            nowMs = target0CollectStart + 100L * (idx + 1)
            coordinator.onSample(sampleFor(signal = 0.10f, captureMs = nowMs), nowMs)
        }
        assertEquals(1, coordinator.currentState().targetIndex)
        assertEquals(StationaryCalibrationPhase.TRANSITIONING, coordinator.currentState().phase)

        // Advance past transition (150ms) + settle (250ms) -> now COLLECTING target 1
        val target1Start = nowMs + 450L
        nowMs = target1Start
        coordinator.tick(nowMs)
        assertEquals(StationaryCalibrationPhase.COLLECTING, coordinator.currentState().phase)
        assertEquals(0, coordinator.currentState().collectedOnPoint)

        // Inject a delayed frame whose capture timestamp was BEFORE target 1's collection window opened!
        val delayedFrame = sampleFor(signal = 0.99f, captureMs = target1Start - 100L)
        nowMs += 50L
        val afterDelayed = coordinator.onSample(delayedFrame, nowMs)
        assertEquals("Delayed frame from previous target must be ignored", 0, afterDelayed.collectedOnPoint)
    }

    @Test
    fun fullStationarySequenceWithOutlierAndBlinkPassesHeldOutValidation() {
        var nowMs = 1000L
        val coordinator =
            StationaryCalibrationCoordinator(
                clockMs = { nowMs },
                profileId = "sit-1",
                profileLabel = "Sitting",
                triggerThresholdY = 0.74f,
            )

        // Acquire face
        coordinator.onSample(sampleFor(signal = 0.1f, captureMs = nowMs), nowMs)
        nowMs += 300L
        coordinator.tick(nowMs)

        // True linear relationship: signal = -0.3 + 0.8 * y  =>  y = 1.25 * signal + 0.375
        for (targetIdx in StationaryCalibrationCoordinator.DEFAULT_TARGETS.indices) {
            val state = coordinator.currentState()
            if (state.phase != StationaryCalibrationPhase.COLLECTING) {
                nowMs += 450L
                coordinator.tick(nowMs)
            }
            val target = coordinator.currentState().currentTarget
            val expectedSignal = -0.3f + 0.8f * target.yFraction

            // Insert a blink on target 0 to confirm progress pauses cleanly
            if (targetIdx == 0) {
                nowMs += 60L
                val duringBlink = coordinator.onSample(sampleFor(signal = 0f, captureMs = nowMs, eyesOpen = false), nowMs)
                assertTrue(duringBlink.isPausedForBlink)
            }

            // Collect 6 samples including 1 wild outlier on target 2
            repeat(6) { idx ->
                nowMs += 85L
                val sig = if (targetIdx == 2 && idx == 3) 4.5f else expectedSignal
                coordinator.onSample(sampleFor(signal = sig, captureMs = nowMs), nowMs)
            }
        }

        val finalState = coordinator.currentState()
        assertEquals(StationaryCalibrationPhase.COMPLETED, finalState.phase)
        val profile = finalState.completedProfile
        assertNotNull(profile)
        profile!!
        assertEquals("sit-1", profile.id)
        assertEquals("Sitting", profile.label)
        assertTrue("Expected median abs error <= 0.08, got ${profile.model.medianAbsError}", profile.model.medianAbsError <= 0.08f)
        assertTrue("Expected max held-out error <= 0.15, got ${profile.model.maxHeldOutError}", profile.model.maxHeldOutError <= 0.15f)
        assertEquals(0.50f, profile.model.mapToScreenY(0.10f), 0.03f)
    }

    @Test
    fun flatSignalFailsCleanlyWithoutProducingProfile() {
        var nowMs = 1000L
        val coordinator = StationaryCalibrationCoordinator(clockMs = { nowMs })
        coordinator.onSample(sampleFor(signal = 0.2f, captureMs = nowMs), nowMs)
        nowMs += 300L
        coordinator.tick(nowMs)

        repeat(StationaryCalibrationCoordinator.DEFAULT_TARGETS.size) {
            if (coordinator.currentState().phase != StationaryCalibrationPhase.COLLECTING) {
                nowMs += 450L
                coordinator.tick(nowMs)
            }
            repeat(5) {
                nowMs += 90L
                coordinator.onSample(sampleFor(signal = 0.20f, captureMs = nowMs), nowMs)
            }
        }

        val finalState = coordinator.currentState()
        assertEquals(StationaryCalibrationPhase.FAILED, finalState.phase)
        assertEquals(CalibrationFailureReason.FLAT_OR_INVERTED_SIGNAL, finalState.failureReason)
        assertNull(finalState.completedProfile)
    }

    @Test
    fun poseDriftRetriesPointAndFailsAfterMaxRetries() {
        var nowMs = 1000L
        val coordinator = StationaryCalibrationCoordinator(clockMs = { nowMs }, maxPointRetries = 2)
        coordinator.onSample(sampleFor(signal = 0.1f, captureMs = nowMs, pose = poseAt(pitch = 0f)), nowMs)
        nowMs += 300L
        coordinator.tick(nowMs)

        repeat(3) {
            if (coordinator.currentState().phase != StationaryCalibrationPhase.COLLECTING) {
                nowMs += 300L
                coordinator.tick(nowMs)
            }
            nowMs += 90L
            coordinator.onSample(sampleFor(signal = 0.1f, captureMs = nowMs, pose = poseAt(pitch = 0f)), nowMs)
            nowMs += 90L
            coordinator.onSample(sampleFor(signal = 0.1f, captureMs = nowMs, pose = poseAt(pitch = 0.45f)), nowMs)
        }

        val state = coordinator.currentState()
        assertEquals(StationaryCalibrationPhase.FAILED, state.phase)
        assertEquals(CalibrationFailureReason.POSE_UNSTABLE, state.failureReason)
    }

    @Test
    fun clampTargetsRespectsSafeInsets() {
        val clamped =
            StationaryCalibrationCoordinator.clampTargets(
                minX = 0.20f,
                maxX = 0.80f,
                minY = 0.18f,
                maxY = 0.82f,
            )
        assertTrue(clamped.all { it.xFraction in 0.20f..0.80f })
        assertTrue(clamped.all { it.yFraction in 0.18f..0.82f })
    }

    @Test
    fun steadyHeadNarrowIrisSpanAndHighTriggerThresholdStillPass() {
        var nowMs = 1000L
        val clamped =
            StationaryCalibrationCoordinator.clampTargets(
                minX = 0.12f,
                maxX = 0.88f,
                minY = 0.18f,
                maxY = 0.84f,
            )
        val coordinator =
            StationaryCalibrationCoordinator(
                clockMs = { nowMs },
                triggerThresholdY = 0.85f,
                targets = clamped,
            )

        coordinator.onSample(sampleFor(signal = 0.20f, captureMs = nowMs), nowMs)
        nowMs += 300L
        coordinator.tick(nowMs)

        // Steady head, eyes-only movement: total signal span ~0.025 (slope ~26.4)
        for (targetIdx in clamped.indices) {
            if (coordinator.currentState().phase != StationaryCalibrationPhase.COLLECTING) {
                nowMs += 450L
                coordinator.tick(nowMs)
            }
            val target = coordinator.currentState().currentTarget
            val expectedSignal = 0.20f + 0.038f * target.yFraction
            repeat(5) {
                nowMs += 90L
                coordinator.onSample(sampleFor(signal = expectedSignal, captureMs = nowMs), nowMs)
            }
        }

        val finalState = coordinator.currentState()
        assertEquals(StationaryCalibrationPhase.COMPLETED, finalState.phase)
        assertNotNull(finalState.completedProfile)
    }

    @Test
    fun decodeHeadPoseRadReturnsPositivePitchWhenNoddingDownForBothLayouts() {
        val pitchDown = 0.25f
        val c = kotlin.math.cos(pitchDown.toDouble()).toFloat()
        val s = kotlin.math.sin(pitchDown.toDouble()).toFloat()

        // Column-major Rx(+pitchDown) with translation in m[12..14]
        val colMajor =
            floatArrayOf(
                1f,
                0f,
                0f,
                0f,
                0f,
                c,
                s,
                0f,
                0f,
                -s,
                c,
                0f,
                0.5f,
                -1.2f,
                -35f,
                1f,
            )
        // Row-major Rx(+pitchDown) with translation in m[3], m[7], m[11]
        val rowMajor =
            floatArrayOf(
                1f,
                0f,
                0f,
                0.5f,
                0f,
                c,
                -s,
                -1.2f,
                0f,
                s,
                c,
                -35f,
                0f,
                0f,
                0f,
                1f,
            )

        val colDecoded = GazeTrackerEngine.decodeHeadPoseRad(colMajor)
        val rowDecoded = GazeTrackerEngine.decodeHeadPoseRad(rowMajor)
        assertNotNull(colDecoded)
        assertNotNull(rowDecoded)
        assertEquals(pitchDown, colDecoded!!.first, 1e-4f)
        assertEquals(pitchDown, rowDecoded!!.first, 1e-4f)
    }

    @Test
    fun cornerReferencedIrisDropIncreasesMonotonicallyLookingDownEvenWithRoll() {
        val lookingUp =
            GazeTrackerEngine.computeCornerReferencedIrisDrop(
                outerX = 0.30f,
                outerY = 0.40f,
                innerX = 0.40f,
                innerY = 0.42f,
                irisX = 0.35f,
                irisY = 0.39f,
                eyeWidth = 0.102f,
            )
        val lookingDown =
            GazeTrackerEngine.computeCornerReferencedIrisDrop(
                outerX = 0.30f,
                outerY = 0.40f,
                innerX = 0.40f,
                innerY = 0.42f,
                irisX = 0.35f,
                irisY = 0.44f,
                eyeWidth = 0.102f,
            )
        assertTrue("Expected lookingDown ($lookingDown) > lookingUp ($lookingUp)", lookingDown > lookingUp + 0.3f)
    }
}
