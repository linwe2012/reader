package com.linleon.reader.feature.reader.gaze

import kotlin.math.abs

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

/** User-adjustable runtime settings for the Eye-Tracking Scroll (Beta) playground. */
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
) {
    val triggerThresholdY: Float
        get() = (1f - triggerZoneFraction.coerceIn(0.15f, 0.40f)).coerceIn(0.55f, 0.88f)
}

/** Fitted 1D linear mapping `screenY = slope * rawSignal + intercept` from smooth-pursuit calibration. */
data class GazeCalibration(
    val slope: Float,
    val intercept: Float,
    val rSquared: Float,
    val sampleCount: Int,
) {
    fun mapToScreenY(rawSignal: Float): Float = (slope * rawSignal + intercept).coerceIn(0f, 1f)

    val isGoodQuality: Boolean
        get() = rSquared >= MIN_CALIBRATION_R_SQUARED && sampleCount >= MIN_CALIBRATION_SAMPLES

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
)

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
)

/**
 * Fits `screenY = slope * rawSignal + intercept` via ordinary least squares on `(rawSignal, targetY)` samples.
 * Returns `null` when there are too few samples or zero variance in `rawSignal`.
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
    val r = ssXY / kotlin.math.sqrt(ssXX * ssYY)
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
 * Pure-Kotlin state machine driving all three eye-tracking scroll modes with EMA smoothing,
 * look-away auto-pause, and post-advance cooldown.
 */
class GazeScrollStateMachine(
    private val emaAlpha: Float = 0.28f,
    private val lookAwayPauseMs: Long = 700L,
    private val cameraSleepMs: Long = 20_000L,
    private val postAdvanceCooldownMs: Long = 1_200L,
) {
    private var smoothedY: Float? = null
    private var lastFaceSeenMs: Long = 0L
    private var lastStepMs: Long = 0L
    private var dwellAccumMs: Long = 0L
    private var cooldownUntilMs: Long = 0L
    private var followArmed: Boolean = false
    private var followPeakY: Float = 0f
    private var followLastY: Float = 0f

    fun reset() {
        smoothedY = null
        lastFaceSeenMs = 0L
        lastStepMs = 0L
        dwellAccumMs = 0L
        cooldownUntilMs = 0L
        followArmed = false
        followPeakY = 0f
        followLastY = 0f
    }

    fun step(
        sample: GazeFrameSample,
        calibration: GazeCalibration,
        config: GazeScrollConfig,
        nowMs: Long = sample.timestampMs,
    ): GazeStepOutput {
        val dtMs =
            if (lastStepMs == 0L) {
                0L
            } else {
                (nowMs - lastStepMs).coerceIn(0L, 400L)
            }
        lastStepMs = nowMs

        val hasValidEyes = sample.faceDetected && sample.eyesOpen
        if (!hasValidEyes) {
            if (lastFaceSeenMs == 0L) lastFaceSeenMs = nowMs
            val missingMs = (nowMs - lastFaceSeenMs).coerceAtLeast(0L)
            val isPaused = missingMs >= lookAwayPauseMs
            val shouldSleep = missingMs >= cameraSleepMs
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
            )
        }

        lastFaceSeenMs = nowMs
        val rawScreenY = calibration.mapToScreenY(sample.rawSignal)
        val currentY =
            smoothedY?.let { prev -> prev + emaAlpha * (rawScreenY - prev) }
                ?: rawScreenY
        smoothedY = currentY

        val thresholdY = config.triggerThresholdY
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
                            // Map upward eye travel smoothly to viewport scroll so the line tracks with your eyes.
                            scrollDelta = (upwardDelta * 0.95f).coerceAtMost(0.25f)
                            followLastY = currentY
                        }
                    }
                    // Disarm once eyes return to the upper third of the screen.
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
                )
            }

            GazeScrollMode.AUTO_SCROLL_SPEED -> {
                // Top 22% pauses scroll; middle cruises near 0.7x..1.1x; bottom zone ramps smoothly up to 2.1x.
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
                )
            }
        }
    }
}
