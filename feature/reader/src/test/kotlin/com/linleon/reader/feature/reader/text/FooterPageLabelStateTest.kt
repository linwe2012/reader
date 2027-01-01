package com.linleon.reader.feature.reader.text

import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.ChapterPageSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class FooterPageLabelStateTest {
    @Test
    fun showsUnifiedChapterProgressBarAndCountUntilComplete() {
        var state = BookPageIndexState.empty("k", totalChapters = 3)

        // Current chapter not finished -> local page + unified chapter bar (0/3), never a bare spinner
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
        assertEquals(PageIndexIndicator.PROGRESS_BAR, s0.indicator)
        assertEquals("0/3", s0.indexCountLabel)

        // Current chapter finished, earlier chapter missing -> local / chapterTotal + bar (1/3)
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
        assertEquals(PageIndexIndicator.PROGRESS_BAR, s1.indicator)
        assertEquals("1/3", s1.indexCountLabel)

        // Earlier chapter finished, last chapter missing -> exact global page (no fake ~total) + bar (2/3)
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
        assertEquals(PageIndexIndicator.PROGRESS_BAR, s2.indicator)
        assertEquals("2/3", s2.indexCountLabel)

        // Worker stopped with 1 skipped chapter -> hide progress bar instead of spinning forever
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
        assertEquals("", sStopped.indexCountLabel)

        // All chapters finished -> exact global / total, no bar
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
        assertEquals("", s3.indexCountLabel)
        assertEquals(1f, s3.indexProgress)
    }
}
