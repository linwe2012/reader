package com.linleon.reader.feature.reader.pagination

import com.linleon.reader.feature.reader.text.PageMetrics
import com.linleon.reader.feature.reader.text.isTableCellHeader
import com.linleon.reader.feature.reader.text.paginateBlocksForViewport
import com.linleon.reader.feature.reader.text.paginateChapterForIndex
import com.linleon.reader.feature.reader.text.resolvePageForAnchor
import com.linleon.reader.feature.reader.text.sliceTableRows
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextTableCell
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TableCodePaginationTest {
    private val metrics = PageMetrics(24.0, 100f, 20f, 0f, 1f, 0f, 0f, 16f, 360f, 1f)

    @Test
    fun codeChunksKeepSourceOffsetsAndRoundTrip() =
        runBlocking {
            val code = (1..15).joinToString("\n") { "line $it 😀" }
            val blocks = listOf(TextBlock.CodeBlock(7, 3, 0.0, "kotlin", code))
            val pages = paginateBlocksForViewport(blocks, metrics)
            assertTrue(pages.size > 1)
            val chunks = pages.map { (it.blocks.single() as TextBlock.CodeBlock).code }
            assertEquals(code, chunks.joinToString("\n"))
            var offset = 0
            pages.forEachIndexed { index, page ->
                assertEquals(offset, page.charOffsetInLine)
                assertEquals(index, resolvePageForAnchor(pages, 3, offset))
                offset += chunks[index].length + 1
            }
            val index = paginateChapterForIndex(0, blocks, metrics)
            assertEquals(pages.map { it.charOffsetInLine }, index.pageStarts.map { it.charOffset })
        }

    @Test
    fun tableChunksKeepSourceOffsetsAndRichCells() =
        runBlocking {
            val rows = (1..12).map { listOf("row $it", "value $it") }
            val rich = rows.mapIndexed { i, row -> row.map { TextTableCell(it, isHeader = i == 0) } }
            val blocks = listOf(TextBlock.Table(8, 4, 0.0, rows, rich))
            val pages = paginateBlocksForViewport(blocks, metrics)
            assertTrue(pages.size > 1)
            val chunks = pages.map { it.blocks.single() as TextBlock.Table }
            assertEquals(rows, chunks.flatMap { it.rows })
            assertEquals(rich, chunks.flatMap { it.richRows })
            var offset = 0
            pages.forEachIndexed { index, page ->
                assertEquals(offset, page.charOffsetInLine)
                assertEquals(index, resolvePageForAnchor(pages, 4, offset))
                offset += chunks[index].rows.sumOf { row -> row.sumOf { it.length } }
            }
            val index = paginateChapterForIndex(0, blocks, metrics)
            assertEquals(pages.map { it.charOffsetInLine }, index.pageStarts.map { it.charOffset })
        }

    @Test
    fun continuationRowsKeepOriginalHeaderClassification() {
        val rows = listOf(listOf("heading"), listOf("body"), listOf("more"))
        val implicit = TextBlock.Table(1, 0, 0.0, rows)
        val first = sliceTableRows(implicit, 0, 1, 0)
        val later = sliceTableRows(implicit, 1, 3, 1)
        assertTrue(isTableCellHeader(first, 0, 1, first.richRows[0][0]))
        assertTrue(later.richRows.none { row -> row.any { it.isHeader } })
        val explicit =
            implicit.copy(
                richRows = rows.mapIndexed { index, row -> row.map { TextTableCell(it, isHeader = index == 2) } },
                hasExplicitHeader = true,
            )
        val explicitSlice = sliceTableRows(explicit, 1, 3, 1)
        assertEquals(explicit.richRows.drop(1), explicitSlice.richRows)
        assertEquals(true, explicitSlice.hasExplicitHeader)
    }

    @Test
    fun wrappedTableCellsConsumeAdditionalPageHeight() =
        runBlocking {
            val rows = List(6) { listOf("a ".repeat(75)) }
            val pages = paginateBlocksForViewport(listOf(TextBlock.Table(1, 0, 0.0, rows)), metrics)
            assertEquals(rows, pages.flatMap { (it.blocks.single() as TextBlock.Table).rows })
            assertTrue(pages.size >= rows.size)
        }
}
