package com.linleon.reader.feature.reader.text

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.indexForKey
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.scrollByOffset
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBookWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// LazyColumn only searches nearby keys when data moves. Keep the actual list index
// stationary too, even when the window drops or prepends thousands of rows.
internal class ContinuousWindowOrigin {
    private var previous: List<TextBlock> = emptyList()
    private var previousStart = 0

    fun startFor(
        blocks: List<TextBlock>,
        window: TextBookWindow?,
    ): Int {
        if (window == null || blocks.isEmpty()) return 0
        if (previous.isNotEmpty()) {
            // Chunk boundaries are on whole lines. Count rows, not lines, because
            // empty lines are omitted and long paragraphs have multiple slices.
            val sharedLine = maxOf(previous.first().lineIndex, blocks.first().lineIndex)
            val old = previous.indexOfFirst { it.lineIndex == sharedLine }
            val new = blocks.indexOfFirst { it.lineIndex == sharedLine }
            if (old >= 0 && new >= 0) return (previousStart + old - new).coerceAtLeast(0)
        }
        // Each line adds at most one row plus extra slices. The indexer splits
        // after at least 600 characters, so reserve only those additional slots.
        if (!window.hasMoreBefore) return 0
        return (window.startLineIndex + window.startByteOffset / 600L).coerceAtMost(Int.MAX_VALUE / 2L).toInt()
    }

    fun commit(
        blocks: List<TextBlock>,
        start: Int,
    ) {
        previous = blocks
        previousStart = start
    }
}

@Composable
internal fun rememberContinuousStart(
    controller: TextReaderNavigatorController,
    blocks: List<TextBlock>,
    window: TextBookWindow?,
    minRowPx: Int,
): Int {
    val origin = remember(controller) { ContinuousWindowOrigin() }
    // When real rows may not fill the screen, LazyColumn can backfill from the
    // prefix and push the first paragraph down. Leave short windows unpadded.
    val sparse = blocks.size.toLong() * minRowPx < LocalWindowInfo.current.containerSize.height
    val start = remember(origin, blocks, window, sparse) { if (sparse) 0 else origin.startFor(blocks, window) }
    SideEffect { origin.commit(blocks, start) }
    return start
}

internal fun LazyListScope.reserveContinuousPrefix(start: Int) {
    if (start > 0) items(start) { Spacer(Modifier.fillParentMaxHeight()) }
}

internal class ContinuousStartBoundary(
    private val state: LazyListState,
    private val start: Int,
    private val minRowPx: Int,
) : NestedScrollConnection {
    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (start == 0 || available.y <= 0f) return Offset.Zero
        return Offset(0f, (available.y - backwardDistance()).coerceAtLeast(0f))
    }

    private fun backwardDistance(): Int {
        val rowsBefore = state.firstVisibleItemIndex - start
        val info = state.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull { it.index == start }
        return when {
            first != null -> (-first.offset).coerceAtLeast(0)
            rowsBefore < 0 -> 0
            // A single fast delta can cross several unmeasured rows. Only
            // allow a distance we know exists until the first row is laid out.
            else -> state.firstVisibleItemScrollOffset + rowsBefore * minRowPx
        }
    }

    // Accessibility scroll actions bypass nested pre-scroll. Respect the same
    // boundary, rechecking after each newly measured row on the way back.
    suspend fun scrollLoadedBy(delta: Float): Float {
        var remaining = delta
        state.scroll {
            while (remaining != 0f) {
                val step = remaining.coerceAtLeast(-backwardDistance().toFloat())
                if (step == 0f) break
                val consumed = scrollBy(step)
                remaining -= consumed
                if (consumed != step) break
            }
        }
        return delta - remaining
    }
}

internal fun Modifier.loadedTextSemantics(
    state: LazyListState,
    start: Int,
    blocks: List<TextBlock>,
    offsets: IntArray,
    boundary: ContinuousStartBoundary,
    scope: CoroutineScope,
): Modifier {
    if (start == 0) return this
    return semantics {
        collectionInfo = CollectionInfo(blocks.size, 1)
        val position = {
            (state.firstVisibleItemIndex - start).coerceAtLeast(0).toFloat() +
                state.firstVisibleItemScrollOffset / (state.firstVisibleItemScrollOffset + 1f)
        }
        verticalScrollAxisRange = ScrollAxisRange(position, { if (state.canScrollForward) blocks.size.toFloat() else position() })
        indexForKey { key -> blocks.indices.firstOrNull { continuousBlockKey(blocks[it].lineIndex, offsets[it]) == key } ?: -1 }
        scrollToIndex { index ->
            if (index !in blocks.indices) return@scrollToIndex false
            scope.launch { state.scrollToItem(start + index) }
            true
        }
        scrollBy { _, y ->
            scope.launch { boundary.scrollLoadedBy(y) }
            true
        }
        scrollByOffset { delta -> Offset(0f, boundary.scrollLoadedBy(delta.y)) }
    }
}

internal class ContinuousLocatorGate {
    private var lastMs: Long? = null
    private var wasAtEnd = false

    fun shouldEmit(
        nowMs: Long,
        scrolling: Boolean,
        atEnd: Boolean,
    ): Boolean {
        val last = lastMs
        if (scrolling && last != null && nowMs - last < 180L && atEnd == wasAtEnd) return false
        lastMs = nowMs
        wasAtEnd = atEnd
        return true
    }
}
