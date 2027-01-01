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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalSheet
import com.linleon.reader.core.ui.components.QuietSurface
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.GazeCalibrationProfile
import com.linleon.reader.model.GazeProfileSelectionPolicy
import com.linleon.reader.model.GazeProfileStoreState
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Settings, posture profiles & mode-testing sheet for Eye-Tracking Scroll (Beta).
 * Lets the user switch between all 3 scroll modes, 3 visual markers, saved reading positions,
 * and dev switches for A/B testing calibration and smoothing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GazeControlSheet(
    chrome: QuietChromeTokens,
    config: GazeScrollConfig,
    calibration: GazeCalibration?,
    sessionState: GazeSessionState = GazeSessionState.OFF,
    profileState: GazeProfileStoreState = GazeProfileStoreState(),
    activeProfileId: String? = null,
    isDownloadingModel: Boolean,
    downloadProgress: Float,
    errorMessage: String?,
    onToggleEnabled: (Boolean) -> Unit,
    onResumeFromSleep: () -> Unit = {},
    onUpdateConfig: (GazeScrollConfig) -> Unit,
    onStartCalibration: () -> Unit,
    onAddPosition: (String) -> Unit = { onStartCalibration() },
    onSelectProfile: (String) -> Unit = {},
    onRenameProfile: (String, String) -> Unit = { _, _ -> },
    onRecalibrateProfile: (GazeCalibrationProfile) -> Unit = { onStartCalibration() },
    onDeleteProfile: (String) -> Unit = {},
    onToggleAutoMatch: (Boolean) -> Unit = {},
    onDismiss: () -> Unit,
) {
    var showAddPositionDialog by remember { mutableStateOf(false) }
    var renamingProfile by remember { mutableStateOf<GazeCalibrationProfile?>(null) }

    val defaultSitting = stringResource(UiR.string.gaze_profile_preset_sitting)
    val defaultStanding = stringResource(UiR.string.gaze_profile_preset_standing)
    val defaultLying = stringResource(UiR.string.gaze_profile_preset_lying)
    val defaultStand = stringResource(UiR.string.gaze_profile_preset_stand)
    val suggestedNames =
        remember(defaultSitting, defaultStanding, defaultLying, defaultStand) {
            listOf(defaultSitting, defaultStanding, defaultLying, defaultStand)
        }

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

            // Explicit Resume banner when camera went to sleep after prolonged absence
            if (sessionState == GazeSessionState.SLEEPING && config.enabled) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(chrome.accent.copy(alpha = 0.12f))
                            .border(BorderStroke(1.dp, chrome.accent.copy(alpha = 0.45f)), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(UiR.string.gaze_sleeping_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.ink,
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                    )
                    Button(
                        onClick = onResumeFromSleep,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = chrome.accent, contentColor = chrome.surface),
                    ) {
                        Text(text = stringResource(UiR.string.gaze_resume_btn))
                    }
                }
            }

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

            // Calibration status + quick calibrate row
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
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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

            // Saved reading positions (Phase 3 & 4)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.gaze_profiles_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.inkMuted,
                )
                TextButton(
                    onClick = { showAddPositionDialog = true },
                    enabled = !isDownloadingModel,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(
                        text = stringResource(UiR.string.gaze_profile_add_btn),
                        color = chrome.accent,
                    )
                }
            }

            if (profileState.profiles.isEmpty()) {
                Text(
                    text = stringResource(UiR.string.gaze_profiles_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (profile in profileState.profiles) {
                        val isLocked =
                            profileState.policy == GazeProfileSelectionPolicy.LOCKED &&
                                profileState.lockedProfileId == profile.id
                        val isActive = activeProfileId == profile.id || isLocked
                        GazeProfileRowCard(
                            chrome = chrome,
                            profile = profile,
                            isActive = isActive,
                            isLocked = isLocked,
                            onSelect = { onSelectProfile(profile.id) },
                            onRename = { renamingProfile = profile },
                            onRecalibrate = { onRecalibrateProfile(profile) },
                            onDelete = { onDeleteProfile(profile.id) },
                        )
                    }
                }
            }

            // Automatic position matching toggle (off by default per plan)
            if (profileState.profiles.size >= 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = stringResource(UiR.string.gaze_auto_match_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.ink,
                        )
                        Text(
                            text = stringResource(UiR.string.gaze_auto_match_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                    Switch(
                        checked = config.autoMatchProfiles && profileState.policy == GazeProfileSelectionPolicy.AUTO,
                        onCheckedChange = onToggleAutoMatch,
                        colors =
                            SwitchDefaults.colors(
                                checkedThumbColor = chrome.surface,
                                checkedTrackColor = chrome.accent,
                            ),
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

            // Dev switches for A/B calibration, filtering, and cadence testing
            Text(
                text = stringResource(UiR.string.gaze_dev_section_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.inkMuted,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(UiR.string.gaze_dev_stationary_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = chrome.ink,
                    )
                    Text(
                        text = stringResource(UiR.string.gaze_dev_stationary_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                Switch(
                    checked = config.useStationaryCalibration,
                    onCheckedChange = { onUpdateConfig(config.copy(useStationaryCalibration = it)) },
                    colors =
                        SwitchDefaults.colors(
                            checkedThumbColor = chrome.surface,
                            checkedTrackColor = chrome.accent,
                        ),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(UiR.string.gaze_dev_one_euro_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = chrome.ink,
                    )
                    Text(
                        text = stringResource(UiR.string.gaze_dev_one_euro_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                Switch(
                    checked = config.useOneEuroFilter,
                    onCheckedChange = { onUpdateConfig(config.copy(useOneEuroFilter = it)) },
                    colors =
                        SwitchDefaults.colors(
                            checkedThumbColor = chrome.surface,
                            checkedTrackColor = chrome.accent,
                        ),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(UiR.string.gaze_dev_fps_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.ink,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (fpsOption in listOf(10, 15, 20, 30)) {
                        GazeChipOption(
                            chrome = chrome,
                            label = "$fpsOption Hz", // i18n-ignore
                            selected = config.sanitizedTargetAnalysisFps == fpsOption,
                            onClick = { onUpdateConfig(config.copy(targetAnalysisFps = fpsOption)) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    if (showAddPositionDialog) {
        var nameInput by remember { mutableStateOf(suggestedNames.firstOrNull().orEmpty()) }
        QuietAlertDialog(
            chrome = chrome,
            onDismissRequest = { showAddPositionDialog = false },
            title = { Text(text = stringResource(UiR.string.gaze_profile_add_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (preset in suggestedNames) {
                            GazeChipOption(
                                chrome = chrome,
                                label = preset,
                                selected = nameInput.equals(preset, ignoreCase = true),
                                onClick = { nameInput = preset },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        singleLine = true,
                        label = { Text(text = stringResource(UiR.string.gaze_profile_name_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = nameInput.trim().ifBlank { defaultSitting }
                        showAddPositionDialog = false
                        onAddPosition(cleaned)
                    },
                ) {
                    Text(text = stringResource(UiR.string.gaze_calibrate_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddPositionDialog = false }) {
                    Text(text = stringResource(UiR.string.action_cancel))
                }
            },
        )
    }

    val targetRename = renamingProfile
    if (targetRename != null) {
        var renameInput by remember(targetRename.id) { mutableStateOf(targetRename.label) }
        QuietAlertDialog(
            chrome = chrome,
            onDismissRequest = { renamingProfile = null },
            title = { Text(text = stringResource(UiR.string.gaze_profile_rename_title)) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    label = { Text(text = stringResource(UiR.string.gaze_profile_name_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = renameInput.trim()
                        if (cleaned.isNotEmpty()) {
                            onRenameProfile(targetRename.id, cleaned)
                        }
                        renamingProfile = null
                    },
                ) {
                    Text(text = stringResource(UiR.string.gaze_profile_rename))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingProfile = null }) {
                    Text(text = stringResource(UiR.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun GazeProfileRowCard(
    chrome: QuietChromeTokens,
    profile: GazeCalibrationProfile,
    isActive: Boolean,
    isLocked: Boolean,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onRecalibrate: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val borderColor = if (isActive) chrome.accent else chrome.borderSubtle
    val bgColor = if (isActive) chrome.accent.copy(alpha = 0.10f) else chrome.surface.copy(alpha = 0.5f)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(bgColor)
                .border(BorderStroke(1.dp, borderColor), shape)
                .clickable(onClick = onSelect)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = profile.label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isActive) chrome.accent else chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isLocked || isActive) {
                Text(
                    text =
                        stringResource(
                            if (isLocked) UiR.string.gaze_profile_locked_badge else UiR.string.gaze_profile_active_badge,
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.accent,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(chrome.accent.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            text =
                stringResource(
                    UiR.string.gaze_calibrated_status,
                    (profile.model.rSquared * 100f).roundToInt(),
                ),
            style = MaterialTheme.typography.labelSmall,
            color = chrome.inkMuted,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(
                onClick = onRename,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = stringResource(UiR.string.gaze_profile_rename), color = chrome.ink)
            }
            TextButton(
                onClick = onRecalibrate,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = stringResource(UiR.string.gaze_recalibrate_btn), color = chrome.accent)
            }
            TextButton(
                onClick = onDelete,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = stringResource(UiR.string.gaze_profile_delete), color = MaterialTheme.colorScheme.error)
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
                .defaultMinSize(minHeight = 44.dp)
                .clip(shape)
                .background(if (selected) chrome.accent.copy(alpha = 0.16f) else chrome.surface.copy(alpha = 0.5f))
                .border(BorderStroke(1.dp, if (selected) chrome.accent else chrome.borderSubtle), shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 10.dp),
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
 * Stationary-target 5-point fitting + 2-point held-out validation calibration overlay (Phase 2).
 *
 * - Renders an 18 dp solid center + crisp crosshair + 64 dp high-contrast ring + outer progress arc.
 * - Clamps targets inside safe insets so no target is covered by cutouts, header text, or Cancel.
 * - Pauses cleanly during blinks, retries on head pose drift, and never destroys an existing profile
 *   on cancel or validation failure.
 */
@Composable
internal fun StationaryGazeCalibrationOverlay(
    chrome: QuietChromeTokens,
    latestSample: GazeFrameSample,
    triggerThresholdY: Float,
    targetProfileId: String?,
    targetProfileLabel: String,
    targetCreatedAtEpochMs: Long?,
    errorMessage: String? = null,
    onCalibrated: (GazeCalibrationProfile) -> Unit,
    onCancel: () -> Unit,
) {
    var attemptId by remember { mutableIntStateOf(0) }
    var deliveredProfileId by remember(attemptId) { mutableStateOf<String?>(null) }

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(chrome.surface.copy(alpha = 0.94f))
                .statusBarsPadding()
                .navigationBarsPadding(),
    ) {
        val density = LocalDensity.current
        val maxHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val maxWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val ringDiameterDp = 64.dp
        val ringRadiusPx = with(density) { (ringDiameterDp / 2).toPx() }
        val topSafePx = with(density) { 120.dp.toPx() } + ringRadiusPx
        val bottomSafePx = with(density) { 96.dp.toPx() } + ringRadiusPx
        val sideSafePx = with(density) { 16.dp.toPx() } + ringRadiusPx

        val clampedTargets =
            remember(maxWidthPx, maxHeightPx) {
                StationaryCalibrationCoordinator.clampTargets(
                    minX = (sideSafePx / maxWidthPx).coerceIn(0.08f, 0.30f),
                    maxX = (1f - sideSafePx / maxWidthPx).coerceIn(0.70f, 0.92f),
                    minY = (topSafePx / maxHeightPx).coerceIn(0.14f, 0.32f),
                    maxY = (1f - bottomSafePx / maxHeightPx).coerceIn(0.68f, 0.88f),
                )
            }

        val coordinator =
            remember(attemptId, targetProfileId, targetProfileLabel, triggerThresholdY, clampedTargets) {
                StationaryCalibrationCoordinator(
                    clockMs = { SystemClock.uptimeMillis() },
                    triggerThresholdY = triggerThresholdY,
                    profileId = targetProfileId ?: "gaze_${UUID.randomUUID().toString().take(8)}",
                    profileLabel = targetProfileLabel,
                    createdAtEpochMs = targetCreatedAtEpochMs ?: System.currentTimeMillis(),
                    targets = clampedTargets,
                )
            }
        var uiState by remember(coordinator) { mutableStateOf(coordinator.currentState()) }
        val latestErrorMessage by rememberUpdatedState(errorMessage)

        LaunchedEffect(coordinator) {
            while (true) {
                withFrameMillis {}
                val next = coordinator.tick(SystemClock.uptimeMillis())
                uiState = next
                if (next.phase == StationaryCalibrationPhase.COMPLETED || next.phase == StationaryCalibrationPhase.FAILED) {
                    break
                }
            }
        }

        LaunchedEffect(latestSample.captureTimestampMs, latestSample.timestampMs, coordinator) {
            if (latestSample.timestampMs > 0L || latestSample.captureTimestampMs > 0L) {
                uiState = coordinator.onSample(latestSample, SystemClock.uptimeMillis())
            }
        }

        LaunchedEffect(uiState.phase, uiState.completedProfile) {
            val completed = uiState.completedProfile
            if (uiState.phase == StationaryCalibrationPhase.COMPLETED && completed != null && deliveredProfileId != completed.id) {
                deliveredProfileId = completed.id
                onCalibrated(completed)
            }
        }

        val stepProgressText =
            if (uiState.currentTarget.isValidationOnly) {
                stringResource(UiR.string.gaze_stationary_validating)
            } else {
                stringResource(
                    UiR.string.gaze_stationary_step_progress,
                    uiState.targetIndex + 1,
                    uiState.totalTargets,
                )
            }

        // Top prompt header with polite accessibility announcements
        Column(
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 24.dp, vertical = 14.dp)
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = stepProgressText
                    },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(UiR.string.gaze_stationary_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
            )
            Text(
                text = stringResource(UiR.string.gaze_stationary_prompt),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                textAlign = TextAlign.Center,
            )
            val statusSubtext =
                when {
                    uiState.isPausedForBlink -> stringResource(UiR.string.gaze_stationary_blink_paused)
                    uiState.retryCountOnPoint > 0 && uiState.phase == StationaryCalibrationPhase.SETTLING ->
                        stringResource(UiR.string.gaze_stationary_pose_drift)
                    uiState.phase == StationaryCalibrationPhase.ACQUIRING_FACE ->
                        stringResource(UiR.string.gaze_cal_searching)
                    else -> stepProgressText
                }
            Text(
                text = statusSubtext,
                style = MaterialTheme.typography.labelMedium,
                color = if (uiState.isPausedForBlink || uiState.retryCountOnPoint > 0) MaterialTheme.colorScheme.error else chrome.accent,
                textAlign = TextAlign.Center,
            )
        }

        val hasFailure = !latestErrorMessage.isNullOrBlank() || uiState.phase == StationaryCalibrationPhase.FAILED
        if (!hasFailure) {
            val targetX = (maxWidthPx * uiState.currentTarget.xFraction - ringRadiusPx).roundToInt()
            val targetY = (maxHeightPx * uiState.currentTarget.yFraction - ringRadiusPx).roundToInt()
            val animatedPointProgress by animateFloatAsState(
                targetValue = uiState.pointProgress.coerceIn(0f, 1f),
                animationSpec = tween(durationMillis = 80),
                label = "stationary_target_arc",
            )
            val isLocked = latestSample.isValidForGaze
            val ringColor = if (isLocked && !uiState.isPausedForBlink) chrome.accent else chrome.inkMuted
            val centerColor = if (isLocked) chrome.accent else chrome.ink

            Box(
                modifier =
                    Modifier
                        .offset { IntOffset(targetX, targetY) }
                        .size(ringDiameterDp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 3.dp.toPx()
                    val arcInset = strokePx * 0.5f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    // High-contrast 64 dp base ring
                    drawCircle(
                        color = ringColor.copy(alpha = 0.28f),
                        radius = (size.minDimension - strokePx) * 0.5f,
                        style = Stroke(width = strokePx),
                    )
                    // Outer progress arc
                    if (animatedPointProgress > 0.01f) {
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * animatedPointProgress,
                            useCenter = false,
                            topLeft = Offset(arcInset, arcInset),
                            size = arcSize,
                            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                    // Subtle crosshair lines
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val crossHalf = 18.dp.toPx()
                    drawLine(
                        color = chrome.ink.copy(alpha = 0.45f),
                        start = Offset(cx - crossHalf, cy),
                        end = Offset(cx + crossHalf, cy),
                        strokeWidth = 1.2.dp.toPx(),
                    )
                    drawLine(
                        color = chrome.ink.copy(alpha = 0.45f),
                        start = Offset(cx, cy - crossHalf),
                        end = Offset(cx, cy + crossHalf),
                        strokeWidth = 1.2.dp.toPx(),
                    )
                    // 18 dp solid center target
                    drawCircle(
                        color = centerColor,
                        radius = 9.dp.toPx(),
                        center = Offset(cx, cy),
                    )
                }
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
                    val failureText =
                        when {
                            !latestErrorMessage.isNullOrBlank() -> latestErrorMessage.orEmpty()
                            uiState.failureReason == CalibrationFailureReason.POSE_UNSTABLE ->
                                stringResource(UiR.string.gaze_stationary_failed_drift)
                            uiState.failureReason == CalibrationFailureReason.THRESHOLD_SEPARATION_FAILED ||
                                uiState.failureReason == CalibrationFailureReason.FLAT_OR_INVERTED_SIGNAL ->
                                stringResource(UiR.string.gaze_stationary_failed_separation)
                            uiState.failureReason == CalibrationFailureReason.VALIDATION_ERROR_TOO_HIGH ->
                                stringResource(
                                    UiR.string.gaze_stationary_failed_validation,
                                    ((uiState.medianAbsError ?: 0.12f) * 100f).roundToInt(),
                                )
                            else -> stringResource(UiR.string.gaze_cal_failed)
                        }
                    Text(
                        text = failureText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = chrome.ink,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = { attemptId += 1 },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = chrome.accent, contentColor = chrome.surface),
                    ) {
                        Text(text = stringResource(UiR.string.gaze_cal_retry))
                    }
                }
            }
        }

        // Bottom overall progress + Cancel
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!hasFailure) {
                LinearProgressIndicator(
                    progress = { uiState.overallProgress },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                    color = chrome.accent,
                    trackColor = chrome.borderSubtle,
                )
            }
            TextButton(
                onClick = onCancel,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.action_cancel),
                    color = chrome.inkMuted,
                )
            }
        }
    }
}

/**
 * Legacy wall-clock smooth-pursuit calibration overlay retained behind the dev switch for A/B comparison.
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
    val latestEyesLocked by rememberUpdatedState(latestSample.faceDetected && latestSample.eyesOpen)
    val latestErrorMessage by rememberUpdatedState(errorMessage)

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
 * Unobtrusive reading-time gaze feedback overlay (zero touch interception except explicit Resume/Position pills).
 * Renders the user's chosen visual marker (dashed progress line, zooming bottom bar, or edge bar)
 * plus an optional live gaze height visualizer for tuning.
 */
@Composable
internal fun GazeReadingOverlay(
    chrome: QuietChromeTokens,
    config: GazeScrollConfig,
    stepOutput: GazeStepOutput,
    fps: Float,
    sessionState: GazeSessionState = GazeSessionState.TRACKING,
    matchDecision: GazeProfileMatchDecision? = null,
    anchorLineYFraction: Float? = null,
    anchorLineAlpha: Float = 0f,
    onResumeFromSleep: () -> Unit = {},
    onOpenGazeControls: () -> Unit = {},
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
        if (config.showDebugVisualizer && sessionState != GazeSessionState.SLEEPING) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val zoneTopY = size.height * triggerYFraction
                drawRect(
                    color = accent.copy(alpha = if (stepOutput.isInTriggerZone) 0.08f else 0.03f),
                    topLeft = Offset(0f, zoneTopY),
                    size = Size(size.width, size.height - zoneTopY),
                )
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

        // Explicit Resume pill when camera slept after 20 s of absence
        if (sessionState == GazeSessionState.SLEEPING) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(chrome.surface.copy(alpha = 0.92f))
                        .border(BorderStroke(1.dp, accent.copy(alpha = 0.65f)), RoundedCornerShape(999.dp))
                        .clickable(onClick = onResumeFromSleep)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${stringResource(UiR.string.gaze_status_paused)} · ${stringResource(UiR.string.gaze_resume_btn)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
            }
        } else if (
            matchDecision != null &&
            (
                matchDecision.status == GazeProfileMatchStatus.AUTO_UNKNOWN_POSTURE ||
                    matchDecision.status == GazeProfileMatchStatus.AUTO_AMBIGUOUS ||
                    matchDecision.status == GazeProfileMatchStatus.LOCKED_INCOMPATIBLE
            )
        ) {
            // Unobtrusive pill when posture doesn't match a saved profile
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(chrome.surface.copy(alpha = 0.92f))
                        .border(BorderStroke(1.dp, chrome.borderSubtle), RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenGazeControls)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(UiR.string.gaze_posture_mismatch_pill),
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.ink,
                )
            }
        }

        // Moving auxiliary reading-position line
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
        if (sessionState == GazeSessionState.TRACKING) {
            when (config.markerStyle) {
                GazeVisualMarkerStyle.DASHED_PROGRESS_LINE -> {
                    val showLine = stepOutput.isInTriggerZone || animatedCue > 0.01f || config.showDebugVisualizer
                    if (showLine) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val y = size.height * triggerYFraction
                            val padX = 28.dp.toPx()
                            val totalW = (size.width - padX * 2f).coerceAtLeast(1f)
                            val dash = PathEffect.dashPathEffect(floatArrayOf(12.dp.toPx(), 7.dp.toPx()), 0f)
                            drawLine(
                                color = subtleTrack,
                                start = Offset(padX, y),
                                end = Offset(padX + totalW, y),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = dash,
                            )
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
                            drawRoundRect(
                                color = subtleTrack,
                                topLeft = Offset((size.width - maxW) * 0.5f, (size.height - 8.dp.toPx()) * 0.5f),
                                size = Size(maxW, 8.dp.toPx()),
                                cornerRadius = CornerRadius(999f, 999f),
                            )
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
}
