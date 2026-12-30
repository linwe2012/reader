package com.linleon.reader.feature.reader

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SlidersHorizontal
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.localizedShortLabel
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderActionCategory
import com.linleon.reader.model.ReaderGestureConfig
import com.linleon.reader.model.TapGridCell
import kotlin.math.abs
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private enum class ActiveTapSplitHandle {
    LEFT,
    RIGHT,
    TOP,
    BOTTOM,
}

/**
 * Returns true when the gesture layout has at least one non-menu/non-empty tap zone so showing
 * the live on-page tap-zone guide is actually helpful (full-menu layouts stay clean).
 */
internal fun shouldShowLiveTapZoneOverlay(config: ReaderGestureConfig): Boolean =
    config.sanitized().tapGrid.values.any { action ->
        action != ReaderAction.TOGGLE_MENU && action != ReaderAction.NONE
    }

private fun ReaderGestureConfig.hasDistinctRows(): Boolean {
    val g = sanitized().tapGrid
    val leftUniform = g[TapGridCell.TOP_LEFT] == g[TapGridCell.MIDDLE_LEFT] && g[TapGridCell.MIDDLE_LEFT] == g[TapGridCell.BOTTOM_LEFT]
    val centerUniform =
        g[TapGridCell.TOP_CENTER] == g[TapGridCell.MIDDLE_CENTER] && g[TapGridCell.MIDDLE_CENTER] == g[TapGridCell.BOTTOM_CENTER]
    val rightUniform = g[TapGridCell.TOP_RIGHT] == g[TapGridCell.MIDDLE_RIGHT] && g[TapGridCell.MIDDLE_RIGHT] == g[TapGridCell.BOTTOM_RIGHT]
    return !(leftUniform && centerUniform && rightUniform)
}

private fun displayCellToTapGridCell(
    row: Int,
    col: Int,
    mirrorHorizontal: Boolean,
): TapGridCell {
    val resolvedCol = if (mirrorHorizontal) 2 - col else col
    return when (row) {
        0 ->
            when (resolvedCol) {
                0 -> TapGridCell.TOP_LEFT
                1 -> TapGridCell.TOP_CENTER
                else -> TapGridCell.TOP_RIGHT
            }
        1 ->
            when (resolvedCol) {
                0 -> TapGridCell.MIDDLE_LEFT
                1 -> TapGridCell.MIDDLE_CENTER
                else -> TapGridCell.MIDDLE_RIGHT
            }
        else ->
            when (resolvedCol) {
                0 -> TapGridCell.BOTTOM_LEFT
                1 -> TapGridCell.BOTTOM_CENTER
                else -> TapGridCell.BOTTOM_RIGHT
            }
    }
}

private fun displayColumnToTapGridCells(
    col: Int,
    mirrorHorizontal: Boolean,
): List<TapGridCell> =
    listOf(
        displayCellToTapGridCell(0, col, mirrorHorizontal),
        displayCellToTapGridCell(1, col, mirrorHorizontal),
        displayCellToTapGridCell(2, col, mirrorHorizontal),
    )

private fun ReaderGestureConfig.actionForDisplayCell(
    row: Int,
    col: Int,
    mirrorHorizontal: Boolean,
): ReaderAction = tapGrid[displayCellToTapGridCell(row, col, mirrorHorizontal)] ?: ReaderAction.NONE

private fun tapZoneTintColor(
    action: ReaderAction,
    chrome: QuietChromeTokens,
): Color =
    when {
        action == ReaderAction.NONE -> Color.Transparent
        action == ReaderAction.TOGGLE_MENU -> chrome.ink.copy(alpha = 0.045f)
        action == ReaderAction.PREVIOUS_PAGE || action == ReaderAction.PREVIOUS_CHAPTER ->
            chrome.accent.copy(alpha = 0.10f)
        action == ReaderAction.NEXT_PAGE || action == ReaderAction.NEXT_CHAPTER ->
            chrome.accent.copy(alpha = 0.16f)
        action.category == ReaderActionCategory.NAVIGATION -> chrome.accent.copy(alpha = 0.12f)
        else -> chrome.accent.copy(alpha = 0.13f)
    }

private fun snapSplitFraction(value: Float): Float {
    val nearestFive = (value * 20f).roundToInt() / 20f
    return if (abs(value - nearestFive) <= 0.012f) nearestFive else value
}

/**
 * Full-screen live tap-zone guide drawn directly over the reading canvas and below the Liquid Glass
 * HUD. Users can see what each paginated tap region does and drag the split handles live to resize
 * zones; starting a drag notifies [onDragStarted] so the bottom drawer folds out of the way.
 */
@Composable
internal fun ReaderLiveTapZoneOverlay(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    isRtl: Boolean,
    topObstructionPx: Float,
    bottomObstructionPx: Float,
    onUpdateSplits: (left: Float, right: Float, top: Float, bottom: Float) -> Unit,
    onUpdateCellsAction: (cells: List<TapGridCell>, action: ReaderAction) -> Unit = { _, _ -> },
    onDragStarted: () -> Unit,
    onDragEnded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeConfig = remember(config) { config.sanitized() }
    val latestConfig by rememberUpdatedState(safeConfig)
    val latestOnUpdateSplits by rememberUpdatedState(onUpdateSplits)
    val latestOnDragStarted by rememberUpdatedState(onDragStarted)
    val latestOnDragEnded by rememberUpdatedState(onDragEnded)
    val showHorizontalSplits = remember(safeConfig) { safeConfig.hasDistinctRows() }
    val mirrorHorizontal = isRtl && safeConfig.mirrorInRtl
    val view = LocalView.current
    val density = LocalDensity.current

    var activeHandle by remember { mutableStateOf<ActiveTapSplitHandle?>(null) }

    val lineBaseColor = chrome.accent.copy(alpha = 0.55f)
    val lineActiveColor = chrome.accent

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .pointerInput(showHorizontalSplits, mirrorHorizontal) {
                    val hitSlopPx = with(density) { 28.dp.toPx() }
                    detectDragGestures(
                        onDragStart = { startOffset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val cur = latestConfig
                            val leftX = cur.leftSplit * w
                            val rightX = cur.rightSplit * w
                            val topY = cur.topSplit * h
                            val bottomY = cur.bottomSplit * h

                            val candidates =
                                buildList {
                                    add(ActiveTapSplitHandle.LEFT to abs(startOffset.x - leftX))
                                    add(ActiveTapSplitHandle.RIGHT to abs(startOffset.x - rightX))
                                    if (showHorizontalSplits) {
                                        add(ActiveTapSplitHandle.TOP to abs(startOffset.y - topY))
                                        add(ActiveTapSplitHandle.BOTTOM to abs(startOffset.y - bottomY))
                                    }
                                }
                            val nearest = candidates.minByOrNull { it.second }
                            if (nearest != null && nearest.second <= hitSlopPx) {
                                activeHandle = nearest.first
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                latestOnDragStarted()
                            } else {
                                activeHandle = null
                            }
                        },
                        onDragEnd = {
                            if (activeHandle != null) {
                                activeHandle = null
                                latestOnDragEnded()
                            }
                        },
                        onDragCancel = {
                            if (activeHandle != null) {
                                activeHandle = null
                                latestOnDragEnded()
                            }
                        },
                        onDrag = { change, _ ->
                            val handle = activeHandle ?: return@detectDragGestures
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val cur = latestConfig
                            val xFrac = snapSplitFraction((change.position.x / w).coerceIn(0f, 1f))
                            val yFrac = snapSplitFraction((change.position.y / h).coerceIn(0f, 1f))
                            when (handle) {
                                ActiveTapSplitHandle.LEFT -> {
                                    val maxLeft =
                                        (cur.rightSplit - ReaderGestureConfig.MIN_ZONE_SPAN)
                                            .coerceAtMost(ReaderGestureConfig.MAX_FIRST_SPLIT)
                                    val nextLeft = xFrac.coerceIn(ReaderGestureConfig.MIN_ZONE_SPAN, maxLeft)
                                    latestOnUpdateSplits(nextLeft, cur.rightSplit, cur.topSplit, cur.bottomSplit)
                                }
                                ActiveTapSplitHandle.RIGHT -> {
                                    val minRight = cur.leftSplit + ReaderGestureConfig.MIN_ZONE_SPAN
                                    val nextRight = xFrac.coerceIn(minRight, 1f - ReaderGestureConfig.MIN_ZONE_SPAN)
                                    latestOnUpdateSplits(cur.leftSplit, nextRight, cur.topSplit, cur.bottomSplit)
                                }
                                ActiveTapSplitHandle.TOP -> {
                                    val maxTop =
                                        (cur.bottomSplit - ReaderGestureConfig.MIN_ZONE_SPAN)
                                            .coerceAtMost(ReaderGestureConfig.MAX_FIRST_SPLIT)
                                    val nextTop = yFrac.coerceIn(ReaderGestureConfig.MIN_ZONE_SPAN, maxTop)
                                    latestOnUpdateSplits(cur.leftSplit, cur.rightSplit, nextTop, cur.bottomSplit)
                                }
                                ActiveTapSplitHandle.BOTTOM -> {
                                    val minBottom = cur.topSplit + ReaderGestureConfig.MIN_ZONE_SPAN
                                    val nextBottom = yFrac.coerceIn(minBottom, 1f - ReaderGestureConfig.MIN_ZONE_SPAN)
                                    latestOnUpdateSplits(cur.leftSplit, cur.rightSplit, cur.topSplit, nextBottom)
                                }
                            }
                        },
                    )
                },
    ) {
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val leftX = safeConfig.leftSplit * widthPx
        val rightX = safeConfig.rightSplit * widthPx
        val topY = safeConfig.topSplit * heightPx
        val bottomY = safeConfig.bottomSplit * heightPx

        // Visible vertical center between top bar and bottom drawer for clean label & handle placement.
        val visibleTop = topObstructionPx.coerceIn(0f, heightPx * 0.35f)
        val visibleBottom = (heightPx - bottomObstructionPx).coerceIn(visibleTop + 80f, heightPx)
        val visibleCenterY = (visibleTop + visibleBottom) * 0.5f

        val dashEffect = remember(density) { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val colXs = floatArrayOf(0f, leftX, rightX, size.width)
            if (showHorizontalSplits) {
                val rowYs = floatArrayOf(0f, topY, bottomY, size.height)
                for (r in 0..2) {
                    for (c in 0..2) {
                        val action = safeConfig.actionForDisplayCell(r, c, mirrorHorizontal)
                        val tint = tapZoneTintColor(action, chrome)
                        if (tint.alpha > 0f) {
                            drawRect(
                                color = tint,
                                topLeft = Offset(colXs[c], rowYs[r]),
                                size = Size(colXs[c + 1] - colXs[c], rowYs[r + 1] - rowYs[r]),
                            )
                        }
                    }
                }
            } else {
                for (c in 0..2) {
                    val action = safeConfig.actionForDisplayCell(1, c, mirrorHorizontal)
                    val tint = tapZoneTintColor(action, chrome)
                    if (tint.alpha > 0f) {
                        drawRect(
                            color = tint,
                            topLeft = Offset(colXs[c], 0f),
                            size = Size(colXs[c + 1] - colXs[c], size.height),
                        )
                    }
                }
            }

            // Vertical divider lines
            val leftActive = activeHandle == ActiveTapSplitHandle.LEFT
            val rightActive = activeHandle == ActiveTapSplitHandle.RIGHT
            drawLine(
                color = if (leftActive) lineActiveColor else lineBaseColor,
                start = Offset(leftX, 0f),
                end = Offset(leftX, size.height),
                strokeWidth = (if (leftActive) 2.5.dp else 1.5.dp).toPx(),
                pathEffect = if (leftActive) null else dashEffect,
            )
            drawLine(
                color = if (rightActive) lineActiveColor else lineBaseColor,
                start = Offset(rightX, 0f),
                end = Offset(rightX, size.height),
                strokeWidth = (if (rightActive) 2.5.dp else 1.5.dp).toPx(),
                pathEffect = if (rightActive) null else dashEffect,
            )

            // Horizontal divider lines when rows differ
            if (showHorizontalSplits) {
                val topActive = activeHandle == ActiveTapSplitHandle.TOP
                val bottomActive = activeHandle == ActiveTapSplitHandle.BOTTOM
                drawLine(
                    color = if (topActive) lineActiveColor else lineBaseColor,
                    start = Offset(0f, topY),
                    end = Offset(size.width, topY),
                    strokeWidth = (if (topActive) 2.5.dp else 1.5.dp).toPx(),
                    pathEffect = if (topActive) null else dashEffect,
                )
                drawLine(
                    color = if (bottomActive) lineActiveColor else lineBaseColor,
                    start = Offset(0f, bottomY),
                    end = Offset(size.width, bottomY),
                    strokeWidth = (if (bottomActive) 2.5.dp else 1.5.dp).toPx(),
                    pathEffect = if (bottomActive) null else dashEffect,
                )
            }
        }

        // Zone action labels (tap any pill to assign its page action live)
        val colCenters = floatArrayOf(leftX * 0.5f, (leftX + rightX) * 0.5f, (rightX + widthPx) * 0.5f)
        if (showHorizontalSplits) {
            val rowCenters = floatArrayOf(topY * 0.5f, (topY + bottomY) * 0.5f, (bottomY + heightPx) * 0.5f)
            for (r in 0..2) {
                for (c in 0..2) {
                    val action = safeConfig.actionForDisplayCell(r, c, mirrorHorizontal)
                    val targetCells = listOf(displayCellToTapGridCell(r, c, mirrorHorizontal))
                    TapZoneLabelPill(
                        currentAction = action,
                        chrome = chrome,
                        isPrimary = action != ReaderAction.TOGGLE_MENU && action != ReaderAction.NONE,
                        centerX = colCenters[c],
                        centerY = rowCenters[r],
                        onSelectAction = { next ->
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onUpdateCellsAction(targetCells, next)
                        },
                    )
                }
            }
        } else {
            for (c in 0..2) {
                val action = safeConfig.actionForDisplayCell(1, c, mirrorHorizontal)
                val targetCells = displayColumnToTapGridCells(c, mirrorHorizontal)
                TapZoneLabelPill(
                    currentAction = action,
                    chrome = chrome,
                    isPrimary = action != ReaderAction.TOGGLE_MENU && action != ReaderAction.NONE,
                    centerX = colCenters[c],
                    centerY = visibleCenterY,
                    onSelectAction = { next ->
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onUpdateCellsAction(targetCells, next)
                    },
                )
            }
        }

        // Tactile drag handles on vertical splits
        SplitDragHandlePill(
            isVerticalLine = true,
            isActive = activeHandle == ActiveTapSplitHandle.LEFT,
            percentText = "${(safeConfig.leftSplit * 100f).roundToInt()}%",
            chrome = chrome,
            centerX = leftX,
            centerY = visibleCenterY,
        )
        SplitDragHandlePill(
            isVerticalLine = true,
            isActive = activeHandle == ActiveTapSplitHandle.RIGHT,
            percentText = "${(safeConfig.rightSplit * 100f).roundToInt()}%",
            chrome = chrome,
            centerX = rightX,
            centerY = visibleCenterY,
        )

        if (showHorizontalSplits) {
            val centerX = widthPx * 0.5f
            SplitDragHandlePill(
                isVerticalLine = false,
                isActive = activeHandle == ActiveTapSplitHandle.TOP,
                percentText = "${(safeConfig.topSplit * 100f).roundToInt()}%",
                chrome = chrome,
                centerX = centerX,
                centerY = topY,
            )
            SplitDragHandlePill(
                isVerticalLine = false,
                isActive = activeHandle == ActiveTapSplitHandle.BOTTOM,
                percentText = "${(safeConfig.bottomSplit * 100f).roundToInt()}%",
                chrome = chrome,
                centerX = centerX,
                centerY = bottomY,
            )
        }
    }
}

@Composable
private fun TapZoneLabelPill(
    currentAction: ReaderAction,
    chrome: QuietChromeTokens,
    isPrimary: Boolean,
    centerX: Float,
    centerY: Float,
    onSelectAction: (ReaderAction) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val halfW = with(density) { 46.dp.toPx() }
    val halfH = with(density) { 15.dp.toPx() }
    Box(
        modifier =
            Modifier
                .offset { IntOffset((centerX - halfW).roundToInt(), (centerY - halfH).roundToInt()) }
                .size(width = 92.dp, height = 30.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (isPrimary) chrome.surface.copy(alpha = 0.88f) else chrome.surface.copy(alpha = 0.74f),
                    ).border(
                        width = if (menuExpanded) 1.4.dp else 0.9.dp,
                        color =
                            when {
                                menuExpanded -> chrome.accent
                                isPrimary -> chrome.accent.copy(alpha = 0.48f)
                                else -> chrome.border
                            },
                        shape = RoundedCornerShape(999.dp),
                    ).clickable { menuExpanded = true }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = currentAction.localizedShortLabel(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isPrimary) chrome.ink else chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = chrome.surface,
            shape = RoundedCornerShape(14.dp),
        ) {
            ReaderAction.entries.forEach { action ->
                val selected = action == currentAction
                DropdownMenuItem(
                    text = {
                        Text(
                            text = action.localizedLabel(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) chrome.accent else chrome.ink,
                        )
                    },
                    trailingIcon =
                        if (selected) {
                            {
                                Icon(
                                    imageVector = Lucide.Check,
                                    contentDescription = null,
                                    tint = chrome.accent,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        } else {
                            null
                        },
                    onClick = {
                        menuExpanded = false
                        onSelectAction(action)
                    },
                )
            }
        }
    }
}

@Composable
private fun SplitDragHandlePill(
    isVerticalLine: Boolean,
    isActive: Boolean,
    percentText: String,
    chrome: QuietChromeTokens,
    centerX: Float,
    centerY: Float,
) {
    val density = LocalDensity.current
    val pillW = if (isVerticalLine) 12.dp else 40.dp
    val pillH = if (isVerticalLine) 40.dp else 12.dp
    val handleBg by animateColorAsState(
        targetValue = if (isActive) chrome.accent else chrome.surface.copy(alpha = 0.92f),
        animationSpec = tween(140),
        label = "tap_zone_handle_bg",
    )
    val handleBorder by animateColorAsState(
        targetValue = if (isActive) chrome.accent else chrome.accent.copy(alpha = 0.75f),
        animationSpec = tween(140),
        label = "tap_zone_handle_border",
    )
    val halfW = with(density) { (pillW / 2).toPx() }
    val halfH = with(density) { (pillH / 2).toPx() }
    Box(
        modifier =
            Modifier
                .offset { IntOffset((centerX - halfW).roundToInt(), (centerY - halfH).roundToInt()) }
                .size(width = pillW, height = pillH)
                .clip(CircleShape)
                .background(handleBg)
                .border(1.5.dp, handleBorder, CircleShape),
    )
    if (isActive) {
        val badgeW = with(density) { 48.dp.toPx() }
        val badgeH = with(density) { 24.dp.toPx() }
        val offsetY =
            if (isVerticalLine) {
                centerY - halfH - badgeH - with(density) { 8.dp.toPx() }
            } else {
                centerY - halfH - badgeH -
                    with(density) { 6.dp.toPx() }
            }
        Box(
            modifier =
                Modifier
                    .offset { IntOffset((centerX - badgeW / 2f).roundToInt(), offsetY.roundToInt()) }
                    .size(width = 48.dp, height = 24.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(chrome.accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = percentText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = chrome.surface,
                maxLines = 1,
            )
        }
    }
}

/**
 * Top bar banner shown while the live tap-zone overlay is active, replacing the regular reader
 * title bar with a direct shortcut to Gesture Studio ("Need more control? Go to settings") and
 * an optional Done pill when the bottom drawer is minimized during drag adjustment.
 */
@Composable
internal fun ReaderTapZoneControlBanner(
    chrome: QuietChromeTokens,
    showDoneButton: Boolean,
    onOpenGestureStudio: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        QuietGlassSurface(
            chrome = chrome,
            shape = RoundedCornerShape(999.dp),
            color = chrome.surface,
            contentColor = chrome.ink,
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val adapted = chrome.adaptedForQuietGlass()
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(start = 14.dp, end = if (showDoneButton) 6.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenGestureStudio)
                            .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Lucide.SlidersHorizontal,
                        contentDescription = null,
                        tint = adapted.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(UiR.string.reader_tap_zones_more_control),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = adapted.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Lucide.ChevronRight,
                        contentDescription = null,
                        tint = adapted.inkMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (showDoneButton) {
                    Box(
                        modifier =
                            Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(adapted.accent.copy(alpha = 0.16f))
                                .clickable(onClick = onDone)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(UiR.string.action_done),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = adapted.accent,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
