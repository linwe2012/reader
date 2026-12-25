package com.linleon.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.localizedShortLabel
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.GestureResolver
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderActionCategory
import com.linleon.reader.model.ReaderGestureConfig
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TapGridCell
import com.linleon.reader.model.TapZonePreset
import com.linleon.reader.model.VolumeKeyAction
import kotlin.math.abs
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Interactive visual editor for Reader tap zones (3x3 grid with draggable split boundaries),
 * presets, edge vertical drags, multi-touch gestures, and hardware volume button bindings.
 */
@Composable
fun GestureStudioScreen(
    settings: ReaderSettings,
    onBack: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    var editingVertical by remember { mutableStateOf(settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL) }
    val config =
        if (editingVertical) {
            (settings.verticalGestureConfig ?: settings.gestureConfig).sanitized()
        } else {
            settings.gestureConfig.sanitized()
        }
    var activePicker by remember { mutableStateOf<GesturePickerTarget?>(null) }

    fun updateConfig(transform: (ReaderGestureConfig) -> ReaderGestureConfig) {
        onUpdateSettings { current ->
            if (editingVertical) {
                val base = (current.verticalGestureConfig ?: current.gestureConfig).sanitized()
                val next = transform(base).sanitized()
                current.copy(
                    verticalGestureConfig = next,
                    volumeKeyNavigation = next.volumeKeyAction != VolumeKeyAction.SYSTEM_VOLUME,
                )
            } else {
                val next = transform(current.gestureConfig.sanitized()).sanitized()
                current.copy(
                    gestureConfig = next,
                    volumeKeyNavigation = next.volumeKeyAction != VolumeKeyAction.SYSTEM_VOLUME,
                )
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = chrome.bg,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_gestures),
                onTitleClick = onBack,
                navigationIcon = {
                    ReaderBackButton(onClick = onBack) {
                        Icon(
                            Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.action_back),
                            tint = chrome.ink,
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { updateConfig { ReaderGestureConfig() } }) {
                        Text(stringResource(UiR.string.action_reset), color = chrome.accent)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            QuietSegmentedControl(
                items = listOf(stringResource(UiR.string.gesture_mode_horizontal), stringResource(UiR.string.gesture_mode_vertical)),
                selectedIndex = if (editingVertical) 1 else 0,
                onSelect = { idx -> editingVertical = idx == 1 },
                chrome = chrome,
            )
            if (editingVertical && settings.verticalGestureConfig == null) {
                Text(
                    text = stringResource(UiR.string.gesture_vertical_inherit_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            PresetRow(
                selectedPreset = config.preset,
                chrome = chrome,
                onSelect = { preset -> updateConfig { ReaderGestureConfig.forPreset(preset, it) } },
            )

            GesturePreviewCard(
                config = config,
                chrome = chrome,
                onTapCell = { cell -> activePicker = GesturePickerTarget.GridCell(cell) },
                onSplitsChanged = { l, r, t, b -> updateConfig { it.withSplits(l, r, t, b) } },
            )

            if (!GestureResolver.hasMenuEscapeAction(config)) {
                NoMenuEscapeReminder(
                    chrome = chrome,
                    onRestoreCenterMenu = {
                        updateConfig { it.withCellAction(TapGridCell.MIDDLE_CENTER, ReaderAction.TOGGLE_MENU) }
                    },
                )
            }

            EdgeDragCard(
                config = config,
                chrome = chrome,
                onPickLeft = { activePicker = GesturePickerTarget.LeftEdge },
                onPickRight = { activePicker = GesturePickerTarget.RightEdge },
                onWidthChange = { widthDp -> updateConfig { it.copy(edgeStripWidthDp = widthDp) } },
                onTopGuardChange = { guardDp -> updateConfig { it.copy(topEdgeGuardDp = guardDp) } },
            )

            MultiTouchCard(
                config = config,
                chrome = chrome,
                onPickDoubleTap = { activePicker = GesturePickerTarget.DoubleTapCenter },
                onPickTwoFinger = { activePicker = GesturePickerTarget.TwoFingerTap },
                onPickTwoFingerDouble = { activePicker = GesturePickerTarget.TwoFingerDoubleTap },
            )

            VolumeAndOptionsCard(
                config = config,
                chrome = chrome,
                onPickVolume = { activePicker = GesturePickerTarget.VolumeKey },
                onToggleInvertVolume = { enabled -> updateConfig { it.copy(invertVolumeKeys = enabled) } },
                onToggleMirrorRtl = { enabled -> updateConfig { it.copy(mirrorInRtl = enabled) } },
            )

            Spacer(Modifier.height(16.dp))
        }
    }

    activePicker?.let { target ->
        GesturePickerDialog(
            target = target,
            config = config,
            chrome = chrome,
            onDismiss = { activePicker = null },
            onSelectAction = { action ->
                when (target) {
                    is GesturePickerTarget.GridCell -> updateConfig { it.withCellAction(target.cell, action) }
                    GesturePickerTarget.DoubleTapCenter -> updateConfig { it.copy(doubleTapCenter = action) }
                    GesturePickerTarget.TwoFingerTap -> updateConfig { it.copy(twoFingerTap = action) }
                    GesturePickerTarget.TwoFingerDoubleTap -> updateConfig { it.copy(twoFingerDoubleTap = action) }
                    else -> Unit
                }
                activePicker = null
            },
            onSelectEdge = { edge ->
                when (target) {
                    GesturePickerTarget.LeftEdge -> updateConfig { it.copy(leftEdgeDrag = edge) }
                    GesturePickerTarget.RightEdge -> updateConfig { it.copy(rightEdgeDrag = edge) }
                    else -> Unit
                }
                activePicker = null
            },
            onSelectVolume = { vol ->
                updateConfig { it.copy(volumeKeyAction = vol) }
                activePicker = null
            },
        )
    }
}

@Composable
private fun PresetRow(
    selectedPreset: TapZonePreset,
    chrome: QuietChromeTokens,
    onSelect: (TapZonePreset) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (preset in TapZonePreset.entries) {
            if (preset == TapZonePreset.CUSTOM && selectedPreset != TapZonePreset.CUSTOM) continue
            val selected = preset == selectedPreset
            val bg = if (selected) chrome.accentSoft else chrome.card
            val border = if (selected) chrome.accent else chrome.borderSubtle
            val fg = if (selected) chrome.accent else chrome.ink
            Box(
                modifier =
                    Modifier
                        .clip(CircleShape)
                        .background(bg)
                        .border(1.dp, border, CircleShape)
                        .clickable(enabled = preset != TapZonePreset.CUSTOM) { onSelect(preset) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    text = preset.localizedLabel(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun GesturePreviewCard(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onTapCell: (TapGridCell) -> Unit,
    onSplitsChanged: (Float, Float, Float, Float) -> Unit,
) {
    val (cL, cM, cR) = GestureResolver.columnPercentages(config)
    val (rT, rM, rB) = GestureResolver.rowPercentages(config)
    val latestCfg by rememberUpdatedState(config)
    val latestOnSplits by rememberUpdatedState(onSplitsChanged)

    QuietGroupCard(chrome = chrome) {
        Text(
            text = stringResource(UiR.string.reader_gestures_hint),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(
                modifier =
                    Modifier
                        .fillMaxWidth(PREVIEW_WIDTH_FRACTION)
                        .aspectRatio(PREVIEW_ASPECT_RATIO)
                        .clip(RoundedCornerShape(18.dp))
                        .background(chrome.surface)
                        .border(1.dp, chrome.border, RoundedCornerShape(18.dp)),
            ) {
                val density = LocalDensity.current
                val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val cols = listOf(config.leftSplit, config.rightSplit - config.leftSplit, 1f - config.rightSplit)
                val rows = listOf(config.topSplit, config.bottomSplit - config.topSplit, 1f - config.bottomSplit)

                Column(modifier = Modifier.fillMaxSize()) {
                    for (r in 0 until GRID_DIM) {
                        Row(modifier = Modifier.fillMaxWidth().weight(rows[r].coerceAtLeast(MIN_WEIGHT))) {
                            for (c in 0 until GRID_DIM) {
                                val cell = TapGridCell.entries[r * GRID_DIM + c]
                                val action = config.tapGrid[cell] ?: ReaderAction.NONE
                                ZoneCellBox(
                                    action = action,
                                    chrome = chrome,
                                    onClick = { onTapCell(cell) },
                                    modifier = Modifier.fillMaxHeight().weight(cols[c].coerceAtLeast(MIN_WEIGHT)),
                                )
                            }
                        }
                    }
                }

                VerticalSplitHandle(config.leftSplit, widthPx, chrome) { dx ->
                    val next = snapSplit(latestCfg.leftSplit + dx / widthPx)
                    latestOnSplits(next, latestCfg.rightSplit, latestCfg.topSplit, latestCfg.bottomSplit)
                }
                VerticalSplitHandle(config.rightSplit, widthPx, chrome) { dx ->
                    val next = snapSplit(latestCfg.rightSplit + dx / widthPx)
                    latestOnSplits(latestCfg.leftSplit, next, latestCfg.topSplit, latestCfg.bottomSplit)
                }
                HorizontalSplitHandle(config.topSplit, heightPx, chrome) { dy ->
                    val next = snapSplit(latestCfg.topSplit + dy / heightPx)
                    latestOnSplits(latestCfg.leftSplit, latestCfg.rightSplit, next, latestCfg.bottomSplit)
                }
                HorizontalSplitHandle(config.bottomSplit, heightPx, chrome) { dy ->
                    val next = snapSplit(latestCfg.bottomSplit + dy / heightPx)
                    latestOnSplits(latestCfg.leftSplit, latestCfg.rightSplit, latestCfg.topSplit, next)
                }

                if (config.leftEdgeDrag != EdgeDragAction.NONE) {
                    EdgeStripIndicator(config.leftEdgeDrag.localizedShortLabel(), chrome, Modifier.align(Alignment.CenterStart))
                }
                if (config.rightEdgeDrag != EdgeDragAction.NONE) {
                    EdgeStripIndicator(config.rightEdgeDrag.localizedShortLabel(), chrome, Modifier.align(Alignment.CenterEnd))
                }
                if (config.topEdgeGuardDp > 0) {
                    TopEdgeGuardIndicator(
                        guardDp = config.topEdgeGuardDp,
                        chrome = chrome,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
        Text(
            text = stringResource(UiR.string.gesture_grid_ratios, cL, cM, cR, rT, rM, rB),
            style = MaterialTheme.typography.labelSmall,
            color = chrome.inkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ZoneCellBox(
    action: ReaderAction,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint =
        when (action.category) {
            ReaderActionCategory.CONTROLS -> chrome.accentSoft.copy(alpha = MENU_ZONE_ALPHA)
            ReaderActionCategory.AUDIO_AND_MODE -> chrome.accentSoft.copy(alpha = SHORTCUT_ZONE_ALPHA)
            ReaderActionCategory.NAVIGATION -> Color.Transparent
            ReaderActionCategory.NONE -> chrome.bg.copy(alpha = DISABLED_ZONE_ALPHA)
        }
    val textColor = if (action == ReaderAction.NONE) chrome.inkMuted else chrome.ink
    Box(
        modifier =
            modifier
                .border(0.5.dp, chrome.borderSubtle)
                .background(tint)
                .clickable(onClick = onClick)
                .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = action.localizedShortLabel(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (action == ReaderAction.TOGGLE_MENU) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VerticalSplitHandle(
    fraction: Float,
    widthPx: Float,
    chrome: QuietChromeTokens,
    onDragDelta: (Float) -> Unit,
) {
    val handleWidthPx = with(LocalDensity.current) { HANDLE_TOUCH_DP.dp.toPx() }
    val offsetX = (fraction * widthPx - handleWidthPx / 2f).roundToInt()
    Box(
        modifier =
            Modifier
                .offset { IntOffset(offsetX, 0) }
                .width(HANDLE_TOUCH_DP.dp)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDragDelta(dragAmount.x)
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(chrome.accent.copy(alpha = HANDLE_LINE_ALPHA)),
        )
        Box(
            Modifier
                .width(6.dp)
                .height(22.dp)
                .clip(CircleShape)
                .background(chrome.accent),
        )
    }
}

@Composable
private fun HorizontalSplitHandle(
    fraction: Float,
    heightPx: Float,
    chrome: QuietChromeTokens,
    onDragDelta: (Float) -> Unit,
) {
    val handleHeightPx = with(LocalDensity.current) { HANDLE_TOUCH_DP.dp.toPx() }
    val offsetY = (fraction * heightPx - handleHeightPx / 2f).roundToInt()
    Box(
        modifier =
            Modifier
                .offset { IntOffset(0, offsetY) }
                .height(HANDLE_TOUCH_DP.dp)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDragDelta(dragAmount.y)
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(2.dp)
                .fillMaxWidth()
                .background(chrome.accent.copy(alpha = HANDLE_LINE_ALPHA)),
        )
        Box(
            Modifier
                .height(6.dp)
                .width(22.dp)
                .clip(CircleShape)
                .background(chrome.accent),
        )
    }
}

@Composable
private fun EdgeStripIndicator(
    label: String,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .width(12.dp)
                .fillMaxHeight()
                .background(chrome.accent.copy(alpha = EDGE_STRIP_ALPHA)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.take(1),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = chrome.accent,
        )
    }
}

@Composable
private fun TopEdgeGuardIndicator(
    guardDp: Int,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val visualHeight = (guardDp * 0.45f).coerceIn(10f, 32f).dp
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(visualHeight)
                .background(chrome.accent.copy(alpha = TOP_GUARD_ALPHA)),
    ) {
        Text(
            text = stringResource(UiR.string.gesture_status_bar_guard, guardDp),
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            color = chrome.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center),
        )
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(chrome.accent.copy(alpha = HANDLE_LINE_ALPHA)),
        )
    }
}

private fun snapSplit(raw: Float): Float = SNAP_STOPS.firstOrNull { abs(it - raw) < SNAP_THRESHOLD } ?: raw

private val SNAP_STOPS = listOf(0.20f, 0.25f, 0.30f, 0.33f, 0.50f, 0.67f, 0.70f, 0.75f, 0.80f)

private const val GRID_DIM = 3
private const val MIN_WEIGHT = 0.05f
private const val PREVIEW_WIDTH_FRACTION = 0.68f
private const val PREVIEW_ASPECT_RATIO = 0.62f
private const val HANDLE_TOUCH_DP = 28
private const val HANDLE_LINE_ALPHA = 0.55f
private const val MENU_ZONE_ALPHA = 0.85f
private const val SHORTCUT_ZONE_ALPHA = 0.45f
private const val DISABLED_ZONE_ALPHA = 0.40f
private const val EDGE_STRIP_ALPHA = 0.22f
private const val TOP_GUARD_ALPHA = 0.16f
private const val SNAP_THRESHOLD = 0.018f
