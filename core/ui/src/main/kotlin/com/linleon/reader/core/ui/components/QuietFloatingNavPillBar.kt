package com.linleon.reader.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/** Tab descriptor rendered inside [QuietFloatingNavPillBar]. */
@Immutable
data class QuietFloatingNavTab(
    val key: String,
    val onClick: () -> Unit,
    val content:
        @Composable (
            selected: Boolean,
            selectedColor: Color,
            unselectedColor: Color,
            isBackdropDark: Boolean,
            reduceMotion: Boolean,
            onClick: () -> Unit,
            modifier: Modifier,
        ) -> Unit,
)

/**
 * Shared floating Liquid Glass navigation pill bar used across both Library and Reader.
 * Features a borderless resting inset pill, horizontal drag-to-scrub across tabs, incompressible
 * water-drop area conservation, elastic settle wiggle, and a live clear morphing lens overlay.
 */
@Composable
fun QuietFloatingNavPillBar(
    tabs: List<QuietFloatingNavTab>,
    selectedIndex: Int,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    barHeight: Dp = 48.dp,
    maxWidth: Dp = 460.dp,
    surfaceAlphaMultiplier: Float = 1f,
    contentAlpha: Float = 1f,
    applyNavigationBarsPadding: Boolean = false,
    horizontalPadding: Dp = 0.dp,
    verticalPadding: Dp = 0.dp,
) {
    if (tabs.isEmpty()) return
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val density = LocalDensity.current
    val hasSelection = selectedIndex in tabs.indices
    val clampedSelectedIndex = selectedIndex.coerceIn(0, tabs.lastIndex)

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(if (applyNavigationBarsPadding) Modifier.navigationBarsPadding() else Modifier)
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            contentAlignment = Alignment.Center,
        ) {
            val latestSelectedIndex by rememberUpdatedState(selectedIndex)
            val latestTabs by rememberUpdatedState(tabs)
            val wiggle = LocalQuietGlassConfig.current.liquidWiggle.coerceIn(0f, 1f)
            var isBarPressed by remember { mutableStateOf(false) }
            var dragIndex by remember { mutableStateOf<Float?>(null) }
            var dragSpeedSlotsPerSec by remember { mutableFloatStateOf(0f) }
            var dragEventSeq by remember { mutableIntStateOf(0) }
            val isDragging = dragIndex != null
            val indexDamping =
                if (isDragging) {
                    0.84f - 0.08f * wiggle
                } else {
                    (0.76f - 0.24f * wiggle).coerceIn(0.48f, 0.85f)
                }
            val expandDamping = (0.78f - 0.18f * wiggle).coerceIn(0.58f, 0.82f)
            val targetIndex = dragIndex ?: clampedSelectedIndex.toFloat()
            val indexStiffness =
                if (isDragging) {
                    (380f - 160f * wiggle).coerceAtLeast(200f)
                } else {
                    290f
                }
            val animatedIndex by animateFloatAsState(
                targetValue = targetIndex,
                animationSpec =
                    if (glassPolicy.reduceMotion) {
                        snap()
                    } else {
                        spring(
                            dampingRatio = indexDamping,
                            stiffness = indexStiffness,
                        )
                    },
                label = "floating_pill_tab_lens",
            )
            // Decay live drag velocity back to zero quickly whenever the finger pauses mid-drag.
            LaunchedEffect(isDragging, dragEventSeq) {
                if (isDragging && dragSpeedSlotsPerSec > 0.01f) {
                    delay(48L)
                    dragSpeedSlotsPerSec = 0f
                }
            }
            // Gentle damped settle pulse triggered only after a drag/tab move finishes (never snaps sharply backwards)
            val settleWiggle = remember { Animatable(0f) }
            var wasDragging by remember { mutableStateOf(false) }
            var prevSelectedIndex by remember { mutableIntStateOf(selectedIndex) }
            LaunchedEffect(isDragging, selectedIndex, glassPolicy.reduceMotion, wiggle) {
                val dragEnded = wasDragging && !isDragging
                val tabChanged = selectedIndex != prevSelectedIndex
                wasDragging = isDragging
                prevSelectedIndex = selectedIndex
                if (isDragging) {
                    settleWiggle.snapTo(0f)
                } else if (!glassPolicy.reduceMotion && wiggle > 0.01f && hasSelection && (dragEnded || tabChanged)) {
                    val destIndex = clampedSelectedIndex.toFloat()
                    snapshotFlow { abs(animatedIndex - destIndex) }.first { it < 0.18f }
                    val impulse = (0.03f + 0.05f * wiggle).coerceAtMost(0.08f)
                    val bounceDamping = (0.58f - 0.10f * wiggle).coerceIn(0.46f, 0.62f)
                    settleWiggle.animateTo(
                        targetValue = -impulse,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
                    )
                    settleWiggle.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = bounceDamping, stiffness = 170f),
                    )
                }
            }
            val showIndicator = hasSelection || isDragging
            val travelDistance = if (showIndicator) abs(animatedIndex - targetIndex) else 0f
            // Begin shrinking slightly earlier as the pill approaches its target tab so the ending decelerates smoothly.
            val isLensActive = showIndicator && (isBarPressed || isDragging || travelDistance > 0.12f)
            val lensExpand by animateFloatAsState(
                targetValue = if (isLensActive) 1f else 0f,
                animationSpec =
                    when {
                        glassPolicy.reduceMotion -> snap()
                        // Expand: responsive bouncy lift. Collapse: critically damped slow ease-out tail (no overshoot/cutoff).
                        isLensActive ->
                            spring(
                                dampingRatio = expandDamping,
                                stiffness = 300f,
                            )
                        else ->
                            spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 150f,
                            )
                    },
                label = "floating_pill_lens_expand",
            )
            val rawMotionSpeed =
                maxOf(
                    (dragSpeedSlotsPerSec / 5.2f).coerceIn(0f, 1f),
                    (travelDistance * 1.45f).coerceIn(0f, 1f),
                )
            val velocityStretch by animateFloatAsState(
                targetValue = if (wiggle <= 0.01f) 0f else rawMotionSpeed,
                animationSpec =
                    if (glassPolicy.reduceMotion) {
                        snap()
                    } else {
                        spring(dampingRatio = 0.78f, stiffness = 380f)
                    },
                label = "floating_pill_velocity_stretch",
            )
            val motionStretchX = (velocityStretch * (0.24f + 0.20f * wiggle)).coerceIn(0f, 0.42f)
            val settlePulse = if (glassPolicy.reduceMotion) 0f else settleWiggle.value
            // Incompressible water-drop area conservation: scaleX * scaleY == targetArea.
            val targetArea = 1f + 0.48f * lensExpand
            val lensScaleX =
                if (glassPolicy.reduceMotion) {
                    1f
                } else {
                    (1f + 0.02f * lensExpand + motionStretchX + settlePulse).coerceIn(0.88f, 1.46f)
                }
            val lensScaleY =
                if (glassPolicy.reduceMotion) {
                    1f
                } else {
                    val minScaleY = 0.84f + 0.36f * lensExpand
                    (targetArea / lensScaleX).coerceIn(minScaleY, 1.50f)
                }
            var resolvedAdaptiveInk by remember { mutableStateOf<Color?>(null) }
            val isBackdropDark = resolvedAdaptiveInk?.let { it.luminance() > 0.5f } ?: chrome.isDark
            val selectedColor = resolveAdaptiveGlassAccent(chrome.accent, resolvedAdaptiveInk, chrome.isDark)
            val unselectedColor = resolvedAdaptiveInk?.copy(alpha = 0.86f) ?: chrome.inkMuted
            val glassEnabled = LocalQuietGlassEnabled.current
            val liquidGlass = LocalQuietGlassLiquid.current
            val useTopLens = glassEnabled && liquidGlass && glassPolicy.allowLiveRefraction
            val barLensBackdrop = rememberQuietGlassLensBackdrop()
            val alphaScale = surfaceAlphaMultiplier.coerceIn(0f, 1f)

            BoxWithConstraints(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = maxWidth),
            ) {
                val tabCount = tabs.size.coerceAtLeast(1)
                val innerMaxWidth = (this.maxWidth - 8.dp).coerceAtLeast(0.dp)
                val slotWidth = innerMaxWidth / tabCount
                val slotWidthPx = with(density) { slotWidth.toPx() }
                val restPillAlpha = if (useTopLens) (1f - lensExpand).coerceIn(0f, 1f) else 1f

                // Base floating glass bar + borderless rest pill + tab content captured for the active lens overlay
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .captureQuietGlassLensBackdrop(
                                barLensBackdrop,
                                enabled = useTopLens && (isLensActive || lensExpand > 0.002f),
                            ),
                ) {
                    val useThemeNavAppearance = !LocalQuietGlassConfig.current.shouldNavBarUseAdaptiveAppearance()
                    QuietGlassSurface(
                        chrome = chrome,
                        shape = CircleShape,
                        color = chrome.surface,
                        contentColor = chrome.ink,
                        border = BorderStroke(0.5.dp, chrome.borderSubtle),
                        shadowElevation = 14.dp * alphaScale,
                        surfaceAlphaMultiplier = alphaScale,
                        useThemeAppearance = useThemeNavAppearance,
                        modifier = Modifier.matchParentSize(),
                    ) {
                        val currentInk = LocalQuietGlassContentColor.current
                        LaunchedEffect(currentInk) {
                            resolvedAdaptiveInk = currentInk
                        }
                    }

                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(4.dp)
                                .graphicsLayer { alpha = contentAlpha }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            isBarPressed = event.changes.any { it.pressed }
                                        }
                                    }
                                }.pointerInput(tabs.size, tabs.map { it.key }) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { offset ->
                                            val count = latestTabs.size.coerceAtLeast(1)
                                            dragSpeedSlotsPerSec = 0f
                                            if (size.width > 0) {
                                                val slotW = size.width.toFloat() / count
                                                dragIndex = ((offset.x / slotW) - 0.5f).coerceIn(0f, (count - 1).toFloat())
                                            }
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            val count = latestTabs.size.coerceAtLeast(1)
                                            if (size.width > 0) {
                                                val slotW = size.width.toFloat() / count
                                                val dtSec =
                                                    ((change.uptimeMillis - change.previousUptimeMillis).coerceAtLeast(8L)) / 1000f
                                                val instSpeed = (abs(dragAmount) / slotW / dtSec).coerceIn(0f, 14f)
                                                dragSpeedSlotsPerSec = dragSpeedSlotsPerSec * 0.45f + instSpeed * 0.55f
                                                dragEventSeq += 1
                                                dragIndex =
                                                    ((change.position.x / slotW) - 0.5f)
                                                        .coerceIn(0f, (count - 1).toFloat())
                                            }
                                        },
                                        onDragCancel = {
                                            dragIndex = null
                                            dragSpeedSlotsPerSec = 0f
                                        },
                                        onDragEnd = {
                                            val currentTabs = latestTabs
                                            val finalIdx =
                                                dragIndex
                                                    ?.let { round(it).toInt() }
                                                    ?.coerceIn(0, currentTabs.lastIndex)
                                            dragIndex = null
                                            dragSpeedSlotsPerSec = 0f
                                            if (finalIdx != null && finalIdx != latestSelectedIndex) {
                                                currentTabs[finalIdx].onClick()
                                            }
                                        },
                                    )
                                },
                    ) {
                        if (showIndicator) {
                            QuietGlassLensPill(
                                isBackdropDark = isBackdropDark,
                                expandProgress = 0f,
                                accentColor = selectedColor,
                                modifier =
                                    Modifier
                                        .offset { IntOffset(round(animatedIndex * slotWidthPx).toInt(), 0) }
                                        .width(slotWidth)
                                        .height(barHeight)
                                        .graphicsLayer {
                                            val restScaleX = (1f + settlePulse).coerceIn(0.84f, 1.18f)
                                            scaleX = restScaleX
                                            scaleY = 1f / restScaleX
                                            alpha = restPillAlpha
                                        },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().height(barHeight),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            tabs.forEachIndexed { idx, tab ->
                                val isActive = if (isDragging) round(targetIndex).toInt() == idx else idx == selectedIndex
                                tab.content(
                                    isActive,
                                    selectedColor,
                                    unselectedColor,
                                    isBackdropDark,
                                    glassPolicy.reduceMotion,
                                    tab.onClick,
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                        }
                    }
                }

                // Active clear Liquid Glass lens floating ABOVE the captured bar & icons during press/drag/slide.
                // Sized via requiredSize (never graphicsLayer scale) so the captured backdrop stays 1:1 unstretched.
                if (useTopLens && lensExpand > 0.002f) {
                    val lensHeight = barHeight * lensScaleY
                    val lensWidth = maxOf(slotWidth * lensScaleX, lensHeight)
                    val lensAlpha = (lensExpand / 0.15f).coerceIn(0f, 1f)
                    Box(
                        modifier =
                            Modifier
                                .padding(4.dp)
                                .offset { IntOffset((animatedIndex * slotWidthPx).roundToInt(), 0) }
                                .width(slotWidth)
                                .height(barHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        QuietGlassLensPill(
                            isBackdropDark = isBackdropDark,
                            expandProgress = lensExpand,
                            lensBackdrop = barLensBackdrop,
                            modifier =
                                Modifier
                                    .requiredSize(width = lensWidth, height = lensHeight)
                                    .graphicsLayer { alpha = lensAlpha },
                        )
                    }
                }
            }
        }
    }
}
