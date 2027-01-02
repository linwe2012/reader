package com.linleon.reader.feature.reader.text

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.IrTextSpan
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextReplacementRule
import com.linleon.reader.model.TextTableCell
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w640dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UnifiedTextLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun splitParagraphAndListItemShareSingleTextLayoutResult() {
        val longParagraph =
            TextBlock.Paragraph(
                index = 1,
                lineIndex = 0,
                progression = 0.0,
                text = (1..24).joinToString(" ") { "paragraphWord$it" },
                spans = listOf(IrTextSpan(0, 14, IrInlineStyle(flags = IrInlineStyle.FLAG_BOLD))),
            )
        val longListItem =
            TextBlock.ListItem(
                index = 2,
                lineIndex = 1,
                progression = 0.5,
                marker = "1.",
                text = (1..20).joinToString(" ") { "listWord$it" },
            )
        val metrics = PageMetrics(18.0, 90f, 24f, 0f, 1f, 0f, 0f, 16f, 220f, 1f)
        lateinit var pages: List<RenderedPage>
        compose.setContent {
            val tm = rememberTextMeasurer()
            val measurer =
                remember(tm) {
                    ParagraphTextMeasurer(
                        textMeasurer = tm,
                        bodyStyle = TextStyle(color = Color.Black, fontSize = 16.sp, lineHeight = 24.sp),
                        baseFontSizeSp = 16f,
                        contentWidthPx = 220,
                        respectPublisherStyles = true,
                        headingBold = true,
                        headingSizeScale = 1f,
                        chapterTitleTopMarginLines = 0f,
                        chapterTitleBottomMarginLines = 0f,
                        textColor = Color.Black,
                        accentColor = Color.DarkGray,
                        codeBg = Color.LightGray,
                    )
                }
            pages =
                remember(measurer) {
                    runBlocking {
                        paginateBlocksForViewport(
                            blocks = listOf(longParagraph, longListItem),
                            metrics = metrics,
                            paragraphMeasurer = measurer,
                        )
                    }
                }
        }
        compose.waitForIdle()
        val pSlices =
            pages.flatMap { page ->
                page.blocks.filterIsInstance<TextBlock.Paragraph>().mapNotNull { page.blockSlices[it.index] }
            }
        assertTrue("Paragraph should split into multiple slices", pSlices.size >= 2)
        assertSame(pSlices.first().layout, pSlices[1].layout)
        assertTrue(pSlices.first().startLine == 0)
        assertEquals(pSlices.first().endLineExclusive, pSlices[1].startLine)

        val lSlices =
            pages.flatMap { page ->
                page.blocks.filterIsInstance<TextBlock.ListItem>().mapNotNull { page.blockSlices[it.index] }
            }
        assertTrue("ListItem should split into multiple slices", lSlices.size >= 2)
        assertSame(lSlices.first().layout, lSlices[1].layout)
        assertEquals(lSlices.first().endLineExclusive, lSlices[1].startLine)
    }

    @Test
    fun replacementRulesPaginateWithSharedLayoutAndMapSourceOffsets() {
        val source = "foo " + (1..24).joinToString(" ") { "word$it" }
        val rules =
            listOf(
                TextReplacementRule(
                    id = "r1",
                    name = "Expand foo",
                    pattern = "foo",
                    replacement = "extremely_long_replacement_phrase",
                    isRegex = false,
                    enabled = true,
                ),
            )
        val mapping =
            buildDisplayTextMapping(
                sourceText = source,
                spans = listOf(IrTextSpan(4, 9, IrInlineStyle(flags = IrInlineStyle.FLAG_BOLD))),
                textReplacementRules = rules,
                chineseScriptMode = ChineseScriptMode.ORIGINAL,
            )
        assertTrue(mapping.displayText.startsWith("extremely_long_replacement_phrase "))
        assertEquals(4, mapping.displayToSource[mapping.remappedSpans.single().start])
        assertEquals(9, mapping.displayToSource[mapping.remappedSpans.single().end])

        val block = TextBlock.Paragraph(1, 0, 0.0, source)
        val metrics = PageMetrics(18.0, 96f, 24f, 0f, 1f, 0f, 0f, 16f, 200f, 1f)
        lateinit var pages: List<RenderedPage>
        compose.setContent {
            val tm = rememberTextMeasurer()
            val measurer =
                remember(tm) {
                    ParagraphTextMeasurer(
                        textMeasurer = tm,
                        bodyStyle = TextStyle(color = Color.Black, fontSize = 16.sp, lineHeight = 24.sp),
                        baseFontSizeSp = 16f,
                        contentWidthPx = 200,
                        respectPublisherStyles = true,
                        headingBold = true,
                        headingSizeScale = 1f,
                        chapterTitleTopMarginLines = 0f,
                        chapterTitleBottomMarginLines = 0f,
                        textReplacementRules = rules,
                        textColor = Color.Black,
                    )
                }
            assertNotNull(
                measurer.measureOtherTextBlockHeightPx(
                    TextBlock.Heading(2, 1, 0.5, 1, "foo heading", com.linleon.reader.model.HeadingSource.EXPLICIT_MARKDOWN),
                    metrics,
                ),
            )
            pages =
                remember(measurer) {
                    runBlocking {
                        paginateBlocksForViewport(listOf(block), metrics, paragraphMeasurer = measurer)
                    }
                }
        }
        compose.waitForIdle()
        assertTrue(pages.size >= 2)
        val firstSlice =
            pages
                .first()
                .blockSlices.values
                .single()
        assertNotNull(firstSlice)
        assertEquals(0, pages.first().charOffsetInLine)
        assertTrue(pages[1].charOffsetInLine > 0)
        assertTrue(pages[1].charOffsetInLine <= source.length)
        val reconstructed =
            pages.flatMap { it.blocks }.filterIsInstance<TextBlock.Paragraph>().joinToString("") { it.text }
        assertEquals(source, reconstructed)
    }

    @Test
    fun wrappedCodeBlockSplitsSingleLongLineAcrossPages() {
        val longLine = "val longIdentifier = \"" + "abcdefghij".repeat(30) + "\""
        val codeBlock = TextBlock.CodeBlock(5, 0, 0.0, "kotlin", longLine)
        val metrics = PageMetrics(20.0, 96f, 24f, 0f, 1f, 0f, 0f, 16f, 180f, 1f)
        lateinit var wrappedPages: List<RenderedPage>
        lateinit var unwrappedPages: List<RenderedPage>
        compose.setContent {
            val tm = rememberTextMeasurer()
            val wrapped =
                remember(tm) {
                    ParagraphTextMeasurer(
                        textMeasurer = tm,
                        bodyStyle = TextStyle(color = Color.Black, fontSize = 16.sp, lineHeight = 24.sp),
                        baseFontSizeSp = 16f,
                        contentWidthPx = 180,
                        respectPublisherStyles = true,
                        headingBold = true,
                        headingSizeScale = 1f,
                        chapterTitleTopMarginLines = 0f,
                        chapterTitleBottomMarginLines = 0f,
                        wrapCodeBlocks = true,
                        densityFactor = 1f,
                        textColor = Color.Black,
                    )
                }
            val unwrapped =
                remember(tm) {
                    ParagraphTextMeasurer(
                        textMeasurer = tm,
                        bodyStyle = TextStyle(color = Color.Black, fontSize = 16.sp, lineHeight = 24.sp),
                        baseFontSizeSp = 16f,
                        contentWidthPx = 180,
                        respectPublisherStyles = true,
                        headingBold = true,
                        headingSizeScale = 1f,
                        chapterTitleTopMarginLines = 0f,
                        chapterTitleBottomMarginLines = 0f,
                        wrapCodeBlocks = false,
                        densityFactor = 1f,
                        textColor = Color.Black,
                    )
                }
            wrappedPages =
                remember(wrapped) {
                    runBlocking { paginateBlocksForViewport(listOf(codeBlock), metrics, paragraphMeasurer = wrapped) }
                }
            unwrappedPages =
                remember(unwrapped) {
                    runBlocking { paginateBlocksForViewport(listOf(codeBlock), metrics, paragraphMeasurer = unwrapped) }
                }
        }
        compose.waitForIdle()
        assertTrue("Wrapped code block should split into multiple pages", wrappedPages.size > 1)
        assertEquals(1, unwrappedPages.size)
        val joined = wrappedPages.joinToString("") { (it.blocks.single() as TextBlock.CodeBlock).code }
        assertEquals(longLine, joined)
    }

    @Test
    fun tableStickyHeaderRepeatsWithoutDuplicatingBodyRows() {
        val header = listOf("Col A", "Col B")
        val body = (1..10).map { listOf("Item $it", "Val $it") }
        val rows = listOf(header) + body
        val rich = rows.mapIndexed { idx, row -> row.map { TextTableCell(it, isHeader = idx == 0) } }
        val table = TextBlock.Table(index = 3, lineIndex = 0, progression = 0.0, rows = rows, richRows = rich, hasExplicitHeader = true)
        val metrics = PageMetrics(24.0, 120f, 20f, 0f, 1f, 0f, 0f, 16f, 360f, 1f)
        val pages = runBlocking { paginateBlocksForViewport(listOf(table), metrics) }
        assertTrue(pages.size > 1)
        val allBodyRows =
            pages
                .flatMap { it.blocks }
                .filterIsInstance<TextBlock.Table>()
                .flatMap { it.rows }
        assertEquals(rows, allBodyRows)
        val secondPageTable = pages[1].blocks.single() as TextBlock.Table
        val repeated = pages[1].repeatedTableHeaders[secondPageTable.index].orEmpty()
        assertEquals(1, repeated.size)
        assertEquals(header, repeated.single().map { it.text })
    }

    @Test
    fun tableGridLayoutHandlesColSpanAndRowSpanWithoutOverlap() {
        val rows =
            listOf(
                listOf(TextTableCell("Banner", isHeader = true)),
                listOf(TextTableCell("Side"), TextTableCell("R1C1"), TextTableCell("R1C2")),
                listOf(TextTableCell("R2C1"), TextTableCell("R2C2")),
            )
        val spans =
            mapOf(
                (0 to 0) to TableCellSpan(colSpan = 3, rowSpan = 1),
                (1 to 0) to TableCellSpan(colSpan = 1, rowSpan = 2),
            )
        val grid =
            buildTableGridLayout(
                rows = rows,
                isHeaderAt = { _, cell -> cell.isHeader },
                spanOf = { r, c, _ -> spans[r to c] ?: TableCellSpan() },
            )
        assertTrue(grid.hasSpans)
        assertEquals(3, grid.rowCount)
        assertEquals(3, grid.columnCount)
        assertEquals(6, grid.cells.size)
        // Row 2 cells must shift right past the rowspan cell at column 0.
        val r2c1 = grid.cells.first { it.cell.text == "R2C1" }
        val r2c2 = grid.cells.first { it.cell.text == "R2C2" }
        assertEquals(1, r2c1.gridCol)
        assertEquals(2, r2c2.gridCol)
        // Multi-column banner cell distributes width deficit evenly across 3 columns.
        val widths =
            resolveTableColumnWidthsFromNatural(
                grid = grid,
                naturalCellWidthPx = { placed -> if (placed.cell.text == "Banner") 276 else 20 },
                density = 1f,
                minColDp = 56f,
                maxColDp = 220f,
                cellPadHorizontalDp = 24f,
            )
        assertEquals(100f, widths[0], 0.01f)
        assertEquals(100f, widths[1], 0.01f)
        assertEquals(100f, widths[2], 0.01f)
    }

    @Test
    fun exactTextPageMaxHeightPxMatchesForegroundFormula() {
        val contentHeightPx = 1000f
        val lineHeightPx = 42f
        val density = 3f
        val usableFooter = textPageContentHeightPx(contentHeightPx, lineHeightPx, footerVisible = true)
        assertEquals(
            contentHeightPx - 6f * density,
            exactTextPageMaxHeightPx(usableFooter, lineHeightPx, density, footerVisible = true),
            0.01f,
        )
        val usableNoFooter = textPageContentHeightPx(contentHeightPx, lineHeightPx, footerVisible = false)
        assertEquals(
            contentHeightPx - 6f * density,
            exactTextPageMaxHeightPx(usableNoFooter, lineHeightPx, density, footerVisible = false),
            0.01f,
        )
    }
}
