package com.linleon.reader

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.linleon.reader.feature.library.ActiveSpineTransition
import com.linleon.reader.feature.library.BookCoverThumbnail
import com.linleon.reader.feature.library.BookLaunchAnchor
import com.linleon.reader.feature.library.BookSpineFace
import com.linleon.reader.feature.library.LibraryTransitionHooks
import com.linleon.reader.feature.library.ShelfNeighborMetrics
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookAnimationSpeed
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.LibraryViewMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class BookStagePhase {
    CLOSED,
    OPENING,
    OPEN,
    CLOSING,
}

/** Resolved stage-local launch origin supporting Grid, Compact List, and Bookshelf Spine modes. */
data class ResolvedLaunchOrigin(
    val bookId: String,
    val mode: LibraryViewMode,
    val localBounds: Rect,
    val spineWidthPx: Float = 0f,
    val spineHeightPx: Float = 0f,
    val cornerRadiusDp: Float = 10f,
    val neighborMetrics: ShelfNeighborMetrics? = null,
)

/**
 * Tracks each visible book's latest unscaled [BookLaunchAnchor] in root coordinates (`boundsInRoot`).
 * Freezes updates while the library layer is scaled/receded so Close targets never drift or snap.
 */
@Stable
class BookCoverBoundsRegistry {
    private val anchorsByBookId = mutableMapOf<String, BookLaunchAnchor>()

    @Volatile
    var freezeUpdates: Boolean = false

    fun register(anchor: BookLaunchAnchor) {
        if (freezeUpdates) return
        val rect = anchor.boundsInRoot
        if (rect.width >= MIN_VALID_COVER_PX && rect.height >= MIN_VALID_COVER_PX) {
            anchorsByBookId[anchor.bookId] = anchor
        }
    }

    /**
     * Resolves the anchor into the stage's local coordinate space and computes collision-free
     * neighbor-parting clearance metrics when launching from [LibraryViewMode.SPINE_SHELF].
     * Returns null if off-screen or stale so the stage falls back gracefully.
     */
    fun resolveOriginOrNull(
        bookId: String,
        stageRootOrigin: Offset,
        stageWidthPx: Float,
        stageHeightPx: Float,
        density: Float,
    ): ResolvedLaunchOrigin? {
        val anchor = anchorsByBookId[bookId] ?: return null
        val local = anchor.boundsInRoot.translate(-stageRootOrigin.x, -stageRootOrigin.y)
        val intersects =
            local.width >= MIN_VALID_COVER_PX &&
                local.height >= MIN_VALID_COVER_PX &&
                local.right > 0f &&
                local.bottom > 0f &&
                local.left < stageWidthPx &&
                local.top < stageHeightPx
        if (!intersects) return null

        val metrics =
            if (anchor.mode == LibraryViewMode.SPINE_SHELF && anchor.rowIndex >= 0 && anchor.indexInRow >= 0) {
                val spineW = local.width
                val spineH = local.height
                val initCoverW = spineH * SPINE_COVER_ASPECT_RATIO
                val spineRightEdge = local.left + spineW
                val overflowRight =
                    ((spineRightEdge + initCoverW) - (stageWidthPx - SHELF_RIGHT_MARGIN_DP * density))
                        .coerceAtLeast(0f)
                val shiftLeft = SHELF_LEFT_CLEARANCE_DP * density + overflowRight
                val shiftRight = (initCoverW - overflowRight) + SHELF_RIGHT_CLEARANCE_DP * density
                ShelfNeighborMetrics(
                    rowIndex = anchor.rowIndex,
                    tappedIndexInRow = anchor.indexInRow,
                    shiftLeftPx = shiftLeft,
                    shiftRightPx = shiftRight,
                    overflowRightPx = overflowRight,
                )
            } else {
                null
            }

        return ResolvedLaunchOrigin(
            bookId = bookId,
            mode = anchor.mode,
            localBounds = local,
            spineWidthPx = if (anchor.mode == LibraryViewMode.SPINE_SHELF) local.width else 0f,
            spineHeightPx = if (anchor.mode == LibraryViewMode.SPINE_SHELF) local.height else 0f,
            cornerRadiusDp = anchor.cornerRadiusDp,
            neighborMetrics = metrics,
        )
    }
}

/** Coordinates unified 3D open/close transitions across Grid, Compact List, and Bookshelf Spine modes. */
@Stable
class BookStageController {
    var activeBook by mutableStateOf<Book?>(null)
        private set
    var phase by mutableStateOf(BookStagePhase.CLOSED)
        private set
    var activeOrigin by mutableStateOf<ResolvedLaunchOrigin?>(null)
        private set
    var useFallbackAnimation by mutableStateOf(false)
        private set
    var activeSpeed by mutableStateOf(BookAnimationSpeed.STANDARD)
        private set
    val rawProgress = Animatable(0f)

    val isTransitioning: Boolean
        get() = phase == BookStagePhase.OPENING || phase == BookStagePhase.CLOSING

    val isBookMounted: Boolean
        get() = activeBook != null && phase != BookStagePhase.CLOSED

    /**
     * Render-thread normalized 0..1 shelf recede factor for scaling/dimming/blurring the library backdrop.
     * Always call strictly inside `graphicsLayer` or `drawBehind` lambdas for zero recompositions.
     */
    fun shelfRecedeProgress(): Float =
        when (phase) {
            BookStagePhase.CLOSED -> 0f
            BookStagePhase.OPEN -> 1f
            BookStagePhase.OPENING -> {
                val raw = rawProgress.value.coerceIn(0f, 1f)
                EaseDepth.transform(raw)
            }
            BookStagePhase.CLOSING -> {
                val closeRaw = (1f - rawProgress.value).coerceIn(0f, 1f)
                1f - EaseDepth.transform(closeRaw)
            }
        }

    /**
     * Render-thread animation hooks passed into LibraryScreen. All animation values are read
     * strictly inside `graphicsLayer` lambdas so the shelf incurs zero recompositions at 60/120 Hz.
     */
    fun buildLibraryTransitionHooks(): LibraryTransitionHooks {
        val bookId = if (isBookMounted && !useFallbackAnimation) activeBook?.id?.value else null
        val origin = if (isBookMounted && !useFallbackAnimation) activeOrigin else null
        val spineTransition =
            if (bookId != null && origin?.mode == LibraryViewMode.SPINE_SHELF && origin.neighborMetrics != null) {
                ActiveSpineTransition(bookId = bookId, metrics = origin.neighborMetrics)
            } else {
                null
            }
        return LibraryTransitionHooks(
            activeBookId = bookId,
            activeMode = origin?.mode,
            activeSpineTransition = spineTransition,
            hideTappedItemProvider = {
                when (phase) {
                    BookStagePhase.CLOSED -> false
                    BookStagePhase.OPENING, BookStagePhase.OPEN -> true
                    BookStagePhase.CLOSING -> {
                        if (activeOrigin?.mode == LibraryViewMode.SPINE_SHELF) {
                            val closeRaw = (1f - rawProgress.value).coerceIn(0f, 1f)
                            closeRaw < SPINE_CLOSE_HANDOFF_T
                        } else {
                            true
                        }
                    }
                }
            },
            shelfPartingProgressProvider = {
                when (phase) {
                    BookStagePhase.CLOSED -> 0f
                    BookStagePhase.OPEN -> 1f
                    BookStagePhase.OPENING -> {
                        val u = (rawProgress.value / SPINE_OPEN_PART_END).coerceIn(0f, 1f)
                        EasePartOpen.transform(u)
                    }
                    BookStagePhase.CLOSING -> {
                        val closeRaw = (1f - rawProgress.value).coerceIn(0f, 1f)
                        val u = ((closeRaw - SPINE_CLOSE_PART_START) / SPINE_CLOSE_PART_SPAN).coerceIn(0f, 1f)
                        1f - EasePartClose.transform(u)
                    }
                }
            },
            listTitleExitProgressProvider = {
                when (phase) {
                    BookStagePhase.CLOSED -> 0f
                    BookStagePhase.OPEN -> 1f
                    BookStagePhase.OPENING -> {
                        val u = (rawProgress.value / LIST_TITLE_OPEN_FRACTION).coerceIn(0f, 1f)
                        FastOutSlowInEasing.transform(u)
                    }
                    BookStagePhase.CLOSING -> {
                        val closeRaw = (1f - rawProgress.value).coerceIn(0f, 1f)
                        val v = ((closeRaw - LIST_TITLE_CLOSE_START) / (1f - LIST_TITLE_CLOSE_START)).coerceIn(0f, 1f)
                        1f - FastOutSlowInEasing.transform(v)
                    }
                }
            },
        )
    }

    fun open(
        book: Book,
        origin: ResolvedLaunchOrigin?,
        speed: BookAnimationSpeed,
        reduceMotion: Boolean,
        scope: CoroutineScope,
    ) {
        if (isTransitioning) return
        if (phase == BookStagePhase.OPEN && activeBook?.id == book.id) return
        activeBook = book
        activeOrigin = origin
        activeSpeed = speed
        useFallbackAnimation = reduceMotion || origin == null
        phase = BookStagePhase.OPENING
        scope.launch {
            rawProgress.snapTo(0f)
            val durationMs =
                when {
                    reduceMotion -> REDUCE_MOTION_FADE_MS
                    origin == null -> FALLBACK_OPEN_MS
                    origin.mode == LibraryViewMode.SPINE_SHELF -> speed.spineOpenDurationMs
                    else -> speed.gridListOpenDurationMs
                }
            rawProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
            )
            phase = BookStagePhase.OPEN
        }
    }

    fun close(
        latestOrigin: ResolvedLaunchOrigin?,
        speed: BookAnimationSpeed,
        reduceMotion: Boolean,
        scope: CoroutineScope,
    ) {
        if (isTransitioning || phase != BookStagePhase.OPEN) return
        activeOrigin = latestOrigin
        activeSpeed = speed
        useFallbackAnimation = reduceMotion || latestOrigin == null
        phase = BookStagePhase.CLOSING
        scope.launch {
            rawProgress.snapTo(1f)
            val durationMs =
                when {
                    reduceMotion -> REDUCE_MOTION_FADE_MS
                    latestOrigin == null -> FALLBACK_CLOSE_MS
                    latestOrigin.mode == LibraryViewMode.SPINE_SHELF -> speed.spineCloseDurationMs
                    else -> speed.gridListCloseDurationMs
                }
            rawProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
            )
            phase = BookStagePhase.CLOSED
            activeBook = null
            activeOrigin = null
            useFallbackAnimation = false
        }
    }
}

/**
 * GPU-only background depth effect applied to the Library layer with ZERO recompositions per frame:
 * - Scale: 1.000 -> 0.935 (center pivot)
 * - Blur (API 31+): 0.dp -> 1.5.dp via hardware RenderEffect (no-op below API 31; dim scrim preserves depth)
 */
fun Modifier.bookshelfRecedeEffect(
    recedeProgressProvider: () -> Float,
    depthEnabled: Boolean,
    densityPx: Float,
): Modifier =
    this.graphicsLayer {
        if (!depthEnabled) {
            scaleX = 1f
            scaleY = 1f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                renderEffect = null
            }
            return@graphicsLayer
        }
        val p = recedeProgressProvider().coerceIn(0f, 1f)
        if (p <= 0.0005f) {
            scaleX = 1f
            scaleY = 1f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                renderEffect = null
            }
            return@graphicsLayer
        }
        transformOrigin = TransformOrigin(0.5f, 0.5f)
        val scale = lerp(1f, SHELF_RECEDE_SCALE, p)
        scaleX = scale
        scaleY = scale
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val radiusPx = SHELF_MAX_BLUR_DP * densityPx * p
            renderEffect =
                if (radiusPx > 0.4f) {
                    BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
                } else {
                    null
                }
        }
    }

/**
 * Unified shared overlay stage that animates a book opening in 3D directly from its shelf spine,
 * Grid card cover, or Compact List thumbnail to full screen using GPU-only `graphicsLayer` motion
 * with zero per-frame recompositions or layout passes.
 */
@Composable
fun BookOpenStage(
    controller: BookStageController,
    readerBackgroundColor: Color,
    readerInkColor: Color,
    appIsDark: Boolean,
    spineShowFormat: Boolean,
    spineShowProgress: Boolean,
    spineShowRibbons: Boolean,
    bookmarkCount: Int,
    bookProgress: Double,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    onSeatDownHaptic: () -> Unit = {},
    readerContent: @Composable (Book) -> Unit,
) {
    val book = controller.activeBook ?: return
    if (controller.phase == BookStagePhase.CLOSED) return

    val phase = controller.phase
    val origin = controller.activeOrigin
    val latestReaderContent by rememberUpdatedState(readerContent)
    // Preserve reader subtree (Readium WebView / HorizontalPager) across OPENING <-> OPEN <-> CLOSING.
    val movableReaderContent =
        remember(book.id.value) {
            movableContentOf { targetBook: Book -> latestReaderContent(targetBook) }
        }

    // Fire a gentle haptic tick right when a closing spine book lands on the wooden plank (t = 0.94).
    LaunchedEffect(phase, origin?.mode) {
        if (phase == BookStagePhase.CLOSING &&
            origin?.mode == LibraryViewMode.SPINE_SHELF &&
            !controller.useFallbackAnimation
        ) {
            snapshotFlow { (1f - controller.rawProgress.value).coerceIn(0f, 1f) }
                .first { it >= SPINE_CLOSE_HANDOFF_T }
            onSeatDownHaptic()
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val stageWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val stageHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        if (phase == BookStagePhase.OPEN) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(readerBackgroundColor),
            ) {
                movableReaderContent(book)
            }
            return@BoxWithConstraints
        }

        if (controller.useFallbackAnimation || reduceMotion || origin == null) {
            val isOpening = phase == BookStagePhase.OPENING
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val raw = controller.rawProgress.value.coerceIn(0f, 1f)
                            val eased =
                                if (isOpening) {
                                    EaseDepth.transform(raw)
                                } else {
                                    1f - EaseShrinkClose.transform(1f - raw)
                                }
                            alpha = eased
                            val s = if (reduceMotion) 1f else lerp(FALLBACK_SCALE_MIN, 1f, eased)
                            scaleX = s
                            scaleY = s
                        }.background(readerBackgroundColor),
            ) {
                if (isOpening) {
                    BookFirstPagePlaceholder(
                        readerBackgroundColor = readerBackgroundColor,
                        readerInkColor = readerInkColor,
                    )
                } else {
                    movableReaderContent(book)
                }
            }
            return@BoxWithConstraints
        }

        val isOpening = phase == BookStagePhase.OPENING
        val progressProvider: () -> Float = {
            val v = controller.rawProgress.value.coerceIn(0f, 1f)
            if (isOpening) v else 1f - v
        }

        if (origin.mode == LibraryViewMode.SPINE_SHELF && origin.spineWidthPx > 0f && origin.spineHeightPx > 0f) {
            SpineBook3DOverlay(
                book = book,
                origin = origin,
                isOpening = isOpening,
                rawProgress = progressProvider,
                stageWidthPx = stageWidthPx,
                stageHeightPx = stageHeightPx,
                readerBackgroundColor = readerBackgroundColor,
                readerInkColor = readerInkColor,
                appIsDark = appIsDark,
                spineShowFormat = spineShowFormat,
                spineShowProgress = spineShowProgress,
                spineShowRibbons = spineShowRibbons,
                bookmarkCount = bookmarkCount,
                bookProgress = bookProgress,
                readerContent = movableReaderContent,
            )
        } else {
            GridOrListBook3DOverlay(
                book = book,
                origin = origin,
                isOpening = isOpening,
                rawProgress = progressProvider,
                stageWidthPx = stageWidthPx,
                stageHeightPx = stageHeightPx,
                readerBackgroundColor = readerBackgroundColor,
                readerInkColor = readerInkColor,
                readerContent = movableReaderContent,
            )
        }
    }
}

/**
 * GPU-only 3D cover-hinge transition for Grid and Compact List modes.
 * Composes `readerContent` once at full viewport size and animates bounds, corner radius,
 * 3D cover hinge, 105° screen-blended sheen, 6.dp striped page edges, radial drop shadow,
 * interior cast shadow, and backface lining with ZERO per-frame recompositions or layout passes.
 */
@Composable
private fun GridOrListBook3DOverlay(
    book: Book,
    origin: ResolvedLaunchOrigin,
    isOpening: Boolean,
    rawProgress: () -> Float,
    stageWidthPx: Float,
    stageHeightPx: Float,
    readerBackgroundColor: Color,
    readerInkColor: Color,
    readerContent: @Composable (Book) -> Unit,
) {
    val density = LocalDensity.current
    val densityScale = density.density
    val camDist = BOOK_STAGE_CAMERA_DISTANCE_MULT * densityScale
    val startRect = origin.localBounds
    val startCornerDp = origin.cornerRadiusDp.coerceIn(2f, 16f)
    val isDarkCover = book.format != BookFormat.PDF
    // Lay out cover at its resting aspect ratio (1080px wide) so scaling is uniform (sx == sy) at launch.
    val coverAspect = (startRect.width / startRect.height.coerceAtLeast(1f)).coerceIn(0.45f, 1.0f)
    val coverLayoutW = stageWidthPx
    val coverLayoutH = (stageWidthPx / coverAspect).coerceAtLeast(1f)
    val coverLayoutWDp = with(density) { coverLayoutW.toDp() }
    val coverLayoutHDp = with(density) { coverLayoutH.toDp() }
    val isListOrigin = origin.mode == LibraryViewMode.LIST

    fun frame(raw: Float): FlatBookFrame {
        val t = raw.coerceIn(0f, 1f)
        if (isOpening) {
            val boundsT = OpenBoundsEasing.transform(t)
            val hingeU = (t / OPEN_HINGE_FRACTION).coerceIn(0f, 1f)
            val coverAngle = COVER_OPEN_ANGLE_DEG * OpenHingeEasing.transform(hingeU)
            val sheenU = (t / SHEEN_DURATION_FRACTION).coerceIn(0f, 1f)
            val sheenX = lerp(-0.65f, 0.85f, FastOutSlowInEasing.transform(sheenU))
            val sheenAlpha = (sin((t / 0.45f).coerceIn(0f, 1f) * PI).toFloat() * 0.90f).coerceIn(0f, 1f)
            val castShadowAlpha = (1f - (t / SPINE_SHADOW_FRACTION).coerceIn(0f, 1f)).coerceIn(0f, 1f)
            val dropShadowAlpha = (1f - (t / DROP_SHADOW_FRACTION).coerceIn(0f, 1f)) * 0.85f
            val pageEdgeAlpha = (1f - (t / PAGE_EDGE_FRACTION).coerceIn(0f, 1f)) * 0.90f
            return FlatBookFrame(
                leftPx = lerp(startRect.left, 0f, boundsT),
                topPx = lerp(startRect.top, 0f, boundsT),
                currW = lerp(startRect.width, stageWidthPx, boundsT).coerceAtLeast(1f),
                currH = lerp(startRect.height, stageHeightPx, boundsT).coerceAtLeast(1f),
                coverAngle = coverAngle,
                cornerDp = lerp(startCornerDp, 0f, boundsT),
                sheenProgress = sheenX,
                sheenAlpha = sheenAlpha,
                castShadowAlpha = castShadowAlpha,
                dropShadowAlpha = dropShadowAlpha,
                pageEdgeAlpha = pageEdgeAlpha,
                shadowElevationDp = sin(t * PI).toFloat() * 16f,
            )
        } else {
            val boundsT = 1f - CloseBoundsEasing.transform(t)
            val hingeV = (t / CLOSE_HINGE_FRACTION).coerceIn(0f, 1f)
            val coverAngle = COVER_OPEN_ANGLE_DEG * (1f - CloseHingeEasing.transform(hingeV))
            val sheenV = (t / CLOSE_SHEEN_DURATION_FRACTION).coerceIn(0f, 1f)
            val sheenX = lerp(0.85f, -0.65f, sheenV)
            val sheenAlpha = (sin((t / 0.50f).coerceIn(0f, 1f) * PI).toFloat() * 0.60f).coerceIn(0f, 1f)
            val castShadowAlpha = (t / CLOSE_CAST_SHADOW_FRACTION).coerceIn(0f, 1f)
            val dropShadowAlpha = (t / CLOSE_DROP_SHADOW_FRACTION).coerceIn(0f, 1f) * 0.70f
            val pageEdgeAlpha = (t / CLOSE_PAGE_EDGE_FRACTION).coerceIn(0f, 1f) * 0.80f
            return FlatBookFrame(
                leftPx = lerp(startRect.left, 0f, boundsT),
                topPx = lerp(startRect.top, 0f, boundsT),
                currW = lerp(startRect.width, stageWidthPx, boundsT).coerceAtLeast(1f),
                currH = lerp(startRect.height, stageHeightPx, boundsT).coerceAtLeast(1f),
                coverAngle = coverAngle,
                cornerDp = lerp(startCornerDp, 0f, boundsT),
                sheenProgress = sheenX,
                sheenAlpha = sheenAlpha,
                castShadowAlpha = castShadowAlpha,
                dropShadowAlpha = dropShadowAlpha,
                pageEdgeAlpha = pageEdgeAlpha,
                shadowElevationDp = sin(t * PI).toFloat() * 14f,
            )
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().graphicsLayer { clip = false },
        contentAlignment = Alignment.TopStart,
    ) {
        // Layer 4: True elliptical soft radial drop shadow behind the book (zero hard clipping).
        EllipticalDropShadow(
            alphaProvider = { frame(rawProgress()).dropShadowAlpha },
            centerProvider = {
                val f = frame(rawProgress())
                Offset(f.leftPx + f.currW * 0.5f, f.topPx + f.currH * 0.54f)
            },
            radiiProvider = {
                val f = frame(rawProgress())
                Size(f.currW * 1.24f, f.currH * 1.14f)
            },
            densityPx = densityScale,
        )

        // Inner First Page (laid out once at full size, scaled on GPU with circular compensated corners).
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val f = frame(rawProgress())
                        val sx = (f.currW / stageWidthPx).coerceAtLeast(0.01f)
                        val sy = (f.currH / stageHeightPx).coerceAtLeast(0.01f)
                        val cornerPx = f.cornerDp * densityScale
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = f.leftPx
                        translationY = f.topPx
                        scaleX = sx
                        scaleY = sy
                        shape = compensatedCornerShape(cornerPx / sx, cornerPx / sy)
                        clip = f.cornerDp > 0.25f
                    }.background(readerBackgroundColor),
        ) {
            if (isOpening) {
                // Keep OPENING locked at 120 Hz: defer heavy ReaderViewModel/WebView mount until phase == OPEN.
                BookFirstPagePlaceholder(
                    readerBackgroundColor = readerBackgroundColor,
                    readerInkColor = readerInkColor,
                )
            } else {
                readerContent(book)
            }
            // Layer 7: Static 10dp gutter shadow along left edge of inner page.
            StaticGutterShadow(modifier = Modifier.align(Alignment.CenterStart))
            // Layer 3: Dynamic interior cast shadow from hinged front cover.
            InteriorCastShadowOverlay(alphaProvider = { frame(rawProgress()).castShadowAlpha })
        }

        // Layer 5: Physical unscaled 6.dp striped page-block edge along right side of book.
        PageBlockEdgeStrip(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .width(6.dp)
                    .graphicsLayer {
                        val f = frame(rawProgress())
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = f.leftPx + f.currW - (1f * densityScale)
                        translationY = f.topPx
                        scaleY = (f.currH / stageHeightPx).coerceAtLeast(0.01f)
                        alpha = f.pageEdgeAlpha.coerceIn(0f, 1f)
                    },
        )

        // Hinged 3D Front Cover swinging around left spine at its natural aspect ratio (sx == sy at launch).
        Box(
            modifier =
                Modifier
                    .requiredSize(width = coverLayoutWDp, height = coverLayoutHDp)
                    .graphicsLayer {
                        val f = frame(rawProgress())
                        val sx = (f.currW / coverLayoutW).coerceAtLeast(0.01f)
                        val sy = (f.currH / coverLayoutH).coerceAtLeast(0.01f)
                        val cornerPx = f.cornerDp * densityScale
                        cameraDistance = camDist
                        compositingStrategy = CompositingStrategy.Offscreen
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = f.leftPx
                        translationY = (f.topPx + f.currH * 0.5f) - coverLayoutH * 0.5f
                        scaleX = sx
                        scaleY = sy
                        rotationY = f.coverAngle
                        shadowElevation = f.shadowElevationDp * densityScale
                        shape = compensatedCornerShape(cornerPx / sx, cornerPx / sy)
                        clip = f.cornerDp > 0.25f
                    },
        ) {
            // Front Face (toggled strictly inside graphicsLayer -> zero recompositions across -90°).
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = if (frame(rawProgress()).coverAngle >= -90f) 1f else 0f
                        },
            ) {
                BookCoverThumbnail(
                    book = book,
                    compact = isListOrigin,
                    cornerRadius = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                // Layer 7: Static bookbinding crease / spine groove along left edge of front cover.
                CoverSpineGroove(isDarkCover = isDarkCover)
                // Layer 2: 105° angled specular sheen sweep with BlendMode.Screen.
                SpecularCoverSheenOverlay(
                    sweepProgressProvider = { frame(rawProgress()).sheenProgress },
                    alphaProvider = { frame(rawProgress()).sheenAlpha },
                )
            }
            // Layer 6: Counter-mirrored Inside Front-Cover Lining gradient + spine shadow.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = if (frame(rawProgress()).coverAngle < -90f) 1f else 0f
                        },
            ) {
                InsideCoverLining(isDarkBook = isDarkCover)
            }
        }
    }
}

/**
 * Sibling-projected 3D Spine + Inner Page + Hinged Front Cover rig for Bookshelf (Spine Shelf) Mode.
 * Anchors all three siblings to the exact same animated hinge coordinate `(hingeX, topY)` with
 * `cameraDistance = 16f * density` and zero per-frame recompositions.
 */
@Composable
private fun SpineBook3DOverlay(
    book: Book,
    origin: ResolvedLaunchOrigin,
    isOpening: Boolean,
    rawProgress: () -> Float,
    stageWidthPx: Float,
    stageHeightPx: Float,
    readerBackgroundColor: Color,
    readerInkColor: Color,
    appIsDark: Boolean,
    spineShowFormat: Boolean,
    spineShowProgress: Boolean,
    spineShowRibbons: Boolean,
    bookmarkCount: Int,
    bookProgress: Double,
    readerContent: @Composable (Book) -> Unit,
) {
    val density = LocalDensity.current
    val densityScale = density.density
    val camDist = SPINE_STAGE_CAMERA_DISTANCE_MULT * densityScale

    val spineW = origin.spineWidthPx.coerceAtLeast(1f)
    val spineH = origin.spineHeightPx.coerceAtLeast(1f)
    val spineWDp = with(density) { spineW.toDp() }
    val spineHDp = with(density) { spineH.toDp() }
    val initCoverW = spineH * SPINE_COVER_ASPECT_RATIO
    val spineRightEdge = origin.localBounds.left + spineW
    val pocketLeft = spineRightEdge - (origin.neighborMetrics?.overflowRightPx ?: 0f)
    val spineTop = origin.localBounds.top
    val isDarkCover = book.format != BookFormat.PDF
    // Match the cover's physical 0.71 aspect ratio so the jacket is never stretched 1.58x horizontally.
    val coverAspect = SPINE_COVER_ASPECT_RATIO
    val coverLayoutW = stageWidthPx
    val coverLayoutH = (stageWidthPx / coverAspect).coerceAtLeast(1f)
    val coverLayoutWDp = with(density) { coverLayoutW.toDp() }
    val coverLayoutHDp = with(density) { coverLayoutH.toDp() }

    fun frameKinematics(raw: Float): SpineFrame {
        val t = raw.coerceIn(0f, 1f)
        return if (isOpening) {
            val pTurn = EaseTurnOpen.transform(((t - 0.08f) / 0.42f).coerceIn(0f, 1f))
            val pExpand = EaseExpandOpen.transform(((t - SPINE_OPEN_EXPAND_START) / SPINE_OPEN_EXPAND_SPAN).coerceIn(0f, 1f))
            val pHinge = EaseHingeOpen.transform(((t - 0.42f) / 0.58f).coerceIn(0f, 1f))

            val rotY = lerp(90f, 0f, pTurn)
            val liftSin = sin((t / 0.48f).coerceIn(0f, 1f) * PI).toFloat()
            val pullSin = sin((t / 0.56f).coerceIn(0f, 1f) * PI).toFloat()
            val liftY = -liftSin * (14f * densityScale) * (1f - pExpand)
            val pullScale = 1f + pullSin * 0.07f * (1f - pExpand)
            val shadowElevationDp = pullSin * 20f * (1f - pExpand)

            val hingeX = lerp(lerp(spineRightEdge, pocketLeft, pTurn), 0f, pExpand)
            val topY = lerp(spineTop, 0f, pExpand) + liftY
            val currW = lerp(initCoverW, stageWidthPx, pExpand).coerceAtLeast(1f)
            val currH = lerp(spineH, stageHeightPx, pExpand).coerceAtLeast(1f)
            val coverAngle = lerp(0f, COVER_OPEN_ANGLE_DEG, pHinge)
            val spineAlpha = 1f - ((t - 0.42f) / 0.12f).coerceIn(0f, 1f)
            val cornerDp = lerp(COVER_CORNER_RADIUS_DP, 0f, pExpand)
            val castShadowAlpha = (1f - pHinge).coerceIn(0f, 1f)
            val sheenX = lerp(-0.65f, 0.85f, pHinge)
            val sheenAlpha = (sin(pHinge * PI).toFloat() * SHEEN_MAX_ALPHA_OPEN).coerceIn(0f, 1f)
            val dropShadowAlpha = sin((t / 0.85f).coerceIn(0f, 1f) * PI).toFloat() * 0.85f
            val coverReveal = ((90f - rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
            val pageEdgeAlpha = coverReveal * (1f - (pHinge * 1.8f).coerceIn(0f, 1f)) * 0.85f

            SpineFrame(
                hingeX = hingeX,
                topY = topY,
                currW = currW,
                currH = currH,
                rotY = rotY,
                coverAngle = coverAngle,
                pullScale = pullScale,
                shadowElevationDp = shadowElevationDp,
                spineAlpha = spineAlpha,
                spineDarkenAlpha = pTurn * 0.42f,
                cornerDp = cornerDp,
                castShadowAlpha = castShadowAlpha,
                sheenProgress = sheenX,
                sheenAlpha = sheenAlpha,
                dropShadowAlpha = dropShadowAlpha,
                pageEdgeAlpha = pageEdgeAlpha,
                hideOverlay = false,
            )
        } else {
            val pHingeClose = EaseHingeClose.transform((t / 0.48f).coerceIn(0f, 1f))
            val pShrink = EaseShrinkClose.transform(((t - SPINE_CLOSE_SHRINK_START) / SPINE_CLOSE_SHRINK_SPAN).coerceIn(0f, 1f))
            val pTurnIn = EaseTurnClose.transform(((t - 0.40f) / 0.52f).coerceIn(0f, 1f))

            val rotY = lerp(0f, 90f, pTurnIn)
            val liftSin = sin(pTurnIn * PI).toFloat()
            val pullSin = sin(((t - 0.22f) / 0.72f).coerceIn(0f, 1f) * PI).toFloat()
            val liftY = -liftSin * (10f * densityScale)
            val pullScale = 1f + pullSin * 0.055f
            val shadowElevationDp = pullSin * 18f

            val hingeX = lerp(0f, lerp(pocketLeft, spineRightEdge, pTurnIn), pShrink)
            val topY = lerp(0f, spineTop, pShrink) + liftY
            val currW = lerp(stageWidthPx, initCoverW, pShrink).coerceAtLeast(1f)
            val currH = lerp(stageHeightPx, spineH, pShrink).coerceAtLeast(1f)
            val coverAngle = lerp(COVER_OPEN_ANGLE_DEG, 0f, pHingeClose)
            val spineAlpha =
                if (t >= SPINE_CLOSE_HANDOFF_T) {
                    0f
                } else {
                    ((t - 0.40f) / 0.12f).coerceIn(0f, 1f)
                }
            val cornerDp = lerp(0f, COVER_CORNER_RADIUS_DP, pShrink)
            val castShadowAlpha = pHingeClose.coerceIn(0f, 1f)
            val sheenX = lerp(0.85f, -0.65f, pHingeClose)
            val sheenAlpha = (sin(pHingeClose * PI).toFloat() * SHEEN_MAX_ALPHA_CLOSE).coerceIn(0f, 1f)
            val dropShadowAlpha = sin((t / 0.94f).coerceIn(0f, 1f) * PI).toFloat() * 0.70f
            val coverVis = ((90f - rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
            val pageEdgeAlpha = (((pHingeClose - 0.5f) * 2f).coerceIn(0f, 1f)) * coverVis * 0.75f

            SpineFrame(
                hingeX = hingeX,
                topY = topY,
                currW = currW,
                currH = currH,
                rotY = rotY,
                coverAngle = coverAngle,
                pullScale = pullScale,
                shadowElevationDp = shadowElevationDp,
                spineAlpha = spineAlpha,
                spineDarkenAlpha = (1f - pTurnIn) * 0.42f,
                cornerDp = cornerDp,
                castShadowAlpha = castShadowAlpha,
                sheenProgress = sheenX,
                sheenAlpha = sheenAlpha,
                dropShadowAlpha = dropShadowAlpha,
                pageEdgeAlpha = pageEdgeAlpha,
                hideOverlay = t >= SPINE_CLOSE_HANDOFF_T,
            )
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().graphicsLayer { clip = false },
        contentAlignment = Alignment.TopStart,
    ) {
        // Layer 4: True elliptical soft radial drop shadow behind the airborne book (zero hard clipping).
        EllipticalDropShadow(
            alphaProvider = {
                val f = frameKinematics(rawProgress())
                if (f.hideOverlay) 0f else f.dropShadowAlpha
            },
            centerProvider = {
                val f = frameKinematics(rawProgress())
                val projW = f.currW * cos(f.rotY * PI / 180.0).toFloat().coerceAtLeast(0.18f)
                Offset(f.hingeX + projW * 0.46f, f.topY + f.currH * 0.54f)
            },
            radiiProvider = {
                val f = frameKinematics(rawProgress())
                val projW = f.currW * cos(f.rotY * PI / 180.0).toFloat().coerceAtLeast(0.28f)
                Size(projW * 1.32f, f.currH * 1.14f)
            },
            densityPx = densityScale,
        )

        // SIBLING 1: 3D Spine Face (including silk bookmark ribbon!) anchored at its right edge (hingeX).
        val spineShape =
            RoundedCornerShape(
                topStart = 5.dp,
                topEnd = 5.dp,
                bottomStart = 1.dp,
                bottomEnd = 1.dp,
            )
        Box(
            modifier =
                Modifier
                    .size(width = spineWDp, height = spineHDp)
                    .graphicsLayer {
                        val f = frameKinematics(rawProgress())
                        if (f.hideOverlay) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        clip = false
                        cameraDistance = camDist
                        transformOrigin = TransformOrigin(1f, 0.5f)
                        translationX = f.hingeX - spineW
                        translationY = (f.topY + f.currH * 0.5f) - spineH * 0.5f
                        scaleX = f.pullScale
                        scaleY = (f.currH / spineH) * f.pullScale
                        rotationY = f.rotY - 90f
                        shadowElevation = f.shadowElevationDp * densityScale
                        alpha = f.spineAlpha
                    },
        ) {
            BookSpineFace(
                book = book,
                height = spineHDp,
                progress = if (spineShowProgress) bookProgress else 0.0,
                showFormat = spineShowFormat,
                isDark = appIsDark,
                bookmarkCount = bookmarkCount,
                showBookmarkRibbons = spineShowRibbons,
                spineWidth = spineWDp,
                modifier = Modifier.fillMaxSize(),
            )
            // Layer 1: Dynamic rotational darkening as spine turns 90° into profile.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(spineShape)
                        .graphicsLayer {
                            alpha = frameKinematics(rawProgress()).spineDarkenAlpha
                        }.background(Color.Black),
            )
        }

        // SIBLING 2A: Inner First Page (full viewport laid out once, scaled on GPU for zero reflow).
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val f = frameKinematics(rawProgress())
                        if (f.hideOverlay) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        val sx = ((f.currW / stageWidthPx) * f.pullScale).coerceAtLeast(0.01f)
                        val sy = ((f.currH / stageHeightPx) * f.pullScale).coerceAtLeast(0.01f)
                        val cornerPx = f.cornerDp * densityScale
                        cameraDistance = camDist
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = f.hingeX
                        translationY = (f.topY + f.currH * 0.5f) - stageHeightPx * 0.5f
                        scaleX = sx
                        scaleY = sy
                        rotationY = f.rotY
                        alpha = ((90f - f.rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
                        shape = compensatedCornerShape(cornerPx / sx, cornerPx / sy)
                        clip = f.cornerDp > 0.25f
                    }.background(readerBackgroundColor),
        ) {
            if (isOpening) {
                // Keep OPENING locked at 120 Hz: defer heavy ReaderViewModel/WebView mount until phase == OPEN.
                BookFirstPagePlaceholder(
                    readerBackgroundColor = readerBackgroundColor,
                    readerInkColor = readerInkColor,
                )
            } else {
                readerContent(book)
            }
            // Layer 7: Static 10dp soft gutter shadow along inner page left edge.
            StaticGutterShadow(modifier = Modifier.align(Alignment.CenterStart))
            // Layer 3: Dynamic interior cast shadow from hinged front cover.
            InteriorCastShadowOverlay(alphaProvider = { frameKinematics(rawProgress()).castShadowAlpha })
        }

        // Layer 5: Physical unscaled 6.dp striped page-block edge thickness along right side of book.
        PageBlockEdgeStrip(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .width(6.dp)
                    .graphicsLayer {
                        val f = frameKinematics(rawProgress())
                        if (f.hideOverlay) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        val projW = f.currW * f.pullScale * cos(f.rotY * PI / 180.0).toFloat().coerceAtLeast(0f)
                        val scaledH = f.currH * f.pullScale
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = f.hingeX + projW - (1f * densityScale)
                        translationY = (f.topY + f.currH * 0.5f) - scaledH * 0.5f
                        scaleY = (scaledH / stageHeightPx).coerceAtLeast(0.01f)
                        alpha = f.pageEdgeAlpha.coerceIn(0f, 1f)
                    },
        )

        // SIBLING 2B: Hinged Front Cover anchored at hingeX at its true 0.71 aspect ratio (sx == sy while visible).
        Box(
            modifier =
                Modifier
                    .requiredSize(width = coverLayoutWDp, height = coverLayoutHDp)
                    .graphicsLayer {
                        val f = frameKinematics(rawProgress())
                        if (f.hideOverlay) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        val sx = ((f.currW / coverLayoutW) * f.pullScale).coerceAtLeast(0.01f)
                        val sy = ((f.currH / coverLayoutH) * f.pullScale).coerceAtLeast(0.01f)
                        val cornerPx = f.cornerDp * densityScale
                        cameraDistance = camDist
                        compositingStrategy = CompositingStrategy.Offscreen
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = f.hingeX
                        translationY = (f.topY + f.currH * 0.5f) - coverLayoutH * 0.5f
                        scaleX = sx
                        scaleY = sy
                        rotationY = f.rotY + f.coverAngle
                        shadowElevation = f.shadowElevationDp * densityScale
                        alpha = ((90f - f.rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
                        shape = compensatedCornerShape(cornerPx / sx, cornerPx / sy)
                        clip = f.cornerDp > 0.25f
                    },
        ) {
            // Front Face (toggled strictly inside graphicsLayer -> zero recompositions across -90°).
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val f = frameKinematics(rawProgress())
                            alpha = if (f.rotY + f.coverAngle >= -90f) 1f else 0f
                        },
            ) {
                BookCoverThumbnail(
                    book = book,
                    compact = false,
                    cornerRadius = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                // Layer 7: Static bookbinding crease / spine groove along left edge.
                CoverSpineGroove(isDarkCover = isDarkCover)
                // Layer 2: 105° angled specular sheen sweep with BlendMode.Screen.
                SpecularCoverSheenOverlay(
                    sweepProgressProvider = { frameKinematics(rawProgress()).sheenProgress },
                    alphaProvider = { frameKinematics(rawProgress()).sheenAlpha },
                )
            }
            // Layer 6: Counter-mirrored Inside Front-Cover Lining gradient + right spine shadow.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val f = frameKinematics(rawProgress())
                            alpha = if (f.rotY + f.coverAngle < -90f) 1f else 0f
                        },
            ) {
                InsideCoverLining(isDarkBook = isDarkCover)
            }
        }
    }
}

/** Layer 2: 105°-angled specular highlight glazing across the jacket via `BlendMode.Screen`. */
@Composable
private fun SpecularCoverSheenOverlay(
    sweepProgressProvider: () -> Float,
    alphaProvider: () -> Float,
) {
    Canvas(
        modifier =
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = alphaProvider().coerceIn(0f, 1f)
                    translationX = sweepProgressProvider() * size.width
                },
    ) {
        drawRect(
            brush =
                Brush.linearGradient(
                    0.20f to Color.Transparent,
                    0.48f to Color(0x3DFFFFFF),
                    0.64f to Color(0x0AFFFFFF),
                    0.85f to Color.Transparent,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height * 0.27f),
                ),
            blendMode = BlendMode.Screen,
        )
    }
}

/** Layer 3: Dynamic interior cast shadow on the first page from the hinged front cover. */
@Composable
private fun InteriorCastShadowOverlay(alphaProvider: () -> Float) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = alphaProvider().coerceIn(0f, 1f) }
                .background(
                    Brush.horizontalGradient(
                        0.00f to Color.Black.copy(alpha = 0.56f),
                        0.38f to Color.Black.copy(alpha = 0.28f),
                        0.76f to Color.Black.copy(alpha = 0.08f),
                        1.00f to Color.Transparent,
                    ),
                ),
    )
}

/** Layer 4: True aspect-scaled soft elliptical radial drop shadow cast onto the receding library layer. */
@Composable
private fun EllipticalDropShadow(
    alphaProvider: () -> Float,
    centerProvider: () -> Offset,
    radiiProvider: () -> Size,
    densityPx: Float,
) {
    val blurModifier =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blurPx = DROP_SHADOW_BLUR_DP * densityPx
            Modifier.graphicsLayer {
                renderEffect =
                    RenderEffect
                        .createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                        .asComposeRenderEffect()
            }
        } else {
            Modifier
        }
    Canvas(modifier = Modifier.fillMaxSize().then(blurModifier)) {
        val alpha = alphaProvider().coerceIn(0f, 1f)
        if (alpha <= 0.005f) return@Canvas
        val center = centerProvider()
        val radii = radiiProvider()
        val rx = (radii.width * 0.5f).coerceAtLeast(1f)
        val ry = (radii.height * 0.5f).coerceAtLeast(1f)
        withTransform({
            scale(scaleX = 1f, scaleY = ry / rx, pivot = center)
        }) {
            drawCircle(
                brush =
                    Brush.radialGradient(
                        0.00f to Color.Black.copy(alpha = 0.62f * alpha),
                        0.38f to Color.Black.copy(alpha = 0.32f * alpha),
                        0.74f to Color.Transparent,
                        1.00f to Color.Transparent,
                        center = center,
                        radius = rx,
                    ),
                radius = rx,
                center = center,
            )
        }
    }
}

/** Layer 5: Physical unscaled 6.dp striped paper-leaf edge thickness strip along the right side of the book. */
@Composable
private fun PageBlockEdgeStrip(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stripePx = 1.dp.toPx().coerceAtLeast(1f)
        var x = 0f
        var idx = 0
        while (x < size.width) {
            val stripeColor = if (idx % 2 == 0) Color(0xFFD6D1C6) else Color(0xFFA8A399)
            drawRect(
                color = stripeColor,
                topLeft = Offset(x, 0f),
                size = Size(minOf(stripePx, size.width - x), size.height),
            )
            x += stripePx
            idx += 1
        }
        drawRect(
            brush =
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.28f),
                    0.5f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.22f),
                ),
        )
    }
}

/** Returns a circular-looking rounded rect outline even when the parent applies non-uniform scaleX != scaleY. */
private fun compensatedCornerShape(
    radiusXPx: Float,
    radiusYPx: Float,
): Shape {
    val qx = (radiusXPx.coerceAtLeast(0f) * 2f).toInt() / 2f
    val qy = (radiusYPx.coerceAtLeast(0f) * 2f).toInt() / 2f
    return CompensatedRoundRectShape(qx, qy)
}

private data class CompensatedRoundRectShape(
    private val radiusXPx: Float,
    private val radiusYPx: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline =
        Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(radiusXPx, radiusYPx),
            ),
        )
}

/** Layer 6: Counter-mirrored Inside Front-Cover Lining rendered when cover rotates past -90°. */
@Composable
private fun InsideCoverLining(isDarkBook: Boolean) {
    val liningBrush =
        if (isDarkBook) {
            Brush.horizontalGradient(
                0.00f to Color(0xFF272420),
                0.75f to Color(0xFF312D28),
                1.00f to Color(0xFF23201C),
            )
        } else {
            Brush.horizontalGradient(
                0.00f to Color(0xFFEAE7E1),
                0.80f to Color(0xFFF4F2EE),
                1.00f to Color(0xFFDFDCD5),
            )
        }
    val edgeShadowAlpha = if (isDarkBook) 0.45f else 0.14f
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = -1f }
                .background(liningBrush)
                .background(
                    Brush.horizontalGradient(
                        0.00f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.00f to Color.Black.copy(alpha = edgeShadowAlpha),
                    ),
                ),
    )
}

/** Layer 7: Static vertical bookbinding crease/groove on the left edge of the front cover. */
@Composable
private fun CoverSpineGroove(isDarkCover: Boolean) {
    val grooveWidth = if (isDarkCover) 11.dp else 12.dp
    Box(
        modifier =
            Modifier
                .fillMaxHeight()
                .width(grooveWidth)
                .background(
                    Brush.horizontalGradient(
                        0.00f to Color.Black.copy(alpha = if (isDarkCover) 0.30f else 0.10f),
                        0.45f to Color.White.copy(alpha = if (isDarkCover) 0.10f else 0.22f),
                        0.75f to Color.Black.copy(alpha = if (isDarkCover) 0.24f else 0.08f),
                        1.00f to Color.Transparent,
                    ),
                ),
    )
}

/** Layer 7: Static 10.dp soft gutter shadow along the inner page's left edge. */
@Composable
private fun StaticGutterShadow(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .fillMaxHeight()
                .width(10.dp)
                .background(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = 0.20f),
                        1f to Color.Transparent,
                    ),
                ),
    )
}

/** Lightweight matte paper placeholder rendered during OPENING so frame 0..100% never drops frames. */
@Composable
private fun BookFirstPagePlaceholder(
    readerBackgroundColor: Color,
    readerInkColor: Color,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(readerBackgroundColor)
                .padding(horizontal = 28.dp, vertical = 56.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(0.56f)
                    .height(14.dp)
                    .background(readerInkColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp)),
        )
        Spacer(modifier = Modifier.height(12.dp))
        listOf(0.96f, 0.92f, 0.88f, 0.95f, 0.82f, 0.94f, 0.90f, 0.72f).forEach { fraction ->
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(8.dp)
                        .background(readerInkColor.copy(alpha = 0.08f), RoundedCornerShape(3.dp)),
            )
        }
    }
}

private data class FlatBookFrame(
    val leftPx: Float,
    val topPx: Float,
    val currW: Float,
    val currH: Float,
    val coverAngle: Float,
    val cornerDp: Float,
    val sheenProgress: Float,
    val sheenAlpha: Float,
    val castShadowAlpha: Float,
    val dropShadowAlpha: Float,
    val pageEdgeAlpha: Float,
    val shadowElevationDp: Float,
)

private data class SpineFrame(
    val hingeX: Float,
    val topY: Float,
    val currW: Float,
    val currH: Float,
    val rotY: Float,
    val coverAngle: Float,
    val pullScale: Float,
    val shadowElevationDp: Float,
    val spineAlpha: Float,
    val spineDarkenAlpha: Float,
    val cornerDp: Float,
    val castShadowAlpha: Float,
    val sheenProgress: Float,
    val sheenAlpha: Float,
    val dropShadowAlpha: Float,
    val pageEdgeAlpha: Float,
    val hideOverlay: Boolean,
)

private const val MIN_VALID_COVER_PX = 8f
private const val FALLBACK_OPEN_MS = 240
private const val FALLBACK_CLOSE_MS = 260
private const val REDUCE_MOTION_FADE_MS = 150
private const val BOOK_STAGE_CAMERA_DISTANCE_MULT = 16f
private const val SPINE_STAGE_CAMERA_DISTANCE_MULT = 16f
private const val COVER_OPEN_ANGLE_DEG = -168f
private const val COVER_CORNER_RADIUS_DP = 10f
private const val SPINE_COVER_ASPECT_RATIO = 0.71f
private const val SHELF_RIGHT_MARGIN_DP = 18f
private const val SHELF_LEFT_CLEARANCE_DP = 26f
private const val SHELF_RIGHT_CLEARANCE_DP = 20f
private const val EDGE_FADE_DEGREES = 7f
private const val SPINE_OPEN_PART_END = 0.34f
private const val SPINE_OPEN_EXPAND_START = 0.20f
private const val SPINE_OPEN_EXPAND_SPAN = 0.80f
private const val SPINE_CLOSE_SHRINK_START = 0.04f
private const val SPINE_CLOSE_SHRINK_SPAN = 0.70f
private const val SPINE_CLOSE_PART_START = 0.48f
private const val SPINE_CLOSE_PART_SPAN = 0.52f
private const val SPINE_CLOSE_HANDOFF_T = 0.94f
private const val LIST_TITLE_OPEN_FRACTION = 0.29f
private const val LIST_TITLE_CLOSE_START = 0.74f
private const val OPEN_HINGE_FRACTION = 0.96f
private const val CLOSE_HINGE_FRACTION = 0.90f
private const val SHEEN_DURATION_FRACTION = 0.72f
private const val CLOSE_SHEEN_DURATION_FRACTION = 0.75f
private const val SHEEN_MAX_ALPHA_OPEN = 0.85f
private const val SHEEN_MAX_ALPHA_CLOSE = 0.60f
private const val SPINE_SHADOW_FRACTION = 0.85f
private const val CLOSE_CAST_SHADOW_FRACTION = 0.75f
private const val DROP_SHADOW_FRACTION = 0.70f
private const val CLOSE_DROP_SHADOW_FRACTION = 0.60f
private const val PAGE_EDGE_FRACTION = 0.45f
private const val CLOSE_PAGE_EDGE_FRACTION = 0.60f
private const val SHELF_RECEDE_SCALE = 0.935f
private const val SHELF_MAX_BLUR_DP = 1.5f
private const val DROP_SHADOW_BLUR_DP = 12f
private const val FALLBACK_SCALE_MIN = 0.88f

private val EaseDepth = CubicBezierEasing(0.24f, 0.90f, 0.25f, 1.0f)
private val OpenBoundsEasing = CubicBezierEasing(0.24f, 0.90f, 0.25f, 1.0f)
private val OpenHingeEasing = CubicBezierEasing(0.32f, 0.08f, 0.22f, 1.0f)
private val CloseBoundsEasing = CubicBezierEasing(0.28f, 0.84f, 0.30f, 1.0f)
private val CloseHingeEasing = CubicBezierEasing(0.22f, 0.72f, 0.25f, 1.0f)

private val EasePartOpen = CubicBezierEasing(0.22f, 0.90f, 0.25f, 1.0f)
private val EaseTurnOpen = CubicBezierEasing(0.24f, 0.85f, 0.28f, 1.0f)
private val EaseExpandOpen = CubicBezierEasing(0.26f, 0.88f, 0.25f, 1.0f)
private val EaseHingeOpen = CubicBezierEasing(0.32f, 0.08f, 0.22f, 1.0f)

private val EaseHingeClose = CubicBezierEasing(0.24f, 0.78f, 0.26f, 1.0f)
private val EaseShrinkClose = CubicBezierEasing(0.26f, 0.84f, 0.28f, 1.0f)
private val EaseTurnClose = CubicBezierEasing(0.30f, 0.08f, 0.22f, 1.0f)
private val EasePartClose = CubicBezierEasing(0.34f, 0.04f, 0.22f, 1.0f)
