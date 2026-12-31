package com.linleon.reader.feature.reader

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietSurface
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private const val STACK_PERCENT_SCALE = 100.0
private const val SWIPE_EXPAND_THRESHOLD_DP = 24f
private const val DRAG_FULL_TRAVEL_DP = 110f
private const val MAX_PEEK_LAYERS = 2
private const val MAX_ANIMATED_VISIBLE_ITEMS = 5
private val PILL_HEIGHT = 44.dp
private val PILL_GAP = 8.dp
private val PILL_STRIDE = PILL_HEIGHT + PILL_GAP

/** One rendered jump-back pill in the unified return stack. [historyIndex] is null for a standalone search anchor. */
internal data class JumpStackItem(
    val key: String,
    val entry: JumpHistoryEntry,
    val historyIndex: Int?,
)

/**
 * Bottom-up floating jump-back stack pill. Collapsed mode keeps the newest jump at the front with
 * subtle peeking silhouette caps behind it (never nested Liquid Glass). Swiping up or tapping the
 * count badge lifts the topmost (newest) pill straight upward while older entries fan out below it
 * down to the bottom anchor (oldest at the bottom, newest at the top).
 */
@Composable
internal fun JumpBackStackPill(
    items: List<JumpStackItem>,
    expanded: Boolean,
    chrome: QuietChromeTokens,
    alignStart: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectItem: (JumpStackItem) -> Unit,
    onLongPressItem: (JumpStackItem) -> Unit,
    onDismissItem: (JumpStackItem) -> Unit,
    onDismissAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    LaunchedEffect(items.size) {
        if (items.size <= 1 && expanded) {
            onExpandedChange(false)
        }
    }
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { SWIPE_EXPAND_THRESHOLD_DP.dp.toPx() }
    val dragFullTravelPx = with(density) { DRAG_FULL_TRAVEL_DP.dp.toPx() }
    val canExpand = items.size > 1
    val showExpanded = expanded && canExpand
    var dragDeltaY by remember(showExpanded, items.size) { mutableFloatStateOf(0f) }

    val baseTarget = if (showExpanded) 1f else 0f
    val dragOffsetProgress =
        if (canExpand) {
            (-dragDeltaY / dragFullTravelPx).coerceIn(-0.45f, 0.45f)
        } else {
            0f
        }
    val animatedProgress by animateFloatAsState(
        targetValue = (baseTarget + dragOffsetProgress).coerceIn(0f, 1.06f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.82f),
        label = "jump_stack_expand_progress",
    )
    val clampedProgress = animatedProgress.coerceIn(0f, 1f)
    val boxAlignment = if (alignStart) Alignment.BottomStart else Alignment.BottomCenter
    val stackHorizontalAlignment = if (alignStart) Alignment.Start else Alignment.CenterHorizontally

    val dragModifier =
        if (canExpand) {
            Modifier.pointerInput(showExpanded, items.size) {
                detectVerticalDragGestures(
                    onDragStart = { dragDeltaY = 0f },
                    onDragCancel = { dragDeltaY = 0f },
                    onDragEnd = {
                        if (!showExpanded && dragDeltaY <= -swipeThresholdPx) {
                            onExpandedChange(true)
                        } else if (showExpanded && dragDeltaY >= swipeThresholdPx) {
                            onExpandedChange(false)
                        }
                        dragDeltaY = 0f
                    },
                    onVerticalDrag = { _, dragAmount ->
                        dragDeltaY = (dragDeltaY + dragAmount).coerceIn(-dragFullTravelPx, dragFullTravelPx)
                    },
                )
            }
        } else {
            Modifier
        }

    // Fast path for a single jump-back entry: plain pill with zero stack chrome.
    if (!canExpand) {
        val singleItem = items.first()
        Box(modifier = modifier, contentAlignment = boxAlignment) {
            SingleJumpBackPill(
                item = singleItem,
                chrome = chrome,
                stackCount = null,
                isExpandedToggle = false,
                onToggleExpand = null,
                useGlass = true,
                onClick = { onSelectItem(singleItem) },
                onLongClick = { onLongPressItem(singleItem) },
                onDismiss = onDismissAll,
            )
        }
        return
    }

    // When fully expanded with more than 5 items, switch to a scrollable bottom-up column so every entry is reachable.
    val useScrollableColumn = showExpanded && clampedProgress > 0.98f && items.size > MAX_ANIMATED_VISIBLE_ITEMS
    if (useScrollableColumn) {
        Column(
            modifier =
                modifier
                    .then(dragModifier)
                    .heightIn(max = PILL_STRIDE * MAX_ANIMATED_VISIBLE_ITEMS),
            verticalArrangement = Arrangement.spacedBy(PILL_GAP),
            horizontalAlignment = stackHorizontalAlignment,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PILL_GAP),
                horizontalAlignment = stackHorizontalAlignment,
            ) {
                // Bottom-up order: items[0] (newest) is at the top, oldest at the bottom.
                items.forEachIndexed { idx, item ->
                    val isNewest = idx == 0
                    SingleJumpBackPill(
                        item = item,
                        chrome = chrome,
                        stackCount = if (isNewest) items.size else null,
                        isExpandedToggle = isNewest,
                        onToggleExpand = if (isNewest) ({ onExpandedChange(false) }) else null,
                        useGlass = true,
                        onClick = {
                            onExpandedChange(false)
                            onSelectItem(item)
                        },
                        onLongClick = { onLongPressItem(item) },
                        onDismiss = { onDismissItem(item) },
                    )
                }
            }
        }
        return
    }

    val animatedItems = items.take(MAX_ANIMATED_VISIBLE_ITEMS)
    val lastIdx = animatedItems.lastIndex
    val peekLiftPx = with(density) { 6.dp.toPx() }
    val peekInsetStepDp = 12.dp
    val stridePx = with(density) { PILL_STRIDE.toPx() }
    val collapsedExtraHeight = 6.dp * minOf(MAX_PEEK_LAYERS, lastIdx)
    val expandedTotalHeight = PILL_HEIGHT + PILL_STRIDE * lastIdx
    val containerHeight =
        collapsedExtraHeight + PILL_HEIGHT + (expandedTotalHeight - (collapsedExtraHeight + PILL_HEIGHT)) * clampedProgress
    var frontPillWidthPx by remember { mutableIntStateOf(0) }
    val frontPillWidthDp = with(density) { frontPillWidthPx.toDp() }

    Box(
        modifier =
            modifier
                .then(dragModifier)
                .height(containerHeight.coerceAtLeast(PILL_HEIGHT)),
        contentAlignment = boxAlignment,
    ) {
        // Draw oldest first and newest (index 0) last so the topmost pill stays frontmost in z-order.
        for (idx in lastIdx downTo 0) {
            val item = animatedItems[idx]
            val isNewest = idx == 0
            val peekLayer = idx.coerceAtMost(MAX_PEEK_LAYERS)
            val collapsedY = if (isNewest) 0f else -peekLayer * peekLiftPx
            // Bottom-up stack: newest (idx 0) rises all the way to the top; oldest (lastIdx) stays at bottom (y = 0).
            val expandedY = -(lastIdx - idx) * stridePx
            val currentY = collapsedY + (expandedY - collapsedY) * animatedProgress
            val collapsedScaleX = if (isNewest) 1f else (1f - peekLayer * 0.06f)
            val currentScaleX = collapsedScaleX + (1f - collapsedScaleX) * clampedProgress
            val capAlpha =
                when {
                    isNewest -> 0f
                    else -> ((if (peekLayer == 1) 0.78f else 0.50f) * (1f - ((clampedProgress - 0.12f) / 0.35f).coerceIn(0f, 1f)))
                }
            val pillAlpha =
                if (isNewest) {
                    1f
                } else {
                    ((clampedProgress - 0.18f) / 0.42f).coerceIn(0f, 1f)
                }
            val allowGlass = isNewest || clampedProgress > 0.48f

            // Non-overlapping peeking silhouette cap when collapsed (avoids stacking live Liquid Glass).
            if (!isNewest && capAlpha > 0.02f) {
                val capWidthDp =
                    (frontPillWidthDp - peekInsetStepDp * 2 * peekLayer * (1f - clampedProgress))
                        .coerceAtLeast(120.dp)
                Box(
                    modifier =
                        Modifier
                            .zIndex(animatedItems.size - idx - 0.5f)
                            .height(PILL_HEIGHT)
                            .then(if (frontPillWidthPx > 0) Modifier.width(capWidthDp) else Modifier.defaultMinSize(minWidth = 148.dp))
                            .graphicsLayer {
                                translationY = currentY
                                scaleX = currentScaleX
                                alpha = capAlpha
                            }.clip(CircleShape)
                            .background(chrome.surface)
                            .border(1.dp, chrome.borderSubtle, CircleShape),
                )
            }

            if (isNewest || pillAlpha > 0.02f) {
                SingleJumpBackPill(
                    item = item,
                    chrome = chrome,
                    stackCount = if (isNewest) items.size else null,
                    isExpandedToggle = isNewest && showExpanded,
                    onToggleExpand = if (isNewest) ({ onExpandedChange(!showExpanded) }) else null,
                    useGlass = allowGlass,
                    onClick = {
                        if (isNewest && !showExpanded) {
                            onSelectItem(item)
                        } else {
                            onExpandedChange(false)
                            onSelectItem(item)
                        }
                    },
                    onLongClick = { onLongPressItem(item) },
                    onDismiss = {
                        if (isNewest && !showExpanded) {
                            onDismissAll()
                        } else {
                            onDismissItem(item)
                        }
                    },
                    modifier =
                        Modifier
                            .zIndex((animatedItems.size - idx).toFloat())
                            .then(
                                if (isNewest) {
                                    Modifier.onSizeChanged { frontPillWidthPx = it.width }
                                } else {
                                    Modifier
                                },
                            ).graphicsLayer {
                                translationY = currentY
                                scaleX = if (isNewest) 1f else currentScaleX
                                alpha = pillAlpha
                            },
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SingleJumpBackPill(
    item: JumpStackItem,
    chrome: QuietChromeTokens,
    stackCount: Int?,
    isExpandedToggle: Boolean,
    onToggleExpand: (() -> Unit)?,
    useGlass: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val entry = item.entry
    val originPct = (entry.progression * STACK_PERCENT_SCALE).roundToInt().coerceIn(0, 100)
    val label =
        when {
            entry.kind == JumpOriginKind.SEARCH ->
                stringResource(UiR.string.reader_search_return_origin_pct, originPct)
            entry.pageNumber != null ->
                stringResource(UiR.string.reader_jump_back_page, entry.pageNumber)
            else ->
                stringResource(UiR.string.reader_jump_back_pct, originPct)
        }
    val expandDesc =
        stringResource(
            if (isExpandedToggle) UiR.string.reader_jump_back_collapse else UiR.string.reader_jump_back_expand,
        )

    val rowContent: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .height(PILL_HEIGHT)
                        .clip(CircleShape)
                        .combinedClickable(
                            onClick = onClick,
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onLongClick()
                            },
                        ).padding(start = 12.dp, end = if (stackCount != null) 8.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (entry.kind == JumpOriginKind.SEARCH) {
                    CrosshairTargetIcon(
                        tint = chrome.accent,
                        modifier = Modifier.size(14.dp),
                    )
                } else {
                    Icon(
                        imageVector = Lucide.ArrowLeft,
                        contentDescription = null,
                        tint = chrome.accent,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.accent,
                    maxLines = 1,
                )
            }
            if (stackCount != null && onToggleExpand != null) {
                Row(
                    modifier =
                        Modifier
                            .defaultMinSize(minWidth = 36.dp, minHeight = 32.dp)
                            .clip(CircleShape)
                            .background(chrome.accent.copy(alpha = 0.14f))
                            .clickable(onClick = onToggleExpand)
                            .semantics { contentDescription = expandDesc }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "$stackCount",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = chrome.accent,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = if (isExpandedToggle) Lucide.ChevronDown else Lucide.ChevronUp,
                        contentDescription = null,
                        tint = chrome.accent,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = stringResource(UiR.string.reader_jump_back_dismiss),
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }

    if (useGlass) {
        QuietSurface(
            role = QuietMaterialRole.CHROME_BAR,
            chrome = chrome,
            shape = CircleShape,
            color = chrome.surface.copy(alpha = 0.96f),
            contentColor = chrome.ink,
            shadowElevation = 6.dp,
            useThemeAppearance = true,
            modifier = modifier,
        ) {
            rowContent()
        }
    } else {
        Box(
            modifier =
                modifier
                    .clip(CircleShape)
                    .background(chrome.surface.copy(alpha = 0.92f))
                    .border(1.dp, chrome.borderSubtle, CircleShape),
        ) {
            rowContent()
        }
    }
}

/**
 * Preview modal opened by long-pressing any jump-back pill, showing chapter/position metadata,
 * an excerpt from the saved locator when available, Close Preview on the left, and Go To on the right.
 */
@Composable
internal fun JumpPreviewDialog(
    item: JumpStackItem,
    chrome: QuietChromeTokens,
    onClosePreview: () -> Unit,
    onGoTo: () -> Unit,
) {
    val entry = item.entry
    val originPct = (entry.progression * STACK_PERCENT_SCALE).roundToInt().coerceIn(0, 100)
    val badgeLabel =
        if (entry.pageNumber != null) {
            stringResource(UiR.string.reader_jump_back_page, entry.pageNumber)
        } else {
            "$originPct%"
        }
    val headerTitle =
        entry.chapterTitle.trim().ifEmpty {
            if (entry.kind == JumpOriginKind.SEARCH) {
                stringResource(UiR.string.reader_search_return_origin_pct, originPct)
            } else {
                stringResource(UiR.string.reader_jump_back_pct, originPct)
            }
        }
    val excerpt =
        remember(entry.locator) {
            buildString {
                entry.locator.textBefore
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { append(it.takeLast(60)).append(' ') }
                entry.locator.highlightText
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { append(it) }
                entry.locator.textAfter
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let {
                        if (isNotEmpty()) append(' ')
                        append(it.take(80))
                    }
            }.replace(Regex("\\s+"), " ")
                .trim()
        }

    QuietModalDialog(
        onDismissRequest = onClosePreview,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
    ) {
        val adapted = chrome.adaptedForQuietGlass()
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                if (entry.kind == JumpOriginKind.SEARCH) {
                    CrosshairTargetIcon(
                        tint = adapted.accent,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = Lucide.ArrowLeft,
                        contentDescription = null,
                        tint = adapted.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = adapted.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = adapted.accent,
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .background(adapted.accentSoft)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = adapted.borderSubtle)
            Text(
                text = excerpt.ifEmpty { stringResource(UiR.string.reader_jump_preview_no_excerpt) },
                style = MaterialTheme.typography.bodyMedium,
                color = if (excerpt.isNotEmpty()) adapted.ink else adapted.inkMuted,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
            )
            HorizontalDivider(thickness = 1.dp, color = adapted.borderSubtle)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onClosePreview) {
                    Text(
                        text = stringResource(UiR.string.reader_jump_preview_close),
                        color = adapted.inkMuted,
                    )
                }
                Button(
                    onClick = onGoTo,
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = adapted.accent,
                            contentColor = adapted.surface,
                        ),
                ) {
                    Text(text = stringResource(UiR.string.reader_jump_preview_go_to))
                }
            }
        }
    }
}
