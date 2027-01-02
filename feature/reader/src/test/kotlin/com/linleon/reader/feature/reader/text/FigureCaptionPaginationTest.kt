package com.linleon.reader.feature.reader.text

import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FigureCaptionPaginationTest {
    @Test
    fun oversizedFigureKeepsCaptionAndFollowingTextAtBothSizes() =
        runBlocking {
            val caption = (1..120).joinToString(" ") { "Figure$it😀" }
            val before = TextBlock.Paragraph(0, 10, 0.0, "Before")
            val image = TextBlock.Image(1, 11, 0.1, "figure.jpg", caption = caption, widthPx = 800, heightPx = 1600)
            val after = TextBlock.Paragraph(2, 12, 0.2, "After")
            val nextChapter = TextBlock.Paragraph(4, 1000, 0.4, "Next chapter")
            val blocks = listOf(before, image, after, TextBlock.PageBreak(3, 13, 0.3), nextChapter)
            var savedOffset: Int? = null
            for (height in listOf(180f, 320f)) {
                val metrics = PageMetrics(20.0, height, 20f, 4f, 1f, 0f, 0f, 16f, 320f, 1f)
                val pages = paginateBlocksForViewport(blocks, metrics)
                val rendered = pages.flatMap { it.blocks }
                assertEquals(before, rendered.first())
                assertEquals(after, rendered[rendered.lastIndex - 1])
                assertEquals(listOf(nextChapter), pages.last().blocks)
                val offset = savedOffset ?: pages.first { it.firstLineIndex == 11 && it.charOffsetInLine > 100 }.charOffsetInLine
                savedOffset = offset
                val restored = pages[resolvePageForAnchor(pages, 11, offset)]
                val restoredText =
                    restored.blocks
                        .filterIsInstance<TextBlock.Paragraph>()
                        .first { it.lineIndex == 11 }
                        .text
                assertTrue(restoredText.contains(caption.substring(offset).substringBefore(' ')))
                val figure = rendered.filterIsInstance<TextBlock.Image>().single()
                assertEquals(caption, figure.caption)
                assertTrue(estimateImageBlockHeightPx(figure, metrics) <= height)
                val prefix = figure.captionRange?.let { caption.substring(it) } ?: caption
                val tails = rendered.filterIsInstance<TextBlock.Paragraph>().filter { it.lineIndex == 11 }
                assertTrue(tails.isNotEmpty())
                assertEquals(caption, (listOf(prefix) + tails.map { it.text }).joinToString(" ").trim().replace(Regex(" +"), " "))
                val summary = paginateChapterForIndex(0, blocks, metrics)
                pages.forEachIndexed { index, page ->
                    assertTrue(page.blocks.isNotEmpty())
                    assertEquals(index, resolvePageForAnchor(pages, page.firstLineIndex, page.charOffsetInLine))
                    assertEquals(page.charOffsetInLine, summary.pageStarts[index].charOffset)
                    val first = page.blocks.first()
                    if (first is TextBlock.Paragraph && first.lineIndex == 11) {
                        assertTrue(caption.startsWith(first.text, page.charOffsetInLine))
                    }
                }
            }
        }
}
