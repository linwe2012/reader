package com.linleon.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderActionCategory
import com.linleon.reader.model.ReaderGestureConfig
import com.linleon.reader.model.TapGridCell
import com.linleon.reader.model.VolumeKeyAction
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

internal sealed interface GesturePickerTarget {
    data class GridCell(
        val cell: TapGridCell,
    ) : GesturePickerTarget

    data object DoubleTapCenter : GesturePickerTarget

    data object TwoFingerTap : GesturePickerTarget

    data object TwoFingerDoubleTap : GesturePickerTarget

    data object LeftEdge : GesturePickerTarget

    data object RightEdge : GesturePickerTarget

    data object VolumeKey : GesturePickerTarget
}

@Composable
internal fun NoMenuEscapeReminder(
    chrome: QuietChromeTokens,
    onRestoreCenterMenu: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = chrome.accentSoft,
        border = BorderStroke(1.dp, chrome.accent),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(UiR.string.gesture_menu_warning),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.ink,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            TextButton(onClick = onRestoreCenterMenu) {
                Text(stringResource(UiR.string.action_fix), color = chrome.accent)
            }
        }
    }
}

@Composable
internal fun EdgeDragCard(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onPickLeft: () -> Unit,
    onPickRight: () -> Unit,
    onWidthChange: (Int) -> Unit,
    onTopGuardChange: (Int) -> Unit,
) {
    QuietGroupCard(chrome = chrome) {
        Text(stringResource(UiR.string.gesture_section_edge_drags), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        GestureBindingRow(stringResource(UiR.string.gesture_left_edge_swipe), config.leftEdgeDrag.localizedLabel(), chrome, onPickLeft)
        QuietHairlineDivider(chrome)
        GestureBindingRow(stringResource(UiR.string.gesture_right_edge_swipe), config.rightEdgeDrag.localizedLabel(), chrome, onPickRight)
        QuietHairlineDivider(chrome)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(UiR.string.gesture_edge_strip_width), style = MaterialTheme.typography.bodyMedium, color = chrome.ink)
            Text("${config.edgeStripWidthDp} dp", style = MaterialTheme.typography.bodySmall, color = chrome.inkMuted)
        }
        val range =
            ReaderGestureConfig.MIN_EDGE_STRIP_DP.toFloat()..ReaderGestureConfig.MAX_EDGE_STRIP_DP.toFloat()
        QuietThinSlider(
            value = config.edgeStripWidthDp.toFloat(),
            valueRange = range,
            onValueChange = { onWidthChange(it.roundToInt()) },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(UiR.string.gesture_top_edge_guard), style = MaterialTheme.typography.bodyMedium, color = chrome.ink)
            Text("${config.topEdgeGuardDp} dp", style = MaterialTheme.typography.bodySmall, color = chrome.inkMuted)
        }
        Text(
            text = stringResource(UiR.string.gesture_top_edge_guard_sub),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        val guardRange =
            ReaderGestureConfig.MIN_TOP_GUARD_DP.toFloat()..ReaderGestureConfig.MAX_TOP_GUARD_DP.toFloat()
        QuietThinSlider(
            value = config.topEdgeGuardDp.toFloat(),
            valueRange = guardRange,
            onValueChange = { onTopGuardChange(it.roundToInt()) },
            chrome = chrome,
        )
    }
}

@Composable
internal fun MultiTouchCard(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onPickDoubleTap: () -> Unit,
    onPickTwoFinger: () -> Unit,
    onPickTwoFingerDouble: () -> Unit,
) {
    QuietGroupCard(chrome = chrome) {
        Text(stringResource(UiR.string.gesture_section_taps), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        GestureBindingRow(
            stringResource(UiR.string.gesture_double_tap_center),
            config.doubleTapCenter.localizedLabel(),
            chrome,
            onPickDoubleTap,
        )
        if (config.doubleTapCenter != ReaderAction.NONE) {
            Text(
                text = stringResource(UiR.string.gesture_double_tap_delay),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        QuietHairlineDivider(chrome)
        GestureBindingRow(stringResource(UiR.string.gesture_two_finger_tap), config.twoFingerTap.localizedLabel(), chrome, onPickTwoFinger)
        QuietHairlineDivider(chrome)
        GestureBindingRow(
            stringResource(UiR.string.gesture_two_finger_double_tap),
            config.twoFingerDoubleTap.localizedLabel(),
            chrome,
            onPickTwoFingerDouble,
        )
    }
}

@Composable
internal fun VolumeAndOptionsCard(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onPickVolume: () -> Unit,
    onToggleInvertVolume: (Boolean) -> Unit,
    onToggleMirrorRtl: (Boolean) -> Unit,
) {
    QuietGroupCard(chrome = chrome) {
        Text(stringResource(UiR.string.gesture_section_hardware), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        GestureBindingRow(stringResource(UiR.string.gesture_volume_keys), config.volumeKeyAction.localizedLabel(), chrome, onPickVolume)
        if (config.volumeKeyAction != VolumeKeyAction.SYSTEM_VOLUME) {
            QuietHairlineDivider(chrome)
            QuietSwitchRow(
                title = stringResource(UiR.string.gesture_invert_volume),
                subtitle = stringResource(UiR.string.gesture_invert_volume_sub),
                checked = config.invertVolumeKeys,
                onCheckedChange = onToggleInvertVolume,
                chrome = chrome,
            )
        }
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.gesture_mirror_rtl),
            subtitle = stringResource(UiR.string.gesture_mirror_rtl_sub),
            checked = config.mirrorInRtl,
            onCheckedChange = onToggleMirrorRtl,
            chrome = chrome,
        )
    }
}

@Composable
internal fun GesturePickerDialog(
    target: GesturePickerTarget,
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onSelectAction: (ReaderAction) -> Unit,
    onSelectEdge: (EdgeDragAction) -> Unit,
    onSelectVolume: (VolumeKeyAction) -> Unit,
) {
    val title =
        when (target) {
            is GesturePickerTarget.GridCell ->
                stringResource(
                    UiR.string.gesture_zone_prefix,
                    target.cell.name
                        .replace('_', ' ')
                        .lowercase()
                        .replaceFirstChar { it.uppercase() },
                )
            GesturePickerTarget.DoubleTapCenter -> stringResource(UiR.string.gesture_double_tap_center)
            GesturePickerTarget.TwoFingerTap -> stringResource(UiR.string.gesture_two_finger_tap)
            GesturePickerTarget.TwoFingerDoubleTap -> stringResource(UiR.string.gesture_two_finger_double_tap)
            GesturePickerTarget.LeftEdge -> stringResource(UiR.string.gesture_left_edge_swipe)
            GesturePickerTarget.RightEdge -> stringResource(UiR.string.gesture_right_edge_swipe)
            GesturePickerTarget.VolumeKey -> stringResource(UiR.string.gesture_volume_keys)
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = chrome.surface,
        title = { Text(title, color = chrome.ink) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when (target) {
                    GesturePickerTarget.LeftEdge, GesturePickerTarget.RightEdge -> {
                        val current =
                            if (target == GesturePickerTarget.LeftEdge) {
                                config.leftEdgeDrag
                            } else {
                                config.rightEdgeDrag
                            }
                        for (edge in EdgeDragAction.entries) {
                            PickerOptionRow(edge.localizedLabel(), edge == current, chrome) { onSelectEdge(edge) }
                        }
                    }
                    GesturePickerTarget.VolumeKey -> {
                        for (vol in VolumeKeyAction.entries) {
                            PickerOptionRow(vol.localizedLabel(), vol == config.volumeKeyAction, chrome) { onSelectVolume(vol) }
                        }
                    }
                    is GesturePickerTarget.GridCell,
                    GesturePickerTarget.DoubleTapCenter,
                    GesturePickerTarget.TwoFingerTap,
                    GesturePickerTarget.TwoFingerDoubleTap,
                    -> {
                        val current =
                            when (target) {
                                is GesturePickerTarget.GridCell -> config.tapGrid[target.cell]
                                GesturePickerTarget.DoubleTapCenter -> config.doubleTapCenter
                                GesturePickerTarget.TwoFingerTap -> config.twoFingerTap
                                GesturePickerTarget.TwoFingerDoubleTap -> config.twoFingerDoubleTap
                            }
                        for (category in ReaderActionCategory.entries) {
                            val items =
                                ReaderAction.entries.filter {
                                    it.category == category && it != ReaderAction.TOGGLE_FOCUS_MODE
                                }
                            Text(
                                text = category.localizedLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.inkMuted,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                            for (action in items) {
                                PickerOptionRow(action.localizedLabel(), action == current, chrome) { onSelectAction(action) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_close), color = chrome.ink) }
        },
    )
}

@Composable
private fun GestureBindingRow(
    title: String,
    value: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietCardRowHighlight(
                    chrome = chrome,
                    onClick = onClick,
                ).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = chrome.ink)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.bodySmall, color = chrome.accent)
            Icon(
                imageVector = Lucide.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = chrome.inkMuted,
            )
        }
    }
}

@Composable
private fun PickerOptionRow(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (selected) chrome.accentSoft else Color.Transparent)
                .quietPressHighlight(chrome = chrome, onClick = onClick, cornerRadius = 10.dp)
                .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) chrome.accent else chrome.ink,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
        if (selected) {
            Icon(Lucide.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = chrome.accent)
        }
    }
}
