package com.linleon.reader.feature.reader.gaze

import com.linleon.reader.model.GazeCalibrationModel
import com.linleon.reader.model.GazePoseSignature
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Experimental eye-tracking scroll modes the user can test and compare. */
enum class GazeScrollMode {
    /** Look into the bottom zone until the marker fills, then advance (~55% viewport or next page). */
    DWELL_ADVANCE,

    /** Enter the bottom zone to arm, then move eyes upward to smoothly pull the page up with your gaze. */
    EYE_FOLLOW_UP,

    /** Continuously pace auto-scroll speed from vertical gaze height (pause at top/look-away, faster at bottom). */
    AUTO_SCROLL_SPEED,
}

/** Visual feedback cue shown when gaze enters the bottom trigger zone. */
enum class GazeVisualMarkerStyle {
    /** Subtle horizontal dashed line whose accent color fills left-to-right as dwell progresses. */
    DASHED_PROGRESS_LINE,

    /** Short bottom bar that zooms/expands smoothly toward trigger width before advancing. */
    ZOOM_BOTTOM_BAR,

    /** Minimal 3dp accent progress bar pinned along the bottom edge. */
    EDGE_BAR,
}

/** Explicit lifecycle states for the gaze session. Only [TRACKING] may emit nonzero scroll commands. */
enum class GazeSessionState {
    OFF,
    PREPARING,
    CALIBRATING,
    VALIDATING,
    TRACKING,
    PAUSED,
    SLEEPING,
}

/** User-adjustable runtime settings and dev switches for Eye-Tracking Scroll (Beta). */
data class GazeScrollConfig(
    val enabled: Boolean = false,
    val mode: GazeScrollMode = GazeScrollMode.DWELL_ADVANCE,
    val markerStyle: GazeVisualMarkerStyle = GazeVisualMarkerStyle.DASHED_PROGRESS_LINE,
    /** Bottom trigger zone height as a fraction of viewport height (0.15..0.40). */
    val triggerZoneFraction: Float = 0.26f,
    /** Dwell duration in milliseconds for [GazeScrollMode.DWELL_ADVANCE] (500..2000). */
    val dwellDurationMs: Long = 1000L,
    /** Optional live vertical gaze indicator along the screen edge for tuning. */
    val showDebugVisualizer: Boolean = true,
    /** Dev switch: use stationary 5+2 target calibration instead of legacy moving-ball sweep. */
    val useStationaryCalibration: Boolean = true,
    /** Dev switch: apply automatic profile switching when policy is AUTO (off by default until qualified). */
    val autoMatchProfiles: Boolean = false,
    /** Dev switch: use timestamp-aware One Euro filter instead of fixed per-frame EMA. */
    val useOneEuroFilter: Boolean = true,
    /** Dev switch: target analysis cadence in Hz (10, 15, 20, or 30). */
    val targetAnalysisFps: Int = 10,
) {
    val triggerThresholdY: Float
        get() = (1f - triggerZoneFraction.coerceIn(0.15f, 0.40f)).coerceIn(0.55f, 0.88f)

    val sanitizedTargetAnalysisFps: Int
        get() = targetAnalysisFps.coerceIn(8, 30)
}

/**
 * Per-frame pose and relative-distance features separated from the vertical gaze estimator.
 * Reading a different line on the page must not look like a posture change.
 */
data class GazePoseFeatures(
    val pitchRad: Float = 0f,
    val yawRad: Float = 0f,
    val rollRad: Float = 0f,
    val hasHeadPose: Boolean = false,
    val relativeIrisScale: Float = 0f,
    val interEyeSeparation: Float = 0f,
    val hasRelativeScale: Boolean = false,
    val gravityX: Float = 0f,
    val gravityY: Float = 1f,
    val gravityZ: Float = 0f,
    val hasGravity: Boolean = false,
    val faceCenterX: Float = 0.5f,
    val faceCenterY: Float = 0.5f,
    val hasFaceCenter: Boolean = false,
) {
    val availableGroupsMask: Int
        get() {
            var mask = 0
            if (hasHeadPose) mask = mask or GazePoseSignature.GROUP_HEAD_POSE
            if (hasRelativeScale && relativeIrisScale > 0f) mask = mask or GazePoseSignature.GROUP_RELATIVE_SCALE
            if (hasGravity) mask = mask or GazePoseSignature.GROUP_GRAVITY
            if (hasFaceCenter) mask = mask or GazePoseSignature.GROUP_FACE_CENTER
            return mask
        }
}

/**
 * Single documented coordinate transform shared by calibration and tracking.
 *
 * Conventions:
 * - Upright display space: `x in [0, 1]` left-to-right on screen, `y in [0, 1]` top-to-bottom on screen.
 * - Front-camera frames are mirrored once along the horizontal display axis (`x_display = 1 - x_raw`)
 *   only when `mirrorX = true`; never apply mirroring twice.
 * - Gravity vectors from Android sensors (device natural coordinates: +X right, +Y up, +Z out of screen)
 *   are remapped into current display rotation (`0`, `90`, `180`, `270` degrees counter-clockwise) and normalized.
 */
object GazeCoordinateTransform {
    data class Point2D(
        val x: Float,
        val y: Float,
    )

    data class Vec3(
        val x: Float,
        val y: Float,
        val z: Float,
    )

    fun mapCameraPointToDisplay(
        normalizedX: Float,
        normalizedY: Float,
        frontCameraMirrored: Boolean,
    ): Point2D {
        val x = if (frontCameraMirrored) 1f - normalizedX else normalizedX
        return Point2D(x = x.coerceIn(0f, 1f), y = normalizedY.coerceIn(0f, 1f))
    }

    fun remapGravityToDisplay(
        gx: Float,
        gy: Float,
        gz: Float,
        displayRotationDegrees: Int,
    ): Vec3? {
        if (!gx.isFinite() || !gy.isFinite() || !gz.isFinite()) return null
        val norm = sqrt(gx * gx + gy * gy + gz * gz)
        if (norm < 1e-3f) return null
        val nx = gx / norm
        val ny = gy / norm
        val nz = gz / norm
        return when (((displayRotationDegrees % 360) + 360) % 360) {
            0 -> Vec3(nx, ny, nz)
            90 -> Vec3(-ny, nx, nz)
            180 -> Vec3(-nx, -ny, nz)
            270 -> Vec3(ny, -nx, nz)
            else -> Vec3(nx, ny, nz)
        }
    }
}

/** Legacy 1D linear mapping `screenY = slope * rawSignal + intercept` retained for A/B comparison. */
data class GazeCalibration(
    val slope: Float,
    val intercept: Float,
    val rSquared: Float,
    val sampleCount: Int,
) {
    fun mapToScreenY(rawSignal: Float): Float = (slope * rawSignal + intercept).coerceIn(0f, 1f)

    val isGoodQuality: Boolean
        get() = rSquared >= MIN_CALIBRATION_R_SQUARED && sampleCount >= MIN_CALIBRATION_SAMPLES

    fun toCalibrationModel(): GazeCalibrationModel =
        GazeCalibrationModel(
            slope = slope,
            intercept = intercept,
            minValidSignal = -1.5f,
            maxValidSignal = 1.5f,
            rSquared = rSquared,
            medianAbsError = 0.08f,
            maxHeldOutError = 0.15f,
            sampleCount = sampleCount,
            eyeValidFraction = 1f,
        )

    companion object {
        const val MIN_CALIBRATION_SAMPLES = 12
        const val MIN_CALIBRATION_R_SQUARED = 0.55f
    }
}

/** Single analyzed camera frame from [GazeTrackerEngine]. */
data class GazeFrameSample(
    val rawSignal: Float = 0f,
    val faceDetected: Boolean = false,
    val eyesOpen: Boolean = false,
    val confidence: Float = 0f,
    val fps: Float = 0f,
    val timestampMs: Long = 0L,
    val irisVerticalNormalized: Float = 0f,
    val leftIrisVertical: Float = 0f,
    val rightIrisVertical: Float = 0f,
    val leftEyeOpenness: Float = 0f,
    val rightEyeOpenness: Float = 0f,
    val eyeAgreementError: Float = 0f,
    val eyeQuality: Float = 0f,
    val poseFeatures: GazePoseFeatures = GazePoseFeatures(),
    val captureTimestampMs: Long = timestampMs,
    val inferenceCompletedMs: Long = timestampMs,
    val sessionGeneration: Long = 0L,
    val cameraId: String = "",
    val displayRotationDegrees: Int = 0,
    val cropAspectRatio: Float = 4f / 3f,
    val frontCameraMirrored: Boolean = true,
) {
    val isValidForGaze: Boolean
        get() =
            faceDetected &&
                eyesOpen &&
                rawSignal.isFinite() &&
                confidence >= 0.4f &&
                (eyeQuality == 0f || eyeQuality >= 0.35f)
}

/** Action emitted by [GazeScrollStateMachine.step] for the reader to execute. */
data class GazeStepOutput(
    /** Normalized smoothed vertical gaze position in `0f..1f` (`0` = top, `1` = bottom), or `null` when paused. */
    val smoothedScreenY: Float?,
    /** `0f..1f` visual cue progress for dwell or eye-follow arming. */
    val cueProgress: Float,
    /** True when gaze is inside the bottom trigger zone (or armed in [GazeScrollMode.EYE_FOLLOW_UP]). */
    val isInTriggerZone: Boolean,
    /** True when the user looked away or closed their eyes. */
    val isLookAwayPaused: Boolean,
    /** True when face has been absent long enough to sleep the camera. */
    val shouldSleepCamera: Boolean,
    /** True on the exact tick a discrete advance (scroll ~55% or next page) should fire. */
    val triggerDiscreteAdvance: Boolean,
    /** Continuous vertical scroll delta in viewport-height fractions for [GazeScrollMode.EYE_FOLLOW_UP]. */
    val followScrollViewportDelta: Float,
    /** Speed multiplier (`0f..2.2f`) for [GazeScrollMode.AUTO_SCROLL_SPEED]. */
    val autoScrollSpeedMultiplier: Float,
    /** Current lifecycle state reflected by this step. */
    val sessionState: GazeSessionState = GazeSessionState.TRACKING,
) {
    companion object {
        fun stopped(
            sessionState: GazeSessionState,
            isLookAwayPaused: Boolean = false,
            shouldSleepCamera: Boolean = false,
        ): GazeStepOutput =
            GazeStepOutput(
                smoothedScreenY = null,
                cueProgress = 0f,
                isInTriggerZone = false,
                isLookAwayPaused = isLookAwayPaused,
                shouldSleepCamera = shouldSleepCamera,
                triggerDiscreteAdvance = false,
                followScrollViewportDelta = 0f,
                autoScrollSpeedMultiplier = 0f,
                sessionState = sessionState,
            )
    }
}

/**
 * Transient, privacy-safe aggregate diagnostics for Phase 0 & Phase 5 evaluation.
 * Never stores camera frames, landmarks, profile names, or book text.
 */
data class GazeDiagnosticsSnapshot(
    val totalFrames: Int = 0,
    val validEyeFrames: Int = 0,
    val droppedStaleFrames: Int = 0,
    val avgSampleAgeMs: Float = 0f,
    val scrollStarts: Int = 0,
    val scrollStops: Int = 0,
    val lastStopLatencyMs: Long = 0L,
    val lastCalibrationDurationMs: Long = 0L,
) {
    val eyeValidFraction: Float
        get() = if (totalFrames > 0) validEyeFrames.toFloat() / totalFrames.toFloat() else 0f
}

/**
 * Timestamp-aware One Euro filter (Casiez et al.) for adaptive gaze smoothing.
 * Low jitter when reading steadily, fast response on deliberate vertical glances, and automatic
 * reset after long tracking gaps.
 */
class OneEuroFilter(
    private val minCutoffHz: Float = 1.4f,
    private val beta: Float = 4.0f,
    private val dCutoffHz: Float = 1.0f,
    private val maxGapMs: Long = 450L,
) {
    private var prevValue: Float? = null
    private var prevDerivative: Float = 0f
    private var prevTimestampMs: Long = 0L

    fun reset() {
        prevValue = null
        prevDerivative = 0f
        prevTimestampMs = 0L
    }

    fun filter(
        value: Float,
        timestampMs: Long,
    ): Float {
        val last = prevValue
        val dtMs = timestampMs - prevTimestampMs
        if (last == null || prevTimestampMs == 0L || dtMs <= 0L || dtMs > maxGapMs) {
            prevValue = value
            prevDerivative = 0f
            prevTimestampMs = timestampMs
            return value
        }
        val dtSec = dtMs / 1000.0
        val rawDeriv = (value - last) / dtSec.toFloat()
        val alphaD = smoothingFactor(dtSec, dCutoffHz.toDouble())
        val smoothDeriv = prevDerivative + alphaD * (rawDeriv - prevDerivative)
        val cutoff = minCutoffHz + beta * abs(smoothDeriv)
        val alpha = smoothingFactor(dtSec, cutoff.toDouble())
        val filtered = last + alpha * (value - last)
        prevValue = filtered
        prevDerivative = smoothDeriv
        prevTimestampMs = timestampMs
        return filtered
    }

    private fun smoothingFactor(
        dtSec: Double,
        cutoffHz: Double,
    ): Float {
        val r = 2.0 * PI * cutoffHz * dtSec
        return (r / (r + 1.0)).toFloat().coerceIn(0f, 1f)
    }
}

/** Timestamp-aware exponential smoothing baseline for Phase 5 A/B comparison against [OneEuroFilter]. */
class TimeBasedEmaFilter(
    private val timeConstantMs: Float = 160f,
    private val maxGapMs: Long = 450L,
) {
    private var prevValue: Float? = null
    private var prevTimestampMs: Long = 0L

    fun reset() {
        prevValue = null
        prevTimestampMs = 0L
    }

    fun filter(
        value: Float,
        timestampMs: Long,
    ): Float {
        val last = prevValue
        val dtMs = timestampMs - prevTimestampMs
        if (last == null || prevTimestampMs == 0L || dtMs <= 0L || dtMs > maxGapMs) {
            prevValue = value
            prevTimestampMs = timestampMs
            return value
        }
        val alpha = (1.0 - exp(-dtMs.toDouble() / timeConstantMs.toDouble())).toFloat().coerceIn(0f, 1f)
        val filtered = last + alpha * (value - last)
        prevValue = filtered
        prevTimestampMs = timestampMs
        return filtered
    }
}

/**
 * Fits `screenY = slope * rawSignal + intercept` via ordinary least squares on `(rawSignal, targetY)` samples.
 * Retained as the legacy comparison estimator.
 */
fun fitLinearCalibration(samples: List<Pair<Float, Float>>): GazeCalibration? {
    if (samples.size < GazeCalibration.MIN_CALIBRATION_SAMPLES) return null
    val n = samples.size.toDouble()
    var sumX = 0.0
    var sumY = 0.0
    for ((x, y) in samples) {
        sumX += x
        sumY += y
    }
    val meanX = sumX / n
    val meanY = sumY / n
    var ssXX = 0.0
    var ssYY = 0.0
    var ssXY = 0.0
    for ((x, y) in samples) {
        val dx = x - meanX
        val dy = y - meanY
        ssXX += dx * dx
        ssYY += dy * dy
        ssXY += dx * dy
    }
    if (ssXX < 1e-6 || ssYY < 1e-6) return null
    val slope = ssXY / ssXX
    val intercept = meanY - slope * meanX
    val r = ssXY / sqrt(ssXX * ssYY)
    val rSquared = (r * r).toFloat().coerceIn(0f, 1f)
    if (!slope.isFinite() || !intercept.isFinite() || abs(slope) < 1e-4) return null
    return GazeCalibration(
        slope = slope.toFloat(),
        intercept = intercept.toFloat(),
        rSquared = rSquared,
        sampleCount = samples.size,
    )
}

/**
 * Pure-Kotlin state machine driving all three eye-tracking scroll modes with:
 * - Lifecycle gating (only [GazeSessionState.TRACKING] may emit nonzero scroll commands)
 * - Stale, duplicate, out-of-order, and mismatched session-generation frame rejection
 * - Immediate stop on blink / eye loss / touch takeover / profile switch
 * - Post-switch neutral rearm requirement so no stale dwell fires after switching profiles
 * - Choice between timestamp-aware [OneEuroFilter] and legacy fixed-alpha EMA
 */
class GazeScrollStateMachine(
    private val emaAlpha: Float = 0.28f,
    private val lookAwayPauseMs: Long = 700L,
    private val cameraSleepMs: Long = 20_000L,
    private val postAdvanceCooldownMs: Long = 1_200L,
    private val maxSampleAgeMs: Long = 600L,
    private val neutralRearmThresholdY: Float = 0.60f,
) {
    private val oneEuroFilter = OneEuroFilter()
    private var smoothedY: Float? = null
    private var lastFaceSeenMs: Long = 0L
    private var lastStepMs: Long = 0L
    private var lastSampleTimestampMs: Long = 0L
    private var dwellAccumMs: Long = 0L
    private var cooldownUntilMs: Long = 0L
    private var followArmed: Boolean = false
    private var followPeakY: Float = 0f
    private var followLastY: Float = 0f
    private var requireNeutralBeforeRearm: Boolean = false
    private var activeSessionGeneration: Long = 0L

    fun reset(sessionGeneration: Long = activeSessionGeneration) {
        activeSessionGeneration = sessionGeneration
        oneEuroFilter.reset()
        smoothedY = null
        lastFaceSeenMs = 0L
        lastStepMs = 0L
        lastSampleTimestampMs = 0L
        dwellAccumMs = 0L
        cooldownUntilMs = 0L
        followArmed = false
        followPeakY = 0f
        followLastY = 0f
        requireNeutralBeforeRearm = false
    }

    /**
     * Called when a profile switch or manual takeover occurs: clears stale smoothing, dwell, and
     * armed state, and requires the reader's gaze to return to neutral before a new scroll can arm.
     */
    fun onProfileSwitchedOrTakeover() {
        oneEuroFilter.reset()
        smoothedY = null
        dwellAccumMs = 0L
        followArmed = false
        followPeakY = 0f
        followLastY = 0f
        requireNeutralBeforeRearm = true
    }

    fun step(
        sample: GazeFrameSample,
        calibration: GazeCalibration,
        config: GazeScrollConfig,
        nowMs: Long = sample.timestampMs,
        sessionState: GazeSessionState = GazeSessionState.TRACKING,
        manualTakeoverActive: Boolean = false,
    ): GazeStepOutput =
        step(
            sample = sample,
            model = calibration.toCalibrationModel(),
            config = config,
            nowMs = nowMs,
            sessionState = sessionState,
            manualTakeoverActive = manualTakeoverActive,
        )

    fun step(
        sample: GazeFrameSample,
        model: GazeCalibrationModel,
        config: GazeScrollConfig,
        nowMs: Long = sample.timestampMs,
        sessionState: GazeSessionState = GazeSessionState.TRACKING,
        manualTakeoverActive: Boolean = false,
    ): GazeStepOutput {
        // Gate 1: Only TRACKING (without active manual touch/overlay takeover) may issue commands.
        if (sessionState != GazeSessionState.TRACKING || manualTakeoverActive) {
            if (manualTakeoverActive) {
                dwellAccumMs = 0L
                followArmed = false
            }
            return GazeStepOutput.stopped(
                sessionState = if (manualTakeoverActive) GazeSessionState.PAUSED else sessionState,
                isLookAwayPaused = sessionState == GazeSessionState.PAUSED || sessionState == GazeSessionState.SLEEPING,
                shouldSleepCamera = sessionState == GazeSessionState.SLEEPING,
            )
        }

        // Gate 2: Reject late callbacks from a previous disposed session generation.
        if (activeSessionGeneration != 0L && sample.sessionGeneration != 0L && sample.sessionGeneration != activeSessionGeneration) {
            return GazeStepOutput.stopped(GazeSessionState.PAUSED)
        }

        // Gate 3: Drop duplicate, out-of-order, or stale frames.
        val sampleTime = if (sample.captureTimestampMs > 0L) sample.captureTimestampMs else sample.timestampMs
        if (sampleTime > 0L) {
            if (lastSampleTimestampMs > 0L && sampleTime <= lastSampleTimestampMs) {
                return GazeStepOutput.stopped(GazeSessionState.PAUSED)
            }
            val sampleAgeMs = (nowMs - sampleTime).coerceAtLeast(0L)
            if (sampleAgeMs > maxSampleAgeMs) {
                dwellAccumMs = 0L
                followArmed = false
                return GazeStepOutput.stopped(GazeSessionState.PAUSED, isLookAwayPaused = true)
            }
            lastSampleTimestampMs = sampleTime
        }

        val dtMs =
            if (lastStepMs == 0L) {
                0L
            } else {
                (nowMs - lastStepMs).coerceIn(0L, 400L)
            }
        lastStepMs = nowMs

        val hasValidEyes = sample.faceDetected && sample.eyesOpen && sample.rawSignal.isFinite()
        if (!hasValidEyes) {
            if (lastFaceSeenMs == 0L) lastFaceSeenMs = nowMs
            val missingMs = (nowMs - lastFaceSeenMs).coerceAtLeast(0L)
            val isPaused = missingMs >= lookAwayPauseMs
            val shouldSleep = missingMs >= cameraSleepMs
            // Immediately stop scroll output on blink or eye loss; clear dwell/follow once paused.
            if (isPaused) {
                dwellAccumMs = 0L
                followArmed = false
            }
            return GazeStepOutput(
                smoothedScreenY = if (isPaused) null else smoothedY,
                cueProgress = 0f,
                isInTriggerZone = false,
                isLookAwayPaused = isPaused,
                shouldSleepCamera = shouldSleep,
                triggerDiscreteAdvance = false,
                followScrollViewportDelta = 0f,
                autoScrollSpeedMultiplier = 0f,
                sessionState =
                    if (shouldSleep) {
                        GazeSessionState.SLEEPING
                    } else if (isPaused) {
                        GazeSessionState.PAUSED
                    } else {
                        GazeSessionState.TRACKING
                    },
            )
        }

        lastFaceSeenMs = nowMs
        val rawScreenY = model.mapToScreenY(sample.rawSignal)
        val currentY =
            if (config.useOneEuroFilter && emaAlpha < 0.99f) {
                oneEuroFilter.filter(rawScreenY, nowMs).coerceIn(0f, 1f)
            } else {
                smoothedY?.let { prev -> prev + emaAlpha * (rawScreenY - prev) } ?: rawScreenY
            }
        smoothedY = currentY

        val thresholdY = config.triggerThresholdY
        if (requireNeutralBeforeRearm) {
            val neutralGate = minOf(neutralRearmThresholdY, thresholdY - 0.10f)
            if (currentY <= neutralGate) {
                requireNeutralBeforeRearm = false
            } else {
                return GazeStepOutput(
                    smoothedScreenY = currentY,
                    cueProgress = 0f,
                    isInTriggerZone = false,
                    isLookAwayPaused = false,
                    shouldSleepCamera = false,
                    triggerDiscreteAdvance = false,
                    followScrollViewportDelta = 0f,
                    autoScrollSpeedMultiplier = 0f,
                    sessionState = GazeSessionState.TRACKING,
                )
            }
        }

        val inCooldown = nowMs < cooldownUntilMs

        return when (config.mode) {
            GazeScrollMode.DWELL_ADVANCE -> {
                val inZone = !inCooldown && currentY >= thresholdY
                var trigger = false
                if (inZone) {
                    dwellAccumMs += dtMs
                    if (dwellAccumMs >= config.dwellDurationMs.coerceIn(400L, 3000L)) {
                        trigger = true
                        dwellAccumMs = 0L
                        cooldownUntilMs = nowMs + postAdvanceCooldownMs
                    }
                } else {
                    dwellAccumMs = (dwellAccumMs - dtMs * 2L).coerceAtLeast(0L)
                }
                val progress =
                    if (trigger) {
                        1f
                    } else {
                        (dwellAccumMs.toFloat() / config.dwellDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                    }
                GazeStepOutput(
                    smoothedScreenY = currentY,
                    cueProgress = progress,
                    isInTriggerZone = inZone || progress > 0.02f,
                    isLookAwayPaused = false,
                    shouldSleepCamera = false,
                    triggerDiscreteAdvance = trigger,
                    followScrollViewportDelta = 0f,
                    autoScrollSpeedMultiplier = 0f,
                    sessionState = GazeSessionState.TRACKING,
                )
            }

            GazeScrollMode.EYE_FOLLOW_UP -> {
                var scrollDelta = 0f
                if (!followArmed) {
                    if (!inCooldown && currentY >= thresholdY) {
                        followArmed = true
                        followPeakY = currentY
                        followLastY = currentY
                    }
                } else {
                    if (currentY > followPeakY) {
                        followPeakY = currentY
                        followLastY = currentY
                    } else {
                        val upwardDelta = (followLastY - currentY).coerceAtLeast(0f)
                        if (upwardDelta > 0.008f) {
                            scrollDelta = (upwardDelta * 0.95f).coerceAtMost(0.25f)
                            followLastY = currentY
                        }
                    }
                    if (currentY <= 0.32f) {
                        followArmed = false
                        cooldownUntilMs = nowMs + 600L
                    }
                }
                val cue =
                    if (followArmed) {
                        ((followPeakY - currentY) / (followPeakY - 0.32f).coerceAtLeast(0.15f)).coerceIn(0.15f, 1f)
                    } else {
                        0f
                    }
                GazeStepOutput(
                    smoothedScreenY = currentY,
                    cueProgress = cue,
                    isInTriggerZone = followArmed,
                    isLookAwayPaused = false,
                    shouldSleepCamera = false,
                    triggerDiscreteAdvance = false,
                    followScrollViewportDelta = scrollDelta,
                    autoScrollSpeedMultiplier = 0f,
                    sessionState = GazeSessionState.TRACKING,
                )
            }

            GazeScrollMode.AUTO_SCROLL_SPEED -> {
                val speedMult =
                    when {
                        currentY < 0.22f -> 0f
                        currentY < thresholdY -> {
                            val frac = (currentY - 0.22f) / (thresholdY - 0.22f).coerceAtLeast(0.1f)
                            0.55f + frac * 0.60f
                        }
                        else -> {
                            val frac = (currentY - thresholdY) / (1f - thresholdY).coerceAtLeast(0.1f)
                            1.15f + frac * 1.05f
                        }
                    }
                val inBottom = currentY >= thresholdY
                val cue = ((currentY - 0.22f) / 0.78f).coerceIn(0f, 1f)
                GazeStepOutput(
                    smoothedScreenY = currentY,
                    cueProgress = cue,
                    isInTriggerZone = inBottom,
                    isLookAwayPaused = false,
                    shouldSleepCamera = false,
                    triggerDiscreteAdvance = false,
                    followScrollViewportDelta = 0f,
                    autoScrollSpeedMultiplier = speedMult,
                    sessionState = GazeSessionState.TRACKING,
                )
            }
        }
    }
}
