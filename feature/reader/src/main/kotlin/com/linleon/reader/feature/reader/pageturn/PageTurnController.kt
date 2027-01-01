package com.linleon.reader.feature.reader.pageturn

import androidx.compose.ui.geometry.Offset
import com.linleon.reader.model.PageTurnStyle
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure dual-spine inextensibility clamp for Physical Paper Curl.
 *
 * Enforces that a peeled point [px], [py] grabbed at right-edge height [cy] stays within
 * Euclidean distance `hypot(w, cy)` of the top spine `(0, 0)` and `hypot(w, h - cy)` of
 * the bottom spine `(0, h)`. This prevents paper stretching or tearing at any curl height.
 */
fun clampCurlToSpine(
    px: Float,
    py: Float,
    w: Float,
    h: Float,
    cy: Float,
): Offset {
    if (w <= 0f || h <= 0f) return Offset(px, py)
    val clampedCy = cy.coerceIn(0f, h)
    val rTop = hypot(w, clampedCy)
    val rBot = hypot(w, h - clampedCy)

    val dTop = hypot(px, py)
    val dBot = hypot(px, py - h)
    if (dTop <= rTop && dBot <= rBot) {
        return Offset(px, py)
    }

    // Project onto top-spine circle if outside it; accept if inside bottom-spine circle.
    if (dTop > rTop && dTop > 1e-6f) {
        val scaleTop = rTop / dTop
        val tx = px * scaleTop
        val ty = py * scaleTop
        if (hypot(tx, ty - h) <= rBot + 1e-4f) {
            return Offset(tx, ty)
        }
    }

    // Project onto bottom-spine circle if outside it; accept if inside top-spine circle.
    if (dBot > rBot && dBot > 1e-6f) {
        val scaleBot = rBot / dBot
        val bx = px * scaleBot
        val by = h + (py - h) * scaleBot
        if (hypot(bx, by) <= rTop + 1e-4f) {
            return Offset(bx, by)
        }
    }

    // Both single-circle projections lie outside the opposite circle, so the closest point
    // in the convex lens B((0,0), rTop) ∩ B((0,h), rBot) is one of its two corners (±w, cy).
    val distRight = hypot(px - w, py - clampedCy)
    val distLeft = hypot(px + w, py - clampedCy)
    return if (distRight <= distLeft) Offset(w, clampedCy) else Offset(-w, clampedCy)
}

/**
 * Unified gesture router, fling velocity evaluator, spring-back animator, and haptic
 * trigger for the procedural page-turn engines.
 */
class PageTurnController(
    initialPage: Int = 0,
    totalPages: Int = 1,
    initialStyle: PageTurnStyle = PageTurnStyle.PHYSICAL_CURL,
    private val onPageCommitted: (Int) -> Unit = {},
    private val onHapticTick: () -> Unit = {},
    private val onTearTick: (Float) -> Unit = {},
    private val onPlaySound: (PageTurnStyle) -> Unit = {},
    private val onPlayDirectionalSound: ((PageTurnStyle, PageTurnDirection) -> Unit)? = null,
    private val onStateChanged: () -> Unit = {},
) {
    var currentPage: Int = initialPage.coerceAtLeast(0)
        private set

    var pageCount: Int = totalPages.coerceAtLeast(1)
        private set

    var style: PageTurnStyle = initialStyle
        set(value) {
            if (field != value) {
                field = value
                cancelActiveTurn()
            }
        }

    var speedMultiplier: Float = 1.0f

    var progress: Float = 0f
        private set

    var isDragging: Boolean = false
        private set

    var animMode: PageTurnAnimMode = PageTurnAnimMode.IDLE
        private set

    var direction: PageTurnDirection = PageTurnDirection.NEXT
        private set

    var curlAnchorYNorm: Float = 0.55f
        private set

    var pointerPx: Offset = Offset.Zero
        private set

    var displayedPointerPx: Offset = Offset.Zero
        private set

    var releaseStartPx: Offset = Offset.Zero
        private set

    var releaseT: Float = 0f
        private set

    var ridgePushYNorm: Float = 0.55f
        private set

    var originNorm: Offset = Offset(0.75f, 0.5f)
        private set

    var turnId: Int = 0
        private set

    private var dragStartPx: Offset = Offset.Zero
    private var dragStartEdgePx: Offset = Offset.Zero
    private var dragCatchUpElapsedSec: Float = DRAG_CATCHUP_DURATION_SEC
    private var viewportW: Float = 1080f
    private var viewportH: Float = 1920f
    private var ridgeDetentFired: Boolean = false
    private var lastTearTickProgress: Float = 0f
    private var animDurationSec: Float = 0.42f
    private var animElapsedSec: Float = 0f
    private var animStartProgress: Float = 0f

    val isCatchingUp: Boolean
        get() =
            isDragging &&
                style.interactionMode == PageTurnInteractionMode.DRAG_EDGE &&
                direction == PageTurnDirection.NEXT &&
                dragCatchUpElapsedSec < DRAG_CATCHUP_DURATION_SEC

    val isActive: Boolean
        get() = isDragging || animMode != PageTurnAnimMode.IDLE || progress > 0f

    val targetPage: Int
        get() =
            when (direction) {
                PageTurnDirection.NEXT -> (currentPage + 1).coerceAtMost(pageCount - 1)
                PageTurnDirection.PREVIOUS -> (currentPage - 1).coerceAtLeast(0)
            }

    /** True when the renderer should reverse `fromPage`/`toPage` and invert progress for a backward turn. */
    val usesReversibleBackwardGeometry: Boolean
        get() =
            direction == PageTurnDirection.PREVIOUS &&
                style != PageTurnStyle.SAND_GARDEN &&
                style != PageTurnStyle.TEAR_STRIP &&
                style.interactionMode != PageTurnInteractionMode.TAP_ORIGIN

    fun syncExternalState(
        page: Int,
        total: Int,
        forceRebase: Boolean = false,
    ) {
        pageCount = total.coerceAtLeast(1)
        val clamped = page.coerceIn(0, pageCount - 1)
        val isNonAdjacentJump = kotlin.math.abs(clamped - currentPage) > 1
        if (forceRebase && clamped != currentPage) {
            currentPage = clamped
            cancelActiveTurn()
        } else if (!isActive && clamped != currentPage) {
            currentPage = clamped
        } else if (clamped != currentPage && (currentPage >= pageCount || isNonAdjacentJump)) {
            currentPage = clamped
            cancelActiveTurn()
        }
    }

    fun updateViewport(
        widthPx: Float,
        heightPx: Float,
    ) {
        if (widthPx > 0f) viewportW = widthPx
        if (heightPx > 0f) viewportH = heightPx
    }

    fun cancelActiveTurn() {
        isDragging = false
        animMode = PageTurnAnimMode.IDLE
        progress = 0f
        releaseT = 0f
        dragCatchUpElapsedSec = DRAG_CATCHUP_DURATION_SEC
        ridgeDetentFired = false
        lastTearTickProgress = 0f
    }

    /**
     * Begin an interactive drag gesture at [startPx].
     * Returns `true` if the controller claimed the drag (a valid next/previous page exists).
     */
    fun onDragStart(
        startPx: Offset,
        initialDx: Float = 0f,
    ): Boolean {
        if (animMode != PageTurnAnimMode.IDLE) return false
        if (style.interactionMode == PageTurnInteractionMode.TAP_ORIGIN) return false

        val isLeftSpineZone = startPx.x < viewportW * LEFT_SPINE_ZONE_FRACTION
        val wantsPrevious =
            if ((style == PageTurnStyle.SAND_GARDEN || style == PageTurnStyle.TEAR_STRIP) && initialDx != 0f) {
                initialDx > 0f
            } else {
                isLeftSpineZone || initialDx > 0f
            }

        if (wantsPrevious) {
            if (currentPage <= 0) return false
            direction = PageTurnDirection.PREVIOUS
        } else {
            if (currentPage >= pageCount - 1) return false
            direction = PageTurnDirection.NEXT
        }

        turnId++
        isDragging = true
        animMode = PageTurnAnimMode.IDLE
        dragStartPx = startPx
        lastTearTickProgress = 0f
        if (style == PageTurnStyle.PALM_PUSH) {
            // Keep the physical touch-down X throughout this turn, including release and spring-back.
            originNorm = Offset(startPx.x / max(1f, viewportW), startPx.y / max(1f, viewportH))
        } else if (style == PageTurnStyle.SAND_GARDEN || style == PageTurnStyle.TEAR_STRIP) {
            originNorm =
                Offset(
                    (startPx.x / max(1f, viewportW)).coerceIn(0.05f, 0.95f),
                    (startPx.y / max(1f, viewportH)).coerceIn(0.05f, 0.95f),
                )
        }
        dragStartEdgePx = Offset(viewportW, startPx.y)
        pointerPx = startPx
        val yNorm = (startPx.y / max(1f, viewportH)).coerceIn(0.06f, 0.94f)
        curlAnchorYNorm = yNorm
        if (style.interactionMode == PageTurnInteractionMode.DRAG_EDGE && direction == PageTurnDirection.NEXT) {
            dragCatchUpElapsedSec = 0f
            displayedPointerPx = dragStartEdgePx
        } else if (style.interactionMode == PageTurnInteractionMode.DRAG_EDGE && direction == PageTurnDirection.PREVIOUS) {
            dragCatchUpElapsedSec = DRAG_CATCHUP_DURATION_SEC
            displayedPointerPx = Offset(-viewportW, yNorm * viewportH)
        } else {
            dragCatchUpElapsedSec = DRAG_CATCHUP_DURATION_SEC
            displayedPointerPx = startPx
        }
        releaseStartPx = displayedPointerPx
        releaseT = 0f
        ridgeDetentFired = false
        ridgePushYNorm = yNorm
        progress = 0.001f
        return true
    }

    /** Update an active drag gesture with the current pointer position [currentPx]. */
    fun onDragMove(currentPx: Offset) {
        if (!isDragging) return
        pointerPx = currentPx

        val w = max(1f, viewportW)
        val h = max(1f, viewportH)
        ridgePushYNorm = (currentPx.y / h).coerceIn(0.08f, 0.92f)

        val dx = currentPx.x - dragStartPx.x
        val rawProgress =
            when (direction) {
                PageTurnDirection.NEXT ->
                    when (style.interactionMode) {
                        PageTurnInteractionMode.DRAG_EDGE -> {
                            val clamped = clampCurlToSpine(currentPx.x, currentPx.y, w, h, curlAnchorYNorm * h)
                            pointerPx = clamped
                            updateDisplayedPointerForCatchUp()
                            ((w - displayedPointerPx.x) / (w * 1.45f)).coerceIn(0.001f, 0.995f)
                        }
                        PageTurnInteractionMode.PUSH_SIDE -> {
                            displayedPointerPx = currentPx
                            ((-dx) / (w * 0.82f)).coerceIn(0f, 1f)
                        }
                        PageTurnInteractionMode.DRAG_HORIZONTAL -> {
                            displayedPointerPx = currentPx
                            if (style == PageTurnStyle.TEAR_STRIP) {
                                val travelSpan = max(w * 0.35f, dragStartPx.x)
                                ((-dx) / travelSpan).coerceIn(0f, 1f)
                            } else {
                                ((-dx) / (w * 0.78f)).coerceIn(0f, 1f)
                            }
                        }
                        PageTurnInteractionMode.TAP_ORIGIN -> 0f
                    }
                PageTurnDirection.PREVIOUS -> {
                    val pPrev =
                        if (style == PageTurnStyle.TEAR_STRIP) {
                            val travelSpan = max(w * 0.35f, w - dragStartPx.x)
                            (dx / travelSpan).coerceIn(0f, 1f)
                        } else {
                            (dx / (w * 0.78f)).coerceIn(0f, 1f)
                        }
                    if (style.interactionMode == PageTurnInteractionMode.DRAG_EDGE) {
                        val curlX = -w + pPrev * (2f * w)
                        displayedPointerPx = clampCurlToSpine(curlX, currentPx.y, w, h, curlAnchorYNorm * h)
                    } else {
                        displayedPointerPx = currentPx
                    }
                    pPrev
                }
            }

        progress = rawProgress

        if (
            (style == PageTurnStyle.RIDGE_PUSH || style == PageTurnStyle.PALM_PUSH) &&
            !ridgeDetentFired &&
            progress >= RIDGE_TIP_DETENT_PROGRESS
        ) {
            ridgeDetentFired = true
            onHapticTick()
        } else if (style == PageTurnStyle.TEAR_STRIP && direction == PageTurnDirection.NEXT) {
            if (progress - lastTearTickProgress >= TEAR_TICK_PROGRESS_STEP) {
                lastTearTickProgress = progress
                onHapticTick()
                onTearTick(progress)
            } else if (progress < lastTearTickProgress) {
                lastTearTickProgress = progress
            }
        }
    }

    /**
     * Finish an active drag gesture with horizontal velocity [velocityXPxPerSec] (negative = leftward).
     */
    fun onDragEnd(velocityXPxPerSec: Float) {
        if (!isDragging) return
        isDragging = false
        releaseStartPx = displayedPointerPx
        releaseT = 0f
        animStartProgress = progress
        animElapsedSec = 0f

        val fastCommit =
            when (direction) {
                PageTurnDirection.NEXT -> velocityXPxPerSec < FLING_COMMIT_VELOCITY_PX_PER_SEC
                PageTurnDirection.PREVIOUS -> velocityXPxPerSec > -FLING_COMMIT_VELOCITY_PX_PER_SEC
            }
        val shouldCommit = fastCommit || progress >= style.tipThreshold

        if (shouldCommit) {
            animMode = PageTurnAnimMode.FORWARD
            animDurationSec = computeFinishDurationSec(1f - progress, velocityXPxPerSec)
            emitPlaySound()
        } else {
            animMode = PageTurnAnimMode.SPRING_BACK
            animDurationSec = computeSpringBackDurationSec(progress, velocityXPxPerSec)
        }
    }

    /**
     * Trigger a tap-origin transition (Burn-Through / Fluid Ink Wash) or programmatic turn.
     * Allows interrupting an in-flight Burn-Through or Fluid Ink Wash once the active front
     * has cleared and only trailing smoke/tail remains (immediately committing the in-flight page).
     * Returns `true` if a transition was started.
     */
    fun startProgrammaticTurn(
        dir: PageTurnDirection,
        originNorm: Offset = Offset(if (dir == PageTurnDirection.NEXT) 0.78f else 0.22f, 0.52f),
    ): Boolean {
        if (isDragging) return false
        if (animMode != PageTurnAnimMode.IDLE) {
            if (!canInterruptActiveForwardTurn()) return false
            val committedPage = targetPage
            val canContinue =
                when (dir) {
                    PageTurnDirection.NEXT -> committedPage < pageCount - 1
                    PageTurnDirection.PREVIOUS -> committedPage > 0
                }
            if (!canContinue) return false
            currentPage = committedPage
            animMode = PageTurnAnimMode.IDLE
            progress = 0f
            releaseT = 0f
            ridgeDetentFired = false
            onPageCommitted(committedPage)
        }
        val valid =
            when (dir) {
                PageTurnDirection.NEXT -> currentPage < pageCount - 1
                PageTurnDirection.PREVIOUS -> currentPage > 0
            }
        if (!valid) return false

        turnId++
        direction = dir
        this.originNorm = Offset(originNorm.x.coerceIn(0.05f, 0.95f), originNorm.y.coerceIn(0.05f, 0.95f))
        curlAnchorYNorm = this.originNorm.y
        ridgePushYNorm = this.originNorm.y
        progress = 0.001f
        animStartProgress = 0.001f
        releaseStartPx =
            if (dir == PageTurnDirection.PREVIOUS && style.interactionMode == PageTurnInteractionMode.DRAG_EDGE) {
                Offset(-viewportW, viewportH * curlAnchorYNorm)
            } else {
                Offset(viewportW, viewportH * curlAnchorYNorm)
            }
        pointerPx = releaseStartPx
        displayedPointerPx = releaseStartPx
        releaseT = 0f
        ridgeDetentFired = false
        animElapsedSec = 0f
        animMode = PageTurnAnimMode.FORWARD
        animDurationSec = computeProgrammaticDurationSec()
        emitPlaySound()
        onStateChanged()
        return true
    }

    private fun canInterruptActiveForwardTurn(): Boolean {
        if (isDragging || animMode != PageTurnAnimMode.FORWARD) return false
        val threshold =
            when (style) {
                PageTurnStyle.BURN_THROUGH -> BURN_THROUGH_INTERRUPT_PROGRESS
                PageTurnStyle.FLUID_INK_WASH -> FLUID_INK_INTERRUPT_PROGRESS
                PageTurnStyle.TEAR_STRIP -> TEAR_STRIP_INTERRUPT_PROGRESS
                else -> return false
            }
        return progress >= threshold
    }

    /**
     * Advance active forward, spring-back, or initial edge-to-finger catch-up animations by [deltaSec] seconds.
     * Returns `true` if another frame should be requested.
     */
    fun stepFrame(deltaSec: Float): Boolean {
        val dt = deltaSec.coerceIn(0f, 0.05f)
        if (isDragging) {
            if (!isCatchingUp) return false
            dragCatchUpElapsedSec = (dragCatchUpElapsedSec + dt).coerceAtMost(DRAG_CATCHUP_DURATION_SEC)
            updateDisplayedPointerForCatchUp()
            val w = max(1f, viewportW)
            progress = ((w - displayedPointerPx.x) / (w * 1.45f)).coerceIn(0.001f, 1f)
            return isCatchingUp
        }
        if (animMode == PageTurnAnimMode.IDLE) return false

        animElapsedSec += dt
        val rawT = (animElapsedSec / max(0.05f, animDurationSec)).coerceIn(0f, 1f)

        when (animMode) {
            PageTurnAnimMode.FORWARD -> {
                val easedT =
                    when (style) {
                        PageTurnStyle.PHYSICAL_CURL, PageTurnStyle.PALM_PUSH -> easeOutGentle(rawT)
                        PageTurnStyle.TEAR_STRIP ->
                            if (direction == PageTurnDirection.PREVIOUS) easeOutCubic(rawT) else rawT
                        else -> easeOutCubic(rawT)
                    }
                releaseT = easedT
                progress = (animStartProgress + (1f - animStartProgress) * easedT).coerceIn(0f, 1f)
                if (
                    (style == PageTurnStyle.RIDGE_PUSH || style == PageTurnStyle.PALM_PUSH) &&
                    !ridgeDetentFired &&
                    progress >= RIDGE_TIP_DETENT_PROGRESS
                ) {
                    ridgeDetentFired = true
                    onHapticTick()
                }
                if (rawT >= 1f) {
                    val committedPage = targetPage
                    currentPage = committedPage
                    animMode = PageTurnAnimMode.IDLE
                    progress = 0f
                    releaseT = 0f
                    ridgeDetentFired = false
                    onPageCommitted(committedPage)
                    return false
                }
            }
            PageTurnAnimMode.SPRING_BACK -> {
                val easedT = easeOutQuad(rawT)
                releaseT = easedT
                progress = (animStartProgress * (1f - easedT)).coerceIn(0f, 1f)
                if (rawT >= 1f) {
                    animMode = PageTurnAnimMode.IDLE
                    progress = 0f
                    releaseT = 0f
                    ridgeDetentFired = false
                    return false
                }
            }
            PageTurnAnimMode.IDLE -> return false
        }
        return true
    }

    private fun updateDisplayedPointerForCatchUp() {
        val t = easeOutCubic((dragCatchUpElapsedSec / DRAG_CATCHUP_DURATION_SEC).coerceIn(0f, 1f))
        displayedPointerPx =
            Offset(
                x = dragStartEdgePx.x + (pointerPx.x - dragStartEdgePx.x) * t,
                y = dragStartEdgePx.y + (pointerPx.y - dragStartEdgePx.y) * t,
            )
    }

    /** Build the current frame's [TurnRenderParams], automatically handling reversible backward geometry. */
    fun buildRenderParams(
        deltaSec: Float,
        paperBackColor: Int,
        paperTextureBitmap: android.graphics.Bitmap? = null,
        paperNormalBitmap: android.graphics.Bitmap? = null,
        paperTextureTileRepeat: Boolean = true,
        paperTextureAlpha: Float = 0f,
        paperNormalStrength: Float = 0f,
        showBackFaceText: Boolean = true,
        density: Float = 2.75f,
        isDark: Boolean = false,
        lightX: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_X,
        lightY: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_Y,
        lightZ: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_Z,
        lightIntensity: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_INTENSITY,
        lightWarmth: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_WARMTH,
    ): TurnRenderParams {
        val effectiveProgress =
            if (usesReversibleBackwardGeometry) {
                (1f - progress).coerceIn(0f, 1f)
            } else {
                progress.coerceIn(0f, 1f)
            }
        return TurnRenderParams(
            progress = effectiveProgress,
            isDragging = isDragging,
            animMode = animMode,
            direction = direction,
            curlAnchorYNorm = curlAnchorYNorm,
            pointerPx = displayedPointerPx,
            releaseStartPx = releaseStartPx,
            releaseT = releaseT,
            ridgePushYNorm = ridgePushYNorm,
            originNorm = originNorm,
            deltaSec = deltaSec,
            paperBackColor = paperBackColor,
            turnId = turnId,
            paperTextureBitmap = paperTextureBitmap,
            paperNormalBitmap = paperNormalBitmap,
            paperTextureTileRepeat = paperTextureTileRepeat,
            paperTextureAlpha = paperTextureAlpha,
            paperNormalStrength = paperNormalStrength,
            showBackFaceText = showBackFaceText,
            density = density,
            isDark = isDark,
            lightX = lightX,
            lightY = lightY,
            lightZ = lightZ,
            lightIntensity = lightIntensity,
            lightWarmth = lightWarmth,
        )
    }

    private fun effectiveAutoSpeedMultiplier(): Float =
        if (style.interactionMode == PageTurnInteractionMode.TAP_ORIGIN ||
            style == PageTurnStyle.SAND_GARDEN ||
            style == PageTurnStyle.TEAR_STRIP
        ) {
            speedMultiplier
                .takeIf { it.isFinite() }
                ?.coerceIn(
                    com.linleon.reader.model.ReaderSettings.MIN_PAGE_TURN_SPEED_MULTIPLIER,
                    com.linleon.reader.model.ReaderSettings.MAX_PAGE_TURN_SPEED_MULTIPLIER,
                ) ?: 1.0f
        } else {
            1.0f
        }

    private fun computeFinishDurationSec(
        remaining: Float,
        velocityXPxPerSec: Float = 0f,
    ): Float {
        val safeSpeed = effectiveAutoSpeedMultiplier()
        val velocityBoost = 1f + (abs(velocityXPxPerSec) / 2600f).coerceIn(0f, 1.2f)
        if (style == PageTurnStyle.PHYSICAL_CURL) {
            val w = max(1f, viewportW)
            val h = max(1f, viewportH)
            val anchorY = curlAnchorYNorm * h
            val endX = if (direction == PageTurnDirection.NEXT) -w else w
            val dist2d = hypot(endX - releaseStartPx.x, anchorY - releaseStartPx.y)
            val normDist = (dist2d / (2f * w)).coerceIn(0.25f, 1.15f)
            // Sublinear scaling keeps small flips and big diagonal triangle folds in roughly
            // the same fall window (~0.20s-0.28s) so larger triangle folds fall faster.
            return (0.26f * normDist.pow(0.30f) / (safeSpeed * velocityBoost)).coerceIn(0.11f, 0.28f)
        }
        if (style == PageTurnStyle.TEAR_STRIP) {
            val tearBoost = 1f + (abs(velocityXPxPerSec) / 3600f).coerceIn(0f, 0.45f)
            if (direction == PageTurnDirection.PREVIOUS) {
                return ((0.24f + 0.16f * remaining.coerceIn(0f, 1f)) / (safeSpeed * tearBoost)).coerceIn(0.18f, 1.4f)
            }
            // Always reserve time for the severed halves to tumble cleanly even after a 95% drag.
            return ((0.48f + 0.24f * remaining.coerceIn(0f, 1f)) / (safeSpeed * tearBoost)).coerceIn(0.34f, 2.2f)
        }
        if (style == PageTurnStyle.PALM_PUSH) {
            val palmBoost = 1f + (abs(velocityXPxPerSec) / 3600f).coerceIn(0f, 0.45f)
            // Reserve enough follow-through time so the buckled sheet arcs over the spine and exits gracefully.
            return ((0.38f + 0.28f * remaining.coerceIn(0f, 1f)) / (safeSpeed * palmBoost)).coerceIn(0.30f, 1.4f)
        }
        val base =
            when (style) {
                PageTurnStyle.BURN_THROUGH -> 1.58f
                PageTurnStyle.FLUID_INK_WASH -> 0.80f
                PageTurnStyle.SAND_GARDEN -> 1.20f
                PageTurnStyle.RIDGE_PUSH -> 0.46f
                PageTurnStyle.PALM_PUSH -> 0.66f
                PageTurnStyle.PHYSICAL_CURL -> 0.26f
                PageTurnStyle.TEAR_STRIP -> 0.72f
                PageTurnStyle.SLIDE, PageTurnStyle.NONE -> 0.30f
            }
        return (base * max(0.35f, remaining) / (safeSpeed * velocityBoost)).coerceIn(0.12f, 20.0f)
    }

    private fun emitPlaySound() {
        val directional = onPlayDirectionalSound
        if (directional != null) {
            directional(style, direction)
        } else {
            onPlaySound(style)
        }
    }

    private fun computeSpringBackDurationSec(
        distance: Float,
        velocityXPxPerSec: Float = 0f,
    ): Float {
        val safeSpeed = effectiveAutoSpeedMultiplier()
        val velocityBoost = 1f + (abs(velocityXPxPerSec) / 3000f).coerceIn(0f, 0.5f)
        if (style == PageTurnStyle.PHYSICAL_CURL) {
            val w = max(1f, viewportW)
            val h = max(1f, viewportH)
            val anchorY = curlAnchorYNorm * h
            val returnX = if (direction == PageTurnDirection.NEXT) w else -w
            val dist2d = hypot(returnX - releaseStartPx.x, anchorY - releaseStartPx.y)
            val normDist = (dist2d / (1.5f * w)).coerceIn(0.20f, 1.15f)
            return (0.25f * normDist.pow(0.30f) / (safeSpeed * velocityBoost)).coerceIn(0.18f, 0.26f)
        }
        return (0.34f * max(0.55f, distance.coerceAtLeast(0f).pow(0.6f)) / (safeSpeed * velocityBoost))
            .coerceIn(0.17f, 0.34f)
    }

    private fun computeProgrammaticDurationSec(): Float {
        val base =
            when (style) {
                PageTurnStyle.BURN_THROUGH -> 1.68f
                PageTurnStyle.FLUID_INK_WASH -> 0.88f
                PageTurnStyle.SAND_GARDEN -> 1.35f
                PageTurnStyle.TEAR_STRIP -> if (direction == PageTurnDirection.PREVIOUS) 0.42f else 0.78f
                PageTurnStyle.RIDGE_PUSH -> 0.58f
                PageTurnStyle.PALM_PUSH -> 0.76f
                PageTurnStyle.PHYSICAL_CURL -> 0.42f
                PageTurnStyle.SLIDE, PageTurnStyle.NONE -> 0.32f
            }
        val safeSpeed = effectiveAutoSpeedMultiplier()
        return (base / safeSpeed).coerceIn(0.18f, 20.0f)
    }

    companion object {
        const val FLING_COMMIT_VELOCITY_PX_PER_SEC = -950f
        const val RIDGE_TIP_DETENT_PROGRESS = 0.62f
        const val BURN_THROUGH_INTERRUPT_PROGRESS = 0.78f
        const val FLUID_INK_INTERRUPT_PROGRESS = 0.85f
        const val TEAR_STRIP_INTERRUPT_PROGRESS = 0.74f
        const val TEAR_TICK_PROGRESS_STEP = 0.065f
        const val LEFT_SPINE_ZONE_FRACTION = 0.15f
        const val DRAG_CATCHUP_DURATION_SEC = 0.10f

        private fun easeOutCubic(t: Float): Float {
            val inv = 1f - t.coerceIn(0f, 1f)
            return 1f - inv * inv * inv
        }

        private fun easeOutQuad(t: Float): Float {
            val inv = 1f - t.coerceIn(0f, 1f)
            return 1f - inv * inv
        }

        private fun easeOutGentle(t: Float): Float {
            val inv = 1f - t.coerceIn(0f, 1f)
            return 1f - inv.pow(1.45f)
        }
    }
}
