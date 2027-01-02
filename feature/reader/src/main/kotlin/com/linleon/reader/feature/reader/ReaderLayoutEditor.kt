package com.linleon.reader.feature.reader

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.ReaderSettings
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private data class ActiveControlDrag(
    val item: ReaderControlItem,
    val pointerInRoot: Offset,
)

/**
 * Shared interactive mini-reader layout editor used in both Settings -> Reader layout
 * and the in-reader Customize popup. Supports dragging controls directly between the
 * Top Bar, expanded ⋯ Overflow Menu, and Bottom Tab Bar, plus tap-to-move/reorder fallback.
 */
@Composable
internal fun ReaderLayoutEditorBody(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isTextBook: Boolean,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    showChromeToggles: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val latestSettings by rememberUpdatedState(settings)
    var dragState by remember { mutableStateOf<ActiveControlDrag?>(null) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val zoneBounds = remember { mutableStateMapOf<ReaderControlPlacement, Rect>() }
    val itemBounds = remember { mutableStateMapOf<String, Rect>() }
    var tappedItem by remember { mutableStateOf<ReaderControlItem?>(null) }

    val topItems =
        remember(settings.readerTopBarItems, settings.readerHiddenControls, isTextBook) {
            settings.readerTopBarItems
                .mapNotNull(ReaderControlItem::fromId)
                .filter { it.id !in settings.readerHiddenControls && (!it.textBookOnly || isTextBook) }
        }
    val bottomItems =
        remember(settings.readerBottomBarItems, settings.readerHiddenControls, settings.showReaderBottomTabBar, isTextBook) {
            if (!settings.showReaderBottomTabBar) {
                emptyList()
            } else {
                settings.readerBottomBarItems
                    .mapNotNull(ReaderControlItem::fromId)
                    .filter { it.id !in settings.readerHiddenControls && (!it.textBookOnly || isTextBook) }
            }
        }
    val hiddenItems =
        remember(settings.readerHiddenControls, isTextBook) {
            resolveHiddenControls(settings, isTextBook)
        }
    val foldedBottomIds =
        remember(settings.readerBottomBarItems, settings.showReaderBottomTabBar) {
            if (settings.showReaderBottomTabBar) emptySet() else settings.readerBottomBarItems.toSet()
        }
    val overflowItems =
        remember(settings, isTextBook) {
            resolveOverflowControls(settings, isTextBook)
        }

    val hoveredZone =
        dragState?.let { drag ->
            resolveDropZone(drag.pointerInRoot, zoneBounds, latestSettings.showReaderBottomTabBar)
        }

    fun finishDrag() {
        val active = dragState ?: return
        val dropZone = resolveDropZone(active.pointerInRoot, zoneBounds, latestSettings.showReaderBottomTabBar)
        if (dropZone != null) {
            val targetIds =
                when (dropZone) {
                    ReaderControlPlacement.TOP ->
                        latestSettings.readerTopBarItems.filter { it != active.item.id }
                    ReaderControlPlacement.BOTTOM ->
                        latestSettings.readerBottomBarItems.filter { it != active.item.id }
                    ReaderControlPlacement.MENU ->
                        resolveMenuOnlyControls(latestSettings, isTextBook)
                            .map { it.id }
                            .filter { it != active.item.id }
                    ReaderControlPlacement.HIDDEN ->
                        resolveHiddenControls(latestSettings, isTextBook)
                            .map { it.id }
                            .filter { it != active.item.id }
                }
            val horizontal = dropZone != ReaderControlPlacement.MENU
            val dropIndex = computeDropIndex(active.pointerInRoot, targetIds, itemBounds, horizontal)
            onUpdateSettings { current ->
                moveControlTo(current, active.item.id, dropZone, dropIndex)
            }
        }
        dragState = null
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showChromeToggles) {
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_bottom_tab_bar),
                    subtitle = stringResource(UiR.string.reader_bottom_tab_bar_sub),
                    checked = settings.showReaderBottomTabBar,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(showReaderBottomTabBar = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_float_lighting_title),
                    subtitle = stringResource(UiR.string.reader_float_lighting_sub),
                    checked = settings.showFloatingLightingControl,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(showFloatingLightingControl = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_hide_notification_bar),
                    subtitle = stringResource(UiR.string.reader_hide_notification_bar_sub),
                    checked = settings.hideReaderStatusBar,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(hideReaderStatusBar = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_hide_navigation_bar),
                    subtitle = stringResource(UiR.string.reader_hide_navigation_bar_sub),
                    checked = settings.hideReaderNavigationBar,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(hideReaderNavigationBar = enabled) }
                    },
                    chrome = chrome,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.reader_layout_controls_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                )
                Text(
                    text = stringResource(UiR.string.reader_layout_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
            if (settings.withResetReaderControlsDefaults() != settings) {
                TextButton(
                    onClick = { onUpdateSettings { it.withResetReaderControlsDefaults() } },
                ) {
                    Icon(
                        imageVector = Lucide.RotateCcw,
                        contentDescription = null,
                        tint = chrome.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(UiR.string.action_reset),
                        style = MaterialTheme.typography.labelLarge,
                        color = chrome.accent,
                    )
                }
            }
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        rootOrigin = coords.positionInRoot()
                    },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MiniReaderPreviewFrame(
                    topItems = topItems,
                    bottomItems = bottomItems,
                    overflowItems = overflowItems,
                    foldedBottomIds = foldedBottomIds,
                    showBottomBar = settings.showReaderBottomTabBar,
                    hoveredZone = hoveredZone,
                    draggingId = dragState?.item?.id,
                    chrome = chrome,
                    onZoneBounds = { zone, rect -> zoneBounds[zone] = rect },
                    onItemBounds = { id, rect -> itemBounds[id] = rect },
                    onDragStart = { item ->
                        val center = itemBounds[item.id]?.center ?: Offset.Zero
                        dragState = ActiveControlDrag(item, center)
                    },
                    onDragBy = { delta ->
                        dragState = dragState?.let { it.copy(pointerInRoot = it.pointerInRoot + delta) }
                    },
                    onDragEnd = ::finishDrag,
                    onDragCancel = { dragState = null },
                    onTapItem = { item -> tappedItem = item },
                )

                TrashDropZone(
                    hiddenItems = hiddenItems,
                    isHovered = hoveredZone == ReaderControlPlacement.HIDDEN,
                    draggingId = dragState?.item?.id,
                    chrome = chrome,
                    onBounds = { rect -> zoneBounds[ReaderControlPlacement.HIDDEN] = rect },
                    onItemBounds = { id, rect -> itemBounds[id] = rect },
                    onDragStart = { item ->
                        val center = itemBounds[item.id]?.center ?: Offset.Zero
                        dragState = ActiveControlDrag(item, center)
                    },
                    onDragBy = { delta ->
                        dragState = dragState?.let { it.copy(pointerInRoot = it.pointerInRoot + delta) }
                    },
                    onDragEnd = ::finishDrag,
                    onDragCancel = { dragState = null },
                    onTapItem = { item -> tappedItem = item },
                )
            }

            dragState?.let { active ->
                val localOffset = active.pointerInRoot - rootOrigin
                FloatingDragGhost(
                    item = active.item,
                    offset = localOffset,
                    chrome = chrome,
                )
            }
        }
    }

    tappedItem?.let { item ->
        ControlQuickMoveDialog(
            item = item,
            settings = settings,
            isTextBook = isTextBook,
            chrome = chrome,
            onDismiss = { tappedItem = null },
            onUpdateSettings = onUpdateSettings,
        )
    }
}

@Composable
private fun MiniReaderPreviewFrame(
    topItems: List<ReaderControlItem>,
    bottomItems: List<ReaderControlItem>,
    overflowItems: List<ReaderControlItem>,
    foldedBottomIds: Set<String>,
    showBottomBar: Boolean,
    hoveredZone: ReaderControlPlacement?,
    draggingId: String?,
    chrome: QuietChromeTokens,
    onZoneBounds: (ReaderControlPlacement, Rect) -> Unit,
    onItemBounds: (String, Rect) -> Unit,
    onDragStart: (ReaderControlItem) -> Unit,
    onDragBy: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onTapItem: (ReaderControlItem) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = chrome.bg,
        border = BorderStroke(1.dp, chrome.border),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // TOP BAR DROP ZONE
            val topHighlight = hoveredZone == ReaderControlPlacement.TOP
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { onZoneBounds(ReaderControlPlacement.TOP, it.unclippedBoundsInRoot()) }
                        .background(if (topHighlight) chrome.accentSoft else chrome.surface)
                        .border(
                            width = if (topHighlight) 1.5.dp else 0.dp,
                            color = if (topHighlight) chrome.accent else Color.Transparent,
                            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                        ).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Lucide.ArrowLeft,
                    contentDescription = null,
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(UiR.string.reader_layout_top),
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                for (item in topItems) {
                    DraggableBarChip(
                        item = item,
                        isDragging = draggingId == item.id,
                        chrome = chrome,
                        onBounds = { onItemBounds(item.id, it) },
                        onDragStart = { onDragStart(item) },
                        onDragBy = onDragBy,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        onTap = { onTapItem(item) },
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(chrome.accentSoft)
                            .border(1.dp, chrome.accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Lucide.Ellipsis,
                        contentDescription = stringResource(UiR.string.reader_layout_menu),
                        tint = chrome.accent,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            QuietHairlineDivider(chrome)

            // MIDDLE MINI PAGE WITH EXPANDED ⋯ OVERFLOW MENU
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(chrome.bg)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth(PAGE_LINE_FRACTION)
                            .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    repeat(PLACEHOLDER_LINE_COUNT) { idx ->
                        val widthFrac = if (idx % 3 == 2) 0.58f else 0.92f
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth(widthFrac)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(chrome.borderSubtle),
                        )
                    }
                }

                // Expanded ⋯ Overflow Menu Card anchored under top-right ⋯ icon
                val menuHighlight = hoveredZone == ReaderControlPlacement.MENU
                Surface(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .widthIn(min = 166.dp, max = 210.dp)
                            .onGloballyPositioned { onZoneBounds(ReaderControlPlacement.MENU, it.unclippedBoundsInRoot()) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (menuHighlight) chrome.accentSoft else chrome.surface,
                    border =
                        BorderStroke(
                            width = if (menuHighlight) 1.5.dp else 1.dp,
                            color = if (menuHighlight) chrome.accent else chrome.border,
                        ),
                    shadowElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.reader_layout_menu_dots),
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        if (overflowItems.isEmpty()) {
                            Text(
                                text = stringResource(UiR.string.reader_layout_drop_here),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                            )
                        } else {
                            for (item in overflowItems) {
                                DraggableMenuRow(
                                    item = item,
                                    isFoldedFromBottom = item.id in foldedBottomIds,
                                    isDragging = draggingId == item.id,
                                    chrome = chrome,
                                    onBounds = { onItemBounds(item.id, it) },
                                    onDragStart = { onDragStart(item) },
                                    onDragBy = onDragBy,
                                    onDragEnd = onDragEnd,
                                    onDragCancel = onDragCancel,
                                    onTap = { onTapItem(item) },
                                )
                            }
                        }
                    }
                }
            }

            QuietHairlineDivider(chrome)

            // BOTTOM TAB BAR DROP ZONE
            val bottomHighlight = hoveredZone == ReaderControlPlacement.BOTTOM
            val bottomBg =
                when {
                    !showBottomBar -> chrome.bg
                    bottomHighlight -> chrome.accentSoft
                    else -> chrome.surface
                }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { onZoneBounds(ReaderControlPlacement.BOTTOM, it.unclippedBoundsInRoot()) }
                        .background(bottomBg)
                        .border(
                            width = if (bottomHighlight && showBottomBar) 1.5.dp else 0.dp,
                            color = if (bottomHighlight && showBottomBar) chrome.accent else Color.Transparent,
                            shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                        ).padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                if (!showBottomBar) {
                    Text(
                        text = stringResource(UiR.string.settings_reader_layout_hidden_sub),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                } else if (bottomItems.isEmpty()) {
                    Text(
                        text = stringResource(UiR.string.reader_layout_drop_bottom),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                } else {
                    for (item in bottomItems) {
                        DraggableBarChip(
                            item = item,
                            isDragging = draggingId == item.id,
                            chrome = chrome,
                            onBounds = { onItemBounds(item.id, it) },
                            onDragStart = { onDragStart(item) },
                            onDragBy = onDragBy,
                            onDragEnd = onDragEnd,
                            onDragCancel = onDragCancel,
                            onTap = { onTapItem(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberJiggleRotation(
    seed: Int,
    active: Boolean,
    amplitudeDeg: Float,
): Float {
    if (!active) return 0f
    val transition = rememberInfiniteTransition(label = "jiggle_$seed")
    val durationMs = 135 + ((seed and 0x7FFFFFFF) % 45)
    val startDelayMs = ((seed and 0x7FFFFFFF) % 7) * 18
    val angle by transition.animateFloat(
        initialValue = -amplitudeDeg,
        targetValue = amplitudeDeg,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = durationMs, delayMillis = startDelayMs),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "jiggle_angle_$seed",
    )
    return angle
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrashDropZone(
    hiddenItems: List<ReaderControlItem>,
    isHovered: Boolean,
    draggingId: String?,
    chrome: QuietChromeTokens,
    onBounds: (Rect) -> Unit,
    onItemBounds: (String, Rect) -> Unit,
    onDragStart: (ReaderControlItem) -> Unit,
    onDragBy: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onTapItem: (ReaderControlItem) -> Unit,
) {
    val errorColor = MaterialTheme.colorScheme.error
    val bgColor =
        when {
            isHovered -> errorColor.copy(alpha = 0.12f)
            hiddenItems.isNotEmpty() -> chrome.surface
            else -> chrome.bg
        }
    val borderColor = if (isHovered) errorColor else chrome.border
    val headerTint = if (isHovered) errorColor else chrome.inkMuted
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { onBounds(it.unclippedBoundsInRoot()) }
                .clip(shape)
                .background(bgColor)
                .border(
                    width = if (isHovered) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = shape,
                ).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = Lucide.Trash2,
                contentDescription = null,
                tint = headerTint,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text =
                    if (hiddenItems.isEmpty() || isHovered) {
                        stringResource(UiR.string.reader_layout_drop_trash)
                    } else {
                        stringResource(UiR.string.reader_layout_trash_hint)
                    },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isHovered) FontWeight.SemiBold else FontWeight.Medium,
                color = headerTint,
            )
        }
        if (hiddenItems.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (item in hiddenItems) {
                    DraggableBarChip(
                        item = item,
                        isDragging = draggingId == item.id,
                        jiggleEnabled = false,
                        chipAlpha = 0.85f,
                        chrome = chrome,
                        onBounds = { onItemBounds(item.id, it) },
                        onDragStart = { onDragStart(item) },
                        onDragBy = onDragBy,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        onTap = { onTapItem(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DraggableBarChip(
    item: ReaderControlItem,
    isDragging: Boolean,
    chrome: QuietChromeTokens,
    onBounds: (Rect) -> Unit,
    onDragStart: () -> Unit,
    onDragBy: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onTap: () -> Unit,
    jiggleEnabled: Boolean = true,
    chipAlpha: Float = 1f,
) {
    val jiggle = rememberJiggleRotation(seed = item.id.hashCode(), active = jiggleEnabled && !isDragging, amplitudeDeg = 1.6f)
    Row(
        modifier =
            Modifier
                .onGloballyPositioned { onBounds(it.unclippedBoundsInRoot()) }
                .graphicsLayer { rotationZ = jiggle }
                .alpha(if (isDragging) DRAG_SOURCE_ALPHA else chipAlpha)
                .clip(RoundedCornerShape(10.dp))
                .background(chrome.card)
                .border(1.dp, chrome.borderSubtle, RoundedCornerShape(10.dp))
                .clickable(onClick = onTap)
                .pointerInput(item.id) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onDragBy(dragAmount)
                        },
                    )
                }.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ReaderControlIcon(item = item, isBookmarked = false, tint = chrome.ink, iconSize = 14.dp)
        Text(
            text = item.localizedLabel(),
            fontSize = 10.sp,
            color = chrome.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DraggableMenuRow(
    item: ReaderControlItem,
    isFoldedFromBottom: Boolean,
    isDragging: Boolean,
    chrome: QuietChromeTokens,
    onBounds: (Rect) -> Unit,
    onDragStart: () -> Unit,
    onDragBy: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onTap: () -> Unit,
) {
    val jiggle = rememberJiggleRotation(seed = item.id.hashCode(), active = !isDragging, amplitudeDeg = 0.7f)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { onBounds(it.unclippedBoundsInRoot()) }
                .graphicsLayer { rotationZ = jiggle }
                .alpha(if (isDragging) DRAG_SOURCE_ALPHA else 1f)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isFoldedFromBottom) chrome.accentSoft.copy(alpha = FOLDED_ROW_ALPHA) else chrome.card)
                .clickable(onClick = onTap)
                .pointerInput(item.id) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onDragBy(dragAmount)
                        },
                    )
                }.padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        ReaderControlIcon(item = item, isBookmarked = false, tint = chrome.ink, iconSize = 14.dp)
        Text(
            text = item.localizedLabel(),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (isFoldedFromBottom) {
            Text(
                text = stringResource(UiR.string.reader_layout_bottom),
                fontSize = 9.sp,
                color = chrome.accent,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun FloatingDragGhost(
    item: ReaderControlItem,
    offset: Offset,
    chrome: QuietChromeTokens,
) {
    Surface(
        modifier =
            Modifier
                .zIndex(GHOST_Z_INDEX)
                .offset {
                    IntOffset(
                        x = (offset.x - GHOST_HALF_W_PX).roundToInt(),
                        y = (offset.y - GHOST_HALF_H_PX).roundToInt(),
                    )
                },
        shape = RoundedCornerShape(12.dp),
        color = chrome.accentSoft,
        border = BorderStroke(1.5.dp, chrome.accent),
        shadowElevation = 12.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ReaderControlIcon(item = item, isBookmarked = false, tint = chrome.accent, iconSize = 15.dp)
            Text(
                text = item.localizedLabel(),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ControlQuickMoveDialog(
    item: ReaderControlItem,
    settings: ReaderSettings,
    isTextBook: Boolean,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val placement = resolveControlPlacement(item.id, settings)
    val zoneIds =
        when (placement) {
            ReaderControlPlacement.TOP -> settings.readerTopBarItems
            ReaderControlPlacement.BOTTOM -> settings.readerBottomBarItems
            ReaderControlPlacement.MENU -> resolveMenuOnlyControls(settings, isTextBook).map { it.id }
            ReaderControlPlacement.HIDDEN -> resolveHiddenControls(settings, isTextBook).map { it.id }
        }
    val idx = zoneIds.indexOf(item.id)
    QuietAlertDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        title = {
            Text(item.localizedLabel(), color = chrome.ink)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(UiR.string.reader_layout_location),
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                )
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.reader_layout_top),
                            stringResource(UiR.string.reader_layout_bottom),
                            stringResource(UiR.string.reader_layout_menu_dots),
                            stringResource(UiR.string.reader_layout_hidden),
                        ),
                    selectedIndex =
                        when (placement) {
                            ReaderControlPlacement.TOP -> 0
                            ReaderControlPlacement.BOTTOM -> 1
                            ReaderControlPlacement.MENU -> 2
                            ReaderControlPlacement.HIDDEN -> 3
                        },
                    onSelect = { nextIdx ->
                        val nextZone =
                            when (nextIdx) {
                                0 -> ReaderControlPlacement.TOP
                                1 -> ReaderControlPlacement.BOTTOM
                                2 -> ReaderControlPlacement.MENU
                                else -> ReaderControlPlacement.HIDDEN
                            }
                        onUpdateSettings { current ->
                            moveControlTo(current, item.id, nextZone)
                        }
                    },
                    chrome = chrome,
                )
                if (placement != ReaderControlPlacement.HIDDEN && idx >= 0 && zoneIds.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        TextButton(
                            enabled = idx > 0,
                            onClick = {
                                onUpdateSettings { current ->
                                    moveControlTo(current, item.id, placement, idx - 1)
                                }
                            },
                        ) {
                            Icon(Lucide.ChevronLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(UiR.string.reader_layout_earlier))
                        }
                        TextButton(
                            enabled = idx < zoneIds.lastIndex,
                            onClick = {
                                onUpdateSettings { current ->
                                    moveControlTo(current, item.id, placement, idx + 1)
                                }
                            },
                        ) {
                            Text(stringResource(UiR.string.reader_layout_later))
                            Spacer(Modifier.width(4.dp))
                            Icon(Lucide.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_done), color = chrome.accent) }
        },
    )
}

private fun resolveDropZone(
    pointer: Offset,
    zoneBounds: Map<ReaderControlPlacement, Rect>,
    showBottomBar: Boolean,
): ReaderControlPlacement? {
    val candidates =
        if (showBottomBar) {
            listOf(
                ReaderControlPlacement.MENU,
                ReaderControlPlacement.TOP,
                ReaderControlPlacement.BOTTOM,
                ReaderControlPlacement.HIDDEN,
            )
        } else {
            listOf(
                ReaderControlPlacement.MENU,
                ReaderControlPlacement.TOP,
                ReaderControlPlacement.HIDDEN,
            )
        }
    return candidates.firstOrNull { zone ->
        zoneBounds[zone]?.inflate(DROP_HIT_SLOP_PX)?.contains(pointer) == true
    }
}

private fun computeDropIndex(
    pointer: Offset,
    targetIds: List<String>,
    itemBounds: Map<String, Rect>,
    horizontal: Boolean,
): Int {
    if (targetIds.isEmpty()) return 0
    val coord = if (horizontal) pointer.x else pointer.y
    var insertAt = targetIds.size
    for (i in targetIds.indices) {
        val rect = itemBounds[targetIds[i]] ?: continue
        val midpoint = if (horizontal) rect.center.x else rect.center.y
        if (coord < midpoint) {
            insertAt = i
            break
        }
    }
    return insertAt
}

private const val PAGE_LINE_FRACTION = 0.42f
private const val PLACEHOLDER_LINE_COUNT = 8
private const val DRAG_SOURCE_ALPHA = 0.35f
private const val FOLDED_ROW_ALPHA = 0.65f
private const val GHOST_Z_INDEX = 10f
private const val GHOST_HALF_W_PX = 100f
private const val GHOST_HALF_H_PX = 36f
private const val DROP_HIT_SLOP_PX = 18f
