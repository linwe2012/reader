package com.linleon.reader.feature.reader

import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.HeadingSource
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderSearchTest {
    @Test
    fun isQueryReadyAcceptsSingleCjkCharAndRequiresTwoAsciiChars() {
        assertFalse(ReaderTextSearch.isQueryReady(""))
        assertFalse(ReaderTextSearch.isQueryReady("   "))
        assertFalse(ReaderTextSearch.isQueryReady("a"))
        assertTrue(ReaderTextSearch.isQueryReady("ab"))
        assertTrue(ReaderTextSearch.isQueryReady("棋"))
        assertTrue(ReaderTextSearch.isQueryReady(" 棋 "))
    }

    @Test
    fun readerTextSearchHighlightsExactSnippetRangeAndFindsSingleCjkChar() {
        val book =
            AnalyzedTextBook(
                blocks =
                    listOf(
                        TextBlock.Heading(
                            index = 0,
                            lineIndex = 0,
                            progression = 0.0,
                            level = 2,
                            text = "第1章 开局",
                            source = HeadingSource.PATTERN,
                        ),
                        TextBlock.Paragraph(index = 1, lineIndex = 1, progression = 0.5, text = "   崔泽在这盘棋里落子如飞，局势十分胶着。"),
                    ),
                tocItems = emptyList(),
                headings = listOf(DetectedHeading(lineIndex = 0, text = "第1章 开局", level = 2)),
                suggestedTitle = "Test",
            )

        val hits = ReaderTextSearch.search(book, "崔泽", totalLines = 10)
        assertEquals(1, hits.size)
        val hit = hits.first()
        assertEquals("第1章 开局", hit.chapterTitle)
        assertEquals("崔泽", hit.snippet.substring(hit.matchStart, hit.matchEnd))

        val singleCjk = ReaderTextSearch.search(book, "棋", totalLines = 10)
        assertEquals(1, singleCjk.size)
        assertEquals("棋", singleCjk.first().snippet.substring(singleCjk.first().matchStart, singleCjk.first().matchEnd))
    }

    @Test
    fun searchReturnStatePreservesOriginalPreSearchLocationAcrossMultipleJumps() {
        val originLocator = LocatorData(href = "line:42", type = "text/plain", title = "Chapter 2", progression = 0.25)
        val jump1Locator = LocatorData(href = "line:300", type = "text/plain", title = "Chapter 10", progression = 0.60)
        val jump2Locator = LocatorData(href = "line:510", type = "text/plain", title = "Chapter 18", progression = 0.85)

        // Opening search captures origin, but before jumping canReturn is false.
        var state = SearchReturnState().captureOriginIfAbsent(originLocator, "Chapter 2", 0.25)
        assertFalse(state.canReturn)
        assertEquals(originLocator, state.anchor?.locator)

        // Closing without jumping clears the anchor cleanly.
        val closedWithoutJump = state.onSearchClosed()
        assertNull(closedWithoutJump.anchor)
        assertFalse(closedWithoutJump.canReturn)

        // First jump activates canReturn and locks in the original pre-search location.
        state = state.onSearchJump(originLocator, "Chapter 2", 0.25)
        assertTrue(state.canReturn)
        assertEquals(originLocator, state.anchor?.locator)

        // Subsequent jumps (even after changing search query) MUST NOT overwrite the original location.
        state = state.onSearchJump(jump1Locator, "Chapter 10", 0.60)
        state = state.onSearchJump(jump2Locator, "Chapter 18", 0.85)
        assertTrue(state.canReturn)
        assertEquals(originLocator, state.anchor?.locator)
        assertEquals("Chapter 2", state.anchor?.chapterTitle)
        assertEquals(0.25, state.anchor?.progression ?: 0.0, 1e-6)

        // Closing search after jumping preserves the return anchor so user can still jump back while reading.
        val afterClose = state.onSearchClosed()
        assertTrue(afterClose.canReturn)
        assertEquals(originLocator, afterClose.anchor?.locator)

        // Returning or dismissing clears the anchor.
        val cleared = afterClose.clear()
        assertFalse(cleared.canReturn)
        assertNull(cleared.anchor)
    }
}
