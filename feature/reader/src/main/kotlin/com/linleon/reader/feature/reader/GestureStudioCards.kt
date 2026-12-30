package com.linleon.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronsLeft
import com.composables.icons.lucide.ChevronsRight
import com.composables.icons.lucide.Hand
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.MousePointerClick
import com.composables.icons.lucide.PanelTopBottomDashed
import com.composables.icons.lucide.Pointer
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Type
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.ZoomIn
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.ImageOpenGesture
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
    onSelectLeft: (EdgeDragAction) -> Unit,
    onSelectRight: (EdgeDragAction) -> Unit,
    onWidthChange: (Int) -> Unit,
    onTopGuardChange: (Int) -> Unit,
) {
    QuietGroupCard(chrome = chrome) {
        Text(stringResource(UiR.string.gesture_section_edge_drags), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        GestureDropdownRow(
            title = stringResource(UiR.string.gesture_left_edge_swipe),
            selected = config.leftEdgeDrag,
            options = EdgeDragAction.entries.toList(),
            labelOf = { it.localizedLabel() },
            iconOf = { it.pickerIcon() },
            chrome = chrome,
            onSelect = onSelectLeft,
        )
        QuietHairlineDivider(chrome)
        GestureDropdownRow(
            title = stringResource(UiR.string.gesture_right_edge_swipe),
            selected = config.rightEdgeDrag,
            options = EdgeDragAction.entries.toList(),
            labelOf = { it.localizedLabel() },
            iconOf = { it.pickerIcon() },
            chrome = chrome,
            onSelect = onSelectRight,
        )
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
            title = stringResource(UiR.string.gesture_double_tap_center),
            value = config.doubleTapCenter.localizedLabel(),
            icon = config.doubleTapCenter.pickerIconOrNull(),
            chrome = chrome,
            onClick = onPickDoubleTap,
        )
        if (config.doubleTapCenter != ReaderAction.NONE) {
            Text(
                text = stringResource(UiR.string.gesture_double_tap_delay),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        QuietHairlineDivider(chrome)
        GestureBindingRow(
            title = stringResource(UiR.string.gesture_two_finger_tap),
            value = config.twoFingerTap.localizedLabel(),
            icon = config.twoFingerTap.pickerIconOrNull(),
            chrome = chrome,
            onClick = onPickTwoFinger,
        )
        QuietHairlineDivider(chrome)
        GestureBindingRow(
            title = stringResource(UiR.string.gesture_two_finger_double_tap),
            value = config.twoFingerDoubleTap.localizedLabel(),
            icon = config.twoFingerDoubleTap.pickerIconOrNull(),
            chrome = chrome,
            onClick = onPickTwoFingerDouble,
        )
    }
}

@Composable
internal fun ImageOpenGesturesCard(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onToggleGesture: (ImageOpenGesture) -> Unit,
) {
    QuietGroupCard(chrome = chrome) {
        Text(
            text = stringResource(UiR.string.gesture_section_image_open),
            style = MaterialTheme.typography.titleSmall,
            color = chrome.ink,
        )
        Text(
            text = stringResource(UiR.string.gesture_image_open_sub),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        PickerTileGrid(
            items = ImageOpenGesture.entries.toList(),
            chrome = chrome,
            isSelected = { it in config.imageOpenGestures },
            labelOf = { it.localizedLabel() },
            iconOf = { it.pickerIcon() },
            onSelect = onToggleGesture,
        )
    }
}

@Composable
internal fun VolumeAndOptionsCard(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onSelectVolume: (VolumeKeyAction) -> Unit,
    onToggleInvertVolume: (Boolean) -> Unit,
    onToggleMirrorRtl: (Boolean) -> Unit,
) {
    QuietGroupCard(chrome = chrome) {
        Text(stringResource(UiR.string.gesture_section_hardware), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        GestureDropdownRow(
            title = stringResource(UiR.string.gesture_volume_keys),
            selected = config.volumeKeyAction,
            options = VolumeKeyAction.entries.toList(),
            labelOf = { it.localizedLabel() },
            iconOf = { it.pickerIcon() },
            chrome = chrome,
            onSelect = onSelectVolume,
        )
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
        }

    val current = currentReaderAction(target, config)
    val currentLabel = current.localizedLabel()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            shape = RoundedCornerShape(16.dp),
            color = chrome.surface,
            contentColor = chrome.ink,
            border = BorderStroke(1.dp, chrome.borderSubtle),
            tonalElevation = 0.dp,
            shadowElevation = 16.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 14.dp, top = 16.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(UiR.string.gesture_picker_current),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                            )
                            Text(
                                text = currentLabel,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = chrome.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    OffHeaderPill(
                        label = ReaderAction.NONE.localizedLabel(),
                        selected = current == ReaderAction.NONE,
                        chrome = chrome,
                        onClick = { onSelectAction(ReaderAction.NONE) },
                    )
                }

                QuietHairlineDivider(chrome)

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 520.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    for (category in ReaderActionCategory.entries) {
                        if (category == ReaderActionCategory.NONE) continue
                        val items =
                            ReaderAction.entries.filter {
                                it.category == category && it != ReaderAction.TOGGLE_FOCUS_MODE
                            }
                        if (items.isEmpty()) continue
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = category.localizedLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.inkMuted,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            PickerTileGrid(
                                items = items,
                                chrome = chrome,
                                isSelected = { it == current },
                                labelOf = { it.localizedLabel() },
                                iconOf = { it.pickerIcon() },
                                onSelect = onSelectAction,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun currentReaderAction(
    target: GesturePickerTarget,
    config: ReaderGestureConfig,
): ReaderAction =
    when (target) {
        is GesturePickerTarget.GridCell -> config.tapGrid[target.cell] ?: ReaderAction.NONE
        GesturePickerTarget.DoubleTapCenter -> config.doubleTapCenter
        GesturePickerTarget.TwoFingerTap -> config.twoFingerTap
        GesturePickerTarget.TwoFingerDoubleTap -> config.twoFingerDoubleTap
    }

@Composable
private fun OffHeaderPill(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val bg = if (selected) chrome.accentSoft else chrome.card
    val border = if (selected) chrome.accent else chrome.borderSubtle
    val fg = if (selected) chrome.accent else chrome.inkMuted
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .border(1.dp, border, RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Lucide.Ban,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = if (selected) chrome.ink else chrome.inkMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun <T> PickerTileGrid(
    items: List<T>,
    chrome: QuietChromeTokens,
    isSelected: (T) -> Boolean,
    labelOf: @Composable (T) -> String,
    iconOf: (T) -> ImageVector,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val rows = items.chunked(2)
        for (row in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (item in row) {
                    PickerActionTile(
                        label = labelOf(item),
                        icon = iconOf(item),
                        selected = isSelected(item),
                        chrome = chrome,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerActionTile(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (selected) chrome.accentSoft else chrome.card
    val borderColor = if (selected) chrome.accent else chrome.borderSubtle
    val borderWidth = if (selected) 1.5.dp else 1.dp
    val iconTint = if (selected) chrome.accent else chrome.inkMuted

    Box(
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(bg)
                .border(borderWidth, borderColor, RoundedCornerShape(13.dp))
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = chrome.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = if (selected) 14.dp else 0.dp),
            )
        }
        if (selected) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(chrome.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.Check,
                    contentDescription = null,
                    tint = chrome.bg,
                    modifier = Modifier.size(10.dp),
                )
            }
        }
    }
}

@Composable
private fun <T> GestureDropdownRow(
    title: String,
    selected: T,
    options: List<T>,
    labelOf: @Composable (T) -> String,
    iconOf: (T) -> ImageVector?,
    chrome: QuietChromeTokens,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedIcon = iconOf(selected)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietCardRowHighlight(
                    chrome = chrome,
                    onClick = { expanded = true },
                ).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = chrome.ink)
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (selectedIcon != null) {
                    Icon(
                        imageVector = selectedIcon,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = chrome.accent,
                    )
                }
                Text(labelOf(selected), style = MaterialTheme.typography.bodySmall, color = chrome.accent)
                Icon(
                    imageVector = Lucide.ChevronDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = chrome.inkMuted,
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                shape = RoundedCornerShape(14.dp),
                containerColor = chrome.surface,
                border = BorderStroke(1.dp, chrome.borderSubtle),
            ) {
                for (option in options) {
                    val isSelected = option == selected
                    val optionIcon = iconOf(option)
                    DropdownMenuItem(
                        leadingIcon =
                            if (optionIcon != null) {
                                {
                                    Icon(
                                        imageVector = optionIcon,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = if (isSelected) chrome.accent else chrome.inkMuted,
                                    )
                                }
                            } else {
                                null
                            },
                        text = {
                            Text(
                                text = labelOf(option),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) chrome.accent else chrome.ink,
                            )
                        },
                        trailingIcon =
                            if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Lucide.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = chrome.accent,
                                    )
                                }
                            } else {
                                null
                            },
                        onClick = {
                            expanded = false
                            onSelect(option)
                        },
                    )
                }
            }
        }
    }
}

private fun ReaderAction.pickerIcon(): ImageVector =
    when (this) {
        ReaderAction.NONE -> Lucide.Ban
        ReaderAction.PREVIOUS_PAGE -> Lucide.ChevronLeft
        ReaderAction.NEXT_PAGE -> Lucide.ChevronRight
        ReaderAction.PREVIOUS_CHAPTER -> Lucide.ChevronsLeft
        ReaderAction.NEXT_CHAPTER -> Lucide.ChevronsRight
        ReaderAction.TOGGLE_MENU -> Lucide.PanelTopBottomDashed
        ReaderAction.OPEN_CHAPTERS -> Lucide.List
        ReaderAction.OPEN_STYLE -> Lucide.Type
        ReaderAction.OPEN_SEARCH -> Lucide.Search
        ReaderAction.TOGGLE_BOOKMARK -> Lucide.Bookmark
        ReaderAction.OPEN_VOICE -> Lucide.Volume2
        ReaderAction.TOGGLE_FOCUS_MODE -> Lucide.Maximize2
        ReaderAction.TOGGLE_FULLSCREEN -> Lucide.Maximize2
    }

private fun ReaderAction.pickerIconOrNull(): ImageVector? = if (this == ReaderAction.NONE) null else pickerIcon()

internal fun EdgeDragAction.pickerIcon(): ImageVector? =
    when (this) {
        EdgeDragAction.NONE -> null
        EdgeDragAction.BRIGHTNESS -> Lucide.Sun
        EdgeDragAction.EXTRA_DIM -> Lucide.Moon
        EdgeDragAction.FONT_SIZE -> Lucide.Type
    }

private fun VolumeKeyAction.pickerIcon(): ImageVector =
    when (this) {
        VolumeKeyAction.SYSTEM_VOLUME -> Lucide.Volume2
        VolumeKeyAction.PAGE_TURN -> Lucide.BookOpen
        VolumeKeyAction.CHAPTER_JUMP -> Lucide.ChevronsRight
        VolumeKeyAction.BRIGHTNESS -> Lucide.Sun
    }

private fun ImageOpenGesture.pickerIcon(): ImageVector =
    when (this) {
        ImageOpenGesture.SINGLE_TAP -> Lucide.Pointer
        ImageOpenGesture.DOUBLE_TAP -> Lucide.MousePointerClick
        ImageOpenGesture.LONG_PRESS -> Lucide.Hand
        ImageOpenGesture.PINCH_ZOOM -> Lucide.ZoomIn
    }

@Composable
private fun GestureBindingRow(
    title: String,
    value: String,
    icon: ImageVector?,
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = chrome.accent,
                )
            }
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
