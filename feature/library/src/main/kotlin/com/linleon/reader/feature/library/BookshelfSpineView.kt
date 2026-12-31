package com.linleon.reader.feature.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.linleon.reader.core.ui.components.LocalFloatingBottomBarClearance
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.LibrarySpineWidth
import com.linleon.reader.model.LibraryViewMode
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Upright physical bookshelf view displaying books by their spines resting on wooden ledges.
 * Books with saved bookmarks render flat-minimal draped swallowtail ribbon(s) flush at the top edge.
 * Supports collision-free neighbor parting on the render thread during 3D open/close transitions.
 */
@Composable
fun BookshelfSpineView(
    books: List<Book>,
    bookProgressMap: Map<String, Double>,
    bookmarkCounts: Map<String, Int>,
    onBookClick: (Book) -> Unit,
    onBookLongPress: (Book) -> Unit,
    modifier: Modifier = Modifier,
    bookCoverStyles: Map<String, BookCoverStyle> = emptyMap(),
    spineWidth: LibrarySpineWidth = LibrarySpineWidth.MEDIUM,
    showRibbons: Boolean = true,
    showFormat: Boolean = true,
    showProgress: Boolean = true,
    transitionHooks: LibraryTransitionHooks = LibraryTransitionHooks(),
    animateReordering: Boolean = false,
    selectionMode: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    contextHiddenBookId: String? = null,
    onBookLongPressWithBounds: ((Book, Rect) -> Unit)? = null,
    onRegisterLaunchAnchor: (BookLaunchAnchor) -> Unit = {},
    topContentPadding: Dp = 0.dp,
) {
    val spacing = LocalReaderSpacing.current
    val isDark = LocalReaderIsDark.current

    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds()) {
        val horizontalPaddingDp = SHELF_HORIZONTAL_PADDING_DP.dp
        val availableWidthDp = (maxWidth - horizontalPaddingDp * 2).value.coerceAtLeast(180f)
        val shelves =
            remember(books, availableWidthDp, spineWidth) {
                packBooksIntoShelves(books, availableWidthDp, spineWidth)
            }

        // Repacked books stay on their destination shelf. A book that wraps enters
        // from that shelf's edge, so no spine travels diagonally across the planks.
        val density = LocalDensity.current
        val positions =
            remember(shelves, density) {
                buildMap {
                    shelves.forEachIndexed { rowIndex, row ->
                        var x = with(density) { horizontalPaddingDp.toPx() }
                        row.forEach { slot ->
                            val width = with(density) { slot.widthDp.dp.toPx() }
                            put(slot.book.id.value, SpinePlacement(rowIndex, x, width))
                            x += width + with(density) { SPINE_GAP_DP.dp.toPx() }
                        }
                    }
                }
            }
        val rowLeft = with(density) { horizontalPaddingDp.toPx() }
        val rowRight = with(density) { (horizontalPaddingDp + availableWidthDp.dp).toPx() }
        val previousPositions = remember { mutableMapOf<String, SpinePlacement>() }
        // Keep the source slots for the duration of this lift. The stage resolves a
        // different destination slot when the reader closes after a recency move.
        val liftPositions =
            remember(transitionHooks.activeBookId) { previousPositions.toMap() }
        val activeTarget = positions[transitionHooks.activeBookId]
        val metrics = transitionHooks.activeSpineTransition?.metrics
        val atDestination =
            activeTarget != null && metrics != null &&
                activeTarget.row == metrics.rowIndex &&
                kotlin.math.abs(activeTarget.x - metrics.targetLeftPx) < 2f
        val clearancePositions = if (atDestination) positions else liftPositions
        val moves =
            remember(positions, rowLeft, rowRight, animateReordering) {
                val result =
                    if (!animateReordering) {
                        emptyMap()
                    } else {
                        positions
                            .mapNotNull { (id, position) ->
                                val move = planSpineMove(previousPositions[id], position, rowLeft, rowRight)
                                if (move == null) null else id to SpineMoveAnimation(move)
                            }.toMap()
                    }
                previousPositions.clear()
                previousPositions.putAll(positions)
                result
            }
        val groupClearance =
            if (!atDestination && metrics != null && animateReordering) {
                planSpineGroupClearance(liftPositions, positions, transitionHooks.activeBookId, metrics)
            } else {
                SpineGroupClearance()
            }
        val groupProgress = moves.values.firstOrNull()?.progress
        LaunchedEffect(moves, animateReordering, transitionHooks.activeBookId) {
            if (animateReordering) {
                // Leave the original slots intact while the cover turns out. The
                // neighboring group parts during this beat, then reflow can settle.
                if (transitionHooks.activeBookId != null && !atDestination &&
                    liftPositions[transitionHooks.activeBookId] != activeTarget &&
                    transitionHooks.activeSpineTransition != null
                ) {
                    snapshotFlow { transitionHooks.shelfPartingProgressProvider() }.first { it >= 0.99f }
                }
                coroutineScope {
                    moves.values.forEach { move ->
                        launch { move.progress.animateTo(1f, tween(420)) }
                    }
                }
            }
        }

        val floatingBarClearance = LocalFloatingBottomBarClearance.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = spacing.md + topContentPadding, bottom = spacing.md + floatingBarClearance),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            itemsIndexed(
                items = shelves,
                key = { idx, _ -> "shelf_$idx" },
            ) { rowIndex, row ->
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { clip = false },
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = horizontalPaddingDp)
                                .height(SHELF_ROW_HEIGHT_DP.dp)
                                .graphicsLayer { clip = false },
                        horizontalArrangement = Arrangement.spacedBy(SPINE_GAP_DP.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        row.forEachIndexed { indexInRow, slot ->
                            key(slot.book.id.value) {
                                BookSpineItem(
                                    book = slot.book,
                                    width = slot.widthDp.dp,
                                    height = slot.heightDp.dp,
                                    progress = if (showProgress) (bookProgressMap[slot.book.id.value] ?: 0.0) else 0.0,
                                    bookmarkCount = bookmarkCounts[slot.book.id.value] ?: 0,
                                    showBookmarkRibbons = showRibbons,
                                    showFormat = showFormat,
                                    isDark = isDark,
                                    coverStyle = bookCoverStyles[slot.book.id.value] ?: BookCoverStyle(),
                                    selectionMode = selectionMode,
                                    selected = slot.book.id.value in selectedIds,
                                    onClick = { onBookClick(slot.book) },
                                    onLongClick = { onBookLongPress(slot.book) },
                                    onLongClickWithBounds = { rect ->
                                        if (onBookLongPressWithBounds != null) {
                                            onBookLongPressWithBounds(slot.book, rect)
                                        } else {
                                            onBookLongPress(slot.book)
                                        }
                                    },
                                    onSpineBoundsChanged = { coords ->
                                        val rect = coords.boundsInRoot()
                                        onRegisterLaunchAnchor(
                                            BookLaunchAnchor(
                                                bookId = slot.book.id.value,
                                                mode = LibraryViewMode.SPINE_SHELF,
                                                boundsInRoot = rect,
                                                slot = WeakReference(coords),
                                                rowIndex = rowIndex,
                                                indexInRow = indexInRow,
                                                spineWidthPx = rect.width,
                                                spineHeightPx = rect.height,
                                                cornerRadiusDp = SPINE_OPEN_CORNER_RADIUS_DP,
                                            ),
                                        )
                                    },
                                    modifier =
                                        Modifier
                                            .graphicsLayer {
                                                if (animateReordering) {
                                                    val move = moves[slot.book.id.value]
                                                    if (move != null) {
                                                        val progress = move.progress.value
                                                        translationX = move.plan.startOffsetX * (1f - progress)
                                                        if (move.plan.fadeIn) alpha = (progress / 0.55f).coerceIn(0f, 1f)
                                                    }
                                                }
                                            }.shelfNeighborParting(
                                                isTargetBook =
                                                    transitionHooks.activeBookId == slot.book.id.value ||
                                                        contextHiddenBookId == slot.book.id.value,
                                                clearancePlacement = clearancePositions[slot.book.id.value],
                                                groupClearance = groupClearance,
                                                groupProgress = { groupProgress?.value ?: 0f },
                                                currentRowIndex = rowIndex,
                                                activeTransition = transitionHooks.activeSpineTransition,
                                                partingProgressProvider = transitionHooks.shelfPartingProgressProvider,
                                                hideTappedProvider = {
                                                    val isOpeningTarget =
                                                        transitionHooks.activeBookId == slot.book.id.value
                                                    (isOpeningTarget && transitionHooks.hideTappedItemProvider()) ||
                                                        contextHiddenBookId == slot.book.id.value
                                                },
                                            ),
                                )
                            }
                        }
                    }
                    ShelfPlank(isDark = isDark)
                }
            }
        }
    }
}

/**
 * Applies render-thread neighbor parting (horizontal slide, outward lean, focus dimming) and
 * hides the tapped spine slot without removing it from layout composition.
 */
private fun Modifier.shelfNeighborParting(
    isTargetBook: Boolean,
    clearancePlacement: SpinePlacement?,
    groupClearance: SpineGroupClearance,
    groupProgress: () -> Float,
    currentRowIndex: Int,
    activeTransition: ActiveSpineTransition?,
    partingProgressProvider: () -> Float,
    hideTappedProvider: () -> Boolean,
): Modifier =
    this.graphicsLayer {
        clip = false
        if (isTargetBook) {
            alpha = if (hideTappedProvider()) 0f else 1f
            return@graphicsLayer
        }
        val metrics = activeTransition?.metrics
        val side = spineClearanceSide(clearancePlacement, currentRowIndex, metrics)
        if (side == 0 || metrics == null) return@graphicsLayer

        val p = partingProgressProvider()
        if (p <= 0.0001f) return@graphicsLayer

        val isLeft = side < 0
        val dist =
            (
                kotlin.math.abs(clearancePlacement!!.x - metrics.targetLeftPx) /
                    metrics.targetWidthPx.coerceAtLeast(1f)
            ).coerceAtLeast(1f)

        transformOrigin = TransformOrigin(0.5f, 1f)
        val compensation = if (isLeft) groupClearance.left else groupClearance.right
        translationX = (
            (if (isLeft) -metrics.shiftLeftPx else metrics.shiftRightPx) +
                compensation * groupProgress()
        ) * p
        rotationZ = ((if (isLeft) -NEIGHBOR_LEAN_MAX_DEG else NEIGHBOR_LEAN_MAX_DEG) / sqrt(dist)) * p
        alpha = 1f - (NEIGHBOR_DIM_DELTA * p)
    }

/** Single-shelf live preview reusing the exact [BookSpineItem] and [ShelfPlank] rendering. */
@Composable
internal fun BookshelfSpinePreviewRow(
    books: List<Book>,
    bookProgressMap: Map<String, Double>,
    bookmarkCounts: Map<String, Int>,
    spineWidth: LibrarySpineWidth,
    showRibbons: Boolean,
    showFormat: Boolean,
    showProgress: Boolean,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalReaderIsDark.current
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableWidthDp = (maxWidth - 16.dp).value.coerceAtLeast(160f)
        val row =
            remember(books, availableWidthDp, spineWidth) {
                packBooksIntoShelves(books, availableWidthDp, spineWidth).firstOrNull().orEmpty()
            }
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .height(PREVIEW_SHELF_ROW_HEIGHT_DP.dp),
                horizontalArrangement = Arrangement.spacedBy(SPINE_GAP_DP.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Bottom,
            ) {
                row.forEach { slot ->
                    val scaledHeight = (slot.heightDp * PREVIEW_HEIGHT_SCALE).dp
                    BookSpineItem(
                        book = slot.book,
                        width = slot.widthDp.dp,
                        height = scaledHeight,
                        progress = if (showProgress) (bookProgressMap[slot.book.id.value] ?: 0.0) else 0.0,
                        bookmarkCount = bookmarkCounts[slot.book.id.value] ?: 0,
                        showBookmarkRibbons = showRibbons,
                        showFormat = showFormat,
                        isDark = isDark,
                        onClick = {},
                        onLongClick = {},
                    )
                }
            }
            ShelfPlank(isDark = isDark)
        }
    }
}

/** Shared offsets keep neighbors together while the recency order catches up. */
data class SpineGroupClearance(
    val left: Float = 0f,
    val right: Float = 0f,
)

internal fun planSpineGroupClearance(
    before: Map<String, SpinePlacement>,
    after: Map<String, SpinePlacement>,
    targetId: String?,
    metrics: ShelfNeighborMetrics,
): SpineGroupClearance {
    var left = 0f
    var right = 0f
    before.forEach { (id, old) ->
        val new = after[id] ?: return@forEach
        if (id == targetId || old.row != metrics.rowIndex || new.row != old.row) return@forEach
        val side = spineClearanceSide(old, old.row, metrics)
        val dx = new.x - old.x
        if (side < 0) left = minOf(left, -dx)
        if (side > 0) right = maxOf(right, -dx)
    }
    return SpineGroupClearance(left, right)
}

/** Returns the side of the turning cover, keeping each neighboring group together. */
internal fun spineClearanceSide(
    placement: SpinePlacement?,
    currentRow: Int,
    metrics: ShelfNeighborMetrics?,
): Int {
    if (placement == null || metrics == null ||
        placement.row != currentRow || currentRow != metrics.rowIndex
    ) {
        return 0
    }
    val targetCenter = metrics.targetLeftPx + metrics.targetWidthPx / 2f
    val center = placement.x + placement.width / 2f
    return when {
        center < targetCenter -> -1
        center > targetCenter -> 1
        else -> 0
    }
}

/** Position in a packed shelf, in pixels relative to the shelf's left edge. */
internal data class SpinePlacement(
    val row: Int,
    val x: Float,
    val width: Float,
)

internal data class SpineMove(
    val startOffsetX: Float,
    val fadeIn: Boolean,
)

/** Wraps enter at the destination row edge without crossing the intervening shelf. */
internal fun planSpineMove(
    previous: SpinePlacement?,
    next: SpinePlacement,
    rowLeft: Float,
    rowRight: Float,
): SpineMove? {
    if (previous == null || previous == next) return null
    return when {
        previous.row == next.row && previous.x == next.x -> null
        previous.row == next.row -> SpineMove(previous.x - next.x, fadeIn = false)
        previous.row < next.row -> SpineMove(rowLeft - next.width - next.x, fadeIn = true)
        else -> SpineMove(rowRight - next.x, fadeIn = true)
    }
}

private class SpineMoveAnimation(
    val plan: SpineMove,
) {
    val progress = Animatable(0f)
}

private data class SpineSlot(
    val book: Book,
    val widthDp: Float,
    val heightDp: Float,
)

private fun packBooksIntoShelves(
    books: List<Book>,
    maxRowWidthDp: Float,
    spineWidth: LibrarySpineWidth = LibrarySpineWidth.MEDIUM,
): List<List<SpineSlot>> {
    val shelves = mutableListOf<List<SpineSlot>>()
    var currentRow = mutableListOf<SpineSlot>()
    var usedWidth = 0f
    val mult = spineWidth.widthMultiplier
    val minW = MIN_SPINE_WIDTH_DP * mult
    val maxW = MAX_SPINE_WIDTH_DP * mult

    for (book in books) {
        val h = abs(book.id.value.hashCode())
        val sizeBoost =
            when {
                book.fileSizeBytes >= 8_000_000L -> 12f
                book.fileSizeBytes >= 2_000_000L -> 8f
                book.fileSizeBytes >= 500_000L -> 4f
                else -> 0f
            }
        val rawWidth = (BASE_SPINE_WIDTH_DP + (h % 5) * 1.5f + sizeBoost) * mult
        val widthDp = rawWidth.coerceIn(minW, maxW)
        val heightDp = MIN_SPINE_HEIGHT_DP + ((h / 7) % 9) * 5f
        val slotWidth = if (currentRow.isEmpty()) widthDp else widthDp + SPINE_GAP_DP

        if (currentRow.isNotEmpty() && usedWidth + slotWidth > maxRowWidthDp) {
            shelves.add(currentRow)
            currentRow = mutableListOf()
            usedWidth = 0f
        }
        currentRow.add(SpineSlot(book = book, widthDp = widthDp, heightDp = heightDp))
        usedWidth += if (currentRow.size == 1) widthDp else widthDp + SPINE_GAP_DP
    }
    if (currentRow.isNotEmpty()) shelves.add(currentRow)
    return shelves
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookSpineItem(
    book: Book,
    width: Dp,
    height: Dp,
    progress: Double,
    bookmarkCount: Int,
    showBookmarkRibbons: Boolean,
    showFormat: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverStyle: BookCoverStyle = BookCoverStyle(),
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onLongClickWithBounds: ((Rect) -> Unit)? = null,
    onSpineBoundsChanged: (LayoutCoordinates) -> Unit = {},
) {
    // Tactile hover lift (-4dp, +7% brightness) and press micro-bounce (-1dp, 0.985f scale).
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()
    val spineCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val liftY by animateDpAsState(
        targetValue =
            when {
                isPressed -> (-2).dp
                isHovered -> (-4).dp
                else -> 0.dp
            },
        animationSpec =
            tween(
                durationMillis = if (isPressed) 120 else 200,
                easing = if (isPressed) FastOutSlowInEasing else SpineMicroBounceEasing,
            ),
        label = "spineLift",
    )
    val pressScale by animateFloatAsState(
        targetValue =
            when {
                isPressed -> 0.985f
                selectionMode && selected -> 0.965f
                else -> 1f
            },
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "spineScale",
    )
    // Upright curved spine body (measured directly for pixel-accurate 3D stage alignment).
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
                .width(width)
                .height(height)
                .onPlaced { coords ->
                    spineCoordsRef[0] = coords
                    onSpineBoundsChanged(coords)
                }.then(modifier)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    translationY = liftY.toPx()
                    scaleX = pressScale
                    scaleY = pressScale
                }.shadow(elevation = 4.dp, shape = spineShape)
                .clip(spineShape)
                .then(
                    if (selectionMode && selected) {
                        Modifier.border(2.dp, MaterialTheme.colorScheme.primary, spineShape)
                    } else {
                        Modifier
                    },
                ).combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = {
                        if (onLongClickWithBounds != null) {
                            val bounds = spineCoordsRef[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
                            onLongClickWithBounds(bounds)
                        } else {
                            onLongClick()
                        }
                    },
                ),
    ) {
        BookSpineFace(
            book = book,
            height = height,
            progress = progress,
            showFormat = showFormat,
            isDark = isDark,
            bookmarkCount = bookmarkCount,
            showBookmarkRibbons = showBookmarkRibbons,
            spineWidth = width,
            coverStyle = coverStyle,
            modifier = Modifier.fillMaxSize(),
        )
        if (isHovered && !isPressed) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.07f)),
            )
        }
        if (selectionMode) {
            LibrarySelectionBadge(
                selected = selected,
                sizeDp = 20.dp,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp),
            )
        }
    }
}

/**
 * Reusable upright book spine surface rendered identically on the wooden shelf and on the
 * sibling-projected 3D open/close stage.
 */
@Composable
fun BookSpineFace(
    book: Book,
    height: Dp,
    progress: Double,
    showFormat: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    bookmarkCount: Int = 0,
    showBookmarkRibbons: Boolean = true,
    spineWidth: Dp = REFERENCE_SPINE_WIDTH_DP.dp,
    coverStyle: BookCoverStyle = BookCoverStyle(),
) {
    val resolvedSpineHex = coverStyle.sanitizedSpineColorHex ?: coverStyle.sanitizedColorHex
    val palette =
        remember(book.id.value, isDark, resolvedSpineHex, coverStyle.sanitizedTextColorHex) {
            spinePaletteFor(book.id.value, isDark, resolvedSpineHex, coverStyle.sanitizedTextColorHex)
        }
    val title = book.effectiveTitle
    val isCjk = remember(title) { title.any { it.code in 0x2E80..0x9FFF || it.code in 0x3040..0x30FF } }

    val spineShape =
        RoundedCornerShape(
            topStart = 5.dp,
            topEnd = 5.dp,
            bottomStart = 1.dp,
            bottomEnd = 1.dp,
        )
    Box(
        modifier = modifier.background(palette.base).border(0.8.dp, Color(0x22FFFFFF), spineShape),
    ) {
        // Cylindrical lighting sheen & edge shadow + inset left specular rim / right depth shadow.
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 0.22f),
                            0.26f to Color.White.copy(alpha = 0.12f),
                            0.50f to Color.Transparent,
                            0.85f to Color.Black.copy(alpha = 0.12f),
                            1f to Color.Black.copy(alpha = 0.38f),
                        ),
                    ),
        )
        Box(
            modifier =
                Modifier
                    .align(Alignment.CenterStart)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.07f)),
        )

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(vertical = 8.dp, horizontal = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top embossed cloth ridge (74% width, 2dp height).
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(0.74f)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x38FFFFFF), Color(0x59000000)),
                            ),
                        ),
            )

            // Spine title (vertical tate-chu-yoko with dynamic auto-fit for CJK, constraint-swapped 90° for Latin).
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 4.dp, start = 1.dp, end = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isCjk) {
                    VerticalSpineTitle(
                        title = title,
                        inkColor = palette.ink,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    RotatedLatinSpineTitle(
                        title = title,
                        inkColor = palette.ink,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Bottom format micro-label + decorative ridge.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (showFormat) {
                    Text(
                        text = book.format.extension.uppercase(),
                        color = palette.ink.copy(alpha = 0.65f),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(0.74f)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0x38FFFFFF), Color(0x59000000)),
                                ),
                            ),
                )
            }
        }

        // Delicate reading progress thread along the bottom spine edge.
        if (progress > 0.01) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(progress.toFloat().coerceIn(0.05f, 1f))
                        .height(2.5.dp)
                        .background(MaterialTheme.colorScheme.primary),
            )
        }

        // Flat-minimal Dusty Clay bookmark ribbon overlay anchored flush at y = 0dp.
        BookSpineBookmarkRibbonOverlay(
            bookmarkCount = bookmarkCount,
            showBookmarkRibbons = showBookmarkRibbons,
            isDarkTheme = isDark,
            spineWidth = spineWidth,
        )
    }
}

data class RibbonPalette(
    val primary: Color,
    val secondary: Color,
    val topEdgeHighlight: Color,
    val shadow: Color,
)

fun dustyClayRibbonPalette(isDarkTheme: Boolean): RibbonPalette =
    if (isDarkTheme) {
        RibbonPalette(
            primary = Color(0xFF9E685E),
            secondary = Color(0xFF7D4F47),
            topEdgeHighlight = Color(0x29FFFFFF),
            shadow = Color(0x6B000000),
        )
    } else {
        RibbonPalette(
            primary = Color(0xFFA4665B),
            secondary = Color(0xFF804D44),
            topEdgeHighlight = Color(0x3DFFFFFF),
            shadow = Color(0x38000000),
        )
    }

/** Resolves the number of bookmark ribbon strands to draw (0, 1, or hard-capped at 2). */
fun visibleRibbonCount(
    bookmarkCount: Int,
    showBookmarkRibbons: Boolean,
): Int =
    when {
        !showBookmarkRibbons || bookmarkCount <= 0 -> 0
        bookmarkCount == 1 -> 1
        else -> 2
    }

/**
 * Flat-minimal draped swallowtail bookmark ribbon overlay anchored flush at y = 0dp (TopEnd)
 * above the spine background and top decorative band.
 */
@Composable
fun BookSpineBookmarkRibbonOverlay(
    bookmarkCount: Int,
    showBookmarkRibbons: Boolean,
    modifier: Modifier = Modifier,
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    spineWidth: Dp = REFERENCE_SPINE_WIDTH_DP.dp,
) {
    val strandCount = visibleRibbonCount(bookmarkCount, showBookmarkRibbons)
    if (strandCount == 0) return

    val palette = dustyClayRibbonPalette(isDarkTheme)
    val scale = (spineWidth.value / REFERENCE_SPINE_WIDTH_DP).coerceIn(0.75f, 1.25f)

    Box(modifier = modifier.fillMaxSize()) {
        if (strandCount >= 2) {
            // Back ribbon (drawn first, slightly shorter and darker)
            FlatSwallowtailRibbon(
                width = (8.5f * scale).dp,
                height = (18f * scale).dp,
                fillColor = palette.secondary,
                topHighlightColor = palette.topEdgeHighlight,
                shadowColor = palette.shadow,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = (13.5f * scale).dp),
            )
            // Front ribbon (drawn on top)
            FlatSwallowtailRibbon(
                width = (9.5f * scale).dp,
                height = (23f * scale).dp,
                fillColor = palette.primary,
                topHighlightColor = palette.topEdgeHighlight,
                shadowColor = palette.shadow,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = (6.5f * scale).dp),
            )
        } else {
            // Single ribbon
            FlatSwallowtailRibbon(
                width = (9.5f * scale).dp,
                height = (23f * scale).dp,
                fillColor = palette.primary,
                topHighlightColor = palette.topEdgeHighlight,
                shadowColor = palette.shadow,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = (7f * scale).dp),
            )
        }
    }
}

@Composable
private fun FlatSwallowtailRibbon(
    width: Dp,
    height: Dp,
    fillColor: Color,
    topHighlightColor: Color,
    shadowColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(width = width, height = height)) {
        val w = size.width
        val h = size.height
        val notchY = h - (w * 0.45f)
        val shadowOffsetY = 1.5.dp.toPx()

        fun buildRibbonPath(offsetY: Float = 0f): Path =
            Path().apply {
                moveTo(0f, offsetY)
                lineTo(w, offsetY)
                lineTo(w, h + offsetY)
                lineTo(w / 2f, notchY + offsetY)
                lineTo(0f, h + offsetY)
                close()
            }

        // Subtle downward separation shadow
        drawPath(path = buildRibbonPath(offsetY = shadowOffsetY), color = shadowColor)

        // Flat minimal ribbon fill
        drawPath(path = buildRibbonPath(), color = fillColor)

        // Seamless 1dp top edge highlight matching the spine's top bevel
        drawRect(
            color = topHighlightColor,
            topLeft = Offset.Zero,
            size = Size(width = w, height = 1.dp.toPx()),
        )
    }
}

// Safe Spine Title Tokenizer (Zero Semantic / Colon Guessing)
sealed interface SpineTitleSegment {
    /** 1–3 ASCII alphanumeric chars rendered horizontally in a single upright slot (tate-chu-yoko). */
    data class CompactLatin(
        val text: String,
    ) : SpineTitleSegment

    /** 4+ ASCII alphanumeric chars rotated 90° clockwise as a sideways run. */
    data class RotatedLatin(
        val text: String,
    ) : SpineTitleSegment

    /** CJK character or punctuation rendered upright in one vertical slot. */
    data class UprightChar(
        val char: String,
    ) : SpineTitleSegment
}

fun tokenizeSpineTitle(title: String): List<SpineTitleSegment> {
    val result = mutableListOf<SpineTitleSegment>()
    val regex = Regex("([A-Za-z0-9]+)")
    var cursor = 0

    for (match in regex.findAll(title)) {
        if (match.range.first > cursor) {
            title.substring(cursor, match.range.first).forEach { ch ->
                result += SpineTitleSegment.UprightChar(ch.toString())
            }
        }
        val token = match.value
        result +=
            if (token.length <= 3) {
                SpineTitleSegment.CompactLatin(token)
            } else {
                SpineTitleSegment.RotatedLatin(token)
            }
        cursor = match.range.last + 1
    }

    if (cursor < title.length) {
        title.substring(cursor).forEach { ch ->
            result += SpineTitleSegment.UprightChar(ch.toString())
        }
    }
    return result
}

internal data class SpineTitleFitPlan(
    val segments: List<SpineTitleSegment>,
    val fontSizeSp: Float,
    val slotSpacingDp: Float,
)

internal fun estimateSegmentSlots(segment: SpineTitleSegment): Float =
    when (segment) {
        is SpineTitleSegment.UprightChar -> 1f
        is SpineTitleSegment.CompactLatin -> 1f
        is SpineTitleSegment.RotatedLatin -> (segment.text.length * 0.58f).coerceAtLeast(1.5f)
    }

internal fun fitSpineTitleSegments(
    rawSegments: List<SpineTitleSegment>,
    availableHeightDp: Float,
): SpineTitleFitPlan {
    val nonBlank =
        rawSegments.filterNot { segment ->
            segment is SpineTitleSegment.UprightChar && segment.char.isBlank()
        }
    if (nonBlank.isEmpty()) {
        return SpineTitleFitPlan(emptyList(), fontSizeSp = 11f, slotSpacingDp = 1.5f)
    }

    val totalSlots = nonBlank.sumOf { estimateSegmentSlots(it).toDouble() }.toFloat()
    var fontSizeSp =
        when {
            totalSlots <= 5f -> 11f
            totalSlots <= 8f -> 10.5f
            totalSlots <= 11f -> 9.5f
            else -> 9.0f
        }
    var spacingDp =
        when {
            totalSlots <= 5f -> 1.5f
            totalSlots <= 8f -> 1.0f
            totalSlots <= 11f -> 0.4f
            else -> 0.2f
        }

    fun estimatedHeight(
        segments: List<SpineTitleSegment>,
        fontSp: Float,
        gapDp: Float,
    ): Float {
        if (segments.isEmpty()) return 0f
        val slots = segments.sumOf { estimateSegmentSlots(it).toDouble() }.toFloat()
        val compactCount = segments.count { it is SpineTitleSegment.CompactLatin }
        return slots * (fontSp * 1.12f) + (segments.size - 1) * gapDp + compactCount * 3f
    }

    while (estimatedHeight(nonBlank, fontSizeSp, spacingDp) > availableHeightDp && fontSizeSp > MIN_SPINE_TITLE_SP) {
        fontSizeSp = (fontSizeSp - 0.5f).coerceAtLeast(MIN_SPINE_TITLE_SP)
        spacingDp = if (fontSizeSp <= 9.0f) 0.2f else spacingDp.coerceAtMost(0.4f)
    }

    if (estimatedHeight(nonBlank, fontSizeSp, spacingDp) <= availableHeightDp) {
        return SpineTitleFitPlan(nonBlank, fontSizeSp = fontSizeSp, slotSpacingDp = spacingDp)
    }

    // Truncate gracefully with a trailing ellipsis when still taller than available height at the floor size.
    val ellipsis = SpineTitleSegment.UprightChar("…")
    val kept = mutableListOf<SpineTitleSegment>()
    for (segment in nonBlank) {
        val candidate = kept + segment + ellipsis
        if (estimatedHeight(candidate, fontSizeSp, spacingDp) <= availableHeightDp) {
            kept += segment
        } else {
            break
        }
    }
    val finalSegments = if (kept.isEmpty()) listOf(ellipsis) else kept + ellipsis
    return SpineTitleFitPlan(finalSegments, fontSizeSp = fontSizeSp, slotSpacingDp = spacingDp)
}

@Composable
private fun VerticalSpineTitle(
    title: String,
    inkColor: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val rawSegments = remember(title) { tokenizeSpineTitle(title) }
    val textShadow =
        remember(inkColor, density) {
            if (inkColor.luminance() > 0.5f) {
                val px = with(density) { 1.dp.toPx() }
                Shadow(
                    color = Color(0x73000000),
                    offset = Offset(0f, px),
                    blurRadius = px,
                )
            } else {
                null
            }
        }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val availableHeightDp = maxHeight.value.coerceAtLeast(24f)
        val fitPlan =
            remember(rawSegments, availableHeightDp) {
                fitSpineTitleSegments(rawSegments, availableHeightDp)
            }
        val activeFontSp = fitPlan.fontSizeSp.sp
        val activeLineHeightSp = (fitPlan.fontSizeSp * 1.12f).sp
        val compactFontSp = (fitPlan.fontSizeSp * 0.80f).sp

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(fitPlan.slotSpacingDp.dp, Alignment.CenterVertically),
        ) {
            fitPlan.segments.forEach { segment ->
                when (segment) {
                    is SpineTitleSegment.UprightChar -> {
                        Text(
                            text = segment.char,
                            color = inkColor,
                            style =
                                TextStyle(
                                    fontSize = activeFontSp,
                                    lineHeight = activeLineHeightSp,
                                    fontWeight = FontWeight.Medium,
                                    shadow = textShadow,
                                ),
                            maxLines = 1,
                        )
                    }
                    is SpineTitleSegment.CompactLatin -> {
                        Text(
                            text = segment.text,
                            color = inkColor,
                            style =
                                TextStyle(
                                    fontSize = compactFontSp,
                                    lineHeight = compactFontSp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.04).em,
                                    shadow = textShadow,
                                ),
                            maxLines = 1,
                            modifier = Modifier.padding(vertical = 1.5.dp),
                        )
                    }
                    is SpineTitleSegment.RotatedLatin -> {
                        Text(
                            text = segment.text,
                            color = inkColor,
                            style =
                                TextStyle(
                                    fontSize = activeFontSp,
                                    lineHeight = activeLineHeightSp,
                                    fontWeight = FontWeight.Medium,
                                    shadow = textShadow,
                                ),
                            maxLines = 1,
                            softWrap = false,
                            modifier =
                                Modifier
                                    .layout { measurable, constraints ->
                                        val placeable =
                                            measurable.measure(
                                                constraints.copy(
                                                    minWidth = 0,
                                                    maxWidth = constraints.maxHeight,
                                                    minHeight = 0,
                                                    maxHeight = constraints.maxWidth,
                                                ),
                                            )
                                        layout(placeable.height, placeable.width) {
                                            placeable.place(
                                                x = (placeable.height - placeable.width) / 2,
                                                y = (placeable.width - placeable.height) / 2,
                                            )
                                        }
                                    }.graphicsLayer { rotationZ = 90f },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Renders a Latin book title rotated 90° clockwise along the full vertical height of the spine.
 * Swaps width/height constraints in a custom [layout] modifier before rotating so Compose measures
 * the text against the spine's full vertical length instead of clamping it to the narrow spine width.
 */
@Composable
private fun RotatedLatinSpineTitle(
    title: String,
    inkColor: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textShadow =
        remember(inkColor, density) {
            if (inkColor.luminance() > 0.5f) {
                val px = with(density) { 1.dp.toPx() }
                Shadow(
                    color = Color(0x73000000),
                    offset = Offset(0f, px),
                    blurRadius = px,
                )
            } else {
                null
            }
        }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val allowTwoLines = maxWidth >= 26.dp
        val fontSizeSp = if (title.length > 28) 10.5.sp else 11.5.sp
        val lineHeightSp = if (title.length > 28) 12.sp else 13.sp

        Text(
            text = title,
            color = inkColor,
            style =
                TextStyle(
                    fontSize = fontSizeSp,
                    lineHeight = lineHeightSp,
                    fontWeight = FontWeight.Medium,
                    shadow = textShadow,
                ),
            maxLines = if (allowTwoLines) 2 else 1,
            softWrap = allowTwoLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .layout { measurable, constraints ->
                        val placeable =
                            measurable.measure(
                                constraints.copy(
                                    minWidth = 0,
                                    maxWidth = constraints.maxHeight,
                                    minHeight = 0,
                                    maxHeight = constraints.maxWidth,
                                ),
                            )
                        layout(placeable.height, placeable.width) {
                            placeable.place(
                                x = (placeable.height - placeable.width) / 2,
                                y = (placeable.width - placeable.height) / 2,
                            )
                        }
                    }.graphicsLayer { rotationZ = 90f },
        )
    }
}

@Composable
private fun ShelfPlank(isDark: Boolean) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isDark) {
            // 1dp warm top highlight + 11dp wooden plank gradient.
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color(0xFFFFE8CE).copy(alpha = 0.14f)),
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(11.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to Color(0xFF4F4236),
                                0.38f to Color(0xFF372D25),
                                1f to Color(0xFF261F1A),
                            ),
                        ),
            )
        } else {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0xFFCBBBA4)),
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(Color(0xFFB39F86)),
            )
        }
        Spacer(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = if (isDark) 0.42f else 0.16f),
                            1f to Color.Transparent,
                        ),
                    ),
        )
    }
}

private data class SpinePalette(
    val base: Color,
    val ink: Color,
    val accent: Color,
)

private fun spinePaletteFor(
    id: String,
    isDark: Boolean,
    customColorHex: String? = null,
    customTextColorHex: String? = null,
): SpinePalette {
    val basePalette =
        if (!customColorHex.isNullOrBlank()) {
            val base =
                com.linleon.reader.core.ui.theme.QuietReaderPalettes
                    .parseHexColor(customColorHex)
            val inkHex = BookCoverColorPresets.contrastInkHex(customColorHex)
            val ink =
                com.linleon.reader.core.ui.theme.QuietReaderPalettes
                    .parseHexColor(inkHex)
            val accent =
                if (ink.luminance() > 0.5f) {
                    Color(0xFFD6C7AE)
                } else {
                    Color(0xFF4A4037)
                }
            SpinePalette(base = base, ink = ink, accent = accent)
        } else {
            val lightSwatches =
                listOf(
                    SpinePalette(Color(0xFF4A5862), Color(0xFFF3EFE6), Color(0xFFD6C7AE)), // Slate blue
                    SpinePalette(Color(0xFF6B4F43), Color(0xFFF5EFE6), Color(0xFFE0C8AE)), // Warm walnut
                    SpinePalette(Color(0xFF4F5D51), Color(0xFFF2F0E8), Color(0xFFD2CBB8)), // Muted sage
                    SpinePalette(Color(0xFF8C7D6B), Color(0xFFFAF6EE), Color(0xFF4A4037)), // Oat linen
                    SpinePalette(Color(0xFF5A4C58), Color(0xFFF4EEF0), Color(0xFFD8C6C8)), // Dusty plum
                    SpinePalette(Color(0xFF3E3B37), Color(0xFFEDE6DA), Color(0xFFB59F7D)), // Deep charcoal
                    SpinePalette(Color(0xFF7D5A47), Color(0xFFF8F1E7), Color(0xFFE6CFB3)), // Clay terracotta
                    SpinePalette(Color(0xFF556664), Color(0xFFF1EFE9), Color(0xFFD1CCC0)), // Mist teal
                )
            val darkSwatches =
                listOf(
                    SpinePalette(Color(0xFF323E46), Color(0xFFE8E2D6), Color(0xFF98A8B3)),
                    SpinePalette(Color(0xFF47352D), Color(0xFFECE4D8), Color(0xFFC2A387)),
                    SpinePalette(Color(0xFF344036), Color(0xFFE6E4DA), Color(0xFF9BAE9D)),
                    SpinePalette(Color(0xFF4D453B), Color(0xFFF0E8DC), Color(0xFFC2B29C)),
                    SpinePalette(Color(0xFF3D333C), Color(0xFFEBE3E5), Color(0xFFB69EA8)),
                    SpinePalette(Color(0xFF2B2825), Color(0xFFE2DACD), Color(0xFFAD9674)),
                    SpinePalette(Color(0xFF523B2F), Color(0xFFF0E6D8), Color(0xFFCBA98C)),
                    SpinePalette(Color(0xFF31403F), Color(0xFFE5E3DC), Color(0xFF94ADA9)),
                )
            val list = if (isDark) darkSwatches else lightSwatches
            list[abs(id.hashCode()) % list.size]
        }
    if (!customTextColorHex.isNullOrBlank()) {
        val customInk =
            com.linleon.reader.core.ui.theme.QuietReaderPalettes
                .parseHexColor(customTextColorHex)
        return basePalette.copy(ink = customInk, accent = customInk.copy(alpha = 0.72f))
    }
    return basePalette
}

private const val BASE_SPINE_WIDTH_DP = 38f
private const val MIN_SPINE_WIDTH_DP = 36f
private const val MAX_SPINE_WIDTH_DP = 56f
private const val REFERENCE_SPINE_WIDTH_DP = 48f
private const val MIN_SPINE_HEIGHT_DP = 156f
private const val MIN_SPINE_TITLE_SP = 8.5f
private const val SHELF_ROW_HEIGHT_DP = 220
private const val PREVIEW_SHELF_ROW_HEIGHT_DP = 178
private const val PREVIEW_HEIGHT_SCALE = 0.80f
private const val SHELF_HORIZONTAL_PADDING_DP = 14
private const val SPINE_GAP_DP = 4f
private const val SPINE_OPEN_CORNER_RADIUS_DP = 10f
private const val NEIGHBOR_LEAN_MAX_DEG = 2.4f
private const val NEIGHBOR_DIM_DELTA = 0.28f
private val SpineMicroBounceEasing = CubicBezierEasing(0.20f, 0.85f, 0.25f, 1.0f)
