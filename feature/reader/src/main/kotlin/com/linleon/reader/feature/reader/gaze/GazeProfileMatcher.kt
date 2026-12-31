package com.linleon.reader.feature.reader.gaze

import com.linleon.reader.model.GazeCalibrationProfile
import com.linleon.reader.model.GazePoseSignature
import com.linleon.reader.model.GazeProfileSelectionPolicy
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Status of live posture-to-profile matching. */
enum class GazeProfileMatchStatus {
    NO_COMPATIBLE_PROFILES,
    LOCKED_ACTIVE,
    LOCKED_INCOMPATIBLE,
    AUTO_ACTIVE,
    AUTO_ACQUIRING,
    AUTO_AMBIGUOUS,
    AUTO_UNKNOWN_POSTURE,
}

/** Deterministic output emitted by [GazeProfileMatcher.evaluate]. */
data class GazeProfileMatchDecision(
    val status: GazeProfileMatchStatus,
    val activeProfile: GazeCalibrationProfile?,
    val switchedProfile: Boolean,
    val activeScore: Float?,
    val runnerUpScore: Float?,
    val observedBestProfileId: String?,
)

/**
 * Pure-Kotlin posture matcher (Phase 4).
 *
 * - Evaluates a ~0.8 s rolling median of valid pose samples.
 * - Computes weighted RMS normalized distance across head pose (40%), relative scale (25%),
 *   gravity (20%), and face center (15%), renormalized over available groups.
 * - Requires head pose plus at least one other independent group to rank candidates.
 * - Enforces the switching contract: ≥ 20% better score for 2 continuous seconds, 3 s cooldown,
 *   no missing-time accumulation during blinks, and never forcing an ambiguous or unknown posture.
 */
class GazeProfileMatcher(
    private val rollingWindowMs: Long = 800L,
    private val absoluteAcceptThreshold: Float = 2.2f,
    private val safeRetainThreshold: Float = 2.6f,
    private val minRunnerUpMarginRatio: Float = 0.15f,
    private val switchImprovementRatio: Float = 0.20f,
    private val switchHoldDurationMs: Long = 2_000L,
    private val switchCooldownMs: Long = 3_000L,
) {
    private data class TimestampedPose(
        val timestampMs: Long,
        val pose: GazePoseFeatures,
    )

    private val window = ArrayDeque<TimestampedPose>()
    private var committedProfileId: String? = null
    private var pendingCandidateId: String? = null
    private var pendingCandidateAccumMs: Long = 0L
    private var lastValidSampleMs: Long = 0L
    private var cooldownUntilMs: Long = 0L
    private var lastDisplayRotation: Int? = null

    fun reset() {
        window.clear()
        committedProfileId = null
        pendingCandidateId = null
        pendingCandidateAccumMs = 0L
        lastValidSampleMs = 0L
        cooldownUntilMs = 0L
        lastDisplayRotation = null
    }

    fun evaluate(
        sample: GazeFrameSample,
        profiles: List<GazeCalibrationProfile>,
        policy: GazeProfileSelectionPolicy,
        lockedProfileId: String?,
        autoApply: Boolean,
        nowMs: Long = sample.captureTimestampMs.takeIf { it > 0L } ?: sample.timestampMs,
    ): GazeProfileMatchDecision {
        // Rotation changes pause output and clear rolling posture history so axes are never mixed.
        if (lastDisplayRotation != null && lastDisplayRotation != sample.displayRotationDegrees) {
            window.clear()
            pendingCandidateId = null
            pendingCandidateAccumMs = 0L
        }
        lastDisplayRotation = sample.displayRotationDegrees

        // Locked policy bypasses ranking, but still enforces version/camera/rotation compatibility.
        if (policy == GazeProfileSelectionPolicy.LOCKED) {
            val locked = lockedProfileId?.let { id -> profiles.firstOrNull { it.id == id } }
            return when {
                locked == null ->
                    GazeProfileMatchDecision(
                        status = GazeProfileMatchStatus.NO_COMPATIBLE_PROFILES,
                        activeProfile = null,
                        switchedProfile = false,
                        activeScore = null,
                        runnerUpScore = null,
                        observedBestProfileId = null,
                    )
                !locked.isGeometryCompatible(sample.cameraId, sample.displayRotationDegrees) ->
                    GazeProfileMatchDecision(
                        status = GazeProfileMatchStatus.LOCKED_INCOMPATIBLE,
                        activeProfile = null,
                        switchedProfile = false,
                        activeScore = null,
                        runnerUpScore = null,
                        observedBestProfileId = null,
                    )
                else -> {
                    val changed = committedProfileId != null && committedProfileId != locked.id
                    committedProfileId = locked.id
                    GazeProfileMatchDecision(
                        status = GazeProfileMatchStatus.LOCKED_ACTIVE,
                        activeProfile = locked,
                        switchedProfile = changed,
                        activeScore = null,
                        runnerUpScore = null,
                        observedBestProfileId = locked.id,
                    )
                }
            }
        }

        val compatible =
            profiles.filter { it.isGeometryCompatible(sample.cameraId, sample.displayRotationDegrees) }
        if (compatible.isEmpty()) {
            committedProfileId = null
            pendingCandidateId = null
            pendingCandidateAccumMs = 0L
            return GazeProfileMatchDecision(
                status = GazeProfileMatchStatus.NO_COMPATIBLE_PROFILES,
                activeProfile = null,
                switchedProfile = false,
                activeScore = null,
                runnerUpScore = null,
                observedBestProfileId = null,
            )
        }

        // Blink or invalid eyes: do not count missing time toward a pending switch.
        if (!sample.isValidForGaze || sample.poseFeatures.availableGroupsMask == 0) {
            lastValidSampleMs = 0L
            val retained = committedProfileId?.let { id -> compatible.firstOrNull { it.id == id } }
            return GazeProfileMatchDecision(
                status = if (retained != null) GazeProfileMatchStatus.AUTO_ACTIVE else GazeProfileMatchStatus.AUTO_ACQUIRING,
                activeProfile = retained,
                switchedProfile = false,
                activeScore = null,
                runnerUpScore = null,
                observedBestProfileId = null,
            )
        }

        val dtValidMs =
            if (lastValidSampleMs == 0L) {
                0L
            } else {
                (nowMs - lastValidSampleMs).coerceIn(0L, 400L)
            }
        lastValidSampleMs = nowMs

        window.addLast(TimestampedPose(nowMs, sample.poseFeatures))
        while (window.isNotEmpty() && nowMs - window.first().timestampMs > rollingWindowMs) {
            window.removeFirst()
        }

        val aggregatedPose = aggregateWindow(window)
        val scored =
            compatible
                .mapNotNull { profile ->
                    val score = scoreProfile(aggregatedPose, profile.pose) ?: return@mapNotNull null
                    profile to score
                }.sortedBy { it.second }

        if (scored.isEmpty()) {
            pendingCandidateId = null
            pendingCandidateAccumMs = 0L
            return GazeProfileMatchDecision(
                status = GazeProfileMatchStatus.AUTO_ACQUIRING,
                activeProfile = null,
                switchedProfile = false,
                activeScore = null,
                runnerUpScore = null,
                observedBestProfileId = null,
            )
        }

        val (bestProfile, bestScore) = scored[0]
        val runnerUpScore = scored.getOrNull(1)?.second
        val isClearlySeparated =
            runnerUpScore == null || (runnerUpScore - bestScore) / max(runnerUpScore, 1e-4f) >= minRunnerUpMarginRatio
        val passesAbsolute = bestScore <= absoluteAcceptThreshold

        // Observation-only mode: report best observed candidate without auto-switching away from committed profile.
        if (!autoApply) {
            val current =
                committedProfileId?.let { id -> compatible.firstOrNull { it.id == id } }
                    ?: compatible.firstOrNull()
            committedProfileId = current?.id
            return GazeProfileMatchDecision(
                status = if (current != null) GazeProfileMatchStatus.AUTO_ACTIVE else GazeProfileMatchStatus.AUTO_ACQUIRING,
                activeProfile = current,
                switchedProfile = false,
                activeScore = bestScore,
                runnerUpScore = runnerUpScore,
                observedBestProfileId = if (passesAbsolute) bestProfile.id else null,
            )
        }

        val currentProfile = committedProfileId?.let { id -> compatible.firstOrNull { it.id == id } }
        val currentScore = currentProfile?.let { cur -> scored.firstOrNull { it.first.id == cur.id }?.second }

        // Case A: Starting in Auto with no committed profile yet.
        if (currentProfile == null) {
            if (passesAbsolute && isClearlySeparated) {
                committedProfileId = bestProfile.id
                cooldownUntilMs = nowMs + switchCooldownMs
                pendingCandidateId = null
                pendingCandidateAccumMs = 0L
                return GazeProfileMatchDecision(
                    status = GazeProfileMatchStatus.AUTO_ACTIVE,
                    activeProfile = bestProfile,
                    switchedProfile = true,
                    activeScore = bestScore,
                    runnerUpScore = runnerUpScore,
                    observedBestProfileId = bestProfile.id,
                )
            }
            return GazeProfileMatchDecision(
                status = if (!passesAbsolute) GazeProfileMatchStatus.AUTO_UNKNOWN_POSTURE else GazeProfileMatchStatus.AUTO_AMBIGUOUS,
                activeProfile = null,
                switchedProfile = false,
                activeScore = bestScore,
                runnerUpScore = runnerUpScore,
                observedBestProfileId = if (passesAbsolute) bestProfile.id else null,
            )
        }

        // Case B: Unfamiliar posture where even the best candidate fails the absolute gate.
        if (!passesAbsolute) {
            pendingCandidateId = null
            pendingCandidateAccumMs = 0L
            val currentStillSafe = currentScore != null && currentScore <= safeRetainThreshold
            return if (currentStillSafe) {
                GazeProfileMatchDecision(
                    status = GazeProfileMatchStatus.AUTO_ACTIVE,
                    activeProfile = currentProfile,
                    switchedProfile = false,
                    activeScore = currentScore,
                    runnerUpScore = runnerUpScore,
                    observedBestProfileId = null,
                )
            } else {
                GazeProfileMatchDecision(
                    status = GazeProfileMatchStatus.AUTO_UNKNOWN_POSTURE,
                    activeProfile = null,
                    switchedProfile = false,
                    activeScore = bestScore,
                    runnerUpScore = runnerUpScore,
                    observedBestProfileId = null,
                )
            }
        }

        // Case C: Current profile is still the best match -> keep it.
        if (bestProfile.id == currentProfile.id) {
            pendingCandidateId = null
            pendingCandidateAccumMs = 0L
            return GazeProfileMatchDecision(
                status = GazeProfileMatchStatus.AUTO_ACTIVE,
                activeProfile = currentProfile,
                switchedProfile = false,
                activeScore = bestScore,
                runnerUpScore = runnerUpScore,
                observedBestProfileId = bestProfile.id,
            )
        }

        // Case D: Another profile ranks first. Check >= 20% improvement + 2 s hold + cooldown.
        val curScoreVal = currentScore ?: Float.POSITIVE_INFINITY
        val improvementRatio =
            if (curScoreVal.isFinite() && curScoreVal > 1e-4f) {
                (curScoreVal - bestScore) / curScoreVal
            } else {
                1f
            }
        val qualifiesForSwitch =
            nowMs >= cooldownUntilMs &&
                isClearlySeparated &&
                improvementRatio >= switchImprovementRatio

        if (qualifiesForSwitch) {
            if (pendingCandidateId == bestProfile.id) {
                pendingCandidateAccumMs += dtValidMs
            } else {
                pendingCandidateId = bestProfile.id
                pendingCandidateAccumMs = dtValidMs
            }
            if (pendingCandidateAccumMs >= switchHoldDurationMs) {
                committedProfileId = bestProfile.id
                cooldownUntilMs = nowMs + switchCooldownMs
                pendingCandidateId = null
                pendingCandidateAccumMs = 0L
                return GazeProfileMatchDecision(
                    status = GazeProfileMatchStatus.AUTO_ACTIVE,
                    activeProfile = bestProfile,
                    switchedProfile = true,
                    activeScore = bestScore,
                    runnerUpScore = runnerUpScore,
                    observedBestProfileId = bestProfile.id,
                )
            }
        } else {
            pendingCandidateId = null
            pendingCandidateAccumMs = 0L
        }

        // While waiting or ambiguous, retain current profile only if it remains within its safe range.
        val retainCurrent = currentScore != null && currentScore <= safeRetainThreshold
        return GazeProfileMatchDecision(
            status = if (retainCurrent) GazeProfileMatchStatus.AUTO_ACTIVE else GazeProfileMatchStatus.AUTO_AMBIGUOUS,
            activeProfile = if (retainCurrent) currentProfile else null,
            switchedProfile = false,
            activeScore = currentScore ?: bestScore,
            runnerUpScore = runnerUpScore,
            observedBestProfileId = bestProfile.id,
        )
    }

    companion object {
        private const val WEIGHT_HEAD_POSE = 0.40f
        private const val WEIGHT_RELATIVE_SCALE = 0.25f
        private const val WEIGHT_GRAVITY = 0.20f
        private const val WEIGHT_FACE_CENTER = 0.15f
        private const val MAX_FEATURE_Z = 5.0f

        // Nonzero spread floors tuned so a single still calibration does not over-penalize natural reading motion.
        private const val FLOOR_PITCH_RAD = 0.10f
        private const val FLOOR_YAW_RAD = 0.12f
        private const val FLOOR_ROLL_RAD = 0.12f
        private const val FLOOR_LOG_SCALE = 0.12f
        private const val FLOOR_GRAVITY_RAD = 0.16f
        private const val FLOOR_FACE_CENTER = 0.10f

        private fun aggregateWindow(window: ArrayDeque<TimestampedPose>): GazePoseFeatures {
            val poses = window.map { it.pose }
            val sig = StationaryCalibrationCoordinator.buildPoseSignature(poses)
            return GazePoseFeatures(
                pitchRad = sig.pitchRad,
                yawRad = sig.yawRad,
                rollRad = sig.rollRad,
                hasHeadPose = sig.hasHeadPose,
                relativeIrisScale = sig.relativeIrisScale,
                interEyeSeparation = sig.interEyeSeparation,
                hasRelativeScale = sig.hasRelativeScale,
                gravityX = sig.gravityX,
                gravityY = sig.gravityY,
                gravityZ = sig.gravityZ,
                hasGravity = sig.hasGravity,
                faceCenterX = sig.faceCenterX,
                faceCenterY = sig.faceCenterY,
                hasFaceCenter = sig.hasFaceCenter,
            )
        }

        /**
         * Returns the weighted RMS normalized distance between [live] and [target], or `null` when
         * insufficient evidence is available (requires head pose + at least 1 other independent group).
         */
        internal fun scoreProfile(
            live: GazePoseFeatures,
            target: GazePoseSignature,
        ): Float? {
            if (!live.hasHeadPose || !target.hasHeadPose) return null

            var weightSum = 0f
            var weightedSqSum = 0f
            var groupCount = 0

            // 1. Head pose (40%)
            run {
                val dp = abs(live.pitchRad - target.pitchRad) / max(target.pitchSpreadRad, FLOOR_PITCH_RAD)
                val dy = abs(live.yawRad - target.yawRad) / max(target.yawSpreadRad, FLOOR_YAW_RAD)
                val dr = abs(live.rollRad - target.rollRad) / max(target.rollSpreadRad, FLOOR_ROLL_RAD)
                val z = sqrt((dp * dp + dy * dy + dr * dr) / 3f).coerceAtMost(MAX_FEATURE_Z)
                weightedSqSum += WEIGHT_HEAD_POSE * z * z
                weightSum += WEIGHT_HEAD_POSE
                groupCount += 1
            }

            // 2. Relative distance / scale (25%)
            if (live.hasRelativeScale && target.hasRelativeScale && live.relativeIrisScale > 0f && target.relativeIrisScale > 0f) {
                val logRatio = abs(ln((live.relativeIrisScale / target.relativeIrisScale).toDouble()).toFloat())
                val spreadLog = max(target.relativeIrisScaleSpread / target.relativeIrisScale, FLOOR_LOG_SCALE)
                val z = (logRatio / spreadLog).coerceAtMost(MAX_FEATURE_Z)
                weightedSqSum += WEIGHT_RELATIVE_SCALE * z * z
                weightSum += WEIGHT_RELATIVE_SCALE
                groupCount += 1
            }

            // 3. Phone gravity vector (20%)
            if (live.hasGravity && target.hasGravity) {
                val dot =
                    (
                        live.gravityX * target.gravityX +
                            live.gravityY * target.gravityY +
                            live.gravityZ * target.gravityZ
                    ).coerceIn(-1f, 1f)
                val angleRad = acos(dot.toDouble()).toFloat()
                val z = (angleRad / max(target.gravitySpreadRad, FLOOR_GRAVITY_RAD)).coerceAtMost(MAX_FEATURE_Z)
                weightedSqSum += WEIGHT_GRAVITY * z * z
                weightSum += WEIGHT_GRAVITY
                groupCount += 1
            }

            // 4. Normalized face center (15%)
            if (live.hasFaceCenter && target.hasFaceCenter) {
                val dx = live.faceCenterX - target.faceCenterX
                val dy = live.faceCenterY - target.faceCenterY
                val dist = sqrt(dx * dx + dy * dy)
                val z = (dist / max(target.faceCenterSpread, FLOOR_FACE_CENTER)).coerceAtMost(MAX_FEATURE_Z)
                weightedSqSum += WEIGHT_FACE_CENTER * z * z
                weightSum += WEIGHT_FACE_CENTER
                groupCount += 1
            }

            // Require head pose + at least one other independent group.
            if (groupCount < 2 || weightSum <= 0f) return null
            return sqrt(min(weightedSqSum / weightSum, MAX_FEATURE_Z * MAX_FEATURE_Z))
        }
    }
}
