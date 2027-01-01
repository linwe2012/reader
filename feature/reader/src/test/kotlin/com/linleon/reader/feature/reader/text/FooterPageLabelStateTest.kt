package com.linleon.reader.feature.reader.text

import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.ChapterPageSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class FooterPageLabelStateTest {
    @Test
    fun showsDeterminateCircularProgressUntilCompleteOrStopped() {
        var state = BookPageIndexState.empty("k", totalChapters = 3)

        // Current chapter not finished -> local page + compact circular progress ring (0/3)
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

        // Earlier finished, last missing -> exact global page + ring (2/3)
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
        assertEquals("7", s2.label)
        assertEquals(PageIndexIndicator.CIRCULAR_PROGRESS, s2.indicator)
        assertEquals(2f / 3f, s2.indexProgress, 0.001f)

        // Worker stopped with 1 skipped chapter -> hide ring cleanly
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
        assertEquals("7", sStopped.label)
        assertEquals(PageIndexIndicator.NONE, sStopped.indicator)

        // All chapters finished -> exact global / total, no ring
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
}
