package com.linleon.reader.feature.reader.text

import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.ChapterPageSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class FooterPageLabelStateTest {
    @Test
    fun showsSpinnerThenChapterProgressThenGlobalThenFinalExactTotal() {
        var state = BookPageIndexState.empty("k", totalChapters = 3)

        // Current chapter not finished -> local page + spinner
        val s0 = resolvePagedFooterPageState(0, 1, null, state, currentChapterIndex = 1, chapterLocalPageIndex = 2)
        assertEquals("3", s0.label)
        assertEquals(PageIndexIndicator.SPINNER, s0.indicator)

        // Current chapter finished, earlier chapter missing -> local / chapterTotal + progress bar
        state = state.withChapter(ChapterPageSummary(1, pageCount = 5))
        val s1 = resolvePagedFooterPageState(0, 1, null, state, currentChapterIndex = 1, chapterLocalPageIndex = 2)
        assertEquals("3 / 5", s1.label)
        assertEquals(PageIndexIndicator.PROGRESS_BAR, s1.indicator)

        // Earlier chapter finished, last chapter missing -> exact global page (no fake ~total) + progress bar
        state = state.withChapter(ChapterPageSummary(0, pageCount = 4))
        val s2 = resolvePagedFooterPageState(0, 1, null, state, currentChapterIndex = 1, chapterLocalPageIndex = 2)
        assertEquals("7", s2.label)
        assertEquals(PageIndexIndicator.PROGRESS_BAR, s2.indicator)

        // All chapters finished -> exact global / total, no indicator
        state = state.withChapter(ChapterPageSummary(2, pageCount = 6))
        val s3 = resolvePagedFooterPageState(0, 1, null, state, currentChapterIndex = 1, chapterLocalPageIndex = 2)
        assertEquals("7 / 15", s3.label)
        assertEquals(PageIndexIndicator.NONE, s3.indicator)
        assertEquals(1f, s3.indexProgress)
    }
}
