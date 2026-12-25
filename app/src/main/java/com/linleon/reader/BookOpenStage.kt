package com.linleon.reader

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.linleon.reader.feature.library.ActiveSpineTransition
import com.linleon.reader.feature.library.BookCoverThumbnail
import com.linleon.reader.feature.library.BookLaunchAnchor
import com.linleon.reader.feature.library.BookSpineFace
import com.linleon.reader.feature.library.LibraryTransitionHooks
import com.linleon.reader.feature.library.ShelfNeighborMetrics
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.LibraryViewMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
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

/** Tracks each visible book's latest [BookLaunchAnchor] in root coordinates (`boundsInRoot`). */
@Stable
class BookCoverBoundsRegistry {
    private val anchorsByBookId = mutableMapOf<String, BookLaunchAnchor>()

    fun register(anchor: BookLaunchAnchor) {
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
    val rawProgress = Animatable(0f)

    val isTransitioning: Boolean
        get() = phase == BookStagePhase.OPENING || phase == BookStagePhase.CLOSING

    val isBookMounted: Boolean
        get() = activeBook != null && phase != BookStagePhase.CLOSED

    /** Normalized 0..1 shelf recede factor for scaling/dimming/blurring the bookshelf backdrop. */
    val shelfRecedeProgress: Float
        get() =
            when (phase) {
                BookStagePhase.CLOSED -> 0f
                BookStagePhase.OPEN -> 1f
                BookStagePhase.OPENING -> {
                    val raw = rawProgress.value.coerceIn(0f, 1f)
                    if (activeOrigin?.mode == LibraryViewMode.SPINE_SHELF && !useFallbackAnimation) {
                        val expandU = ((raw - SPINE_OPEN_EXPAND_START) / SPINE_OPEN_EXPAND_SPAN).coerceIn(0f, 1f)
                        ShelfRecedeEasing.transform(expandU)
                    } else {
                        ShelfRecedeEasing.transform(raw)
                    }
                }
                BookStagePhase.CLOSING -> {
                    val closeRaw = (1f - rawProgress.value).coerceIn(0f, 1f)
                    if (activeOrigin?.mode == LibraryViewMode.SPINE_SHELF && !useFallbackAnimation) {
                        val shrinkU = ((closeRaw - SPINE_CLOSE_SHRINK_START) / SPINE_CLOSE_SHRINK_SPAN).coerceIn(0f, 1f)
                        1f - ShelfRecedeEasing.transform(shrinkU)
                    } else {
                        1f - ShelfRecedeEasing.transform(closeRaw)
                    }
                }
            }

    /**
     * Render-thread animation hooks passed into LibraryScreen. All animation values are read
     * strictly inside `graphicsLayer` lambdas so the shelf LazyColumn/LazyVerticalGrid incurs
     * zero recompositions during 60/120Hz motion.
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
        reduceMotion: Boolean,
        scope: CoroutineScope,
    ) {
        if (isTransitioning) return
        if (phase == BookStagePhase.OPEN && activeBook?.id == book.id) return
        activeBook = book
        activeOrigin = origin
        useFallbackAnimation = reduceMotion || origin == null
        phase = BookStagePhase.OPENING
        scope.launch {
            rawProgress.snapTo(0f)
            val durationMs =
                when {
                    reduceMotion -> REDUCE_MOTION_FADE_MS
                    origin == null -> FALLBACK_OPEN_MS
                    origin.mode == LibraryViewMode.SPINE_SHELF -> SPINE_OPEN_DURATION_MS
                    else -> BOOK_OPEN_DURATION_MS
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
        reduceMotion: Boolean,
        scope: CoroutineScope,
    ) {
        if (isTransitioning || phase != BookStagePhase.OPEN) return
        activeOrigin = latestOrigin
        useFallbackAnimation = reduceMotion || latestOrigin == null
        phase = BookStagePhase.CLOSING
        scope.launch {
            rawProgress.snapTo(1f)
            val durationMs =
                when {
                    reduceMotion -> REDUCE_MOTION_FADE_MS
                    latestOrigin == null -> FALLBACK_CLOSE_MS
                    latestOrigin.mode == LibraryViewMode.SPINE_SHELF -> SPINE_CLOSE_DURATION_MS
                    else -> BOOK_CLOSE_DURATION_MS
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
 * Applies the bookshelf recede effect (scale 1.0 -> 0.935, API 31+ blur 0 -> 4dp + alpha 1.0 -> 0.35,
 * and API < 31 scrim-only fallback without RenderEffect blur).
 */
@Composable
fun Modifier.bookshelfRecedeEffect(recedeProgress: Float): Modifier {
    val p = recedeProgress.coerceIn(0f, 1f)
    if (p <= 0.001f) return this
    val scale = lerp(1f, SHELF_RECEDE_SCALE, p)
    val base =
        this.graphicsLayer {
            scaleX = scale
            scaleY = scale
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alpha = lerp(1f, SHELF_RECEDE_ALPHA_API31, p)
            }
        }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        base.blur((SHELF_MAX_BLUR_DP * p).dp)
    } else {
        base
    }
}

/**
 * Unified shared overlay stage that animates a book opening in 3D directly from its shelf spine,
 * Grid card cover, or Compact List thumbnail to full screen (and reverses cleanly on close).
 */
@Composable
fun BookOpenStage(
    controller: BookStageController,
    readerBackgroundColor: Color,
    readerIsDark: Boolean,
    appIsDark: Boolean,
    spineShowFormat: Boolean,
    spineShowProgress: Boolean,
    bookProgress: Double,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    readerContent: @Composable (Book) -> Unit,
) {
    val book = controller.activeBook ?: return
    if (controller.phase == BookStagePhase.CLOSED) return

    val density = LocalDensity.current
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val stageWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val stageHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val stageWidthDp = maxWidth
        val stageHeightDp = maxHeight
        val phase = controller.phase

        // API < 31 scrim fallback (API 31+ also gets a gentle dim scrim behind the lifting book).
        val scrimAlpha =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                controller.shelfRecedeProgress * 0.25f
            } else {
                controller.shelfRecedeProgress * SHELF_SCRIM_ALPHA_LEGACY
            }
        if (scrimAlpha > 0.005f) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = scrimAlpha)),
            )
        }

        if (phase == BookStagePhase.OPEN) {
            // Fully open: render live Reader natively at 1:1 with zero scaling or clipping overhead.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(readerBackgroundColor),
            ) {
                readerContent(book)
            }
            return@BoxWithConstraints
        }

        if (controller.useFallbackAnimation || reduceMotion) {
            val raw = controller.rawProgress.value.coerceIn(0f, 1f)
            val eased =
                if (phase == BookStagePhase.OPENING) {
                    OpenBoundsEasing.transform(raw)
                } else {
                    1f - CloseBoundsEasing.transform(1f - raw)
                }
            val scale = if (reduceMotion) 1f else lerp(FALLBACK_SCALE_MIN, 1f, eased)
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = eased
                            scaleX = scale
                            scaleY = scale
                        }.background(readerBackgroundColor),
            ) {
                readerContent(book)
            }
            return@BoxWithConstraints
        }

        val origin = controller.activeOrigin ?: return@BoxWithConstraints
        val isOpening = phase == BookStagePhase.OPENING

        if (origin.mode == LibraryViewMode.SPINE_SHELF && origin.spineWidthPx > 0f && origin.spineHeightPx > 0f) {
            SpineBook3DOverlay(
                book = book,
                origin = origin,
                isOpening = isOpening,
                rawProgress = {
                    val v = controller.rawProgress.value.coerceIn(0f, 1f)
                    if (isOpening) v else 1f - v
                },
                stageWidthPx = stageWidthPx,
                stageHeightPx = stageHeightPx,
                readerBackgroundColor = readerBackgroundColor,
                readerIsDark = readerIsDark,
                appIsDark = appIsDark,
                spineShowFormat = spineShowFormat,
                spineShowProgress = spineShowProgress,
                bookProgress = bookProgress,
                readerContent = readerContent,
            )
            return@BoxWithConstraints
        }

        // Grid Mode & Compact List Mode 3D cover-hinge transition.
        val raw = controller.rawProgress.value.coerceIn(0f, 1f)
        val startRect = origin.localBounds
        val boundsT: Float
        val coverRotationY: Float
        val sheenProgress: Float
        val sheenAlpha: Float
        val spineShadowAlpha: Float
        val dropShadowAlpha: Float
        val pageEdgeAlpha: Float

        if (isOpening) {
            val u = raw
            boundsT = OpenBoundsEasing.transform(u)
            val hingeU = (u / OPEN_HINGE_FRACTION).coerceIn(0f, 1f)
            coverRotationY = COVER_OPEN_ANGLE_DEG * OpenHingeEasing.transform(hingeU)
            val sheenU = (u / SHEEN_DURATION_FRACTION).coerceIn(0f, 1f)
            sheenProgress = lerp(-0.65f, 0.85f, sheenU)
            sheenAlpha = (sin(sheenU * PI).toFloat() * SHEEN_MAX_ALPHA_OPEN).coerceIn(0f, 1f)
            spineShadowAlpha = (1f - (u / SPINE_SHADOW_FRACTION).coerceIn(0f, 1f)) * SPINE_SHADOW_MAX_ALPHA
            dropShadowAlpha = (1f - (u / DROP_SHADOW_FRACTION).coerceIn(0f, 1f)) * DROP_SHADOW_MAX_ALPHA
            pageEdgeAlpha = (1f - (u / PAGE_EDGE_FRACTION).coerceIn(0f, 1f)) * PAGE_EDGE_MAX_ALPHA
        } else {
            val v = (1f - raw).coerceIn(0f, 1f)
            boundsT = 1f - CloseBoundsEasing.transform(v)
            val hingeV = (v / CLOSE_HINGE_FRACTION).coerceIn(0f, 1f)
            coverRotationY = COVER_OPEN_ANGLE_DEG * (1f - CloseHingeEasing.transform(hingeV))
            val sheenV = (v / SHEEN_DURATION_FRACTION).coerceIn(0f, 1f)
            sheenProgress = lerp(0.85f, -0.65f, sheenV)
            sheenAlpha = (sin(sheenV * PI).toFloat() * SHEEN_MAX_ALPHA_CLOSE).coerceIn(0f, 1f)
            spineShadowAlpha = ((v / SPINE_SHADOW_FRACTION).coerceIn(0f, 1f)) * SPINE_SHADOW_MAX_ALPHA
            dropShadowAlpha = ((v / DROP_SHADOW_FRACTION).coerceIn(0f, 1f)) * DROP_SHADOW_MAX_ALPHA
            pageEdgeAlpha = ((v / PAGE_EDGE_FRACTION).coerceIn(0f, 1f)) * PAGE_EDGE_MAX_ALPHA
        }

        val currentLeftPx = lerp(startRect.left, 0f, boundsT)
        val currentTopPx = lerp(startRect.top, 0f, boundsT)
        val currentWidthPx = lerp(startRect.width, stageWidthPx, boundsT).coerceAtLeast(1f)
        val currentHeightPx = lerp(startRect.height, stageHeightPx, boundsT).coerceAtLeast(1f)
        val currentWidthDp = with(density) { currentWidthPx.toDp() }
        val currentHeightDp = with(density) { currentHeightPx.toDp() }
        val startCornerDp = origin.cornerRadiusDp.coerceIn(2f, 16f)
        val cornerRadiusDp = lerp(startCornerDp, 0f, boundsT).dp
        val pageShape = RoundedCornerShape(cornerRadiusDp)

        val innerLiningColor =
            remember(book.format, readerIsDark) {
                if (book.format == BookFormat.PDF || !readerIsDark) {
                    Color(0xFFF6F6F4)
                } else {
                    Color(0xFF27231E)
                }
            }

        // Outer 3D perspective wrapper: clip = false so the hinged front cover can swing freely past the left spine.
        Box(
            modifier =
                Modifier
                    .offset { IntOffset(currentLeftPx.roundToInt(), currentTopPx.roundToInt()) }
                    .width(currentWidthDp)
                    .height(currentHeightDp)
                    .graphicsLayer { clip = false },
        ) {
            if (dropShadowAlpha > 0.01f) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = dropShadowAlpha }
                            .shadow(elevation = 22.dp, shape = pageShape, clip = false),
                )
            }

            // Inner page container: live Reader composed at full viewport size and scaled cleanly via graphicsLayer.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(pageShape)
                        .background(readerBackgroundColor),
            ) {
                Box(
                    modifier =
                        Modifier
                            .requiredSize(width = stageWidthDp, height = stageHeightDp)
                            .graphicsLayer {
                                scaleX = currentWidthPx / stageWidthPx
                                scaleY = currentHeightPx / stageHeightPx
                                transformOrigin = TransformOrigin(0f, 0f)
                            },
                ) {
                    readerContent(book)
                }

                if (spineShadowAlpha > 0.01f) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(0.22f)
                                .align(Alignment.CenterStart)
                                .background(
                                    Brush.horizontalGradient(
                                        colors =
                                            listOf(
                                                Color.Black.copy(alpha = 0.34f * spineShadowAlpha),
                                                Color.Black.copy(alpha = 0.12f * spineShadowAlpha),
                                                Color.Transparent,
                                            ),
                                    ),
                                ),
                    )
                }

                if (pageEdgeAlpha > 0.01f) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxHeight()
                                .width(4.dp)
                                .align(Alignment.CenterEnd)
                                .background(
                                    Brush.horizontalGradient(
                                        colors =
                                            listOf(
                                                Color.Black.copy(alpha = 0.14f * pageEdgeAlpha),
                                                Color.White.copy(alpha = 0.25f * pageEdgeAlpha),
                                                Color.Black.copy(alpha = 0.22f * pageEdgeAlpha),
                                            ),
                                    ),
                                ),
                    )
                }
            }

            // Hinged 3D front cover swinging around the left spine (TransformOrigin(0f, 0.5f)).
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            clip = false
                            cameraDistance = BOOK_STAGE_CAMERA_DISTANCE_MULT * density.density
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            rotationY = coverRotationY
                        },
            ) {
                if (coverRotationY >= -90f) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .clip(pageShape),
                    ) {
                        BookCoverThumbnail(
                            book = book,
                            compact = false,
                            cornerRadius = cornerRadiusDp,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (sheenAlpha > 0.01f) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            translationX = size.width * sheenProgress
                                            alpha = sheenAlpha
                                        }.background(
                                            Brush.linearGradient(
                                                colors =
                                                    listOf(
                                                        Color.Transparent,
                                                        Color.White.copy(alpha = 0.28f),
                                                        Color.White.copy(alpha = 0.08f),
                                                        Color.Transparent,
                                                    ),
                                            ),
                                        ),
                            )
                        }
                    }
                } else {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { scaleX = -1f }
                                .clip(pageShape)
                                .background(innerLiningColor)
                                .background(
                                    Brush.horizontalGradient(
                                        colors =
                                            listOf(
                                                Color.Transparent,
                                                Color.Transparent,
                                                Color.Black.copy(alpha = if (readerIsDark) 0.34f else 0.14f),
                                            ),
                                    ),
                                ),
                    )
                }
            }
        }
    }
}

/**
 * Sibling-projected 3D Spine + Inner Page + Hinged Front Cover rig for Bookshelf (Spine Shelf) Mode.
 * Replaces CSS `transform-style: preserve-3d` by anchoring all three siblings to the exact same
 * animated hinge coordinate `(hingeX, topY)` with `cameraDistance = 16f * density`.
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
    readerIsDark: Boolean,
    appIsDark: Boolean,
    spineShowFormat: Boolean,
    spineShowProgress: Boolean,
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
            val pullScale = 1f + pullSin * 0.08f * (1f - pExpand)
            val shadowDp = (pullSin * 20f * (1f - pExpand)).coerceIn(0f, 20f)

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

            SpineFrame(
                hingeX = hingeX,
                topY = topY,
                currW = currW,
                currH = currH,
                rotY = rotY,
                coverAngle = coverAngle,
                pullScale = pullScale,
                spineAlpha = spineAlpha,
                cornerDp = cornerDp,
                shadowElevationDp = shadowDp,
                castShadowAlpha = castShadowAlpha,
                sheenProgress = sheenX,
                sheenAlpha = sheenAlpha,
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
            val shadowDp = (pullSin * 18f * (1f - pTurnIn * 0.6f)).coerceIn(0f, 20f)

            val hingeX = lerp(0f, lerp(pocketLeft, spineRightEdge, pTurnIn), pShrink)
            val topY = lerp(0f, spineTop, pShrink) + liftY
            val currW = lerp(stageWidthPx, initCoverW, pShrink).coerceAtLeast(1f)
            val currH = lerp(stageHeightPx, spineH, pShrink).coerceAtLeast(1f)
            val coverAngle = lerp(COVER_OPEN_ANGLE_DEG, 0f, pHingeClose)
            // Hand off cleanly to the real shelf spine at t = 0.94 so there is zero double-draw.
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

            SpineFrame(
                hingeX = hingeX,
                topY = topY,
                currW = currW,
                currH = currH,
                rotY = rotY,
                coverAngle = coverAngle,
                pullScale = pullScale,
                spineAlpha = spineAlpha,
                cornerDp = cornerDp,
                shadowElevationDp = shadowDp,
                castShadowAlpha = castShadowAlpha,
                sheenProgress = sheenX,
                sheenAlpha = sheenAlpha,
            )
        }
    }

    val showBackface by remember(isOpening, origin) {
        derivedStateOf {
            val f = frameKinematics(rawProgress())
            (f.rotY + f.coverAngle) < -90f
        }
    }

    val innerLiningColor =
        remember(book.format, readerIsDark) {
            if (book.format == BookFormat.PDF || !readerIsDark) {
                Color(0xFFF6F6F4)
            } else {
                Color(0xFF27231E)
            }
        }

    Box(modifier = Modifier.fillMaxSize().graphicsLayer { clip = false }) {
        // SIBLING 1: 3D Spine Face anchored at its right edge (hingeX).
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
                        cameraDistance = camDist
                        transformOrigin = TransformOrigin(1f, 0.5f)
                        translationX = f.hingeX - spineW
                        translationY = (f.topY + f.currH * 0.5f) - spineH * 0.5f
                        scaleX = f.pullScale
                        scaleY = (f.currH / spineH) * f.pullScale
                        rotationY = f.rotY - 90f
                        alpha = f.spineAlpha
                        shadowElevation = f.shadowElevationDp * densityScale
                        shape = spineShape
                        clip = true
                    },
        ) {
            BookSpineFace(
                book = book,
                height = spineHDp,
                progress = if (spineShowProgress) bookProgress else 0.0,
                showFormat = spineShowFormat,
                isDark = appIsDark,
                modifier = Modifier.fillMaxSize(),
            )
            // Dynamic darkening overlay as the spine turns away from overhead light.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val f = frameKinematics(rawProgress())
                            alpha = ((1f - f.rotY / 90f).coerceIn(0f, 1f)) * 0.42f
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
                        val sx = (f.currW / stageWidthPx) * f.pullScale
                        val sy = (f.currH / stageHeightPx) * f.pullScale
                        cameraDistance = camDist
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = f.hingeX
                        translationY = (f.topY + f.currH * 0.5f) - stageHeightPx * 0.5f
                        scaleX = sx
                        scaleY = sy
                        rotationY = f.rotY
                        alpha = ((90f - f.rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
                        shadowElevation = f.shadowElevationDp * densityScale
                        val compensatedRadius = (f.cornerDp / sx.coerceAtLeast(0.25f)).dp
                        shape = RoundedCornerShape(compensatedRadius)
                        clip = f.cornerDp > 0.25f
                    }.background(readerBackgroundColor),
        ) {
            readerContent(book)
            // Inner page cast shadow from the hinged cover near the spine.
            Box(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(0.22f)
                        .align(Alignment.CenterStart)
                        .graphicsLayer {
                            val f = frameKinematics(rawProgress())
                            alpha = f.castShadowAlpha
                        }.background(
                            Brush.horizontalGradient(
                                colors =
                                    listOf(
                                        Color.Black.copy(alpha = 0.34f),
                                        Color.Black.copy(alpha = 0.12f),
                                        Color.Transparent,
                                    ),
                            ),
                        ),
            )
        }

        // SIBLING 2B: Hinged Front Cover anchored at left edge (hingeX) with manual backface swap at -90 deg.
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val f = frameKinematics(rawProgress())
                        val sx = (f.currW / stageWidthPx) * f.pullScale
                        val sy = (f.currH / stageHeightPx) * f.pullScale
                        cameraDistance = camDist
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = f.hingeX
                        translationY = (f.topY + f.currH * 0.5f) - stageHeightPx * 0.5f
                        scaleX = sx
                        scaleY = sy
                        rotationY = f.rotY + f.coverAngle
                        alpha = ((90f - f.rotY) / EDGE_FADE_DEGREES).coerceIn(0f, 1f)
                        val compensatedRadius = (f.cornerDp / sx.coerceAtLeast(0.25f)).dp
                        shape = RoundedCornerShape(compensatedRadius)
                        clip = f.cornerDp > 0.25f
                    },
        ) {
            if (!showBackface) {
                BookCoverThumbnail(
                    book = book,
                    compact = false,
                    cornerRadius = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val f = frameKinematics(rawProgress())
                                translationX = size.width * f.sheenProgress
                                alpha = f.sheenAlpha
                            }.background(
                                Brush.linearGradient(
                                    colors =
                                        listOf(
                                            Color.Transparent,
                                            Color.White.copy(alpha = 0.28f),
                                            Color.White.copy(alpha = 0.08f),
                                            Color.Transparent,
                                        ),
                                ),
                            ),
                )
            } else {
                // Counter-mirrored inner cover lining when cover swings past -90 deg.
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { scaleX = -1f }
                            .background(innerLiningColor)
                            .background(
                                Brush.horizontalGradient(
                                    colors =
                                        listOf(
                                            Color.Transparent,
                                            Color.Transparent,
                                            Color.Black.copy(alpha = if (readerIsDark) 0.34f else 0.14f),
                                        ),
                                ),
                            ),
                )
            }
        }
    }
}

private data class SpineFrame(
    val hingeX: Float,
    val topY: Float,
    val currW: Float,
    val currH: Float,
    val rotY: Float,
    val coverAngle: Float,
    val pullScale: Float,
    val spineAlpha: Float,
    val cornerDp: Float,
    val shadowElevationDp: Float,
    val castShadowAlpha: Float,
    val sheenProgress: Float,
    val sheenAlpha: Float,
)

private const val MIN_VALID_COVER_PX = 8f
private const val BOOK_OPEN_DURATION_MS = 760
private const val BOOK_CLOSE_DURATION_MS = 700
private const val SPINE_OPEN_DURATION_MS = 1049 // (760 * 1.38f).roundToInt()
private const val SPINE_CLOSE_DURATION_MS = 958 // (760 * 1.26f).roundToInt()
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
private const val LIST_TITLE_OPEN_FRACTION = 0.29f // 220ms / 760ms
private const val LIST_TITLE_CLOSE_START = 0.74f // final 180ms / 700ms
private const val OPEN_HINGE_FRACTION = 0.96f
private const val CLOSE_HINGE_FRACTION = 0.90f
private const val SHEEN_DURATION_FRACTION = 0.72f
private const val SHEEN_MAX_ALPHA_OPEN = 0.85f
private const val SHEEN_MAX_ALPHA_CLOSE = 0.55f
private const val SPINE_SHADOW_FRACTION = 0.85f
private const val SPINE_SHADOW_MAX_ALPHA = 0.95f
private const val DROP_SHADOW_FRACTION = 0.70f
private const val DROP_SHADOW_MAX_ALPHA = 0.85f
private const val PAGE_EDGE_FRACTION = 0.45f
private const val PAGE_EDGE_MAX_ALPHA = 0.90f
private const val SHELF_RECEDE_SCALE = 0.935f
private const val SHELF_RECEDE_ALPHA_API31 = 0.35f
private const val SHELF_MAX_BLUR_DP = 4f
private const val SHELF_SCRIM_ALPHA_LEGACY = 0.65f
private const val FALLBACK_SCALE_MIN = 0.85f

private val OpenBoundsEasing = CubicBezierEasing(0.24f, 0.90f, 0.25f, 1.0f)
private val OpenHingeEasing = CubicBezierEasing(0.32f, 0.08f, 0.22f, 1.0f)
private val CloseBoundsEasing = CubicBezierEasing(0.28f, 0.84f, 0.30f, 1.0f)
private val CloseHingeEasing = CubicBezierEasing(0.22f, 0.72f, 0.25f, 1.0f)
private val ShelfRecedeEasing = CubicBezierEasing(0.25f, 0.90f, 0.25f, 1.0f)

private val EasePartOpen = CubicBezierEasing(0.22f, 0.90f, 0.25f, 1.0f)
private val EaseTurnOpen = CubicBezierEasing(0.24f, 0.85f, 0.28f, 1.0f)
private val EaseExpandOpen = CubicBezierEasing(0.26f, 0.88f, 0.25f, 1.0f)
private val EaseHingeOpen = CubicBezierEasing(0.32f, 0.08f, 0.22f, 1.0f)

private val EaseHingeClose = CubicBezierEasing(0.24f, 0.78f, 0.26f, 1.0f)
private val EaseShrinkClose = CubicBezierEasing(0.26f, 0.84f, 0.28f, 1.0f)
private val EaseTurnClose = CubicBezierEasing(0.30f, 0.08f, 0.22f, 1.0f)
private val EasePartClose = CubicBezierEasing(0.34f, 0.04f, 0.22f, 1.0f)
