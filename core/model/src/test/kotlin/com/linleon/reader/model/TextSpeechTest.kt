package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSpeechTest {
    @Test
    fun lateMarkdownResumeReadsOnlyNearbySplitsAndKeepsHistory() {
        val prefix = "Echo. ".repeat(20_000)
        val source = markdown(prefix + "Current. Next.")
        var reads = 0
        val counted =
            object : AbstractList<TextBlock>() {
                override val size = source.blocks.size

                override fun get(index: Int): TextBlock {
                    reads++
                    return source.blocks[index]
                }
            }
        val queue =
            TextBookAnalyzer.toTtsSentences(
                source.copy(blocks = counted),
                BookFormat.MARKDOWN,
                maxSentences = 4,
                targetOffset = prefix.length,
            )
        assertEquals(listOf("Echo.", "Echo.", "Current.", "Next."), queue.map { it.text })
        assertEquals(listOf(-12, -6, 0, 9).map { prefix.length + it }, queue.map { it.locator.position })
        assertTrue("Read $reads blocks for ${counted.size} splits", reads < 30)
    }

    @Test
    fun markdownBlocksPreserveWholeCharacters() {
        val parts = markdown("甲".repeat(1199) + "𠮷尾").blocks.map { (it as TextBlock.Paragraph).text }
        assertEquals("𠮷尾", parts.last())
        parts.forEach { assertEquals(it, it.encodeToByteArray().decodeToString()) }
    }

    @Test
    fun markdownBlocksPreserveInternalSpaces() {
        val raw = "甲".repeat(1198) + "  尾"
        assertEquals(raw, markdown(raw).blocks.joinToString("") { (it as TextBlock.Paragraph).text })
    }

    @Test
    fun markdownSpeechIncludesResumeTargetBeyondQueueLimit() {
        val source = markdown("A.B.C.D.E.F.")
        val queue = TextBookAnalyzer.toTtsSentences(source, BookFormat.MARKDOWN, maxSentences = 4, targetOffset = 8)
        assertEquals(listOf("C.", "D.", "E.", "F."), queue.map { it.text })
        assertEquals(listOf(4, 6, 8, 10), queue.map { it.locator.position })
    }

    @Test
    fun markdownSpeechKeepsDecimalAtBlockLimit() {
        val source = markdown("甲".repeat(1198) + "3.14元。")
        val last = TextBookAnalyzer.toTtsSentences(source, BookFormat.MARKDOWN).last()
        assertEquals("3.14元。", last.text)
        assertEquals(1198, last.locator.position)
    }

    private fun markdown(raw: String) = TextBookAnalyzer.analyze(raw, BookFormat.MARKDOWN, "cost.md", HeadingRuleConfig(BookId("cost")))

    @Test
    fun sentencePeriodBeforeNumberStaysWithPreviousBlock() {
        val first = "a".repeat(1199) + "."
        assertEquals(listOf(first, "3 people."), TextBookIndexer.splitOversizedParagraph(first + "3 people.", 1200))
    }

    @Test
    fun oversizedTxtKeepsDecimalIntactAtBlockLimit() {
        for (separator in listOf(" ", "")) {
            val prefix = "甲".repeat(1198 - separator.length) + separator
            val raw = prefix + "3.14元。下一句。"
            val source = TextBookAnalyzer.analyze(raw, BookFormat.TXT, "cost.txt", HeadingRuleConfig(BookId("cost")))
            assertEquals(raw, source.blocks.joinToString("") { (it as TextBlock.Paragraph).text })
            val queue = TextBookAnalyzer.toTtsSentences(source, BookFormat.TXT)
            assertEquals(listOf("3.14元。", "下一句。"), queue.takeLast(2).map { it.text })
            assertEquals("3.14元。", queue[1].locator.highlightText)
            assertEquals(prefix.length, queue[1].locator.position)
        }
    }

    @Test
    fun decimalNumbersKeepTheirSentenceAndSourceOffset() {
        val paragraph = "Pi is 3.14.圆周率约为3.14。 Next."
        val queue = TextBookAnalyzer.toTtsSentences(book(paragraph), BookFormat.TXT)
        val expected = listOf("Pi is 3.14.", "圆周率约为3.14。", "Next.")
        assertEquals(expected, queue.map { it.text })
        assertEquals(expected, queue.map { it.locator.highlightText })
        assertEquals(expected.map { paragraph.indexOf(it) }, queue.map { it.locator.position })
    }

    @Test
    fun decimalPointsDoNotCountTowardPreviousSentenceLimit() {
        val source = book("Earlier.", "Range 1.25 to 2.75.", "Current.", "Next.")
        val queue = TextBookAnalyzer.toTtsSentences(source, BookFormat.TXT, maxSentences = 4, targetLine = 2)
        assertEquals(listOf("Earlier.", "Range 1.25 to 2.75.", "Current.", "Next."), queue.map { it.text })
    }

    private fun book(vararg lines: String) =
        AnalyzedTextBook(
            blocks = lines.mapIndexed { i, line -> TextBlock.Paragraph(i, i, 0.0, line, lineOffset = 0) },
            tocItems = emptyList(),
            headings = emptyList(),
            suggestedTitle = null,
        )
}
