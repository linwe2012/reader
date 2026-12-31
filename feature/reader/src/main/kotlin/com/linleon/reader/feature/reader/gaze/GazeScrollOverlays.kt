package com.linleon.reader.feature.reader.gaze

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalSheet
import com.linleon.reader.core.ui.components.QuietSurface
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Settings & mode-testing sheet for Eye-Tracking Scroll (Beta).
 * Lets the user switch between all 3 scroll modes and all 3 visual markers on the fly.
 */
@Composable
internal fun GazeControlSheet(
    chrome: QuietChromeTokens,
    config: GazeScrollConfig,
    calibration: GazeCalibration?,
    isDownloadingModel: Boolean,
    downloadProgress: Float,
    errorMessage: String?,
    onToggleEnabled: (Boolean) -> Unit,
    onUpdateConfig: (GazeScrollConfig) -> Unit,
    onStartCalibration: () -> Unit,
    onDismiss: () -> Unit,
) {
    QuietModalSheet(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(UiR.string.gaze_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
            )

            // Master enable toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(UiR.string.gaze_enable_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = chrome.ink,
                    )
                    Text(
                        text = stringResource(UiR.string.gaze_enable_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                Switch(
                    checked = config.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors =
                        SwitchDefaults.colors(
                            checkedThumbColor = chrome.surface,
                            checkedTrackColor = chrome.accent,
                        ),
                )
            }

            if (isDownloadingModel) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(UiR.string.gaze_downloading_model, (downloadProgress * 100f).roundToInt()),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.accent,
                    )
                    LinearProgressIndicator(
                        progress = { downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                        color = chrome.accent,
                        trackColor = chrome.borderSubtle,
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Calibration status + action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val calLabel =
                    if (calibration != null) {
                        stringResource(UiR.string.gaze_calibrated_status, (calibration.rSquared * 100f).roundToInt())
                    } else {
                        stringResource(UiR.string.gaze_uncalibrated_status)
                    }
                Text(
                    text = calLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (calibration != null) chrome.accent else chrome.inkMuted,
                )
                OutlinedButton(
                    onClick = onStartCalibration,
                    enabled = !isDownloadingModel,
                    border = BorderStroke(1.dp, chrome.accent.copy(alpha = 0.6f)),
                ) {
                    Text(
                        text =
                            stringResource(
                                if (calibration != null) UiR.string.gaze_recalibrate_btn else UiR.string.gaze_calibrate_btn,
                            ),
                        color = chrome.accent,
                    )
                }
            }

            // Scroll mode selector
            Text(
                text = stringResource(UiR.string.gaze_mode_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.inkMuted,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GazeModeOptionCard(
                    chrome = chrome,
                    title = stringResource(UiR.string.gaze_mode_dwell),
                    description = stringResource(UiR.string.gaze_mode_dwell_desc),
                    selected = config.mode == GazeScrollMode.DWELL_ADVANCE,
                    onClick = { onUpdateConfig(config.copy(mode = GazeScrollMode.DWELL_ADVANCE)) },
                )
                GazeModeOptionCard(
                    chrome = chrome,
                    title = stringResource(UiR.string.gaze_mode_follow),
                    description = stringResource(UiR.string.gaze_mode_follow_desc),
                    selected = config.mode == GazeScrollMode.EYE_FOLLOW_UP,
                    onClick = { onUpdateConfig(config.copy(mode = GazeScrollMode.EYE_FOLLOW_UP)) },
                )
                GazeModeOptionCard(
                    chrome = chrome,
                    title = stringResource(UiR.string.gaze_mode_speed),
                    description = stringResource(UiR.string.gaze_mode_speed_desc),
                    selected = config.mode == GazeScrollMode.AUTO_SCROLL_SPEED,
                    onClick = { onUpdateConfig(config.copy(mode = GazeScrollMode.AUTO_SCROLL_SPEED)) },
                )
            }

            // Visual marker selector
            Text(
                text = stringResource(UiR.string.gaze_marker_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.inkMuted,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GazeChipOption(
                    chrome = chrome,
                    label = stringResource(UiR.string.gaze_marker_dashed),
                    selected = config.markerStyle == GazeVisualMarkerStyle.DASHED_PROGRESS_LINE,
                    onClick = { onUpdateConfig(config.copy(markerStyle = GazeVisualMarkerStyle.DASHED_PROGRESS_LINE)) },
                    modifier = Modifier.weight(1f),
                )
                GazeChipOption(
                    chrome = chrome,
                    label = stringResource(UiR.string.gaze_marker_zoom),
                    selected = config.markerStyle == GazeVisualMarkerStyle.ZOOM_BOTTOM_BAR,
                    onClick = { onUpdateConfig(config.copy(markerStyle = GazeVisualMarkerStyle.ZOOM_BOTTOM_BAR)) },
                    modifier = Modifier.weight(1f),
                )
                GazeChipOption(
                    chrome = chrome,
                    label = stringResource(UiR.string.gaze_marker_edge),
                    selected = config.markerStyle == GazeVisualMarkerStyle.EDGE_BAR,
                    onClick = { onUpdateConfig(config.copy(markerStyle = GazeVisualMarkerStyle.EDGE_BAR)) },
                    modifier = Modifier.weight(1f),
                )
            }

            // Bottom trigger zone slider
            Column {
                Text(
                    text = stringResource(UiR.string.gaze_trigger_zone_label, (config.triggerZoneFraction * 100f).roundToInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.ink,
                )
                Slider(
                    value = config.triggerZoneFraction,
                    onValueChange = { onUpdateConfig(config.copy(triggerZoneFraction = it.coerceIn(0.15f, 0.40f))) },
                    valueRange = 0.15f..0.40f,
                    colors =
                        SliderDefaults.colors(
                            thumbColor = chrome.accent,
                            activeTrackColor = chrome.accent,
                        ),
                )
            }

            // Dwell duration slider (when in Dwell mode)
            if (config.mode == GazeScrollMode.DWELL_ADVANCE) {
                Column {
                    Text(
                        text = stringResource(UiR.string.gaze_dwell_time_label, config.dwellDurationMs / 1000f),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.ink,
                    )
                    Slider(
                        value = config.dwellDurationMs / 1000f,
                        onValueChange = { sec ->
                            val snappedMs = ((sec * 10f).roundToInt() * 100L).coerceIn(500L, 2000L)
                            onUpdateConfig(config.copy(dwellDurationMs = snappedMs))
                        },
                        valueRange = 0.5f..2.0f,
                        colors =
                            SliderDefaults.colors(
                                thumbColor = chrome.accent,
                                activeTrackColor = chrome.accent,
                            ),
                    )
                }
            }

            // Live gaze visualizer toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.gaze_debug_visualizer_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = chrome.ink,
                )
                Switch(
                    checked = config.showDebugVisualizer,
                    onCheckedChange = { onUpdateConfig(config.copy(showDebugVisualizer = it)) },
                    colors =
                        SwitchDefaults.colors(
                            checkedThumbColor = chrome.surface,
                            checkedTrackColor = chrome.accent,
                        ),
                )
            }
        }
    }
}

@Composable
private fun GazeModeOptionCard(
    chrome: QuietChromeTokens,
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val borderColor = if (selected) chrome.accent else chrome.borderSubtle
    val bgColor = if (selected) chrome.accent.copy(alpha = 0.12f) else chrome.surface.copy(alpha = 0.5f)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(bgColor)
                .border(BorderStroke(1.dp, borderColor), shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) chrome.accent else chrome.ink,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
    }
}

@Composable
private fun GazeChipOption(
    chrome: QuietChromeTokens,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(if (selected) chrome.accent.copy(alpha = 0.16f) else chrome.surface.copy(alpha = 0.5f))
                .border(BorderStroke(1.dp, if (selected) chrome.accent else chrome.borderSubtle), shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) chrome.accent else chrome.ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/**
 * Wall-clock smooth-pursuit calibration overlay.
 *
 * Uses [SystemClock.uptimeMillis] directly so the sweeping target orb is completely unaffected by
 * Android's system animator duration scale. Sweeps smoothly Top -> Bottom -> Top over 4.2 s while
 * collecting paired `(rawSignal, orbY)` samples and fitting a linear calibration with R² quality check.
 */
@Composable
internal fun GazeCalibrationOverlay(
    chrome: QuietChromeTokens,
    latestSample: GazeFrameSample,
    errorMessage: String? = null,
    onCalibrated: (GazeCalibration) -> Unit,
    onCancel: () -> Unit,
) {
    var attemptId by remember { mutableStateOf(0) }
    var orbYFraction by remember { mutableFloatStateOf(0.14f) }
    var sweepProgress by remember { mutableFloatStateOf(0f) }
    var failedMessage by remember { mutableStateOf<String?>(null) }
    var failedLowSamples by remember { mutableStateOf<Int?>(null) }
    var failedLowR2 by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val collectedSamples = remember(attemptId) { mutableStateListOf<Pair<Float, Float>>() }
    var lastSampleTimestamp by remember(attemptId) { mutableStateOf(0L) }
    var eyesLocked by remember(attemptId) { mutableStateOf(false) }
    val latestEyesLocked by androidx.compose.runtime.rememberUpdatedState(latestSample.faceDetected && latestSample.eyesOpen)
    val latestErrorMessage by androidx.compose.runtime.rememberUpdatedState(errorMessage)

    LaunchedEffect(latestSample.faceDetected, latestSample.eyesOpen, attemptId) {
        if (latestSample.faceDetected && latestSample.eyesOpen) {
            eyesLocked = true
        }
    }

    LaunchedEffect(errorMessage, attemptId) {
        if (!errorMessage.isNullOrBlank()) {
            failedMessage = errorMessage
        }
    }

    LaunchedEffect(latestSample.timestampMs, attemptId, sweepProgress, failedMessage) {
        if (failedMessage != null) return@LaunchedEffect
        if (sweepProgress <= 0f || sweepProgress >= 1f) return@LaunchedEffect
        if (latestSample.timestampMs <= lastSampleTimestamp) return@LaunchedEffect
        if (latestSample.faceDetected && latestSample.eyesOpen) {
            lastSampleTimestamp = latestSample.timestampMs
            collectedSamples += (latestSample.rawSignal to orbYFraction)
        }
    }

    LaunchedEffect(attemptId) {
        failedLowSamples = null
        failedLowR2 = null
        failedMessage = latestErrorMessage?.takeIf { it.isNotBlank() }
        if (failedMessage != null) return@LaunchedEffect
        collectedSamples.clear()
        orbYFraction = 0.14f
        sweepProgress = 0f
        // Wait for the camera and MediaPipe FaceLandmarker to lock onto the user's eyes before sweeping.
        while (!latestEyesLocked && !eyesLocked) {
            if (!latestErrorMessage.isNullOrBlank()) {
                failedMessage = latestErrorMessage
                return@LaunchedEffect
            }
            withFrameMillis {}
        }
        val startMs = SystemClock.uptimeMillis()
        val settleMs = 450L
        val sweepMs = 4200L
        while (true) {
            if (!latestErrorMessage.isNullOrBlank()) {
                failedMessage = latestErrorMessage
                return@LaunchedEffect
            }
            withFrameMillis {}
            val elapsed = SystemClock.uptimeMillis() - startMs
            if (elapsed < settleMs) {
                orbYFraction = 0.14f
                sweepProgress = 0f
            } else {
                val p = ((elapsed - settleMs).toFloat() / sweepMs.toFloat()).coerceIn(0f, 1f)
                sweepProgress = p
                // Smooth cosine sweep: 0.14 -> 0.86 -> 0.14 (1 full cycle)
                val wave = (1f - cos(2.0 * PI * p).toFloat()) * 0.5f
                orbYFraction = 0.14f + wave * 0.72f
                if (p >= 1f) break
            }
        }
        val fitted = fitLinearCalibration(collectedSamples.toList())
        when {
            fitted != null && fitted.isGoodQuality -> onCalibrated(fitted)
            fitted == null -> failedLowSamples = collectedSamples.size
            else -> failedLowR2 = (fitted.rSquared * 100f).roundToInt() to fitted.sampleCount
        }
    }
    val hasFailure = failedMessage != null || failedLowSamples != null || failedLowR2 != null

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(chrome.surface.copy(alpha = 0.92f))
                .statusBarsPadding()
                .navigationBarsPadding(),
    ) {
        val density = LocalDensity.current
        val maxHeightPx = with(density) { maxHeight.toPx() }
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val orbSizeDp = 36.dp
        val orbRadiusPx = with(density) { (orbSizeDp / 2).toPx() }

        // Instruction header
        Column(
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(UiR.string.gaze_cal_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
            )
            Text(
                text = stringResource(UiR.string.gaze_cal_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                textAlign = TextAlign.Center,
            )
            val lockText =
                if (latestSample.faceDetected && latestSample.eyesOpen) {
                    stringResource(UiR.string.gaze_cal_eyes_locked)
                } else {
                    stringResource(UiR.string.gaze_cal_searching)
                }
            Text(
                text = lockText,
                style = MaterialTheme.typography.labelSmall,
                color = if (latestSample.faceDetected && latestSample.eyesOpen) chrome.accent else chrome.inkMuted,
            )
            if (latestSample.fps > 0.1f || collectedSamples.isNotEmpty()) {
                Text(
                    text =
                        stringResource(
                            UiR.string.gaze_cal_live_stats,
                            latestSample.fps.roundToInt(),
                            collectedSamples.size,
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                )
            }
        }

        // Smooth-pursuit target orb
        if (!hasFailure) {
            val isLocked = latestSample.faceDetected && latestSample.eyesOpen
            val orbX = (maxWidthPx * 0.5f - orbRadiusPx).roundToInt()
            val orbY = (maxHeightPx * orbYFraction - orbRadiusPx).roundToInt()
            Box(
                modifier =
                    Modifier
                        .offset { IntOffset(orbX, orbY) }
                        .size(orbSizeDp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(orbSizeDp)
                            .clip(CircleShape)
                            .background((if (isLocked) chrome.accent else chrome.inkMuted).copy(alpha = 0.22f))
                            .border(
                                BorderStroke(2.dp, if (isLocked) chrome.accent else chrome.inkMuted.copy(alpha = 0.6f)),
                                CircleShape,
                            ),
                )
                Box(
                    modifier =
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(if (isLocked) chrome.accent else chrome.ink),
                )
            }
        } else {
            QuietSurface(
                role = QuietMaterialRole.MODAL_DIALOG,
                chrome = chrome,
                shape = RoundedCornerShape(16.dp),
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 28.dp),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val resolvedFailureText =
                        when {
                            !failedMessage.isNullOrBlank() -> failedMessage.orEmpty()
                            failedLowSamples != null ->
                                stringResource(UiR.string.gaze_cal_failed_few_samples, failedLowSamples ?: 0)
                            failedLowR2 != null -> {
                                val (r2Pct, count) = failedLowR2 ?: (0 to 0)
                                stringResource(UiR.string.gaze_cal_failed_low_r2, r2Pct, count)
                            }
                            else -> stringResource(UiR.string.gaze_cal_failed)
                        }
                    Text(
                        text = resolvedFailureText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = chrome.ink,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = { attemptId++ },
                        colors = ButtonDefaults.buttonColors(containerColor = chrome.accent, contentColor = chrome.surface),
                    ) {
                        Text(text = stringResource(UiR.string.gaze_cal_retry))
                    }
                }
            }
        }

        // Bottom progress + cancel
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (failedMessage == null) {
                LinearProgressIndicator(
                    progress = { sweepProgress },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                    color = chrome.accent,
                    trackColor = chrome.borderSubtle,
                )
            }
            TextButton(onClick = onCancel) {
                Text(
                    text = stringResource(UiR.string.action_cancel),
                    color = chrome.inkMuted,
                )
            }
        }
    }
}

/**
 * Unobtrusive reading-time gaze feedback overlay (zero touch interception).
 * Renders the user's chosen visual marker (dashed progress line, zooming bottom bar, or edge bar)
 * plus an optional live gaze height visualizer for tuning.
 */
@Composable
internal fun GazeReadingOverlay(
    chrome: QuietChromeTokens,
    config: GazeScrollConfig,
    stepOutput: GazeStepOutput,
    fps: Float,
    anchorLineYFraction: Float? = null,
    anchorLineAlpha: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val animatedCue by animateFloatAsState(
        targetValue = stepOutput.cueProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 90),
        label = "gaze_cue",
    )

    Box(modifier = modifier.fillMaxSize()) {
        val triggerYFraction = config.triggerThresholdY
        val accent = chrome.accent
        val subtleTrack = chrome.ink.copy(alpha = 0.22f)

        // Optional live gaze visualizer (right-edge gaze dot + faint trigger zone band + mini status chip)
        if (config.showDebugVisualizer) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val zoneTopY = size.height * triggerYFraction
                // Faint trigger-zone band at bottom
                drawRect(
                    color = accent.copy(alpha = if (stepOutput.isInTriggerZone) 0.08f else 0.03f),
                    topLeft = Offset(0f, zoneTopY),
                    size = Size(size.width, size.height - zoneTopY),
                )
                // Right-edge vertical gaze track & smoothed live gaze dot
                val trackX = size.width - 10.dp.toPx()
                drawLine(
                    color = subtleTrack,
                    start = Offset(trackX, size.height * 0.12f),
                    end = Offset(trackX, size.height * 0.88f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                val gazeY = stepOutput.smoothedScreenY
                if (gazeY != null) {
                    val dotY = size.height * gazeY.coerceIn(0.05f, 0.95f)
                    drawCircle(
                        color = if (stepOutput.isInTriggerZone) accent else chrome.ink.copy(alpha = 0.72f),
                        radius = 5.dp.toPx(),
                        center = Offset(trackX, dotY),
                    )
                }
            }

            // Tiny non-intrusive status badge in top-right corner
            val statusLabel =
                when {
                    stepOutput.isLookAwayPaused -> stringResource(UiR.string.gaze_status_paused)
                    config.mode == GazeScrollMode.AUTO_SCROLL_SPEED ->
                        "%.1f× · %d fps".format(stepOutput.autoScrollSpeedMultiplier, fps.roundToInt())
                    config.mode == GazeScrollMode.EYE_FOLLOW_UP && stepOutput.isInTriggerZone ->
                        stringResource(UiR.string.gaze_status_armed)
                    else -> "%d fps".format(fps.roundToInt())
                }
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 8.dp, end = 16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(chrome.surface.copy(alpha = 0.72f))
                        .border(BorderStroke(0.5.dp, chrome.borderSubtle), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (stepOutput.isInTriggerZone) accent else chrome.inkMuted,
                )
            }
        }

        // Moving auxiliary reading-position line: travels upward in exact lockstep with the page
        // during gaze-driven scrolling so the reader's eyes immediately stay locked on the text.
        if (anchorLineYFraction != null && anchorLineAlpha > 0.01f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val y = size.height * anchorLineYFraction.coerceIn(0.04f, 0.96f)
                val padX = 24.dp.toPx()
                val totalW = (size.width - padX * 2f).coerceAtLeast(1f)
                val dash = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx()), 0f)
                val lineColor = accent.copy(alpha = 0.78f * anchorLineAlpha.coerceIn(0f, 1f))
                drawLine(
                    color = lineColor,
                    start = Offset(padX, y),
                    end = Offset(padX + totalW, y),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = dash,
                )
                drawCircle(
                    color = accent.copy(alpha = 0.95f * anchorLineAlpha.coerceIn(0f, 1f)),
                    radius = 4.dp.toPx(),
                    center = Offset(padX - 6.dp.toPx(), y),
                )
            }
        }

        // Chosen visual marker cue
        when (config.markerStyle) {
            GazeVisualMarkerStyle.DASHED_PROGRESS_LINE -> {
                val showLine = stepOutput.isInTriggerZone || animatedCue > 0.01f || config.showDebugVisualizer
                if (showLine) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val y = size.height * triggerYFraction
                        val padX = 28.dp.toPx()
                        val totalW = (size.width - padX * 2f).coerceAtLeast(1f)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(12.dp.toPx(), 7.dp.toPx()), 0f)
                        // Base dashed track
                        drawLine(
                            color = subtleTrack,
                            start = Offset(padX, y),
                            end = Offset(padX + totalW, y),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = dash,
                        )
                        // Left-to-right accent fill across the dashed line
                        if (animatedCue > 0.01f) {
                            drawLine(
                                color = accent,
                                start = Offset(padX, y),
                                end = Offset(padX + totalW * animatedCue, y),
                                strokeWidth = 2.8.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = dash,
                            )
                        }
                    }
                }
            }

            GazeVisualMarkerStyle.ZOOM_BOTTOM_BAR -> {
                if (stepOutput.isInTriggerZone || animatedCue > 0.01f) {
                    Canvas(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 14.dp)
                                .fillMaxWidth()
                                .height(16.dp),
                    ) {
                        val minW = 36.dp.toPx()
                        val maxW = (size.width * 0.58f).coerceAtLeast(minW)
                        val curW = minW + (maxW - minW) * animatedCue
                        val curH = (3.dp + 5.dp * animatedCue).toPx()
                        val left = (size.width - curW) * 0.5f
                        val top = (size.height - curH) * 0.5f
                        // Target outline showing the zoom threshold
                        drawRoundRect(
                            color = subtleTrack,
                            topLeft = Offset((size.width - maxW) * 0.5f, (size.height - 8.dp.toPx()) * 0.5f),
                            size = Size(maxW, 8.dp.toPx()),
                            cornerRadius = CornerRadius(999f, 999f),
                        )
                        // Zooming accent bar
                        drawRoundRect(
                            color = accent.copy(alpha = 0.55f + 0.45f * animatedCue),
                            topLeft = Offset(left, top),
                            size = Size(curW, curH),
                            cornerRadius = CornerRadius(999f, 999f),
                        )
                    }
                }
            }

            GazeVisualMarkerStyle.EDGE_BAR -> {
                if (animatedCue > 0.01f) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomStart)
                                .navigationBarsPadding()
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(subtleTrack),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth(animatedCue)
                                    .fillMaxHeight()
                                    .background(accent),
                        )
                    }
                }
            }
        }
    }
}
