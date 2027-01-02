package com.linleon.reader.feature.reader

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Hand
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.MoveHorizontal
import com.composables.icons.lucide.PanelTop
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Sun
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietPopupMenu
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.localizedShortLabel
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.ReaderGestureConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private enum class EdgeCalloutKey {
    TOP_GUARD,
    LEFT_EDGE,
    RIGHT_EDGE,
    EDGE_WIDTH,
}

/**
 * Interactive visual schematic card for Edge Drags & Top OS Guard in Gesture Studio.
 * Follows the phone-frame + Bézier leader-line callout language of [ReaderLayoutStudioScreen],
 * and plays live hand/gesture animations inside the miniature screen for whichever edge
 * control the user selects or adjusts.
 */
@Composable
internal fun EdgeDragCalloutCard(
    config: ReaderGestureConfig,
    chrome: QuietChromeTokens,
    onSelectLeft: (EdgeDragAction) -> Unit,
    onSelectRight: (EdgeDragAction) -> Unit,
    onWidthChange: (Int) -> Unit,
    onTopGuardChange: (Int) -> Unit,
    onResetEdgeDrags: () -> Unit,
) {
    var focused by remember {
        mutableStateOf(
            when {
                config.leftEdgeDrag != EdgeDragAction.NONE -> EdgeCalloutKey.LEFT_EDGE
                config.rightEdgeDrag != EdgeDragAction.NONE -> EdgeCalloutKey.RIGHT_EDGE
                else -> EdgeCalloutKey.TOP_GUARD
            },
        )
    }
    var isUserDragging by remember { mutableStateOf(false) }

    var cardOrigin by remember { mutableStateOf(Offset.Zero) }
    val previewBounds = remember { mutableStateMapOf<EdgeCalloutKey, Rect>() }
    val controlBounds = remember { mutableStateMapOf<EdgeCalloutKey, Rect>() }

    QuietGroupCard(
        chrome = chrome,
        horizontalPadding = 14.dp,
        verticalPadding = 14.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.gesture_section_edge_drags),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                )
                Text(
                    text = stringResource(UiR.string.gesture_edge_callout_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
            if (!config.hasDefaultEdgeDrags()) {
                TextButton(onClick = onResetEdgeDrags) {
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

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.gesture_edge_strip_width),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (focused == EdgeCalloutKey.EDGE_WIDTH) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (focused == EdgeCalloutKey.EDGE_WIDTH) chrome.accent else chrome.ink,
                )
                Text(
                    text = "${config.edgeStripWidthDp} dp",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused == EdgeCalloutKey.EDGE_WIDTH) chrome.accent else chrome.inkMuted,
                )
            }
            val widthRange =
                ReaderGestureConfig.MIN_EDGE_STRIP_DP.toFloat()..ReaderGestureConfig.MAX_EDGE_STRIP_DP.toFloat()
            QuietThinSlider(
                value = config.edgeStripWidthDp.toFloat(),
                valueRange = widthRange,
                onDragStateChange = { dragging ->
                    isUserDragging = dragging
                    if (dragging) focused = EdgeCalloutKey.EDGE_WIDTH
                },
                onValueChange = {
                    focused = EdgeCalloutKey.EDGE_WIDTH
                    onWidthChange(it.roundToInt())
                },
                chrome = chrome,
            )
        }

        QuietHairlineDivider(chrome)

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        cardOrigin = coords.positionInRoot()
                    },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                EdgeDragPhoneSchematic(
                    config = config,
                    focused = focused,
                    isUserDragging = isUserDragging,
                    chrome = chrome,
                    onFocus = { focused = it },
                    onRegionBounds = { key, rect -> previewBounds[key] = rect },
                    modifier = Modifier.width(114.dp),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    EdgeCalloutTopGuardDropdownPill(
                        label = stringResource(UiR.string.gesture_edge_short_top_guard),
                        selectedDp = config.topEdgeGuardDp,
                        focused = focused == EdgeCalloutKey.TOP_GUARD,
                        chrome = chrome,
                        onFocus = { focused = EdgeCalloutKey.TOP_GUARD },
                        onSelect = { guardDp ->
                            focused = EdgeCalloutKey.TOP_GUARD
                            onTopGuardChange(guardDp)
                        },
                        modifier =
                            Modifier.onGloballyPositioned { coords ->
                                controlBounds[EdgeCalloutKey.TOP_GUARD] = coords.unclippedBoundsInRoot()
                            },
                    )

                    EdgeCalloutDropdownPill(
                        label = stringResource(UiR.string.gesture_edge_short_left),
                        selected = config.leftEdgeDrag,
                        focused = focused == EdgeCalloutKey.LEFT_EDGE,
                        chrome = chrome,
                        onFocus = { focused = EdgeCalloutKey.LEFT_EDGE },
                        onSelect = { action ->
                            focused = EdgeCalloutKey.LEFT_EDGE
                            onSelectLeft(action)
                        },
                        modifier =
                            Modifier.onGloballyPositioned { coords ->
                                controlBounds[EdgeCalloutKey.LEFT_EDGE] = coords.unclippedBoundsInRoot()
                            },
                    )

                    EdgeCalloutDropdownPill(
                        label = stringResource(UiR.string.gesture_edge_short_right),
                        selected = config.rightEdgeDrag,
                        focused = focused == EdgeCalloutKey.RIGHT_EDGE,
                        chrome = chrome,
                        onFocus = { focused = EdgeCalloutKey.RIGHT_EDGE },
                        onSelect = { action ->
                            focused = EdgeCalloutKey.RIGHT_EDGE
                            onSelectRight(action)
                        },
                        modifier =
                            Modifier.onGloballyPositioned { coords ->
                                controlBounds[EdgeCalloutKey.RIGHT_EDGE] = coords.unclippedBoundsInRoot()
                            },
                    )
                }
            }

            EdgeCalloutLeaderLinesOverlay(
                config = config,
                focused = focused,
                cardOrigin = cardOrigin,
                previewBounds = previewBounds,
                controlBounds = controlBounds,
                chrome = chrome,
                modifier = Modifier.matchParentSize(),
            )
        }

        EdgeDragDescriptionBanner(
            config = config,
            focused = focused,
            chrome = chrome,
        )
    }
}

private const val EDGE_SLIDE_CYCLE_SECONDS = 4.6f
private const val TOP_GUARD_PULL_CYCLE_SECONDS = 3.8f
private const val WIDTH_PULSE_CYCLE_SECONDS = 2.4f

@Composable
private fun EdgeDragPhoneSchematic(
    config: ReaderGestureConfig,
    focused: EdgeCalloutKey,
    isUserDragging: Boolean,
    chrome: QuietChromeTokens,
    onFocus: (EdgeCalloutKey) -> Unit,
    onRegionBounds: (EdgeCalloutKey, Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Wall-clock frame loop intentionally ignores system Animator Duration Scale
    // so the demo plays at a calm, readable pace even when system animations are sped up (e.g. 0.5x),
    // and pauses immediately whenever the user is dragging a slider.
    var elapsedSeconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isUserDragging) {
        if (isUserDragging) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val deltaSec = ((frameNanos - lastNanos).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
                    elapsedSeconds += deltaSec
                }
                lastNanos = frameNanos
            }
        }
    }

    val slidePhase =
        (1f - cos(2.0 * PI * (elapsedSeconds / EDGE_SLIDE_CYCLE_SECONDS))).toFloat() * 0.5f
    val pullPhase = (elapsedSeconds % TOP_GUARD_PULL_CYCLE_SECONDS) / TOP_GUARD_PULL_CYCLE_SECONDS
    val widthPulse =
        if (isUserDragging) {
            1f
        } else {
            0.45f + 0.55f * ((1f - cos(2.0 * PI * (elapsedSeconds / WIDTH_PULSE_CYCLE_SECONDS))).toFloat() * 0.5f)
        }

    val widthFrac =
        (
            (config.edgeStripWidthDp - ReaderGestureConfig.MIN_EDGE_STRIP_DP).toFloat() /
                (ReaderGestureConfig.MAX_EDGE_STRIP_DP - ReaderGestureConfig.MIN_EDGE_STRIP_DP).coerceAtLeast(1)
        ).coerceIn(0f, 1f)
    val stripWidthDp by animateDpAsState(
        targetValue = (11f + widthFrac * 15f).dp,
        label = "strip width dp",
    )

    val guardFrac =
        (config.topEdgeGuardDp.toFloat() / ReaderGestureConfig.MAX_TOP_GUARD_DP.coerceAtLeast(1))
            .coerceIn(0f, 1f)
    val guardHeightDp by animateDpAsState(
        targetValue = if (config.topEdgeGuardDp == 0) 6.dp else (12f + guardFrac * 18f).dp,
        label = "guard height dp",
    )

    val activeEdgeAction =
        when (focused) {
            EdgeCalloutKey.LEFT_EDGE -> config.leftEdgeDrag
            EdgeCalloutKey.RIGHT_EDGE -> config.rightEdgeDrag
            else -> EdgeDragAction.NONE
        }

    // Smooth ease-in-out curve for notification shade pull-down:
    // 0.00..0.15 pause at top -> 0.15..0.55 pull down -> 0.55..0.82 hold shade open -> 0.82..1.00 fade/retract
    val shadePull =
        when {
            pullPhase < 0.15f -> 0f
            pullPhase < 0.55f -> {
                val t = (pullPhase - 0.15f) / 0.40f
                t * t * (3f - 2f * t)
            }
            pullPhase < 0.82f -> 1f
            else -> {
                val t = (pullPhase - 0.82f) / 0.18f
                1f - t * t * (3f - 2f * t)
            }
        }

    val shellShape = RoundedCornerShape(18.dp)
    val screenShape = RoundedCornerShape(13.dp)
    val miniLineHeightStyle =
        LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        )
    val miniPlatformStyle = PlatformTextStyle(includeFontPadding = false)

    Box(
        modifier =
            modifier
                .height(214.dp)
                .clip(shellShape)
                .background(if (chrome.isDark) Color(0xFF0E0F12) else Color(0xFF2B2824))
                .border(1.dp, chrome.border, shellShape)
                .padding(5.dp),
    ) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(screenShape)
                    .background(chrome.bg),
        ) {
            val screenH = maxHeight
            val screenW = maxWidth

            // 1. Background miniature book page lines (reacts to FONT_SIZE, BRIGHTNESS, EXTRA_DIM)
            val fontScaleBoost =
                if ((focused == EdgeCalloutKey.LEFT_EDGE || focused == EdgeCalloutKey.RIGHT_EDGE) &&
                    activeEdgeAction == EdgeDragAction.FONT_SIZE
                ) {
                    0.75f + (1f - slidePhase) * 0.65f
                } else {
                    1f
                }
            val lineColor = chrome.ink.copy(alpha = 0.15f)
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(
                            top = (guardHeightDp + 16.dp).coerceAtMost(48.dp),
                            bottom = 14.dp,
                            start = (stripWidthDp + 5.dp).coerceAtMost(32.dp),
                            end = (stripWidthDp + 5.dp).coerceAtMost(32.dp),
                        ),
                verticalArrangement = Arrangement.spacedBy((6.5f * fontScaleBoost).dp, Alignment.CenterVertically),
            ) {
                val lineH = (3.8f * fontScaleBoost).dp.coerceIn(2.8.dp, 6.2.dp)
                val widths = listOf(0.92f, 0.78f, 0.88f, 0.95f, 0.68f, 0.84f, 0.56f)
                widths.forEach { w ->
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth(w)
                                .height(lineH)
                                .clip(CircleShape)
                                .background(lineColor),
                    )
                }
            }

            // Live brightness / extra-dim visual tint over the mini paper
            if ((focused == EdgeCalloutKey.LEFT_EDGE || focused == EdgeCalloutKey.RIGHT_EDGE) &&
                activeEdgeAction == EdgeDragAction.BRIGHTNESS
            ) {
                val brightLevel = 1f - slidePhase // high when hand moves up
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = brightLevel * 0.14f)),
                )
            } else if ((focused == EdgeCalloutKey.LEFT_EDGE || focused == EdgeCalloutKey.RIGHT_EDGE) &&
                activeEdgeAction == EdgeDragAction.EXTRA_DIM
            ) {
                val dimLevel = slidePhase // darker when hand moves down
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = dimLevel * 0.36f)),
                )
            }

            // 2. Status bar text at top
            Row(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(12.dp)
                        .padding(horizontal = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "9:41", // i18n-ignore
                    style =
                        TextStyle(
                            fontSize = 5.5.sp,
                            lineHeight = 5.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            platformStyle = miniPlatformStyle,
                            lineHeightStyle = miniLineHeightStyle,
                        ),
                    color = chrome.ink.copy(alpha = 0.72f),
                    maxLines = 1,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(3.5.dp).clip(CircleShape).background(chrome.ink.copy(alpha = 0.65f)))
                    Box(
                        Modifier
                            .size(width = 8.dp, height = 4.dp)
                            .clip(RoundedCornerShape(1.5.dp))
                            .border(0.6.dp, chrome.ink.copy(alpha = 0.65f), RoundedCornerShape(1.5.dp))
                            .padding(1.dp),
                    ) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(0.75f).background(chrome.ink.copy(alpha = 0.65f)))
                    }
                }
            }

            // 3. Top OS Guard Zone
            val topGuardFocused = focused == EdgeCalloutKey.TOP_GUARD
            val topGuardActive = config.topEdgeGuardDp > 0
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(guardHeightDp)
                        .background(
                            when {
                                topGuardFocused && topGuardActive -> chrome.accent.copy(alpha = 0.28f)
                                topGuardActive -> chrome.accent.copy(alpha = 0.14f)
                                else -> Color.Transparent
                            },
                        ).clickable { onFocus(EdgeCalloutKey.TOP_GUARD) }
                        .onGloballyPositioned { coords ->
                            onRegionBounds(EdgeCalloutKey.TOP_GUARD, coords.unclippedBoundsInRoot())
                        },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val lineColorGuard =
                        when {
                            topGuardFocused -> chrome.accent
                            topGuardActive -> chrome.accent.copy(alpha = 0.65f)
                            else -> chrome.inkMuted.copy(alpha = 0.45f)
                        }
                    drawLine(
                        color = lineColorGuard,
                        start = Offset(0f, size.height - 1f),
                        end = Offset(size.width, size.height - 1f),
                        strokeWidth = if (topGuardFocused) 2.2f else 1.4f,
                        pathEffect =
                            if (topGuardActive) null else PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                    )
                }
            }

            // 4. Left & Right Edge Slide Strips (below top guard)
            val stripTopPad = guardHeightDp + 3.dp
            val stripBottomPad = 8.dp
            EdgeStripRegion(
                action = config.leftEdgeDrag,
                stripWidth = stripWidthDp,
                isFocused = focused == EdgeCalloutKey.LEFT_EDGE,
                isWidthFocused = focused == EdgeCalloutKey.EDGE_WIDTH,
                widthPulse = widthPulse,
                isLeft = true,
                chrome = chrome,
                onClick = { onFocus(EdgeCalloutKey.LEFT_EDGE) },
                modifier =
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .padding(top = stripTopPad, bottom = stripBottomPad)
                        .onGloballyPositioned { coords ->
                            onRegionBounds(EdgeCalloutKey.LEFT_EDGE, coords.unclippedBoundsInRoot())
                        },
            )

            EdgeStripRegion(
                action = config.rightEdgeDrag,
                stripWidth = stripWidthDp,
                isFocused = focused == EdgeCalloutKey.RIGHT_EDGE,
                isWidthFocused = focused == EdgeCalloutKey.EDGE_WIDTH,
                widthPulse = widthPulse,
                isLeft = false,
                chrome = chrome,
                onClick = { onFocus(EdgeCalloutKey.RIGHT_EDGE) },
                modifier =
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(top = stripTopPad, bottom = stripBottomPad)
                        .onGloballyPositioned { coords ->
                            val rect = coords.unclippedBoundsInRoot()
                            onRegionBounds(EdgeCalloutKey.RIGHT_EDGE, rect)
                            // Anchor the width callout leader line cleanly to the lower portion of the right strip.
                            val lowerHalf =
                                Rect(
                                    left = rect.left,
                                    top = rect.top + rect.height * 0.65f,
                                    right = rect.right,
                                    bottom = rect.bottom,
                                )
                            onRegionBounds(EdgeCalloutKey.EDGE_WIDTH, lowerHalf)
                        },
            )

            // 5. Live Animated Mini Action Feedback Pill (for LEFT_EDGE / RIGHT_EDGE)
            if ((focused == EdgeCalloutKey.LEFT_EDGE || focused == EdgeCalloutKey.RIGHT_EDGE) &&
                activeEdgeAction != EdgeDragAction.NONE
            ) {
                val level = 1f - slidePhase // up = higher
                EdgeActionMiniHud(
                    action = activeEdgeAction,
                    level = level,
                    chrome = chrome,
                    modifier =
                        Modifier
                            .align(Alignment.Center)
                            .offset(x = if (focused == EdgeCalloutKey.LEFT_EDGE) 10.dp else (-10).dp),
                )
            }

            // 6. Live Animated System Notification Shade (when TOP_GUARD is focused and not dragging)
            if (focused == EdgeCalloutKey.TOP_GUARD && !isUserDragging) {
                if (config.topEdgeGuardDp > 0) {
                    val shadeMaxH = screenH * 0.48f
                    val shadeH = shadeMaxH * shadePull
                    if (shadeH > 2.dp) {
                        MiniNotificationShade(
                            chrome = chrome,
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(shadeH),
                        )
                    }
                }
                // Animated hand pulling down from the top edge
                val handTop = 2.dp + (screenH * 0.42f) * shadePull
                val handAlpha =
                    when {
                        pullPhase < 0.08f -> pullPhase / 0.08f
                        pullPhase > 0.88f -> (1f - pullPhase) / 0.12f
                        else -> 1f
                    }.coerceIn(0f, 1f)
                AnimatedGestureHand(
                    chrome = chrome,
                    active = config.topEdgeGuardDp > 0,
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .offset(x = 4.dp, y = handTop)
                            .alpha(handAlpha),
                )
            }

            // 7. Live Animated Sliding Hand along Left or Right Edge
            if (focused == EdgeCalloutKey.LEFT_EDGE || focused == EdgeCalloutKey.RIGHT_EDGE) {
                val isLeft = focused == EdgeCalloutKey.LEFT_EDGE
                val trackTop = stripTopPad + 14.dp
                val trackBottom = (screenH - stripBottomPad - 34.dp).coerceAtLeast(trackTop + 20.dp)
                val handY = trackTop + (trackBottom - trackTop) * slidePhase
                val handX =
                    if (isLeft) {
                        (stripWidthDp * 0.45f).coerceAtLeast(3.dp)
                    } else {
                        (screenW - stripWidthDp * 0.45f - 22.dp).coerceAtMost(screenW - 22.dp)
                    }

                // Vertical motion trail inside the active edge strip
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx =
                        if (isLeft) {
                            (stripWidthDp.toPx() * 0.5f).coerceAtLeast(6f)
                        } else {
                            size.width - (stripWidthDp.toPx() * 0.5f).coerceAtLeast(6f)
                        }
                    val topY = trackTop.toPx() + 6f
                    val botY = trackBottom.toPx() + 14f
                    drawLine(
                        color = chrome.accent.copy(alpha = 0.55f),
                        start = Offset(cx, topY),
                        end = Offset(cx, botY),
                        strokeWidth = 2.2f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f),
                    )
                }

                AnimatedGestureHand(
                    chrome = chrome,
                    active = activeEdgeAction != EdgeDragAction.NONE,
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .offset(x = handX, y = handY),
                )
            }
        }
    }
}

@Composable
private fun EdgeStripRegion(
    action: EdgeDragAction,
    stripWidth: Dp,
    isFocused: Boolean,
    isWidthFocused: Boolean,
    widthPulse: Float,
    isLeft: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = action != EdgeDragAction.NONE
    val fillAlpha =
        when {
            isWidthFocused -> 0.18f + 0.16f * widthPulse
            isFocused && enabled -> 0.30f
            isFocused -> 0.14f
            enabled -> 0.16f
            else -> 0.04f
        }
    val strokeAlpha =
        when {
            isWidthFocused -> 0.55f + 0.45f * widthPulse
            isFocused -> 0.95f
            enabled -> 0.55f
            else -> 0.25f
        }
    val strokeColor = if (enabled || isFocused || isWidthFocused) chrome.accent else chrome.inkMuted
    val shape =
        if (isLeft) {
            RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)
        } else {
            RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)
        }

    Box(
        modifier =
            modifier
                .width(stripWidth)
                .clip(shape)
                .background(strokeColor.copy(alpha = fillAlpha))
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val edgeX = if (isLeft) size.width - 1f else 1f
            drawLine(
                color = strokeColor.copy(alpha = strokeAlpha),
                start = Offset(edgeX, 4f),
                end = Offset(edgeX, size.height - 4f),
                strokeWidth = if (isFocused || isWidthFocused) 2.4f else 1.4f,
                cap = StrokeCap.Round,
                pathEffect =
                    if (enabled || isWidthFocused) null else PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f),
            )
            if (isWidthFocused) {
                val midY = size.height * 0.5f
                val pad = 3f
                drawLine(
                    color = chrome.accent,
                    start = Offset(pad, midY),
                    end = Offset(size.width - pad, midY),
                    strokeWidth = 2f,
                    cap = StrokeCap.Round,
                )
            }
        }
        if (!isFocused) {
            val icon = action.pickerIcon()
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = chrome.accent.copy(alpha = 0.9f),
                    modifier = Modifier.size(9.dp),
                )
            }
        }
    }
}

@Composable
private fun AnimatedGestureHand(
    chrome: QuietChromeTokens,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val tint = if (active) chrome.accent else chrome.inkMuted
    Box(
        modifier = modifier.size(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Soft touch-point ripple halo
        Box(
            modifier =
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.24f))
                    .border(1.dp, tint.copy(alpha = 0.65f), CircleShape),
        )
        Box(
            modifier =
                Modifier
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(chrome.surface.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Lucide.Hand,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(10.dp),
            )
        }
    }
}

@Composable
private fun EdgeActionMiniHud(
    action: EdgeDragAction,
    level: Float,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val clamped = level.coerceIn(0.15f, 0.95f)
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(chrome.card.copy(alpha = chrome.card.alpha * 0.92f))
                .border(0.75.dp, chrome.accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .padding(horizontal = 5.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        when (action) {
            EdgeDragAction.BRIGHTNESS -> {
                Icon(Lucide.Sun, contentDescription = null, tint = chrome.accent, modifier = Modifier.size(9.dp))
                MiniVerticalMeter(level = clamped, chrome = chrome)
            }
            EdgeDragAction.EXTRA_DIM -> {
                Icon(Lucide.Moon, contentDescription = null, tint = chrome.accent, modifier = Modifier.size(9.dp))
                MiniVerticalMeter(level = 1f - clamped + 0.15f, chrome = chrome)
            }
            EdgeDragAction.FONT_SIZE -> {
                Text(
                    text = "Aa", // i18n-ignore
                    fontSize = (7f + clamped * 4f).sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = chrome.accent,
                )
            }
            EdgeDragAction.NONE -> Unit
        }
    }
}

@Composable
private fun MiniVerticalMeter(
    level: Float,
    chrome: QuietChromeTokens,
) {
    Box(
        modifier =
            Modifier
                .width(4.dp)
                .height(22.dp)
                .clip(CircleShape)
                .background(chrome.inkMuted.copy(alpha = 0.22f)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(level.coerceIn(0.12f, 1f))
                    .clip(CircleShape)
                    .background(chrome.accent),
        )
    }
}

@Composable
private fun MiniNotificationShade(
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val shadeShape = RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp)
    Column(
        modifier =
            modifier
                .clip(shadeShape)
                .background(if (chrome.isDark) Color(0xEE1A1C20) else Color(0xEE2B2A28))
                .border(0.75.dp, chrome.accent.copy(alpha = 0.55f), shadeShape)
                .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Mini quick-settings row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(4) { idx ->
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (idx < 2) {
                                    chrome.accent.copy(alpha = 0.85f)
                                } else {
                                    Color.White.copy(alpha = 0.16f)
                                },
                            ),
                )
            }
        }
        // Mini notification card
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.White.copy(alpha = 0.11f))
                    .padding(horizontal = 5.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(0.55f)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.65f)),
            )
            Box(
                Modifier
                    .fillMaxWidth(0.85f)
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.35f)),
            )
        }
        // Bottom shade pull handle
        Box(
            modifier =
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 20.dp, height = 2.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.45f)),
        )
    }
}

private val TOP_GUARD_PRESETS_DP = listOf(0, 1, 2, 5, 8, 10, 15, 20, 40, 80)

@Composable
private fun EdgeCalloutTopGuardDropdownPill(
    label: String,
    selectedDp: Int,
    focused: Boolean,
    chrome: QuietChromeTokens,
    onFocus: () -> Unit,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val active = selectedDp > 0
    val offLabel = stringResource(UiR.string.label_off)
    val valueText = if (selectedDp == 0) offLabel else "$selectedDp dp"
    val options = remember(selectedDp) { (TOP_GUARD_PRESETS_DP + selectedDp).distinct().sorted() }

    val bgColor by animateColorAsState(
        targetValue =
            when {
                focused -> chrome.accentSoft
                active -> chrome.card.copy(alpha = chrome.card.alpha * 0.85f)
                else -> chrome.card.copy(alpha = chrome.card.alpha * 0.5f)
            },
        label = "edge guard dropdown bg",
    )
    val borderColor by animateColorAsState(
        targetValue =
            when {
                focused -> chrome.accent
                active -> chrome.accent.copy(alpha = 0.38f)
                else -> chrome.border
            },
        label = "edge guard dropdown border",
    )
    val dotColor by animateColorAsState(
        targetValue = if (focused || active) chrome.accent else chrome.inkMuted.copy(alpha = 0.4f),
        label = "edge guard dropdown dot",
    )

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bgColor)
                    .border(if (focused) 1.25.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
                    .clickable {
                        onFocus()
                        expanded = true
                    }.padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (focused || active) chrome.ink else chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (focused || active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) chrome.accent else chrome.inkMuted,
                    maxLines = 1,
                )
                Icon(
                    imageVector = Lucide.ChevronDown,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = chrome.inkMuted,
                )
            }
        }

        QuietPopupMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            chrome = chrome,
        ) {
            for (optionDp in options) {
                val isSelected = optionDp == selectedDp
                val optionLabel = if (optionDp == 0) offLabel else "$optionDp dp"
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = if (optionDp == 0) Lucide.Ban else Lucide.PanelTop,
                            contentDescription = null,
                            modifier = Modifier.size(if (optionDp == 0) 15.dp else 16.dp),
                            tint = if (isSelected) chrome.accent else chrome.inkMuted,
                        )
                    },
                    text = {
                        Text(
                            text = optionLabel,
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
                        onSelect(optionDp)
                    },
                )
            }
        }
    }
}

@Composable
private fun EdgeCalloutDropdownPill(
    label: String,
    selected: EdgeDragAction,
    focused: Boolean,
    chrome: QuietChromeTokens,
    onFocus: () -> Unit,
    onSelect: (EdgeDragAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val active = selected != EdgeDragAction.NONE
    val selectedIcon = selected.pickerIcon()

    val bgColor by animateColorAsState(
        targetValue =
            when {
                focused -> chrome.accentSoft
                active -> chrome.card.copy(alpha = chrome.card.alpha * 0.85f)
                else -> chrome.card.copy(alpha = chrome.card.alpha * 0.5f)
            },
        label = "edge dropdown bg",
    )
    val borderColor by animateColorAsState(
        targetValue =
            when {
                focused -> chrome.accent
                active -> chrome.accent.copy(alpha = 0.38f)
                else -> chrome.border
            },
        label = "edge dropdown border",
    )
    val dotColor by animateColorAsState(
        targetValue = if (focused || active) chrome.accent else chrome.inkMuted.copy(alpha = 0.4f),
        label = "edge dropdown dot",
    )

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bgColor)
                    .border(if (focused) 1.25.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
                    .clickable {
                        onFocus()
                        expanded = true
                    }.padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (focused || active) chrome.ink else chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (selectedIcon != null) {
                    Icon(
                        imageVector = selectedIcon,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = chrome.accent,
                    )
                }
                Text(
                    text = selected.localizedShortLabel(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (focused || active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) chrome.accent else chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Lucide.ChevronDown,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = chrome.inkMuted,
                )
            }
        }

        QuietPopupMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            chrome = chrome,
        ) {
            for (option in EdgeDragAction.entries) {
                val isSelected = option == selected
                val optionIcon = option.pickerIcon()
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
                            {
                                Icon(
                                    imageVector = Lucide.Ban,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                    tint = if (isSelected) chrome.accent else chrome.inkMuted,
                                )
                            }
                        },
                    text = {
                        Text(
                            text = option.localizedLabel(),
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

@Composable
private fun EdgeCalloutLeaderLinesOverlay(
    config: ReaderGestureConfig,
    focused: EdgeCalloutKey,
    cardOrigin: Offset,
    previewBounds: Map<EdgeCalloutKey, Rect>,
    controlBounds: Map<EdgeCalloutKey, Rect>,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val focusedColor = chrome.accent
    val activeColor = chrome.accent.copy(alpha = 0.55f)
    val inactiveColor = chrome.inkMuted.copy(alpha = 0.32f)

    Canvas(modifier = modifier.clipToBounds()) {
        val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 7f), 0f)
        for (key in EdgeCalloutKey.entries) {
            val src = previewBounds[key] ?: continue
            val dst = controlBounds[key] ?: continue
            if (src.width <= 0f || src.height <= 0f || dst.width <= 0f || dst.height <= 0f) continue
            val isFocused = key == focused
            val isActive =
                when (key) {
                    EdgeCalloutKey.TOP_GUARD -> config.topEdgeGuardDp > 0
                    EdgeCalloutKey.LEFT_EDGE -> config.leftEdgeDrag != EdgeDragAction.NONE
                    EdgeCalloutKey.RIGHT_EDGE -> config.rightEdgeDrag != EdgeDragAction.NONE
                    EdgeCalloutKey.EDGE_WIDTH -> true
                }
            val startY =
                when (key) {
                    EdgeCalloutKey.LEFT_EDGE -> src.top + src.height * 0.38f
                    EdgeCalloutKey.RIGHT_EDGE -> src.top + src.height * 0.50f
                    else -> src.center.y
                }
            val start = Offset(src.right - cardOrigin.x, startY - cardOrigin.y)
            val end = Offset(dst.left - cardOrigin.x, dst.center.y - cardOrigin.y)
            val span = ((end.x - start.x) * 0.48f).coerceAtLeast(16f)
            val path =
                Path().apply {
                    moveTo(start.x, start.y)
                    cubicTo(start.x + span, start.y, end.x - span, end.y, end.x, end.y)
                }
            val color =
                when {
                    isFocused -> focusedColor
                    isActive -> activeColor
                    else -> inactiveColor
                }
            drawPath(
                path = path,
                color = color,
                style =
                    Stroke(
                        width =
                            if (isFocused) {
                                3f
                            } else if (isActive) {
                                2.2f
                            } else {
                                1.8f
                            },
                        cap = StrokeCap.Round,
                        pathEffect = if (isFocused || isActive) null else dashedEffect,
                    ),
            )
            val dotRadius = if (isFocused) 4.5f else 3.5f
            drawCircle(color = color, radius = dotRadius, center = start)
            drawCircle(color = color, radius = dotRadius, center = end)
        }
    }
}

@Composable
private fun EdgeDragDescriptionBanner(
    config: ReaderGestureConfig,
    focused: EdgeCalloutKey,
    chrome: QuietChromeTokens,
) {
    val icon: ImageVector =
        when (focused) {
            EdgeCalloutKey.TOP_GUARD -> Lucide.PanelTop
            EdgeCalloutKey.LEFT_EDGE -> config.leftEdgeDrag.pickerIcon() ?: Lucide.Hand
            EdgeCalloutKey.RIGHT_EDGE -> config.rightEdgeDrag.pickerIcon() ?: Lucide.Hand
            EdgeCalloutKey.EDGE_WIDTH -> Lucide.MoveHorizontal
        }
    val text =
        when (focused) {
            EdgeCalloutKey.TOP_GUARD ->
                if (config.topEdgeGuardDp > 0) {
                    stringResource(UiR.string.gesture_edge_desc_top_guard_active, config.topEdgeGuardDp)
                } else {
                    stringResource(UiR.string.gesture_edge_desc_top_guard_off)
                }
            EdgeCalloutKey.LEFT_EDGE ->
                if (config.leftEdgeDrag != EdgeDragAction.NONE) {
                    stringResource(UiR.string.gesture_edge_desc_left_active, config.leftEdgeDrag.localizedLabel())
                } else {
                    stringResource(UiR.string.gesture_edge_desc_left_off)
                }
            EdgeCalloutKey.RIGHT_EDGE ->
                if (config.rightEdgeDrag != EdgeDragAction.NONE) {
                    stringResource(UiR.string.gesture_edge_desc_right_active, config.rightEdgeDrag.localizedLabel())
                } else {
                    stringResource(UiR.string.gesture_edge_desc_right_off)
                }
            EdgeCalloutKey.EDGE_WIDTH ->
                stringResource(UiR.string.gesture_edge_desc_width, config.edgeStripWidthDp)
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(chrome.card.copy(alpha = chrome.card.alpha * 0.7f))
                .border(1.dp, chrome.borderSubtle, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = chrome.accent,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Computes this node's unclipped bounding rectangle in root coordinates.
 *
 * Unlike [androidx.compose.ui.layout.boundsInRoot], this never clips to the viewport or collapses
 * to [Rect.Zero] when scrolled partially or fully off-screen, keeping leader lines and drag zones
 * anchored to their true layout positions during scrolling.
 */
internal fun LayoutCoordinates.unclippedBoundsInRoot(): Rect {
    val pos = positionInRoot()
    return Rect(
        left = pos.x,
        top = pos.y,
        right = pos.x + size.width.toFloat(),
        bottom = pos.y + size.height.toFloat(),
    )
}
