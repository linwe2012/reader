package com.linleon.reader.feature.reader.pageturn

import androidx.compose.ui.geometry.Offset
import com.linleon.reader.model.PageTurnStyle
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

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
    private val onPlaySound: (PageTurnStyle) -> Unit = {},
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

    var releaseStartPx: Offset = Offset.Zero
        private set

    var releaseT: Float = 0f
        private set

    var ridgePushYNorm: Float = 0.55f
        private set

    var originNorm: Offset = Offset(0.75f, 0.5f)
        private set

    private var dragStartPx: Offset = Offset.Zero
    private var viewportW: Float = 1080f
    private var viewportH: Float = 1920f
    private var ridgeDetentFired: Boolean = false
    private var animDurationSec: Float = 0.42f
    private var animElapsedSec: Float = 0f
    private var animStartProgress: Float = 0f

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
                style.interactionMode != PageTurnInteractionMode.TAP_ORIGIN

    fun syncExternalState(
        page: Int,
        total: Int,
    ) {
        pageCount = total.coerceAtLeast(1)
        val clamped = page.coerceIn(0, pageCount - 1)
        if (!isActive && clamped != currentPage) {
            currentPage = clamped
        } else if (clamped != currentPage && currentPage >= pageCount) {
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
        ridgeDetentFired = false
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
        val wantsPrevious = isLeftSpineZone || initialDx > 0f

        if (wantsPrevious) {
            if (currentPage <= 0) return false
            direction = PageTurnDirection.PREVIOUS
        } else {
            if (currentPage >= pageCount - 1) return false
            direction = PageTurnDirection.NEXT
        }

        isDragging = true
        animMode = PageTurnAnimMode.IDLE
        dragStartPx = startPx
        pointerPx = startPx
        releaseStartPx = startPx
        releaseT = 0f
        ridgeDetentFired = false

        val yNorm = (startPx.y / max(1f, viewportH)).coerceIn(0.06f, 0.94f)
        curlAnchorYNorm = yNorm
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
                            ((w - clamped.x) / (w * 1.45f)).coerceIn(0f, 1f)
                        }
                        PageTurnInteractionMode.PUSH_SIDE -> {
                            ((-dx) / (w * 0.82f)).coerceIn(0f, 1f)
                        }
                        PageTurnInteractionMode.DRAG_HORIZONTAL -> {
                            ((-dx) / (w * 0.78f)).coerceIn(0f, 1f)
                        }
                        PageTurnInteractionMode.TAP_ORIGIN -> 0f
                    }
                PageTurnDirection.PREVIOUS -> {
                    (dx / (w * 0.78f)).coerceIn(0f, 1f)
                }
            }

        progress = rawProgress

        if (style == PageTurnStyle.RIDGE_PUSH && !ridgeDetentFired && progress >= RIDGE_TIP_DETENT_PROGRESS) {
            ridgeDetentFired = true
            onHapticTick()
        }
    }

    /**
     * Finish an active drag gesture with horizontal velocity [velocityXPxPerSec] (negative = leftward).
     */
    fun onDragEnd(velocityXPxPerSec: Float) {
        if (!isDragging) return
        isDragging = false
        releaseStartPx = pointerPx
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
            animDurationSec = computeFinishDurationSec(1f - progress)
            onPlaySound(style)
        } else {
            animMode = PageTurnAnimMode.SPRING_BACK
            animDurationSec = computeSpringBackDurationSec(progress)
        }
    }

    /**
     * Trigger a tap-origin transition (Burn-Through / Fluid Ink Wash) or programmatic turn.
     * Returns `true` if a transition was started.
     */
    fun startProgrammaticTurn(
        dir: PageTurnDirection,
        originNorm: Offset = Offset(if (dir == PageTurnDirection.NEXT) 0.78f else 0.22f, 0.52f),
    ): Boolean {
        if (animMode != PageTurnAnimMode.IDLE || isDragging) return false
        val valid =
            when (dir) {
                PageTurnDirection.NEXT -> currentPage < pageCount - 1
                PageTurnDirection.PREVIOUS -> currentPage > 0
            }
        if (!valid) return false

        direction = dir
        this.originNorm = Offset(originNorm.x.coerceIn(0.05f, 0.95f), originNorm.y.coerceIn(0.05f, 0.95f))
        curlAnchorYNorm = this.originNorm.y
        ridgePushYNorm = this.originNorm.y
        progress = 0.001f
        animStartProgress = 0.001f
        releaseStartPx = Offset(viewportW * 0.92f, viewportH * curlAnchorYNorm)
        pointerPx = releaseStartPx
        releaseT = 0f
        ridgeDetentFired = false
        animElapsedSec = 0f
        animMode = PageTurnAnimMode.FORWARD
        animDurationSec = computeProgrammaticDurationSec()
        onPlaySound(style)
        onStateChanged()
        return true
    }

    /**
     * Advance active forward or spring-back animations by [deltaSec] seconds.
     * Returns `true` if another frame should be requested.
     */
    fun stepFrame(deltaSec: Float): Boolean {
        if (isDragging) return true
        if (animMode == PageTurnAnimMode.IDLE) return false

        val dt = deltaSec.coerceIn(0f, 0.05f)
        animElapsedSec += dt
        val rawT = (animElapsedSec / max(0.05f, animDurationSec)).coerceIn(0f, 1f)
        val easedT = easeOutCubic(rawT)
        releaseT = easedT

        when (animMode) {
            PageTurnAnimMode.FORWARD -> {
                progress = (animStartProgress + (1f - animStartProgress) * easedT).coerceIn(0f, 1f)
                if (style == PageTurnStyle.RIDGE_PUSH && !ridgeDetentFired && progress >= RIDGE_TIP_DETENT_PROGRESS) {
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

    /** Build the current frame's [TurnRenderParams], automatically handling reversible backward geometry. */
    fun buildRenderParams(
        deltaSec: Float,
        paperBackColor: Int,
        paperTextureBitmap: android.graphics.Bitmap? = null,
        paperNormalBitmap: android.graphics.Bitmap? = null,
        paperTextureTileRepeat: Boolean = true,
        paperTextureAlpha: Float = 0f,
        paperNormalStrength: Float = 0f,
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
            pointerPx = pointerPx,
            releaseStartPx = releaseStartPx,
            releaseT = releaseT,
            ridgePushYNorm = ridgePushYNorm,
            originNorm = originNorm,
            deltaSec = deltaSec,
            paperBackColor = paperBackColor,
            paperTextureBitmap = paperTextureBitmap,
            paperNormalBitmap = paperNormalBitmap,
            paperTextureTileRepeat = paperTextureTileRepeat,
            paperTextureAlpha = paperTextureAlpha,
            paperNormalStrength = paperNormalStrength,
        )
    }

    private fun computeFinishDurationSec(remaining: Float): Float {
        val base =
            when (style) {
                PageTurnStyle.BURN_THROUGH -> 0.85f
                PageTurnStyle.FLUID_INK_WASH -> 0.80f
                PageTurnStyle.RIDGE_PUSH -> 0.46f
                PageTurnStyle.PHYSICAL_CURL -> 0.40f
                PageTurnStyle.SLIDE, PageTurnStyle.NONE -> 0.30f
            }
        val safeSpeed = speedMultiplier.coerceIn(0.4f, 2.5f)
        return (base * max(0.35f, remaining) / safeSpeed).coerceIn(0.14f, 1.4f)
    }

    private fun computeSpringBackDurationSec(distance: Float): Float {
        val safeSpeed = speedMultiplier.coerceIn(0.4f, 2.5f)
        return (0.28f * max(0.35f, distance) / safeSpeed).coerceIn(0.12f, 0.55f)
    }

    private fun computeProgrammaticDurationSec(): Float {
        val base =
            when (style) {
                PageTurnStyle.BURN_THROUGH -> 0.92f
                PageTurnStyle.FLUID_INK_WASH -> 0.88f
                PageTurnStyle.RIDGE_PUSH -> 0.58f
                PageTurnStyle.PHYSICAL_CURL -> 0.52f
                PageTurnStyle.SLIDE, PageTurnStyle.NONE -> 0.32f
            }
        val safeSpeed = speedMultiplier.coerceIn(0.4f, 2.5f)
        return (base / safeSpeed).coerceIn(0.18f, 1.6f)
    }

    companion object {
        const val FLING_COMMIT_VELOCITY_PX_PER_SEC = -950f
        const val RIDGE_TIP_DETENT_PROGRESS = 0.62f
        const val LEFT_SPINE_ZONE_FRACTION = 0.15f

        private fun easeOutCubic(t: Float): Float {
            val inv = 1f - t.coerceIn(0f, 1f)
            return 1f - inv * inv * inv
        }
    }
}
