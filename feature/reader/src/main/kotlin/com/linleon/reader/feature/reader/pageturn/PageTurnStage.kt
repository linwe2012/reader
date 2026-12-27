package com.linleon.reader.feature.reader.pageturn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.pageLeft
import androidx.compose.ui.semantics.pageRight
import androidx.compose.ui.semantics.semantics
import com.linleon.reader.feature.reader.TextInlineAnnotation
import com.linleon.reader.feature.reader.style.PaperMaterialMaps
import com.linleon.reader.feature.reader.style.resolvePaperMaterialMaps
import com.linleon.reader.feature.reader.text.RenderedPage
import com.linleon.reader.model.PageTurnStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Hardware-accelerated Compose [Canvas] host for the four procedural page-turn engines
 * ([PageTurnStyle.PHYSICAL_CURL], [PageTurnStyle.RIDGE_PUSH],
 * [PageTurnStyle.BURN_THROUGH], and [PageTurnStyle.FLUID_INK_WASH]).
 *
 * Pre-warms adjacent offscreen `ARGB_8888` page bitmaps on [Dispatchers.Default], drives
 * 60–120 FPS VSync frame stepping via [withFrameNanos], and exposes TalkBack page semantics.
 */
@Composable
internal fun PageTurnStage(
    pages: List<RenderedPage>,
    currentPage: Int,
    style: PageTurnStyle,
    speedMultiplier: Float,
    soundEnabled: Boolean,
    renderConfig: PageBitmapRenderConfig,
    chapterTitleProvider: (Int) -> String,
    footerRightProvider: (Int) -> String,
    annotationsByLine: Map<Int, List<TextInlineAnnotation>>,
    onPageCommitted: (Int) -> Unit,
    controllerRef: (PageTurnController?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val viewConfig = LocalViewConfiguration.current

    val latestOnPageCommitted by rememberUpdatedState(onPageCommitted)
    val latestSoundEnabled by rememberUpdatedState(soundEnabled)
    val latestChapterProvider by rememberUpdatedState(chapterTitleProvider)
    val latestFooterProvider by rememberUpdatedState(footerRightProvider)
    val latestAnnotations by rememberUpdatedState(annotationsByLine)

    val soundSynth = remember { PageSoundSynthesizer() }
    DisposableEffect(Unit) {
        onDispose { soundSynth.release() }
    }

    val bitmapCache = remember { TextPageBitmapCache() }
    val physicalCurlRenderer = remember { PhysicalCurlRenderer() }
    val ridgePushRenderer = remember { RidgePushRenderer() }
    val burnThroughRenderer = remember { BurnThroughRenderer() }
    val fluidInkWashRenderer = remember { FluidInkWashRenderer() }

    val paperMaterial by produceState<PaperMaterialMaps?>(
        null,
        renderConfig.backgroundTexture,
        renderConfig.textureIntensity,
        renderConfig.isDark,
        renderConfig.customTexturePath,
        renderConfig.customTextureTileRepeat,
    ) {
        value =
            withContext(Dispatchers.Default) {
                resolvePaperMaterialMaps(
                    texture = renderConfig.backgroundTexture,
                    intensity = renderConfig.textureIntensity,
                    isDark = renderConfig.isDark,
                    customTexturePath = renderConfig.customTexturePath,
                    customTextureTileRepeat = renderConfig.customTextureTileRepeat,
                )
            }
    }

    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var bitmapVersion by remember { mutableIntStateOf(0) }
    var lastFrameDeltaSec by remember { mutableIntStateOf(16) }

    val controller =
        remember {
            PageTurnController(
                initialPage = currentPage,
                totalPages = pages.size.coerceAtLeast(1),
                initialStyle = style,
                onPageCommitted = { committed -> latestOnPageCommitted(committed) },
                onHapticTick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                onPlaySound = { activeStyle ->
                    if (latestSoundEnabled) {
                        soundSynth.play(activeStyle)
                    }
                },
                onStateChanged = { frameTick++ },
            )
        }

    DisposableEffect(controller) {
        controllerRef(controller)
        onDispose { controllerRef(null) }
    }

    LaunchedEffect(style) {
        controller.style = style
        burnThroughRenderer.reset()
        fluidInkWashRenderer.reset()
        frameTick++
    }

    LaunchedEffect(speedMultiplier) {
        controller.speedMultiplier = speedMultiplier
    }

    LaunchedEffect(currentPage, pages.size) {
        controller.syncExternalState(currentPage, pages.size.coerceAtLeast(1))
        frameTick++
    }

    // Configure exact-viewport bitmap cache and pre-warm current +/- 1 pages.
    LaunchedEffect(viewportWidthPx, viewportHeightPx, renderConfig, pages, controller.currentPage) {
        if (viewportWidthPx <= 0 || viewportHeightPx <= 0 || pages.isEmpty()) return@LaunchedEffect
        bitmapCache.configure(viewportWidthPx, viewportHeightPx, renderConfig, pages)
        val center = controller.currentPage.coerceIn(0, pages.lastIndex)
        bitmapCache.ensurePage(
            pageIndex = center,
            pages = pages,
            config = renderConfig,
            chapterTitleProvider = latestChapterProvider,
            footerRightProvider = latestFooterProvider,
            annotationsByLine = latestAnnotations,
        )
        bitmapVersion++
        launch {
            if (center + 1 <= pages.lastIndex) {
                bitmapCache.ensurePage(
                    pageIndex = center + 1,
                    pages = pages,
                    config = renderConfig,
                    chapterTitleProvider = latestChapterProvider,
                    footerRightProvider = latestFooterProvider,
                    annotationsByLine = latestAnnotations,
                )
                bitmapVersion++
            }
        }
        launch {
            if (center - 1 >= 0) {
                bitmapCache.ensurePage(
                    pageIndex = center - 1,
                    pages = pages,
                    config = renderConfig,
                    chapterTitleProvider = latestChapterProvider,
                    footerRightProvider = latestFooterProvider,
                    annotationsByLine = latestAnnotations,
                )
                bitmapVersion++
            }
        }
    }

    // VSync frame loop while an animation is playing.
    LaunchedEffect(controller.animMode, controller.isDragging, frameTick) {
        if (!controller.isActive || controller.isDragging) return@LaunchedEffect
        var prevNanos = 0L
        while (controller.animMode != PageTurnAnimMode.IDLE) {
            withFrameNanos { nowNanos ->
                val dt =
                    if (prevNanos == 0L) {
                        1f / 60f
                    } else {
                        ((nowNanos - prevNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    }
                prevNanos = nowNanos
                lastFrameDeltaSec = (dt * 1000f).toInt().coerceIn(4, 50)
                controller.stepFrame(dt)
                frameTick = nowNanos
            }
        }
    }

    val activeRenderer: PageTurnRenderer =
        when (style) {
            PageTurnStyle.PHYSICAL_CURL -> physicalCurlRenderer
            PageTurnStyle.RIDGE_PUSH -> ridgePushRenderer
            PageTurnStyle.BURN_THROUGH -> burnThroughRenderer
            PageTurnStyle.FLUID_INK_WASH -> fluidInkWashRenderer
            PageTurnStyle.SLIDE, PageTurnStyle.NONE -> physicalCurlRenderer
        }

    Canvas(
        modifier =
            modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    viewportWidthPx = size.width
                    viewportHeightPx = size.height
                    controller.updateViewport(size.width.toFloat(), size.height.toFloat())
                }.semantics {
                    pageRight {
                        val started = controller.startProgrammaticTurn(PageTurnDirection.NEXT)
                        if (started) frameTick++
                        started
                    }
                    pageLeft {
                        val started = controller.startProgrammaticTurn(PageTurnDirection.PREVIOUS)
                        if (started) frameTick++
                        started
                    }
                }.pointerInput(style, viewConfig.touchSlop) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                        var dragStarted = false
                        var touchSlopExceeded = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (dragStarted) {
                                    val velocity = velocityTracker.calculateVelocity()
                                    controller.onDragEnd(velocity.x)
                                    frameTick++
                                }
                                break
                            }

                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val delta = change.positionChange()
                            val totalDx = change.position.x - startPos.x
                            val totalDy = change.position.y - startPos.y

                            if (!touchSlopExceeded) {
                                if (abs(totalDx) > viewConfig.touchSlop && abs(totalDx) > abs(totalDy) * 1.1f) {
                                    touchSlopExceeded = true
                                    if (style.interactionMode == PageTurnInteractionMode.TAP_ORIGIN) {
                                        // Allow horizontal swipe to also trigger burn/ink turn from swipe origin.
                                        val dir =
                                            if (totalDx < 0f) PageTurnDirection.NEXT else PageTurnDirection.PREVIOUS
                                        val w = size.width.coerceAtLeast(1).toFloat()
                                        val h = size.height.coerceAtLeast(1).toFloat()
                                        if (controller.startProgrammaticTurn(dir, Offset(startPos.x / w, startPos.y / h))) {
                                            frameTick++
                                        }
                                        change.consume()
                                        break
                                    } else {
                                        dragStarted = controller.onDragStart(startPos, initialDx = totalDx)
                                        if (dragStarted) {
                                            controller.onDragMove(change.position)
                                            change.consume()
                                            frameTick++
                                        }
                                    }
                                } else if (abs(totalDy) > viewConfig.touchSlop * 1.4f) {
                                    // Vertical gesture — yield to edge sliders or system bars.
                                    break
                                }
                            } else if (dragStarted && delta != Offset.Zero) {
                                controller.onDragMove(change.position)
                                change.consume()
                                frameTick++
                            }
                        }
                    }
                },
    ) {
        // Read reactive ticks so Compose invalidates the draw phase cleanly at 60–120 FPS.
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick

        @Suppress("UNUSED_VARIABLE")
        val bmpTick = bitmapVersion

        val curIdx = controller.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val targetIdx = controller.targetPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))

        val curBmp = bitmapCache.getCached(curIdx) ?: return@Canvas
        val targetBmp = bitmapCache.getCached(targetIdx) ?: curBmp

        val fromBmp: android.graphics.Bitmap
        val toBmp: android.graphics.Bitmap
        if (controller.usesReversibleBackwardGeometry) {
            fromBmp = targetBmp
            toBmp = curBmp
        } else {
            fromBmp = curBmp
            toBmp = targetBmp
        }

        val material = paperMaterial
        val params =
            controller.buildRenderParams(
                deltaSec = lastFrameDeltaSec / 1000f,
                paperBackColor = renderConfig.backgroundArgb,
                paperTextureBitmap = material?.textureBitmap,
                paperNormalBitmap = material?.normalBitmap,
                paperTextureTileRepeat = material?.tileRepeat ?: true,
                paperTextureAlpha = material?.textureAlpha ?: 0f,
                paperNormalStrength = material?.normalStrength ?: 0f,
            )

        drawIntoCanvas { composeCanvas ->
            activeRenderer.draw(
                canvas = composeCanvas.nativeCanvas,
                width = size.width,
                height = size.height,
                fromPage = fromBmp,
                toPage = toBmp,
                params = params,
            )
        }
    }
}
