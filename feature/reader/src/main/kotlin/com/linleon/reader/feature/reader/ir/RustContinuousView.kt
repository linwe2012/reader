package com.linleon.reader.feature.reader.ir

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch

/**
 * Continuous vertical scrolling viewport for [RustRenderView], laying out Rust-rendered pages
 * sequentially in a [LazyColumn] with overscroll chapter transitions and synchronized page tracking.
 */
@Composable
internal fun RustContinuousView(
    layoutHandle: Long,
    layoutChapterIndex: Int,
    chapterIndex: Int,
    chapterCount: Int,
    pageCount: Int,
    initialPageIndex: Int,
    pageHeightDp: Dp,
    chapterSwipeThresholdPx: Float,
    navigator: RustRenderNavigatorController?,
    onActivePageChanged: (pageIndex: Int) -> Unit,
    onLayoutSynced: (layoutHandle: Long) -> Unit,
    onChapterStep: (delta: Int, targetPage: Int) -> Unit,
    onPageTurnActiveChanged: ((Boolean) -> Unit)?,
    pageContent: @Composable (
        pageIndex: Int,
        interactive: Boolean,
        turnPrev: () -> Unit,
        turnNext: () -> Unit,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val currentOnActivePageChanged by rememberUpdatedState(onActivePageChanged)
    val currentOnLayoutSynced by rememberUpdatedState(onLayoutSynced)
    val currentOnChapterStep by rememberUpdatedState(onChapterStep)
    val currentOnPageTurnActiveChanged by rememberUpdatedState(onPageTurnActiveChanged)

    val safePageCount = pageCount.coerceAtLeast(1)
    val clampedInitialPage = resolveRustTargetPage(initialPageIndex, safePageCount)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = clampedInitialPage)

    val visiblePageIndex by remember(listState, pageCount) {
        derivedStateOf {
            if (pageCount <= 0) {
                0
            } else {
                val layoutInfo = listState.layoutInfo
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                val centeredItem =
                    layoutInfo.visibleItemsInfo.minByOrNull { item ->
                        val itemCenter = item.offset + item.size / 2
                        kotlin.math.abs(itemCenter - viewportCenter)
                    }
                (centeredItem?.index ?: listState.firstVisibleItemIndex).coerceIn(0, pageCount - 1)
            }
        }
    }

    // Sync list to target page on layout/chapter/initialPageIndex changes BEFORE unlocking onPageChanged.
    LaunchedEffect(layoutHandle, layoutChapterIndex, pageCount, initialPageIndex) {
        if (layoutHandle > 0L && pageCount > 0 && layoutChapterIndex == chapterIndex) {
            val target = resolveRustTargetPage(initialPageIndex, pageCount)
            if (listState.firstVisibleItemIndex != target || listState.firstVisibleItemScrollOffset != 0) {
                listState.scrollToItem(target)
            }
            currentOnActivePageChanged(target)
            currentOnLayoutSynced(layoutHandle)
        }
    }

    LaunchedEffect(visiblePageIndex, pageCount) {
        if (pageCount > 0) {
            currentOnActivePageChanged(visiblePageIndex)
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        currentOnPageTurnActiveChanged?.invoke(listState.isScrollInProgress)
    }

    val stepPage: (Int) -> Unit = { delta ->
        scope.launch {
            val current = visiblePageIndex
            val nextIdx = current + delta
            when {
                nextIdx in 0 until pageCount -> listState.animateScrollToItem(nextIdx)
                delta > 0 && chapterIndex < chapterCount - 1 -> currentOnChapterStep(1, 0)
                delta < 0 && chapterIndex > 0 -> currentOnChapterStep(-1, RUST_LAST_PAGE_SENTINEL)
            }
        }
    }
    val currentStepPage by rememberUpdatedState(stepPage)

    DisposableEffect(navigator, listState, pageCount, chapterIndex, chapterCount) {
        if (navigator != null) {
            navigator.onStepPage = { delta -> currentStepPage(delta) }
            navigator.onJumpToPage = { targetPage ->
                scope.launch {
                    if (pageCount > 0) {
                        listState.scrollToItem(resolveRustTargetPage(targetPage, pageCount))
                    }
                }
            }
        }
        onDispose {
            if (navigator != null) {
                navigator.onStepPage = null
                navigator.onJumpToPage = null
            }
        }
    }

    val overscrollState =
        remember(chapterIndex, chapterCount, pageCount) {
            RustOverscrollChapterState()
        }

    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            overscrollState.reset()
        }
    }

    val overscrollNestedConnection =
        remember(overscrollState, chapterIndex, chapterCount, pageCount, chapterSwipeThresholdPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput) {
                        overscrollState.onPreScrollDelta(available.y)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || pageCount <= 0) {
                        return Offset.Zero
                    }
                    val step =
                        overscrollState.onPostScrollDelta(
                            delta = available.y,
                            atStart = !listState.canScrollBackward,
                            atEnd = !listState.canScrollForward,
                            canStepPrev = chapterIndex > 0,
                            canStepNext = chapterIndex < chapterCount - 1,
                            thresholdPx = chapterSwipeThresholdPx,
                            reverseDirection = false,
                        )
                    when (step) {
                        -1 -> currentOnChapterStep(-1, RUST_LAST_PAGE_SENTINEL)
                        1 -> currentOnChapterStep(1, 0)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    overscrollState.reset()
                    return Velocity.Zero
                }

                override suspend fun onPostFling(
                    consumed: Velocity,
                    available: Velocity,
                ): Velocity {
                    overscrollState.reset()
                    return Velocity.Zero
                }
            }
        }

    LazyColumn(
        state = listState,
        modifier =
            modifier
                .fillMaxSize()
                .nestedScroll(overscrollNestedConnection),
    ) {
        items(
            count = safePageCount,
            key = { idx -> "$layoutHandle:$idx" },
        ) { pageIdx ->
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(pageHeightDp),
            ) {
                pageContent(
                    pageIdx,
                    true,
                    { currentStepPage(-1) },
                    { currentStepPage(1) },
                )
            }
        }
    }
}
