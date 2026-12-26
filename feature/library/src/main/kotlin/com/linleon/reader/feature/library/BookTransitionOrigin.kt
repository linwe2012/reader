package com.linleon.reader.feature.library

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import com.linleon.reader.model.LibraryViewMode
import java.lang.ref.WeakReference

/** Precomputed horizontal clearance metrics for parting sibling spines in a bookshelf row. */
data class ShelfNeighborMetrics(
    val rowIndex: Int,
    val tappedIndexInRow: Int,
    val shiftLeftPx: Float,
    val shiftRightPx: Float,
    val overflowRightPx: Float,
    val targetLeftPx: Float = 0f,
    val targetWidthPx: Float = 0f,
)

/** Live layout anchor registered by every visible book item across Grid, Compact List, and Spine Shelf modes. */
data class BookLaunchAnchor(
    val bookId: String,
    val mode: LibraryViewMode,
    val boundsInRoot: Rect,
    val rowIndex: Int = -1,
    val indexInRow: Int = -1,
    val spineWidthPx: Float = 0f,
    val spineHeightPx: Float = 0f,
    val cornerRadiusDp: Float = 10f,
    val compact: Boolean = false,
    val progressOnCover: Boolean = false,
    val slot: WeakReference<LayoutCoordinates>? = null,
)

/** Active spine-shelf transition state consumed by sibling spines inside `graphicsLayer` with zero recompositions. */
data class ActiveSpineTransition(
    val bookId: String,
    val metrics: ShelfNeighborMetrics,
)

/** Shared read-only render-thread animation hooks passed from the root 3D stage down into LibraryScreen. */
data class LibraryTransitionHooks(
    val activeBookId: String? = null,
    val activeMode: LibraryViewMode? = null,
    val activeSpineTransition: ActiveSpineTransition? = null,
    val hideTappedItemProvider: () -> Boolean = { false },
    val shelfPartingProgressProvider: () -> Float = { 0f },
    /** Returns 0f when the tapped Compact List row's title is fully visible, 1f when slid out (+12dp, alpha 0). */
    val listTitleExitProgressProvider: () -> Float = { 0f },
)
