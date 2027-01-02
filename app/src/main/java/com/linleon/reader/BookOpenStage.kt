package com.linleon.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.feature.library.ActiveSpineTransition
import com.linleon.reader.feature.library.BookCoverThumbnail
import com.linleon.reader.feature.library.BookLaunchAnchor
import com.linleon.reader.feature.library.BookSpineFace
import com.linleon.reader.feature.library.LibraryTransitionHooks
import com.linleon.reader.feature.library.LocalCoverLightConfig
import com.linleon.reader.feature.library.PbrBookCoverSurface
import com.linleon.reader.feature.library.ShelfNeighborMetrics
import com.linleon.reader.feature.library.pbrSmoothstep
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookAnimationSpeed
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverRenderMode
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.CoverLightConfig
import com.linleon.reader.model.CustomBackgroundTexture
import com.linleon.reader.model.LibraryViewMode
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import androidx.compose.ui.graphics.lerp as lerpColor

enum class BookStagePhase {
    CLOSED,
    OPENING,
    OPEN,
    SCRUBBING,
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
    val compact: Boolean = false,
    val progressOnCover: Boolean = false,
)

/**
 * Tracks each visible book's latest unscaled [BookLaunchAnchor] in root coordinates (`boundsInRoot`).
 * Resolve the current, unscaled slot on return, including any last-read sort changes.
 */
@Stable
class BookCoverBoundsRegistry {
    private val anchorsByBookId = mutableMapOf<String, BookLaunchAnchor>()

    private var shelfRootRef: WeakReference<LayoutCoordinates>? = null
    var shelfRoot: LayoutCoordinates?
        get() = shelfRootRef?.get()
        set(value) {
            if (value !== shelfRootRef?.get()) shelfRootRef = value?.let { WeakReference(it) }
        }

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
        val root = shelfRoot
        val slot = anchor.slot?.get()
        if (anchor.slot != null && slot?.isAttached != true) {
            anchorsByBookId.remove(bookId)
            return null
        }
        val local =
            if (root != null && root.isAttached && slot != null) {
                // Both coordinates are below the receding NavHost layer, so its scale cancels.
                root.localBoundingBoxOf(slot, clipBounds = false)
            } else {
                anchor.boundsInRoot.translate(-stageRootOrigin.x, -stageRootOrigin.y)
            }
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
                    targetLeftPx = local.left,
                    targetWidthPx = local.width,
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
            compact = anchor.compact,
            progressOnCover = anchor.progressOnCover,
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
    private var activeJob: Job? = null

    // Keep the chosen path while reversing an in-flight transition.
    var useSpineClosePath by mutableStateOf(false)
        private set

    val isTransitioning: Boolean
        get() =
            phase == BookStagePhase.OPENING ||
                phase == BookStagePhase.CLOSING ||
                phase == BookStagePhase.SCRUBBING

    val isBookMounted: Boolean
        get() = activeBook != null && phase != BookStagePhase.CLOSED

    /**
     * Normalized 0..1 page expansion progress across Spine, Grid/List, and fallback paths.
     */
    fun openingExpandProgress(): Float =
        when (phase) {
            BookStagePhase.CLOSED -> 0f
            BookStagePhase.OPEN -> 1f
            BookStagePhase.OPENING, BookStagePhase.SCRUBBING, BookStagePhase.CLOSING -> {
                val raw = rawProgress.value.coerceIn(0f, 1f)
                if (!useFallbackAnimation && activeOrigin?.mode == LibraryViewMode.SPINE_SHELF) {
                    if (useSpineClosePath) {
                        SpineMotionTiming.close(raw).expand
                    } else {
                        EaseSpineUnfold.segment(raw, SPINE_EXPAND_START_U, 1f)
                    }
                } else {
                    raw
                }
            }
        }

    /**
     * True once an opening transition has expanded past [OPENING_INTERACTIVE_EXPAND_THRESHOLD] (90%),
     * allowing touches to pass directly to the live reader and releasing offscreen FBO compositing.
     */
    val isOpeningReadyForInteraction: Boolean by derivedStateOf {
        phase == BookStagePhase.OPEN ||
            (phase == BookStagePhase.OPENING && openingExpandProgress() >= OPENING_INTERACTIVE_EXPAND_THRESHOLD)
    }

    /**
     * Render-thread normalized 0..1 shelf recede factor for scaling/dimming/blurring the library backdrop.
     * Always call strictly inside `graphicsLayer` or `drawBehind` lambdas for zero recompositions.
     */
    fun shelfRecedeProgress(): Float {
        if (useFallbackAnimation) return 0f
        return openingExpandProgress()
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
                    BookStagePhase.OPENING, BookStagePhase.OPEN, BookStagePhase.SCRUBBING -> true
                    BookStagePhase.CLOSING -> {
                        if (activeOrigin?.mode == LibraryViewMode.SPINE_SHELF) {
                            val closeRaw = (1f - rawProgress.value).coerceIn(0f, 1f)
                            closeRaw < if (useSpineClosePath) SpineMotionTiming.HANDOFF else SPINE_CLOSE_HANDOFF_T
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
                    BookStagePhase.OPENING, BookStagePhase.SCRUBBING, BookStagePhase.CLOSING -> {
                        // Single continuous curve of spring progress so neighbors reverse smoothly
                        // with zero jump when a closing book is caught mid-air.
                        if (useSpineClosePath && activeOrigin?.mode == LibraryViewMode.SPINE_SHELF) {
                            SpineMotionTiming.close(rawProgress.value).neighbors
                        } else {
                            val u = (rawProgress.value / SPINE_PART_COMPLETE_U).coerceIn(0f, 1f)
                            EasePartOpen.transform(u)
                        }
                    }
                }
            },
            listTitleExitProgressProvider = {
                when (phase) {
                    BookStagePhase.CLOSED -> 0f
                    BookStagePhase.OPEN -> 1f
                    BookStagePhase.OPENING, BookStagePhase.SCRUBBING, BookStagePhase.CLOSING -> {
                        val u = (rawProgress.value / LIST_TITLE_COMPLETE_U).coerceIn(0f, 1f)
                        FastOutSlowInEasing.transform(u)
                    }
                }
            },
        )
    }

    /**
     * Mounts [book] directly in the settled [BookStagePhase.OPEN] state without running the
     * cover-open animation (used for cold-launch auto-open of the last read book).
     */
    fun openImmediately(
        book: Book,
        speed: BookAnimationSpeed,
        scope: CoroutineScope,
    ) {
        if ((phase == BookStagePhase.OPEN || phase == BookStagePhase.OPENING) && activeBook?.id == book.id) return
        activeJob?.cancel()
        activeJob = null
        useSpineClosePath = false
        activeBook = book
        activeOrigin = null
        activeSpeed = speed
        useFallbackAnimation = true
        phase = BookStagePhase.OPEN
        activeJob =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                rawProgress.snapTo(1f)
            }
    }

    fun open(
        book: Book,
        origin: ResolvedLaunchOrigin?,
        speed: BookAnimationSpeed,
        reduceMotion: Boolean,
        scope: CoroutineScope,
        baseDurationMs: Int = speed.gridListOpenDurationMs,
    ) {
        if ((phase == BookStagePhase.OPEN || phase == BookStagePhase.OPENING) && activeBook?.id == book.id) return
        val catchingSameBookMidClose = phase == BookStagePhase.CLOSING && activeBook?.id == book.id
        activeJob?.cancel()
        if (!catchingSameBookMidClose) useSpineClosePath = false
        activeBook = book
        activeOrigin = origin
        activeSpeed = speed
        useFallbackAnimation = reduceMotion || origin == null
        phase = BookStagePhase.OPENING
        activeJob =
            scope.launch {
                if (!catchingSameBookMidClose) {
                    rawProgress.snapTo(0f)
                }
                if (reduceMotion) {
                    val remaining = (1f - rawProgress.value).coerceIn(0f, 1f)
                    val durationMs = (REDUCE_MOTION_FADE_MS * remaining).toInt().coerceAtLeast(1)
                    rawProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
                    )
                } else {
                    val fullDurationMs =
                        when {
                            origin == null -> FALLBACK_OPEN_MS
                            origin.mode == LibraryViewMode.SPINE_SHELF -> BookAnimationSpeed.spineDurationFor(baseDurationMs)
                            else -> baseDurationMs
                        }
                    if (origin?.mode == LibraryViewMode.SPINE_SHELF) {
                        // Two-stage spine transition (90° turn -> unfold & expand) uses linear-time progress
                        // so each stage applies its own easing curve without a spring swallowing the turn beat.
                        val remaining = (1f - rawProgress.value).coerceIn(0f, 1f)
                        val durationMs = (fullDurationMs * remaining).toInt().coerceAtLeast(1)
                        rawProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
                        )
                    } else {
                        rawProgress.animateTo(
                            targetValue = 1f,
                            animationSpec =
                                spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = springStiffnessForDuration(fullDurationMs),
                                    visibilityThreshold = SPRING_VISIBILITY_THRESHOLD,
                                ),
                        )
                    }
                }
                phase = BookStagePhase.OPEN
            }
    }

    /**
     * Immediately settles an in-flight [BookStagePhase.OPENING] animation to [BookStagePhase.OPEN]
     * when the user starts interacting with the reader during the final tail window.
     */
    fun finishOpeningImmediately(scope: CoroutineScope) {
        if (phase != BookStagePhase.OPENING) return
        activeJob?.cancel()
        activeJob = null
        phase = BookStagePhase.OPEN
        scope.launch { rawProgress.snapTo(1f) }
    }

    fun beginPredictiveBack(
        latestOrigin: ResolvedLaunchOrigin?,
        reduceMotion: Boolean,
    ) {
        if ((phase != BookStagePhase.OPEN && phase != BookStagePhase.SCRUBBING) || reduceMotion) return
        // A cancelled gesture restores while still SCRUBBING. A new gesture
        // takes ownership of the animation before its first snapTo.
        activeJob?.cancel()
        activeOrigin = latestOrigin
        useSpineClosePath = true
        useFallbackAnimation = latestOrigin == null
        phase = BookStagePhase.SCRUBBING
    }

    suspend fun updatePredictiveBack(gestureProgress: Float) {
        if (phase != BookStagePhase.SCRUBBING) return
        val clamped = gestureProgress.coerceIn(0f, 1f)
        val targetRaw = (1f - clamped * PREDICTIVE_BACK_MAX_SCRUB).coerceIn(1f - PREDICTIVE_BACK_MAX_SCRUB, 1f)
        rawProgress.snapTo(targetRaw)
    }

    fun cancelPredictiveBack(scope: CoroutineScope) {
        if (phase != BookStagePhase.SCRUBBING) return
        activeJob?.cancel()
        activeJob =
            scope.launch {
                rawProgress.animateTo(
                    targetValue = 1f,
                    animationSpec =
                        spring(
                            stiffness = Spring.StiffnessMediumLow,
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            visibilityThreshold = SPRING_VISIBILITY_THRESHOLD,
                        ),
                )
                phase = BookStagePhase.OPEN
            }
    }

    fun beginInteractiveOpen(
        book: Book,
        origin: ResolvedLaunchOrigin?,
        speed: BookAnimationSpeed,
        reduceMotion: Boolean,
        scope: CoroutineScope,
    ) {
        activeJob?.cancel()
        useSpineClosePath = false
        activeBook = book
        activeOrigin = origin
        activeSpeed = speed
        useFallbackAnimation = reduceMotion || origin == null
        phase = BookStagePhase.SCRUBBING
        activeJob =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                rawProgress.snapTo(0f)
            }
    }

    fun updateInteractiveOpen(
        progress: Float,
        scope: CoroutineScope,
    ) {
        if (phase != BookStagePhase.SCRUBBING) return
        val clamped = progress.coerceIn(0f, 1f)
        activeJob?.cancel()
        activeJob =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                rawProgress.snapTo(clamped)
            }
    }

    fun finishInteractiveOpen(
        commit: Boolean,
        speed: BookAnimationSpeed,
        reduceMotion: Boolean,
        scope: CoroutineScope,
        baseDurationMs: Int = speed.gridListOpenDurationMs,
    ) {
        if (phase != BookStagePhase.SCRUBBING) return
        activeJob?.cancel()
        if (commit) {
            phase = BookStagePhase.OPENING
            activeJob =
                scope.launch {
                    val fullDurationMs =
                        when {
                            reduceMotion -> REDUCE_MOTION_FADE_MS
                            activeOrigin == null -> FALLBACK_OPEN_MS
                            else -> baseDurationMs
                        }
                    if (reduceMotion) {
                        val remaining = (1f - rawProgress.value).coerceIn(0f, 1f)
                        val durationMs = (fullDurationMs * remaining).toInt().coerceAtLeast(1)
                        rawProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
                        )
                    } else {
                        rawProgress.animateTo(
                            targetValue = 1f,
                            animationSpec =
                                spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = springStiffnessForDuration(fullDurationMs),
                                    visibilityThreshold = SPRING_VISIBILITY_THRESHOLD,
                                ),
                        )
                    }
                    phase = BookStagePhase.OPEN
                }
        } else {
            phase = BookStagePhase.CLOSING
            activeJob =
                scope.launch {
                    val fullDurationMs =
                        when {
                            reduceMotion -> REDUCE_MOTION_FADE_MS
                            activeOrigin == null -> FALLBACK_OPEN_MS
                            else -> BookAnimationSpeed.gridListCloseDurationFor(baseDurationMs)
                        }
                    if (reduceMotion) {
                        val remaining = rawProgress.value.coerceIn(0f, 1f)
                        val durationMs = (fullDurationMs * remaining).toInt().coerceAtLeast(1)
                        rawProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
                        )
                    } else {
                        rawProgress.animateTo(
                            targetValue = 0f,
                            animationSpec =
                                spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = springStiffnessForDuration(fullDurationMs),
                                    visibilityThreshold = SPRING_VISIBILITY_THRESHOLD,
                                ),
                        )
                    }
                    phase = BookStagePhase.CLOSED
                    activeBook = null
                    activeOrigin = null
                    useFallbackAnimation = false
                    useSpineClosePath = false
                }
        }
    }

    fun close(
        latestOrigin: ResolvedLaunchOrigin?,
        speed: BookAnimationSpeed,
        reduceMotion: Boolean,
        scope: CoroutineScope,
        baseDurationMs: Int = speed.gridListOpenDurationMs,
    ) {
        if (phase == BookStagePhase.CLOSED || phase == BookStagePhase.CLOSING) return
        activeJob?.cancel()
        if (phase == BookStagePhase.OPEN || phase == BookStagePhase.SCRUBBING) {
            useSpineClosePath = true
        }
        activeOrigin = latestOrigin
        activeSpeed = speed
        useFallbackAnimation = reduceMotion || latestOrigin == null
        phase = BookStagePhase.CLOSING
        activeJob =
            scope.launch {
                if (reduceMotion) {
                    val remaining = rawProgress.value.coerceIn(0f, 1f)
                    val durationMs = (REDUCE_MOTION_FADE_MS * remaining).toInt().coerceAtLeast(1)
                    rawProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
                    )
                } else {
                    val fullDurationMs =
                        when {
                            latestOrigin == null -> FALLBACK_OPEN_MS
                            latestOrigin.mode == LibraryViewMode.SPINE_SHELF ->
                                BookAnimationSpeed.spineCloseDurationFor(baseDurationMs)
                            else -> BookAnimationSpeed.gridListCloseDurationFor(baseDurationMs)
                        }
                    if (latestOrigin?.mode == LibraryViewMode.SPINE_SHELF) {
                        val remaining = rawProgress.value.coerceIn(0f, 1f)
                        val durationMs = (fullDurationMs * remaining).toInt().coerceAtLeast(1)
                        rawProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
                        )
                    } else {
                        rawProgress.animateTo(
                            targetValue = 0f,
                            animationSpec =
                                spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = springStiffnessForDuration(fullDurationMs),
                                    visibilityThreshold = SPRING_VISIBILITY_THRESHOLD,
                                ),
                        )
                    }
                }
                phase = BookStagePhase.CLOSED
                activeBook = null
                activeOrigin = null
                useFallbackAnimation = false
                useSpineClosePath = false
            }
    }

    /**
     * Completes an in-flight closing transition immediately when the user navigates away from the
     * host screen or tab so the closing animation does not linger over the new destination.
     */
    fun finishClosingImmediately(scope: CoroutineScope? = null) {
        if (phase != BookStagePhase.CLOSING) return
        activeJob?.cancel()
        activeJob = null
        phase = BookStagePhase.CLOSED
        activeBook = null
        activeOrigin = null
        useFallbackAnimation = false
        useSpineClosePath = false
        scope?.launch {
            rawProgress.snapTo(0f)
        }
    }
}

internal fun isBookStageOnTop(
    isBookMounted: Boolean,
    currentRoute: String?,
    stageHostRoute: String,
    activeTab: String,
    stageHostTab: String,
    libraryRoute: String = "library",
): Boolean {
    if (!isBookMounted || currentRoute != stageHostRoute) return false
    return stageHostRoute != libraryRoute || activeTab == stageHostTab
}

/**
 * Returns true when a mounted book stage should remain visible underneath [NavHost] because the
 * user navigated from the reader to a secondary route (such as Gesture Studio or Settings).
 * Keeping the stage visible while hiding the underlying host route prevents the host screen
 * (e.g. the Library) from flashing during the push transition.
 */
internal fun shouldKeepBookStageVisibleUnderNav(
    isBookMounted: Boolean,
    isStageOnTop: Boolean,
    currentRoute: String?,
    stageHostRoute: String,
    pendingCloseToBookDetail: Boolean = false,
): Boolean {
    if (!isBookMounted || isStageOnTop || pendingCloseToBookDetail) return false
    return currentRoute != null && currentRoute != stageHostRoute
}

private class ShelfBlurSnapshotState {
    var hasSnapshot: Boolean = false
    var recordedSize: IntSize = IntSize.Zero
}

/**
 * GPU-only background depth effect applied to the Library layer with ZERO recompositions per frame:
 * - Scale: 1.000 -> 0.935 (center pivot) on the live shelf layer (no per-frame RenderEffect)
 * - Blur (API 31+): records a single downsampled (0.5x = 25% pixels) fixed-radius BlurEffect snapshot
 *   once when the transition begins and crossfades its alpha 0 -> 1 over the shrinking shelf.
 */
@Composable
fun Modifier.bookshelfRecedeEffect(
    recedeProgressProvider: () -> Float,
    depthEnabled: Boolean,
    densityPx: Float,
): Modifier {
    val blurLayer = rememberGraphicsLayer()
    val snapshotState = remember { ShelfBlurSnapshotState() }
    val fixedBlurEffect =
        remember(densityPx) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val radiusPx = (SHELF_MAX_BLUR_DP * densityPx * SHELF_BLUR_DOWNSAMPLE_SCALE).coerceAtLeast(0.5f)
                BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
            } else {
                null
            }
        }
    return this
        .graphicsLayer {
            if (!depthEnabled) {
                scaleX = 1f
                scaleY = 1f
                return@graphicsLayer
            }
            val p = recedeProgressProvider().coerceIn(0f, 1f)
            if (p <= 0.0005f) {
                scaleX = 1f
                scaleY = 1f
                return@graphicsLayer
            }
            transformOrigin = TransformOrigin(0.5f, 0.5f)
            val scaleFactor = lerp(1f, SHELF_RECEDE_SCALE, p)
            scaleX = scaleFactor
            scaleY = scaleFactor
        }.drawWithContent {
            drawContent()
            if (!depthEnabled) {
                snapshotState.hasSnapshot = false
                return@drawWithContent
            }
            val p = recedeProgressProvider().coerceIn(0f, 1f)
            if (p <= 0.0005f) {
                snapshotState.hasSnapshot = false
                return@drawWithContent
            }
            val blur = fixedBlurEffect ?: return@drawWithContent
            val fullW = size.width.roundToInt()
            val fullH = size.height.roundToInt()
            if (fullW <= 0 || fullH <= 0) return@drawWithContent
            val halfW = (fullW * SHELF_BLUR_DOWNSAMPLE_SCALE).roundToInt().coerceAtLeast(1)
            val halfH = (fullH * SHELF_BLUR_DOWNSAMPLE_SCALE).roundToInt().coerceAtLeast(1)
            val targetSize = IntSize(halfW, halfH)
            if (!snapshotState.hasSnapshot || snapshotState.recordedSize != targetSize) {
                snapshotState.hasSnapshot = true
                snapshotState.recordedSize = targetSize
                blurLayer.clip = true
                blurLayer.renderEffect = blur
                val downX = halfW.toFloat() / fullW.toFloat()
                val downY = halfH.toFloat() / fullH.toFloat()
                blurLayer.record(size = targetSize) {
                    scale(scaleX = downX, scaleY = downY, pivot = Offset.Zero) {
                        this@drawWithContent.drawContent()
                    }
                }
            }
            blurLayer.alpha = p
            val upX = fullW.toFloat() / halfW.toFloat()
            val upY = fullH.toFloat() / halfH.toFloat()
            scale(scaleX = upX, scaleY = upY, pivot = Offset.Zero) {
                drawLayer(blurLayer)
            }
        }
}

/**
 * Unified shared overlay stage that animates a book opening in 3D directly from its shelf spine,
 * Grid card cover, or Compact List thumbnail to full screen using GPU-only `graphicsLayer` motion
 * using layer transforms without relaying out the publication on every frame.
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
    backgroundTexture: BackgroundTexture = BackgroundTexture.NONE,
    backgroundTextureIntensity: Float = ReaderSettings.DEFAULT_TEXTURE_INTENSITY,
    backgroundTextureScale: Float = ReaderSettings.DEFAULT_TEXTURE_SCALE,
    customBackgroundTexture: CustomBackgroundTexture? = null,
    readerIsDark: Boolean = appIsDark,
    coverStyle: BookCoverStyle = BookCoverStyle(),
    useHighResCover: Boolean = true,
    enableLiveCoverPbr: Boolean = true,
    enableCoverPom: Boolean = true,
    enablePageLightingOverlay: Boolean = true,
    maxCoverRenderHeightPx: Float = MAX_COVER_RENDER_HEIGHT_PX,
    onSeatDownHaptic: () -> Unit = {},
    onCatchClosingBook: (Book) -> Unit = {},
    readerContent: @Composable (Book) -> Unit,
) {
    val book = controller.activeBook ?: return
    if (controller.phase == BookStagePhase.CLOSED) return

    val phase = controller.phase
    val coverPalette = LocalReaderSemanticColors.current.coverPalette
    val fallbackBoardColor =
        coverStyle.sanitizedColorHex?.let(QuietReaderPalettes::parseHexColor)
            ?: if (controller.activeOrigin?.mode == LibraryViewMode.SPINE_SHELF) {
                spineBoardColor(book.id.value, appIsDark)
            } else {
                coverPalette.getOrNull(Math.floorMod(book.id.value.hashCode(), coverPalette.size.coerceAtLeast(1)))?.first
                    ?: readerBackgroundColor
            }
    val boardColor =
        rememberCoverBoardColor(
            coverPath = book.effectiveCoverPath,
            fallback = fallbackBoardColor,
        )
    val paperTexture =
        PaperTextureSpec(
            texture = backgroundTexture,
            intensity = backgroundTextureIntensity,
            scale = backgroundTextureScale,
            customTexture = customBackgroundTexture,
            isDark = readerIsDark,
        )
    val normalizedProgress = if (bookProgress.isFinite()) bookProgress.coerceIn(0.0, 1.0).toFloat() else 0f
    val origin = controller.activeOrigin
    val latestReaderContent by rememberUpdatedState(readerContent)
    // Preserve reader subtree (Readium WebView / HorizontalPager) across OPENING <-> OPEN <-> SCRUBBING <-> CLOSING.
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
                .first { it >= if (controller.useSpineClosePath) SpineMotionTiming.HANDOFF else SPINE_CLOSE_HANDOFF_T }
            onSeatDownHaptic()
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val stageWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val stageHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        val stageScope = rememberCoroutineScope()
        val latestCatchClosing by rememberUpdatedState(onCatchClosingBook)
        val catchClosingCallback: () -> Unit = { latestCatchClosing(book) }
        val isOpeningInteractive = phase == BookStagePhase.OPENING && controller.isOpeningReadyForInteraction
        val finishOpeningCallback: () -> Unit = { controller.finishOpeningImmediately(stageScope) }

        if (controller.useFallbackAnimation || reduceMotion || origin == null) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val eased = controller.rawProgress.value.coerceIn(0f, 1f)
                            alpha = eased
                            val s = if (reduceMotion) 1f else lerp(FALLBACK_SCALE_MIN, 1f, eased)
                            scaleX = s
                            scaleY = s
                        }.readerBackgroundTexture(
                            baseColor = readerBackgroundColor,
                            texture = paperTexture.texture,
                            intensity = paperTexture.intensity,
                            isDark = paperTexture.isDark,
                            customTexture = paperTexture.customTexture,
                            textureScale = paperTexture.scale,
                        ).transitionTouchInterceptor(
                            bookId = book.id.value,
                            phase = phase,
                            isOpeningInteractive = isOpeningInteractive,
                            onCatchClosing = catchClosingCallback,
                            onFinishOpening = finishOpeningCallback,
                        ),
            ) {
                movableReaderContent(book)
            }
            return@BoxWithConstraints
        }

        // Leave the live reader in its original parent at rest. Moving a mounted
        // FragmentContainerView can detach Pdfium's drawing surface and leave a
        // white page. At progress 1 the page transform is the identity.
        val isOpening = phase != BookStagePhase.CLOSING && phase != BookStagePhase.SCRUBBING
        val openProgressProvider: () -> Float = { controller.rawProgress.value.coerceIn(0f, 1f) }

        if (origin.mode == LibraryViewMode.SPINE_SHELF && origin.spineWidthPx > 0f && origin.spineHeightPx > 0f) {
            SpineBook3DOverlay(
                book = book,
                origin = origin,
                phase = phase,
                isOpening = isOpening,
                useClosePath = controller.useSpineClosePath,
                atRest = phase == BookStagePhase.OPEN,
                isOpeningInteractive = isOpeningInteractive,
                openProgress = openProgressProvider,
                stageWidthPx = stageWidthPx,
                stageHeightPx = stageHeightPx,
                readerBackgroundColor = readerBackgroundColor,
                paperTexture = paperTexture,
                appIsDark = appIsDark,
                spineShowFormat = spineShowFormat,
                spineShowProgress = spineShowProgress,
                spineShowRibbons = spineShowRibbons,
                bookmarkCount = bookmarkCount,
                bookProgress = normalizedProgress.toDouble(),
                volumeProgress = normalizedProgress,
                boardColor = boardColor,
                coverStyle = coverStyle,
                useHighResCover = useHighResCover,
                enableLiveCoverPbr = enableLiveCoverPbr,
                enableCoverPom = enableCoverPom,
                enablePageLightingOverlay = enablePageLightingOverlay,
                maxCoverRenderHeightPx = maxCoverRenderHeightPx,
                onCatchClosing = catchClosingCallback,
                onFinishOpening = finishOpeningCallback,
                readerContent = movableReaderContent,
            )
        } else {
            GridOrListBook3DOverlay(
                book = book,
                origin = origin,
                phase = phase,
                atRest = phase == BookStagePhase.OPEN,
                isOpeningInteractive = isOpeningInteractive,
                openProgress = openProgressProvider,
                stageWidthPx = stageWidthPx,
                stageHeightPx = stageHeightPx,
                readerBackgroundColor = readerBackgroundColor,
                paperTexture = paperTexture,
                coverProgress = if (origin.progressOnCover) normalizedProgress else null,
                volumeProgress = normalizedProgress,
                boardColor = boardColor,
                coverStyle = coverStyle,
                useHighResCover = useHighResCover,
                enableLiveCoverPbr = enableLiveCoverPbr,
                enableCoverPom = enableCoverPom,
                enablePageLightingOverlay = enablePageLightingOverlay,
                maxCoverRenderHeightPx = maxCoverRenderHeightPx,
                onCatchClosing = catchClosingCallback,
                onFinishOpening = finishOpeningCallback,
                readerContent = movableReaderContent,
            )
        }
    }
}

/**
 * GPU-only 3D cover-hinge transition for Grid and Compact List modes.
 * Composes `readerContent` once at full viewport size and animates bounds, corner radius,
 * 3D cover hinge, angled sheen, paper edges, radial drop shadow,
 * interior cast shadow, and backface lining with ZERO per-frame recompositions or layout passes.
 */
@Composable
private fun GridOrListBook3DOverlay(
    book: Book,
    origin: ResolvedLaunchOrigin,
    phase: BookStagePhase,
    atRest: Boolean,
    isOpeningInteractive: Boolean,
    openProgress: () -> Float,
    stageWidthPx: Float,
    stageHeightPx: Float,
    readerBackgroundColor: Color,
    paperTexture: PaperTextureSpec,
    coverProgress: Float?,
    volumeProgress: Float,
    boardColor: Color,
    coverStyle: BookCoverStyle,
    useHighResCover: Boolean,
    enableLiveCoverPbr: Boolean,
    enableCoverPom: Boolean,
    enablePageLightingOverlay: Boolean,
    maxCoverRenderHeightPx: Float,
    onCatchClosing: () -> Unit,
    onFinishOpening: () -> Unit,
    readerContent: @Composable (Book) -> Unit,
) {
    val density = LocalDensity.current
    val densityScale = density.density
    val camDist = BOOK_STAGE_CAMERA_DISTANCE_MULT * densityScale
    val startRect = origin.localBounds
    val startCornerDp = origin.cornerRadiusDp.coerceIn(0f, 24f)
    val sheet = book.format == BookFormat.PDF
    // Preserve the cover's natural aspect ratio while rasterizing its offscreen layer at enlarged
    // stage resolution so scaling stays <= 1f with zero blur and zero vertical aspect distortion.
    val coverLayoutW = startRect.width
    val coverLayoutH = startRect.height
    val coverRender = computeCoverRenderSize(coverLayoutW, coverLayoutH, stageHeightPx, maxCoverRenderHeightPx)
    val coverAspect = coverRender.aspectRatio
    val coverRenderW = coverRender.widthPx
    val coverRenderH = coverRender.heightPx
    val coverRenderWDp = with(density) { coverRenderW.toDp() }
    val coverRenderHDp = with(density) { coverRenderH.toDp() }

    fun frame(raw: Float): FlatBookFrame {
        // `openProgress` is already driven by a critically damped velocity-preserving spring (0 = closed, 1 = open),
        // so every visual attribute is a pure direction-agnostic function of `u`.
        val u = raw.coerceIn(0f, 1f)
        val sweep = sin(u * PI).toFloat()
        return FlatBookFrame(
            leftPx = lerp(startRect.left, 0f, u),
            topPx = lerp(startRect.top, 0f, u),
            currW = lerp(coverLayoutW, stageWidthPx, u),
            currH = lerp(coverLayoutH, stageHeightPx, u),
            coverAngle = if (sheet) 0f else COVER_OPEN_ANGLE_DEG * u,
            // A PDF thumbnail already *is* its first page. Dissolve it quickly into
            // the live viewport while preserving aspect ratio (no vertical stretch).
            faceAlpha = if (sheet) 1f - FastOutSlowInEasing.segment(u, 0f, PDF_DISSOLVE_END_U) else 1f,
            cornerDp = startCornerDp * (1f - u),
            sheenProgress = lerp(-0.65f, 0.85f, u),
            sheenAlpha = sweep * if (sheet) 0.09f else 0.52f,
            castShadowAlpha = if (sheet) 0f else 1f - u,
            dropShadowAlpha = (sweep * (1.8f - 0.8f * sweep)) * if (sheet) 0.56f else 0.88f,
            pageEdgeAlpha = sweep * (1f - u) * 0.8f,
            shadowElevationDp = if (sheet) sweep * 5f else 0f,
        )
    }

    val motionFrame = MotionFrameMemo(::frame)
    val baseLightConfig = LocalCoverLightConfig.current.sanitized()
    val openLightProvider: () -> CoverLightConfig = {
        computeBookOpenEffectiveLight(baseLightConfig, pbrSmoothstep(0f, 0.32f, openProgress()))
    }

    Box(
        modifier = Modifier.fillMaxSize().graphicsLayer { clip = false },
        contentAlignment = Alignment.TopStart,
    ) {
        if (!atRest) {
            // Layer 4: True elliptical soft radial drop shadow behind the book (zero hard clipping).
            EllipticalDropShadow(
                alphaProvider = { motionFrame.at(openProgress()).dropShadowAlpha },
                centerProvider = {
                    val f = motionFrame.at(openProgress())
                    Offset(f.leftPx + f.currW * 0.5f, f.topPx + f.currH * 0.56f)
                },
                radiiProvider = {
                    val f = motionFrame.at(openProgress())
                    Size(f.currW * 1.52f, f.currH * 1.40f)
                },
                lightConfigProvider = openLightProvider,
            )
        }

        // Inner First Page (laid out once at full size, scaled on GPU with circular compensated corners).
        // Inset slightly inside the hardcover boards while opening, then eases smoothly to 100% full screen.
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val u = openProgress()
                        val f = motionFrame.at(u)
                        val pt =
                            computeUniformPageTransform(
                                f.leftPx,
                                f.topPx,
                                f.currW,
                                f.currH,
                                stageWidthPx,
                                stageHeightPx,
                                u,
                                isSheet = sheet,
                            )
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = pt.leftPx
                        translationY = pt.topPx
                        scaleX = pt.scale
                        scaleY = pt.scale
                        clip = false
                    }.then(
                        if (atRest || sheet) {
                            Modifier
                        } else {
                            Modifier.volumeUnderlay(
                                paper = readerBackgroundColor,
                                board = boardColor,
                                progress = volumeProgress,
                                coverAngle = { motionFrame.at(openProgress()).coverAngle },
                                cornerRadii = {
                                    val u = openProgress()
                                    val f = motionFrame.at(u)
                                    val pt =
                                        computeUniformPageTransform(
                                            f.leftPx,
                                            f.topPx,
                                            f.currW,
                                            f.currH,
                                            stageWidthPx,
                                            stageHeightPx,
                                            u,
                                            isSheet = false,
                                        )
                                    val cornerPx = f.cornerDp * densityScale
                                    CornerRadius(cornerPx / pt.scale, cornerPx / pt.scale)
                                },
                                boardOverhangPx = {
                                    val u = openProgress()
                                    val f = motionFrame.at(u)
                                    val pt =
                                        computeUniformPageTransform(
                                            f.leftPx,
                                            f.topPx,
                                            f.currW,
                                            f.currH,
                                            stageWidthPx,
                                            stageHeightPx,
                                            u,
                                            isSheet = false,
                                        )
                                    Offset(pt.rightGapLocalPx, pt.vertGapLocalPx)
                                },
                                lightConfigProvider = openLightProvider,
                            )
                        },
                    ),
        ) pageContent@{
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val u = openProgress()
                            val f = motionFrame.at(u)
                            val pt =
                                computeUniformPageTransform(
                                    f.leftPx,
                                    f.topPx,
                                    f.currW,
                                    f.currH,
                                    stageWidthPx,
                                    stageHeightPx,
                                    u,
                                    isSheet = sheet,
                                )
                            val sx = pt.scale
                            val sy = pt.scale
                            val cornerPx = f.cornerDp * densityScale
                            val spineCornerFactor =
                                if (sheet) 1f else (1f - abs(f.coverAngle) / SPINE_CORNER_FLATTEN_DEGREES).coerceIn(0f, 1f)
                            if (!atRest && !sheet) {
                                alpha = (abs(f.coverAngle) / INNER_PAGE_REVEAL_DEGREES).coerceIn(0f, 1f)
                            }
                            shape =
                                compensatedCornerShape(
                                    radiusXPx = cornerPx / sx,
                                    radiusYPx = cornerPx / sy,
                                    leftRadiusXPx = (cornerPx / sx) * spineCornerFactor,
                                    leftRadiusYPx = (cornerPx / sy) * spineCornerFactor,
                                )
                            clip = !atRest || f.cornerDp > 0.25f
                        }.readerBackgroundTexture(
                            baseColor = readerBackgroundColor,
                            texture = paperTexture.texture,
                            intensity = paperTexture.intensity,
                            isDark = paperTexture.isDark,
                            customTexture = paperTexture.customTexture,
                            textureScale = paperTexture.scale,
                        ),
            ) {
                val useDirectReaderRender = atRest || isOpeningInteractive
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .transitionTouchInterceptor(
                                bookId = book.id.value,
                                phase = phase,
                                isOpeningInteractive = isOpeningInteractive,
                                onCatchClosing = onCatchClosing,
                                onFinishOpening = onFinishOpening,
                            ).graphicsLayer {
                                compositingStrategy =
                                    if (useDirectReaderRender) CompositingStrategy.Auto else CompositingStrategy.Offscreen
                            },
                ) {
                    readerContent(book)
                }
                if (!useDirectReaderRender && !sheet) {
                    PageLightingAndShadowOverlay(
                        alphaProvider = { motionFrame.at(openProgress()).castShadowAlpha },
                        coverAngleProvider = { motionFrame.at(openProgress()).coverAngle },
                        lightConfigProvider = openLightProvider,
                        coverAspect = coverAspect,
                        isDarkPaper = readerBackgroundColor.luminance() < 0.42f,
                        enableAgsl = enablePageLightingOverlay,
                    )
                }
            }
        }

        if (atRest) return@Box

        // Thin loose-sheet edge highlight for PDFs only (bound books use volumeUnderlay).
        if (sheet) {
            PageBlockEdgeStrip(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .width(0.7.dp)
                        .graphicsLayer {
                            val f = motionFrame.at(openProgress())
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = f.leftPx + f.currW - (1f * densityScale)
                            translationY = f.topPx
                            scaleY = (f.currH / stageHeightPx).coerceAtLeast(0.01f)
                            alpha = f.pageEdgeAlpha.coerceIn(0f, 1f)
                        },
            )
        }

        // Hinged 3D Front Cover swinging around left spine at its true natural aspect ratio (sx == sy).
        Box(
            modifier =
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .requiredSize(width = coverRenderWDp, height = coverRenderHDp)
                    .graphicsLayer {
                        val f = motionFrame.at(openProgress())
                        val (sx, sy) = computeCoverScale(f.currW, f.currH, coverRenderW, coverRenderH, isSheet = sheet)
                        val cornerPx = f.cornerDp * densityScale
                        val spineCornerFactor =
                            if (sheet) 1f else (1f - abs(f.coverAngle) / SPINE_CORNER_FLATTEN_DEGREES).coerceIn(0f, 1f)
                        cameraDistance = camDist
                        compositingStrategy = CompositingStrategy.Offscreen
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = f.leftPx
                        translationY = (f.topPx + f.currH * 0.5f) - coverRenderH * 0.5f
                        scaleX = sx
                        scaleY = sy
                        rotationY = f.coverAngle
                        alpha = f.faceAlpha
                        shadowElevation = f.shadowElevationDp * densityScale
                        shape =
                            compensatedCornerShape(
                                radiusXPx = cornerPx / sx,
                                radiusYPx = cornerPx / sy,
                                leftRadiusXPx = (cornerPx / sx) * spineCornerFactor,
                                leftRadiusYPx = (cornerPx / sy) * spineCornerFactor,
                            )
                        clip = f.cornerDp > 0.25f
                    }.transitionTouchInterceptor(
                        bookId = book.id.value,
                        phase = phase,
                        onCatchClosing = onCatchClosing,
                    ),
        ) {
            // Swap the front and the lining at the edge-on pose.
            val useGeneratedPbr =
                !sheet && (coverStyle.renderMode == BookCoverRenderMode.GENERATED || book.effectiveCoverPath == null)
            var pbrShaderActive by remember(book.id.value, coverStyle) { mutableStateOf(false) }
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = if (motionFrame.at(openProgress()).coverAngle >= -90f) 1f else 0f
                        },
            ) {
                if (useGeneratedPbr) {
                    val palette = LocalReaderSemanticColors.current.coverPalette
                    val defaultPair =
                        if (palette.isEmpty()) {
                            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            palette[
                                book.id.value
                                    .hashCode()
                                    .mod(palette.size),
                            ]
                        }
                    val customHex = coverStyle.sanitizedColorHex
                    val paper =
                        if (customHex != null) {
                            QuietReaderPalettes.parseHexColor(customHex)
                        } else {
                            defaultPair.first
                        }
                    val autoInk =
                        if (customHex != null) {
                            val inkHex = BookCoverColorPresets.contrastInkHex(customHex)
                            QuietReaderPalettes.parseHexColor(inkHex)
                        } else {
                            defaultPair.second
                        }
                    val ink =
                        coverStyle.sanitizedTextColorHex
                            ?.let(QuietReaderPalettes::parseHexColor)
                            ?: autoInk
                    PbrBookCoverSurface(
                        book = book,
                        bgColor = paper,
                        fgColor = ink,
                        coverStyle = coverStyle,
                        compact = false,
                        highRes = useHighResCover,
                        progressBar = coverProgress,
                        pivotX = 0f,
                        rotationYDegProvider = { motionFrame.at(openProgress()).coverAngle },
                        liveWeightProvider = {
                            val u = openProgress()
                            if (phase == BookStagePhase.CLOSING || phase == BookStagePhase.SCRUBBING) {
                                1f - pbrSmoothstep(0.86f, 0.98f, 1f - u)
                            } else {
                                pbrSmoothstep(0.02f, 0.14f, u)
                            }
                        },
                        liveLightConfigProvider = openLightProvider,
                        livePbrEnabled = enableLiveCoverPbr,
                        pomEnabled = enableCoverPom,
                        onPbrShaderActive = { pbrShaderActive = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    BookCoverThumbnail(
                        book = book,
                        compact = false,
                        progressBar = coverProgress,
                        cornerRadius = 0.dp,
                        coverStyle = coverStyle,
                        maxDimPxOverride = STAGE_COVER_MAX_DIM_PX,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (!pbrShaderActive) {
                    SpecularCoverSheenOverlay(
                        sweepProgressProvider = { motionFrame.at(openProgress()).sheenProgress },
                        alphaProvider = { motionFrame.at(openProgress()).sheenAlpha },
                    )
                    if (!sheet) {
                        CoverAmbientShadeOverlay(
                            angleProvider = { motionFrame.at(openProgress()).coverAngle },
                            isFrontFace = true,
                        )
                    }
                }
            }
            // Layer 6: Counter-mirrored Inside Front-Cover Lining gradient + spine shadow.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = if (motionFrame.at(openProgress()).coverAngle < -90f) 1f else 0f
                        },
            ) {
                InsideCoverLining(readerBackgroundColor, paperTexture, sheet)
                if (!sheet) {
                    CoverAmbientShadeOverlay(
                        angleProvider = { motionFrame.at(openProgress()).coverAngle },
                        isFrontFace = false,
                    )
                }
            }
        }
        if (!sheet) {
            SpineHingeCrease(
                boardColor = boardColor,
                stageHeightPx = stageHeightPx,
                hingeXProvider = { motionFrame.at(openProgress()).leftPx },
                topYProvider = { motionFrame.at(openProgress()).topPx },
                heightPxProvider = { motionFrame.at(openProgress()).currH },
                alphaProvider = {
                    val u = openProgress()
                    val f = motionFrame.at(u)
                    smoothUnit(abs(f.coverAngle) / 10f) * (1f - pbrSmoothstep(0.76f, 0.96f, u))
                },
            )
        }
        CoverBevel(sheet, readerBackgroundColor, camDist) {
            val f = motionFrame.at(openProgress())
            val coverCurrW = if (sheet) f.currW else f.currH * coverAspect
            Board(f.leftPx, f.topPx + f.currH * .5f, coverCurrW, f.currH, f.coverAngle)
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
    phase: BookStagePhase,
    isOpening: Boolean,
    useClosePath: Boolean,
    atRest: Boolean,
    isOpeningInteractive: Boolean,
    openProgress: () -> Float,
    stageWidthPx: Float,
    stageHeightPx: Float,
    readerBackgroundColor: Color,
    paperTexture: PaperTextureSpec,
    appIsDark: Boolean,
    spineShowFormat: Boolean,
    spineShowProgress: Boolean,
    spineShowRibbons: Boolean,
    bookmarkCount: Int,
    bookProgress: Double,
    volumeProgress: Float,
    boardColor: Color,
    coverStyle: BookCoverStyle,
    useHighResCover: Boolean,
    enableLiveCoverPbr: Boolean,
    enableCoverPom: Boolean,
    enablePageLightingOverlay: Boolean,
    maxCoverRenderHeightPx: Float,
    onCatchClosing: () -> Unit,
    onFinishOpening: () -> Unit,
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
    val sheet = book.format == BookFormat.PDF
    // Match the cover's physical 0.71 aspect ratio at full stage render resolution (zero blur, sx == sy).
    val coverLayoutW = initCoverW
    val coverLayoutH = spineH
    val coverRender = computeCoverRenderSize(coverLayoutW, coverLayoutH, stageHeightPx, maxCoverRenderHeightPx)
    val coverAspect = coverRender.aspectRatio
    val coverRenderW = coverRender.widthPx
    val coverRenderH = coverRender.heightPx
    val coverRenderWDp = with(density) { coverRenderW.toDp() }
    val coverRenderHDp = with(density) { coverRenderH.toDp() }

    fun frameKinematics(raw: Float): SpineFrame {
        // Continuous overlapped kinematics on normalized wall-clock progress `u` (0..1):
        // - Turn (0.00..0.44) rotates 90° from spine to front cover while expand (0.04..1.00) lifts
        //   immediately and hinge (0.14..1.00) peels the cover open before the turn stalls, giving
        //   one unbroken sweep from +90° to -168° with no mid-motion pause.
        val u = raw.coerceIn(0f, 1f)
        val close = if (useClosePath) SpineMotionTiming.close(u) else null
        val turnU = close?.turn ?: EaseTurnSpine.segment(u, 0f, SPINE_TURN_END_U)
        val expandU = close?.expand ?: EaseSpineUnfold.segment(u, SPINE_EXPAND_START_U, 1f)
        val hingeU = close?.hinge ?: EaseSpineUnfold.segment(u, SPINE_HINGE_START_U, 1f)
        val pullU = if (useClosePath) ((u - (1f - SpineMotionTiming.HANDOFF)) / SpineMotionTiming.HANDOFF).coerceIn(0f, 1f) else u
        val pull = sin(pullU * PI).toFloat().coerceAtLeast(0f)
        val pocketU = turnU
        val sheenSweepAlpha = sin(expandU * PI).toFloat().coerceAtLeast(0f)
        val angle = 90f * (1f - turnU)
        val board = ((90f - angle) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
        val handoff = if (useClosePath) SpineMotionTiming.HANDOFF else SPINE_CLOSE_HANDOFF_T
        val landed = !isOpening && (1f - u) >= handoff
        return SpineFrame(
            hingeX = lerp(lerp(spineRightEdge, pocketLeft, pocketU), 0f, expandU),
            topY = lerp(spineTop, 0f, expandU) - pull * 4f * densityScale,
            currW = lerp(initCoverW, stageWidthPx, expandU),
            currH = lerp(spineH, stageHeightPx, expandU),
            rotY = angle,
            coverAngle = if (sheet) 0f else COVER_OPEN_ANGLE_DEG * hingeU,
            // A PDF thumbnail already *is* its first page. Dissolve it quickly into
            // the live viewport while preserving aspect ratio (no vertical stretch).
            faceAlpha = if (sheet) 1f - FastOutSlowInEasing.segment(expandU, 0f, PDF_DISSOLVE_END_U) else 1f,
            pullScale = 1f + pull * .025f,
            // Elevated Android outlines project sharp wedges above a rotated
            // board. Keep the soft drop shadow and add contact only once flat.
            shadowElevationDp = if (sheet) pull * 5f * expandU else 0f,
            spineAlpha = if (landed) 0f else (angle / EDGE_FADE_DEGREES).coerceIn(0f, 1f),
            spineDarkenAlpha = turnU * .42f,
            cornerDp = COVER_CORNER_RADIUS_DP * (1f - expandU),
            castShadowAlpha = if (sheet) 0f else 1f - hingeU,
            sheenProgress = lerp(-.65f, .85f, expandU),
            sheenAlpha = sheenSweepAlpha * if (sheet) .09f else .60f,
            dropShadowAlpha = pull * if (sheet) .45f else .80f,
            pageEdgeAlpha = board * (1f - expandU) * (1f - expandU) * .72f * expandU,
            hideOverlay = landed,
        )
    }

    val motionFrame = MotionFrameMemo(::frameKinematics)
    val baseLightConfig = LocalCoverLightConfig.current.sanitized()
    val openLightProvider: () -> CoverLightConfig = {
        computeBookOpenEffectiveLight(baseLightConfig, pbrSmoothstep(0f, 0.36f, openProgress()))
    }

    Box(
        modifier = Modifier.fillMaxSize().graphicsLayer { clip = false },
        contentAlignment = Alignment.TopStart,
    ) {
        if (!atRest) {
            // Layer 4: True elliptical soft radial drop shadow behind the airborne book (zero hard clipping).
            EllipticalDropShadow(
                alphaProvider = {
                    val f = motionFrame.at(openProgress())
                    if (f.hideOverlay) 0f else f.dropShadowAlpha
                },
                centerProvider = {
                    val f = motionFrame.at(openProgress())
                    val projW = f.currW * cos(f.rotY * PI / 180.0).toFloat().coerceAtLeast(0.18f)
                    Offset(f.hingeX + projW * 0.46f, f.topY + f.currH * 0.56f)
                },
                radiiProvider = {
                    val f = motionFrame.at(openProgress())
                    val projW = f.currW * cos(f.rotY * PI / 180.0).toFloat().coerceAtLeast(0.28f)
                    Size(projW * 1.56f, f.currH * 1.38f)
                },
                lightConfigProvider = openLightProvider,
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
                            val f = motionFrame.at(openProgress())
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
                            alpha = f.spineAlpha
                        }.transitionTouchInterceptor(
                            bookId = book.id.value,
                            phase = phase,
                            onCatchClosing = onCatchClosing,
                        ),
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
                    coverStyle = coverStyle,
                    modifier = Modifier.fillMaxSize(),
                )
                // Layer 1: Dynamic rotational darkening as spine turns 90° into profile.
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .clip(spineShape)
                            .graphicsLayer {
                                alpha = motionFrame.at(openProgress()).spineDarkenAlpha
                            }.background(Color.Black),
                )
            }
        }

        // SIBLING 2A: Inner First Page (full viewport laid out once, scaled on GPU for zero reflow).
        // Inset slightly inside the hardcover boards while opening, then eases smoothly to 100% full screen.
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val u = openProgress()
                        val f = motionFrame.at(u)
                        if (f.hideOverlay) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        val pt =
                            computeUniformPageTransform(
                                f.hingeX,
                                f.topY,
                                f.currW,
                                f.currH,
                                stageWidthPx,
                                stageHeightPx,
                                u,
                                isSheet = sheet,
                            )
                        val uniform = (pt.scale * f.pullScale).coerceAtLeast(0.01f)
                        cameraDistance = camDist
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = pt.leftPx
                        translationY = (f.topY + f.currH * 0.5f) - stageHeightPx * 0.5f
                        scaleX = uniform
                        scaleY = uniform
                        rotationY = f.rotY
                        alpha = ((90f - f.rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
                        clip = false
                    }.then(
                        if (atRest || sheet) {
                            Modifier
                        } else {
                            Modifier.volumeUnderlay(
                                paper = readerBackgroundColor,
                                board = boardColor,
                                progress = volumeProgress,
                                coverAngle = { motionFrame.at(openProgress()).coverAngle },
                                cornerRadii = {
                                    val u = openProgress()
                                    val f = motionFrame.at(u)
                                    val pt =
                                        computeUniformPageTransform(
                                            f.hingeX,
                                            f.topY,
                                            f.currW,
                                            f.currH,
                                            stageWidthPx,
                                            stageHeightPx,
                                            u,
                                            isSheet = false,
                                        )
                                    val uniform = (pt.scale * f.pullScale).coerceAtLeast(0.01f)
                                    val cornerPx = f.cornerDp * densityScale
                                    CornerRadius(cornerPx / uniform, cornerPx / uniform)
                                },
                                boardOverhangPx = {
                                    val u = openProgress()
                                    val f = motionFrame.at(u)
                                    val pt =
                                        computeUniformPageTransform(
                                            f.hingeX,
                                            f.topY,
                                            f.currW,
                                            f.currH,
                                            stageWidthPx,
                                            stageHeightPx,
                                            u,
                                            isSheet = false,
                                        )
                                    Offset(pt.rightGapLocalPx, pt.vertGapLocalPx)
                                },
                                lightConfigProvider = openLightProvider,
                            )
                        },
                    ),
        ) pageContent@{
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val u = openProgress()
                            val f = motionFrame.at(u)
                            val pt =
                                computeUniformPageTransform(
                                    f.hingeX,
                                    f.topY,
                                    f.currW,
                                    f.currH,
                                    stageWidthPx,
                                    stageHeightPx,
                                    u,
                                    isSheet = sheet,
                                )
                            val uniform = (pt.scale * f.pullScale).coerceAtLeast(0.01f)
                            val sx = uniform
                            val sy = uniform
                            val cornerPx = f.cornerDp * densityScale
                            val spineCornerFactor =
                                if (sheet) 1f else (1f - abs(f.coverAngle) / SPINE_CORNER_FLATTEN_DEGREES).coerceIn(0f, 1f)
                            if (!atRest && !sheet) {
                                alpha = (abs(f.coverAngle) / INNER_PAGE_REVEAL_DEGREES).coerceIn(0f, 1f)
                            }
                            shape =
                                compensatedCornerShape(
                                    radiusXPx = cornerPx / sx,
                                    radiusYPx = cornerPx / sy,
                                    leftRadiusXPx = (cornerPx / sx) * spineCornerFactor,
                                    leftRadiusYPx = (cornerPx / sy) * spineCornerFactor,
                                )
                            clip = !atRest || f.cornerDp > 0.25f
                        }.readerBackgroundTexture(
                            baseColor = readerBackgroundColor,
                            texture = paperTexture.texture,
                            intensity = paperTexture.intensity,
                            isDark = paperTexture.isDark,
                            customTexture = paperTexture.customTexture,
                            textureScale = paperTexture.scale,
                        ),
            ) {
                val useDirectReaderRender = atRest || isOpeningInteractive
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .transitionTouchInterceptor(
                                bookId = book.id.value,
                                phase = phase,
                                isOpeningInteractive = isOpeningInteractive,
                                onCatchClosing = onCatchClosing,
                                onFinishOpening = onFinishOpening,
                            ).graphicsLayer {
                                compositingStrategy =
                                    if (useDirectReaderRender) CompositingStrategy.Auto else CompositingStrategy.Offscreen
                            },
                ) {
                    readerContent(book)
                }
                if (!useDirectReaderRender && !sheet) {
                    PageLightingAndShadowOverlay(
                        alphaProvider = { motionFrame.at(openProgress()).castShadowAlpha },
                        coverAngleProvider = { motionFrame.at(openProgress()).coverAngle },
                        lightConfigProvider = openLightProvider,
                        coverAspect = coverAspect,
                        isDarkPaper = readerBackgroundColor.luminance() < 0.42f,
                        enableAgsl = enablePageLightingOverlay,
                    )
                }
            }
        }

        if (atRest) return@Box

        // Thin loose-sheet edge highlight for PDFs only (bound books use volumeUnderlay).
        if (sheet) {
            PageBlockEdgeStrip(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .width(0.7.dp)
                        .graphicsLayer {
                            val f = motionFrame.at(openProgress())
                            if (f.hideOverlay) {
                                alpha = 0f
                                return@graphicsLayer
                            }
                            val theta = f.rotY * PI / 180.0
                            val distance = camDist * 72f
                            val projected = f.pullScale * distance / (distance + f.currW * f.pullScale * sin(theta).toFloat())
                            val projW = f.currW * projected * cos(theta).toFloat().coerceAtLeast(0f)
                            val scaledH = f.currH * projected
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = f.hingeX + projW - (1f * densityScale)
                            translationY = (f.topY + f.currH * 0.5f) - scaledH * 0.5f
                            scaleY = (scaledH / stageHeightPx).coerceAtLeast(0.01f)
                            alpha = f.pageEdgeAlpha.coerceIn(0f, 1f)
                        },
            )
        }

        // SIBLING 2B: Hinged Front Cover anchored at hingeX at its true 0.71 aspect ratio (sx == sy).
        Box(
            modifier =
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .requiredSize(width = coverRenderWDp, height = coverRenderHDp)
                    .graphicsLayer {
                        val f = motionFrame.at(openProgress())
                        if (f.hideOverlay) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        val (sx, sy) =
                            computeCoverScale(
                                currW = f.currW,
                                currH = f.currH,
                                coverRenderW = coverRenderW,
                                coverRenderH = coverRenderH,
                                isSheet = sheet,
                                pullScale = f.pullScale,
                            )
                        val cornerPx = f.cornerDp * densityScale
                        val spineCornerFactor =
                            if (sheet) 1f else (1f - abs(f.coverAngle) / SPINE_CORNER_FLATTEN_DEGREES).coerceIn(0f, 1f)
                        cameraDistance = camDist
                        compositingStrategy = CompositingStrategy.Offscreen
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = f.hingeX
                        translationY = (f.topY + f.currH * 0.5f) - coverRenderH * 0.5f
                        scaleX = sx
                        scaleY = sy
                        rotationY = f.rotY + f.coverAngle
                        shadowElevation = f.shadowElevationDp * densityScale
                        alpha = f.faceAlpha * ((90f - f.rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
                        shape =
                            compensatedCornerShape(
                                radiusXPx = cornerPx / sx,
                                radiusYPx = cornerPx / sy,
                                leftRadiusXPx = (cornerPx / sx) * spineCornerFactor,
                                leftRadiusYPx = (cornerPx / sy) * spineCornerFactor,
                            )
                        clip = f.cornerDp > 0.25f
                    }.transitionTouchInterceptor(
                        bookId = book.id.value,
                        phase = phase,
                        onCatchClosing = onCatchClosing,
                    ),
        ) {
            // Swap the front and the lining at the edge-on pose.
            val useSpinePbr =
                !sheet && (coverStyle.renderMode == BookCoverRenderMode.GENERATED || book.effectiveCoverPath == null)
            var spinePbrActive by remember(book.id.value, coverStyle) { mutableStateOf(false) }
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val f = motionFrame.at(openProgress())
                            alpha = if (f.rotY + f.coverAngle >= -90f) 1f else 0f
                        },
            ) {
                if (useSpinePbr) {
                    val palette = LocalReaderSemanticColors.current.coverPalette
                    val defaultPair =
                        if (palette.isEmpty()) {
                            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            palette[
                                book.id.value
                                    .hashCode()
                                    .mod(palette.size),
                            ]
                        }
                    val customHex = coverStyle.sanitizedColorHex
                    val paper =
                        if (customHex != null) {
                            QuietReaderPalettes.parseHexColor(customHex)
                        } else {
                            defaultPair.first
                        }
                    val autoInk =
                        if (customHex != null) {
                            val inkHex = BookCoverColorPresets.contrastInkHex(customHex)
                            QuietReaderPalettes.parseHexColor(inkHex)
                        } else {
                            defaultPair.second
                        }
                    val ink =
                        coverStyle.sanitizedTextColorHex
                            ?.let(QuietReaderPalettes::parseHexColor)
                            ?: autoInk
                    PbrBookCoverSurface(
                        book = book,
                        bgColor = paper,
                        fgColor = ink,
                        coverStyle = coverStyle,
                        compact = false,
                        highRes = useHighResCover,
                        pivotX = 0f,
                        rotationYDegProvider = {
                            val f = motionFrame.at(openProgress())
                            f.rotY + f.coverAngle
                        },
                        liveWeightProvider = {
                            val u = openProgress()
                            if (phase == BookStagePhase.CLOSING || phase == BookStagePhase.SCRUBBING) {
                                1f - pbrSmoothstep(0.86f, 0.98f, 1f - u)
                            } else {
                                pbrSmoothstep(0.02f, 0.14f, u)
                            }
                        },
                        liveLightConfigProvider = openLightProvider,
                        livePbrEnabled = enableLiveCoverPbr,
                        pomEnabled = enableCoverPom,
                        onPbrShaderActive = { spinePbrActive = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    BookCoverThumbnail(
                        book = book,
                        compact = false,
                        cornerRadius = 0.dp,
                        coverStyle = coverStyle,
                        maxDimPxOverride = STAGE_COVER_MAX_DIM_PX,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (!spinePbrActive) {
                    // Layer 2: 105° angled specular sheen sweep with BlendMode.Screen (API 26–32 / artwork fallback).
                    SpecularCoverSheenOverlay(
                        sweepProgressProvider = { motionFrame.at(openProgress()).sheenProgress },
                        alphaProvider = { motionFrame.at(openProgress()).sheenAlpha },
                    )
                    if (!sheet) {
                        CoverAmbientShadeOverlay(
                            angleProvider = {
                                val f = motionFrame.at(openProgress())
                                f.rotY + f.coverAngle
                            },
                            isFrontFace = true,
                        )
                    }
                }
            }
            // Layer 6: Counter-mirrored Inside Front-Cover Lining gradient + right spine shadow.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val f = motionFrame.at(openProgress())
                            alpha = if (f.rotY + f.coverAngle < -90f) 1f else 0f
                        },
            ) {
                InsideCoverLining(readerBackgroundColor, paperTexture, sheet)
                if (!sheet) {
                    CoverAmbientShadeOverlay(
                        angleProvider = {
                            val f = motionFrame.at(openProgress())
                            f.rotY + f.coverAngle
                        },
                        isFrontFace = false,
                    )
                }
            }
        }
        if (!sheet) {
            SpineHingeCrease(
                boardColor = boardColor,
                stageHeightPx = stageHeightPx,
                hingeXProvider = { motionFrame.at(openProgress()).hingeX },
                topYProvider = {
                    val f = motionFrame.at(openProgress())
                    (f.topY + f.currH * 0.5f) - (f.currH * f.pullScale) * 0.5f
                },
                heightPxProvider = {
                    val f = motionFrame.at(openProgress())
                    f.currH * f.pullScale
                },
                alphaProvider = {
                    val u = openProgress()
                    val f = motionFrame.at(u)
                    if (f.hideOverlay) {
                        0f
                    } else {
                        val faceVis = ((90f - f.rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
                        faceVis * smoothUnit(abs(f.coverAngle) / 10f) * (1f - pbrSmoothstep(0.76f, 0.96f, u))
                    }
                },
            )
        }
        CoverBevel(sheet, readerBackgroundColor, camDist) {
            val f = motionFrame.at(openProgress())
            val coverCurrW = if (sheet) f.currW else f.currH * coverAspect
            Board(
                f.hingeX,
                f.topY + f.currH * .5f,
                coverCurrW * f.pullScale,
                f.currH * f.pullScale,
                f.rotY + f.coverAngle,
                enabled = !f.hideOverlay,
            )
        }
    }
}

private data class PaperTextureSpec(
    val texture: BackgroundTexture,
    val intensity: Float,
    val scale: Float = ReaderSettings.DEFAULT_TEXTURE_SCALE,
    val customTexture: CustomBackgroundTexture?,
    val isDark: Boolean,
)

private val coverBoardColorCache = object : LruCache<String, Int>(64) {}

/**
 * Samples the outer border of a book's cover artwork on [Dispatchers.IO] (downsampled and LRU-cached)
 * so the protruding back board in [volumeUnderlay] harmonizes with the real cover image.
 */
@Composable
private fun rememberCoverBoardColor(
    coverPath: String?,
    fallback: Color,
): Color {
    if (coverPath.isNullOrBlank()) return fallback
    val cached = coverBoardColorCache.get(coverPath)
    if (cached != null) return Color(cached)
    val sampled by produceState(initialValue = fallback, key1 = coverPath) {
        val result =
            withContext(Dispatchers.IO) {
                sampleCoverEdgeColor(coverPath)
            }
        if (result != null) {
            coverBoardColorCache.put(coverPath, result.toArgb())
            value = result
        }
    }
    return sampled
}

private fun sampleCoverEdgeColor(coverPath: String): Color? =
    runCatching {
        val opts =
            BitmapFactory.Options().apply {
                inSampleSize = 8
                inPreferredConfig = Bitmap.Config.RGB_565
            }
        val bitmap = BitmapFactory.decodeFile(coverPath, opts) ?: return null
        try {
            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return null
            val marginX = (w * 0.12f).toInt().coerceAtLeast(1)
            val marginY = (h * 0.12f).toInt().coerceAtLeast(1)
            val stepX = (w / 12).coerceAtLeast(1)
            val stepY = (h / 12).coerceAtLeast(1)
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0L
            for (y in 0 until h step stepY) {
                val isEdgeRow = y < marginY || y >= h - marginY
                for (x in 0 until w step stepX) {
                    if (isEdgeRow || x < marginX || x >= w - marginX) {
                        val pixel = bitmap[x, y]
                        rSum += android.graphics.Color.red(pixel)
                        gSum += android.graphics.Color.green(pixel)
                        bSum += android.graphics.Color.blue(pixel)
                        count += 1
                    }
                }
            }
            if (count == 0L) return null
            val avg =
                Color(
                    red = (rSum / count).toInt(),
                    green = (gSum / count).toInt(),
                    blue = (bSum / count).toInt(),
                )
            lerpColor(avg, Color.Black, 0.12f)
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()

/**
 * Maps a target visual settle duration (ms) to critically damped spring stiffness (`dampingRatio = 1f`).
 * At `omega * T = 7.2`, a critically damped spring has covered 99.4% of its travel.
 */
private fun springStiffnessForDuration(durationMs: Int): Float {
    val durationSec = (durationMs.coerceAtLeast(MIN_SPRING_DURATION_MS) / 1000f)
    val omega = CRITICALLY_DAMPED_SETTLE_FACTOR / durationSec
    return (omega * omega).coerceIn(MIN_SPRING_STIFFNESS, MAX_SPRING_STIFFNESS)
}

/**
 * Intercepts pointer downs on the transforming book during `CLOSING` (reopening immediately on touch)
 * and `OPENING` (preventing stray taps from toggling the reader HUD). Touches outside the book's
 * transformed bounds pass straight through to the library underneath.
 */
private fun Modifier.transitionTouchInterceptor(
    bookId: String,
    phase: BookStagePhase,
    isOpeningInteractive: Boolean = false,
    onCatchClosing: () -> Unit,
    onFinishOpening: () -> Unit = {},
): Modifier =
    if (phase == BookStagePhase.CLOSING || phase == BookStagePhase.OPENING) {
        this.pointerInput(bookId, phase, isOpeningInteractive) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (phase == BookStagePhase.OPENING && isOpeningInteractive) {
                    // Let the touch pass straight through to the live reader and immediately
                    // settle the remaining tail of the opening transform.
                    onFinishOpening()
                } else {
                    down.consume()
                    if (phase == BookStagePhase.CLOSING) {
                        onCatchClosing()
                    }
                }
            }
        }
    } else {
        this
    }

private fun smoothUnit(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Renders a hardcover back board ("squares"), silk headband/tailband, and 3–4 individually
 * stepped pages with per-page cast shadows and fore-edge rim lighting.
 *
 * Everything runs inside the cached draw callback (zero recompositions) in the unscaled viewport
 * coordinate space so the hardcover shell and sliding leaves travel smoothly off the screen
 * edges as the live reading page reaches 100% full screen.
 */
private fun Modifier.volumeUnderlay(
    paper: Color,
    board: Color,
    progress: Float,
    coverAngle: () -> Float,
    cornerRadii: () -> CornerRadius = { CornerRadius.Zero },
    boardOverhangPx: () -> Offset = { Offset.Zero },
    lightConfigProvider: () -> CoverLightConfig = { CoverLightConfig.DEFAULT },
): Modifier =
    drawWithCache {
        onDrawBehind {
            val angleAbs = abs(coverAngle()).coerceIn(0f, 180f)
            // Reveal the rigid hardcover back board immediately as the front cover lifts (0° -> 3°)
            // so back and front boards stay aligned from the very start of the open motion.
            val boardReveal = smoothUnit(angleAbs / 3f)
            if (boardReveal <= 0.001f) return@onDrawBehind

            val rawSlide = ((angleAbs - 4f) / 112f).coerceIn(0f, 1f)
            val slide = smoothUnit(rawSlide)

            val d = this.density
            val overhang = boardOverhangPx()
            val boardLip = 7.5f * d * boardReveal
            // Size the stepped page stack directly from the geometric aspect-ratio compensation
            // between the un-squeezed reading page and the outer book cover footprint, ignoring
            // reading progress so the page content never stretches or squeezes.
            val stackRight = overhang.x * boardReveal
            val stackVert = overhang.y * boardReveal
            val rightBoardExtent = stackRight + boardLip
            val vertBoardExtent = stackVert + boardLip

            // 1. Hardcover Back Board ("squares") — flush with the left spine hinge (x = 0) with
            // flattened spine corners once the cover lifts and rounded fore-edge corners matching the cover.
            // Drawn with hardware scissor clipRect + analytic drawRoundRect to avoid per-frame SW Path Masks.
            val boardLeft = 0f
            val boardTop = -vertBoardExtent
            val boardRight = size.width + rightBoardExtent
            val boardBottom = size.height + vertBoardExtent
            val baseBoardRadius = 3.5f * d * boardReveal
            val bookCorner = cornerRadii()
            val outerBoardRadius =
                CornerRadius(
                    x = maxOf(baseBoardRadius, bookCorner.x),
                    y = maxOf(baseBoardRadius, bookCorner.y),
                )
            val spineCornerFactor = (1f - angleAbs / SPINE_CORNER_FLATTEN_DEGREES).coerceIn(0f, 1f)
            val boardLeftExtend = outerBoardRadius.x * (1f - spineCornerFactor)

            val edgeShading = computeStackEdgeShading(lightConfigProvider())
            val warmPaperTint = Color(0xFFFFE6C8)
            val isDarkPaper = paper.luminance() < 0.42f
            val shadowInk = if (isDarkPaper) Color(0xFF040406) else Color(0xFF1A130D)
            val boardBase = lerpColor(board, Color.Black, 0.16f)
            val boardEdge = lerpColor(board, Color.Black, 0.30f)
            val boardTopLit = lerpColor(boardBase, Color.White, (0.06f * edgeShading.topDiffuse).coerceIn(0f, 0.10f))
            val boardBottomShadow = lerpColor(boardEdge, Color.Black, (0.22f * (1f - edgeShading.bottomDiffuse)).coerceIn(0f, 0.28f))

            val bevelStrokeW = (0.85f * d * boardReveal).coerceAtLeast(0.1f)
            val strokePad = bevelStrokeW
            clipRect(
                left = boardLeft,
                top = boardTop - strokePad,
                right = boardRight + strokePad,
                bottom = boardBottom + strokePad,
            ) {
                drawRoundRect(
                    brush =
                        Brush.verticalGradient(
                            0f to boardTopLit,
                            0.12f to boardBase,
                            0.88f to boardEdge,
                            1f to boardBottomShadow,
                            startY = boardTop,
                            endY = boardBottom,
                        ),
                    topLeft = Offset(boardLeft - boardLeftExtend, boardTop),
                    size = Size((boardRight - boardLeft) + boardLeftExtend, boardBottom - boardTop),
                    cornerRadius = outerBoardRadius,
                )

                // Recessed endpaper / pastedown rim inside the cloth hardcover squares.
                val pasteInset = 2.6f * d * boardReveal
                val basePasteRadius = 2.0f * d * boardReveal
                val outerPasteRadius =
                    CornerRadius(
                        x = maxOf(basePasteRadius, (outerBoardRadius.x - pasteInset).coerceAtLeast(0f)),
                        y = maxOf(basePasteRadius, (outerBoardRadius.y - pasteInset).coerceAtLeast(0f)),
                    )
                val pasteLeftExtend = outerPasteRadius.x * (1f - spineCornerFactor)
                val pasteLeft = boardLeft + pasteInset
                val pasteTop = boardTop + pasteInset
                val pasteRight = (boardRight - pasteInset).coerceAtLeast(pasteLeft + 1f)
                val pasteBottom = (boardBottom - pasteInset).coerceAtLeast(pasteTop + 1f)
                val pasteColor = lerpColor(paper, boardBase, if (isDarkPaper) 0.56f else 0.34f)
                drawRoundRect(
                    color = pasteColor.copy(alpha = 0.65f * boardReveal),
                    topLeft = Offset(pasteLeft - pasteLeftExtend, pasteTop),
                    size = Size((pasteRight - pasteLeft) + pasteLeftExtend, pasteBottom - pasteTop),
                    cornerRadius = outerPasteRadius,
                )
                drawRoundRect(
                    color = shadowInk.copy(alpha = (if (isDarkPaper) 0.32f else 0.18f) * boardReveal),
                    topLeft = Offset(pasteLeft - pasteLeftExtend, pasteTop),
                    size = Size((pasteRight - pasteLeft) + pasteLeftExtend, pasteBottom - pasteTop),
                    cornerRadius = outerPasteRadius,
                    style = Stroke(width = (0.6f * d * boardReveal).coerceAtLeast(0.1f)),
                )

                // Outer hardcover cloth bevel highlight modulated by the reading light.
                val bevelAlpha = (0.24f + 0.28f * ((edgeShading.topDiffuse + edgeShading.rightDiffuse) * 0.5f)) * boardReveal
                drawRoundRect(
                    color = lerpColor(board, Color.White, 0.24f).copy(alpha = bevelAlpha.coerceIn(0f, 0.55f)),
                    topLeft = Offset(boardLeft - boardLeftExtend, boardTop),
                    size = Size((boardRight - boardLeft) + boardLeftExtend, boardBottom - boardTop),
                    cornerRadius = outerBoardRadius,
                    style = Stroke(width = bevelStrokeW),
                )

                // 2. Woven silk headband & tailband tucked at the spine inside the hardcover lip.
                val bandW = 14f * d * boardReveal
                val bandH = 2.2f * d * boardReveal
                if (bandW > 1f && bandH > 0.5f) {
                    val bandPrimary = lerpColor(board, Color.White, 0.34f).copy(alpha = 0.85f * boardReveal)
                    val bandAccent = lerpColor(board, Color(0xFFD9C29C), 0.48f).copy(alpha = 0.85f * boardReveal)
                    val segments = 4
                    val segW = bandW / segments
                    val headY = -(stackVert + bandH)
                    val tailY = size.height + stackVert
                    for (s in 0 until segments) {
                        val segColor = if (s % 2 == 0) bandPrimary else bandAccent
                        val segX = s * segW
                        drawRect(color = segColor, topLeft = Offset(segX, headY), size = Size(segW, bandH))
                        drawRect(color = segColor, topLeft = Offset(segX, tailY), size = Size(segW, bandH))
                    }
                }

                // 3. Fixed count of stepped leaves fanned across the aspect-ratio compensation gap.
                val leafCount = 8

                fun leafShear(index: Int): Float = (index.toFloat() / leafCount.toFloat()).pow(0.92f)

                val shadowStrength = (0.35f + 0.65f * slide) * boardReveal
                val rightRimBoost = (0.45f + 0.75f * edgeShading.rightDiffuse).coerceIn(0.25f, 1.2f)
                val leafRimColor =
                    if (isDarkPaper) {
                        lerpColor(paper, Color.White, 0.34f).copy(alpha = (0.24f * rightRimBoost * boardReveal).coerceIn(0f, 0.45f))
                    } else {
                        lerpColor(Color.White, warmPaperTint, edgeShading.warmTint * 0.35f)
                            .copy(alpha = (0.50f * rightRimBoost * boardReveal).coerceIn(0f, 0.75f))
                    }
                val topHairlineAlpha =
                    ((if (isDarkPaper) 0.32f else 0.14f) * (1.25f - 0.55f * edgeShading.topDiffuse) * boardReveal).coerceIn(0f, 0.55f)
                val bottomHairlineAlpha =
                    ((if (isDarkPaper) 0.48f else 0.28f) * (1.30f - 0.55f * edgeShading.bottomDiffuse) * boardReveal).coerceIn(0f, 0.70f)
                val rightGrooveAlpha =
                    ((if (isDarkPaper) 0.42f else 0.22f) * (1.25f - 0.55f * edgeShading.rightDiffuse) * boardReveal).coerceIn(0f, 0.65f)
                val depthTint = if (isDarkPaper) Color.Black else Color(0xFF3E3022)
                val warmBasePaper = lerpColor(paper, warmPaperTint, (edgeShading.warmTint * 0.12f).coerceIn(0f, 0.16f))

                for (i in leafCount downTo 1) {
                    val shear = leafShear(i)
                    val leafLeft = 0f
                    val leafRight = size.width + stackRight * shear
                    val leafTop = -stackVert * shear
                    val leafBottom = size.height + stackVert * shear
                    if (leafRight <= leafLeft || leafBottom <= leafTop) continue

                    // Bounds of the surface directly beneath this leaf so its cast shadow stays clamped.
                    val underRight: Float
                    val underTop: Float
                    val underBottom: Float
                    if (i == leafCount) {
                        underRight = boardRight - pasteInset * 0.5f
                        underTop = boardTop + pasteInset * 0.5f
                        underBottom = boardBottom - pasteInset * 0.5f
                    } else {
                        val underShear = leafShear(i + 1)
                        underRight = size.width + stackRight * underShear
                        underTop = -stackVert * underShear
                        underBottom = size.height + stackVert * underShear
                    }

                    // A) Directional cast shadow / inter-sheet micro-AO onto the leaf/board underneath.
                    val baseShadowAlpha = (if (isDarkPaper) 0.46f else 0.28f) * shadowStrength
                    val rightShadowAlpha = (baseShadowAlpha * (1.25f - 0.50f * edgeShading.rightDiffuse)).coerceIn(0f, 0.72f)
                    val topShadowAlpha = (baseShadowAlpha * (0.95f - 0.45f * edgeShading.topDiffuse)).coerceIn(0f, 0.65f)
                    val bottomShadowAlpha = (baseShadowAlpha * (1.25f - 0.50f * edgeShading.bottomDiffuse)).coerceIn(0f, 0.78f)
                    val rightShadowW = (4.0f * d * shadowStrength).coerceAtMost((underRight - leafRight).coerceAtLeast(0f))
                    if (rightShadowW > 0.2f) {
                        drawRect(
                            brush =
                                Brush.horizontalGradient(
                                    0f to shadowInk.copy(alpha = rightShadowAlpha),
                                    0.55f to shadowInk.copy(alpha = rightShadowAlpha * 0.35f),
                                    1f to Color.Transparent,
                                    startX = leafRight,
                                    endX = leafRight + rightShadowW,
                                ),
                            topLeft = Offset(leafRight, leafTop),
                            size = Size(rightShadowW, leafBottom - leafTop),
                        )
                    }
                    val topShadowH = (2.2f * d * shadowStrength).coerceAtMost((leafTop - underTop).coerceAtLeast(0f))
                    if (topShadowH > 0.2f) {
                        drawRect(
                            brush =
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    1f to shadowInk.copy(alpha = topShadowAlpha),
                                    startY = leafTop - topShadowH,
                                    endY = leafTop,
                                ),
                            topLeft = Offset(leafLeft, leafTop - topShadowH),
                            size = Size(leafRight - leafLeft, topShadowH),
                        )
                    }
                    val bottomShadowH = (2.6f * d * shadowStrength).coerceAtMost((underBottom - leafBottom).coerceAtLeast(0f))
                    if (bottomShadowH > 0.2f) {
                        drawRect(
                            brush =
                                Brush.verticalGradient(
                                    0f to shadowInk.copy(alpha = bottomShadowAlpha),
                                    1f to Color.Transparent,
                                    startY = leafBottom,
                                    endY = leafBottom + bottomShadowH,
                                ),
                            topLeft = Offset(leafLeft, leafBottom),
                            size = Size(leafRight - leafLeft, bottomShadowH),
                        )
                    }

                    // B) GPU-native rounded leaf body (square at the spine hinge via outer clipRect).
                    val corner = 1.8f * d * boardReveal
                    val leafLeftExtend = corner * (1f - spineCornerFactor)

                    // C) Directional 3D normal-shaded paper fill: bottom edge sits darker under top-down light.
                    val depthFactor = i.toFloat() / (leafCount + 1f)
                    val rightShadeWeight = if (isDarkPaper) 0.34f else 0.26f
                    val topShadeWeight = if (isDarkPaper) 0.28f else 0.20f
                    val bottomShadeWeight = if (isDarkPaper) 0.44f else 0.38f
                    val rightDarken =
                        ((1f - edgeShading.rightDiffuse) * rightShadeWeight + 0.08f * depthFactor) * boardReveal
                    val topDarken =
                        ((1f - edgeShading.topDiffuse) * topShadeWeight + 0.06f * depthFactor) * boardReveal
                    val bottomDarken =
                        ((1f - edgeShading.bottomDiffuse) * bottomShadeWeight + 0.10f * depthFactor) * boardReveal
                    val leafRightPaper = lerpColor(warmBasePaper, depthTint, rightDarken.coerceIn(0f, 0.55f))
                    val leafTopShade = lerpColor(warmBasePaper, shadowInk, topDarken.coerceIn(0f, 0.45f))
                    val leafBottomShade = lerpColor(warmBasePaper, shadowInk, bottomDarken.coerceIn(0f, 0.62f))
                    drawRoundRect(
                        brush =
                            Brush.verticalGradient(
                                0f to leafTopShade,
                                0.036f to leafRightPaper,
                                0.964f to leafRightPaper,
                                1f to leafBottomShade,
                                startY = leafTop,
                                endY = leafBottom,
                            ),
                        topLeft = Offset(leafLeft - leafLeftExtend, leafTop),
                        size = Size((leafRight - leafLeft) + leafLeftExtend, leafBottom - leafTop),
                        cornerRadius = CornerRadius(corner, corner),
                    )

                    // D) Light-modulated fore-edge rim highlight + micro-AO grooves between sheets.
                    val rimWidth = (0.85f * d * boardReveal).coerceAtLeast(0.1f)
                    drawLine(
                        color = leafRimColor,
                        start = Offset(leafRight - rimWidth * 0.5f, leafTop + corner),
                        end = Offset(leafRight - rimWidth * 0.5f, leafBottom - corner),
                        strokeWidth = rimWidth,
                    )
                    val hairlineWidth = (0.65f * d * boardReveal).coerceAtLeast(0.1f)
                    drawLine(
                        color = shadowInk.copy(alpha = rightGrooveAlpha),
                        start = Offset(leafRight - rimWidth * 1.45f, leafTop + corner),
                        end = Offset(leafRight - rimWidth * 1.45f, leafBottom - corner),
                        strokeWidth = hairlineWidth,
                    )
                    drawLine(
                        color = shadowInk.copy(alpha = topHairlineAlpha),
                        start = Offset(leafLeft, leafTop + hairlineWidth * 0.5f),
                        end = Offset(leafRight - corner, leafTop + hairlineWidth * 0.5f),
                        strokeWidth = hairlineWidth,
                    )
                    drawLine(
                        color = shadowInk.copy(alpha = bottomHairlineAlpha),
                        start = Offset(leafLeft, leafBottom - hairlineWidth * 0.5f),
                        end = Offset(leafRight - corner, leafBottom - hairlineWidth * 0.5f),
                        strokeWidth = hairlineWidth,
                    )
                }

                // 4. Cast shadow from the live reading page directly onto the topmost underlay leaf (i = 1).
                val topShear = leafShear(1)
                val topLeafRight = size.width + stackRight * topShear
                val topLeafTop = -stackVert * topShear
                val topLeafBottom = size.height + stackVert * topShear
                val liveShadowStrength = (0.45f + 0.55f * slide) * boardReveal
                val liveShadowAlpha = (if (isDarkPaper) 0.54f else 0.34f) * liveShadowStrength

                val liveRightW = (4.8f * d * liveShadowStrength).coerceAtMost((topLeafRight - size.width).coerceAtLeast(0f))
                if (liveRightW > 0.2f) {
                    val liveRightAlpha = (liveShadowAlpha * (1.20f - 0.45f * edgeShading.rightDiffuse)).coerceIn(0f, 0.72f)
                    drawRect(
                        brush =
                            Brush.horizontalGradient(
                                0f to shadowInk.copy(alpha = liveRightAlpha),
                                0.55f to shadowInk.copy(alpha = liveRightAlpha * 0.36f),
                                1f to Color.Transparent,
                                startX = size.width,
                                endX = size.width + liveRightW,
                            ),
                        topLeft = Offset(size.width, 0f),
                        size = Size(liveRightW, size.height),
                    )
                }
                val liveTopH = (2.4f * d * liveShadowStrength).coerceAtMost((-topLeafTop).coerceAtLeast(0f))
                if (liveTopH > 0.2f) {
                    val liveTopAlpha = (liveShadowAlpha * (0.85f - 0.35f * edgeShading.topDiffuse)).coerceIn(0f, 0.62f)
                    drawRect(
                        brush =
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to shadowInk.copy(alpha = liveTopAlpha),
                                startY = -liveTopH,
                                endY = 0f,
                            ),
                        topLeft = Offset(0f, -liveTopH),
                        size = Size(size.width, liveTopH),
                    )
                }
                val liveBottomH = (2.8f * d * liveShadowStrength).coerceAtMost((topLeafBottom - size.height).coerceAtLeast(0f))
                if (liveBottomH > 0.2f) {
                    val liveBottomAlpha = (liveShadowAlpha * (1.20f - 0.45f * edgeShading.bottomDiffuse)).coerceIn(0f, 0.78f)
                    drawRect(
                        brush =
                            Brush.verticalGradient(
                                0f to shadowInk.copy(alpha = liveBottomAlpha),
                                1f to Color.Transparent,
                                startY = size.height,
                                endY = size.height + liveBottomH,
                            ),
                        topLeft = Offset(0f, size.height),
                        size = Size(size.width, liveBottomH),
                    )
                }
            }
        }
    }

private fun spineBoardColor(
    id: String,
    dark: Boolean,
): Color {
    // Match the library's cloth spine swatches.
    val swatches =
        if (dark) {
            listOf(0xFF323E46, 0xFF47352D, 0xFF344036, 0xFF4D453B, 0xFF3D333C, 0xFF2B2825, 0xFF523B2F, 0xFF31403F)
        } else {
            listOf(0xFF4A5862, 0xFF6B4F43, 0xFF4F5D51, 0xFF8C7D6B, 0xFF5A4C58, 0xFF3E3B37, 0xFF7D5A47, 0xFF556664)
        }
    val index = (abs(id.hashCode().toLong()) % swatches.size).toInt()
    return Color(swatches[index])
}

/** Give the board thickness at the point where the face itself becomes edge-on. */
@Composable
private fun CoverBevel(
    sheet: Boolean,
    paper: Color,
    cameraDistance: Float,
    board: () -> Board,
) {
    if (sheet) return
    val shadow = MaterialTheme.colorScheme.scrim
    val light = MaterialTheme.colorScheme.surface
    Canvas(Modifier.fillMaxSize()) {
        val pose = board()
        if (!pose.enabled || pose.angle >= 0f) return@Canvas
        val angle = pose.angle * PI / 180
        val lift = -sin(angle).toFloat()
        val distance = cameraDistance * 72f
        val projection = distance / (distance - pose.width * lift).coerceAtLeast(distance * .25f)
        val x = pose.hingeX + projection * pose.width * cos(angle).toFloat()
        val halfHeight = pose.height * projection / 2f
        val thickness = 3.6.dp.toPx() * lift
        val left = x - thickness * .5f
        if (thickness < .1f || x < -thickness) return@Canvas
        drawRect(
            color = paper,
            topLeft = Offset(left, pose.centerY - halfHeight),
            size = Size(thickness, halfHeight * 2),
            alpha = lift,
        )
        drawLine(
            shadow,
            Offset(left, pose.centerY - halfHeight),
            Offset(left, pose.centerY + halfHeight),
            thickness * .55f,
            alpha =
                lift * .7f,
        )
        drawLine(light, Offset(x, pose.centerY - halfHeight), Offset(x, pose.centerY + halfHeight), thickness * .35f, alpha = lift * .8f)
    }
}

private data class Board(
    val hingeX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val angle: Float,
    val enabled: Boolean = true,
)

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

/** Subtle cosine ambient shading on the hinged cover as it rotates toward and past -90°. */
@Composable
private fun CoverAmbientShadeOverlay(
    angleProvider: () -> Float,
    isFrontFace: Boolean,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val deg = angleProvider()
                    alpha =
                        if (isFrontFace) {
                            val cosVal = cos(deg.coerceIn(-90f, 90f) * PI / 180.0).toFloat().coerceIn(0f, 1f)
                            (1f - cosVal) * 0.22f
                        } else {
                            val cosVal = abs(cos(deg.coerceIn(-180f, -90f) * PI / 180.0).toFloat()).coerceIn(0f, 1f)
                            (1f - cosVal) * 0.20f
                        }
                }.background(Color.Black),
    )
}

/** Layer 3: 3D point-light-driven cast shadow from the hinged front cover onto the opening page. */
@Composable
private fun InteriorCastShadowOverlay(
    alphaProvider: () -> Float,
    coverAngleProvider: () -> Float,
    lightConfig: CoverLightConfig = LocalCoverLightConfig.current,
    lightConfigProvider: (() -> CoverLightConfig)? = null,
) {
    val fallbackLight = remember(lightConfig) { lightConfig.sanitized() }
    val shadowPath = remember { Path() }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val baseAlpha = alphaProvider().coerceIn(0f, 1f)
        if (baseAlpha <= 0.005f) return@Canvas
        val light = (lightConfigProvider?.invoke() ?: fallbackLight).sanitized()
        val w = size.width
        val h = size.height
        val angleDeg = coverAngleProvider().coerceIn(-175f, 0f)
        val theta = abs(angleDeg) * PI / 180.0
        val cosT = cos(theta).toFloat()
        val sinT = sin(theta).toFloat()

        // Outer cover edge in page space (spine fixed at x = 0, negative rotationY lifts toward +z).
        val cx = w * cosT
        val cz = w * sinT
        val lx = w * 0.5f + light.x * h
        val ly = h * 0.5f + light.y * h
        val lz = (light.z * h).coerceAtLeast(h * 0.25f)
        val intensityNorm = (light.intensity / CoverLightConfig.DEFAULT.intensity.coerceAtLeast(0.1f)).coerceIn(0.25f, 1.65f)

        // Subtle hinge/gutter ambient occlusion independent of lamp side.
        val openCloseFactor = (1f - (abs(angleDeg) / 150f).coerceIn(0f, 1f))
        val aoWidth = (w * lerp(0.08f, 0.22f, openCloseFactor)).coerceAtLeast(1f)
        val aoAlpha = lerp(0.08f, 0.26f, openCloseFactor) * baseAlpha
        drawRect(
            brush =
                Brush.horizontalGradient(
                    0.00f to Color.Black.copy(alpha = aoAlpha),
                    0.45f to Color.Black.copy(alpha = aoAlpha * 0.42f),
                    1.00f to Color.Transparent,
                    startX = 0f,
                    endX = aoWidth,
                ),
            size = Size(aoWidth, h),
        )

        // Analytical 3D point-light ray projection of the outer cover corners onto z = 0.
        if (cz > 0.005f * w) {
            val denom = lz - cz
            val t = if (denom > h * 0.08f) lz / denom else lz / (h * 0.08f)
            val sx = (lx + (cx - lx) * t).coerceIn(0f, w * 1.35f)
            val syTop = ly + (0f - ly) * t
            val syBottom = ly + (h - ly) * t
            val reachFrac = (sx / w.coerceAtLeast(1f)).coerceIn(0f, 1f)

            // When light is to the left of the tilted cover's outer edge (or cover is nearly closed), it casts rightward.
            val blocksLamp = cx >= lx || abs(angleDeg) < 92f
            if (blocksLamp && sx > 1f) {
                val lampHeightSoft =
                    ((light.z - CoverLightConfig.MIN_Z) / (CoverLightConfig.MAX_Z - CoverLightConfig.MIN_Z)).coerceIn(
                        0f,
                        1f,
                    )
                val castPeak =
                    (lerp(0.56f, 0.30f, lampHeightSoft) * intensityNorm * baseAlpha * (0.45f + 0.55f * (1f - reachFrac * 0.25f)))
                        .coerceIn(0f, 0.72f)
                val pad = h * 0.15f
                val topY = syTop.coerceIn(-pad, h * 0.5f)
                val botY = syBottom.coerceIn(h * 0.5f, h + pad)
                shadowPath.reset()
                shadowPath.moveTo(0f, 0f)
                shadowPath.lineTo(sx, topY)
                shadowPath.lineTo(sx, botY)
                shadowPath.lineTo(0f, h)
                shadowPath.close()

                val penumbraStop = lerp(0.84f, 0.60f, lampHeightSoft)
                drawPath(
                    path = shadowPath,
                    brush =
                        Brush.horizontalGradient(
                            0.00f to Color.Black.copy(alpha = castPeak),
                            penumbraStop to Color.Black.copy(alpha = castPeak * 0.55f),
                            1.00f to Color.Transparent,
                            startX = 0f,
                            endX = sx,
                        ),
                )
            }
        }
    }
}

/**
 * Bridges the front cover and inner page block along the spine hinge (`x = hingeX`) with a narrow
 * darkened leather joint crease so no bright sub-pixel gap appears while the cover swings open.
 */
@Composable
private fun SpineHingeCrease(
    boardColor: Color,
    stageHeightPx: Float,
    hingeXProvider: () -> Float,
    topYProvider: () -> Float,
    heightPxProvider: () -> Float,
    alphaProvider: () -> Float,
) {
    val density = LocalDensity.current
    val creaseWidthDp = 3.5.dp
    val creaseWidthPx = with(density) { creaseWidthDp.toPx() }
    val creaseCenter = remember(boardColor) { lerpColor(boardColor, Color.Black, 0.46f) }
    val creaseMid = remember(boardColor) { lerpColor(boardColor, Color.Black, 0.22f) }
    Box(
        modifier =
            Modifier
                .fillMaxHeight()
                .width(creaseWidthDp)
                .graphicsLayer {
                    val a = alphaProvider().coerceIn(0f, 1f)
                    alpha = a
                    if (a <= 0.005f) return@graphicsLayer
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = hingeXProvider() - creaseWidthPx * 0.5f
                    translationY = topYProvider()
                    scaleY = (heightPxProvider() / stageHeightPx.coerceAtLeast(1f)).coerceAtLeast(0.01f)
                }.background(
                    Brush.horizontalGradient(
                        0.00f to Color.Transparent,
                        0.22f to creaseMid.copy(alpha = 0.85f),
                        0.50f to creaseCenter,
                        0.78f to creaseMid.copy(alpha = 0.85f),
                        1.00f to Color.Transparent,
                    ),
                ),
    )
}

/**
 * Layer 3 (API 33+ AGSL / API 26–32 Canvas fallback): Matte paper PBR lighting with a bent gutter
 * normal and analytical soft cover-cast shadow driven by the same 3D reading light as the cover.
 */
@Composable
private fun PageLightingAndShadowOverlay(
    alphaProvider: () -> Float,
    coverAngleProvider: () -> Float,
    lightConfigProvider: () -> CoverLightConfig,
    coverAspect: Float,
    isDarkPaper: Boolean,
    enableAgsl: Boolean = true,
) {
    if (enableAgsl && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AgslPageLightingOverlay(
            alphaProvider = alphaProvider,
            coverAngleProvider = coverAngleProvider,
            lightConfigProvider = lightConfigProvider,
            coverAspect = coverAspect,
            isDarkPaper = isDarkPaper,
        )
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            StaticGutterShadow(
                Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = alphaProvider() },
            )
            InteriorCastShadowOverlay(
                alphaProvider = alphaProvider,
                coverAngleProvider = coverAngleProvider,
                lightConfigProvider = lightConfigProvider,
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslPageLightingOverlay(
    alphaProvider: () -> Float,
    coverAngleProvider: () -> Float,
    lightConfigProvider: () -> CoverLightConfig,
    coverAspect: Float,
    isDarkPaper: Boolean,
) {
    val shader = remember { acquirePageLightingShader() }
    if (shader == null) return
    val paint =
        remember {
            android.graphics.Paint().apply {
                blendMode = android.graphics.BlendMode.MULTIPLY
            }
        }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val strength = alphaProvider().coerceIn(0f, 1f)
        if (strength <= 0.004f || size.width < 1f || size.height < 1f) return@Canvas
        val light = lightConfigProvider().sanitized()
        shader.setFloatUniform("uResolution", size.width, size.height)
        shader.setFloatUniform("uLightPos", light.x, light.y, light.z)
        shader.setFloatUniform("uLightIntensity", light.intensity)
        shader.setFloatUniform("uLightWarmth", light.warmth)
        shader.setFloatUniform("uCoverAngleDeg", coverAngleProvider().coerceIn(-175f, 0f))
        shader.setFloatUniform("uEffectStrength", strength)
        shader.setFloatUniform("uAspect", coverAspect.coerceIn(0.45f, 1.15f))
        shader.setFloatUniform("uIsDarkPaper", if (isDarkPaper) 1f else 0f)
        paint.shader = shader
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

@Volatile
private var pageLightingShaderWarmed = false

@Volatile
private var prewarmedPageLightingShader: Any? = null

/** Pre-compiles the page-lighting AGSL RuntimeShader once off the UI thread so first open from Library stays smooth. */
internal fun prewarmPageLightingShader() {
    if (pageLightingShaderWarmed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    pageLightingShaderWarmed = true
    prewarmedPageLightingShader = runCatching { RuntimeShader(PAGE_LIGHTING_SHADOW_AGSL) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun acquirePageLightingShader(): RuntimeShader? {
    val warmed = prewarmedPageLightingShader as? RuntimeShader
    if (warmed != null) {
        synchronized(PAGE_LIGHTING_SHADOW_AGSL) {
            val taken = prewarmedPageLightingShader as? RuntimeShader
            if (taken != null) {
                prewarmedPageLightingShader = null
                return taken
            }
        }
    }
    return runCatching { RuntimeShader(PAGE_LIGHTING_SHADOW_AGSL) }.getOrNull()
}

private const val PAGE_LIGHTING_SHADOW_AGSL = """
    uniform float2 uResolution;
    uniform float3 uLightPos;
    uniform float uLightIntensity;
    uniform float uLightWarmth;
    uniform float uCoverAngleDeg;
    uniform float uEffectStrength;
    uniform float uAspect;
    uniform float uIsDarkPaper;

    float hash12(float2 p) {
        float3 p3 = fract(float3(p.xyx) * 0.1031);
        p3 += dot(p3, p3.yzx + 33.33);
        return fract((p3.x + p3.y) * p3.z);
    }

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / max(uResolution, float2(1.0));
        float aspect = max(uAspect, 0.45);

        // 1. Bent gutter normal curving gently downward into the spine valley + fine matte paper grain.
        float gutterT = 1.0 - smoothstep(0.0, 0.18, uv.x);
        float gutterTiltX = -0.62 * gutterT * gutterT;
        float2 grainCoord = floor(fragCoord * 0.5);
        float grainX = (hash12(grainCoord) - 0.5) * 0.06;
        float grainY = (hash12(grainCoord + float2(17.3, 41.9)) - 0.5) * 0.06;
        float3 N = normalize(float3(gutterTiltX + grainX, grainY, 1.0));

        // 2. Matte paper PBR lighting (high roughness ~0.92, metallic 0.0, zero plastic specular)
        // in the exact same 3D point-light coordinate space as COVER_PBR_AGSL.
        float3 P = float3((uv.x - 0.5) * aspect, uv.y - 0.5, 0.0);
        float3 Lvec = uLightPos - P;
        float distSq = dot(Lvec, Lvec);
        float3 L = Lvec * inversesqrt(max(distSq, 0.0001));
        float attenuation = (1.35 * 1.35) / (distSq + 0.35);
        float intensityNorm = clamp(uLightIntensity / 0.7, 0.0, 1.8);

        float ndl = max(dot(N, L), 0.0);
        float3 Lfill = normalize(float3(0.35, -0.25, 0.90));
        float ndlFill = max(dot(N, Lfill), 0.0);
        float diffuse = 0.62 + 0.14 * ndlFill + 0.24 * ndl * clamp(attenuation * 0.55 * intensityNorm, 0.0, 1.35);
        float3 lightTint = mix(float3(1.0), float3(1.0, 0.91, 0.80), clamp(uLightWarmth, 0.0, 1.0));
        float3 litPaper = clamp(float3(diffuse) * mix(float3(1.0), lightTint, 0.25 * clamp(uLightWarmth, 0.0, 1.0)), 0.36, 1.0);

        // 3. Analytical soft cover-cast shadow driven by cover opening angle theta (0 -> 120+ deg).
        float theta = radians(clamp(abs(uCoverAngleDeg), 0.0, 175.0));
        float cosT = cos(theta);
        float sinT = sin(theta);
        float cx = aspect * cosT;
        float cz = aspect * sinT;
        float lx = uLightPos.x + 0.5 * aspect;
        float lz = max(uLightPos.z, 0.25);
        float denom = max(lz - cz, 0.08);
        float tProj = lz / denom;
        float shadowReachX = (lx + (cx - lx) * tProj) / aspect;

        float penumbraWidth = mix(0.05, 0.34, clamp(theta / 2.094, 0.0, 1.0))
            * mix(0.75, 1.35, clamp((lz - 0.35) / 2.5, 0.0, 1.0));
        float shadowEdge = 1.0 - smoothstep(shadowReachX - penumbraWidth, shadowReachX + penumbraWidth * 0.65, uv.x);
        float blockFade = smoothstep(-0.25, 0.12, (cx - lx) / aspect) * (1.0 - smoothstep(1.85, 2.65, theta));
        float closeCoverFade = 1.0 - smoothstep(0.0, 1.60, theta);
        float coverShadowWeight = max(blockFade, closeCoverFade * 0.72) * smoothstep(0.02, 0.14, theta);
        float castStrength = clamp((0.36 + 0.22 * clamp(intensityNorm, 0.25, 1.4)) * mix(1.0, 0.72, uIsDarkPaper), 0.0, 0.64);
        float castFactor = 1.0 - shadowEdge * coverShadowWeight * castStrength;

        // 4. Tight hinge contact ambient occlusion along the left spine edge.
        float openClose = 1.0 - clamp(abs(uCoverAngleDeg) / 150.0, 0.0, 1.0);
        float ao = 1.0 - (1.0 - smoothstep(0.0, mix(0.045, 0.12, openClose), uv.x)) * mix(0.10, 0.32, openClose);

        float3 finalMult = clamp(litPaper * castFactor * ao, float3(0.20), float3(1.0));
        float3 blended = mix(float3(1.0), finalMult, clamp(uEffectStrength, 0.0, 1.0));
        return half4(half3(blended), 1.0);
    }
"""

private object EllipticalShadowBitmapCache {
    private const val SIZE_PX = 256

    val imageBitmap: ImageBitmap by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val bmp = createBitmap(SIZE_PX, SIZE_PX)
        val canvas = android.graphics.Canvas(bmp)
        val radius = SIZE_PX * 0.5f
        val paint =
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    android.graphics.RadialGradient(
                        radius,
                        radius,
                        radius,
                        intArrayOf(
                            android.graphics.Color.argb(184, 0, 0, 0),
                            android.graphics.Color.argb(115, 0, 0, 0),
                            android.graphics.Color.argb(46, 0, 0, 0),
                            android.graphics.Color.argb(12, 0, 0, 0),
                            android.graphics.Color.TRANSPARENT,
                        ),
                        floatArrayOf(0.00f, 0.46f, 0.72f, 0.88f, 1.00f),
                        android.graphics.Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawCircle(radius, radius, radius, paint)
        bmp.asImageBitmap()
    }
}

/**
 * Layer 4: Pre-baked 256x256 soft elliptical drop shadow shifted opposite the 3D reading light.
 * Avoids the previous full-screen RenderEffect blur pass and per-frame radial gradient evaluation.
 */
@Composable
private fun EllipticalDropShadow(
    alphaProvider: () -> Float,
    centerProvider: () -> Offset,
    radiiProvider: () -> Size,
    lightConfig: CoverLightConfig = LocalCoverLightConfig.current,
    lightConfigProvider: (() -> CoverLightConfig)? = null,
) {
    val fallbackLight = remember(lightConfig) { lightConfig.sanitized() }
    val shadowBitmap = remember { EllipticalShadowBitmapCache.imageBitmap }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val light = (lightConfigProvider?.invoke() ?: fallbackLight).sanitized()
        val intensityNorm = (light.intensity / CoverLightConfig.DEFAULT.intensity.coerceAtLeast(0.1f)).coerceIn(0.35f, 1.45f)
        val alpha = (alphaProvider() * intensityNorm).coerceIn(0f, 1f)
        if (alpha <= 0.005f) return@Canvas
        val baseCenter = centerProvider()
        val radii = radiiProvider()
        val heightNorm = ((light.z - CoverLightConfig.MIN_Z) / (CoverLightConfig.MAX_Z - CoverLightConfig.MIN_Z)).coerceIn(0f, 1f)
        val spread = lerp(1.16f, 0.94f, heightNorm)
        val rx = (radii.width * 0.5f * spread).coerceAtLeast(1f)
        val ry = (radii.height * 0.5f * spread).coerceAtLeast(1f)
        val shiftScale = lerp(0.12f, 0.04f, heightNorm)
        val centerX = baseCenter.x - light.x * radii.width * shiftScale
        val centerY = baseCenter.y - light.y * radii.height * shiftScale
        drawImage(
            image = shadowBitmap,
            dstOffset = IntOffset((centerX - rx).roundToInt(), (centerY - ry).roundToInt()),
            dstSize = IntSize((rx * 2f).roundToInt().coerceAtLeast(1), (ry * 2f).roundToInt().coerceAtLeast(1)),
            alpha = alpha,
            filterQuality = FilterQuality.Low,
        )
    }
}

/** Striped fore-edge highlight for loose PDF sheets. */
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

/**
 * Returns a circular-looking rounded rect outline even when the parent applies non-uniform `scaleX != scaleY`,
 * with optional independent spine-side (`leftRadius*`) radii so the hinge edge stays square once lifted.
 */
private fun compensatedCornerShape(
    radiusXPx: Float,
    radiusYPx: Float,
    leftRadiusXPx: Float = radiusXPx,
    leftRadiusYPx: Float = radiusYPx,
): Shape {
    val qx = (radiusXPx.coerceAtLeast(0f) * 2f).toInt() / 2f
    val qy = (radiusYPx.coerceAtLeast(0f) * 2f).toInt() / 2f
    val lqx = (leftRadiusXPx.coerceAtLeast(0f) * 2f).toInt() / 2f
    val lqy = (leftRadiusYPx.coerceAtLeast(0f) * 2f).toInt() / 2f
    return CompensatedRoundRectShape(qx, qy, lqx, lqy)
}

private data class CompensatedRoundRectShape(
    private val radiusXPx: Float,
    private val radiusYPx: Float,
    private val leftRadiusXPx: Float,
    private val leftRadiusYPx: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val rightRadius = CornerRadius(radiusXPx, radiusYPx)
        val leftRadius = CornerRadius(leftRadiusXPx, leftRadiusYPx)
        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                topLeftCornerRadius = leftRadius,
                topRightCornerRadius = rightRadius,
                bottomRightCornerRadius = rightRadius,
                bottomLeftCornerRadius = leftRadius,
            ),
        )
    }
}

/** Layer 6: Counter-mirrored Inside Front-Cover Lining rendered when cover rotates past -90°. */
@Composable
private fun InsideCoverLining(
    paper: Color,
    paperTexture: PaperTextureSpec,
    sheet: Boolean,
) {
    if (sheet) return
    val ink = MaterialTheme.colorScheme.scrim
    val crease =
        Brush.horizontalGradient(
            0f to ink.copy(alpha = 0.33f),
            0.16f to Color.Transparent,
            1f to ink.copy(alpha = 0.04f),
        )
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .readerBackgroundTexture(
                    baseColor = paper,
                    texture = paperTexture.texture,
                    intensity = paperTexture.intensity,
                    isDark = paperTexture.isDark,
                    customTexture = paperTexture.customTexture,
                    textureScale = paperTexture.scale,
                ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val rim = size.minDimension * 0.024f
            drawRect(ink, alpha = 0.48f, style = Stroke(rim * 2))
            drawRect(
                ink,
                topLeft = Offset(rim * 1.4f, rim * 1.4f),
                size = Size(size.width - rim * 2.8f, size.height - rim * 2.8f),
                alpha = 0.2f,
                style = Stroke(1.dp.toPx()),
            )
            drawRect(crease)
        }
    }
}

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
    paperTexture: PaperTextureSpec,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .readerBackgroundTexture(
                    baseColor = readerBackgroundColor,
                    texture = paperTexture.texture,
                    intensity = paperTexture.intensity,
                    isDark = paperTexture.isDark,
                    customTexture = paperTexture.customTexture,
                    textureScale = paperTexture.scale,
                ).padding(horizontal = 28.dp, vertical = 56.dp),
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

/**
 * Close timing in elapsed wall time. The same curves are evaluated in reverse
 * when an interrupted close is caught, or a predictive gesture is cancelled.
 * Values describe the remaining open pose and shelf clearance.
 */
internal object SpineMotionTiming {
    const val HANDOFF = .95f
    private val hingeEase = CubicBezierEasing(.40f, 0f, .60f, 1f)
    private val shrinkEase = CubicBezierEasing(.30f, 0f, .35f, 1f)
    private val turnEase = CubicBezierEasing(.20f, .25f, .65f, 1f)

    data class Pose(
        val hinge: Float,
        val expand: Float,
        val turn: Float,
        val neighbors: Float,
    )

    fun close(raw: Float): Pose {
        val elapsed = (1f - raw).coerceIn(0f, 1f)

        fun remaining(
            ease: Easing,
            start: Float,
            end: Float,
        ): Float = 1f - ease.segment(elapsed, start, end)
        return Pose(
            hinge = remaining(hingeEase, 0f, .65f),
            expand = remaining(shrinkEase, 0f, HANDOFF),
            turn = remaining(turnEase, .38f, HANDOFF),
            neighbors = remaining(EasePartOpen, .65f, 1f),
        )
    }
}

private fun Easing.segment(
    t: Float,
    from: Float,
    to: Float,
): Float = transform(((t - from) / (to - from)).coerceIn(0f, 1f))

/**
 * A composition-local cache for the immutable geometry captured by a frame calculator.
 * Read progress at each draw/layer callback so Compose still observes the animation.
 * Recomposition creates a new cache when geometry or transition inputs can change.
 */
internal class MotionFrameMemo<T : Any>(
    private val calculate: (Float) -> T,
) {
    private var lastProgress = 0f
    private var lastFrame: T? = null

    fun at(progress: Float): T {
        val cached = lastFrame
        if (cached != null && progress == lastProgress) return cached
        val frame = calculate(progress)
        lastProgress = progress
        lastFrame = frame
        return frame
    }
}

private data class FlatBookFrame(
    val leftPx: Float,
    val topPx: Float,
    val currW: Float,
    val currH: Float,
    val coverAngle: Float,
    val faceAlpha: Float,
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
    val faceAlpha: Float,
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
private const val REDUCE_MOTION_FADE_MS = 150
private const val MIN_SPRING_DURATION_MS = 120
private const val CRITICALLY_DAMPED_SETTLE_FACTOR = 7.2f
private const val MIN_SPRING_STIFFNESS = 12f
private const val MAX_SPRING_STIFFNESS = 2000f
private const val SPRING_VISIBILITY_THRESHOLD = 0.006f
internal const val OPENING_INTERACTIVE_EXPAND_THRESHOLD = 0.90f
private const val PREDICTIVE_BACK_MAX_SCRUB = 0.24f
internal const val BOOK_STAGE_CAMERA_DISTANCE_MULT = 60f
internal const val SPINE_STAGE_CAMERA_DISTANCE_MULT = 60f
private const val COVER_OPEN_ANGLE_DEG = -168f
private const val COVER_CORNER_RADIUS_DP = 10f
private const val SPINE_COVER_ASPECT_RATIO = 0.71f
private const val SHELF_RIGHT_MARGIN_DP = 18f
private const val SHELF_LEFT_CLEARANCE_DP = 26f
private const val SHELF_RIGHT_CLEARANCE_DP = 20f
private const val EDGE_FADE_DEGREES = 7f
private const val INNER_PAGE_REVEAL_DEGREES = 6f
private const val SPINE_CORNER_FLATTEN_DEGREES = 14f
private const val PAGE_BLOCK_LIP_FRAC = 0.022f
private const val PAGE_BLOCK_INSET_EASE_START_U = 0.68f
private const val SPINE_PART_COMPLETE_U = 0.28f
private const val SPINE_TURN_END_U = 0.44f
private const val SPINE_EXPAND_START_U = 0.04f
private const val SPINE_HINGE_START_U = 0.14f
private const val PDF_DISSOLVE_END_U = 0.24f
private const val SPINE_CLOSE_HANDOFF_T = 0.985f
private const val LIST_TITLE_COMPLETE_U = 0.35f

internal data class CoverRenderSize(
    val widthPx: Float,
    val heightPx: Float,
    val aspectRatio: Float,
)

internal fun computeCoverRenderSize(
    coverLayoutW: Float,
    coverLayoutH: Float,
    stageHeightPx: Float,
    maxRenderHeightPx: Float = MAX_COVER_RENDER_HEIGHT_PX,
): CoverRenderSize {
    val safeH = coverLayoutH.coerceAtLeast(1f)
    val aspect = (coverLayoutW / safeH).coerceIn(0.45f, 1.15f)
    val capH = maxRenderHeightPx.coerceAtLeast(1f)
    val renderH = maxOf(safeH, minOf(stageHeightPx.coerceAtLeast(safeH), capH))
    return CoverRenderSize(widthPx = renderH * aspect, heightPx = renderH, aspectRatio = aspect)
}

internal fun computeCoverScale(
    currW: Float,
    currH: Float,
    coverRenderW: Float,
    coverRenderH: Float,
    isSheet: Boolean,
    pullScale: Float = 1f,
): Pair<Float, Float> {
    val rawSx = ((currW / coverRenderW.coerceAtLeast(1f)) * pullScale).coerceAtLeast(0.01f)
    val rawSy = ((currH / coverRenderH.coerceAtLeast(1f)) * pullScale).coerceAtLeast(0.01f)
    return if (isSheet) {
        val uniform = minOf(rawSx, rawSy)
        uniform to uniform
    } else {
        rawSy to rawSy
    }
}

/**
 * Simulates the physical book lifting closer to the reading lamp as it opens off the shelf.
 * At `openLift == 0`, returns the exact resting [baseLight] so frame 0 matches the shelf cover.
 * As `openLift` approaches 1, effective Z decreases toward the book and dim lights gently gain
 * proximity prominence (while keeping `intensity == 0` off) so cover speculars and cast shadows
 * stay clearly legible even when resting lighting uses a high Z and low intensity.
 */
internal fun computeBookOpenEffectiveLight(
    baseLight: CoverLightConfig,
    openLift: Float,
): CoverLightConfig {
    val base = baseLight.sanitized()
    val lift = openLift.coerceIn(0f, 1f)
    if (lift <= 0.0005f) return base
    val targetZ = (base.z * BOOK_OPEN_LIGHT_Z_FACTOR).coerceIn(CoverLightConfig.MIN_Z, BOOK_OPEN_LIGHT_MAX_Z)
    val effectiveZ = lerp(base.z, targetZ, lift)
    val effectiveIntensity =
        if (base.intensity <= 0.01f) {
            base.intensity
        } else {
            val targetIntensity =
                maxOf(
                    base.intensity * BOOK_OPEN_LIGHT_INTENSITY_BOOST,
                    minOf(BOOK_OPEN_LIGHT_PROXIMITY_FLOOR, base.intensity + BOOK_OPEN_LIGHT_INTENSITY_ADD),
                ).coerceAtMost(CoverLightConfig.MAX_INTENSITY)
            lerp(base.intensity, targetIntensity, lift)
        }
    return base.copy(z = effectiveZ, intensity = effectiveIntensity).sanitized()
}

internal data class InsetPageBounds(
    val leftPx: Float,
    val topPx: Float,
    val widthPx: Float,
    val heightPx: Float,
    val rightInsetPx: Float,
    val vertInsetPx: Float,
    val insetWeight: Float,
)

/**
 * Insets the bound text block by a uniform physical lip (`~2.2%` of the shorter book side) on top,
 * bottom, and right inside the hardcover boards while opening, then eases smoothly to 0% over
 * `u = 0.68..1.0` so the reading page lands at exact 100% full screen with zero reflow.
 */
internal fun computeInsetPageBounds(
    leftPx: Float,
    topPx: Float,
    currW: Float,
    currH: Float,
    openProgress: Float,
    isSheet: Boolean,
): InsetPageBounds {
    val safeW = currW.coerceAtLeast(1f)
    val safeH = currH.coerceAtLeast(1f)
    val u = openProgress.coerceIn(0f, 1f)
    if (isSheet || u >= 1f) {
        return InsetPageBounds(
            leftPx = leftPx,
            topPx = topPx,
            widthPx = safeW,
            heightPx = safeH,
            rightInsetPx = 0f,
            vertInsetPx = 0f,
            insetWeight = 0f,
        )
    }
    val insetWeight = (1f - pbrSmoothstep(PAGE_BLOCK_INSET_EASE_START_U, 1f, u)).coerceIn(0f, 1f)
    val lipPx = minOf(safeW, safeH) * PAGE_BLOCK_LIP_FRAC * insetWeight
    return InsetPageBounds(
        leftPx = leftPx,
        topPx = topPx + lipPx,
        widthPx = (safeW - lipPx).coerceAtLeast(1f),
        heightPx = (safeH - lipPx * 2f).coerceAtLeast(1f),
        rightInsetPx = lipPx,
        vertInsetPx = lipPx,
        insetWeight = insetWeight,
    )
}

internal data class UniformPageTransform(
    val scale: Float,
    val leftPx: Float,
    val topPx: Float,
    val rightGapLocalPx: Float,
    val vertGapLocalPx: Float,
)

/**
 * Computes a uniform (`sx == sy`) transform for the live reading page inside the animated book
 * footprint so text is never stretched or squeezed. Any leftover width/height between the page
 * and the cover's outer edge is returned in local unscaled coordinates so [volumeUnderlay] can
 * fill the difference with stepped page leaves.
 */
internal fun computeUniformPageTransform(
    outerLeftPx: Float,
    outerTopPx: Float,
    currW: Float,
    currH: Float,
    stageWidthPx: Float,
    stageHeightPx: Float,
    openProgress: Float,
    isSheet: Boolean,
): UniformPageTransform {
    val bounds = computeInsetPageBounds(outerLeftPx, outerTopPx, currW, currH, openProgress, isSheet)
    val safeStageW = stageWidthPx.coerceAtLeast(1f)
    val safeStageH = stageHeightPx.coerceAtLeast(1f)
    val sx = (bounds.widthPx / safeStageW).coerceAtLeast(0.01f)
    val sy = (bounds.heightPx / safeStageH).coerceAtLeast(0.01f)
    val uniform = minOf(sx, sy)
    val renderedW = safeStageW * uniform
    val renderedH = safeStageH * uniform
    val extraRightScreenPx = (currW - renderedW).coerceAtLeast(0f)
    val extraVertScreenPx = ((currH - renderedH) * 0.5f).coerceAtLeast(0f)
    return UniformPageTransform(
        scale = uniform,
        leftPx = bounds.leftPx,
        topPx = outerTopPx + extraVertScreenPx,
        rightGapLocalPx = extraRightScreenPx / uniform,
        vertGapLocalPx = extraVertScreenPx / uniform,
    )
}

internal data class StackEdgeShading(
    val rightDiffuse: Float,
    val bottomDiffuse: Float,
    val topDiffuse: Float,
    val warmTint: Float,
)

/**
 * Computes directional Lambertian diffuse shading for the 3D page-stack side faces:
 * right fore-edge `N = (+1, 0, 0.35)`, bottom edge `N = (0, +1, 0.35)`, and top edge `N = (0, -1, 0.35)`
 * against the active reading light (screen space: `+x` right, `+y` down, `+z` toward viewer).
 */
internal fun computeStackEdgeShading(lightConfig: CoverLightConfig): StackEdgeShading {
    val light = lightConfig.sanitized()
    val lx = light.x
    val ly = light.y - 0.25f
    val lz = light.z.coerceAtLeast(0.25f)
    val keyLen = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(0.0001f)
    val kx = lx / keyLen
    val ky = ly / keyLen
    val kz = lz / keyLen

    // Gentle overhead-right room fill so the fore-edge still reads lighter than the downward-facing bottom edge.
    val fillLen = sqrt(0.42f * 0.42f + (-0.22f) * (-0.22f) + 0.88f * 0.88f)
    val fx = 0.42f / fillLen
    val fy = -0.22f / fillLen
    val fz = 0.88f / fillLen

    val nLen = sqrt(1f + 0.35f * 0.35f)
    val nAxis = 1f / nLen
    val nZ = 0.35f / nLen
    val intensityFactor = (light.intensity / CoverLightConfig.DEFAULT.intensity.coerceAtLeast(0.1f)).coerceIn(0f, 1.5f)

    fun faceDiffuse(
        nx: Float,
        ny: Float,
        ambient: Float,
    ): Float {
        val keyDot = (nx * kx + ny * ky + nZ * kz).coerceAtLeast(0f)
        val fillDot = (nx * fx + ny * fy + nZ * fz).coerceAtLeast(0f)
        return (ambient + 0.32f * fillDot + 0.52f * keyDot * intensityFactor).coerceIn(0.12f, 1f)
    }

    return StackEdgeShading(
        rightDiffuse = faceDiffuse(nx = nAxis, ny = 0f, ambient = 0.34f),
        bottomDiffuse = faceDiffuse(nx = 0f, ny = nAxis, ambient = 0.22f),
        topDiffuse = faceDiffuse(nx = 0f, ny = -nAxis, ambient = 0.34f),
        warmTint = light.warmth.coerceIn(0f, 1f),
    )
}

private const val BOOK_OPEN_LIGHT_Z_FACTOR = 0.40f
private const val BOOK_OPEN_LIGHT_MAX_Z = 0.95f
private const val BOOK_OPEN_LIGHT_INTENSITY_BOOST = 1.45f
private const val BOOK_OPEN_LIGHT_PROXIMITY_FLOOR = 1.15f
private const val BOOK_OPEN_LIGHT_INTENSITY_ADD = 0.55f

private const val SHELF_RECEDE_SCALE = 0.935f
private const val SHELF_MAX_BLUR_DP = 1.5f
private const val SHELF_BLUR_DOWNSAMPLE_SCALE = 0.5f
private const val FALLBACK_SCALE_MIN = 0.88f
private const val MAX_COVER_RENDER_HEIGHT_PX = 1920f
private const val STAGE_COVER_MAX_DIM_PX = 1080

private val EaseTurnSpine = CubicBezierEasing(0.22f, 0.0f, 0.30f, 1.0f)
private val EaseSpineUnfold = CubicBezierEasing(0.20f, 0.0f, 0.14f, 1.0f)
private val EasePartOpen = CubicBezierEasing(0.25f, 0.0f, 0.20f, 1.0f)
