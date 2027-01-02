package com.linleon.reader.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Derives [QuietChromeTokens] from the active [MaterialTheme.colorScheme] for screens
 * that do not carry a reader-specific paper palette.
 */
@Composable
fun rememberMaterialQuietChrome(): QuietChromeTokens {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme.background, scheme.onBackground, scheme.primary) {
        QuietReaderPalettes.deriveChrome(
            bg = scheme.background,
            ink = scheme.onBackground,
            accent = scheme.primary,
        )
    }
}

/**
 * Restrained pill switch (38x22dp) with a pure white floating thumb and mineral accent fill.
 * Matches the Quiet Reader visual language without thick Material switch borders.
 */
@Composable
fun QuietSoftSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    chrome: QuietChromeTokens = rememberMaterialQuietChrome(),
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val insideGlass = LocalInsideQuietGlassSurface.current
    val useLiquidGlass = LocalQuietGlassLiquid.current || LocalInsideLiquidGlass.current
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
    val useVitroLens = useLiquidGlass && glassPolicy.allowLiveRefraction && !glassPolicy.reduceMotion && !envFrozen
    val lensBackdrop = rememberQuietGlassLensBackdrop()
    val opaqueBaseBg =
        if (insideGlass) {
            if (chrome.isDark) Color(0xFF2A2927) else Color(0xFFF3F1EC)
        } else {
            (LocalQuietOpaqueSurfaceColor.current ?: chrome.surface).compositeOver(chrome.surface)
        }
    val wiggle = LocalQuietGlassConfig.current.liquidWiggle.coerceIn(0f, 1f)
    val thumbFraction = remember { Animatable(if (checked) 1f else 0f) }
    val glassExpand = remember { Animatable(0f) }
    val settleWiggle = remember { Animatable(0f) }
    val coroutineScope = rememberCoroutineScope()
    var lastSettledChecked by remember { mutableStateOf(checked) }
    var isActive by remember { mutableStateOf(false) }
    var dragPreviewChecked by remember { mutableStateOf<Boolean?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var dragSpeed by remember { mutableFloatStateOf(0f) }
    var dragEventSeq by remember { mutableIntStateOf(0) }
    val effectiveChecked = dragPreviewChecked ?: checked
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val currentUseLiquidGlass by rememberUpdatedState(useLiquidGlass)
    val currentReduceMotion by rememberUpdatedState(glassPolicy.reduceMotion)
    val trackWidth = 38.dp
    val trackHeight = 22.dp
    val thumbEdgeInset = 11.dp
    val restThumbSize = 18.dp
    val expandedThumbSize = 36.dp
    val trackColor by animateColorAsState(
        targetValue =
            when {
                !enabled -> chrome.inkMuted.copy(alpha = 0.14f)
                effectiveChecked -> chrome.accent
                else -> chrome.inkMuted.copy(alpha = 0.24f)
            },
        animationSpec =
            if (glassPolicy.reduceMotion) {
                snap()
            } else {
                tween(durationMillis = 220, easing = FastOutSlowInEasing)
            },
        label = "quiet switch track",
    )
    LaunchedEffect(isDragging, dragEventSeq) {
        if (isDragging && dragSpeed > 0.01f) {
            delay(48L)
            dragSpeed = 0f
        }
    }
    LaunchedEffect(checked, isActive, useLiquidGlass, glassPolicy.reduceMotion, enabled, wiggle) {
        val targetFrac = if (checked) 1f else 0f
        if (!useLiquidGlass || !enabled) {
            lastSettledChecked = checked
            glassExpand.snapTo(0f)
            settleWiggle.snapTo(0f)
            if (glassPolicy.reduceMotion) {
                thumbFraction.snapTo(targetFrac)
            } else {
                thumbFraction.animateTo(
                    targetValue = targetFrac,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.76f),
                )
            }
            return@LaunchedEffect
        }
        if (glassPolicy.reduceMotion) {
            lastSettledChecked = checked
            glassExpand.snapTo(0f)
            settleWiggle.snapTo(0f)
            thumbFraction.snapTo(targetFrac)
            return@LaunchedEffect
        }
        val expandSpring =
            spring<Float>(
                stiffness = 460f,
                dampingRatio = (0.66f - 0.14f * wiggle).coerceIn(0.50f, 0.72f),
            )
        val slideSpring =
            spring<Float>(
                stiffness = 320f,
                dampingRatio = (0.72f - 0.16f * wiggle).coerceIn(0.54f, 0.78f),
            )
        val collapseSpring =
            spring<Float>(
                stiffness = 340f,
                dampingRatio = (0.76f - 0.14f * wiggle).coerceIn(0.60f, 0.82f),
            )
        if (isActive) {
            glassExpand.animateTo(
                targetValue = 1f,
                animationSpec = expandSpring,
            )
            return@LaunchedEffect
        }
        val needsSlide =
            checked != lastSettledChecked ||
                kotlin.math.abs(thumbFraction.value - targetFrac) > 0.01f
        if (needsSlide) {
            // Overlap spring swell, nonlinear spring glide, and elastic settle so the lens
            // moves as a single fluid drop rather than a stop-go sequence.
            val swellJob =
                launch {
                    glassExpand.animateTo(
                        targetValue = 1f,
                        animationSpec = expandSpring,
                    )
                }
            if (glassExpand.value < 0.25f) {
                delay(28L)
            }
            val slideJob =
                launch {
                    thumbFraction.animateTo(
                        targetValue = targetFrac,
                        animationSpec = slideSpring,
                    )
                }
            delay(150L)
            swellJob.cancel()
            val collapseJob =
                launch {
                    glassExpand.animateTo(
                        targetValue = 0f,
                        animationSpec = collapseSpring,
                    )
                }
            val wiggleJob =
                if (wiggle > 0.01f) {
                    launch {
                        val impulse = (0.055f + 0.055f * wiggle).coerceAtMost(0.11f)
                        settleWiggle.snapTo(impulse)
                        settleWiggle.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.38f, stiffness = 500f),
                        )
                    }
                } else {
                    null
                }
            slideJob.join()
            lastSettledChecked = checked
            collapseJob.join()
            wiggleJob?.join()
        } else if (glassExpand.value > 0.005f) {
            lastSettledChecked = checked
            glassExpand.animateTo(
                targetValue = 0f,
                animationSpec = collapseSpring,
            )
        }
    }
    val clampedExpand = glassExpand.value.coerceIn(0f, 1f)
    val thumbBaseSize = restThumbSize + (expandedThumbSize - restThumbSize) * glassExpand.value.coerceIn(0f, 1.14f)
    val rawSpeed = maxOf(kotlin.math.abs(thumbFraction.velocity), if (isDragging) dragSpeed else 0f)
    val targetStretch =
        if (useLiquidGlass && !glassPolicy.reduceMotion) {
            (rawSpeed * (0.026f + 0.030f * wiggle) * clampedExpand.coerceAtLeast(if (isDragging) 0.5f else 0f))
                .coerceIn(0f, 0.28f)
        } else {
            0f
        }
    val velocityStretch by animateFloatAsState(
        targetValue = targetStretch,
        animationSpec =
            if (glassPolicy.reduceMotion) {
                snap()
            } else {
                spring(dampingRatio = 0.72f, stiffness = 420f)
            },
        label = "quiet switch velocity stretch",
    )
    val settlePulse = if (useLiquidGlass && !glassPolicy.reduceMotion) settleWiggle.value else 0f
    val stretchX = (1f + velocityStretch + settlePulse).coerceIn(0.88f, 1.34f)
    val stretchY = (1f - velocityStretch * 0.30f - settlePulse * 0.45f).coerceIn(0.76f, 1.12f)
    val lensWidth = thumbBaseSize * stretchX
    val lensHeight = thumbBaseSize * stretchY
    val thumbCenterX = thumbEdgeInset + (trackWidth - thumbEdgeInset * 2f) * thumbFraction.value
    val thumbOffset = thumbCenterX - lensWidth / 2f
    val density = LocalDensity.current
    val gestureModifier =
        if (enabled) {
            Modifier.pointerInput(Unit) {
                val insetPx = with(density) { thumbEdgeInset.toPx() }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isActive = true
                    dragSpeed = 0f
                    var dragged = false
                    val touchSlop = viewConfiguration.touchSlop
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val activeChange = event.changes.firstOrNull { it.pressed } ?: break
                            activeChange.consume()
                            if (!dragged && kotlin.math.abs(activeChange.position.x - down.position.x) > touchSlop) {
                                dragged = true
                                isDragging = true
                            }
                            if (dragged) {
                                val usable = (size.width - insetPx * 2f).coerceAtLeast(1f)
                                val dtSec =
                                    ((activeChange.uptimeMillis - activeChange.previousUptimeMillis).coerceAtLeast(8L)) /
                                        1000f
                                val dx = kotlin.math.abs(activeChange.position.x - activeChange.previousPosition.x)
                                val instSpeed = (dx / usable / dtSec).coerceIn(0f, 14f)
                                dragSpeed = dragSpeed * 0.45f + instSpeed * 0.55f
                                dragEventSeq += 1
                                val frac = ((activeChange.position.x - insetPx) / usable).coerceIn(0f, 1f)
                                dragPreviewChecked = frac >= 0.5f
                                if (currentUseLiquidGlass && !currentReduceMotion) {
                                    coroutineScope.launch { thumbFraction.snapTo(frac) }
                                }
                            }
                        }
                        val target = dragPreviewChecked ?: !currentChecked
                        if (target != currentChecked) {
                            currentOnCheckedChange(target)
                        }
                    } finally {
                        isDragging = false
                        isActive = false
                        dragPreviewChecked = null
                        dragSpeed = 0f
                    }
                }
            }
        } else {
            Modifier
        }
    Box(
        modifier =
            modifier
                .size(width = trackWidth, height = trackHeight)
                .graphicsLayer { clip = false }
                .then(gestureModifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = trackWidth, height = trackHeight)
                    .clip(CircleShape)
                    .background(trackColor),
        )
        if (useVitroLens && clampedExpand > 0.005f) {
            // Invisible on screen (alpha = 0.001f -> 0/255), but records 100% opaque pixels into
            // lensBackdrop with generous surrounding surface margin so the round glass lens clearly
            // shows both the colored track and the background spacing around its edges.
            Box(
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .requiredSize(width = 84.dp, height = 56.dp)
                        .graphicsLayer { alpha = 0.001f }
                        .captureQuietGlassLensBackdrop(lensBackdrop, enabled = true)
                        .background(opaqueBaseBg),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = trackWidth, height = trackHeight)
                            .clip(CircleShape)
                            .background(trackColor),
                )
            }
        }
        val dotFade = ((clampedExpand - 0.14f) / 0.64f).coerceIn(0f, 1f)
        val solidThumbAlpha = 1f - (dotFade * dotFade * (3f - 2f * dotFade))
        if (solidThumbAlpha > 0.005f) {
            Box(
                modifier =
                    Modifier
                        .offset(x = thumbOffset)
                        .requiredSize(width = lensWidth, height = lensHeight)
                        .graphicsLayer { alpha = solidThumbAlpha }
                        .shadow(if (enabled) 2.dp else 0.dp, CircleShape)
                        .clip(CircleShape)
                        .background(if (enabled) Color.White else Color.White.copy(alpha = 0.65f)),
            )
        }
        val glassLensAlpha = (clampedExpand / 0.45f).coerceIn(0f, 1f)
        val lensSpec = QuietMaterialRole.ACTIVE_LENS.spec()
        if (clampedExpand > 0.005f) {
            Box(
                modifier =
                    Modifier
                        .offset(x = thumbOffset)
                        .requiredSize(width = lensWidth, height = lensHeight)
                        .graphicsLayer { alpha = glassLensAlpha }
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

/**
 * Hairline 4dp slider with a 15dp mineral-accent circular thumb ringed in surface color.
 * Optionally renders a subtle vertical tick at [defaultValue], fills from [bipolarOrigin]
 * instead of the left edge (e.g. for centered ±0 controls), and reports active drag state
 * via [onDragStateChange] for live Drag-to-Ghost previews.
 */
@Composable
fun QuietThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    defaultValue: Float? = null,
    bipolarOrigin: Float? = null,
    height: Dp = 34.dp,
    onDragStateChange: ((Boolean) -> Unit)? = null,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val intervals = if (steps > 0) steps + 1 else 0
    val snapFraction: (Float) -> Float = { raw ->
        val clamped = raw.coerceIn(0f, 1f)
        if (intervals > 0) {
            kotlin.math.round(clamped * intervals) / intervals.toFloat()
        } else {
            clamped
        }
    }
    val density = LocalDensity.current
    val thumbRadiusPx = with(density) { 7.5.dp.toPx() }
    val resetHitRadiusPx = with(density) { 14.dp.toPx() }
    val fraction = snapFraction((value - valueRange.start) / span)
    val defaultFrac = defaultValue?.let { ((it - valueRange.start) / span).coerceIn(0f, 1f) }
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnFinish by rememberUpdatedState(onValueChangeFinished)
    val currentOnDragStateChange by rememberUpdatedState(onDragStateChange)
    val currentFraction by rememberUpdatedState(fraction)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isPressed by remember { mutableStateOf(false) }
    val insideGlass = LocalInsideQuietGlassSurface.current
    val useLiquidGlass = LocalQuietGlassLiquid.current || LocalInsideLiquidGlass.current
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
    val useVitroLens = useLiquidGlass && glassPolicy.allowLiveRefraction && !glassPolicy.reduceMotion && !envFrozen
    val lensBackdrop = rememberQuietGlassLensBackdrop()
    val opaqueBaseBg =
        if (insideGlass) {
            if (chrome.isDark) Color(0xFF2A2927) else Color(0xFFF3F1EC)
        } else {
            (LocalQuietOpaqueSurfaceColor.current ?: chrome.surface).compositeOver(chrome.surface)
        }
    val glassThumbActive = isPressed && useLiquidGlass
    val glassThumbAlpha by animateFloatAsState(
        targetValue = if (glassThumbActive) 1f else 0f,
        animationSpec = tween(durationMillis = 130),
        label = "quiet slider glass thumb alpha",
    )
    val glassThumbWidth by animateDpAsState(
        targetValue = if (glassThumbActive) 42.dp else 16.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.68f),
        label = "quiet slider glass thumb width",
    )
    val glassThumbHeight by animateDpAsState(
        targetValue = if (glassThumbActive) 28.dp else 16.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.68f),
        label = "quiet slider glass thumb height",
    )
    val thumbCenterXDp =
        with(density) {
            val startX = thumbRadiusPx
            val endX = (widthPx - thumbRadiusPx).coerceAtLeast(startX + 1f)
            (startX + (endX - startX) * fraction).toDp()
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .graphicsLayer { clip = false }
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .pointerInput(valueRange, steps, defaultValue, thumbRadiusPx, resetHitRadiusPx) {
                        fun xToFraction(x: Float): Float {
                            val startX = thumbRadiusPx
                            val endX = (widthPx - thumbRadiusPx).coerceAtLeast(startX + 1f)
                            return snapFraction((x - startX) / (endX - startX))
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            isPressed = true
                            val startX = thumbRadiusPx
                            val endX = (widthPx - thumbRadiusPx).coerceAtLeast(startX + 1f)
                            val defaultX = defaultFrac?.let { startX + (endX - startX) * it }
                            val downNearDefault =
                                defaultValue != null &&
                                    defaultX != null &&
                                    kotlin.math.abs(down.position.x - defaultX) <= resetHitRadiusPx
                            val touchSlop = viewConfiguration.touchSlop
                            var dragged = false
                            try {
                                if (downNearDefault) {
                                    defaultValue?.let { currentOnChange(it) }
                                } else {
                                    val initialFrac = xToFraction(down.position.x)
                                    currentOnChange(valueRange.start + initialFrac * span)
                                }
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val activeChange = event.changes.firstOrNull { it.pressed } ?: break
                                    activeChange.consume()
                                    if (!dragged && kotlin.math.abs(activeChange.position.x - down.position.x) > touchSlop) {
                                        dragged = true
                                        currentOnDragStateChange?.invoke(true)
                                    }
                                    if (!downNearDefault || dragged) {
                                        val nextFrac = xToFraction(activeChange.position.x)
                                        if (intervals == 0 || kotlin.math.abs(nextFrac - currentFraction) > 0.0001f) {
                                            currentOnChange(valueRange.start + nextFrac * span)
                                        }
                                    }
                                }
                            } finally {
                                isPressed = false
                                if (dragged) {
                                    currentOnDragStateChange?.invoke(false)
                                }
                                currentOnFinish?.invoke()
                            }
                        }
                    },
        ) {
            val trackHeight = 4.dp.toPx()
            val thumbRadius = 7.5.dp.toPx()
            val ringStroke = 2.dp.toPx()
            val startX = thumbRadius
            val endX = (size.width - thumbRadius).coerceAtLeast(startX + 1f)
            val trackWidth = endX - startX
            val centerY = size.height / 2f
            val thumbX = startX + trackWidth * fraction
            val trackCorner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            drawRoundRect(
                color = chrome.inkMuted.copy(alpha = 0.22f),
                topLeft = Offset(startX, centerY - trackHeight / 2f),
                size = Size(trackWidth, trackHeight),
                cornerRadius = trackCorner,
            )
            val fillStartX: Float
            val fillWidth: Float
            if (bipolarOrigin != null) {
                val originFrac = ((bipolarOrigin - valueRange.start) / span).coerceIn(0f, 1f)
                val originX = startX + trackWidth * originFrac
                fillStartX = minOf(originX, thumbX)
                fillWidth = kotlin.math.abs(thumbX - originX)
            } else {
                fillStartX = startX
                fillWidth = (thumbX - startX).coerceAtLeast(0f)
            }
            if (fillWidth > 0f) {
                drawRoundRect(
                    color = chrome.accent,
                    topLeft = Offset(fillStartX, centerY - trackHeight / 2f),
                    size = Size(fillWidth, trackHeight),
                    cornerRadius = trackCorner,
                )
            }
            if (intervals > 0) {
                val dotRadius = 1.4.dp.toPx()
                for (i in 0..intervals) {
                    val stepFrac = i / intervals.toFloat()
                    if (defaultFrac != null && kotlin.math.abs(stepFrac - defaultFrac) < 0.001f) continue
                    val stepX = startX + trackWidth * stepFrac
                    val filled = stepFrac <= fraction + 0.001f
                    drawCircle(
                        color =
                            if (filled) {
                                chrome.surface.copy(alpha = 0.65f)
                            } else {
                                chrome.inkMuted.copy(alpha = 0.45f)
                            },
                        radius = dotRadius,
                        center = Offset(stepX, centerY),
                    )
                }
            }
            if (defaultFrac != null) {
                val defaultX = startX + trackWidth * defaultFrac
                val tickWidth = 2.dp.toPx()
                val tickHeight = 12.dp.toPx()
                val isAtDefault = kotlin.math.abs(fraction - defaultFrac) < 0.015f
                drawRoundRect(
                    color = chrome.inkMuted.copy(alpha = if (isAtDefault) 0.48f else 0.80f),
                    topLeft = Offset(defaultX - tickWidth / 2f, centerY - tickHeight / 2f),
                    size = Size(tickWidth, tickHeight),
                    cornerRadius = CornerRadius(tickWidth / 2f, tickWidth / 2f),
                )
            }
            val solidThumbAlpha = (1f - glassThumbAlpha).coerceIn(0f, 1f)
            if (solidThumbAlpha > 0.02f) {
                drawCircle(
                    color = Color.Black.copy(alpha = 0.14f * solidThumbAlpha),
                    radius = thumbRadius + ringStroke * 0.5f,
                    center = Offset(thumbX, centerY + 1.dp.toPx()),
                )
                drawCircle(
                    color = chrome.accent.copy(alpha = solidThumbAlpha),
                    radius = thumbRadius,
                    center = Offset(thumbX, centerY),
                )
                drawCircle(
                    color = chrome.surface.copy(alpha = solidThumbAlpha),
                    radius = thumbRadius,
                    center = Offset(thumbX, centerY),
                    style = Stroke(width = ringStroke),
                )
            }
        }
        if (useVitroLens && glassThumbAlpha > 0.01f && widthPx > 1f) {
            val padX = 28.dp
            val padY = 16.dp
            val sliderWidthDp = with(density) { widthPx.toDp() }
            Box(
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier =
                        Modifier
                            .requiredSize(width = sliderWidthDp + padX * 2, height = height + padY * 2)
                            .graphicsLayer { alpha = 0.001f }
                            .captureQuietGlassLensBackdrop(lensBackdrop, enabled = true),
                ) {
                    drawRect(color = opaqueBaseBg)
                    val padXPx = padX.toPx()
                    val trackHeight = 4.dp.toPx()
                    val thumbRadius = 7.5.dp.toPx()
                    val startX = padXPx + thumbRadius
                    val endX = (size.width - padXPx - thumbRadius).coerceAtLeast(startX + 1f)
                    val trackWidth = endX - startX
                    val centerY = size.height / 2f
                    val thumbX = startX + trackWidth * fraction
                    val trackCorner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                    drawRoundRect(
                        color = chrome.inkMuted.copy(alpha = 0.22f),
                        topLeft = Offset(startX, centerY - trackHeight / 2f),
                        size = Size(trackWidth, trackHeight),
                        cornerRadius = trackCorner,
                    )
                    val fillStartX: Float
                    val fillWidth: Float
                    if (bipolarOrigin != null) {
                        val originFrac = ((bipolarOrigin - valueRange.start) / span).coerceIn(0f, 1f)
                        val originX = startX + trackWidth * originFrac
                        fillStartX = minOf(originX, thumbX)
                        fillWidth = kotlin.math.abs(thumbX - originX)
                    } else {
                        fillStartX = startX
                        fillWidth = (thumbX - startX).coerceAtLeast(0f)
                    }
                    if (fillWidth > 0f) {
                        drawRoundRect(
                            color = chrome.accent,
                            topLeft = Offset(fillStartX, centerY - trackHeight / 2f),
                            size = Size(fillWidth, trackHeight),
                            cornerRadius = trackCorner,
                        )
                    }
                    if (intervals > 0) {
                        val dotRadius = 1.4.dp.toPx()
                        for (i in 0..intervals) {
                            val stepFrac = i / intervals.toFloat()
                            if (defaultFrac != null && kotlin.math.abs(stepFrac - defaultFrac) < 0.001f) continue
                            val stepX = startX + trackWidth * stepFrac
                            val filled = stepFrac <= fraction + 0.001f
                            drawCircle(
                                color =
                                    if (filled) {
                                        chrome.surface.copy(alpha = 0.65f)
                                    } else {
                                        chrome.inkMuted.copy(alpha = 0.45f)
                                    },
                                radius = dotRadius,
                                center = Offset(stepX, centerY),
                            )
                        }
                    }
                    if (defaultFrac != null) {
                        val defaultX = startX + trackWidth * defaultFrac
                        val tickWidth = 2.dp.toPx()
                        val tickHeight = 12.dp.toPx()
                        val isAtDefault = kotlin.math.abs(fraction - defaultFrac) < 0.015f
                        drawRoundRect(
                            color = chrome.inkMuted.copy(alpha = if (isAtDefault) 0.48f else 0.80f),
                            topLeft = Offset(defaultX - tickWidth / 2f, centerY - tickHeight / 2f),
                            size = Size(tickWidth, tickHeight),
                            cornerRadius = CornerRadius(tickWidth / 2f, tickWidth / 2f),
                        )
                    }
                }
            }
        }
        if (glassThumbAlpha > 0.02f && widthPx > 1f) {
            Box(
                modifier =
                    Modifier
                        .offset(x = thumbCenterXDp - glassThumbWidth / 2f)
                        .requiredSize(width = glassThumbWidth, height = glassThumbHeight)
                        .graphicsLayer { alpha = glassThumbAlpha }
                        .shadow(4.dp, CircleShape)
                        .quietLiquidGlassActiveLens(
                            active = true,
                            shape = CircleShape,
                            chrome = chrome,
                            lensBackdrop = lensBackdrop,
                            maxRefractionHeightDp = 5f,
                            maxRefractionAmountDp = 8f,
                            expandProgress = glassThumbAlpha,
                        ),
            )
        }
    }
}

/**
 * 14dp horizontal gradient palette bar with a 22dp live-color thumb ringed in pure white.
 */
@Composable
fun QuietPaletteSlider(
    position: Float,
    stops: List<Pair<Float, String>>,
    selectedColor: Color,
    borderColor: Color,
    onPositionChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onPositionChangeFinished: (() -> Unit)? = null,
) {
    val clamped = position.coerceIn(0f, 1f)
    val currentOnChange by rememberUpdatedState(onPositionChange)
    val currentOnFinish by rememberUpdatedState(onPositionChangeFinished)
    val colorStops =
        remember(stops) {
            stops.map { (pos, hex) -> pos to QuietReaderPalettes.parseHexColor(hex) }.toTypedArray()
        }
    var widthPx by remember { mutableFloatStateOf(1f) }

    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                .height(36.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        currentOnChange((offset.x / widthPx).coerceIn(0f, 1f))
                        currentOnFinish?.invoke()
                    }
                }.pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = { currentOnFinish?.invoke() },
                        onDragCancel = { currentOnFinish?.invoke() },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            currentOnChange((change.position.x / widthPx).coerceIn(0f, 1f))
                        },
                    )
                },
    ) {
        val barHeight = 14.dp.toPx()
        val thumbRadius = 11.dp.toPx()
        val startX = thumbRadius
        val endX = (size.width - thumbRadius).coerceAtLeast(startX + 1f)
        val centerY = size.height / 2f
        val thumbX = startX + (endX - startX) * clamped
        val corner = CornerRadius(barHeight / 2f, barHeight / 2f)

        drawRoundRect(
            brush = Brush.horizontalGradient(colorStops = colorStops, startX = startX, endX = endX),
            topLeft = Offset(startX, centerY - barHeight / 2f),
            size = Size(endX - startX, barHeight),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(startX, centerY - barHeight / 2f),
            size = Size(endX - startX, barHeight),
            cornerRadius = corner,
            style = Stroke(width = 1.dp.toPx()),
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.22f),
            radius = thumbRadius + 1.dp.toPx(),
            center = Offset(thumbX, centerY + 1.5.dp.toPx()),
        )
        drawCircle(
            color = selectedColor,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
        )
        drawCircle(
            color = Color.White,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
            style = Stroke(width = 2.5.dp.toPx()),
        )
    }
}

/**
 * Unified borderless segmented control with a recessed track and spring-animated sliding
 * active pill. Maintains clean tonal contrast whether placed directly on `chrome.surface` or
 * nested inside a [QuietGroupCard].
 */
@Composable
fun QuietSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    chrome: QuietChromeTokens = rememberMaterialQuietChrome(),
    modifier: Modifier = Modifier,
    fillWidth: Boolean = true,
    verticalPadding: Dp = if (fillWidth) 8.dp else 6.dp,
) {
    if (!fillWidth) {
        CompactQuietSegmentedControl(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            chrome = chrome,
            verticalPadding = verticalPadding,
            modifier = modifier,
        )
        return
    }
    val count = items.size.coerceAtLeast(1)
    val clampedIndex = selectedIndex.coerceIn(0, count - 1)
    val insideGlass = LocalInsideQuietGlassSurface.current
    val insideLiquid = LocalInsideLiquidGlass.current
    val trackShape = CircleShape
    val pillShape = CircleShape
    val trackFill =
        if (insideGlass) {
            if (chrome.isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.045f)
        } else if (chrome.isDark) {
            Color.Black.copy(alpha = 0.28f)
        } else {
            chrome.ink.copy(alpha = 0.07f)
        }
    val pillFill =
        if (insideGlass) {
            if (chrome.isDark) {
                Color.White.copy(alpha = if (insideLiquid) 0.26f else 0.20f)
            } else {
                Color.White.copy(alpha = if (insideLiquid) 0.84f else 0.88f)
            }
        } else {
            chrome.card
        }
    val pillBorder =
        if (insideGlass) {
            BorderStroke(
                0.75.dp,
                Color.White.copy(alpha = if (chrome.isDark) 0.34f else 0.92f),
            )
        } else {
            null
        }
    val segmentGap = 2.dp
    val density = LocalDensity.current
    var rowHeightPx by remember { mutableIntStateOf(0) }
    var trackHeightPx by remember { mutableIntStateOf(0) }
    var containerWidthPx by remember { mutableIntStateOf(0) }
    val useLiquidGlass = LocalQuietGlassLiquid.current || insideLiquid
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
    val useTopLens = useLiquidGlass && glassPolicy.allowLiveRefraction && !glassPolicy.reduceMotion && !envFrozen
    val lensBackdrop = rememberQuietGlassLensBackdrop()
    val opaqueBaseBg =
        if (insideGlass) {
            androidx.compose.ui.graphics.lerp(
                chrome.surface.copy(alpha = 1f),
                Color.White,
                if (chrome.isDark) 0.14f else 0.30f,
            )
        } else {
            (LocalQuietOpaqueSurfaceColor.current ?: chrome.surface).compositeOver(chrome.surface)
        }
    val wiggle = LocalQuietGlassConfig.current.liquidWiggle.coerceIn(0f, 1f)
    val indexDamping = 0.90f - 0.14f * wiggle
    val expandDamping = 0.88f - 0.12f * wiggle
    var isInteracting by remember { mutableStateOf(false) }
    var dragIndex by remember { mutableStateOf<Float?>(null) }
    var dragSpeedSlotsPerSec by remember { mutableFloatStateOf(0f) }
    var dragEventSeq by remember { mutableIntStateOf(0) }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val isDragging = dragIndex != null
    val targetIndex = (dragIndex ?: clampedIndex.toFloat()).coerceIn(0f, (count - 1).toFloat())
    val effectiveIndex =
        kotlin.math
            .round(targetIndex)
            .toInt()
            .coerceIn(0, count - 1)
    val indexStiffness =
        if (isDragging) {
            (380f - 160f * wiggle).coerceAtLeast(200f)
        } else {
            Spring.StiffnessMediumLow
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
        label = "quiet segmented pill index",
    )
    LaunchedEffect(isDragging, dragEventSeq) {
        if (isDragging && dragSpeedSlotsPerSec > 0.01f) {
            delay(48L)
            dragSpeedSlotsPerSec = 0f
        }
    }
    val settleWiggle = remember { Animatable(0f) }
    var wasDragging by remember { mutableStateOf(false) }
    var prevSelectedIndex by remember { mutableIntStateOf(clampedIndex) }
    LaunchedEffect(isDragging, clampedIndex, glassPolicy.reduceMotion, wiggle) {
        val dragEnded = wasDragging && !isDragging
        val tabChanged = clampedIndex != prevSelectedIndex
        wasDragging = isDragging
        prevSelectedIndex = clampedIndex
        if (!glassPolicy.reduceMotion && wiggle > 0.01f && (dragEnded || (tabChanged && !isDragging))) {
            val impulse = (0.045f + 0.045f * wiggle).coerceAtMost(0.09f)
            settleWiggle.snapTo(impulse)
            settleWiggle.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.36f, stiffness = 520f),
            )
        }
    }
    val travelDistance = kotlin.math.abs(animatedIndex - targetIndex)
    val isLensActive = (isInteracting || isDragging || travelDistance > 0.04f) && useTopLens
    val lensExpand by animateFloatAsState(
        targetValue = if (isLensActive) 1f else 0f,
        animationSpec =
            if (glassPolicy.reduceMotion) {
                snap()
            } else {
                spring(
                    dampingRatio = expandDamping,
                    stiffness = Spring.StiffnessMediumLow,
                )
            },
        label = "quiet segmented lens expand",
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
        label = "quiet segmented velocity stretch",
    )
    val motionStretchX = (velocityStretch * (0.30f + 0.24f * wiggle)).coerceIn(0f, 0.50f)
    val settlePulse = if (glassPolicy.reduceMotion) 0f else settleWiggle.value
    val lensScaleX =
        if (glassPolicy.reduceMotion) {
            1f
        } else {
            (1f + 0.22f * lensExpand + motionStretchX + settlePulse).coerceIn(0.95f, 1.60f)
        }
    val lensScaleY =
        if (glassPolicy.reduceMotion) {
            1f
        } else {
            (1f + 0.68f * lensExpand - motionStretchX * 0.28f - settlePulse * 0.5f).coerceIn(0.95f, 1.78f)
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .onSizeChanged { containerWidthPx = it.width }
                .graphicsLayer { clip = false }
                .pointerInput(count) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isInteracting = true
                        dragSpeedSlotsPerSec = 0f
                        val padPx = 3.dp.toPx()
                        val innerWidth = (size.width - padPx * 2f).coerceAtLeast(1f)
                        val slotW = innerWidth / count
                        val touchSlop = viewConfiguration.touchSlop
                        var dragged = false
                        var latestFloatIdx =
                            (((down.position.x - padPx) / slotW).toInt().coerceIn(0, count - 1)).toFloat()
                        dragIndex = latestFloatIdx
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val activeChange = event.changes.firstOrNull { it.pressed } ?: break
                                activeChange.consume()
                                if (!dragged && kotlin.math.abs(activeChange.position.x - down.position.x) > touchSlop) {
                                    dragged = true
                                }
                                if (dragged) {
                                    val dtSec =
                                        ((activeChange.uptimeMillis - activeChange.previousUptimeMillis).coerceAtLeast(8L)) /
                                            1000f
                                    val dx = kotlin.math.abs(activeChange.position.x - activeChange.previousPosition.x)
                                    val instSpeed = (dx / slotW / dtSec).coerceIn(0f, 14f)
                                    dragSpeedSlotsPerSec = dragSpeedSlotsPerSec * 0.45f + instSpeed * 0.55f
                                    dragEventSeq += 1
                                    latestFloatIdx =
                                        (((activeChange.position.x - padPx) / slotW) - 0.5f)
                                            .coerceIn(0f, (count - 1).toFloat())
                                    dragIndex = latestFloatIdx
                                }
                            }
                            val finalIdx =
                                kotlin.math
                                    .round(latestFloatIdx)
                                    .toInt()
                                    .coerceIn(0, count - 1)
                            currentOnSelect(finalIdx)
                        } finally {
                            isInteracting = false
                            dragIndex = null
                            dragSpeedSlotsPerSec = 0f
                        }
                    }
                },
    ) {
        val maxWidth = with(density) { containerWidthPx.toDp() }
        val innerMaxWidth = (maxWidth - 6.dp).coerceAtLeast(0.dp)
        val segmentWidth = ((innerMaxWidth - segmentGap * (count - 1)) / count).coerceAtLeast(0.dp)
        val slotStridePx = with(density) { (segmentWidth + segmentGap).toPx() }
        val restPillAlpha = if (useTopLens) (1f - lensExpand * 0.62f).coerceIn(0.38f, 1f) else 1f
        val baseHeight = with(density) { rowHeightPx.toDp() }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { trackHeightPx = it.height }
                    .background(trackFill, trackShape)
                    .padding(3.dp),
        ) {
            if (rowHeightPx > 0 && restPillAlpha > 0.02f) {
                Surface(
                    shape = pillShape,
                    color = pillFill,
                    border = pillBorder,
                    shadowElevation =
                        when {
                            insideGlass -> 2.dp
                            chrome.isDark -> 0.dp
                            else -> 1.dp
                        },
                    tonalElevation = 0.dp,
                    modifier =
                        Modifier
                            .offset { IntOffset(kotlin.math.round(animatedIndex * slotStridePx).toInt(), 0) }
                            .width(segmentWidth)
                            .height(baseHeight)
                            .graphicsLayer {
                                val restScaleX = (1f + settlePulse).coerceIn(0.90f, 1.12f)
                                scaleX = restScaleX
                                scaleY = 1f / restScaleX
                                alpha = restPillAlpha
                            },
                ) {}
            }
            Row(
                modifier = Modifier.fillMaxWidth().onSizeChanged { rowHeightPx = it.height },
                horizontalArrangement = Arrangement.spacedBy(segmentGap),
            ) {
                items.forEachIndexed { index, label ->
                    val active = index == effectiveIndex
                    val textColor by animateColorAsState(
                        targetValue = if (active) chrome.ink else chrome.inkMuted,
                        label = "quiet segmented text",
                    )
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .clip(pillShape)
                                .padding(vertical = verticalPadding, horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        // Invisible on screen (alpha = 0.001f), but records 100% opaque track + text into
        // lensBackdrop so the floating glass lens refracts text cleanly without black or flashing boxes.
        if (useTopLens && rowHeightPx > 0 && trackHeightPx > 0 && lensExpand > 0.01f) {
            val trackWidth = maxWidth
            val trackHeight = with(density) { trackHeightPx.toDp() }
            Box(
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .requiredSize(width = trackWidth + 56.dp, height = trackHeight + 56.dp)
                            .graphicsLayer { alpha = 0.001f }
                            .captureQuietGlassLensBackdrop(lensBackdrop, enabled = true)
                            .background(opaqueBaseBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(trackWidth)
                                .background(trackFill, trackShape)
                                .padding(3.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(segmentGap),
                        ) {
                            items.forEachIndexed { index, label ->
                                val active = index == effectiveIndex
                                val textColor = if (active) chrome.ink else chrome.inkMuted
                                Box(
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .clip(pillShape)
                                            .padding(vertical = verticalPadding, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = textColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // Active clear Liquid Glass lens floating ABOVE the track & text, matching LibraryBottomBar.
        // Sized via requiredSize (never graphicsLayer scale) so underlying text stays 1:1 stationary.
        if (useTopLens && rowHeightPx > 0 && lensExpand > 0.01f) {
            val lensWidth = (segmentWidth * lensScaleX).coerceAtLeast(1.dp)
            val lensHeight = (baseHeight * lensScaleY).coerceAtLeast(1.dp)
            Box(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier =
                        Modifier
                            .padding(3.dp)
                            .offset { IntOffset(kotlin.math.round(animatedIndex * slotStridePx).toInt(), 0) }
                            .width(segmentWidth)
                            .height(baseHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    QuietGlassLensPill(
                        isBackdropDark = chrome.isDark,
                        expandProgress = lensExpand,
                        lensBackdrop = lensBackdrop,
                        glassEnabled = useLiquidGlass,
                        liquidGlass = useLiquidGlass,
                        maxRefractionHeightDp = 4.5f,
                        maxRefractionAmountDp = 7f,
                        modifier = Modifier.requiredSize(width = lensWidth, height = lensHeight),
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactQuietSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    chrome: QuietChromeTokens,
    verticalPadding: Dp = 6.dp,
    modifier: Modifier = Modifier,
) {
    val count = items.size.coerceAtLeast(1)
    val clampedIndex = selectedIndex.coerceIn(0, count - 1)
    val insideGlass = LocalInsideQuietGlassSurface.current
    val insideLiquid = LocalInsideLiquidGlass.current
    val trackShape = CircleShape
    val pillShape = CircleShape
    val trackFill =
        if (insideGlass) {
            if (chrome.isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.045f)
        } else if (chrome.isDark) {
            Color.Black.copy(alpha = 0.28f)
        } else {
            chrome.ink.copy(alpha = 0.07f)
        }
    val pillFill =
        if (insideGlass) {
            if (chrome.isDark) {
                Color.White.copy(alpha = if (insideLiquid) 0.26f else 0.20f)
            } else {
                Color.White.copy(alpha = if (insideLiquid) 0.84f else 0.88f)
            }
        } else {
            chrome.card
        }
    val pillBorder =
        if (insideGlass) {
            BorderStroke(
                0.75.dp,
                Color.White.copy(alpha = if (chrome.isDark) 0.34f else 0.92f),
            )
        } else {
            null
        }
    val segmentGap = 2.dp
    val density = LocalDensity.current
    var rowHeightPx by remember { mutableIntStateOf(0) }
    var trackWidthPx by remember { mutableIntStateOf(0) }
    var trackHeightPx by remember { mutableIntStateOf(0) }
    val segmentWidthsPx =
        remember(count) {
            mutableStateListOf<Int>().apply { repeat(count) { add(0) } }
        }
    val gapPx = with(density) { segmentGap.toPx() }
    val useLiquidGlass = LocalQuietGlassLiquid.current || insideLiquid
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
    val useTopLens = useLiquidGlass && glassPolicy.allowLiveRefraction && !glassPolicy.reduceMotion && !envFrozen
    val lensBackdrop = rememberQuietGlassLensBackdrop()
    val opaqueBaseBg =
        if (insideGlass) {
            androidx.compose.ui.graphics.lerp(
                chrome.surface.copy(alpha = 1f),
                Color.White,
                if (chrome.isDark) 0.14f else 0.30f,
            )
        } else {
            (LocalQuietOpaqueSurfaceColor.current ?: chrome.surface).compositeOver(chrome.surface)
        }
    val wiggle = LocalQuietGlassConfig.current.liquidWiggle.coerceIn(0f, 1f)
    val indexDamping = 0.90f - 0.14f * wiggle
    val expandDamping = 0.88f - 0.12f * wiggle
    var isInteracting by remember { mutableStateOf(false) }
    var dragIndex by remember { mutableStateOf<Float?>(null) }
    var dragSpeedSlotsPerSec by remember { mutableFloatStateOf(0f) }
    var dragEventSeq by remember { mutableIntStateOf(0) }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val isDragging = dragIndex != null
    val targetIndex = (dragIndex ?: clampedIndex.toFloat()).coerceIn(0f, (count - 1).toFloat())
    val effectiveIndex =
        kotlin.math
            .round(targetIndex)
            .toInt()
            .coerceIn(0, count - 1)
    val indexStiffness =
        if (isDragging) {
            (380f - 160f * wiggle).coerceAtLeast(200f)
        } else {
            Spring.StiffnessMediumLow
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
        label = "quiet compact segmented pill index",
    )
    LaunchedEffect(isDragging, dragEventSeq) {
        if (isDragging && dragSpeedSlotsPerSec > 0.01f) {
            delay(48L)
            dragSpeedSlotsPerSec = 0f
        }
    }
    val settleWiggle = remember { Animatable(0f) }
    var wasDragging by remember { mutableStateOf(false) }
    var prevSelectedIndex by remember { mutableIntStateOf(clampedIndex) }
    LaunchedEffect(isDragging, clampedIndex, glassPolicy.reduceMotion, wiggle) {
        val dragEnded = wasDragging && !isDragging
        val tabChanged = clampedIndex != prevSelectedIndex
        wasDragging = isDragging
        prevSelectedIndex = clampedIndex
        if (!glassPolicy.reduceMotion && wiggle > 0.01f && (dragEnded || (tabChanged && !isDragging))) {
            val impulse = (0.045f + 0.045f * wiggle).coerceAtMost(0.09f)
            settleWiggle.snapTo(impulse)
            settleWiggle.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.36f, stiffness = 520f),
            )
        }
    }
    val travelDistance = kotlin.math.abs(animatedIndex - targetIndex)
    val isLensActive = (isInteracting || isDragging || travelDistance > 0.04f) && useTopLens
    val lensExpand by animateFloatAsState(
        targetValue = if (isLensActive) 1f else 0f,
        animationSpec =
            if (glassPolicy.reduceMotion) {
                snap()
            } else {
                spring(
                    dampingRatio = expandDamping,
                    stiffness = Spring.StiffnessMediumLow,
                )
            },
        label = "quiet compact segmented lens expand",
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
        label = "quiet compact segmented velocity stretch",
    )
    val motionStretchX = (velocityStretch * (0.30f + 0.24f * wiggle)).coerceIn(0f, 0.50f)
    val settlePulse = if (glassPolicy.reduceMotion) 0f else settleWiggle.value
    val lensScaleX =
        if (glassPolicy.reduceMotion) {
            1f
        } else {
            (1f + 0.22f * lensExpand + motionStretchX + settlePulse).coerceIn(0.95f, 1.60f)
        }
    val lensScaleY =
        if (glassPolicy.reduceMotion) {
            1f
        } else {
            (1f + 0.68f * lensExpand - motionStretchX * 0.28f - settlePulse * 0.5f).coerceIn(0.95f, 1.78f)
        }
    val lowerIdx =
        kotlin.math
            .floor(animatedIndex)
            .toInt()
            .coerceIn(0, count - 1)
    val upperIdx =
        kotlin.math
            .ceil(animatedIndex)
            .toInt()
            .coerceIn(0, count - 1)
    val indexFrac = (animatedIndex - lowerIdx).coerceIn(0f, 1f)
    val lowerOffsetPx = segmentWidthsPx.take(lowerIdx).sum() + lowerIdx * gapPx
    val upperOffsetPx = segmentWidthsPx.take(upperIdx).sum() + upperIdx * gapPx
    val pillOffsetPx = lowerOffsetPx + (upperOffsetPx - lowerOffsetPx) * indexFrac
    val lowerWidthPx = segmentWidthsPx.getOrElse(lowerIdx) { 0 }.toFloat()
    val upperWidthPx = segmentWidthsPx.getOrElse(upperIdx) { 0 }.toFloat()
    val pillWidthDp = with(density) { (lowerWidthPx + (upperWidthPx - lowerWidthPx) * indexFrac).toDp() }
    val baseHeight = with(density) { rowHeightPx.toDp() }
    val restPillAlpha = if (useTopLens) (1f - lensExpand * 0.62f).coerceIn(0.38f, 1f) else 1f

    BoxWithConstraints(
        modifier =
            modifier
                .graphicsLayer { clip = false }
                .pointerInput(count) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isInteracting = true
                        dragSpeedSlotsPerSec = 0f
                        val padPx = 3.dp.toPx()
                        val touchSlop = viewConfiguration.touchSlop
                        var dragged = false

                        fun xToDiscreteIndex(x: Float): Int {
                            var cursor = padPx
                            for (i in 0 until count) {
                                val w = segmentWidthsPx.getOrElse(i) { 0 }.toFloat()
                                if (x <= cursor + w + gapPx / 2f || i == count - 1) return i
                                cursor += w + gapPx
                            }
                            return count - 1
                        }

                        fun xToFloatIndex(x: Float): Float {
                            val centers = FloatArray(count)
                            var cursor = padPx
                            for (i in 0 until count) {
                                val w = segmentWidthsPx.getOrElse(i) { 0 }.toFloat()
                                centers[i] = cursor + w / 2f
                                cursor += w + gapPx
                            }
                            if (count <= 1 || x <= centers[0]) return 0f
                            if (x >= centers[count - 1]) return (count - 1).toFloat()
                            for (i in 0 until count - 1) {
                                if (x <= centers[i + 1]) {
                                    val span = (centers[i + 1] - centers[i]).coerceAtLeast(1f)
                                    return (i + (x - centers[i]) / span).coerceIn(0f, (count - 1).toFloat())
                                }
                            }
                            return (count - 1).toFloat()
                        }
                        var latestFloatIdx = xToDiscreteIndex(down.position.x).toFloat()
                        dragIndex = latestFloatIdx
                        val avgSlotW =
                            ((segmentWidthsPx.sum().toFloat() + gapPx * (count - 1)) / count).coerceAtLeast(1f)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val activeChange = event.changes.firstOrNull { it.pressed } ?: break
                                activeChange.consume()
                                if (!dragged && kotlin.math.abs(activeChange.position.x - down.position.x) > touchSlop) {
                                    dragged = true
                                }
                                if (dragged) {
                                    val dtSec =
                                        ((activeChange.uptimeMillis - activeChange.previousUptimeMillis).coerceAtLeast(8L)) /
                                            1000f
                                    val dx = kotlin.math.abs(activeChange.position.x - activeChange.previousPosition.x)
                                    val instSpeed = (dx / avgSlotW / dtSec).coerceIn(0f, 14f)
                                    dragSpeedSlotsPerSec = dragSpeedSlotsPerSec * 0.45f + instSpeed * 0.55f
                                    dragEventSeq += 1
                                    latestFloatIdx = xToFloatIndex(activeChange.position.x)
                                    dragIndex = latestFloatIdx
                                }
                            }
                            val finalIdx =
                                kotlin.math
                                    .round(latestFloatIdx)
                                    .toInt()
                                    .coerceIn(0, count - 1)
                            currentOnSelect(finalIdx)
                        } finally {
                            isInteracting = false
                            dragIndex = null
                            dragSpeedSlotsPerSec = 0f
                        }
                    }
                },
    ) {
        Box(
            modifier =
                Modifier
                    .onSizeChanged {
                        trackWidthPx = it.width
                        trackHeightPx = it.height
                    }.background(trackFill, trackShape)
                    .padding(3.dp),
        ) {
            if (rowHeightPx > 0 && pillWidthDp > 0.dp && restPillAlpha > 0.02f) {
                Surface(
                    shape = pillShape,
                    color = pillFill,
                    border = pillBorder,
                    shadowElevation =
                        when {
                            insideGlass -> 2.dp
                            chrome.isDark -> 0.dp
                            else -> 1.dp
                        },
                    tonalElevation = 0.dp,
                    modifier =
                        Modifier
                            .offset { IntOffset(kotlin.math.round(pillOffsetPx).toInt(), 0) }
                            .width(pillWidthDp)
                            .height(baseHeight)
                            .graphicsLayer {
                                val restScaleX = (1f + settlePulse).coerceIn(0.90f, 1.12f)
                                scaleX = restScaleX
                                scaleY = 1f / restScaleX
                                alpha = restPillAlpha
                            },
                ) {}
            }
            Row(
                modifier = Modifier.onSizeChanged { rowHeightPx = it.height },
                horizontalArrangement = Arrangement.spacedBy(segmentGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, label ->
                    val active = index == effectiveIndex
                    val textColor by animateColorAsState(
                        targetValue = if (active) chrome.ink else chrome.inkMuted,
                        label = "quiet compact segmented text",
                    )
                    Box(
                        modifier =
                            Modifier
                                .onSizeChanged { size ->
                                    if (index < segmentWidthsPx.size) {
                                        segmentWidthsPx[index] = size.width
                                    }
                                }.clip(pillShape)
                                .padding(vertical = verticalPadding, horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        // Invisible on screen (alpha = 0.001f), but records 100% opaque track + text into
        // lensBackdrop so the floating glass lens refracts text cleanly without black or flashing boxes.
        if (useTopLens && rowHeightPx > 0 && trackWidthPx > 0 && trackHeightPx > 0 && lensExpand > 0.01f) {
            val availableMaxWidth = maxWidth
            val backdropWidth = with(density) { trackWidthPx.toDp() } + 56.dp
            val backdropHeight = with(density) { trackHeightPx.toDp() } + 56.dp
            Box(
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .requiredSize(width = backdropWidth, height = backdropHeight)
                            .graphicsLayer { alpha = 0.001f }
                            .captureQuietGlassLensBackdrop(lensBackdrop, enabled = true)
                            .background(opaqueBaseBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .widthIn(max = availableMaxWidth)
                                .background(trackFill, trackShape)
                                .padding(3.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(segmentGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.forEachIndexed { index, label ->
                                val active = index == effectiveIndex
                                val textColor = if (active) chrome.ink else chrome.inkMuted
                                Box(
                                    modifier =
                                        Modifier
                                            .clip(pillShape)
                                            .padding(vertical = verticalPadding, horizontal = 9.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = textColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // Active clear Liquid Glass lens floating ABOVE the track & text, matching LibraryBottomBar.
        // Sized via requiredSize (never graphicsLayer scale) so underlying text stays 1:1 stationary.
        if (useTopLens && rowHeightPx > 0 && pillWidthDp > 0.dp && lensExpand > 0.01f) {
            val lensWidth = (pillWidthDp * lensScaleX).coerceAtLeast(1.dp)
            val lensHeight = (baseHeight * lensScaleY).coerceAtLeast(1.dp)
            Box(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier =
                        Modifier
                            .padding(3.dp)
                            .offset { IntOffset(kotlin.math.round(pillOffsetPx).toInt(), 0) }
                            .width(pillWidthDp)
                            .height(baseHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    QuietGlassLensPill(
                        isBackdropDark = chrome.isDark,
                        expandProgress = lensExpand,
                        lensBackdrop = lensBackdrop,
                        glassEnabled = useLiquidGlass,
                        liquidGlass = useLiquidGlass,
                        maxRefractionHeightDp = 4.5f,
                        maxRefractionAmountDp = 7f,
                        modifier = Modifier.requiredSize(width = lensWidth, height = lensHeight),
                    )
                }
            }
        }
    }
}

/**
 * Sheet and drawer gesture drag handle that morphs into a clear refractive Liquid Glass capsule
 * while [active] (pressed or dragged) in Liquid Glass mode.
 */
@Composable
fun QuietSheetDragHandle(
    chrome: QuietChromeTokens,
    active: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val useLiquidGlass = LocalQuietGlassLiquid.current || LocalInsideLiquidGlass.current
    val glassActive = active && useLiquidGlass
    val handleWidth by animateDpAsState(
        targetValue = if (glassActive) 56.dp else 36.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.68f),
        label = "quiet drag handle width",
    )
    val handleHeight by animateDpAsState(
        targetValue = if (glassActive) 16.dp else 4.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.68f),
        label = "quiet drag handle height",
    )
    Box(
        modifier =
            modifier
                .width(handleWidth)
                .height(handleHeight)
                .then(
                    if (glassActive) {
                        Modifier
                            .shadow(6.dp, CircleShape)
                            .quietLiquidGlassActiveLens(active = true, shape = CircleShape, chrome = chrome)
                    } else {
                        Modifier
                            .clip(CircleShape)
                            .background(chrome.inkMuted.copy(alpha = 0.35f))
                    },
                ),
    )
}

/**
 * Inline settings row with a left-aligned label (and optional subtitle) and a right-aligned
 * compact [QuietSegmentedControl].
 */
@Composable
fun QuietSegmentedRow(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    chrome: QuietChromeTokens = rememberMaterialQuietChrome(),
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        QuietSegmentedControl(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            chrome = chrome,
            fillWidth = false,
        )
    }
}

/**
 * Unified borderless capsule choice/filter pill matching [QuietSegmentedControl] and [QuietSoftSwitch].
 * Used across filter bars, language selectors, quick presets, and tag pickers.
 */
@Composable
fun QuietChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    chrome: QuietChromeTokens? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val tokens = chrome ?: rememberMaterialQuietChrome()
    val insideGlass = LocalInsideQuietGlassSurface.current
    val shape = RoundedCornerShape(999.dp)
    val unselectedBg =
        if (insideGlass) {
            if (tokens.isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f)
        } else if (tokens.isDark) {
            Color.Black.copy(alpha = 0.24f)
        } else {
            tokens.ink.copy(alpha = 0.06f)
        }
    val containerColor by animateColorAsState(
        targetValue = if (selected) tokens.accentSoft else unselectedBg,
        label = "quiet choice pill bg",
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) tokens.accent else tokens.inkMuted,
        label = "quiet choice pill text",
    )
    val glassPillBorder =
        if (insideGlass && selected) {
            BorderStroke(0.75.dp, tokens.accent.copy(alpha = 0.45f))
        } else {
            null
        }
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(containerColor, shape)
                .then(if (glassPillBorder != null) Modifier.border(glassPillBorder, shape) else Modifier)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                ).padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Soft rounded-corner press highlight for Quiet Reader rows inside cards or lists.
 * Replaces the sharp unclipped rectangular ripple with a gentle rounded light fill on touch.
 */
@Composable
fun Modifier.quietPressHighlight(
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    cornerRadius: Dp = 12.dp,
    enabled: Boolean = true,
    bleedHorizontal: Dp = 0.dp,
    bleedVertical: Dp = 0.dp,
): Modifier =
    quietPressHighlight(
        pressedColor =
            if (chrome.isDark) {
                Color.White.copy(alpha = 0.09f)
            } else {
                chrome.card.copy(alpha = 0.85f)
            },
        onClick = onClick,
        cornerRadius = cornerRadius,
        enabled = enabled,
        bleedHorizontal = bleedHorizontal,
        bleedVertical = bleedVertical,
    )

/**
 * Soft rounded-corner press highlight using an explicit [pressedColor].
 */
@Composable
fun Modifier.quietPressHighlight(
    pressedColor: Color,
    onClick: () -> Unit,
    cornerRadius: Dp = 12.dp,
    enabled: Boolean = true,
    bleedHorizontal: Dp = 0.dp,
    bleedVertical: Dp = 0.dp,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val highlightColor by animateColorAsState(
        targetValue = if (isPressed) pressedColor else Color.Transparent,
        animationSpec = tween(durationMillis = if (isPressed) 60 else 160),
        label = "quiet press highlight",
    )
    val shape = RoundedCornerShape(cornerRadius)
    val bleedModifier =
        if (bleedHorizontal > 0.dp || bleedVertical > 0.dp) {
            Modifier.layout { measurable, constraints ->
                val bleedX = bleedHorizontal.roundToPx()
                val bleedY = bleedVertical.roundToPx()
                val maxW =
                    if (constraints.hasBoundedWidth) {
                        constraints.maxWidth + bleedX * 2
                    } else {
                        constraints.maxWidth
                    }
                val minW = (constraints.minWidth + bleedX * 2).coerceAtMost(maxW)
                val maxH =
                    if (constraints.hasBoundedHeight) {
                        constraints.maxHeight + bleedY * 2
                    } else {
                        constraints.maxHeight
                    }
                val minH = (constraints.minHeight + bleedY * 2).coerceAtMost(maxH)
                val placeable =
                    measurable.measure(
                        constraints.copy(
                            minWidth = minW,
                            maxWidth = maxW,
                            minHeight = minH,
                            maxHeight = maxH,
                        ),
                    )
                layout(
                    width = (placeable.width - bleedX * 2).coerceAtLeast(0),
                    height = (placeable.height - bleedY * 2).coerceAtLeast(0),
                ) {
                    placeable.placeRelative(x = -bleedX, y = -bleedY)
                }
            }
        } else {
            Modifier
        }
    return this
        .then(bleedModifier)
        .clip(shape)
        .background(highlightColor, shape)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

private const val QUIET_CARD_HORIZONTAL_PADDING_DP = 14
private const val QUIET_CARD_VERTICAL_SPACING_DP = 10

/**
 * Full-bleed press highlight for clickable rows inside [QuietGroupCard].
 * Expands the highlight and touch target edge-to-edge horizontally and flush to
 * adjacent [QuietHairlineDivider]s or the card's top/bottom edges, clipped cleanly
 * by [QuietGroupCard]'s rounded corners.
 */
@Composable
fun Modifier.quietCardRowHighlight(
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    enabled: Boolean = true,
): Modifier =
    this
        .quietPressHighlight(
            chrome = chrome,
            onClick = onClick,
            cornerRadius = 0.dp,
            enabled = enabled,
            bleedHorizontal = QUIET_CARD_HORIZONTAL_PADDING_DP.dp,
            bleedVertical = QUIET_CARD_VERTICAL_SPACING_DP.dp,
        ).padding(
            horizontal = QUIET_CARD_HORIZONTAL_PADDING_DP.dp,
            vertical = QUIET_CARD_VERTICAL_SPACING_DP.dp,
        )

/**
 * Ultra-low-contrast grouped container (16dp radius, soft groupBg fill, zero harsh border).
 */
@Composable
fun QuietGroupCard(
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    containerAlpha: Float = 1f,
    border: BorderStroke? = null,
    horizontalPadding: Dp = QUIET_CARD_HORIZONTAL_PADDING_DP.dp,
    verticalPadding: Dp = QUIET_CARD_VERTICAL_SPACING_DP.dp,
    itemSpacing: Dp = QUIET_CARD_VERTICAL_SPACING_DP.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val insideGlass = LocalInsideQuietGlassSurface.current
    val insideLiquid = LocalInsideLiquidGlass.current
    val alphaScale = containerAlpha.coerceIn(0f, 1f)
    val baseBg =
        if (insideGlass) {
            if (chrome.isDark) {
                Color.White.copy(alpha = if (insideLiquid) 0.08f else 0.07f)
            } else {
                Color.White.copy(alpha = if (insideLiquid) 0.34f else 0.44f)
            }
        } else {
            chrome.groupBg
        }
    val cardBg = baseBg.copy(alpha = baseBg.alpha * alphaScale)
    val cardShape = RoundedCornerShape(16.dp)
    val effectiveBorder =
        border ?: if (insideGlass) {
            BorderStroke(
                0.5.dp,
                Color.White.copy(alpha = if (chrome.isDark) 0.14f else 0.48f),
            )
        } else {
            null
        }
    val scaledBorder =
        if (effectiveBorder == null || alphaScale <= 0.01f) {
            null
        } else {
            val brush = effectiveBorder.brush
            if (brush is SolidColor) {
                BorderStroke(effectiveBorder.width, brush.value.copy(alpha = brush.value.alpha * alphaScale))
            } else {
                effectiveBorder
            }
        }
    val parentOpaqueBg = LocalQuietOpaqueSurfaceColor.current ?: chrome.surface
    val resolvedCardBg = cardBg.compositeOver(parentOpaqueBg)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(cardBg)
                .then(if (scaledBorder != null) Modifier.border(scaledBorder, cardShape) else Modifier)
                .padding(
                    horizontal = horizontalPadding,
                    vertical = verticalPadding,
                ),
        verticalArrangement = Arrangement.spacedBy(itemSpacing),
    ) {
        if (insideGlass) {
            content()
        } else {
            CompositionLocalProvider(LocalQuietOpaqueSurfaceColor provides resolvedCardBg) {
                content()
            }
        }
    }
}

/** Hairline divider tuned for QuietGroupCard rows. */
@Composable
fun QuietHairlineDivider(
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = chrome.borderSubtle,
    )
}

/** Label + optional subtitle + QuietSoftSwitch row. */
@Composable
fun QuietSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    chrome: QuietChromeTokens = rememberMaterialQuietChrome(),
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    fullBleedInCard: Boolean = true,
) {
    val pressModifier =
        if (fullBleedInCard) {
            Modifier.quietCardRowHighlight(
                chrome = chrome,
                onClick = { onCheckedChange(!checked) },
                enabled = enabled,
            )
        } else {
            Modifier
                .quietPressHighlight(
                    chrome = chrome,
                    onClick = { onCheckedChange(!checked) },
                    cornerRadius = 12.dp,
                    enabled = enabled,
                    bleedHorizontal = 8.dp,
                    bleedVertical = 4.dp,
                ).padding(horizontal = 8.dp, vertical = 4.dp)
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .then(pressModifier)
                .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) chrome.ink else chrome.ink.copy(alpha = 0.45f),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) chrome.inkMuted else chrome.inkMuted.copy(alpha = 0.65f),
                )
            }
        }
        QuietSoftSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            chrome = chrome,
            enabled = enabled,
        )
    }
}

/** Equal-width underline tab bar (`Theme | Font | Layout | Nav`) with sliding 2dp mineral indicator. */
@Composable
fun QuietUnderlineTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    chrome: QuietChromeTokens = rememberMaterialQuietChrome(),
    modifier: Modifier = Modifier,
    showBottomDivider: Boolean = true,
) {
    val count = labels.size.coerceAtLeast(1)
    val clampedIndex = selectedIndex.coerceIn(0, count - 1)
    Column(modifier = modifier.fillMaxWidth()) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val tabWidth = maxWidth / count
            val indicatorOffset by animateDpAsState(
                targetValue = tabWidth * clampedIndex,
                animationSpec =
                    spring(
                        stiffness = Spring.StiffnessMediumLow,
                        dampingRatio = Spring.DampingRatioNoBouncy,
                    ),
                label = "quiet underline tab indicator",
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    labels.forEachIndexed { index, label ->
                        val active = index == clampedIndex
                        val textColor by animateColorAsState(
                            targetValue = if (active) chrome.ink else chrome.inkMuted,
                            label = "quiet underline tab text",
                        )
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { onSelect(index) }
                                    .padding(start = 4.dp, top = 6.dp, end = 4.dp, bottom = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().height(2.dp)) {
                    Box(
                        modifier =
                            Modifier
                                .offset(x = indicatorOffset)
                                .width(tabWidth)
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(chrome.accent),
                    )
                }
            }
        }
        if (showBottomDivider) {
            HorizontalDivider(thickness = 1.dp, color = chrome.borderSubtle)
        }
    }
}

/** Small 3-swatch horizontal capsule preview (`[bg] [accent] [ink]`) used on theme rows. */
@Composable
fun QuietThemeSwatchCapsules(
    bgHex: String,
    accentHex: String,
    inkHex: String,
    borderColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(bgHex, accentHex, inkHex).forEach { hex ->
            Box(
                modifier =
                    Modifier
                        .size(width = 28.dp, height = 14.dp)
                        .clip(CircleShape)
                        .background(QuietReaderPalettes.parseHexColor(hex))
                        .border(0.75.dp, borderColor, CircleShape),
            )
        }
    }
}

/**
 * Unified bordered search box used across Library, Sources, Reader search, Font search, and Lookup.
 * Features a pill silhouette, 1dp border that highlights on focus, built-in search glyph, and clear button.
 */
@Composable
fun QuietSearchBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    chrome: QuietChromeTokens? = null,
    enabled: Boolean = true,
    showClearButton: Boolean = true,
    autoFocus: Boolean = false,
    onSearch: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    val inkColor = chrome?.ink ?: MaterialTheme.colorScheme.onSurface
    val mutedColor = chrome?.inkMuted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accentColor = chrome?.accent ?: MaterialTheme.colorScheme.primary
    val containerTarget =
        if (isFocused) {
            chrome?.card ?: MaterialTheme.colorScheme.surface
        } else {
            chrome?.groupBg ?: MaterialTheme.colorScheme.surfaceContainerLow
        }
    val borderTarget =
        if (isFocused) {
            accentColor
        } else {
            chrome?.border ?: MaterialTheme.colorScheme.outlineVariant
        }
    val containerColor by animateColorAsState(containerTarget, label = "quiet search bg")
    val borderColor by animateColorAsState(borderTarget, label = "quiet search border")
    val shape = RoundedCornerShape(50)

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .clip(shape)
                .background(containerColor, shape)
                .border(1.dp, borderColor, shape)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QuietSearchGlyph(color = if (isFocused) accentColor else mutedColor)
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = inkColor),
                cursorBrush = SolidColor(accentColor),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused },
            )
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showClearButton && value.isNotEmpty() && enabled) {
            Box(
                modifier =
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (onClear != null) {
                                onClear()
                            } else {
                                onValueChange("")
                            }
                        },
                contentAlignment = Alignment.Center,
            ) {
                QuietClearGlyph(color = mutedColor)
            }
        }
        if (trailingContent != null) {
            trailingContent()
        }
    }
}

/**
 * Unified borderless text input used across dialogs, forms, and settings.
 * Uses a soft filled surface with zero border strokes, an optional clean label above,
 * and optional supporting/error text below.
 */
@Composable
fun QuietTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    readOnly: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    chrome: QuietChromeTokens? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val inkColor = chrome?.ink ?: MaterialTheme.colorScheme.onSurface
    val mutedColor = chrome?.inkMuted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accentColor = chrome?.accent ?: MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val containerTarget =
        when {
            isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.30f)
            isFocused -> chrome?.card ?: MaterialTheme.colorScheme.surfaceContainer
            else -> chrome?.groupBg ?: MaterialTheme.colorScheme.surfaceContainerLow
        }
    val containerColor by animateColorAsState(containerTarget, label = "quiet input bg")
    val shape = if (singleLine) RoundedCornerShape(50) else RoundedCornerShape(16.dp)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color =
                    when {
                        isError -> errorColor
                        isFocused -> accentColor
                        else -> mutedColor
                    },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(shape)
                    .background(containerColor, shape)
                    .padding(horizontal = if (singleLine) 18.dp else 14.dp, vertical = 11.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    readOnly = readOnly,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = maxLines,
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = inkColor),
                    cursorBrush = SolidColor(if (isError) errorColor else accentColor),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isFocused = it.isFocused },
                )
                if (value.isEmpty() && !placeholder.isNullOrBlank()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = mutedColor.copy(alpha = 0.72f),
                        maxLines = if (singleLine) 1 else maxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailingContent != null) {
                trailingContent()
            }
        }
        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) errorColor else mutedColor,
            )
        }
    }
}

/**
 * [TextFieldValue] overload of [QuietTextInput] for selection-aware or read-only selectable fields.
 */
@Composable
fun QuietTextInput(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    readOnly: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    chrome: QuietChromeTokens? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val inkColor = chrome?.ink ?: MaterialTheme.colorScheme.onSurface
    val mutedColor = chrome?.inkMuted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accentColor = chrome?.accent ?: MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val containerTarget =
        when {
            isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.30f)
            isFocused -> chrome?.card ?: MaterialTheme.colorScheme.surfaceContainer
            else -> chrome?.groupBg ?: MaterialTheme.colorScheme.surfaceContainerLow
        }
    val containerColor by animateColorAsState(containerTarget, label = "quiet input tfv bg")
    val shape = if (singleLine) RoundedCornerShape(50) else RoundedCornerShape(16.dp)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color =
                    when {
                        isError -> errorColor
                        isFocused -> accentColor
                        else -> mutedColor
                    },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(shape)
                    .background(containerColor, shape)
                    .padding(horizontal = if (singleLine) 18.dp else 14.dp, vertical = 11.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    readOnly = readOnly,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = maxLines,
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = inkColor),
                    cursorBrush = SolidColor(if (isError) errorColor else accentColor),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isFocused = it.isFocused },
                )
                if (value.text.isEmpty() && !placeholder.isNullOrBlank()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = mutedColor.copy(alpha = 0.72f),
                        maxLines = if (singleLine) 1 else maxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailingContent != null) {
                trailingContent()
            }
        }
        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) errorColor else mutedColor,
            )
        }
    }
}

@Composable
private fun QuietSearchGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(16.dp)) {
        val stroke = 1.6.dp.toPx()
        val radius = size.minDimension * 0.34f
        val center = Offset(size.width * 0.42f, size.height * 0.42f)
        drawCircle(
            color = color,
            radius = radius,
            center = center,
            style = Stroke(width = stroke),
        )
        val startOffset = radius * 0.72f
        drawLine(
            color = color,
            start = Offset(center.x + startOffset, center.y + startOffset),
            end = Offset(size.width * 0.88f, size.height * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun QuietClearGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(13.dp)) {
        val stroke = 1.6.dp.toPx()
        val pad = size.minDimension * 0.18f
        drawLine(
            color = color,
            start = Offset(pad, pad),
            end = Offset(size.width - pad, size.height - pad),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(size.width - pad, pad),
            end = Offset(pad, size.height - pad),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/** Theme-matching toast/snackbar host (light card in light mode, dark card in dark mode). */
@Composable
fun QuietSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val glassEnabled = LocalQuietGlassEnabled.current
    val liquidGlass = LocalQuietGlassLiquid.current
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { data ->
        val isDark = LocalReaderIsDark.current
        val colorScheme = MaterialTheme.colorScheme
        val containerColor = if (isDark) colorScheme.surfaceContainerHigh else colorScheme.surface
        val chrome =
            rememberMaterialQuietChrome().copy(
                isDark = isDark,
                surface = containerColor,
                ink = colorScheme.onSurface,
            )
        val shape = RoundedCornerShape(14.dp)
        QuietGlassSurface(
            chrome = chrome,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            shape = shape,
            color = containerColor,
            contentColor = colorScheme.onSurface,
            border = BorderStroke(0.5.dp, colorScheme.outlineVariant),
            shadowElevation = 6.dp,
            glassEnabled = glassEnabled,
            liquidGlass = liquidGlass,
            isTextOverlay = true,
        ) {
            val adaptiveInk = LocalQuietGlassContentColor.current
            val contentColor = adaptiveInk ?: colorScheme.onSurface
            val actionColor =
                if (adaptiveInk != null) {
                    resolveAdaptiveGlassAccent(colorScheme.primary, adaptiveInk, isDark)
                } else {
                    colorScheme.primary
                }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = data.visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val actionLabel = data.visuals.actionLabel
                if (actionLabel != null) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = actionColor,
                        modifier = Modifier.clickable { data.performAction() },
                    )
                }
            }
        }
    }
}
