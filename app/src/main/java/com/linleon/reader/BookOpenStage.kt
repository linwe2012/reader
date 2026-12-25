package com.linleon.reader

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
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
import java.lang.ref.WeakReference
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

    val isTransitioning: Boolean
        get() = phase == BookStagePhase.OPENING || phase == BookStagePhase.CLOSING

    val isBookMounted: Boolean
        get() = activeBook != null && phase != BookStagePhase.CLOSED

    /**
     * Render-thread normalized 0..1 shelf recede factor for scaling/dimming/blurring the library backdrop.
     * Always call strictly inside `graphicsLayer` or `drawBehind` lambdas for zero recompositions.
     */
    fun shelfRecedeProgress(): Float {
        if (useFallbackAnimation) return 0f
        return when (phase) {
            BookStagePhase.CLOSED -> 0f
            BookStagePhase.OPEN -> 1f
            BookStagePhase.OPENING -> {
                val raw = rawProgress.value.coerceIn(0f, 1f)
                EaseDepth.transform(raw)
            }
            BookStagePhase.CLOSING -> {
                val closeRaw = (1f - rawProgress.value).coerceIn(0f, 1f)
                1f - CloseDepth.transform(closeRaw)
            }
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

        // Leave the live reader in its original parent at rest. Moving a mounted
        // FragmentContainerView can detach Pdfium's drawing surface and leave a
        // white page. At progress 1 the page transform is the identity.
        val isOpening = phase != BookStagePhase.CLOSING
        val progressProvider: () -> Float = {
            val v = controller.rawProgress.value.coerceIn(0f, 1f)
            if (isOpening) v else 1f - v
        }

        if (origin.mode == LibraryViewMode.SPINE_SHELF && origin.spineWidthPx > 0f && origin.spineHeightPx > 0f) {
            SpineBook3DOverlay(
                book = book,
                origin = origin,
                isOpening = isOpening,
                atRest = phase == BookStagePhase.OPEN,
                rawProgress = progressProvider,
                stageWidthPx = stageWidthPx,
                stageHeightPx = stageHeightPx,
                readerBackgroundColor = readerBackgroundColor,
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
                atRest = phase == BookStagePhase.OPEN,
                rawProgress = progressProvider,
                stageWidthPx = stageWidthPx,
                stageHeightPx = stageHeightPx,
                readerBackgroundColor = readerBackgroundColor,
                coverProgress = if (origin.progressOnCover) bookProgress.toFloat() else null,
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
    isOpening: Boolean,
    atRest: Boolean,
    rawProgress: () -> Float,
    stageWidthPx: Float,
    stageHeightPx: Float,
    readerBackgroundColor: Color,
    coverProgress: Float?,
    readerContent: @Composable (Book) -> Unit,
) {
    val density = LocalDensity.current
    val densityScale = density.density
    val camDist = BOOK_STAGE_CAMERA_DISTANCE_MULT * densityScale
    val startRect = origin.localBounds
    val startCornerDp = origin.cornerRadiusDp.coerceIn(0f, 24f)
    val sheet = book.format == BookFormat.PDF
    val darkPaper = readerBackgroundColor.luminance() < 0.45f
    // Reuse the exact shelf layout for typography, image fit and progress at both ends.
    val coverLayoutW = startRect.width
    val coverLayoutH = startRect.height
    val coverLayoutWDp = with(density) { coverLayoutW.toDp() }
    val coverLayoutHDp = with(density) { coverLayoutH.toDp() }
    val pose = SpreadPose(stageWidthPx, stageHeightPx, coverLayoutW / coverLayoutH, sheet)

    fun frame(raw: Float): FlatBookFrame {
        val t = raw.coerceIn(0f, 1f)
        val lift = if (isOpening) EaseLift.segment(t, 0f, 0.42f) else 1f - CloseBoundsEasing.segment(t, 0.42f, 1f)
        val expand = if (isOpening) EaseToPage.segment(t, 0.39f, 1f) else 1f - CloseBoundsEasing.segment(t, 0f, 0.55f)
        // Let the page bow into view before the rigid cover reaches the text.
        val hinge = if (isOpening) OpenHingeEasing.segment(t, 0.10f, 0.90f) else 1f - CloseHingeEasing.segment(t, 0.13f, 0.72f)
        val sweep = sin(hinge * PI).toFloat()
        val airborne = lift * (1f - expand)
        return FlatBookFrame(
            leftPx = pose.x(startRect.left, lift, expand),
            topPx = pose.y(startRect.top, lift, expand),
            currW = pose.width(coverLayoutW, lift, expand),
            currH = pose.height(coverLayoutH, lift, expand),
            coverAngle = if (sheet) 0f else COVER_OPEN_ANGLE_DEG * hinge,
            // A PDF thumbnail already *is* its first page. Dissolve it into the
            // live viewport while expanding, without flipping a duplicate jacket.
            faceAlpha = if (sheet) 1f - FastOutSlowInEasing.segment(expand, 0f, 0.42f) else 1f,
            cornerDp = startCornerDp * (1f - expand),
            sheenProgress = lerp(-0.65f, 0.85f, hinge),
            sheenAlpha = sweep * if (sheet) 0.09f else 0.52f,
            castShadowAlpha = if (sheet) 0f else 1f - hinge,
            dropShadowAlpha = airborne * if (sheet) 0.44f else 0.77f,
            pageEdgeAlpha = airborne * (1f - hinge) * 0.8f,
            shadowElevationDp = if (sheet) airborne * 5f else 0f,
        )
    }

    Box(
        modifier = Modifier.fillMaxSize().graphicsLayer { clip = false },
        contentAlignment = Alignment.TopStart,
    ) {
        if (!atRest) {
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
        }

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
        ) pageContent@{
            // Keep the same reader subtree through the hinge and into full screen.
            val page =
                if (isOpening || sheet) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxSize().paperCurlEffect(readerBackgroundColor, darkPaper, rawProgress, false)
                }
            Box(page) { readerContent(book) }
            if (atRest) return@pageContent
            if (!sheet) {
                StaticGutterShadow(
                    Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = frame(rawProgress()).castShadowAlpha },
                )
            }
            // Layer 3: Dynamic interior cast shadow from hinged front cover.
            InteriorCastShadowOverlay(alphaProvider = { frame(rawProgress()).castShadowAlpha })
        }

        if (atRest) return@Box

        // Physical page-block edge along right side of book.
        PageBlockEdgeStrip(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .width(if (sheet) 0.7.dp else 3.5.dp)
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
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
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
                        alpha = f.faceAlpha
                        shadowElevation = f.shadowElevationDp * densityScale
                        shape = compensatedCornerShape(cornerPx / sx, cornerPx / sy)
                        clip = f.cornerDp > 0.25f
                    },
        ) {
            // Swap the front and the lining at the edge-on pose.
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
                    compact = origin.compact,
                    progressBar = coverProgress,
                    cornerRadius = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                if (origin.compact && !sheet && book.effectiveCoverPath == null) {
                    // The compact slot carries an initial. Reveal a second, fixed-size
                    // jacket as it grows without reflowing the title at every pixel.
                    val detailScale = (160.dp / coverLayoutWDp).coerceAtLeast(1f)
                    BookCoverThumbnail(
                        book = book,
                        cornerRadius = 0.dp,
                        modifier =
                            Modifier
                                .wrapContentSize(Alignment.TopStart, unbounded = true)
                                .requiredSize(coverLayoutWDp * detailScale, coverLayoutHDp * detailScale)
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = 1f / detailScale
                                    scaleY = scaleX
                                    val width = frame(rawProgress()).currW / densityScale
                                    alpha = FastOutSlowInEasing.segment(width, 72f, 100f)
                                },
                    )
                }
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
                InsideCoverLining(readerBackgroundColor, sheet)
            }
        }
        CoverBevel(sheet, readerBackgroundColor, camDist) {
            val f = frame(rawProgress())
            Board(f.leftPx, f.topPx + f.currH * .5f, f.currW, f.currH, f.coverAngle)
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
    atRest: Boolean,
    rawProgress: () -> Float,
    stageWidthPx: Float,
    stageHeightPx: Float,
    readerBackgroundColor: Color,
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
    val sheet = book.format == BookFormat.PDF
    val darkPaper = readerBackgroundColor.luminance() < 0.45f
    // Match the cover's physical 0.71 aspect ratio so the jacket is never stretched 1.58x horizontally.
    val coverAspect = SPINE_COVER_ASPECT_RATIO
    val pose = SpreadPose(stageWidthPx, stageHeightPx, coverAspect, sheet)
    val coverLayoutW = initCoverW
    val coverLayoutH = spineH
    val coverLayoutWDp = with(density) { coverLayoutW.toDp() }
    val coverLayoutHDp = with(density) { coverLayoutH.toDp() }

    fun frameKinematics(raw: Float): SpineFrame {
        val t = raw.coerceIn(0f, 1f)
        // Follow the reference's overlapping phases: clear the slot, pull, face the
        // reader, then hinge. On return, seat the spine before closing the gap.
        val turn = if (isOpening) EaseTurnOpen.segment(t, .08f, .50f) else 1f - EaseTurnClose.segment(t, .40f, .92f)
        val lift = if (isOpening) EaseExpandOpen.segment(t, .20f, .56f) else 1f - EaseShrinkClose.segment(t, .38f, .74f)
        val expand = if (isOpening) EaseToPage.segment(t, .55f, 1f) else 1f - EaseShrinkClose.segment(t, .04f, .48f)
        // Delay the hinge until the page starts curling, keeping the shelf turn on time.
        val hinge = if (isOpening) EaseHingeOpen.segment(t, .42f, 1f) else 1f - EaseHingeClose.segment(t, .10f, .52f)
        val pull = sin(turn * PI).toFloat().coerceAtLeast(0f)
        val angle = 90f * (1f - turn)
        val board = ((90f - angle) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
        val airborne = (turn + pull * .45f).coerceAtMost(1f) * (1f - expand)
        val landed = !isOpening && t >= SPINE_CLOSE_HANDOFF_T
        return SpineFrame(
            hingeX = pose.x(lerp(spineRightEdge, pocketLeft, turn), lift, expand),
            topY = pose.y(spineTop, lift, expand) - pull * 14f * densityScale,
            currW = pose.width(initCoverW, lift, expand),
            currH = pose.height(spineH, lift, expand),
            rotY = angle,
            coverAngle = if (sheet) 0f else COVER_OPEN_ANGLE_DEG * hinge,
            // A PDF thumbnail already *is* its first page. Dissolve it into the
            // live viewport while expanding, without flipping a duplicate jacket.
            faceAlpha = if (sheet) 1f - FastOutSlowInEasing.segment(expand, 0f, 0.42f) else 1f,
            pullScale = 1f + pull * .075f,
            // Elevated Android outlines project sharp wedges above a rotated
            // board. Keep the soft drop shadow and add contact only once flat.
            shadowElevationDp = if (sheet) airborne * 5f * lift else 0f,
            spineAlpha = if (landed) 0f else ((1f - turn) * 10f).coerceIn(0f, 1f),
            spineDarkenAlpha = turn * .42f,
            cornerDp = (if (sheet) 1.5f else COVER_CORNER_RADIUS_DP) * (1f - expand),
            castShadowAlpha = if (sheet) 0f else 1f - hinge,
            sheenProgress = lerp(-.65f, .85f, hinge),
            sheenAlpha = sin(hinge * PI).toFloat() * if (sheet) .09f else .60f,
            dropShadowAlpha = airborne * if (sheet) .45f else .80f,
            pageEdgeAlpha = board * (1f - hinge) * (1f - expand) * .72f * turn,
            hideOverlay = landed,
        )
    }

    Box(
        modifier = Modifier.fillMaxSize().graphicsLayer { clip = false },
        contentAlignment = Alignment.TopStart,
    ) {
        if (!atRest) {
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
        ) pageContent@{
            // Keep the same reader subtree through the hinge and into full screen.
            val page =
                if (isOpening || sheet) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxSize().paperCurlEffect(readerBackgroundColor, darkPaper, rawProgress, true)
                }
            Box(page) { readerContent(book) }
            if (atRest) return@pageContent
            if (!sheet) {
                StaticGutterShadow(
                    Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = frameKinematics(rawProgress()).castShadowAlpha },
                )
            }
            // Layer 3: Dynamic interior cast shadow from hinged front cover.
            InteriorCastShadowOverlay(alphaProvider = { frameKinematics(rawProgress()).castShadowAlpha })
        }

        if (atRest) return@Box

        // Physical page-block edge thickness along right side of book.
        PageBlockEdgeStrip(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .width(if (sheet) 0.7.dp else 3.5.dp)
                    .graphicsLayer {
                        val f = frameKinematics(rawProgress())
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

        // SIBLING 2B: Hinged Front Cover anchored at hingeX at its true 0.71 aspect ratio (sx == sy while visible).
        Box(
            modifier =
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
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
                        alpha = f.faceAlpha * ((90f - f.rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
                        shape = compensatedCornerShape(cornerPx / sx, cornerPx / sy)
                        clip = f.cornerDp > 0.25f
                    },
        ) {
            // Swap the front and the lining at the edge-on pose.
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
                InsideCoverLining(readerBackgroundColor, sheet)
            }
        }
        CoverBevel(sheet, readerBackgroundColor, camDist) {
            val f = frameKinematics(rawProgress())
            Board(
                f.hingeX,
                f.topY + f.currH * .5f,
                f.currW * f.pullScale,
                f.currH * f.pullScale,
                f.rotY + f.coverAngle,
                enabled = !f.hideOverlay && f.rotY < 1f,
            )
        }
    }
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

/** Striped fore-edge, with a much thinner profile for loose sheets. */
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
private fun InsideCoverLining(
    paper: Color,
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
    Canvas(Modifier.fillMaxSize()) {
        drawRect(paper)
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

private fun Easing.segment(
    t: Float,
    from: Float,
    to: Float,
): Float = transform(((t - from) / (to - from)).coerceIn(0f, 1f))

// An intermediate open spread leaves room on the left for the inside front cover.
// Constrain by both dimensions so the same hinge works in portrait and landscape.
private class SpreadPose(
    private val w: Float,
    private val h: Float,
    aspect: Float,
    sheet: Boolean,
) {
    private val panel = minOf(w * if (sheet) .68f else .47f, h * .72f * aspect)
    private val hinge = if (sheet) (w - panel) * .5f else w * .48f
    private val height = panel / aspect

    fun x(
        from: Float,
        lift: Float,
        expand: Float,
    ) = lerp(lerp(from, hinge, lift), 0f, expand)

    fun y(
        from: Float,
        lift: Float,
        expand: Float,
    ) = lerp(lerp(from, (h - height) * .5f, lift), 0f, expand)

    fun width(
        from: Float,
        lift: Float,
        expand: Float,
    ) = lerp(lerp(from, panel, lift), w, expand)

    fun height(
        from: Float,
        lift: Float,
        expand: Float,
    ) = lerp(lerp(from, height, lift), h, expand)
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
private const val SPINE_CLOSE_PART_START = 0.48f
private const val SPINE_CLOSE_PART_SPAN = 0.52f
private const val SPINE_CLOSE_HANDOFF_T = 0.94f
private const val LIST_TITLE_OPEN_FRACTION = 0.29f
private const val LIST_TITLE_CLOSE_START = 0.74f
private const val SHELF_RECEDE_SCALE = 0.935f
private const val SHELF_MAX_BLUR_DP = 1.5f
private const val DROP_SHADOW_BLUR_DP = 12f
private const val FALLBACK_SCALE_MIN = 0.88f

private val EaseDepth = CubicBezierEasing(0.24f, 0.90f, 0.25f, 1.0f)
private val CloseDepth = CubicBezierEasing(0.38f, 0.10f, 0.32f, 1.0f)
private val EaseLift = CubicBezierEasing(0.24f, 0.90f, 0.25f, 1.0f)
private val EaseToPage = CubicBezierEasing(0.38f, 0.06f, 0.22f, 1.0f)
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
