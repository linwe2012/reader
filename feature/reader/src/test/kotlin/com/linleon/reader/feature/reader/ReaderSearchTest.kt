package com.linleon.reader.feature.reader

import com.linleon.reader.feature.reader.text.TextReaderNavigatorController
import com.linleon.reader.feature.reader.text.resolveTextBlockIndexForAnchor
import com.linleon.reader.feature.reader.text.textBlockCharacterOffsets
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.FileSeekableTextSource
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.HeadingSource
import com.linleon.reader.model.IndexedTextBookSession
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBookAnalyzer
import com.linleon.reader.model.TextBookIndexer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderSearchTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun markdownSearchSpansDisplaySplitsOnlyWithinOneParagraph() {
        val prefix = "文".repeat(1197)
        val book =
            TextBookAnalyzer.analyze(
                "# Intro\n\n${prefix}Marker endMar\n\nker",
                BookFormat.MARKDOWN,
                "split.md",
                HeadingRuleConfig(BookId("split")),
            )
        assertEquals(2, book.blocks.count { it.lineIndex == 2 })
        val hit = ReaderTextSearch.search(book, "marker").single()
        assertEquals(2, hit.lineIndex)
        assertEquals(prefix.length, hit.charOffsetInLine)
        assertEquals("Marker", hit.snippet.substring(hit.matchStart, hit.matchEnd))

        val offsets = textBlockCharacterOffsets(book.blocks)
        val destinations = mutableListOf<Pair<Int, Int>>()
        val navigator = TextReaderNavigatorController()
        navigator.jumpToLine = { line, offset, _ ->
            destinations += resolveTextBlockIndexForAnchor(book.blocks, line, offset, offsets) to offset
        }
        navigator.goToSearchMatch(hit)
        navigator.goToSearchMatch(ReaderTextSearch.search(book, "ker end").single())
        assertEquals(listOf(1 to 1197, 2 to 1200), destinations)
    }

    @Test
    fun fallbackSearchStopsWhenQueryIsCancelled() {
        var reads = 0
        val blocks =
            object : AbstractList<TextBlock>() {
                override val size = 10_000

                override fun get(index: Int): TextBlock {
                    reads++
                    val text = if (index == size - 1) "marker" else "body"
                    return TextBlock.Paragraph(index = index, lineIndex = index, progression = 0.0, text = text)
                }
            }
        val book = AnalyzedTextBook(blocks = blocks, tocItems = emptyList(), headings = emptyList(), suggestedTitle = "Test")
        val matches = ReaderTextSearch.search(book, "marker", totalLines = blocks.size, isCancelled = { reads >= 100 })
        assertEquals(100, reads)
        assertTrue(matches.isEmpty())
    }

    @Test
    fun replacingQueryImmediatelyRemovesSelectableHits() {
        val previous =
            ReaderUiState(
                searchQuery = "alpha",
                searchMatches = listOf(TextSearchMatch(42, "alpha", "Chapter", 0.5)),
                searchHasMore = true,
            )
        val pending = previous.withSearchQuery("beta")
        assertEquals("beta", pending.searchQuery)
        assertTrue(pending.isSearching)
        assertTrue(pending.searchMatches.isEmpty())
        assertFalse(pending.searchHasMore)
        for (query in listOf("a", "")) {
            val cleared = previous.withSearchQuery(query)
            assertFalse(cleared.isSearching)
            assertTrue(cleared.searchMatches.isEmpty())
            assertFalse(cleared.searchHasMore)
        }
    }

    @Test
    fun fallbackSearchPreservesSplitLineOffsetsAndUnicodeContext() {
        val context = "𠮷" + "文".repeat(35)
        val second = context + "Marker" + "文".repeat(35) + "𠮷"
        val book =
            AnalyzedTextBook(
                blocks =
                    listOf(
                        TextBlock.Paragraph(index = 0, lineIndex = 5, progression = 0.1, text = "  marker"),
                        TextBlock.Paragraph(index = 1, lineIndex = 5, progression = 0.1, text = second),
                        TextBlock.Paragraph(index = 2, lineIndex = 6, progression = 0.2, text = " marker"),
                    ),
                tocItems = emptyList(),
                headings = emptyList(),
                suggestedTitle = "Test",
            )
        val matches = ReaderTextSearch.search(book, "marker")
        assertEquals(listOf(2, 45, 1), matches.map { it.charOffsetInLine })
        val hit = matches[1]
        assertEquals(second, hit.snippet)
        assertEquals("Marker", hit.snippet.substring(hit.matchStart, hit.matchEnd))
    }

    @Test
    fun repeatedIndexedMatchesNavigateToDistinctOffsetsInOneLine() {
        val file = tempFolder.newFile("matches.txt")
        val line = "  Marker" + "文".repeat(1300) + "𠮷marker"
        file.writeText("Intro\n$line")
        val destinations = mutableListOf<Pair<Int, Int>>()
        val navigator = TextReaderNavigatorController()
        navigator.jumpToLine = { lineIndex, offset, _ -> destinations += lineIndex to offset }
        FileSeekableTextSource(file).use { source ->
            val config = HeadingRuleConfig(BookId("matches"), preset = HeadingPreset.OFF)
            val index = TextBookIndexer.buildIndex(source, file.name, config)
            IndexedTextBookSession(source, index).searchAll("marker").forEach { hit ->
                navigator.goToSearchMatch(hit.toSearchMatch())
            }
        }
        assertEquals(listOf(1 to 2, 1 to 1310), destinations)
    }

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
        val originLocator = LocatorData(href = "line:42", position = 1473, type = "text/plain", title = "Chapter 2", progression = 0.25)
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

        val navigator = TextReaderNavigatorController()
        var destination: Pair<Int, Int>? = null
        var progress: Double? = null
        navigator.jumpToLine = { line, offset, _ -> destination = line to offset }
        navigator.jumpToProgression = { progress = it }
        val origin = requireNotNull(afterClose.anchor)
        navigator.returnToSearchOrigin(origin)
        assertEquals(42 to 1473, destination)
        assertNull(progress)
        navigator.returnToSearchOrigin(origin.copy(locator = originLocator.copy(href = "chapter")))
        assertEquals(0.25, progress ?: 0.0, 1e-6)

        // Returning or dismissing clears the anchor.
        val cleared = afterClose.clear()
        assertFalse(cleared.canReturn)
        assertNull(cleared.anchor)
    }

    @Test
    fun irSearchLocationPrefersTocChapterAndSectionOverBookTitle() {
        val (chapter, section) =
            com.linleon.reader.feature.reader.ir.resolveIrSearchChapterAndSection(
                rawChapterTitle = "Science of Strength Training",
                rawSectionHeading = "ECCENTRIC CONTRACTION",
                tocTitle = "Human Physiology",
                bookTitle = "Science of Strength Training",
            )
        assertEquals("Human Physiology", chapter)
        assertEquals("ECCENTRIC CONTRACTION", section)
        assertEquals(
            "Human Physiology › ECCENTRIC CONTRACTION",
            com.linleon.reader.feature.reader.ir
                .formatSearchLocationTitle(chapter, section),
        )
    }

    @Test
    fun irSearchLocationFallsBackToSectionWhenTocMissingAndChapterMirrorsBookTitle() {
        val (chapter, section) =
            com.linleon.reader.feature.reader.ir.resolveIrSearchChapterAndSection(
                rawChapterTitle = "Science of Strength Training",
                rawSectionHeading = "ECCENTRIC CONTRACTION",
                tocTitle = null,
                bookTitle = "Science of Strength Training",
            )
        assertEquals("", chapter)
        assertEquals("ECCENTRIC CONTRACTION", section)
        assertEquals(
            "ECCENTRIC CONTRACTION",
            com.linleon.reader.feature.reader.ir
                .formatSearchLocationTitle(chapter, section),
        )
    }

    @Test
    fun irSearchLocationAvoidsDuplicatingIdenticalChapterAndSection() {
        val (chapter, section) =
            com.linleon.reader.feature.reader.ir.resolveIrSearchChapterAndSection(
                rawChapterTitle = "Chapter 1",
                rawSectionHeading = "chapter 1",
                tocTitle = "Chapter 1",
                bookTitle = "My Book",
            )
        assertEquals("Chapter 1", chapter)
        assertEquals("", section)
        assertEquals(
            "Chapter 1",
            com.linleon.reader.feature.reader.ir
                .formatSearchLocationTitle(chapter, section),
        )
    }
}
