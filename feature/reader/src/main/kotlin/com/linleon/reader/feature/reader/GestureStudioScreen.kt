package com.linleon.reader.feature.reader

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QuietGlassLensBackdropState
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.captureQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.quietLiquidGlassActiveLens
import com.linleon.reader.core.ui.components.rememberQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.spec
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
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/** True when the effective gesture configuration for the given mode already matches defaults. */
internal fun ReaderSettings.hasDefaultGestureConfig(isVertical: Boolean): Boolean {
    val active =
        if (isVertical) {
            (verticalGestureConfig ?: gestureConfig).sanitized()
        } else {
            gestureConfig.sanitized()
        }
    return active == ReaderGestureConfig()
}

/** Resets either horizontal or vertical gesture configuration back to defaults. */
internal fun ReaderSettings.withResetGestureDefaults(isVertical: Boolean): ReaderSettings {
    val reset = ReaderGestureConfig()
    return if (isVertical) {
        copy(
            verticalGestureConfig = reset,
            volumeKeyNavigation = reset.volumeKeyAction != VolumeKeyAction.SYSTEM_VOLUME,
        )
    } else {
        copy(
            gestureConfig = reset,
            volumeKeyNavigation = reset.volumeKeyAction != VolumeKeyAction.SYSTEM_VOLUME,
        )
    }
}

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
    val pagerState =
        rememberPagerState(
            initialPage = if (settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL) 1 else 0,
            pageCount = { 2 },
        )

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
                    if (!settings.hasDefaultGestureConfig(pagerState.currentPage == 1)) {
                        TextButton(
                            onClick = {
                                onUpdateSettings { it.withResetGestureDefaults(pagerState.currentPage == 1) }
                            },
                        ) {
                            Text(stringResource(UiR.string.action_reset), color = chrome.accent)
                        }
                    }
                },
            )
        },
    ) { padding ->
        GestureStudioContent(
            settings = settings,
            chrome = chrome,
            onUpdateSettings = onUpdateSettings,
            pagerState = pagerState,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}

/**
 * Shared Gesture Studio body used by both Settings -> Reading -> Gestures ([GestureStudioScreen])
 * and the Gestures tab inside [CustomizeReaderControlsDialog].
 */
@Composable
internal fun GestureStudioContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
    pagerState: PagerState =
        rememberPagerState(
            initialPage = if (settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL) 1 else 0,
            pageCount = { 2 },
        ),
    horizontalPadding: Dp = 16.dp,
) {
    val scope = rememberCoroutineScope()
    val editingVertical = pagerState.currentPage == 1
    val config =
        if (editingVertical) {
            (settings.verticalGestureConfig ?: settings.gestureConfig).sanitized()
        } else {
            settings.gestureConfig.sanitized()
        }
    var activePicker by remember { mutableStateOf<GesturePickerTarget?>(null) }
    var isDraggingSplit by remember { mutableStateOf(false) }

    fun updateConfigFor(
        isVertical: Boolean,
        transform: (ReaderGestureConfig) -> ReaderGestureConfig,
    ) {
        onUpdateSettings { current ->
            if (isVertical) {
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

    fun updateConfig(transform: (ReaderGestureConfig) -> ReaderGestureConfig) {
        updateConfigFor(editingVertical, transform)
    }

    Column(modifier = modifier) {
        QuietUnderlineTabs(
            labels = listOf(stringResource(UiR.string.gesture_mode_horizontal), stringResource(UiR.string.gesture_mode_vertical)),
            selectedIndex = pagerState.currentPage,
            onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
            chrome = chrome,
            modifier = Modifier.padding(start = horizontalPadding, top = 8.dp, end = horizontalPadding),
        )
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isDraggingSplit,
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.Top,
            ) { page ->
                val pageVertical = page == 1
                val pageConfig =
                    if (pageVertical) {
                        (settings.verticalGestureConfig ?: settings.gestureConfig).sanitized()
                    } else {
                        settings.gestureConfig.sanitized()
                    }
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState(), enabled = !isDraggingSplit)
                            .padding(horizontal = horizontalPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (pageVertical && settings.verticalGestureConfig == null) {
                        Text(
                            text = stringResource(UiR.string.gesture_vertical_inherit_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                    PresetRow(
                        selectedPreset = pageConfig.preset,
                        chrome = chrome,
                        onSelect = { preset -> updateConfigFor(pageVertical) { ReaderGestureConfig.forPreset(preset, it) } },
                    )

                    GesturePreviewCard(
                        config = pageConfig,
                        chrome = chrome,
                        onTapCell = { cell -> activePicker = GesturePickerTarget.GridCell(cell) },
                        onDraggingChange = { isDraggingSplit = it },
                        onSplitsChanged = { l, r, t, b -> updateConfigFor(pageVertical) { it.withSplits(l, r, t, b) } },
                    )

                    if (!GestureResolver.hasMenuEscapeAction(pageConfig)) {
                        NoMenuEscapeReminder(
                            chrome = chrome,
                            onRestoreCenterMenu = {
                                updateConfigFor(pageVertical) {
                                    it.withCellAction(TapGridCell.MIDDLE_CENTER, ReaderAction.TOGGLE_MENU)
                                }
                            },
                        )
                    }

                    EdgeDragCard(
                        config = pageConfig,
                        chrome = chrome,
                        onSelectLeft = { edge -> updateConfigFor(pageVertical) { it.copy(leftEdgeDrag = edge) } },
                        onSelectRight = { edge -> updateConfigFor(pageVertical) { it.copy(rightEdgeDrag = edge) } },
                        onWidthChange = { widthDp -> updateConfigFor(pageVertical) { it.copy(edgeStripWidthDp = widthDp) } },
                        onTopGuardChange = { guardDp -> updateConfigFor(pageVertical) { it.copy(topEdgeGuardDp = guardDp) } },
                        onResetEdgeDrags = { updateConfigFor(pageVertical) { it.withResetEdgeDrags() } },
                    )

                    MultiTouchCard(
                        config = pageConfig,
                        chrome = chrome,
                        onPickDoubleTap = { activePicker = GesturePickerTarget.DoubleTapCenter },
                        onPickTwoFinger = { activePicker = GesturePickerTarget.TwoFingerTap },
                        onPickTwoFingerDouble = { activePicker = GesturePickerTarget.TwoFingerDoubleTap },
                    )

                    ImageOpenGesturesCard(
                        config = pageConfig,
                        chrome = chrome,
                        onToggleGesture = { gesture ->
                            updateConfigFor(pageVertical) { current ->
                                val next =
                                    if (gesture in current.imageOpenGestures) {
                                        current.imageOpenGestures - gesture
                                    } else {
                                        current.imageOpenGestures + gesture
                                    }
                                current.copy(imageOpenGestures = next)
                            }
                        },
                    )

                    VolumeAndOptionsCard(
                        config = pageConfig,
                        chrome = chrome,
                        onSelectVolume = { vol -> updateConfigFor(pageVertical) { it.copy(volumeKeyAction = vol) } },
                        onToggleInvertVolume = { enabled -> updateConfigFor(pageVertical) { it.copy(invertVolumeKeys = enabled) } },
                        onToggleMirrorRtl = { enabled -> updateConfigFor(pageVertical) { it.copy(mirrorInRtl = enabled) } },
                    )

                    Spacer(Modifier.height(16.dp))
                }
            }
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        Color.Black.copy(alpha = if (chrome.isDark) 0.14f else 0.06f),
                                        Color.Transparent,
                                    ),
                            ),
                        ),
            )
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
                }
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

private enum class SplitHandle {
    LEFT,
    RIGHT,
    TOP,
    BOTTOM,
}

@Composable
private fun GesturePreviewCard(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onTapCell: (TapGridCell) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    onSplitsChanged: (Float, Float, Float, Float) -> Unit,
) {
    val latestCfg by rememberUpdatedState(config)
    val latestOnSplits by rememberUpdatedState(onSplitsChanged)
    val latestOnTapCell by rememberUpdatedState(onTapCell)
    val latestOnDraggingChange by rememberUpdatedState(onDraggingChange)
    val haptic = LocalHapticFeedback.current
    val useLiquidGlass = LocalQuietGlassLiquid.current
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val useVitroLens = useLiquidGlass && glassPolicy.allowLiveRefraction
    val lensBackdrop = rememberQuietGlassLensBackdrop()

    var activeHandle by remember { mutableStateOf<SplitHandle?>(null) }
    var draftLeft by remember { mutableFloatStateOf(config.leftSplit) }
    var draftRight by remember { mutableFloatStateOf(config.rightSplit) }
    var draftTop by remember { mutableFloatStateOf(config.topSplit) }
    var draftBottom by remember { mutableFloatStateOf(config.bottomSplit) }

    val displayConfig =
        if (activeHandle != null) {
            config
                .copy(
                    leftSplit = draftLeft,
                    rightSplit = draftRight,
                    topSplit = draftTop,
                    bottomSplit = draftBottom,
                ).sanitized()
        } else {
            config
        }
    val (cL, cM, cR) = GestureResolver.columnPercentages(displayConfig)
    val (rT, rM, rB) = GestureResolver.rowPercentages(displayConfig)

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
                val hitRadiusPx = with(density) { HANDLE_HIT_RADIUS_DP.dp.toPx() }
                val cols =
                    listOf(
                        displayConfig.leftSplit,
                        displayConfig.rightSplit - displayConfig.leftSplit,
                        1f - displayConfig.rightSplit,
                    )
                val rows =
                    listOf(
                        displayConfig.topSplit,
                        displayConfig.bottomSplit - displayConfig.topSplit,
                        1f - displayConfig.bottomSplit,
                    )

                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .captureQuietGlassLensBackdrop(
                                state = lensBackdrop,
                                enabled = useVitroLens,
                            ).background(chrome.surface),
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        for (r in 0 until GRID_DIM) {
                            Row(modifier = Modifier.fillMaxWidth().weight(rows[r].coerceAtLeast(MIN_WEIGHT))) {
                                for (c in 0 until GRID_DIM) {
                                    val cell = TapGridCell.entries[r * GRID_DIM + c]
                                    val action = displayConfig.tapGrid[cell] ?: ReaderAction.NONE
                                    ZoneCellBox(
                                        action = action,
                                        chrome = chrome,
                                        modifier = Modifier.fillMaxHeight().weight(cols[c].coerceAtLeast(MIN_WEIGHT)),
                                    )
                                }
                            }
                        }
                    }

                    displayConfig.leftEdgeDrag.pickerIcon()?.let { icon ->
                        EdgeStripIndicator(
                            icon = icon,
                            contentDescription = displayConfig.leftEdgeDrag.localizedShortLabel(),
                            stripWidthDp = displayConfig.edgeStripWidthDp,
                            chrome = chrome,
                            modifier = Modifier.align(Alignment.CenterStart),
                        )
                    }
                    displayConfig.rightEdgeDrag.pickerIcon()?.let { icon ->
                        EdgeStripIndicator(
                            icon = icon,
                            contentDescription = displayConfig.rightEdgeDrag.localizedShortLabel(),
                            stripWidthDp = displayConfig.edgeStripWidthDp,
                            chrome = chrome,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                    if (displayConfig.topEdgeGuardDp > 0) {
                        TopEdgeGuardIndicator(
                            guardDp = displayConfig.topEdgeGuardDp,
                            chrome = chrome,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
                }

                // Single gesture layer over the preview: grabs the nearest handle with a generous hit zone,
                // accumulates raw unsnapped position so snap stops never feel sticky, commits once on release,
                // and falls back to tapping a cell when the user lifts without dragging.
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .pointerInput(widthPx, heightPx, hitRadiusPx) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val cfg = latestCfg
                                    val dLeft = abs(down.position.x - cfg.leftSplit * widthPx)
                                    val dRight = abs(down.position.x - cfg.rightSplit * widthPx)
                                    val dTop = abs(down.position.y - cfg.topSplit * heightPx)
                                    val dBottom = abs(down.position.y - cfg.bottomSplit * heightPx)

                                    val nearest =
                                        listOf(
                                            SplitHandle.LEFT to dLeft,
                                            SplitHandle.RIGHT to dRight,
                                            SplitHandle.TOP to dTop,
                                            SplitHandle.BOTTOM to dBottom,
                                        ).filter { it.second <= hitRadiusPx }
                                            .minByOrNull { it.second }
                                            ?.first

                                    if (nearest == null) {
                                        val up = waitForUpOrCancellation()
                                        if (up != null) {
                                            val nx = (up.position.x / widthPx).coerceIn(0f, 1f)
                                            val ny = (up.position.y / heightPx).coerceIn(0f, 1f)
                                            latestOnTapCell(GestureResolver.resolveCell(nx, ny, cfg))
                                        }
                                        return@awaitEachGesture
                                    }

                                    var selectedHandle: SplitHandle = nearest
                                    var rawLeft = cfg.leftSplit
                                    var rawRight = cfg.rightSplit
                                    var rawTop = cfg.topSplit
                                    var rawBottom = cfg.bottomSplit
                                    var lastSnapStop: Float? = null
                                    var movedBeyondSlop = false
                                    val nearVert = minOf(dLeft, dRight) <= hitRadiusPx
                                    val nearHoriz = minOf(dTop, dBottom) <= hitRadiusPx
                                    val canSwitchAxis = nearVert && nearHoriz
                                    var totalDx = 0f
                                    var totalDy = 0f

                                    draftLeft = rawLeft
                                    draftRight = rawRight
                                    draftTop = rawTop
                                    draftBottom = rawBottom
                                    activeHandle = selectedHandle
                                    latestOnDraggingChange(true)
                                    down.consume()

                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) {
                                                change.consume()
                                                break
                                            }
                                            val delta = change.positionChange()
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            if (!movedBeyondSlop) {
                                                val dist = kotlin.math.hypot(totalDx, totalDy)
                                                if (dist >= viewConfiguration.touchSlop * 0.5f) {
                                                    movedBeyondSlop = true
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    if (canSwitchAxis) {
                                                        // Near a line crossing, follow whichever axis the user pulls along.
                                                        selectedHandle =
                                                            if (abs(totalDx) >= abs(totalDy)) {
                                                                if (dLeft <= dRight) SplitHandle.LEFT else SplitHandle.RIGHT
                                                            } else {
                                                                if (dTop <= dBottom) SplitHandle.TOP else SplitHandle.BOTTOM
                                                            }
                                                        activeHandle = selectedHandle
                                                    }
                                                }
                                            }
                                            if (delta.x != 0f || delta.y != 0f) {
                                                when (selectedHandle) {
                                                    SplitHandle.LEFT -> {
                                                        val maxLeft =
                                                            (rawRight - ReaderGestureConfig.MIN_ZONE_SPAN)
                                                                .coerceAtMost(ReaderGestureConfig.MAX_FIRST_SPLIT)
                                                        rawLeft =
                                                            (rawLeft + delta.x / widthPx)
                                                                .coerceIn(ReaderGestureConfig.MIN_ZONE_SPAN, maxLeft)
                                                        val snapped = snapSplitWithStop(rawLeft)
                                                        if (snapped.second != null && snapped.second != lastSnapStop) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        lastSnapStop = snapped.second
                                                        draftLeft = snapped.first.coerceIn(ReaderGestureConfig.MIN_ZONE_SPAN, maxLeft)
                                                    }
                                                    SplitHandle.RIGHT -> {
                                                        val minRight = rawLeft + ReaderGestureConfig.MIN_ZONE_SPAN
                                                        rawRight =
                                                            (rawRight + delta.x / widthPx)
                                                                .coerceIn(minRight, 1f - ReaderGestureConfig.MIN_ZONE_SPAN)
                                                        val snapped = snapSplitWithStop(rawRight)
                                                        if (snapped.second != null && snapped.second != lastSnapStop) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        lastSnapStop = snapped.second
                                                        draftRight =
                                                            snapped.first.coerceIn(minRight, 1f - ReaderGestureConfig.MIN_ZONE_SPAN)
                                                    }
                                                    SplitHandle.TOP -> {
                                                        val maxTop =
                                                            (rawBottom - ReaderGestureConfig.MIN_ZONE_SPAN)
                                                                .coerceAtMost(ReaderGestureConfig.MAX_FIRST_SPLIT)
                                                        rawTop =
                                                            (rawTop + delta.y / heightPx)
                                                                .coerceIn(ReaderGestureConfig.MIN_ZONE_SPAN, maxTop)
                                                        val snapped = snapSplitWithStop(rawTop)
                                                        if (snapped.second != null && snapped.second != lastSnapStop) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        lastSnapStop = snapped.second
                                                        draftTop = snapped.first.coerceIn(ReaderGestureConfig.MIN_ZONE_SPAN, maxTop)
                                                    }
                                                    SplitHandle.BOTTOM -> {
                                                        val minBottom = rawTop + ReaderGestureConfig.MIN_ZONE_SPAN
                                                        rawBottom =
                                                            (rawBottom + delta.y / heightPx)
                                                                .coerceIn(minBottom, 1f - ReaderGestureConfig.MIN_ZONE_SPAN)
                                                        val snapped = snapSplitWithStop(rawBottom)
                                                        if (snapped.second != null && snapped.second != lastSnapStop) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        lastSnapStop = snapped.second
                                                        draftBottom =
                                                            snapped.first.coerceIn(minBottom, 1f - ReaderGestureConfig.MIN_ZONE_SPAN)
                                                    }
                                                }
                                                change.consume()
                                            }
                                        }
                                        if (movedBeyondSlop) {
                                            latestOnSplits(draftLeft, draftRight, draftTop, draftBottom)
                                        } else {
                                            val nx = (down.position.x / widthPx).coerceIn(0f, 1f)
                                            val ny = (down.position.y / heightPx).coerceIn(0f, 1f)
                                            latestOnTapCell(GestureResolver.resolveCell(nx, ny, cfg))
                                        }
                                    } finally {
                                        activeHandle = null
                                        latestOnDraggingChange(false)
                                    }
                                }
                            },
                )

                VerticalSplitHandle(
                    fraction = displayConfig.leftSplit,
                    widthPx = widthPx,
                    chrome = chrome,
                    active = activeHandle == SplitHandle.LEFT,
                    useLiquidGlass = useLiquidGlass,
                    reduceMotion = glassPolicy.reduceMotion,
                    lensBackdrop = lensBackdrop,
                )
                VerticalSplitHandle(
                    fraction = displayConfig.rightSplit,
                    widthPx = widthPx,
                    chrome = chrome,
                    active = activeHandle == SplitHandle.RIGHT,
                    useLiquidGlass = useLiquidGlass,
                    reduceMotion = glassPolicy.reduceMotion,
                    lensBackdrop = lensBackdrop,
                )
                HorizontalSplitHandle(
                    fraction = displayConfig.topSplit,
                    heightPx = heightPx,
                    chrome = chrome,
                    active = activeHandle == SplitHandle.TOP,
                    useLiquidGlass = useLiquidGlass,
                    reduceMotion = glassPolicy.reduceMotion,
                    lensBackdrop = lensBackdrop,
                )
                HorizontalSplitHandle(
                    fraction = displayConfig.bottomSplit,
                    heightPx = heightPx,
                    chrome = chrome,
                    active = activeHandle == SplitHandle.BOTTOM,
                    useLiquidGlass = useLiquidGlass,
                    reduceMotion = glassPolicy.reduceMotion,
                    lensBackdrop = lensBackdrop,
                )
            }
        }
        Text(
            text = stringResource(UiR.string.gesture_grid_ratios, cL, cM, cR, rT, rM, rB),
            style = MaterialTheme.typography.labelSmall,
            color = if (activeHandle != null) chrome.accent else chrome.inkMuted,
            fontWeight = if (activeHandle != null) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ZoneCellBox(
    action: ReaderAction,
    chrome: QuietChromeTokens,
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
    active: Boolean,
    useLiquidGlass: Boolean,
    reduceMotion: Boolean,
    lensBackdrop: QuietGlassLensBackdropState,
) {
    val glassExpand by animateFloatAsState(
        targetValue = if (active && useLiquidGlass) 1f else 0f,
        animationSpec =
            if (reduceMotion) {
                snap()
            } else {
                spring(stiffness = 380f, dampingRatio = 0.76f)
            },
        label = "vertical split handle glass",
    )
    val clampedExpand = glassExpand.coerceIn(0f, 1f)
    val restThickness = if (active && !useLiquidGlass) HANDLE_PILL_ACTIVE_THICKNESS_DP else HANDLE_PILL_THICKNESS_DP
    val restLength = if (active && !useLiquidGlass) HANDLE_PILL_ACTIVE_LENGTH_DP else HANDLE_PILL_LENGTH_DP
    val pillWidthDp =
        (restThickness + (HANDLE_GLASS_THICKNESS_DP - restThickness) * glassExpand.coerceIn(0f, 1.08f)).dp
    val pillHeightDp =
        (restLength + (HANDLE_GLASS_LENGTH_DP - restLength) * glassExpand.coerceIn(0f, 1.08f)).dp
    val containerWidthPx = with(LocalDensity.current) { HANDLE_VISUAL_BOX_DP.dp.toPx() }
    val offsetX = (fraction * widthPx - containerWidthPx / 2f).roundToInt()
    Box(
        modifier =
            Modifier
                .offset { IntOffset(offsetX, 0) }
                .width(HANDLE_VISUAL_BOX_DP.dp)
                .fillMaxHeight(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(if (active) 3.dp else 2.dp)
                .fillMaxHeight()
                .background(chrome.accent.copy(alpha = if (active) HANDLE_ACTIVE_LINE_ALPHA else HANDLE_LINE_ALPHA)),
        )
        val dotFade = ((clampedExpand - 0.14f) / 0.64f).coerceIn(0f, 1f)
        val solidAlpha = 1f - (dotFade * dotFade * (3f - 2f * dotFade))
        if (solidAlpha > 0.005f) {
            Box(
                Modifier
                    .requiredSize(width = pillWidthDp, height = pillHeightDp)
                    .graphicsLayer { alpha = solidAlpha }
                    .clip(CircleShape)
                    .background(chrome.accent),
            )
        }
        val glassAlpha = (clampedExpand / 0.45f).coerceIn(0f, 1f)
        val lensSpec = QuietMaterialRole.ACTIVE_LENS.spec()
        if (clampedExpand > 0.005f) {
            Box(
                Modifier
                    .requiredSize(width = pillWidthDp, height = pillHeightDp)
                    .graphicsLayer { alpha = glassAlpha }
                    .shadow(lensSpec.shadowElevation, CircleShape)
                    .quietLiquidGlassActiveLens(
                        active = true,
                        shape = CircleShape,
                        chrome = chrome,
                        lensBackdrop = lensBackdrop,
                        maxRefractionHeightDp = lensSpec.lensMaxRefractionHeightDp,
                        maxRefractionAmountDp = lensSpec.lensMaxRefractionAmountDp,
                        expandProgress = clampedExpand,
                    ),
            )
        }
    }
}

@Composable
private fun HorizontalSplitHandle(
    fraction: Float,
    heightPx: Float,
    chrome: QuietChromeTokens,
    active: Boolean,
    useLiquidGlass: Boolean,
    reduceMotion: Boolean,
    lensBackdrop: QuietGlassLensBackdropState,
) {
    val glassExpand by animateFloatAsState(
        targetValue = if (active && useLiquidGlass) 1f else 0f,
        animationSpec =
            if (reduceMotion) {
                snap()
            } else {
                spring(stiffness = 380f, dampingRatio = 0.76f)
            },
        label = "horizontal split handle glass",
    )
    val clampedExpand = glassExpand.coerceIn(0f, 1f)
    val restThickness = if (active && !useLiquidGlass) HANDLE_PILL_ACTIVE_THICKNESS_DP else HANDLE_PILL_THICKNESS_DP
    val restLength = if (active && !useLiquidGlass) HANDLE_PILL_ACTIVE_LENGTH_DP else HANDLE_PILL_LENGTH_DP
    val pillHeightDp =
        (restThickness + (HANDLE_GLASS_THICKNESS_DP - restThickness) * glassExpand.coerceIn(0f, 1.08f)).dp
    val pillWidthDp =
        (restLength + (HANDLE_GLASS_LENGTH_DP - restLength) * glassExpand.coerceIn(0f, 1.08f)).dp
    val containerHeightPx = with(LocalDensity.current) { HANDLE_VISUAL_BOX_DP.dp.toPx() }
    val offsetY = (fraction * heightPx - containerHeightPx / 2f).roundToInt()
    Box(
        modifier =
            Modifier
                .offset { IntOffset(0, offsetY) }
                .height(HANDLE_VISUAL_BOX_DP.dp)
                .fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(if (active) 3.dp else 2.dp)
                .fillMaxWidth()
                .background(chrome.accent.copy(alpha = if (active) HANDLE_ACTIVE_LINE_ALPHA else HANDLE_LINE_ALPHA)),
        )
        val dotFade = ((clampedExpand - 0.14f) / 0.64f).coerceIn(0f, 1f)
        val solidAlpha = 1f - (dotFade * dotFade * (3f - 2f * dotFade))
        if (solidAlpha > 0.005f) {
            Box(
                Modifier
                    .requiredSize(width = pillWidthDp, height = pillHeightDp)
                    .graphicsLayer { alpha = solidAlpha }
                    .clip(CircleShape)
                    .background(chrome.accent),
            )
        }
        val glassAlpha = (clampedExpand / 0.45f).coerceIn(0f, 1f)
        val lensSpec = QuietMaterialRole.ACTIVE_LENS.spec()
        if (clampedExpand > 0.005f) {
            Box(
                Modifier
                    .requiredSize(width = pillWidthDp, height = pillHeightDp)
                    .graphicsLayer { alpha = glassAlpha }
                    .shadow(lensSpec.shadowElevation, CircleShape)
                    .quietLiquidGlassActiveLens(
                        active = true,
                        shape = CircleShape,
                        chrome = chrome,
                        lensBackdrop = lensBackdrop,
                        maxRefractionHeightDp = lensSpec.lensMaxRefractionHeightDp,
                        maxRefractionAmountDp = lensSpec.lensMaxRefractionAmountDp,
                        expandProgress = clampedExpand,
                    ),
            )
        }
    }
}

@Composable
private fun EdgeStripIndicator(
    icon: ImageVector,
    contentDescription: String,
    stripWidthDp: Int,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val widthFrac =
        (
            (stripWidthDp - ReaderGestureConfig.MIN_EDGE_STRIP_DP).toFloat() /
                (ReaderGestureConfig.MAX_EDGE_STRIP_DP - ReaderGestureConfig.MIN_EDGE_STRIP_DP).coerceAtLeast(1)
        ).coerceIn(0f, 1f)
    val visualWidth = (10f + widthFrac * 14f).dp
    Box(
        modifier =
            modifier
                .width(visualWidth)
                .fillMaxHeight()
                .background(chrome.accent.copy(alpha = EDGE_STRIP_ALPHA)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = chrome.accent,
            modifier = Modifier.size(10.dp),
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

private fun snapSplitWithStop(raw: Float): Pair<Float, Float?> {
    val stop = SNAP_STOPS.firstOrNull { abs(it - raw) < SNAP_THRESHOLD }
    return (stop ?: raw) to stop
}

private val SNAP_STOPS = listOf(0.20f, 0.25f, 0.30f, 0.33f, 0.50f, 0.67f, 0.70f, 0.75f, 0.80f)

private const val GRID_DIM = 3
private const val MIN_WEIGHT = 0.05f
private const val PREVIEW_WIDTH_FRACTION = 0.78f
private const val PREVIEW_ASPECT_RATIO = 0.62f
private const val HANDLE_HIT_RADIUS_DP = 24
private const val HANDLE_VISUAL_BOX_DP = 28
private const val HANDLE_PILL_THICKNESS_DP = 7
private const val HANDLE_PILL_ACTIVE_THICKNESS_DP = 10
private const val HANDLE_PILL_LENGTH_DP = 28
private const val HANDLE_PILL_ACTIVE_LENGTH_DP = 36
private const val HANDLE_GLASS_THICKNESS_DP = 18
private const val HANDLE_GLASS_LENGTH_DP = 46
private const val HANDLE_LINE_ALPHA = 0.55f
private const val HANDLE_ACTIVE_LINE_ALPHA = 0.90f
private const val MENU_ZONE_ALPHA = 0.85f
private const val SHORTCUT_ZONE_ALPHA = 0.45f
private const val DISABLED_ZONE_ALPHA = 0.40f
private const val EDGE_STRIP_ALPHA = 0.22f
private const val TOP_GUARD_ALPHA = 0.16f
private const val SNAP_THRESHOLD = 0.014f
