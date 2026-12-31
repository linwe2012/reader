package com.linleon.reader.feature.reader.gaze

import com.linleon.reader.model.GazeCalibrationModel
import com.linleon.reader.model.GazeCalibrationProfile
import com.linleon.reader.model.GazePoseSignature
import java.util.UUID
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt

/** Normalized calibration target on the usable reading viewport. */
data class CalibrationTargetPoint(
    val xFraction: Float,
    val yFraction: Float,
    val isValidationOnly: Boolean,
)

/** Current phase of [StationaryCalibrationCoordinator]. */
enum class StationaryCalibrationPhase {
    ACQUIRING_FACE,
    TRANSITIONING,
    SETTLING,
    COLLECTING,
    COMPLETED,
    FAILED,
}

/** Actionable failure codes returned by [StationaryCalibrationCoordinator]. */
enum class CalibrationFailureReason {
    INSUFFICIENT_SAMPLES,
    POSE_UNSTABLE,
    FLAT_OR_INVERTED_SIGNAL,
    VALIDATION_ERROR_TOO_HIGH,
    THRESHOLD_SEPARATION_FAILED,
}

/** Immutable snapshot rendered by the stationary calibration overlay. */
data class StationaryCalibrationUiState(
    val phase: StationaryCalibrationPhase,
    val targetIndex: Int,
    val totalTargets: Int,
    val currentTarget: CalibrationTargetPoint,
    val pointProgress: Float,
    val overallProgress: Float,
    val isPausedForBlink: Boolean,
    val retryCountOnPoint: Int,
    val collectedOnPoint: Int,
    val completedProfile: GazeCalibrationProfile? = null,
    val failureReason: CalibrationFailureReason? = null,
    val medianAbsError: Float? = null,
    val maxHeldOutError: Float? = null,
)

/**
 * Pure-Kotlin stationary-target calibration coordinator (Phase 2).
 *
 * - Uses 5 fitting points + 2 held-out validation points that never contribute to fitting.
 * - Associates camera frames with a target strictly by [GazeFrameSample.captureTimestampMs] so a
 *   delayed frame from the previous target cannot contaminate the next target.
 * - Pauses collection during blinks and retries a point if head pose drifts significantly.
 * - Reduces each target to one robust median sample with dispersion-based weighting.
 */
class StationaryCalibrationCoordinator(
    private val clockMs: () -> Long,
    private val triggerThresholdY: Float = 0.74f,
    private val profileId: String = "gaze_${UUID.randomUUID().toString().take(8)}",
    private val profileLabel: String = "Sitting",
    private val createdAtEpochMs: Long = System.currentTimeMillis(),
    private val transitionDurationMs: Long = 150L,
    private val settleDurationMs: Long = 250L,
    private val minCollectDurationMs: Long = 400L,
    private val minSamplesPerPoint: Int = 5,
    private val maxPointRetries: Int = 2,
    private val maxMedianAbsError: Float = 0.08f,
    private val maxHeldOutAbsError: Float = 0.15f,
    private val maxPoseDriftRad: Float = 0.22f,
    targets: List<CalibrationTargetPoint> = DEFAULT_TARGETS,
) {
    private val targetPoints: List<CalibrationTargetPoint> = targets
    private var currentIndex: Int = 0
    private var phase: StationaryCalibrationPhase = StationaryCalibrationPhase.ACQUIRING_FACE
    private var phaseStartedMs: Long = clockMs()
    private var collectWindowStartMs: Long = 0L
    private var retryCountOnPoint: Int = 0
    private var isPausedForBlink: Boolean = false
    private var lastCaptureTimestampMs: Long = 0L
    private var totalAttemptFrames: Int = 0
    private var totalValidFrames: Int = 0

    private val currentPointSamples = mutableListOf<GazeFrameSample>()
    private val completedPoints = mutableListOf<ReducedPoint>()
    private val allPoseSamples = mutableListOf<GazePoseFeatures>()
    private var lastMetaSample: GazeFrameSample? = null

    private var completedProfile: GazeCalibrationProfile? = null
    private var failureReason: CalibrationFailureReason? = null
    private var lastMedianErr: Float? = null
    private var lastMaxErr: Float? = null

    private data class ReducedPoint(
        val target: CalibrationTargetPoint,
        val medianSignal: Float,
        val madSignal: Float,
        val weight: Float,
        val sampleCount: Int,
    )

    fun currentState(): StationaryCalibrationUiState {
        val safeIdx = currentIndex.coerceIn(0, (targetPoints.size - 1).coerceAtLeast(0))
        val target = targetPoints[safeIdx]
        val pointProg =
            when (phase) {
                StationaryCalibrationPhase.COLLECTING -> {
                    val countProg = currentPointSamples.size.toFloat() / minSamplesPerPoint.toFloat()
                    val timeProg =
                        if (collectWindowStartMs > 0L) {
                            (clockMs() - collectWindowStartMs).coerceAtLeast(0L).toFloat() / minCollectDurationMs.toFloat()
                        } else {
                            0f
                        }
                    minOf(countProg, timeProg).coerceIn(0f, 1f)
                }
                StationaryCalibrationPhase.COMPLETED -> 1f
                else -> 0f
            }
        val overall =
            if (phase == StationaryCalibrationPhase.COMPLETED) {
                1f
            } else {
                ((currentIndex.toFloat() + pointProg) / targetPoints.size.toFloat()).coerceIn(0f, 1f)
            }
        return StationaryCalibrationUiState(
            phase = phase,
            targetIndex = safeIdx,
            totalTargets = targetPoints.size,
            currentTarget = target,
            pointProgress = pointProg,
            overallProgress = overall,
            isPausedForBlink = isPausedForBlink,
            retryCountOnPoint = retryCountOnPoint,
            collectedOnPoint = currentPointSamples.size,
            completedProfile = completedProfile,
            failureReason = failureReason,
            medianAbsError = lastMedianErr,
            maxHeldOutError = lastMaxErr,
        )
    }

    /** Advances time-based transitions (e.g. from the Compose frame loop) without a new camera frame. */
    fun tick(nowMs: Long = clockMs()): StationaryCalibrationUiState {
        if (phase == StationaryCalibrationPhase.COMPLETED || phase == StationaryCalibrationPhase.FAILED) {
            return currentState()
        }
        if (phase == StationaryCalibrationPhase.TRANSITIONING) {
            val transitionEndMs = phaseStartedMs + transitionDurationMs
            if (nowMs >= transitionEndMs) {
                phase = StationaryCalibrationPhase.SETTLING
                phaseStartedMs = transitionEndMs
            }
        }
        if (phase == StationaryCalibrationPhase.SETTLING) {
            val settleEndMs = phaseStartedMs + settleDurationMs
            if (nowMs >= settleEndMs) {
                phase = StationaryCalibrationPhase.COLLECTING
                phaseStartedMs = settleEndMs
                collectWindowStartMs = settleEndMs
                currentPointSamples.clear()
            }
        }
        return currentState()
    }

    /** Processes an analyzed camera frame and returns the updated calibration UI snapshot. */
    fun onSample(
        sample: GazeFrameSample,
        nowMs: Long = clockMs(),
    ): StationaryCalibrationUiState {
        if (phase == StationaryCalibrationPhase.COMPLETED || phase == StationaryCalibrationPhase.FAILED) {
            return currentState()
        }
        tick(nowMs)

        val captureTs = if (sample.captureTimestampMs > 0L) sample.captureTimestampMs else sample.timestampMs
        if (captureTs > 0L && captureTs <= lastCaptureTimestampMs) {
            return currentState()
        }
        if (captureTs > 0L) lastCaptureTimestampMs = captureTs

        totalAttemptFrames += 1
        val valid = sample.isValidForGaze
        if (valid) {
            totalValidFrames += 1
            lastMetaSample = sample
        }

        when (phase) {
            StationaryCalibrationPhase.ACQUIRING_FACE -> {
                if (valid) {
                    isPausedForBlink = false
                    phase = StationaryCalibrationPhase.SETTLING
                    phaseStartedMs = nowMs
                } else {
                    isPausedForBlink = sample.faceDetected && !sample.eyesOpen
                }
            }
            StationaryCalibrationPhase.TRANSITIONING,
            StationaryCalibrationPhase.SETTLING,
            -> {
                isPausedForBlink = sample.faceDetected && !sample.eyesOpen
            }
            StationaryCalibrationPhase.COLLECTING -> {
                // Reject delayed frames captured before this point's stationary collection window opened.
                if (captureTs > 0L && captureTs < collectWindowStartMs) {
                    return currentState()
                }
                if (!valid) {
                    // Pause ring progress during a blink or brief tracking drop without discarding good samples.
                    isPausedForBlink = true
                    return currentState()
                }
                isPausedForBlink = false

                // Detect significant head pose drift within this point and retry the point cleanly.
                if (hasSignificantPoseDrift(sample.poseFeatures)) {
                    retryCountOnPoint += 1
                    currentPointSamples.clear()
                    if (retryCountOnPoint > maxPointRetries) {
                        phase = StationaryCalibrationPhase.FAILED
                        failureReason = CalibrationFailureReason.POSE_UNSTABLE
                    } else {
                        phase = StationaryCalibrationPhase.SETTLING
                        phaseStartedMs = nowMs
                    }
                    return currentState()
                }

                currentPointSamples += sample
                if (sample.poseFeatures.availableGroupsMask != 0) {
                    allPoseSamples += sample.poseFeatures
                }

                val collectElapsed = (nowMs - collectWindowStartMs).coerceAtLeast(0L)
                if (currentPointSamples.size >= minSamplesPerPoint && collectElapsed >= minCollectDurationMs) {
                    commitCurrentPoint(nowMs)
                }
            }
            else -> Unit
        }
        return currentState()
    }

    private fun hasSignificantPoseDrift(pose: GazePoseFeatures): Boolean {
        if (!pose.hasHeadPose || currentPointSamples.isEmpty()) return false
        val firstPose = currentPointSamples.firstOrNull { it.poseFeatures.hasHeadPose }?.poseFeatures ?: return false
        val dPitch = abs(pose.pitchRad - firstPose.pitchRad)
        val dYaw = abs(pose.yawRad - firstPose.yawRad)
        val dRoll = abs(pose.rollRad - firstPose.rollRad)
        return max(dPitch, max(dYaw, dRoll)) > maxPoseDriftRad
    }

    private fun commitCurrentPoint(nowMs: Long) {
        val signals = currentPointSamples.map { it.rawSignal }.filter { it.isFinite() }
        if (signals.size < minSamplesPerPoint) {
            phase = StationaryCalibrationPhase.FAILED
            failureReason = CalibrationFailureReason.INSUFFICIENT_SAMPLES
            return
        }
        val med = median(signals)
        val mad = mad(signals, med)
        // Reject extreme outliers (> 3 * scaled MAD) before computing final robust median.
        val scaledMad = max(mad * 1.4826f, 0.015f)
        val inliers = signals.filter { abs(it - med) <= 3.0f * scaledMad }
        val cleanMedian = if (inliers.size >= 3) median(inliers) else med
        val cleanMad = if (inliers.size >= 3) mad(inliers, cleanMedian) else mad
        // Stability weight: tighter dispersion gets higher weight, capped so no single point dominates.
        val weight = (1f / (0.02f + cleanMad)).coerceIn(1f, 25f)

        completedPoints +=
            ReducedPoint(
                target = targetPoints[currentIndex],
                medianSignal = cleanMedian,
                madSignal = cleanMad,
                weight = weight,
                sampleCount = signals.size,
            )

        currentPointSamples.clear()
        retryCountOnPoint = 0
        if (currentIndex + 1 < targetPoints.size) {
            currentIndex += 1
            phase = StationaryCalibrationPhase.TRANSITIONING
            phaseStartedMs = nowMs
        } else {
            finishAndValidate()
        }
    }

    private fun finishAndValidate() {
        val fitPoints = completedPoints.filterNot { it.target.isValidationOnly }
        val valPoints = completedPoints.filter { it.target.isValidationOnly }
        if (fitPoints.size < 3) {
            phase = StationaryCalibrationPhase.FAILED
            failureReason = CalibrationFailureReason.INSUFFICIENT_SAMPLES
            return
        }

        // Weighted linear least squares on the 5 reduced stationary fitting targets.
        var sumW = 0.0
        var sumWX = 0.0
        var sumWY = 0.0
        for (p in fitPoints) {
            val w = p.weight.toDouble()
            sumW += w
            sumWX += w * p.medianSignal.toDouble()
            sumWY += w * p.target.yFraction.toDouble()
        }
        val meanX = sumWX / sumW
        val meanY = sumWY / sumW

        var ssXX = 0.0
        var ssYY = 0.0
        var ssXY = 0.0
        for (p in fitPoints) {
            val w = p.weight.toDouble()
            val dx = p.medianSignal.toDouble() - meanX
            val dy = p.target.yFraction.toDouble() - meanY
            ssXX += w * dx * dx
            ssYY += w * dy * dy
            ssXY += w * dx * dy
        }

        val signalSpan =
            (fitPoints.maxOf { it.medianSignal } - fitPoints.minOf { it.medianSignal })
        if (ssXX < 1e-6 || ssYY < 1e-5 || signalSpan < 0.015f) {
            phase = StationaryCalibrationPhase.FAILED
            failureReason = CalibrationFailureReason.FLAT_OR_INVERTED_SIGNAL
            return
        }

        val slope = (ssXY / ssXX).toFloat()
        val intercept = (meanY - slope * meanX).toFloat()
        val r = (ssXY / sqrt(ssXX * ssYY)).toFloat()
        val rSquared = (r * r).coerceIn(0f, 1f)

        // Require positive slope direction (looking down increases iris/pitch signal) and plausible gain.
        if (!slope.isFinite() || !intercept.isFinite() || slope <= 0.05f || slope > 60f) {
            phase = StationaryCalibrationPhase.FAILED
            failureReason = CalibrationFailureReason.FLAT_OR_INVERTED_SIGNAL
            return
        }

        // Evaluate strictly on the held-out validation points (plus top/bottom threshold separation).
        val heldOutErrors =
            valPoints.map { vp ->
                val predicted = (slope * vp.medianSignal + intercept).coerceIn(0f, 1f)
                abs(predicted - vp.target.yFraction)
            }
        val fitErrors =
            fitPoints.map { fp ->
                val predicted = (slope * fp.medianSignal + intercept).coerceIn(0f, 1f)
                abs(predicted - fp.target.yFraction)
            }
        val medianAbsErr = median(if (heldOutErrors.isNotEmpty()) heldOutErrors + fitErrors else fitErrors)
        val maxHeldOutErr = heldOutErrors.maxOrNull() ?: fitErrors.maxOrNull() ?: 1f
        lastMedianErr = medianAbsErr
        lastMaxErr = maxHeldOutErr

        if (medianAbsErr > maxMedianAbsError || maxHeldOutErr > maxHeldOutAbsError) {
            phase = StationaryCalibrationPhase.FAILED
            failureReason = CalibrationFailureReason.VALIDATION_ERROR_TOO_HIGH
            return
        }

        // Verify top and bottom targets land on the correct side of the reading/trigger boundary.
        val topPoint = fitPoints.minByOrNull { it.target.yFraction }
        val bottomPoint = fitPoints.maxByOrNull { it.target.yFraction }
        if (topPoint != null && bottomPoint != null) {
            val topPred = (slope * topPoint.medianSignal + intercept).coerceIn(0f, 1f)
            val bottomPred = (slope * bottomPoint.medianSignal + intercept).coerceIn(0f, 1f)
            val minBottomReach = minOf(triggerThresholdY - 0.08f, bottomPoint.target.yFraction - 0.14f)
            if (topPred >= triggerThresholdY - 0.05f || bottomPred <= minBottomReach || (bottomPred - topPred) < 0.35f) {
                phase = StationaryCalibrationPhase.FAILED
                failureReason = CalibrationFailureReason.THRESHOLD_SEPARATION_FAILED
                return
            }
        }

        val nowEpoch = System.currentTimeMillis()
        val meta = lastMetaSample
        val model =
            GazeCalibrationModel(
                slope = slope,
                intercept = intercept,
                minValidSignal = fitPoints.minOf { it.medianSignal },
                maxValidSignal = fitPoints.maxOf { it.medianSignal },
                rSquared = rSquared,
                medianAbsError = medianAbsErr,
                maxHeldOutError = maxHeldOutErr,
                sampleCount = completedPoints.sumOf { it.sampleCount },
                eyeValidFraction =
                    if (totalAttemptFrames > 0) {
                        (totalValidFrames.toFloat() / totalAttemptFrames.toFloat()).coerceIn(0f, 1f)
                    } else {
                        1f
                    },
            )
        completedProfile =
            GazeCalibrationProfile(
                id = profileId,
                label = profileLabel,
                createdAtEpochMs = createdAtEpochMs,
                updatedAtEpochMs = nowEpoch,
                cameraId = meta?.cameraId.orEmpty(),
                displayRotationDegrees = meta?.displayRotationDegrees ?: 0,
                cropAspectRatio = meta?.cropAspectRatio ?: (4f / 3f),
                frontCameraMirrored = meta?.frontCameraMirrored ?: true,
                model = model,
                pose = buildPoseSignature(allPoseSamples),
            )
        phase = StationaryCalibrationPhase.COMPLETED
    }

    companion object {
        /** 5 fitting targets + 2 held-out validation targets per Phase 2 specification. */
        val DEFAULT_TARGETS: List<CalibrationTargetPoint> =
            listOf(
                CalibrationTargetPoint(0.50f, 0.50f, isValidationOnly = false),
                CalibrationTargetPoint(0.50f, 0.15f, isValidationOnly = false),
                CalibrationTargetPoint(0.50f, 0.85f, isValidationOnly = false),
                CalibrationTargetPoint(0.25f, 0.32f, isValidationOnly = false),
                CalibrationTargetPoint(0.75f, 0.68f, isValidationOnly = false),
                CalibrationTargetPoint(0.70f, 0.25f, isValidationOnly = true),
                CalibrationTargetPoint(0.30f, 0.75f, isValidationOnly = true),
            )

        /** Clamps normalized target coordinates against safe insets, controls, and ring radius. */
        fun clampTargets(
            targets: List<CalibrationTargetPoint> = DEFAULT_TARGETS,
            minX: Float,
            maxX: Float,
            minY: Float,
            maxY: Float,
        ): List<CalibrationTargetPoint> {
            val loX = minX.coerceIn(0.05f, 0.45f)
            val hiX = maxX.coerceIn(0.55f, 0.95f)
            val loY = minY.coerceIn(0.05f, 0.45f)
            val hiY = maxY.coerceIn(0.55f, 0.95f)
            return targets.map { t ->
                t.copy(
                    xFraction = t.xFraction.coerceIn(loX, hiX),
                    yFraction = t.yFraction.coerceIn(loY, hiY),
                )
            }
        }

        internal fun buildPoseSignature(samples: List<GazePoseFeatures>): GazePoseSignature {
            if (samples.isEmpty()) return GazePoseSignature()
            var mask = 0

            val headSamples = samples.filter { it.hasHeadPose }
            val pitchMed: Float
            val yawMed: Float
            val rollMed: Float
            val pitchSpread: Float
            val yawSpread: Float
            val rollSpread: Float
            if (headSamples.isNotEmpty()) {
                mask = mask or GazePoseSignature.GROUP_HEAD_POSE
                pitchMed = median(headSamples.map { it.pitchRad })
                yawMed = median(headSamples.map { it.yawRad })
                rollMed = median(headSamples.map { it.rollRad })
                pitchSpread = max(mad(headSamples.map { it.pitchRad }, pitchMed) * 1.4826f, 0.04f)
                yawSpread = max(mad(headSamples.map { it.yawRad }, yawMed) * 1.4826f, 0.05f)
                rollSpread = max(mad(headSamples.map { it.rollRad }, rollMed) * 1.4826f, 0.05f)
            } else {
                pitchMed = 0f
                yawMed = 0f
                rollMed = 0f
                pitchSpread = 0.06f
                yawSpread = 0.06f
                rollSpread = 0.06f
            }

            val scaleSamples = samples.filter { it.hasRelativeScale && it.relativeIrisScale > 0f }
            val irisMed: Float
            val irisSpread: Float
            val interEyeMed: Float
            val interEyeSpread: Float
            if (scaleSamples.isNotEmpty()) {
                mask = mask or GazePoseSignature.GROUP_RELATIVE_SCALE
                irisMed = median(scaleSamples.map { it.relativeIrisScale })
                irisSpread = max(mad(scaleSamples.map { it.relativeIrisScale }, irisMed) * 1.4826f, 0.004f)
                interEyeMed = median(scaleSamples.map { it.interEyeSeparation })
                interEyeSpread = max(mad(scaleSamples.map { it.interEyeSeparation }, interEyeMed) * 1.4826f, 0.015f)
            } else {
                irisMed = 0f
                irisSpread = 0.04f
                interEyeMed = 0f
                interEyeSpread = 0.04f
            }

            val gravSamples = samples.filter { it.hasGravity }
            val gxMed: Float
            val gyMed: Float
            val gzMed: Float
            val gSpread: Float
            if (gravSamples.isNotEmpty()) {
                mask = mask or GazePoseSignature.GROUP_GRAVITY
                val rawGx = median(gravSamples.map { it.gravityX })
                val rawGy = median(gravSamples.map { it.gravityY })
                val rawGz = median(gravSamples.map { it.gravityZ })
                val norm = sqrt(rawGx * rawGx + rawGy * rawGy + rawGz * rawGz).coerceAtLeast(1e-4f)
                gxMed = rawGx / norm
                gyMed = rawGy / norm
                gzMed = rawGz / norm
                val angles =
                    gravSamples.map { g ->
                        val dot = (g.gravityX * gxMed + g.gravityY * gyMed + g.gravityZ * gzMed).coerceIn(-1f, 1f)
                        acos(dot.toDouble()).toFloat()
                    }
                gSpread = max(median(angles) * 1.4826f, 0.08f)
            } else {
                gxMed = 0f
                gyMed = 1f
                gzMed = 0f
                gSpread = 0.08f
            }

            val faceSamples = samples.filter { it.hasFaceCenter }
            val fxMed: Float
            val fyMed: Float
            val fSpread: Float
            if (faceSamples.isNotEmpty()) {
                mask = mask or GazePoseSignature.GROUP_FACE_CENTER
                fxMed = median(faceSamples.map { it.faceCenterX })
                fyMed = median(faceSamples.map { it.faceCenterY })
                val dists =
                    faceSamples.map { f ->
                        val dx = f.faceCenterX - fxMed
                        val dy = f.faceCenterY - fyMed
                        sqrt(dx * dx + dy * dy)
                    }
                fSpread = max(median(dists) * 1.4826f, 0.05f)
            } else {
                fxMed = 0.5f
                fyMed = 0.5f
                fSpread = 0.05f
            }

            return GazePoseSignature(
                pitchRad = pitchMed,
                yawRad = yawMed,
                rollRad = rollMed,
                pitchSpreadRad = pitchSpread,
                yawSpreadRad = yawSpread,
                rollSpreadRad = rollSpread,
                relativeIrisScale = irisMed,
                relativeIrisScaleSpread = irisSpread,
                interEyeSeparation = interEyeMed,
                interEyeSeparationSpread = interEyeSpread,
                gravityX = gxMed,
                gravityY = gyMed,
                gravityZ = gzMed,
                gravitySpreadRad = gSpread,
                faceCenterX = fxMed,
                faceCenterY = fyMed,
                faceCenterSpread = fSpread,
                availableGroupsMask = mask,
            )
        }

        internal fun median(values: List<Float>): Float {
            if (values.isEmpty()) return 0f
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5f
        }

        internal fun mad(
            values: List<Float>,
            med: Float,
        ): Float = median(values.map { abs(it - med) })
    }
}
