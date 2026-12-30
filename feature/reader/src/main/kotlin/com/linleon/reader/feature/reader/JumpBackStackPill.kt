package com.linleon.reader.feature.reader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietSurface
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private const val STACK_PERCENT_SCALE = 100.0
private const val SWIPE_EXPAND_THRESHOLD_DP = 24f
private const val MAX_PEEK_LAYERS = 2

/** One rendered jump-back pill in the unified return stack. [historyIndex] is null for a standalone search anchor. */
internal data class JumpStackItem(
    val key: String,
    val entry: JumpHistoryEntry,
    val historyIndex: Int?,
)

/**
 * Floating jump-back stack pill. Collapsed mode displays the most recent jump on top with subtle
 * peeking silhouette caps behind it (never nested Liquid Glass); swiping up or tapping the count
 * badge fans out every saved jump vertically so the user can jump to or dismiss any single entry.
 */
@Composable
internal fun JumpBackStackPill(
    items: List<JumpStackItem>,
    expanded: Boolean,
    chrome: QuietChromeTokens,
    alignStart: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectItem: (JumpStackItem) -> Unit,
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
    var dragDeltaY by remember(expanded, items.size) { mutableFloatStateOf(0f) }
    val animatedDragY by animateFloatAsState(
        targetValue = dragDeltaY,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "jump_stack_drag_y",
    )
    val stackAlignment = if (alignStart) Alignment.Start else Alignment.CenterHorizontally
    val boxAlignment = if (alignStart) Alignment.BottomStart else Alignment.BottomCenter
    val canExpand = items.size > 1
    val showExpanded = expanded && canExpand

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
                        dragDeltaY = (dragDeltaY + dragAmount).coerceIn(-swipeThresholdPx * 2.5f, swipeThresholdPx * 2.5f)
                    },
                )
            }
        } else {
            Modifier
        }

    AnimatedContent(
        targetState = showExpanded,
        transitionSpec = {
            if (targetState) {
                (fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 3 }) togetherWith
                    (fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it / 5 })
            } else {
                (fadeIn(tween(160)) + slideInVertically(tween(200)) { -it / 5 }) togetherWith
                    (fadeOut(tween(120)) + slideOutVertically(tween(160)) { it / 3 })
            }.using(SizeTransform(clip = false))
        },
        contentAlignment = boxAlignment,
        modifier = modifier.then(dragModifier),
        label = "jump_back_stack_mode",
    ) { isExpanded ->
        if (isExpanded) {
            // Older entries fan upward above the most recent entry, which stays nearest the thumb.
            val displayItems = items.reversed()
            Column(
                modifier =
                    Modifier
                        .heightIn(max = 264.dp)
                        .verticalScroll(rememberScrollState())
                        .graphicsLayer {
                            translationY = animatedDragY.coerceAtLeast(0f) * 0.45f
                        },
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = stackAlignment,
            ) {
                displayItems.forEachIndexed { displayIdx, item ->
                    val isNewest = displayIdx == displayItems.lastIndex
                    SingleJumpBackPill(
                        item = item,
                        chrome = chrome,
                        stackCount = if (isNewest) items.size else null,
                        isExpandedToggle = isNewest,
                        onToggleExpand = if (isNewest) ({ onExpandedChange(false) }) else null,
                        onClick = {
                            onExpandedChange(false)
                            onSelectItem(item)
                        },
                        onDismiss = { onDismissItem(item) },
                    )
                }
            }
        } else {
            val frontItem = items.first()
            val peekCount = (items.size - 1).coerceIn(0, MAX_PEEK_LAYERS)
            val peekLiftPx = with(density) { 6.dp.toPx() }
            val peekInsetPx = with(density) { 12.dp.toPx() }
            Box(contentAlignment = boxAlignment) {
                for (layer in peekCount downTo 1) {
                    val scaleX = 1f - layer * 0.06f
                    val baseAlpha = if (layer == 1) 0.78f else 0.50f
                    val liftPx = (-layer * peekLiftPx) + (animatedDragY.coerceAtMost(0f) * 0.25f * layer)
                    Box(
                        modifier =
                            Modifier
                                .matchParentSize()
                                .padding(horizontal = with(density) { (peekInsetPx * layer).toDp() })
                                .graphicsLayer {
                                    translationY = liftPx
                                    this.scaleX = scaleX
                                    alpha = baseAlpha
                                }.clip(CircleShape)
                                .background(chrome.surface)
                                .border(1.dp, chrome.borderSubtle, CircleShape),
                    )
                }
                SingleJumpBackPill(
                    item = frontItem,
                    chrome = chrome,
                    stackCount = if (items.size > 1) items.size else null,
                    isExpandedToggle = false,
                    onToggleExpand = if (items.size > 1) ({ onExpandedChange(true) }) else null,
                    onClick = { onSelectItem(frontItem) },
                    onDismiss = onDismissAll,
                    modifier =
                        Modifier.graphicsLayer {
                            translationY = animatedDragY.coerceAtMost(0f) * 0.45f
                        },
                )
            }
        }
    }
}

@Composable
private fun SingleJumpBackPill(
    item: JumpStackItem,
    chrome: QuietChromeTokens,
    stackCount: Int?,
    isExpandedToggle: Boolean,
    onToggleExpand: (() -> Unit)?,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .height(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClick)
                        .padding(start = 12.dp, end = if (stackCount != null) 8.dp else 12.dp),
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
}
