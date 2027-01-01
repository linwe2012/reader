package com.linleon.reader.feature.reader.text

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.ChapterPageSummary
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FooterPageLabelStateTest {
    @Test
    fun showsDeterminateCircularProgressAndAlwaysIncludesTotalWhenKnown() {
        var state = BookPageIndexState.empty("k", totalChapters = 3)

        // Current chapter not in index yet, no live chapter count -> local page + circular progress ring (0/3)
        val s0 =
            resolvePagedFooterPageState(
                pageIndex = 0,
                pageCount = 1,
                textWindow = null,
                pageIndexState = state,
                currentChapterIndex = 1,
                chapterLocalPageIndex = 2,
                isIndexingRunning = true,
            )
        assertEquals("3", s0.label)
        assertEquals(PageIndexIndicator.CIRCULAR_PROGRESS, s0.indicator)
        assertEquals(0f, s0.indexProgress, 0.001f)

        // Current chapter not in index yet, but live viewport knows chapter has 5 pages -> shows 3 / 5 + ring
        val s0Live =
            resolvePagedFooterPageState(
                pageIndex = 2,
                pageCount = 5,
                textWindow = null,
                pageIndexState = state,
                currentChapterIndex = 1,
                chapterLocalPageIndex = 2,
                isIndexingRunning = true,
                currentChapterPageCount = 5,
            )
        assertEquals("3 / 5", s0Live.label)
        assertEquals(PageIndexIndicator.CIRCULAR_PROGRESS, s0Live.indicator)
        assertEquals(0f, s0Live.indexProgress, 0.001f)

        // Current chapter finished, earlier missing -> local / chapterTotal + ring (1/3)
        state = state.withChapter(ChapterPageSummary(1, pageCount = 5))
        val s1 =
            resolvePagedFooterPageState(
                pageIndex = 0,
                pageCount = 1,
                textWindow = null,
                pageIndexState = state,
                currentChapterIndex = 1,
                chapterLocalPageIndex = 2,
                isIndexingRunning = true,
            )
        assertEquals("3 / 5", s1.label)
        assertEquals(PageIndexIndicator.CIRCULAR_PROGRESS, s1.indicator)
        assertEquals(1f / 3f, s1.indexProgress, 0.001f)

        // Earlier finished, last still missing -> keep chapter current / total instead of dropping denominator
        state = state.withChapter(ChapterPageSummary(0, pageCount = 4))
        val s2 =
            resolvePagedFooterPageState(
                pageIndex = 0,
                pageCount = 1,
                textWindow = null,
                pageIndexState = state,
                currentChapterIndex = 1,
                chapterLocalPageIndex = 2,
                isIndexingRunning = true,
            )
        assertEquals("3 / 5", s2.label)
        assertEquals(PageIndexIndicator.CIRCULAR_PROGRESS, s2.indicator)
        assertEquals(2f / 3f, s2.indexProgress, 0.001f)

        // Worker stopped with 1 skipped chapter -> hide ring cleanly while still showing current / total
        val sStopped =
            resolvePagedFooterPageState(
                pageIndex = 0,
                pageCount = 1,
                textWindow = null,
                pageIndexState = state,
                currentChapterIndex = 1,
                chapterLocalPageIndex = 2,
                isIndexingRunning = false,
            )
        assertEquals("3 / 5", sStopped.label)
        assertEquals(PageIndexIndicator.NONE, sStopped.indicator)

        // All chapters finished -> exact global / book total, no ring
        state = state.withChapter(ChapterPageSummary(2, pageCount = 6))
        val s3 =
            resolvePagedFooterPageState(
                pageIndex = 0,
                pageCount = 1,
                textWindow = null,
                pageIndexState = state,
                currentChapterIndex = 1,
                chapterLocalPageIndex = 2,
                isIndexingRunning = false,
            )
        assertEquals("7 / 15", s3.label)
        assertEquals(PageIndexIndicator.NONE, s3.indicator)
        assertEquals(1f, s3.indexProgress, 0.001f)
    }

    @Test
    fun continuationPreviewPreservesSeparatorAndTransparentStyle() {
        val remaining = "It was a revolution in the way humans lived - the Agricultural Revolution."
        val head = "It was a revolution in the way humans lived - the"
        val tail = "Agricultural Revolution."
        val preview = buildParagraphContinuationPreview(remaining, head, tail)
        assertEquals(" Agricultural Revolution.", preview)

        val cjkRemaining = "这是一段很长的中文段落用来测试跨页换行时不会插入多余空格。"
        val cjkHead = "这是一段很长的中文段落"
        val cjkTail = "用来测试跨页换行时不会插入多余空格。"
        assertEquals(cjkTail, buildParagraphContinuationPreview(cjkRemaining, cjkHead, cjkTail))

        assertEquals("", buildParagraphContinuationPreview(remaining, head, ""))

        val annotated = appendTransparentContinuation(AnnotatedString(head), preview)
        assertEquals(head + preview, annotated.text)
        assertEquals(1, annotated.spanStyles.size)
        val firstSpan = annotated.spanStyles.first()
        assertEquals(Color.Transparent, firstSpan.item.color)
        assertEquals(head.length, firstSpan.start)
        assertEquals(annotated.text.length, firstSpan.end)
    }

    @Test
    fun splitParagraphMarksContinuationOnlyOnNonFinalSlices() =
        runBlocking {
            val longText =
                (1..60).joinToString(" ") { idx -> "word$idx" }
            val blocks =
                listOf(
                    TextBlock.Paragraph(
                        index = 0,
                        lineIndex = 0,
                        progression = 0.0,
                        text = longText,
                    ),
                )
            val metrics =
                PageMetrics(
                    widthUnitsPerLine = 24.0,
                    usableHeightPx = 120f,
                    lineHeightPx = 28f,
                    paragraphGapPx = 12f,
                    headingSizeScale = 1.2f,
                    chapterTitleTopMarginLines = 1f,
                    chapterTitleBottomMarginLines = 1f,
                )
            val pages = paginateBlocksForViewport(blocks, metrics)
            assertTrue("Expected paragraph to split across multiple pages", pages.size >= 2)
            val firstSlice = pages.first().blocks.single() as TextBlock.Paragraph
            val lastSlice = pages.last().blocks.single() as TextBlock.Paragraph
            assertTrue(firstSlice.continuesOnNextPage)
            assertTrue(firstSlice.continuationPreview.isNotEmpty())
            assertFalse(lastSlice.continuesOnNextPage)
            assertEquals("", lastSlice.continuationPreview)
        }

    @Test
    fun chapterPagePreferenceAlwaysShowsChapterCountWithoutProgressRing() {
        val complete =
            BookPageIndexState
                .empty("k", totalChapters = 2)
                .withChapter(ChapterPageSummary(0, pageCount = 4))
                .withChapter(ChapterPageSummary(1, pageCount = 5))

        val chapterMode =
            resolvePagedFooterPageState(
                pageIndex = 2,
                pageCount = 5,
                textWindow = null,
                pageIndexState = complete,
                currentChapterIndex = 1,
                chapterLocalPageIndex = 2,
                isIndexingRunning = true,
                currentChapterPageCount = 5,
                preferChapterPageNumber = true,
            )
        assertEquals("3 / 5", chapterMode.label)
        assertEquals(PageIndexIndicator.NONE, chapterMode.indicator)

        val bookMode =
            resolvePagedFooterPageState(
                pageIndex = 2,
                pageCount = 5,
                textWindow = null,
                pageIndexState = complete,
                currentChapterIndex = 1,
                chapterLocalPageIndex = 2,
                isIndexingRunning = false,
                currentChapterPageCount = 5,
                preferChapterPageNumber = false,
            )
        assertEquals("7 / 9", bookMode.label)
        assertEquals(PageIndexIndicator.NONE, bookMode.indicator)
    }

    @Test
    fun paginateChapterForIndexRemainsValidWhenParagraphSplitsBeforeLaterBlock() =
        runBlocking {
            val longText = (1..80).joinToString(" ") { idx -> "word$idx" }
            val blocks =
                listOf(
                    TextBlock.Paragraph(index = 0, lineIndex = 0, progression = 0.0, text = "Intro paragraph."),
                    TextBlock.Paragraph(index = 1, lineIndex = 1, progression = 0.2, text = longText),
                    TextBlock.Paragraph(index = 2, lineIndex = 2, progression = 0.9, text = "Closing paragraph after split."),
                )
            val metrics =
                PageMetrics(
                    widthUnitsPerLine = 24.0,
                    usableHeightPx = 120f,
                    lineHeightPx = 28f,
                    paragraphGapPx = 12f,
                    headingSizeScale = 1.2f,
                    chapterTitleTopMarginLines = 1f,
                    chapterTitleBottomMarginLines = 1f,
                )
            val summary = paginateChapterForIndex(chapterIndex = 0, blocks = blocks, metrics = metrics)
            assertTrue("Expected multi-page chapter", summary.pageCount >= 3)
            assertTrue("Split paragraph chapter summary must be valid", summary.isValid(totalChapters = 5))
        }
}
