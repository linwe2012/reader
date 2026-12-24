package com.linleon.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderActionCategory
import com.linleon.reader.model.ReaderGestureConfig
import com.linleon.reader.model.TapGridCell
import com.linleon.reader.model.VolumeKeyAction
import kotlin.math.roundToInt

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
                text = "Keep at least one zone set to Menu so controls stay reachable.",
                style = MaterialTheme.typography.bodySmall,
                color = chrome.ink,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            TextButton(onClick = onRestoreCenterMenu) {
                Text("Fix", color = chrome.accent)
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
        Text("Edge drags", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        GestureBindingRow("Left edge swipe", config.leftEdgeDrag.label, chrome, onPickLeft)
        QuietHairlineDivider(chrome)
        GestureBindingRow("Right edge swipe", config.rightEdgeDrag.label, chrome, onPickRight)
        QuietHairlineDivider(chrome)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Edge strip width", style = MaterialTheme.typography.bodyMedium, color = chrome.ink)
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
            Text("Top edge OS guard", style = MaterialTheme.typography.bodyMedium, color = chrome.ink)
            Text("${config.topEdgeGuardDp} dp", style = MaterialTheme.typography.bodySmall, color = chrome.inkMuted)
        }
        Text(
            text = "Keeps a thin top strip untouchable so pulling down opens the system status bar.",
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
        Text("Taps & multi-touch", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        GestureBindingRow("Double-tap center", config.doubleTapCenter.label, chrome, onPickDoubleTap)
        if (config.doubleTapCenter != ReaderAction.NONE) {
            Text(
                text = "Adds a short delay before single center taps trigger.",
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        QuietHairlineDivider(chrome)
        GestureBindingRow("Two-finger tap", config.twoFingerTap.label, chrome, onPickTwoFinger)
        QuietHairlineDivider(chrome)
        GestureBindingRow("Two-finger double-tap", config.twoFingerDoubleTap.label, chrome, onPickTwoFingerDouble)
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
        Text("Hardware & options", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        GestureBindingRow("Volume keys", config.volumeKeyAction.label, chrome, onPickVolume)
        if (config.volumeKeyAction != VolumeKeyAction.SYSTEM_VOLUME) {
            QuietHairlineDivider(chrome)
            QuietSwitchRow(
                title = "Invert Up / Down",
                subtitle = "Swap the direction of the volume buttons",
                checked = config.invertVolumeKeys,
                onCheckedChange = onToggleInvertVolume,
                chrome = chrome,
            )
        }
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = "Mirror zones in RTL books",
            subtitle = "Flip left and right tap zones for right-to-left reading",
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
                "Zone: " +
                    target.cell.name
                        .replace('_', ' ')
                        .lowercase()
                        .replaceFirstChar { it.uppercase() }
            GesturePickerTarget.DoubleTapCenter -> "Double-tap center"
            GesturePickerTarget.TwoFingerTap -> "Two-finger tap"
            GesturePickerTarget.TwoFingerDoubleTap -> "Two-finger double-tap"
            GesturePickerTarget.LeftEdge -> "Left edge swipe"
            GesturePickerTarget.RightEdge -> "Right edge swipe"
            GesturePickerTarget.VolumeKey -> "Volume keys"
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
                            PickerOptionRow(edge.label, edge == current, chrome) { onSelectEdge(edge) }
                        }
                    }
                    GesturePickerTarget.VolumeKey -> {
                        for (vol in VolumeKeyAction.entries) {
                            PickerOptionRow(vol.label, vol == config.volumeKeyAction, chrome) { onSelectVolume(vol) }
                        }
                    }
                    else -> {
                        val current =
                            when (target) {
                                is GesturePickerTarget.GridCell -> config.tapGrid[target.cell]
                                GesturePickerTarget.DoubleTapCenter -> config.doubleTapCenter
                                GesturePickerTarget.TwoFingerTap -> config.twoFingerTap
                                GesturePickerTarget.TwoFingerDoubleTap -> config.twoFingerDoubleTap
                                else -> null
                            }
                        for (category in ReaderActionCategory.entries) {
                            val items = ReaderAction.entries.filter { it.category == category }
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.inkMuted,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                            for (action in items) {
                                PickerOptionRow(action.label, action == current, chrome) { onSelectAction(action) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = chrome.ink) }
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
                .clickable(onClick = onClick)
                .padding(vertical = 8.dp),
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
                .clickable(onClick = onClick)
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
