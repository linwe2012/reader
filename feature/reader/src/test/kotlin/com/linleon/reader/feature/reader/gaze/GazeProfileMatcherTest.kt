package com.linleon.reader.feature.reader.gaze

import com.linleon.reader.model.GazeCalibrationModel
import com.linleon.reader.model.GazeCalibrationProfile
import com.linleon.reader.model.GazePoseSignature
import com.linleon.reader.model.GazeProfileSelectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GazeProfileMatcherTest {
    private fun profile(
        id: String,
        label: String,
        pitch: Float,
        gravityY: Float,
        gravityZ: Float,
        irisScale: Float,
        rotation: Int = 0,
    ): GazeCalibrationProfile =
        GazeCalibrationProfile(
            id = id,
            label = label,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            cameraId = "1",
            displayRotationDegrees = rotation,
            model =
                GazeCalibrationModel(
                    slope = 1.2f,
                    intercept = 0.35f,
                    minValidSignal = -0.3f,
                    maxValidSignal = 0.5f,
                    rSquared = 0.96f,
                    medianAbsError = 0.03f,
                    maxHeldOutError = 0.07f,
                    sampleCount = 35,
                    eyeValidFraction = 0.98f,
                ),
            pose =
                GazePoseSignature(
                    pitchRad = pitch,
                    yawRad = 0f,
                    rollRad = 0f,
                    relativeIrisScale = irisScale,
                    interEyeSeparation = irisScale * 7.5f,
                    gravityX = 0f,
                    gravityY = gravityY,
                    gravityZ = gravityZ,
                    faceCenterX = 0.50f,
                    faceCenterY = 0.48f,
                    availableGroupsMask =
                        GazePoseSignature.GROUP_HEAD_POSE or
                            GazePoseSignature.GROUP_RELATIVE_SCALE or
                            GazePoseSignature.GROUP_GRAVITY or
                            GazePoseSignature.GROUP_FACE_CENTER,
                ),
        )

    private fun sample(
        ts: Long,
        pitch: Float,
        gravityY: Float,
        gravityZ: Float,
        irisScale: Float,
        hasGravity: Boolean = true,
        rotation: Int = 0,
    ): GazeFrameSample =
        GazeFrameSample(
            rawSignal = 0.1f,
            faceDetected = true,
            eyesOpen = true,
            confidence = 0.95f,
            eyeQuality = 0.95f,
            timestampMs = ts,
            captureTimestampMs = ts,
            cameraId = "1",
            displayRotationDegrees = rotation,
            poseFeatures =
                GazePoseFeatures(
                    pitchRad = pitch,
                    yawRad = 0f,
                    rollRad = 0f,
                    hasHeadPose = true,
                    relativeIrisScale = irisScale,
                    interEyeSeparation = irisScale * 7.5f,
                    hasRelativeScale = true,
                    gravityX = 0f,
                    gravityY = gravityY,
                    gravityZ = gravityZ,
                    hasGravity = hasGravity,
                    faceCenterX = 0.50f,
                    faceCenterY = 0.48f,
                    hasFaceCenter = true,
                ),
        )

    @Test
    fun sittingToLyingDownToSittingYieldsExactlyTwoSwitches() {
        val sitting = profile("sit", "Sitting", pitch = -0.15f, gravityY = 0.92f, gravityZ = 0.39f, irisScale = 0.030f)
        val lying = profile("lie", "Lying down", pitch = 0.25f, gravityY = 0.20f, gravityZ = 0.98f, irisScale = 0.042f)
        val profiles = listOf(sitting, lying)
        val matcher = GazeProfileMatcher()

        var now = 1000L
        var committedTransitions = 0
        var lastId: String? = null

        fun feed(
            durationMs: Long,
            pitch: Float,
            gy: Float,
            gz: Float,
            scale: Float,
        ) {
            val end = now + durationMs
            while (now < end) {
                now += 100L
                val decision =
                    matcher.evaluate(
                        sample = sample(now, pitch, gy, gz, scale),
                        profiles = profiles,
                        policy = GazeProfileSelectionPolicy.AUTO,
                        lockedProfileId = null,
                        autoApply = true,
                        nowMs = now,
                    )
                val id = decision.activeProfile?.id
                if (decision.switchedProfile && lastId != null && id != lastId) {
                    committedTransitions += 1
                }
                if (id != null) lastId = id
            }
        }

        // Start in Sitting
        feed(1_000L, -0.15f, 0.92f, 0.39f, 0.030f)
        assertEquals("sit", lastId)

        // Transition to Lying down (hold past 3s cooldown + 2s hold)
        feed(6_000L, 0.25f, 0.20f, 0.98f, 0.042f)
        assertEquals("lie", lastId)

        // Transition back to Sitting (hold past 3s cooldown + 2s hold)
        feed(6_000L, -0.15f, 0.92f, 0.39f, 0.030f)
        assertEquals("sit", lastId)

        assertEquals("Expected exactly 2 committed switches (Sit->Lie->Sit)", 2, committedTransitions)
    }

    @Test
    fun alternatingNearEqualScoresFor30SecondsYieldsZeroSwitches() {
        val p1 = profile("p1", "Sitting A", pitch = -0.15f, gravityY = 0.92f, gravityZ = 0.39f, irisScale = 0.030f)
        val p2 = profile("p2", "Sitting B", pitch = -0.11f, gravityY = 0.90f, gravityZ = 0.43f, irisScale = 0.031f)
        val profiles = listOf(p1, p2)
        val matcher = GazeProfileMatcher()

        // Lock initial match cleanly on p1
        var now = 1000L
        val init =
            matcher.evaluate(
                sample(now, -0.15f, 0.92f, 0.39f, 0.030f),
                listOf(p1),
                GazeProfileSelectionPolicy.AUTO,
                null,
                autoApply = true,
                nowMs = now,
            )
        assertEquals("p1", init.activeProfile?.id)

        var switches = 0
        repeat(300) { idx ->
            now += 100L
            val pitch = if (idx % 2 == 0) -0.135f else -0.125f
            val decision =
                matcher.evaluate(
                    sample(now, pitch, 0.91f, 0.41f, 0.0305f),
                    profiles,
                    GazeProfileSelectionPolicy.AUTO,
                    null,
                    autoApply = true,
                    nowMs = now,
                )
            if (decision.switchedProfile) switches += 1
        }
        assertEquals(0, switches)
    }

    @Test
    fun unfamiliarPosturePausesInsteadOfForcingClosestProfile() {
        val sitting = profile("sit", "Sitting", pitch = -0.15f, gravityY = 0.92f, gravityZ = 0.39f, irisScale = 0.030f)
        val matcher = GazeProfileMatcher()

        val decision =
            matcher.evaluate(
                sample = sample(1000L, pitch = 0.85f, gravityY = -0.80f, gravityZ = 0.60f, irisScale = 0.075f),
                profiles = listOf(sitting),
                policy = GazeProfileSelectionPolicy.AUTO,
                lockedProfileId = null,
                autoApply = true,
                nowMs = 1000L,
            )
        assertEquals(GazeProfileMatchStatus.AUTO_UNKNOWN_POSTURE, decision.status)
        assertNull(decision.activeProfile)
    }

    @Test
    fun lockedPolicyBypassesRankingButStillChecksGeometryCompatibility() {
        val sitting = profile("sit", "Sitting", pitch = -0.15f, gravityY = 0.92f, gravityZ = 0.39f, irisScale = 0.030f, rotation = 0)
        val lying = profile("lie", "Lying down", pitch = 0.25f, gravityY = 0.20f, gravityZ = 0.98f, irisScale = 0.042f, rotation = 0)
        val matcher = GazeProfileMatcher()

        // Reclining pose while locked to Sitting -> stays on Sitting
        val lockedDecision =
            matcher.evaluate(
                sample = sample(1000L, pitch = 0.25f, gravityY = 0.20f, gravityZ = 0.98f, irisScale = 0.042f, rotation = 0),
                profiles = listOf(sitting, lying),
                policy = GazeProfileSelectionPolicy.LOCKED,
                lockedProfileId = "sit",
                autoApply = true,
                nowMs = 1000L,
            )
        assertEquals(GazeProfileMatchStatus.LOCKED_ACTIVE, lockedDecision.status)
        assertEquals("sit", lockedDecision.activeProfile?.id)

        // Rotated screen -> locked profile is rejected as incompatible
        val rotatedDecision =
            matcher.evaluate(
                sample = sample(1200L, pitch = -0.15f, gravityY = 0.92f, gravityZ = 0.39f, irisScale = 0.030f, rotation = 90),
                profiles = listOf(sitting, lying),
                policy = GazeProfileSelectionPolicy.LOCKED,
                lockedProfileId = "sit",
                autoApply = true,
                nowMs = 1200L,
            )
        assertEquals(GazeProfileMatchStatus.LOCKED_INCOMPATIBLE, rotatedDecision.status)
        assertNull(rotatedDecision.activeProfile)
    }

    @Test
    fun missingGravityStillMatchesUsingHeadPoseAndScale() {
        val sitting = profile("sit", "Sitting", pitch = -0.15f, gravityY = 0.92f, gravityZ = 0.39f, irisScale = 0.030f)
        val matcher = GazeProfileMatcher()

        val decision =
            matcher.evaluate(
                sample = sample(1000L, pitch = -0.15f, gravityY = 0f, gravityZ = 0f, irisScale = 0.030f, hasGravity = false),
                profiles = listOf(sitting),
                policy = GazeProfileSelectionPolicy.AUTO,
                lockedProfileId = null,
                autoApply = true,
                nowMs = 1000L,
            )
        assertEquals(GazeProfileMatchStatus.AUTO_ACTIVE, decision.status)
        assertEquals("sit", decision.activeProfile?.id)
    }

    @Test
    fun coordinateTransformHandlesAllFourRotationsAndSingleMirror() {
        val mirrored = GazeCoordinateTransform.mapCameraPointToDisplay(0.25f, 0.40f, frontCameraMirrored = true)
        assertEquals(0.75f, mirrored.x, 0.001f)
        assertEquals(0.40f, mirrored.y, 0.001f)

        val unmirrored = GazeCoordinateTransform.mapCameraPointToDisplay(0.25f, 0.40f, frontCameraMirrored = false)
        assertEquals(0.25f, unmirrored.x, 0.001f)

        val g0 = GazeCoordinateTransform.remapGravityToDisplay(0f, 9.8f, 0f, 0)!!
        val g90 = GazeCoordinateTransform.remapGravityToDisplay(0f, 9.8f, 0f, 90)!!
        val g180 = GazeCoordinateTransform.remapGravityToDisplay(0f, 9.8f, 0f, 180)!!
        val g270 = GazeCoordinateTransform.remapGravityToDisplay(0f, 9.8f, 0f, 270)!!

        assertEquals(1f, g0.y, 0.001f)
        assertEquals(-1f, g90.x, 0.001f)
        assertEquals(-1f, g180.y, 0.001f)
        assertEquals(1f, g270.x, 0.001f)
        assertFalse(GazeCoordinateTransform.remapGravityToDisplay(Float.NaN, 1f, 0f, 0) != null)
    }
}
