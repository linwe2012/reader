package com.linleon.reader.feature.reader.pagination

import com.linleon.reader.feature.reader.text.PageMetrics
import com.linleon.reader.feature.reader.text.paginateBlocksForViewport
import com.linleon.reader.feature.reader.text.paginateChapterForIndex
import com.linleon.reader.feature.reader.text.resolvePageForAnchor
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.IrTextSpan
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListContinuationTest {
    @Test
    fun numberedAndBulletedItemsRetainTextStylesAndAnchors() =
        runTest {
            val text = (1..8).joinToString("\n") { "Line $it 😀" }
            val boldStart = text.indexOf("Line 4")
            val bold = IrTextSpan(boldStart, boldStart + 6, IrInlineStyle(flags = IrInlineStyle.FLAG_BOLD))
            val metrics = PageMetrics(30.0, 72f, 24f, 0f, 1f, 0f, 0f, 16f, 144f, 1f)
            for (marker in listOf("12.", "123456789012.", "•")) {
                val item = TextBlock.ListItem(7, 0, 0.0, marker, text, listOf(bold))
                val blocks = listOf(item, TextBlock.Paragraph(8, 1, 0.5, "After"))
                val pages = paginateBlocksForViewport(blocks, metrics)
                val parts = pages.flatMap { it.blocks }.filterIsInstance<TextBlock.ListItem>()
                assertEquals(text, parts.joinToString("\n") { it.text })
                assertFalse(parts.first().isContinuation)
                assertTrue(parts.drop(1).all { it.isContinuation && it.marker == marker })
                assertEquals(listOf(bold.copy(start = 0, end = 6)), parts[1].spans)
                val starts = listOf(0, text.indexOf("Line 4"), text.indexOf("Line 7"))
                assertEquals(starts, pages.map { it.charOffsetInLine })
                assertEquals(starts, paginateChapterForIndex(0, blocks, metrics).pageStarts.map { it.charOffset })
                assertEquals(1, resolvePageForAnchor(pages, 0, boldStart))
                assertEquals(blocks.last(), pages.last().blocks.last())
            }
        }

    @Test
    fun longUnbrokenTextUsesUtf16SourceOffsets() =
        runTest {
            val text = "😀".repeat(100)
            val blocks = listOf(TextBlock.ListItem(4, 2, 0.0, "•", text))
            val metrics = PageMetrics(8.4, 48f, 24f, 0f, 1f, 0f, 0f)
            val pages = paginateBlocksForViewport(blocks, metrics)
            val parts = pages.map { it.blocks.single() as TextBlock.ListItem }
            assertEquals(text, parts.joinToString("") { it.text })
            assertTrue(parts.all { it.text.first().isHighSurrogate() && it.text.last().isLowSurrogate() })
            assertEquals(parts.map { it.text.length }.runningFold(0, Int::plus).dropLast(1), pages.map { it.charOffsetInLine })
            assertEquals(pages.map { it.charOffsetInLine }, paginateChapterForIndex(0, blocks, metrics).pageStarts.map { it.charOffset })
        }
}
