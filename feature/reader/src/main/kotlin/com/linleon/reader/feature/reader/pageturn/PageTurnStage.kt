package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.pageLeft
import androidx.compose.ui.semantics.pageRight
import androidx.compose.ui.semantics.semantics
import com.linleon.reader.feature.reader.style.PaperMaterialMaps
import com.linleon.reader.feature.reader.style.resolvePaperMaterialMaps
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.CoverLightConfig
import com.linleon.reader.model.PageTurnStyle
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Paper surface styling needed by procedural 2.5D page-turn shaders (backface fill and paper normal maps). */
internal data class PagePaperStyleConfig(
    val backgroundArgb: Int,
    val backgroundTexture: BackgroundTexture = BackgroundTexture.NONE,
    val textureIntensity: Float = 0.45f,
    val isDark: Boolean = false,
    val customTexturePath: String? = null,
    val customTextureTileRepeat: Boolean = true,
)

/**
 * Generation-guarded LRU bitmap cache for single-engine Compose [GraphicsLayer] page captures.
 * Invalidates automatically whenever viewport dimensions, visual capture signature, or page list identity changes.
 */
internal class ComposePageBitmapCache<T : Any>(
    private val maxEntries: Int = 5,
) {
    private val cache = LinkedHashMap<Int, T>(maxEntries + 1, 0.75f, true)
    private var widthPx: Int = 0
    private var heightPx: Int = 0
    private var activeSignature: Any? = null
    private var activePagesRef: Any? = null

    @Volatile
    var renderGeneration: Long = 0L
        private set

    @Synchronized
    fun configure(
        width: Int,
        height: Int,
        captureSignature: Any,
        pagesRef: Any,
    ): Long {
        if (width <= 0 || height <= 0) return renderGeneration
        if (width != widthPx || height != heightPx || captureSignature != activeSignature || pagesRef !== activePagesRef) {
            widthPx = width
            heightPx = height
            activeSignature = captureSignature
            activePagesRef = pagesRef
            cache.clear()
            renderGeneration++
        }
        return renderGeneration
    }

    @Synchronized
    fun getCached(pageIndex: Int): T? = cache[pageIndex]

    @Synchronized
    fun put(
        pageIndex: Int,
        generation: Long,
        bitmap: T,
    ): Boolean {
        if (generation != renderGeneration) return false
        cache[pageIndex] = bitmap
        while (cache.size > maxEntries) {
            val eldestKey =
                cache.entries
                    .iterator()
                    .next()
                    .key
            cache.remove(eldestKey)
        }
        return true
    }

    @Synchronized
    fun evictAll() {
        cache.clear()
        renderGeneration++
    }
}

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

/** Pre-compiles the selected page-turn style's AGSL RuntimeShader off the UI thread for instant first flip. */
fun prewarmPageTurnShader(style: PageTurnStyle) {
    when (style) {
        PageTurnStyle.PHYSICAL_CURL -> PhysicalCurlRenderer.prewarmShader()
        PageTurnStyle.RIDGE_PUSH -> RidgePushRenderer.prewarmShader()
        PageTurnStyle.PALM_PUSH -> PalmPushRenderer.prewarmShader()
        PageTurnStyle.BURN_THROUGH -> BurnThroughRenderer.prewarmShader()
        PageTurnStyle.FLUID_INK_WASH -> FluidInkWashRenderer.prewarmShader()
        PageTurnStyle.SAND_GARDEN, PageTurnStyle.TEAR_STRIP, PageTurnStyle.SLIDE, PageTurnStyle.NONE -> Unit
    }
}

private fun createPageTurnRenderer(style: PageTurnStyle): PageTurnRenderer =
    when (style) {
        PageTurnStyle.PHYSICAL_CURL, PageTurnStyle.SLIDE, PageTurnStyle.NONE -> PhysicalCurlRenderer()
        PageTurnStyle.RIDGE_PUSH -> RidgePushRenderer()
        PageTurnStyle.PALM_PUSH -> PalmPushRenderer()
        PageTurnStyle.BURN_THROUGH -> BurnThroughRenderer()
        PageTurnStyle.FLUID_INK_WASH -> FluidInkWashRenderer()
        PageTurnStyle.SAND_GARDEN -> SandGardenRenderer()
        PageTurnStyle.TEAR_STRIP -> TearStripRenderer()
    }

/**
 * Single-engine host for the four procedural 2.5D page-turn styles
 * ([PageTurnStyle.PHYSICAL_CURL], [PageTurnStyle.RIDGE_PUSH],
 * [PageTurnStyle.BURN_THROUGH], and [PageTurnStyle.FLUID_INK_WASH]).
 *
 * At rest, renders the live Compose [pageContent] directly (preserving identical typography,
 * layout, text selection, and TTS tap-to-jump with Slide/None modes, with zero GPU shader cost).
 * Pre-captures `current` and `current ± 1` pages via Compose [GraphicsLayer] into a 5-slot LRU
 * cache and renders the 2.5D GPU shader overlay only during active turns and the 1-frame commit
 * handoff.
 */
@Composable
internal fun PageTurnStage(
    pageCount: Int,
    pagesIdentity: Any,
    currentPage: Int,
    style: PageTurnStyle,
    speedMultiplier: Float,
    soundEnabled: Boolean,
    soundVolume: Float = ReaderSettings.DEFAULT_PAGE_TURN_SOUND_VOLUME,
    showBackFaceText: Boolean,
    paperStyle: PagePaperStyleConfig,
    captureSignature: Any,
    pageContent: @Composable (pageIndex: Int, interactive: Boolean) -> Unit,
    onPageCommitted: (Int) -> Unit,
    controllerRef: (PageTurnController?) -> Unit,
    lightConfig: CoverLightConfig = CoverLightConfig(),
    onPageTurnActiveChanged: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val safePageCount = pageCount.coerceAtLeast(1)
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val viewConfig = LocalViewConfiguration.current
    val density = LocalDensity.current.density
    val hostView = LocalView.current

    val latestOnPageCommitted by rememberUpdatedState(onPageCommitted)
    val latestSoundEnabled by rememberUpdatedState(soundEnabled)
    val latestSoundVolume by rememberUpdatedState(soundVolume)
    val latestOnPageTurnActiveChanged by rememberUpdatedState(onPageTurnActiveChanged)

    val soundSynth = remember(context) { PageSoundSynthesizer(context.applicationContext) }
    DisposableEffect(Unit) {
        onDispose {
            latestOnPageTurnActiveChanged?.invoke(false)
            soundSynth.release()
        }
    }

    val bitmapCache = remember { ComposePageBitmapCache<Bitmap>(maxEntries = 5) }
    val bitmapPinStore = remember { PageTurnBitmapPinStore<Bitmap>(isValid = { !it.isRecycled }) }
    // Lazily create only the active style's renderer on a background thread so opening the reader
    // never compiles unused AGSL shaders on the main thread.
    val renderersByStyle = remember { mutableStateMapOf<PageTurnStyle, PageTurnRenderer>() }

    val paperMaterial by produceState<PaperMaterialMaps?>(
        null,
        paperStyle.backgroundTexture,
        paperStyle.textureIntensity,
        paperStyle.isDark,
        paperStyle.customTexturePath,
        paperStyle.customTextureTileRepeat,
    ) {
        value =
            withContext(Dispatchers.Default) {
                resolvePaperMaterialMaps(
                    texture = paperStyle.backgroundTexture,
                    intensity = paperStyle.textureIntensity,
                    isDark = paperStyle.isDark,
                    customTexturePath = paperStyle.customTexturePath,
                    customTextureTileRepeat = paperStyle.customTextureTileRepeat,
                )
            }
    }

    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var animSessionId by remember { mutableIntStateOf(0) }
    var bitmapVersion by remember { mutableIntStateOf(0) }
    var lastFrameDeltaSec by remember { mutableFloatStateOf(1f / 120f) }

    val captureGeneration =
        remember(viewportWidthPx, viewportHeightPx, captureSignature, pagesIdentity) {
            bitmapCache.configure(viewportWidthPx, viewportHeightPx, captureSignature, pagesIdentity)
        }

    val controller =
        remember {
            PageTurnController(
                initialPage = currentPage,
                totalPages = safePageCount,
                initialStyle = style,
                onPageCommitted = { committed ->
                    bitmapPinStore.onPageCommitted(committed, bitmapCache.renderGeneration)
                    latestOnPageCommitted(committed)
                },
                onHapticTick = {
                    val feedbackType =
                        if (style == PageTurnStyle.TEAR_STRIP) {
                            HapticFeedbackType.TextHandleMove
                        } else {
                            HapticFeedbackType.LongPress
                        }
                    haptic.performHapticFeedback(feedbackType)
                },
                onTearTick = { tearProgress ->
                    if (latestSoundEnabled) {
                        soundSynth.playTearTick(tearProgress, volume = latestSoundVolume)
                    }
                },
                onPlayDirectionalSound = { activeStyle, activeDirection ->
                    if (latestSoundEnabled) {
                        soundSynth.play(activeStyle, activeDirection, volume = latestSoundVolume)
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
        val resolvedStyle =
            when (style) {
                PageTurnStyle.SLIDE, PageTurnStyle.NONE -> PageTurnStyle.PHYSICAL_CURL
                else -> style
            }
        if (resolvedStyle !in renderersByStyle) {
            val built = withContext(Dispatchers.Default) { createPageTurnRenderer(resolvedStyle) }
            renderersByStyle[resolvedStyle] = built
        }
        renderersByStyle[PageTurnStyle.BURN_THROUGH]?.reset()
        renderersByStyle[PageTurnStyle.FLUID_INK_WASH]?.reset()
        renderersByStyle[PageTurnStyle.SAND_GARDEN]?.reset()
        renderersByStyle[PageTurnStyle.TEAR_STRIP]?.reset()
        frameTick++
    }

    LaunchedEffect(speedMultiplier) {
        controller.speedMultiplier = speedMultiplier
    }

    var lastSyncedPagesIdentity by remember { mutableStateOf(pagesIdentity) }
    LaunchedEffect(currentPage, safePageCount, pagesIdentity) {
        val pagesChanged = lastSyncedPagesIdentity !== pagesIdentity
        lastSyncedPagesIdentity = pagesIdentity
        controller.syncExternalState(currentPage, safePageCount, forceRebase = pagesChanged)
        frameTick++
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

    // Coarse page-turn transition signal so glass chrome can freeze backdrop sampling during
    // active drag/commit/cancel turns without triggering per-frame recomposition.
    val isTurnMotionActive =
        remember(frameTick, animSessionId) {
            controller.isActive || controller.animMode != PageTurnAnimMode.IDLE || controller.isCatchingUp
        }
    LaunchedEffect(isTurnMotionActive) {
        latestOnPageTurnActiveChanged?.invoke(isTurnMotionActive)
    }

    val activeRenderer: PageTurnRenderer? =
        when (style) {
            PageTurnStyle.SLIDE, PageTurnStyle.NONE -> renderersByStyle[PageTurnStyle.PHYSICAL_CURL]
            else -> renderersByStyle[style]
        }

    val displayedCenterPage = currentPage.coerceIn(0, safePageCount - 1)
    val prevPage = (displayedCenterPage - 1).takeIf { it >= 0 }
    val nextPage = (displayedCenterPage + 1).takeIf { it < safePageCount }
    val commitSrcRect = remember { Rect() }
    val commitDstRect = remember { RectF() }

    Box(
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
                                if (change.isConsumed) {
                                    break
                                }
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
        // Offscreen capture slots for adjacent pages (records GraphicsLayer without drawing pixels).
        if (prevPage != null) {
            key(prevPage) {
                PageCaptureSlot(
                    pageIndex = prevPage,
                    drawOnScreen = false,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    captureGeneration = captureGeneration,
                    bitmapCache = bitmapCache,
                    onCaptured = { bitmapVersion++ },
                    pageContent = pageContent,
                )
            }
        }
        if (nextPage != null) {
            key(nextPage) {
                PageCaptureSlot(
                    pageIndex = nextPage,
                    drawOnScreen = false,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    captureGeneration = captureGeneration,
                    bitmapCache = bitmapCache,
                    onCaptured = { bitmapVersion++ },
                    pageContent = pageContent,
                )
            }
        }

        // Live resting page: rendered directly by Compose for identical typography & full interactivity.
        key(displayedCenterPage) {
            PageCaptureSlot(
                pageIndex = displayedCenterPage,
                drawOnScreen = true,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                captureGeneration = captureGeneration,
                bitmapCache = bitmapCache,
                onCaptured = { bitmapVersion++ },
                pageContent = pageContent,
            )
        }

        // 2.5D GPU turn overlay: draws only during active turns or the 1-frame post-commit handoff.
        Canvas(modifier = Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick

            @Suppress("UNUSED_VARIABLE")
            val bmpTick = bitmapVersion

            val curIdx = controller.currentPage.coerceIn(0, safePageCount - 1)
            val isTurnActive = controller.isActive
            val awaitingCommitSync = !isTurnActive && curIdx != displayedCenterPage
            if (!isTurnActive && !awaitingCommitSync) {
                return@Canvas
            }

            val targetIdx = controller.targetPage.coerceIn(0, safePageCount - 1)
            val resolved =
                bitmapPinStore.resolve(
                    currentPage = curIdx,
                    targetPage = targetIdx,
                    isActive = isTurnActive,
                    isSpringBack = controller.animMode == PageTurnAnimMode.SPRING_BACK,
                    usesReversibleBackward = controller.usesReversibleBackwardGeometry,
                    renderGeneration = bitmapCache.renderGeneration,
                    cacheLookup = { idx -> bitmapCache.getCached(idx) },
                ) ?: return@Canvas

            if (awaitingCommitSync) {
                drawIntoCanvas { composeCanvas ->
                    commitSrcRect.set(0, 0, resolved.fromBitmap.width, resolved.fromBitmap.height)
                    commitDstRect.set(0f, 0f, size.width, size.height)
                    composeCanvas.nativeCanvas.drawBitmap(resolved.fromBitmap, commitSrcRect, commitDstRect, null)
                }
                return@Canvas
            }

            val material = paperMaterial
            val rawParams =
                controller.buildRenderParams(
                    deltaSec = lastFrameDeltaSec,
                    paperBackColor = paperStyle.backgroundArgb,
                    paperTextureBitmap = material?.textureBitmap,
                    paperNormalBitmap = material?.normalBitmap,
                    paperTextureTileRepeat = material?.tileRepeat ?: true,
                    paperTextureAlpha = material?.textureAlpha ?: 0f,
                    paperNormalStrength = material?.normalStrength ?: 0f,
                    showBackFaceText = showBackFaceText,
                    density = density,
                    isDark = paperStyle.isDark,
                    lightX = lightConfig.x,
                    lightY = lightConfig.y,
                    lightZ = lightConfig.z,
                    lightIntensity = lightConfig.intensity,
                    lightWarmth = lightConfig.warmth,
                )
            val params =
                if (resolved.targetReady) {
                    rawParams
                } else {
                    rawParams.copy(progress = 0f, isDragging = false, animMode = PageTurnAnimMode.IDLE)
                }

            val renderer = activeRenderer ?: return@Canvas
            drawIntoCanvas { composeCanvas ->
                renderer.draw(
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
}

/**
 * Notifies the enclosing [PageCaptureSlot] that async page media (e.g. embedded images)
 * finished loading so only that page's cached snapshot is re-captured with the loaded pixels.
 */
internal val LocalOnPageMediaLoaded = compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun PageCaptureSlot(
    pageIndex: Int,
    drawOnScreen: Boolean,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    captureGeneration: Long,
    bitmapCache: ComposePageBitmapCache<Bitmap>,
    onCaptured: () -> Unit,
    pageContent: @Composable (pageIndex: Int, interactive: Boolean) -> Unit,
) {
    val captureLayer: GraphicsLayer = rememberGraphicsLayer()
    val recordedRevision = remember(pageIndex, captureGeneration) { intArrayOf(-1) }
    var mediaRevision by remember(pageIndex, captureGeneration) { mutableIntStateOf(0) }
    val notifyMediaLoaded: () -> Unit = remember(pageIndex, captureGeneration) { { mediaRevision += 1 } }
    val latestOnCaptured by rememberUpdatedState(onCaptured)

    LaunchedEffect(pageIndex, captureGeneration, viewportWidthPx, viewportHeightPx, mediaRevision) {
        if (viewportWidthPx <= 0 || viewportHeightPx <= 0) return@LaunchedEffect
        if (mediaRevision == 0 && bitmapCache.getCached(pageIndex)?.let { !it.isRecycled } == true) return@LaunchedEffect
        // A warm image can draw before this effect starts. Wait for that exact revision
        // without clearing a completed record or accepting a previous placeholder.
        val requestedRevision = mediaRevision
        var waitFrames = 0
        while (recordedRevision[0] != requestedRevision && waitFrames < MAX_CAPTURE_WAIT_FRAMES) {
            withFrameNanos { }
            waitFrames++
        }
        if (recordedRevision[0] != requestedRevision) return@LaunchedEffect
        // Wait one frame after record() so the render thread commits the display list before snapshot.
        withFrameNanos { }
        val captured = runCatching { captureLayer.toImageBitmap().asAndroidBitmap() }.getOrNull()
        if (captured != null && captured.width > 0 && captured.height > 0 && !captured.isRecycled) {
            if (bitmapCache.put(pageIndex, captureGeneration, captured)) {
                latestOnCaptured()
            }
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .then(if (drawOnScreen) Modifier else Modifier.clearAndSetSemantics {})
                .drawWithContent {
                    if (size.width > 0f && size.height > 0f) {
                        val revision = mediaRevision
                        captureLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        recordedRevision[0] = revision
                        if (drawOnScreen) {
                            drawLayer(captureLayer)
                        }
                    } else if (drawOnScreen) {
                        drawContent()
                    }
                },
    ) {
        CompositionLocalProvider(LocalOnPageMediaLoaded provides notifyMediaLoaded) {
            pageContent(pageIndex, drawOnScreen)
        }
    }
}

private const val MAX_CAPTURE_WAIT_FRAMES = 12
