package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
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

/** Pinned page bitmap reference decoupled from invalidatable LRU cache slots. */
internal data class PinnedPageBitmap<T : Any>(
    val pageIndex: Int,
    val generation: Long,
    val bitmap: T,
)

/** Resolved frame bitmaps for [PageTurnStage] guaranteeing no empty canvas or post-commit flash. */
internal data class TurnBitmapResolution<T : Any>(
    val fromBitmap: T,
    val toBitmap: T,
    val targetReady: Boolean,
)

/**
 * Separately pins the visible resting bitmap and active turn `from`/`to` bitmaps so that:
 * - LRU cache evictions or config invalidations never produce a blank canvas frame.
 * - Resolved target bitmaps remain pinned through commit (including backward turns where the
 *   stage swaps `fromPage` and `toPage`).
 * - Cancelled turns (`SPRING_BACK`) hold the starting bitmap through settle.
 * - Missing target bitmaps hold the last complete frame rather than flashing empty.
 *
 * Traces only synthetic page IDs (`page#<index>`) and render generations (never private text).
 */
internal class PageTurnBitmapPinStore<T : Any>(
    private val isValid: (T) -> Boolean = { true },
    private val traceSink: (String) -> Unit = { msg -> runCatching { Log.d("PageTurnPin", msg) } },
) {
    var pinnedVisible: PinnedPageBitmap<T>? = null
        private set
    private var pinnedCurrentForTurn: PinnedPageBitmap<T>? = null
    private var pinnedTargetForTurn: PinnedPageBitmap<T>? = null

    fun resolve(
        currentPage: Int,
        targetPage: Int,
        isActive: Boolean,
        isSpringBack: Boolean,
        usesReversibleBackward: Boolean,
        renderGeneration: Long,
        cacheLookup: (Int) -> T?,
    ): TurnBitmapResolution<T>? {
        val cachedCur = cacheLookup(currentPage)?.takeIf(isValid)
        if (cachedCur != null) {
            val prev = pinnedVisible
            if (prev == null || prev.pageIndex != currentPage || prev.generation != renderGeneration || prev.bitmap !== cachedCur) {
                pinnedVisible = PinnedPageBitmap(currentPage, renderGeneration, cachedCur)
                traceSink("pin_visible page=#$currentPage gen=$renderGeneration")
            }
        }

        val resolvedCur =
            cachedCur
                ?: pinnedCurrentForTurn?.takeIf { it.pageIndex == currentPage && isValid(it.bitmap) }?.bitmap
                ?: pinnedTargetForTurn?.takeIf { it.pageIndex == currentPage && isValid(it.bitmap) }?.bitmap
                ?: pinnedVisible?.takeIf { isValid(it.bitmap) }?.bitmap
                ?: return null

        if (!isActive) {
            pinnedCurrentForTurn = null
            pinnedTargetForTurn = null
            return TurnBitmapResolution(fromBitmap = resolvedCur, toBitmap = resolvedCur, targetReady = true)
        }

        val cachedTarget = cacheLookup(targetPage)?.takeIf(isValid)
        val resolvedTarget =
            cachedTarget
                ?: pinnedTargetForTurn?.takeIf { it.pageIndex == targetPage && isValid(it.bitmap) }?.bitmap
                ?: pinnedCurrentForTurn?.takeIf { it.pageIndex == targetPage && isValid(it.bitmap) }?.bitmap
                ?: pinnedVisible?.takeIf { it.pageIndex == targetPage && isValid(it.bitmap) }?.bitmap

        if (pinnedCurrentForTurn?.pageIndex != currentPage || pinnedCurrentForTurn?.let { !isValid(it.bitmap) } == true) {
            pinnedCurrentForTurn = PinnedPageBitmap(currentPage, renderGeneration, resolvedCur)
        }
        if (resolvedTarget != null) {
            if (pinnedTargetForTurn?.pageIndex != targetPage || pinnedTargetForTurn?.bitmap !== resolvedTarget) {
                pinnedTargetForTurn = PinnedPageBitmap(targetPage, renderGeneration, resolvedTarget)
                traceSink(
                    "pin_turn cur=#$currentPage target=#$targetPage gen=$renderGeneration rev=$usesReversibleBackward",
                )
            }
        }

        val targetReady = targetPage == currentPage || resolvedTarget != null
        if (!targetReady) {
            // Hold the starting bitmap / last complete frame when target is not yet available.
            val holdBmp =
                if (isSpringBack) {
                    pinnedCurrentForTurn?.takeIf { isValid(it.bitmap) }?.bitmap ?: resolvedCur
                } else {
                    resolvedCur
                }
            traceSink("hold_missing_target cur=#$currentPage target=#$targetPage gen=$renderGeneration")
            return TurnBitmapResolution(fromBitmap = holdBmp, toBitmap = holdBmp, targetReady = false)
        }

        val finalTarget = resolvedTarget ?: resolvedCur
        return if (usesReversibleBackward) {
            TurnBitmapResolution(fromBitmap = finalTarget, toBitmap = resolvedCur, targetReady = true)
        } else {
            TurnBitmapResolution(fromBitmap = resolvedCur, toBitmap = finalTarget, targetReady = true)
        }
    }

    fun onPageCommitted(
        committedPage: Int,
        renderGeneration: Long,
    ) {
        val promoted =
            pinnedTargetForTurn?.takeIf { it.pageIndex == committedPage && isValid(it.bitmap) }
                ?: pinnedCurrentForTurn?.takeIf { it.pageIndex == committedPage && isValid(it.bitmap) }
        if (promoted != null) {
            pinnedVisible = promoted
            traceSink("commit_promote page=#$committedPage gen=${promoted.generation} curGen=$renderGeneration")
        }
        pinnedCurrentForTurn = null
        pinnedTargetForTurn = null
    }
}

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
    showBackFaceText: Boolean,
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
    val density = LocalDensity.current.density
    val hostView = LocalView.current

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
    val bitmapPinStore = remember { PageTurnBitmapPinStore<Bitmap>(isValid = { !it.isRecycled }) }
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
    var animSessionId by remember { mutableIntStateOf(0) }
    var bitmapVersion by remember { mutableIntStateOf(0) }
    var lastFrameDeltaSec by remember { mutableFloatStateOf(1f / 120f) }

    val controller =
        remember {
            PageTurnController(
                initialPage = currentPage,
                totalPages = pages.size.coerceAtLeast(1),
                initialStyle = style,
                onPageCommitted = { committed ->
                    bitmapPinStore.onPageCommitted(committed, bitmapCache.renderGeneration)
                    latestOnPageCommitted(committed)
                },
                onHapticTick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                onPlaySound = { activeStyle ->
                    if (latestSoundEnabled) {
                        soundSynth.play(activeStyle)
                    }
                },
                onStateChanged = {
                    animSessionId++
                    frameTick++
                },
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

    // VSync frame loop for release animations and the 0.10s edge-to-finger drag catch-up.
    LaunchedEffect(animSessionId) {
        if (controller.animMode == PageTurnAnimMode.IDLE && !controller.isCatchingUp) return@LaunchedEffect
        val nominalRefreshHz = hostView.display?.refreshRate?.takeIf { it >= 30f } ?: 60f
        val initialDt = (1f / nominalRefreshHz).coerceIn(0.001f, 0.05f)
        var prevNanos = 0L
        while (controller.animMode != PageTurnAnimMode.IDLE || controller.isCatchingUp) {
            withFrameNanos { nowNanos ->
                val dt =
                    if (prevNanos == 0L) {
                        initialDt
                    } else {
                        ((nowNanos - prevNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    }
                prevNanos = nowNanos
                lastFrameDeltaSec = dt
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
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                if (dragStarted) {
                                    controller.onDragEnd(0f)
                                    animSessionId++
                                    frameTick++
                                }
                                break
                            }
                            if (!change.pressed) {
                                if (dragStarted) {
                                    val velocity = velocityTracker.calculateVelocity()
                                    controller.onDragEnd(velocity.x)
                                    animSessionId++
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
                                            animSessionId++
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

        val resolved =
            bitmapPinStore.resolve(
                currentPage = curIdx,
                targetPage = targetIdx,
                isActive = controller.isActive,
                isSpringBack = controller.animMode == PageTurnAnimMode.SPRING_BACK,
                usesReversibleBackward = controller.usesReversibleBackwardGeometry,
                renderGeneration = bitmapCache.renderGeneration,
                cacheLookup = { idx -> bitmapCache.getCached(idx) },
            ) ?: return@Canvas

        val material = paperMaterial
        val rawParams =
            controller.buildRenderParams(
                deltaSec = lastFrameDeltaSec,
                paperBackColor = renderConfig.backgroundArgb,
                paperTextureBitmap = material?.textureBitmap,
                paperNormalBitmap = material?.normalBitmap,
                paperTextureTileRepeat = material?.tileRepeat ?: true,
                paperTextureAlpha = material?.textureAlpha ?: 0f,
                paperNormalStrength = material?.normalStrength ?: 0f,
                showBackFaceText = showBackFaceText,
                density = density,
                isDark = renderConfig.isDark,
            )
        val params =
            if (resolved.targetReady) {
                rawParams
            } else {
                rawParams.copy(progress = 0f, isDragging = false, animMode = PageTurnAnimMode.IDLE)
            }

        drawIntoCanvas { composeCanvas ->
            activeRenderer.draw(
                canvas = composeCanvas.nativeCanvas,
                width = size.width,
                height = size.height,
                fromPage = resolved.fromBitmap,
                toPage = resolved.toBitmap,
                params = params,
            )
        }
    }
}
