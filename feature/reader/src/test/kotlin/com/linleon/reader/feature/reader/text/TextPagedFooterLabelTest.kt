package com.linleon.reader.feature.reader.text

import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.HeadingSource
import com.linleon.reader.model.TextBookWindow
import com.linleon.reader.model.TocItem
import org.junit.Assert.assertEquals
import org.junit.Test

class TextPagedFooterLabelTest {
    @Test
    fun fullBookUsesExactRenderedPageCountEvenWhenAllPagesShareOneLine() {
        val window = textWindow(startChunk = 0, endChunk = 0, totalChunks = 1)

        assertEquals("3 / 3", pagedTextPageLabel(pageIndex = 2, pageCount = 3, textWindow = window))
    }

    @Test
    fun partialWindowAdvancesByLocalPageIndexAndMarksCountApproximate() {
        val window = textWindow(startChunk = 2, endChunk = 4, totalChunks = 8, startByte = 2_000, endByte = 5_000)

        assertEquals("21 / ~100", pagedTextPageLabel(pageIndex = 0, pageCount = 30, textWindow = window))
        assertEquals("22 / ~100", pagedTextPageLabel(pageIndex = 1, pageCount = 30, textWindow = window))
    }

    @Test
    fun partialWindowPageEstimateDoesNotOverflowForLargeFiles() {
        val window =
            textWindow(
                startChunk = 1,
                endChunk = 1,
                totalChunks = 3,
                startByte = Long.MAX_VALUE - 1,
                endByte = Long.MAX_VALUE,
                fileSizeBytes = Long.MAX_VALUE,
            )

        assertEquals("9223372036854775807 / ~9223372036854775807", pagedTextPageLabel(0, 1, window))
    }

    @Test
    fun footerTitlePrefersTocOverSplitNumberHeading() {
        val tocEntries =
            parseTocLineEntries(
                listOf(
                    TocItem(href = "line:0", title = "Part One: The Cognitive Revolution", level = 0),
                    TocItem(href = "line:10", title = "1: An Animal of No Significance", level = 1),
                ),
            )
        val headings =
            listOf(
                DetectedHeading(lineIndex = 10, text = "1", level = 1, source = HeadingSource.EXPLICIT_MARKDOWN),
                DetectedHeading(lineIndex = 11, text = "An Animal of No Significance", level = 1, source = HeadingSource.EXPLICIT_MARKDOWN),
            )
        assertEquals("1: An Animal of No Significance", resolveFooterChapterTitle(10, tocEntries, headings))
        assertEquals("1: An Animal of No Significance", resolveFooterChapterTitle(25, tocEntries, headings))
    }

    @Test
    fun footerTitleMergesBareNumberHeadingWithFollowingSubtitleWhenNoToc() {
        val headings =
            listOf(
                DetectedHeading(lineIndex = 10, text = "1", level = 1, source = HeadingSource.EXPLICIT_MARKDOWN),
                DetectedHeading(lineIndex = 11, text = "An Animal of No Significance", level = 1, source = HeadingSource.EXPLICIT_MARKDOWN),
            )
        assertEquals("1: An Animal of No Significance", resolveFooterChapterTitle(10, emptyList(), headings))
        assertEquals("An Animal of No Significance", resolveFooterChapterTitle(11, emptyList(), headings))
    }

    @Test
    fun footerTitleFallsBackToHeadingBeforeFirstTocEntry() {
        val tocEntries = parseTocLineEntries(listOf(TocItem(href = "line:50", title = "Chapter 1", level = 0)))
        val headings = listOf(DetectedHeading(lineIndex = 0, text = "Preface", level = 1, source = HeadingSource.EXPLICIT_MARKDOWN))
        assertEquals("Preface", resolveFooterChapterTitle(12, tocEntries, headings))
    }

    @Test
    fun lineChapterProgressionComputesWithinActiveChapterSpan() {
        val tocEntries =
            parseTocLineEntries(
                listOf(
                    TocItem(href = "line:0", title = "Chapter 1", level = 0),
                    TocItem(href = "line:100", title = "Chapter 2", level = 0),
                ),
            )
        assertEquals(0.0, resolveLineChapterProgression(0, tocEntries, emptyList(), totalLines = 200), 1e-6)
        assertEquals(50.0 / 99.0, resolveLineChapterProgression(50, tocEntries, emptyList(), totalLines = 200), 1e-6)
        assertEquals(1.0, resolveLineChapterProgression(99, tocEntries, emptyList(), totalLines = 200), 1e-6)
        assertEquals(0.0, resolveLineChapterProgression(100, tocEntries, emptyList(), totalLines = 200), 1e-6)
        assertEquals(50.0 / 99.0, resolveLineChapterProgression(150, tocEntries, emptyList(), totalLines = 200), 1e-6)
        assertEquals(
            1.0,
            resolveLineChapterProgression(180, tocEntries, emptyList(), totalLines = 200, reachedDocumentEnd = true),
            1e-6,
        )
    }

    @Test
    fun lineChapterProgressionFallsBackToGlobalWhenNoChapters() {
        assertEquals(
            0.42,
            resolveLineChapterProgression(20, emptyList(), emptyList(), totalLines = 100, fallbackProgression = 0.42),
            1e-6,
        )
    }

    @Test
    fun pagedChapterProgressionAlignsToChapterPages() {
        val tocEntries =
            parseTocLineEntries(
                listOf(
                    TocItem(href = "line:0", title = "Chapter 1", level = 0),
                    TocItem(href = "line:60", title = "Chapter 2", level = 0),
                ),
            )
        val pages =
            listOf(
                RenderedPage(blocks = emptyList(), firstLineIndex = 0, charOffsetInLine = 0, progression = 0.0),
                RenderedPage(blocks = emptyList(), firstLineIndex = 20, charOffsetInLine = 0, progression = 0.25),
                RenderedPage(blocks = emptyList(), firstLineIndex = 40, charOffsetInLine = 0, progression = 0.5),
                RenderedPage(blocks = emptyList(), firstLineIndex = 60, charOffsetInLine = 0, progression = 0.75),
                RenderedPage(blocks = emptyList(), firstLineIndex = 80, charOffsetInLine = 0, progression = 1.0),
            )
        assertEquals(
            0.0,
            resolvePagedChapterProgression(0, 0, pages, tocEntries, emptyList(), 100, isWindowed = false, fallbackProgression = 0.0),
            1e-6,
        )
        assertEquals(
            0.5,
            resolvePagedChapterProgression(1, 20, pages, tocEntries, emptyList(), 100, isWindowed = false, fallbackProgression = 0.25),
            1e-6,
        )
        assertEquals(
            1.0,
            resolvePagedChapterProgression(2, 40, pages, tocEntries, emptyList(), 100, isWindowed = false, fallbackProgression = 0.5),
            1e-6,
        )
        assertEquals(
            0.0,
            resolvePagedChapterProgression(3, 60, pages, tocEntries, emptyList(), 100, isWindowed = false, fallbackProgression = 0.75),
            1e-6,
        )
        assertEquals(
            1.0,
            resolvePagedChapterProgression(4, 80, pages, tocEntries, emptyList(), 100, isWindowed = false, fallbackProgression = 1.0),
            1e-6,
        )
    }

    private fun textWindow(
        startChunk: Int,
        endChunk: Int,
        totalChunks: Int,
        startByte: Long = 0,
        endByte: Long = 1_000,
        fileSizeBytes: Long = 10_000,
    ): TextBookWindow =
        TextBookWindow(
            startChunk = startChunk,
            endChunkInclusive = endChunk,
            totalChunks = totalChunks,
            startByteOffset = startByte,
            endByteOffset = endByte,
            fileSizeBytes = fileSizeBytes,
            startLineIndex = 0,
            endLineIndexExclusive = 1,
            totalLines = 1,
            analyzedBook = AnalyzedTextBook(emptyList(), emptyList(), emptyList(), null),
        )
}
