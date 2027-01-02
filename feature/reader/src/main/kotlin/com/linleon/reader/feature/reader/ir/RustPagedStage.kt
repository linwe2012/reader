package com.linleon.reader.feature.reader.ir

import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Velocity
import com.linleon.reader.feature.reader.pageturn.PagePaperStyleConfig
import com.linleon.reader.feature.reader.pageturn.PageTurnController
import com.linleon.reader.feature.reader.pageturn.PageTurnDirection
import com.linleon.reader.feature.reader.pageturn.PageTurnStage
import com.linleon.reader.model.PageTurnStyle
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.launch

/**
 * Pure state machine tracking edge overscroll accumulation for chapter stepping.
 *
 * Designed to reset cleanly on direction reversal, fling, or gesture end/cancel so a prior
 * drag never leaves [triggered] stuck on subsequent gestures.
 */
internal class RustOverscrollChapterState {
    internal var accum: Float = 0f
        private set
    internal var triggered: Boolean = false
        private set

    fun onPreScrollDelta(delta: Float) {
        if ((accum > 0f && delta < 0f) || (accum < 0f && delta > 0f)) {
            reset()
        }
    }

    fun onPostScrollDelta(
        delta: Float,
        atStart: Boolean,
        atEnd: Boolean,
        canStepPrev: Boolean,
        canStepNext: Boolean,
        thresholdPx: Float,
        reverseDirection: Boolean,
    ): Int {
        if (thresholdPx <= 0f) return 0
        if (reverseDirection) {
            if (atStart && delta < 0f && canStepPrev) {
                accum += delta
                if (!triggered && accum <= -thresholdPx) {
                    triggered = true
                    return -1
                }
            } else if (atEnd && delta > 0f && canStepNext) {
                accum += delta
                if (!triggered && accum >= thresholdPx) {
                    triggered = true
                    return 1
                }
            } else {
                reset()
            }
        } else {
            if (atStart && delta > 0f && canStepPrev) {
                accum += delta
                if (!triggered && accum >= thresholdPx) {
                    triggered = true
                    return -1
                }
            } else if (atEnd && delta < 0f && canStepNext) {
                accum += delta
                if (!triggered && accum <= -thresholdPx) {
                    triggered = true
                    return 1
                }
            } else {
                reset()
            }
        }
        return 0
    }

    fun reset() {
        accum = 0f
        triggered = false
    }
}

/**
 * Paged horizontal viewport for [RustRenderView], supporting both procedural 2.5D page-turn
 * animations via [PageTurnStage] and standard/RTL [HorizontalPager] paging with edge overscroll
 * chapter stepping.
 */
@Composable
internal fun RustPagedStage(
    layoutHandle: Long,
    layoutChapterIndex: Int,
    chapterIndex: Int,
    chapterCount: Int,
    pageCount: Int,
    initialPageIndex: Int,
    reverseLayout: Boolean,
    settings: ReaderSettings,
    backgroundColor: Color,
    isDark: Boolean,
    captureSignature: Any,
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val currentOnActivePageChanged by rememberUpdatedState(onActivePageChanged)
    val currentOnLayoutSynced by rememberUpdatedState(onLayoutSynced)
    val currentOnChapterStep by rememberUpdatedState(onChapterStep)
    val currentOnPageTurnActiveChanged by rememberUpdatedState(onPageTurnActiveChanged)

    val reduceMotion =
        remember(context) {
            runCatching {
                Settings.Global.getFloat(
                    context.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) == 0f
            }.getOrDefault(false)
        }
    val useProceduralTurn =
        settings.animatePageTurns &&
            !reduceMotion &&
            settings.pageTurnStyle.isProcedural &&
            !reverseLayout &&
            pageCount > 0
    val animatePagerScroll =
        settings.animatePageTurns &&
            !reduceMotion &&
            settings.pageTurnStyle != PageTurnStyle.NONE

    val safePageCount = pageCount.coerceAtLeast(1)
    val clampedInitialPage = resolveRustTargetPage(initialPageIndex, safePageCount)
    val pagerState =
        rememberPagerState(
            initialPage = clampedInitialPage,
            pageCount = { safePageCount },
        )
    var proceduralController by remember { mutableStateOf<PageTurnController?>(null) }

    // Sync pager to target page on layout/chapter/initialPageIndex changes BEFORE unlocking onPageChanged.
    LaunchedEffect(layoutHandle, layoutChapterIndex, pageCount, initialPageIndex) {
        if (layoutHandle > 0L && pageCount > 0 && layoutChapterIndex == chapterIndex) {
            val target = resolveRustTargetPage(initialPageIndex, pageCount)
            if (pagerState.currentPage != target) {
                pagerState.scrollToPage(target)
            }
            currentOnActivePageChanged(target)
            currentOnLayoutSynced(layoutHandle)
        }
    }

    LaunchedEffect(pagerState.currentPage, pageCount) {
        if (pageCount > 0) {
            currentOnActivePageChanged(pagerState.currentPage.coerceIn(0, pageCount - 1))
        }
    }

    val stepPage: (Int) -> Unit = { delta ->
        scope.launch {
            val current = pagerState.currentPage
            val nextIdx = current + delta
            when {
                nextIdx in 0 until pageCount -> {
                    val controller = proceduralController
                    if (useProceduralTurn && controller != null) {
                        val dir = if (delta > 0) PageTurnDirection.NEXT else PageTurnDirection.PREVIOUS
                        if (!controller.startProgrammaticTurn(dir)) {
                            pagerState.scrollToPage(nextIdx)
                        }
                    } else if (animatePagerScroll) {
                        pagerState.animateScrollToPage(nextIdx)
                    } else {
                        pagerState.scrollToPage(nextIdx)
                    }
                }
                delta > 0 && chapterIndex < chapterCount - 1 -> currentOnChapterStep(1, 0)
                delta < 0 && chapterIndex > 0 -> currentOnChapterStep(-1, RUST_LAST_PAGE_SENTINEL)
            }
        }
    }

    val currentStepPage by rememberUpdatedState(stepPage)

    DisposableEffect(navigator, pagerState, pageCount, chapterIndex, chapterCount, useProceduralTurn, animatePagerScroll) {
        if (navigator != null) {
            navigator.onStepPage = { delta -> currentStepPage(delta) }
            navigator.onJumpToPage = { targetPage ->
                scope.launch {
                    if (pageCount > 0) {
                        pagerState.scrollToPage(resolveRustTargetPage(targetPage, pageCount))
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

    if (useProceduralTurn) {
        val paperStyle =
            remember(
                backgroundColor,
                isDark,
                settings.backgroundTexture,
                settings.sanitizedTextureIntensity,
                settings.activeCustomTexture,
            ) {
                PagePaperStyleConfig(
                    backgroundArgb = backgroundColor.toArgb(),
                    backgroundTexture = settings.backgroundTexture,
                    textureIntensity = settings.sanitizedTextureIntensity,
                    isDark = isDark,
                    customTexturePath =
                        settings.activeCustomTexture?.let { custom ->
                            if (isDark) custom.darkFilePath else custom.lightFilePath
                        },
                    customTextureTileRepeat = settings.activeCustomTexture?.tileRepeat ?: true,
                )
            }
        val pagesIdentity = remember(layoutHandle, pageCount) { layoutHandle to pageCount }
        val latestPagesIdentity by rememberUpdatedState(pagesIdentity)

        PageTurnStage(
            pageCount = pageCount,
            pagesIdentity = pagesIdentity,
            currentPage = pagerState.currentPage.coerceIn(0, pageCount - 1),
            style = settings.pageTurnStyle,
            speedMultiplier = settings.sanitizedPageTurnSpeedMultiplier,
            soundEnabled = settings.pageTurnSoundEnabled,
            soundVolume = settings.sanitizedPageTurnSoundVolume,
            showBackFaceText = settings.pageTurnBackFaceTextEnabled,
            paperStyle = paperStyle,
            captureSignature = captureSignature,
            pageContent = { pageIdx, interactive ->
                pageContent(
                    pageIdx,
                    interactive,
                    { currentStepPage(-1) },
                    { currentStepPage(1) },
                )
            },
            onPageCommitted = { committed ->
                if (latestPagesIdentity != pagesIdentity) return@PageTurnStage
                scope.launch {
                    val clamped = committed.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                    if (pagerState.currentPage != clamped) {
                        pagerState.scrollToPage(clamped)
                    }
                }
            },
            controllerRef = { proceduralController = it },
            lightConfig = settings.coverLightConfig,
            onPageTurnActiveChanged = currentOnPageTurnActiveChanged,
            modifier = modifier.fillMaxSize(),
        )
    } else {
        DisposableEffect(Unit) {
            proceduralController = null
            onDispose { }
        }

        LaunchedEffect(pagerState.isScrollInProgress) {
            currentOnPageTurnActiveChanged?.invoke(pagerState.isScrollInProgress)
        }

        val overscrollState =
            remember(chapterIndex, chapterCount, pageCount, reverseLayout) {
                RustOverscrollChapterState()
            }

        LaunchedEffect(pagerState.isScrollInProgress) {
            if (!pagerState.isScrollInProgress) {
                overscrollState.reset()
            }
        }

        val overscrollNestedConnection =
            remember(
                overscrollState,
                chapterIndex,
                chapterCount,
                pageCount,
                chapterSwipeThresholdPx,
                reverseLayout,
            ) {
                object : NestedScrollConnection {
                    override fun onPreScroll(
                        available: Offset,
                        source: NestedScrollSource,
                    ): Offset {
                        if (source == NestedScrollSource.UserInput) {
                            overscrollState.onPreScrollDelta(available.x)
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
                                delta = available.x,
                                atStart = pagerState.currentPage == 0,
                                atEnd = pagerState.currentPage >= pageCount - 1,
                                canStepPrev = chapterIndex > 0,
                                canStepNext = chapterIndex < chapterCount - 1,
                                thresholdPx = chapterSwipeThresholdPx,
                                reverseDirection = reverseLayout,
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

        HorizontalPager(
            state = pagerState,
            reverseLayout = reverseLayout,
            beyondViewportPageCount = 1,
            modifier =
                modifier
                    .fillMaxSize()
                    .nestedScroll(overscrollNestedConnection),
        ) { pageIdx ->
            pageContent(
                pageIdx,
                true,
                { currentStepPage(-1) },
                { currentStepPage(1) },
            )
        }
    }
}
