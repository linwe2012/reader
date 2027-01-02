package com.linleon.reader.feature.reader.pagination

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasuredPagePackerTest {
    private fun linesOf(
        count: Int,
        lineHeight: Float = 48f,
    ): List<MeasuredLineBox> =
        List(count) { idx ->
            MeasuredLineBox(
                startChar = idx * 10,
                endChar = (idx + 1) * 10,
                topPx = idx * lineHeight,
                baselinePx = idx * lineHeight + 36f,
                bottomPx = (idx + 1) * lineHeight,
            )
        }

    @Test
    fun packsExactLinePrefixFor230PxRemainingHeight() {
        // Phase 3 exit check: line bottoms at 48, 96, 144, 192, 240 with 230 px available -> 4 lines fit.
        val block =
            MeasuredBlockInput(
                chapterIndex = 0,
                blockIndex = 0,
                kind = MeasuredBlockKind.PROSE,
                lines = linesOf(count = 5, lineHeight = 48f),
                orphanLines = 1,
                widowLines = 1,
            )
        val pages = MeasuredPagePacker.pack(listOf(block), availableHeightPx = 230f)
        assertEquals(2, pages.size)
        assertEquals(4, pages[0].fragments.single().lineCount)
        assertEquals(PageBreakReason.NEXT_LINE_TOO_TALL, pages[0].breakReason)
        assertEquals(1, pages[1].fragments.single().lineCount)
        assertEquals(PageBreakReason.CHAPTER_END, pages[1].breakReason)
        assertEquals(40, pages[0].endAnchorExclusive.charOffset)
        assertEquals(40, pages[1].startAnchor.charOffset)
    }

    @Test
    fun collapsesConsecutiveHardBreaksWithoutBlankPages() {
        val blocks =
            listOf(
                MeasuredBlockInput(0, 0, MeasuredBlockKind.HARD_BREAK),
                MeasuredBlockInput(0, 1, MeasuredBlockKind.PROSE, lines = linesOf(2)),
                MeasuredBlockInput(0, 2, MeasuredBlockKind.HARD_BREAK),
                MeasuredBlockInput(0, 3, MeasuredBlockKind.HARD_BREAK),
                MeasuredBlockInput(0, 4, MeasuredBlockKind.PROSE, lines = linesOf(2)),
                MeasuredBlockInput(0, 5, MeasuredBlockKind.HARD_BREAK),
            )
        val pages = MeasuredPagePacker.pack(blocks, availableHeightPx = 400f)
        assertEquals(2, pages.size)
        assertEquals(PageBreakReason.EXPLICIT_BREAK, pages[0].breakReason)
        assertEquals(PageBreakReason.EXPLICIT_BREAK, pages[1].breakReason)
    }

    @Test
    fun movesFigureOnePixelTooTallToNextPageAndFallsBackIfOversized() {
        val prose = MeasuredBlockInput(0, 0, MeasuredBlockKind.PROSE, lines = linesOf(2, lineHeight = 50f))
        val figure = MeasuredBlockInput(0, 1, MeasuredBlockKind.FIGURE, fixedHeightPx = 101f)
        val pages = MeasuredPagePacker.pack(listOf(prose, figure), availableHeightPx = 200f)
        assertEquals(2, pages.size)
        assertEquals(PageBreakReason.INDIVISIBLE_FIGURE, pages[0].breakReason)
        assertEquals(1, pages[1].fragments.single().blockIndex)

        val giantFigure = MeasuredBlockInput(0, 0, MeasuredBlockKind.FIGURE, fixedHeightPx = 350f)
        val giantPages = MeasuredPagePacker.pack(listOf(giantFigure), availableHeightPx = 200f)
        assertEquals(1, giantPages.size)
        assertEquals(PageBreakReason.OVERSIZED_ITEM, giantPages[0].breakReason)
    }

    @Test
    fun keepsHeadingWithNextBlockWhenFeasible() {
        val filler = MeasuredBlockInput(0, 0, MeasuredBlockKind.PROSE, lines = linesOf(3, lineHeight = 50f))
        val heading = MeasuredBlockInput(0, 1, MeasuredBlockKind.HEADING, lines = linesOf(1, lineHeight = 40f), keepWithNext = true)
        val body = MeasuredBlockInput(0, 2, MeasuredBlockKind.PROSE, lines = linesOf(2, lineHeight = 40f))
        // Available 200px: filler uses 150px, heading alone fits (40px), heading+first body line (80px) does not!
        val pages = MeasuredPagePacker.pack(listOf(filler, heading, body), availableHeightPx = 200f)
        assertEquals(2, pages.size)
        assertEquals(PageBreakReason.HEADING_KEEP_WITH_NEXT, pages[0].breakReason)
        assertEquals(listOf(1, 2), pages[1].fragments.map { it.blockIndex })
    }

    @Test
    fun widowRulePullsLineBackToAvoidSingleTrailingLine() {
        val block =
            MeasuredBlockInput(
                chapterIndex = 0,
                blockIndex = 0,
                kind = MeasuredBlockKind.PROSE,
                lines = linesOf(6, lineHeight = 40f),
                orphanLines = 2,
                widowLines = 2,
            )
        // Available 200px fits 5 lines, leaving 1 widow -> pull 1 line back so split is 4 + 2.
        val pages = MeasuredPagePacker.pack(listOf(block), availableHeightPx = 200f)
        assertEquals(2, pages.size)
        assertEquals(4, pages[0].fragments.single().lineCount)
        assertEquals(2, pages[1].fragments.single().lineCount)
        assertTrue(pages[0].endAnchorExclusive.isAtOrBefore(pages[1].startAnchor))
    }

    @Test
    fun tailExtraPxPreventsBottomDescenderOverflow() {
        // 4 lines at 48px bottom = 192px; with 10px tailExtra only 3 lines fit inside 200px.
        val lines = linesOf(count = 4, lineHeight = 48f)
        assertEquals(4, MeasuredPagePacker.fittingLineCount(lines, startLine = 0, availableHeightPx = 200f, tailExtraPx = 0f))
        assertEquals(3, MeasuredPagePacker.fittingLineCount(lines, startLine = 0, availableHeightPx = 200f, tailExtraPx = 10f))

        val block =
            MeasuredBlockInput(
                chapterIndex = 0,
                blockIndex = 0,
                kind = MeasuredBlockKind.PROSE,
                lines = lines,
                orphanLines = 1,
                widowLines = 1,
                tailExtraPx = 10f,
            )
        val pages = MeasuredPagePacker.pack(listOf(block), availableHeightPx = 200f)
        assertEquals(2, pages.size)
        assertEquals(3, pages[0].fragments.single().lineCount)
        assertEquals(1, pages[1].fragments.single().lineCount)
        assertEquals(154f, pages[0].usedHeightPx, 0.01f)
        assertEquals(58f, pages[1].usedHeightPx, 0.01f)
    }
}
