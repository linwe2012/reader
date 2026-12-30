package com.linleon.reader.feature.reader.text

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBookWindow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextBookReaderViewTest {
    @Test
    fun continuousLocatorSkipsFastLineChangesButFlushesAtRestAndDocumentEnd() {
        val gate = ContinuousLocatorGate()
        assertTrue(gate.shouldEmit(0, scrolling = true, atEnd = false))
        for (ms in 1L..179L) assertFalse(gate.shouldEmit(ms, scrolling = true, atEnd = false))
        assertTrue(gate.shouldEmit(180, scrolling = true, atEnd = false))
        assertTrue(gate.shouldEmit(181, scrolling = false, atEnd = false))
        assertTrue(gate.shouldEmit(182, scrolling = true, atEnd = true))
        assertFalse(gate.shouldEmit(183, scrolling = true, atEnd = true))
        assertTrue(gate.shouldEmit(184, scrolling = false, atEnd = true))
    }

    @Test
    fun cancelledPaginationStopsReadingAtTheNextBlockBoundary() =
        runBlocking {
            var paginationJob: Job? = null
            var blockReads = 0
            val blocks =
                object : AbstractList<TextBlock>() {
                    override val size: Int = SYNTHETIC_BOOK_BLOCK_COUNT

                    override fun get(index: Int): TextBlock {
                        blockReads += 1
                        if (index == 0) paginationJob?.cancel()
                        return syntheticBlock(index)
                    }
                }
            val job =
                launch(context = Dispatchers.Default, start = CoroutineStart.LAZY) {
                    paginateBlocksForViewport(blocks, paginationMetrics())
                }
            paginationJob = job

            job.start()
            job.join()

            assertEquals("cancelled pagination should stop before reading the next block", 1, blockReads)
        }

    @Test
    fun noncancelledPaginationReadsEverySyntheticBlock() =
        runBlocking {
            var blockReads = 0
            val blocks =
                object : AbstractList<TextBlock>() {
                    override val size: Int = SYNTHETIC_BOOK_BLOCK_COUNT

                    override fun get(index: Int): TextBlock {
                        blockReads += 1
                        return syntheticBlock(index)
                    }
                }

            val pages = paginateBlocksForViewport(blocks, paginationMetrics())

            assertTrue(pages.isNotEmpty())
            assertEquals(blocks.size, blockReads)
        }

    @Test
    fun pagePaginationReservesOneMeasuredLineOnlyWhenFooterIsVisible() {
        assertEquals(2_070f, textPageContentHeightPx(2_114f, 44f, footerVisible = true), 0f)
        assertEquals(2_114f, textPageContentHeightPx(2_114f, 44f, footerVisible = false), 0f)
        assertEquals(120f, textPageContentHeightPx(140f, 44f, footerVisible = true), 0f)
    }

    @Test
    fun singleLinePagedProgressionSeeksToStartMiddleAndEndPages() {
        val pageCount = 4

        val actual =
            listOf(0.0, 0.5, 1.0).map { progression ->
                progressionPageIndex(progression, pageCount)
            }

        assertEquals(listOf(0, 1, 3), actual)
    }

    @Test
    fun wrappedIndexedProgressionKeepsLineAnchorMapping() {
        val pages =
            (0..3).map { lineIndex ->
                RenderedPage(
                    blocks = listOf(syntheticBlock(lineIndex)),
                    firstLineIndex = lineIndex,
                    charOffsetInLine = 0,
                    progression = lineIndex / 3.0,
                )
            }

        val actual =
            listOf(0.0, 0.5, 1.0).map { progression ->
                val targetLine = (progression * (pages.size - 1)).toInt()
                resolvePageForAnchor(pages, targetLine, 0)
            }

        assertEquals(listOf(0, 1, 3), actual)
    }

    @Test
    fun continuousProgressionRestoresExactLineWithoutRoundingUpEarlierFractions() {
        val blocks = (0..22).map { TextBlock.Paragraph(it, it, it / 22.0, "Passage $it") }
        val offsets = textBlockCharacterOffsets(blocks)
        assertEquals(15, continuousProgressionBlockIndex(15.0 / 22, blocks, 23, offsets))
        assertEquals(14, continuousProgressionBlockIndex(14.99 / 22, blocks, 23, offsets))
    }

    @Test
    fun continuousProgressionUsesLocalSlicesForOneLineAndLineAnchorsForWrappedText() {
        val singleLineBlocks = textSlices(lineIndex = 42, texts = listOf("abc", "def", "ghi", "jkl"))
        val singleLineOffsets = textBlockCharacterOffsets(singleLineBlocks)
        val singleLineTargets =
            listOf(0.0, 0.5, 1.0).map { progression ->
                continuousProgressionBlockIndex(progression, singleLineBlocks, 1, singleLineOffsets)
            }
        val wrappedBlocks =
            (0..3).map { lineIndex ->
                TextBlock.Paragraph(lineIndex, lineIndex, lineIndex / 4.0, "line-$lineIndex")
            }
        val wrappedOffsets = textBlockCharacterOffsets(wrappedBlocks)
        val wrappedTargets =
            listOf(0.0, 0.5, 1.0).map { progression ->
                continuousProgressionBlockIndex(progression, wrappedBlocks, 4, wrappedOffsets)
            }

        assertEquals(listOf(0, 1, 3), singleLineTargets)
        assertEquals(listOf(0, 1, 3), wrappedTargets)
    }

    @Test
    fun continuousInitialLocatorRestoresSameLineSliceByCharacterOffset() {
        val blocks = textSlices(lineIndex = 42, texts = listOf("abc", "def", "ghi", "jkl"))
        val characterOffsets = textBlockCharacterOffsets(blocks)

        val restoredIndex =
            resolveInitialBlockIndex(
                blocks,
                LocatorData(href = "line:42", position = 7),
                characterOffsets,
            )

        assertEquals(listOf(0, 3, 6, 9), characterOffsets.toList())
        assertEquals(2, restoredIndex)
    }

    @Test
    fun continuousProgressionReachesEndOnlyAtScrollableFinalWindowBottom() {
        val finalWindow = textWindow(startByte = 0, endByte = 1_000, fileSize = 1_000, totalChunks = 1)
        val partialWindow =
            textWindow(
                startByte = 400,
                endByte = 600,
                fileSize = 1_000,
                startChunk = 2,
                endChunkInclusive = 2,
                totalChunks = 4,
            )

        assertEquals(1.0, continuousWindowLocalProgression(1.0, finalWindow)!!, 0.0)
        assertEquals(1.0, continuousWindowProgression(0.8, finalWindow, reachedDocumentEnd = true), 0.0)
        assertFalse(
            continuousScrollReachedDocumentEnd(finalWindow, canScrollForward = false, canScrollBackward = false),
        )
        assertTrue(continuousScrollReachedDocumentEnd(finalWindow, canScrollForward = false, canScrollBackward = true))
        assertTrue(shouldRestoreContinuousDocumentEnd(1.0, finalWindow))
        assertEquals(0.5, continuousListLocalProgression(0, 50, 100, 1), 0.0)

        assertEquals(0.5, continuousWindowLocalProgression(0.5, partialWindow)!!, 0.0)
        assertEquals(0.5, continuousWindowProgression(0.5, partialWindow, reachedDocumentEnd = false), 0.0)
        assertEquals(null, continuousWindowLocalProgression(0.9, partialWindow))
        assertEquals(null, continuousWindowLocalProgression(1.0, partialWindow))
        assertFalse(
            continuousScrollReachedDocumentEnd(partialWindow, canScrollForward = false, canScrollBackward = true),
        )
        assertFalse(shouldRestoreContinuousDocumentEnd(1.0, partialWindow))
    }

    @Test
    fun continuousShortNonScrollingBookDoesNotReportEndAtInitialPosition() {
        val shortWindow = textWindow(startByte = 0, endByte = 100, fileSize = 100, totalChunks = 1)

        assertFalse(
            continuousScrollReachedDocumentEnd(shortWindow, canScrollForward = false, canScrollBackward = false),
        )
        assertEquals(0.0, continuousWindowProgression(0.0, shortWindow, reachedDocumentEnd = false), 0.0)
        assertFalse(shouldRestoreContinuousDocumentEnd(0.0, shortWindow))
    }

    @Test
    fun sameLineSlicesKeepCumulativeOffsetsAndRestoreExactPage() =
        runBlocking {
            val pages = paginateBlocksForViewport(longLineSlices(), metrics(width = 12.0, height = 24f, lineHeight = 12f))
            assertTrue("fixture should paginate over many pages", pages.size > 20)
            assertEquals(0, pages.first().charOffsetInLine)
            assertTrue(pages.zipWithNext().all { (first, second) -> second.charOffsetInLine > first.charOffsetInLine })

            val targetPage = pages[pages.size / 2]
            val locator =
                LocatorData(
                    href = "line:42",
                    type = "text/plain",
                    position = targetPage.charOffsetInLine,
                )
            val decoded = LocatorCodec.decode(locator.toJson())

            assertEquals(targetPage.charOffsetInLine, decoded?.position)
            assertEquals(pages.size / 2, resolvePageForLocator(pages, decoded))
        }

    @Test
    fun bookmarkJumpCarriesSavedCharacterOffsetIntoPagedResolution() =
        runBlocking {
            val pages = paginateBlocksForViewport(longLineSlices(), metrics(width = 12.0, height = 24f, lineHeight = 12f))
            val targetPage = pages[pages.size / 2]
            val decodedBookmark =
                LocatorCodec.decode(
                    LocatorData(
                        href = "line:42",
                        type = "text/plain",
                        position = targetPage.charOffsetInLine,
                    ).toJson(),
                )
            val controller = TextReaderNavigatorController()
            var requestedLine = -1
            var requestedOffset = -1
            controller.jumpToLine = { line, offset, _ ->
                requestedLine = line
                requestedOffset = offset
            }

            controller.goToAnchor(decodedBookmark!!.href.removePrefix("line:").toInt(), decodedBookmark.position ?: 0)

            assertEquals(42, requestedLine)
            assertEquals(targetPage.charOffsetInLine, requestedOffset)
            assertEquals(pages.size / 2, resolvePageForAnchor(pages, requestedLine, requestedOffset))
        }

    @Test
    fun oldLineOnlyLocatorStillStartsAtBeginningOfThatLine() =
        runBlocking {
            val pages = paginateBlocksForViewport(longLineSlices(), metrics(width = 12.0, height = 24f, lineHeight = 12f))
            val oldLocator = LocatorData(href = "line:42", type = "text/plain")

            assertEquals(0, resolvePageForLocator(pages, oldLocator))
        }

    @Test
    fun reflowResolvesSavedPositionToContainingPage() =
        runBlocking {
            val blocks = longLineSlices()
            val originalPages = paginateBlocksForViewport(blocks, metrics(width = 12.0, height = 24f, lineHeight = 12f))
            val targetOffset = originalPages[originalPages.size / 2].charOffsetInLine
            val resizedPages = paginateBlocksForViewport(blocks, metrics(width = 18.0, height = 48f, lineHeight = 12f))
            val restoredIndex =
                resolvePageForLocator(
                    resizedPages,
                    LocatorData(href = "line:42", type = "text/plain", position = targetOffset),
                )

            assertTrue(resizedPages[restoredIndex].charOffsetInLine <= targetOffset)
            assertTrue(
                restoredIndex == resizedPages.lastIndex ||
                    resizedPages[restoredIndex + 1].charOffsetInLine > targetOffset,
            )
        }

    @Test
    fun metricsOnlySettlementKeepsSavedAnchorUntilUserTurnsPage() {
        val gate = PageAnchorUpdateGate(initialSettledPage = 4, preserveInitialPage = true)

        assertFalse(gate.shouldUpdateAnchor(4))
        gate.expectReflowTarget(page = 6, preserveAnchor = true)

        assertFalse(gate.shouldUpdateAnchor(5))
        assertFalse(gate.shouldUpdateAnchor(6))
        assertTrue(gate.shouldUpdateAnchor(7))
    }

    @Test
    fun explicitLineJumpCommitsItsReflowTarget() {
        val gate = PageAnchorUpdateGate(initialSettledPage = 2, preserveInitialPage = true)
        assertFalse(gate.shouldUpdateAnchor(2))
        gate.expectReflowTarget(page = 8, preserveAnchor = false)

        assertFalse(gate.shouldUpdateAnchor(3))
        assertTrue(gate.shouldUpdateAnchor(8))
    }

    @Test
    fun secondReflowAtSettledPageClearsObsoleteExpectedTarget() {
        val gate = PageAnchorUpdateGate(initialSettledPage = 4, preserveInitialPage = true)
        assertFalse(gate.shouldUpdateAnchor(4))
        gate.expectReflowTarget(page = 6, preserveAnchor = true)

        // A later reflow targets the page that is already settled and has no target event to await.
        gate.clearExpectedReflowTarget()

        assertTrue(gate.shouldUpdateAnchor(5))
    }

    @Test
    fun pageTurnLayerHidesRestingNeighborsAndKeepsBothPartialTurnDirections() {
        val current = pageTurnLayerTransform(pageOffset = 0f, use3dFlip = true)
        assertEquals(0f, current.translationXFraction, 0f)
        assertEquals(0f, current.rotationYDegrees, 0f)
        assertEquals(1f, current.alpha, 0f)

        for (edgeOffset in listOf(-1f, 1f)) {
            val edge = pageTurnLayerTransform(pageOffset = edgeOffset, use3dFlip = true)
            assertEquals(0f, edge.translationXFraction, 0f)
            assertEquals(0f, edge.rotationYDegrees, 0f)
            assertEquals(0f, edge.alpha, 0f)
        }

        val forward = pageTurnLayerTransform(pageOffset = 0.5f, use3dFlip = true)
        assertEquals(0.5f, forward.translationXFraction, 0f)
        assertEquals(-90f, forward.rotationYDegrees, 0f)
        assertEquals(1f, forward.alpha, 0f)

        val backward = pageTurnLayerTransform(pageOffset = -0.5f, use3dFlip = true)
        assertEquals(-0.5f, backward.translationXFraction, 0f)
        assertEquals(0f, backward.rotationYDegrees, 0f)
        assertEquals(1f, backward.alpha, 0f)

        assertEquals(1f, pageTurnLayerTransform(pageOffset = 1f, use3dFlip = false).alpha, 0f)
    }

    @Test
    fun inlinePinchExpandsOnZoomInAndReturnsWhenFinalActionShrinks() {
        assertTrue(shouldExpandInlinePinch(scale = 1.35f, lastPinchDelta = 0.02f))
        assertTrue(shouldExpandInlinePinch(scale = 1.20f, lastPinchDelta = 0f))
        assertFalse(shouldExpandInlinePinch(scale = 1.08f, lastPinchDelta = 0.02f))
        assertFalse(shouldExpandInlinePinch(scale = 1.45f, lastPinchDelta = -0.02f))
        assertFalse(shouldExpandInlinePinch(scale = 0.92f, lastPinchDelta = -0.03f))
    }

    @Test
    fun imageViewerDismissesOnZoomOutAndUpOrDownDragAtFitScale() {
        assertTrue(
            shouldDismissImageViewer(
                scale = 0.85f,
                lastZoomDelta = -0.01f,
                verticalDragPx = 0f,
                verticalVelocityPxPerSec = 0f,
                dismissDistancePx = 220f,
            ),
        )
        assertTrue(
            shouldDismissImageViewer(
                scale = 1.0f,
                lastZoomDelta = -0.02f,
                verticalDragPx = 0f,
                verticalVelocityPxPerSec = 0f,
                dismissDistancePx = 220f,
            ),
        )
        assertTrue(
            shouldDismissImageViewer(
                scale = 1.0f,
                lastZoomDelta = 0f,
                verticalDragPx = 240f,
                verticalVelocityPxPerSec = 100f,
                dismissDistancePx = 220f,
            ),
        )
        assertTrue(
            shouldDismissImageViewer(
                scale = 1.0f,
                lastZoomDelta = 0f,
                verticalDragPx = -240f,
                verticalVelocityPxPerSec = -100f,
                dismissDistancePx = 220f,
            ),
        )
        assertTrue(
            shouldDismissImageViewer(
                scale = 1.0f,
                lastZoomDelta = 0f,
                verticalDragPx = -90f,
                verticalVelocityPxPerSec = -1_100f,
                dismissDistancePx = 220f,
            ),
        )
        assertFalse(
            shouldDismissImageViewer(
                scale = 1.0f,
                lastZoomDelta = 0f,
                verticalDragPx = 60f,
                verticalVelocityPxPerSec = 200f,
                dismissDistancePx = 220f,
            ),
        )
        assertFalse(
            shouldDismissImageViewer(
                scale = 1.8f,
                lastZoomDelta = -0.03f,
                verticalDragPx = 300f,
                verticalVelocityPxPerSec = 1_500f,
                dismissDistancePx = 220f,
            ),
        )
    }

    @Test
    fun inlinePinchTargetTransformCentersAndFitsImageToContainer() {
        val target =
            inlinePinchTargetTransform(
                sourceRectInContainer = Rect(left = 60f, top = 500f, right = 1_020f, bottom = 1_100f),
                containerSize = IntSize(width = 1_080, height = 2_400),
                bitmapWidth = 1_600,
                bitmapHeight = 1_000,
            )

        assertEquals(1.125f, target.scale, 0.001f)
        assertEquals(0f, target.offset.x, 0.01f)
        assertEquals(400f, target.offset.y, 0.01f)
    }

    private fun longLineSlices(): List<TextBlock> =
        List(10) { blockIndex ->
            TextBlock.Paragraph(
                index = blockIndex,
                lineIndex = 42,
                progression = 0.42,
                text = "slice-$blockIndex " + "x".repeat(1_180),
            )
        }

    private fun textSlices(
        lineIndex: Int,
        texts: List<String>,
    ): List<TextBlock> =
        texts.mapIndexed { index, text ->
            TextBlock.Paragraph(index, lineIndex, index / texts.size.toDouble(), text)
        }

    private fun textWindow(
        startByte: Long,
        endByte: Long,
        fileSize: Long,
        totalChunks: Int,
        startChunk: Int = 0,
        endChunkInclusive: Int = startChunk,
    ): TextBookWindow =
        TextBookWindow(
            startChunk = startChunk,
            endChunkInclusive = endChunkInclusive,
            totalChunks = totalChunks,
            startByteOffset = startByte,
            endByteOffset = endByte,
            fileSizeBytes = fileSize,
            startLineIndex = 0,
            endLineIndexExclusive = 1,
            totalLines = 1,
            analyzedBook = AnalyzedTextBook(emptyList(), emptyList(), emptyList(), null),
        )

    private fun syntheticBlock(index: Int): TextBlock.Paragraph =
        TextBlock.Paragraph(
            index = index,
            lineIndex = index,
            progression = index / SYNTHETIC_BOOK_BLOCK_COUNT.toDouble(),
            text = "Synthetic paragraph $index",
        )

    private fun paginationMetrics(): PageMetrics = metrics(width = 48.0, height = 1_200f, lineHeight = 24f)

    private fun metrics(
        width: Double,
        height: Float,
        lineHeight: Float,
    ): PageMetrics =
        PageMetrics(
            widthUnitsPerLine = width,
            usableHeightPx = height,
            lineHeightPx = lineHeight,
            paragraphGapPx = 0f,
            headingSizeScale = 1f,
            chapterTitleTopMarginLines = 0f,
            chapterTitleBottomMarginLines = 0f,
        )

    private companion object {
        const val SYNTHETIC_BOOK_BLOCK_COUNT = 20_000
    }
}
