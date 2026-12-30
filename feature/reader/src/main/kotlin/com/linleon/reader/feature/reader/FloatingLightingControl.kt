package com.linleon.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Flame
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Sun
import com.linleon.reader.core.ui.components.LocalQuietGlassContentColor
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.quietLiquidGlassActiveLens
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.ReaderSettings
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

internal enum class FloatingLightingDockSide {
    LEFT,
    RIGHT,
    FREE,
}

internal data class FloatingLightingHandleLayout(
    val leftPx: Float,
    val topPx: Float,
    val originalTopPx: Float,
    val minTopPx: Float,
    val baseMaxTopPx: Float,
    val dockSide: FloatingLightingDockSide,
    val avoidingDrawer: Boolean,
    val snappedBackToOriginal: Boolean,
)

internal data class FloatingLightingPanelLayout(
    val leftPx: Float,
    val topPx: Float,
    val opensToLeft: Boolean,
)

internal object FloatingLightingPlacement {
    const val EDGE_SNAP_FRACTION = 0.12f
    private const val DOCK_EPSILON = 0.001f

    fun resolveBottomObstructionPx(
        drawerHeightPx: Float,
        miniPlayerVisible: Boolean,
        miniPlayerHeightPx: Float,
        miniPlayerLiftPx: Float,
    ): Float {
        val safeDrawerHeight = drawerHeightPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        if (!miniPlayerVisible) return safeDrawerHeight
        val safeMiniHeight = miniPlayerHeightPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        if (safeMiniHeight <= 0f) return safeDrawerHeight
        val safeLift = miniPlayerLiftPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        return maxOf(safeDrawerHeight, safeLift + safeMiniHeight)
    }

    fun resolveHandleLayout(
        xFraction: Float,
        yFraction: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        handleWidthPx: Float,
        handleHeightPx: Float,
        topObstructionPx: Float,
        bottomObstructionPx: Float,
        navBarBottomPx: Float,
        edgeMarginPx: Float,
        drawerClearancePx: Float,
    ): FloatingLightingHandleLayout {
        val clampedX = xFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val clampedY = yFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f

        val maxLeftPx = (viewportWidthPx - handleWidthPx).coerceAtLeast(0f)
        val leftPx = clampedX * maxLeftPx

        val minTopPx = (topObstructionPx + edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val baseMaxTopPx = (viewportHeightPx - navBarBottomPx - edgeMarginPx - handleHeightPx).coerceAtLeast(minTopPx)
        val originalTopPx = minTopPx + clampedY * (baseMaxTopPx - minTopPx)

        val dockSide =
            when {
                clampedX <= DOCK_EPSILON -> FloatingLightingDockSide.LEFT
                clampedX >= 1f - DOCK_EPSILON -> FloatingLightingDockSide.RIGHT
                else -> FloatingLightingDockSide.FREE
            }

        if (bottomObstructionPx <= 0f) {
            return FloatingLightingHandleLayout(
                leftPx = leftPx,
                topPx = originalTopPx,
                originalTopPx = originalTopPx,
                minTopPx = minTopPx,
                baseMaxTopPx = baseMaxTopPx,
                dockSide = dockSide,
                avoidingDrawer = false,
                snappedBackToOriginal = false,
            )
        }

        val drawerTopPx = (viewportHeightPx - bottomObstructionPx).coerceAtLeast(0f)
        val avoidMaxTopPx = drawerTopPx - drawerClearancePx - handleHeightPx

        return when {
            avoidMaxTopPx < minTopPx -> {
                // Drawer has risen high enough that there is no room between top bar and drawer:
                // snap back to the user's original resting position.
                FloatingLightingHandleLayout(
                    leftPx = leftPx,
                    topPx = originalTopPx,
                    originalTopPx = originalTopPx,
                    minTopPx = minTopPx,
                    baseMaxTopPx = baseMaxTopPx,
                    dockSide = dockSide,
                    avoidingDrawer = false,
                    snappedBackToOriginal = true,
                )
            }
            originalTopPx > avoidMaxTopPx -> {
                // Drawer overlaps the resting position and there is space above it: ride above drawer.
                FloatingLightingHandleLayout(
                    leftPx = leftPx,
                    topPx = avoidMaxTopPx,
                    originalTopPx = originalTopPx,
                    minTopPx = minTopPx,
                    baseMaxTopPx = baseMaxTopPx,
                    dockSide = dockSide,
                    avoidingDrawer = true,
                    snappedBackToOriginal = false,
                )
            }
            else -> {
                FloatingLightingHandleLayout(
                    leftPx = leftPx,
                    topPx = originalTopPx,
                    originalTopPx = originalTopPx,
                    minTopPx = minTopPx,
                    baseMaxTopPx = baseMaxTopPx,
                    dockSide = dockSide,
                    avoidingDrawer = false,
                    snappedBackToOriginal = false,
                )
            }
        }
    }

    fun resolveDroppedFractions(
        dragLeftPx: Float,
        dragTopPx: Float,
        viewportWidthPx: Float,
        handleWidthPx: Float,
        minTopPx: Float,
        baseMaxTopPx: Float,
    ): Pair<Float, Float> {
        val maxLeftPx = (viewportWidthPx - handleWidthPx).coerceAtLeast(0f)
        val rawX = if (maxLeftPx > 0f) (dragLeftPx / maxLeftPx).coerceIn(0f, 1f) else 0f
        val snappedX =
            when {
                rawX <= EDGE_SNAP_FRACTION -> 0f
                rawX >= 1f - EDGE_SNAP_FRACTION -> 1f
                else -> rawX
            }
        val verticalSpan = (baseMaxTopPx - minTopPx).coerceAtLeast(0f)
        val yFraction =
            if (verticalSpan > 0f) {
                ((dragTopPx - minTopPx) / verticalSpan).coerceIn(0f, 1f)
            } else {
                0.5f
            }
        return snappedX to yFraction
    }

    fun resolveExpandedPanelLayout(
        handleLeftPx: Float,
        handleTopPx: Float,
        handleWidthPx: Float,
        handleHeightPx: Float,
        panelWidthPx: Float,
        panelHeightPx: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        topObstructionPx: Float,
        navBarBottomPx: Float,
        edgeMarginPx: Float,
    ): FloatingLightingPanelLayout {
        val handleCenterX = handleLeftPx + handleWidthPx / 2f
        val opensToLeft = handleCenterX > viewportWidthPx / 2f
        val maxPanelLeftPx = (viewportWidthPx - panelWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val rawPanelLeftPx =
            if (opensToLeft) {
                handleLeftPx + handleWidthPx - panelWidthPx - edgeMarginPx
            } else {
                handleLeftPx + edgeMarginPx
            }
        val panelLeftPx = rawPanelLeftPx.coerceIn(edgeMarginPx, maxPanelLeftPx)

        val minPanelTopPx = (topObstructionPx + edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val maxPanelTopPx = (viewportHeightPx - navBarBottomPx - edgeMarginPx - panelHeightPx).coerceAtLeast(minPanelTopPx)
        val handleCenterY = handleTopPx + handleHeightPx / 2f
        val panelTopPx = (handleCenterY - panelHeightPx / 2f).coerceIn(minPanelTopPx, maxPanelTopPx)

        return FloatingLightingPanelLayout(
            leftPx = panelLeftPx,
            topPx = panelTopPx,
            opensToLeft = opensToLeft,
        )
    }
}

/**
 * Floating vertical lighting capsules that can be long-pressed and moved anywhere in the reader
 * viewport (with magnetic edge docking) and automatically ride above the rising bottom drawer
 * unless no clearance remains, in which case they snap back to their resting position.
 * - Brightness capsule: vertical brightness scrub bar + bottom `A` (Auto / System brightness toggle).
 * - Extra dim capsule: vertical dim-strength scrub bar + bottom round Extra dim toggle.
 * - Night mode capsule: vertical warm-tint scrub bar + bottom round blue-light filter toggle.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FloatingLightingControl(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    topObstructionPx: Float = 0f,
    bottomObstructionPx: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val useSystemBrightness = settings.brightnessOverride == null
    var draftBrightness by remember(settings.brightnessOverride) {
        mutableFloatStateOf(settings.brightnessOverride ?: DEFAULT_FLOAT_BRIGHTNESS)
    }
    var draftDim by remember(settings.sanitizedExtraDimLevel) {
        mutableFloatStateOf(settings.sanitizedExtraDimLevel)
    }
    var draftWarmth by remember(settings.sanitizedNightWarmthLevel) {
        mutableFloatStateOf(settings.sanitizedNightWarmthLevel)
    }
    val currentOnUpdate by rememberUpdatedState(onUpdateSettings)
    val currentOnExpandedChange by rememberUpdatedState(onExpandedChange)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val minDim = ReaderSettings.MIN_EXTRA_DIM_LEVEL
    val maxDim = ReaderSettings.MAX_EXTRA_DIM_LEVEL
    val dimFraction = ((draftDim - minDim) / (maxDim - minDim)).coerceIn(0f, 1f)
    val minWarmth = ReaderSettings.MIN_NIGHT_WARMTH_LEVEL
    val maxWarmth = ReaderSettings.MAX_NIGHT_WARMTH_LEVEL
    val warmthFraction = ((draftWarmth - minWarmth) / (maxWarmth - minWarmth)).coerceIn(0f, 1f)
    val anyFilterActive = settings.extraDimEnabled || settings.nightWarmthEnabled

    val statusBarTopPx = with(density) { WindowInsets.statusBarsIgnoringVisibility.getTop(this).toFloat() }
    val navBarBottomPx = with(density) { WindowInsets.navigationBarsIgnoringVisibility.getBottom(this).toFloat() }
    val fallbackTopObstructionPx = statusBarTopPx + with(density) { DEFAULT_TOP_BAR_HEIGHT_DP.dp.toPx() }
    val effectiveTopObstructionPx = if (topObstructionPx > 0f) topObstructionPx else fallbackTopObstructionPx

    val handleWidthPx = with(density) { HANDLE_WIDTH_DP.dp.toPx() }
    val handleHeightPx = with(density) { HANDLE_HEIGHT_DP.dp.toPx() }
    val edgeMarginPx = with(density) { EDGE_MARGIN_DP.dp.toPx() }
    val drawerClearancePx = with(density) { DRAWER_CLEARANCE_DP.dp.toPx() }
    val panelWidthPx = with(density) { EXPANDED_PANEL_WIDTH_DP.dp.toPx() }
    val panelHeightPx = with(density) { EXPANDED_PANEL_HEIGHT_DP.dp.toPx() }

    var isDragging by remember { mutableStateOf(false) }
    var dragLeftPx by remember { mutableFloatStateOf(0f) }
    var dragTopPx by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportWidthPx = with(density) { maxWidth.toPx() }
        val viewportHeightPx = with(density) { maxHeight.toPx() }

        val layout =
            FloatingLightingPlacement.resolveHandleLayout(
                xFraction = settings.sanitizedFloatingLightingXFraction,
                yFraction = settings.sanitizedFloatingLightingYFraction,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                handleWidthPx = handleWidthPx,
                handleHeightPx = handleHeightPx,
                topObstructionPx = effectiveTopObstructionPx,
                bottomObstructionPx = bottomObstructionPx,
                navBarBottomPx = navBarBottomPx,
                edgeMarginPx = edgeMarginPx,
                drawerClearancePx = drawerClearancePx,
            )

        val animatedLeftPx by animateFloatAsState(
            targetValue = if (isDragging) dragLeftPx else layout.leftPx,
            animationSpec =
                if (isDragging) {
                    snap()
                } else {
                    spring(
                        stiffness = Spring.StiffnessMediumLow,
                        dampingRatio = Spring.DampingRatioNoBouncy,
                    )
                },
            label = "floating_lighting_left",
        )
        val animatedTopPx by animateFloatAsState(
            targetValue = if (isDragging) dragTopPx else layout.topPx,
            animationSpec =
                when {
                    isDragging -> snap()
                    layout.avoidingDrawer ->
                        spring(
                            stiffness = Spring.StiffnessMedium,
                            dampingRatio = Spring.DampingRatioNoBouncy,
                        )
                    else ->
                        spring(
                            stiffness = Spring.StiffnessMediumLow,
                            dampingRatio = Spring.DampingRatioNoBouncy,
                        )
                },
            label = "floating_lighting_top",
        )
        val dragScale by animateFloatAsState(
            targetValue = if (isDragging) DRAG_LIFT_SCALE else 1f,
            animationSpec =
                spring(
                    stiffness = Spring.StiffnessMedium,
                    dampingRatio = Spring.DampingRatioNoBouncy,
                ),
            label = "floating_lighting_drag_scale",
        )

        val latestLayout by rememberUpdatedState(layout)
        val latestViewportWidthPx by rememberUpdatedState(viewportWidthPx)
        val latestRenderedLeftPx by rememberUpdatedState(animatedLeftPx)
        val latestRenderedTopPx by rememberUpdatedState(animatedTopPx)

        // Full-screen invisible tap catcher only while expanded so outside taps collapse cleanly.
        if (expanded) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { currentOnExpandedChange(false) },
            )
        }

        // Collapsed draggable handle pill.
        Box(
            modifier =
                Modifier.offset {
                    IntOffset(
                        x = animatedLeftPx.roundToInt(),
                        y = animatedTopPx.roundToInt(),
                    )
                },
        ) {
            AnimatedVisibility(
                visible = !expanded,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                val glassEnabled = LocalQuietGlassEnabled.current
                val handleShape =
                    when {
                        isDragging || layout.dockSide == FloatingLightingDockSide.FREE ->
                            RoundedCornerShape(HANDLE_CORNER_DP.dp)
                        layout.dockSide == FloatingLightingDockSide.RIGHT ->
                            RoundedCornerShape(topStart = HANDLE_CORNER_DP.dp, bottomStart = HANDLE_CORNER_DP.dp)
                        else ->
                            RoundedCornerShape(topEnd = HANDLE_CORNER_DP.dp, bottomEnd = HANDLE_CORNER_DP.dp)
                    }
                val dotAlignment =
                    if (!isDragging && layout.dockSide == FloatingLightingDockSide.RIGHT) {
                        Alignment.TopStart
                    } else {
                        Alignment.TopEnd
                    }
                val useActiveGlassHandle = isDragging && LocalQuietGlassLiquid.current
                QuietGlassSurface(
                    chrome = chrome,
                    shape = handleShape,
                    color = if (glassEnabled) chrome.surface else chrome.surface.copy(alpha = 0.88f),
                    border =
                        BorderStroke(
                            width = if (isDragging) 1.5.dp else 1.dp,
                            color = if (isDragging) chrome.accent else chrome.borderSubtle,
                        ),
                    shadowElevation = if (isDragging) 12.dp else 6.dp,
                    glassEnabled = glassEnabled && !useActiveGlassHandle,
                    useThemeAppearance = true,
                    modifier =
                        Modifier
                            .graphicsLayer {
                                scaleX = dragScale
                                scaleY = dragScale
                            }.width(HANDLE_WIDTH_DP.dp)
                            .height(HANDLE_HEIGHT_DP.dp)
                            .quietLiquidGlassActiveLens(
                                active = useActiveGlassHandle,
                                shape = handleShape,
                                chrome = chrome,
                            ).clip(handleShape)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = {
                                        if (!isDragging) {
                                            currentOnExpandedChange(true)
                                        }
                                    },
                                )
                            }.pointerInput(Unit) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dragLeftPx = latestRenderedLeftPx
                                        dragTopPx = latestRenderedTopPx
                                        isDragging = true
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val curLayout = latestLayout
                                        val maxLeft = (latestViewportWidthPx - handleWidthPx).coerceAtLeast(0f)
                                        dragLeftPx = (dragLeftPx + dragAmount.x).coerceIn(0f, maxLeft)
                                        dragTopPx =
                                            (dragTopPx + dragAmount.y).coerceIn(
                                                curLayout.minTopPx,
                                                curLayout.baseMaxTopPx,
                                            )
                                    },
                                    onDragEnd = {
                                        val curLayout = latestLayout
                                        val (nextX, nextY) =
                                            FloatingLightingPlacement.resolveDroppedFractions(
                                                dragLeftPx = dragLeftPx,
                                                dragTopPx = dragTopPx,
                                                viewportWidthPx = latestViewportWidthPx,
                                                handleWidthPx = handleWidthPx,
                                                minTopPx = curLayout.minTopPx,
                                                baseMaxTopPx = curLayout.baseMaxTopPx,
                                            )
                                        isDragging = false
                                        currentOnUpdate { cur ->
                                            cur.copy(
                                                floatingLightingXFraction = nextX,
                                                floatingLightingYFraction = nextY,
                                            )
                                        }
                                    },
                                    onDragCancel = {
                                        isDragging = false
                                    },
                                )
                            },
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector =
                                when {
                                    settings.extraDimEnabled -> Lucide.Moon
                                    settings.nightWarmthEnabled -> Lucide.Flame
                                    else -> Lucide.Sun
                                },
                            contentDescription = stringResource(UiR.string.reader_lighting_open_cd),
                            tint = if (anyFilterActive || isDragging) chrome.accent else chrome.ink,
                            modifier = Modifier.size(18.dp),
                        )
                        if (anyFilterActive) {
                            Box(
                                modifier =
                                    Modifier
                                        .align(dotAlignment)
                                        .padding(top = 8.dp, start = 6.dp, end = 6.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(chrome.accent),
                            )
                        }
                    }
                }
            }
        }

        // Expanded vertical capsules anchored cleanly near the handle and clamped inside viewport bounds.
        val panelLayout =
            FloatingLightingPlacement.resolveExpandedPanelLayout(
                handleLeftPx = animatedLeftPx,
                handleTopPx = animatedTopPx,
                handleWidthPx = handleWidthPx,
                handleHeightPx = handleHeightPx,
                panelWidthPx = panelWidthPx,
                panelHeightPx = panelHeightPx,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                topObstructionPx = effectiveTopObstructionPx,
                navBarBottomPx = navBarBottomPx,
                edgeMarginPx = edgeMarginPx,
            )
        val panelOrigin =
            if (panelLayout.opensToLeft) {
                TransformOrigin(1f, 0.5f)
            } else {
                TransformOrigin(0f, 0.5f)
            }
        Box(
            modifier =
                Modifier.offset {
                    IntOffset(
                        x = panelLayout.leftPx.roundToInt(),
                        y = panelLayout.topPx.roundToInt(),
                    )
                },
        ) {
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + scaleIn(initialScale = 0.88f, transformOrigin = panelOrigin),
                exit = fadeOut() + scaleOut(targetScale = 0.88f, transformOrigin = panelOrigin),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val glassEnabled = LocalQuietGlassEnabled.current
                    // Capsule 1: Vertical Brightness scrub bar + Auto ('A') toggle button
                    QuietGlassSurface(
                        chrome = chrome,
                        shape = RoundedCornerShape(30.dp),
                        color = if (glassEnabled) chrome.surface else chrome.surface.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, chrome.border),
                        shadowElevation = 12.dp,
                        useThemeAppearance = true,
                        modifier = Modifier.width(60.dp),
                    ) {
                        val adaptiveInk = LocalQuietGlassContentColor.current
                        val chrome =
                            if (adaptiveInk != null) {
                                chrome.copy(ink = adaptiveInk, inkMuted = adaptiveInk.copy(alpha = 0.72f))
                            } else {
                                chrome
                            }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 8.dp),
                        ) {
                            VerticalCapsuleScrubBar(
                                fraction = draftBrightness.coerceIn(MIN_BRIGHT, 1f),
                                isDimmed = useSystemBrightness,
                                icon = Lucide.Sun,
                                contentDescription = stringResource(UiR.string.reader_theme_brightness),
                                label =
                                    if (useSystemBrightness) {
                                        null
                                    } else {
                                        "${(draftBrightness.coerceIn(MIN_BRIGHT, 1f) * 100f).roundToInt()}%"
                                    },
                                chrome = chrome,
                                onScrub = { ratio ->
                                    val next = ratio.coerceIn(MIN_BRIGHT, 1f)
                                    draftBrightness = next
                                    currentOnUpdate { it.copy(brightnessOverride = next) }
                                },
                            )

                            Surface(
                                shape = CircleShape,
                                color = if (useSystemBrightness) chrome.accent else chrome.card,
                                border = BorderStroke(1.dp, chrome.borderSubtle),
                                modifier =
                                    Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            currentOnUpdate { cur ->
                                                cur.copy(
                                                    brightnessOverride =
                                                        if (useSystemBrightness) {
                                                            draftBrightness.coerceIn(MIN_BRIGHT, 1f)
                                                        } else {
                                                            null
                                                        },
                                                )
                                            }
                                        },
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "A", // i18n-ignore
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (useSystemBrightness) Color.White else chrome.ink,
                                    )
                                }
                            }
                        }
                    }

                    // Capsule 2: Vertical Extra dim strength bar + Extra dim toggle button
                    QuietGlassSurface(
                        chrome = chrome,
                        shape = RoundedCornerShape(30.dp),
                        color = if (glassEnabled) chrome.surface else chrome.surface.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, chrome.border),
                        shadowElevation = 12.dp,
                        useThemeAppearance = true,
                        modifier = Modifier.width(60.dp),
                    ) {
                        val adaptiveInk = LocalQuietGlassContentColor.current
                        val chrome =
                            if (adaptiveInk != null) {
                                chrome.copy(ink = adaptiveInk, inkMuted = adaptiveInk.copy(alpha = 0.72f))
                            } else {
                                chrome
                            }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 8.dp),
                        ) {
                            VerticalCapsuleScrubBar(
                                fraction = dimFraction,
                                isDimmed = !settings.extraDimEnabled,
                                icon = Lucide.Moon,
                                contentDescription = stringResource(UiR.string.settings_extra_dim),
                                label =
                                    if (settings.extraDimEnabled) {
                                        "${(draftDim * 100f).roundToInt()}%"
                                    } else {
                                        null
                                    },
                                chrome = chrome,
                                onScrub = { ratio ->
                                    val next =
                                        (minDim + ratio.coerceIn(0f, 1f) * (maxDim - minDim))
                                            .coerceIn(minDim, maxDim)
                                    draftDim = next
                                    currentOnUpdate { cur ->
                                        cur.copy(
                                            extraDimEnabled = true,
                                            extraDimLevel = next,
                                        )
                                    }
                                },
                            )

                            Surface(
                                shape = CircleShape,
                                color = if (settings.extraDimEnabled) chrome.accent else chrome.card,
                                border = BorderStroke(1.dp, chrome.borderSubtle),
                                modifier =
                                    Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            currentOnUpdate { it.copy(extraDimEnabled = !it.extraDimEnabled) }
                                        },
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Lucide.Moon,
                                        contentDescription = stringResource(UiR.string.reader_lighting_toggle_extra_dim_cd),
                                        tint = if (settings.extraDimEnabled) Color.White else chrome.ink,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Capsule 3: Vertical Night mode (blue-light warmth) bar + toggle button
                    QuietGlassSurface(
                        chrome = chrome,
                        shape = RoundedCornerShape(30.dp),
                        color = if (glassEnabled) chrome.surface else chrome.surface.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, chrome.border),
                        shadowElevation = 12.dp,
                        useThemeAppearance = true,
                        modifier = Modifier.width(60.dp),
                    ) {
                        val adaptiveInk = LocalQuietGlassContentColor.current
                        val chrome =
                            if (adaptiveInk != null) {
                                chrome.copy(ink = adaptiveInk, inkMuted = adaptiveInk.copy(alpha = 0.72f))
                            } else {
                                chrome
                            }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 8.dp),
                        ) {
                            VerticalCapsuleScrubBar(
                                fraction = warmthFraction,
                                isDimmed = !settings.nightWarmthEnabled,
                                icon = Lucide.Flame,
                                contentDescription = stringResource(UiR.string.settings_night_warmth),
                                label =
                                    if (settings.nightWarmthEnabled) {
                                        "${(draftWarmth * 100f).roundToInt()}%"
                                    } else {
                                        null
                                    },
                                chrome = chrome,
                                fillColor = NIGHT_WARMTH_ACCENT,
                                onScrub = { ratio ->
                                    val next =
                                        (minWarmth + ratio.coerceIn(0f, 1f) * (maxWarmth - minWarmth))
                                            .coerceIn(minWarmth, maxWarmth)
                                    draftWarmth = next
                                    currentOnUpdate { cur ->
                                        cur.copy(
                                            nightWarmthEnabled = true,
                                            nightWarmthLevel = next,
                                        )
                                    }
                                },
                            )

                            Surface(
                                shape = CircleShape,
                                color = if (settings.nightWarmthEnabled) NIGHT_WARMTH_ACCENT else chrome.card,
                                border = BorderStroke(1.dp, chrome.borderSubtle),
                                modifier =
                                    Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            currentOnUpdate { it.copy(nightWarmthEnabled = !it.nightWarmthEnabled) }
                                        },
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Lucide.Flame,
                                        contentDescription = stringResource(UiR.string.reader_lighting_toggle_warmth_cd),
                                        tint = if (settings.nightWarmthEnabled) Color.White else chrome.ink,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalCapsuleScrubBar(
    fraction: Float,
    isDimmed: Boolean,
    icon: ImageVector,
    contentDescription: String,
    label: String?,
    chrome: QuietChromeTokens,
    fillColor: Color = chrome.accent,
    onScrub: (Float) -> Unit,
) {
    var heightPx by remember { mutableFloatStateOf(1f) }
    val currentOnScrub by rememberUpdatedState(onScrub)

    Box(
        modifier =
            Modifier
                .width(42.dp)
                .height(164.dp)
                .clip(RoundedCornerShape(21.dp))
                .background(chrome.card)
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        currentOnScrub((1f - (offset.y / heightPx)).coerceIn(0f, 1f))
                    }
                }.pointerInput(Unit) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        currentOnScrub((1f - (change.position.y / heightPx)).coerceIn(0f, 1f))
                    }
                },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction.coerceIn(0.06f, 1f))
                    .background(if (isDimmed) fillColor.copy(alpha = 0.40f) else fillColor.copy(alpha = 0.90f)),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(bottom = 10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (fraction > 0.25f && !isDimmed) Color.White else chrome.ink,
                modifier = Modifier.size(16.dp),
            )
            if (label != null) {
                Text(
                    text = label,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (fraction > 0.25f && !isDimmed) Color.White else chrome.inkMuted,
                )
            }
        }
    }
}

private const val DEFAULT_FLOAT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHT = 0.01f
private const val HANDLE_WIDTH_DP = 34
private const val HANDLE_HEIGHT_DP = 54
private const val HANDLE_CORNER_DP = 18
private const val EDGE_MARGIN_DP = 12
private const val DRAWER_CLEARANCE_DP = 12
private const val DEFAULT_TOP_BAR_HEIGHT_DP = 54
private const val EXPANDED_PANEL_WIDTH_DP = 200
private const val EXPANDED_PANEL_HEIGHT_DP = 234
private const val DRAG_LIFT_SCALE = 1.08f
private val NIGHT_WARMTH_ACCENT = Color(0xFFD9822B)
