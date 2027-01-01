package com.linleon.reader.feature.reader

import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.text.TextPageRange
import com.linleon.reader.feature.reader.text.TextReaderNavigatorController
import com.linleon.reader.feature.reader.text.extractSentenceAtOffset
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBookAnalyzer
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.speechChapterIndices
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechFollowTest {
    @Test
    fun textReloadRejectsStaleTapsButKeepsRenderedFragmentsAndLineStarts() {
        for (format in listOf(BookFormat.TXT, BookFormat.MARKDOWN)) {
            val book = TextBookAnalyzer.analyze("First. A longer sentence.", format, "tap", HeadingRuleConfig(BookId("tap")))
            val (queue, index) = speechQueueForTap(book, format, 0, "longer sentence.")
            assertEquals("A longer sentence.", queue[index].text)
            val (line, start) = speechQueueForTap(book, format, 0, "")
            assertEquals("First.", line[start].text)
            assertTrue(speechQueueForTap(book, format, 0, "Missing.").first.isEmpty())
            assertTrue(speechQueueForTap(book, format, 1, "First.").first.isEmpty())
        }
    }

    @Test
    fun decimalSelectionKeepsTheWholeSpokenSentence() {
        val text = "Value 3.14. Next. 14."
        val book = TextBookAnalyzer.analyze(text, BookFormat.TXT, "tap.txt", HeadingRuleConfig(BookId("tap")))
        for (offset in 6..9) {
            val selected = extractSentenceAtOffset(text, offset)
            assertEquals("Value 3.14.", selected)
            val (queue, start) = speechQueueForTap(book, BookFormat.TXT, 0, selected)
            assertEquals(0, queue[start].locator.position)
        }
        assertEquals("14.", extractSentenceAtOffset(text, 18))
        assertEquals("价格3.14元；", extractSentenceAtOffset("前；价格3.14元；后", 7))
    }

    @Test
    fun tapIgnoresDecimalFragmentsAtEitherSentenceBoundary() {
        for (format in listOf(BookFormat.TXT, BookFormat.MARKDOWN)) {
            for (target in listOf("14.", "Value 3.")) {
                val prefix = "Value 3.14. Next. "
                val book = TextBookAnalyzer.analyze(prefix + target, format, "tap.txt", HeadingRuleConfig(BookId("tap")))
                val (queue, start) = speechQueueForTap(book, format, 0, target)
                assertEquals(prefix.length, queue[start].locator.position)
                assertEquals(target, queue[start].text)
            }
        }
    }

    @Test
    fun markdownTapBeyondInitialQueueRetainsSourceOffset() {
        val prefix = "Echo. ".repeat(3000)
        val book =
            TextBookAnalyzer.analyze(prefix + "Late target. Next.", BookFormat.MARKDOWN, "tap.md", HeadingRuleConfig(BookId("tap")))
        val (queue, start) = speechQueueForTap(book, BookFormat.MARKDOWN, 0, "Late target.")
        assertEquals("Late target.", queue[start].text)
        assertEquals(prefix.length, queue[start].locator.position)
        assertEquals("Next.", queue[start + 1].text)
        assertTrue(queue.size <= 2_000)
    }

    @Test
    fun readiumExtractionStopsAtCancellationWithBufferedContent() =
        runBlocking {
            var probes = 0
            val extraction =
                launch {
                    ReadiumPublicationSession.collectSpeech(20, { ++probes <= 10 }) {
                        cancel()
                        "Buffered." to LocatorData(href = "chapter.xhtml")
                    }
                }
            extraction.join()
            assertTrue(extraction.isCancelled)
            assertEquals(1, probes)
        }

    @Test
    fun readiumExtractionStopsBeforeProbingAnotherElement() =
        runBlocking {
            for (limit in listOf(1, 2, 0)) {
                var probes = 0
                val queue =
                    ReadiumPublicationSession.collectSpeech(limit, { ++probes <= 1 }) {
                        "First. Second. Third." to LocatorData(href = "chapter.xhtml")
                    }
                assertEquals(listOf("First.", "Second.").take(limit), queue.map { it.text })
                assertEquals(if (limit == 0) 0 else 1, probes)
            }
        }

    @Test
    fun readiumExtractionKeepsSupplementaryCharactersIntact() =
        runBlocking {
            val original = "a".repeat(299) + "𠮷" + "b".repeat(301)
            var available = true
            val queue =
                ReadiumPublicationSession.collectSpeech(10, { available }) {
                    available = false
                    original to LocatorData(href = "chapter.xhtml")
                }
            assertEquals(original, queue.joinToString("") { it.text })
            queue.forEach {
                assertTrue(it.text.length <= 300 && Charsets.UTF_8.newEncoder().canEncode(it.text))
                assertEquals(it.text, it.locator.highlightText)
            }
        }

    @Test
    fun chapterReloadMatchesWrappedSentenceBeforeSubstring() {
        val locator = LocatorData(href = "1.xhtml")
        val queue = listOf(TtsSentence(0, "Not two words.", locator), TtsSentence(1, "two\n  words.", locator))
        assertEquals(1, chapterSpeechIndex(queue, locator.href, "two words."))
        assertEquals(1, chapterSpeechIndex(queue, locator.href, "two\u00a0words."))
    }

    @Test
    fun chapterReloadPrefersExactSentenceAndRejectsMissingText() {
        val locator = LocatorData(href = "1.xhtml")
        val queue = listOf(TtsSentence(0, "Not Echo.", locator), TtsSentence(1, "Echo.", locator))
        assertEquals(1, chapterSpeechIndex(queue, locator.href, "Echo."))
        assertEquals(null, chapterSpeechIndex(queue, locator.href, "Missing."))
        assertEquals(0, chapterSpeechIndex(queue, locator.href, ""))
    }

    @Test
    fun chapterReloadPrefersExactDocumentAndRejectsAmbiguousSuffixes() {
        val order = listOf("part/1.xhtml", "/1.xhtml#start", "1.xhtml#end")
        assertEquals(listOf(1, 2), order.speechChapterIndices("1.xhtml#tap") { it })
        assertEquals(listOf(0), order.speechChapterIndices("part/1.xhtml") { it })
        val partial = order.take(1)
        assertTrue(partial.speechChapterIndices(order[1], allowRelative = false) { it }.isEmpty())
        val nested = listOf("a/1.xhtml", "b/1.xhtml")
        assertTrue(nested.speechChapterIndices("1.xhtml") { it }.isEmpty())
    }

    @Test
    fun txtTapPrefersWholeSentenceOverEarlierPrefix() {
        val book =
            TextBookAnalyzer.analyze("Two words more. Two words", BookFormat.TXT, "tap.txt", HeadingRuleConfig(BookId("tap")))
        val (queue, start) = speechQueueForTap(book, BookFormat.TXT, 0, "Two words")
        assertEquals("Two words", queue[start].text)
    }

    @Test
    fun txtTapKeepsOriginalOffsetAcrossRepeatedSpaces() {
        val prefix = "Echo. ".repeat(3000)
        val book =
            TextBookAnalyzer.analyze(prefix + "Two   words. Next.", BookFormat.TXT, "tap.txt", HeadingRuleConfig(BookId("tap")))
        val (queue, start) = speechQueueForTap(book, BookFormat.TXT, 0, "Two words.")
        assertEquals(prefix.length, queue[start].locator.position)
        assertEquals("Next.", queue[start + 1].text)
    }

    @Test
    fun tappedSentenceBeyondInitialQueueRetainsSourceOffset() {
        val prefix =
            "Not Late target. Not; Late target. Not； Late target.".padEnd(60) +
                (1..3000).joinToString("") { "Item$it. ".padEnd(12) }
        val book =
            TextBookAnalyzer.analyze(
                prefix + "Late target. Next. First； Clause.",
                BookFormat.TXT,
                "tap.txt",
                HeadingRuleConfig(BookId("tap")),
            )
        val (queue, start) = speechQueueForTap(book, BookFormat.TXT, 0, "Late target.")
        val selected = queue[start]
        assertEquals("Late target.", selected.text)
        assertEquals(prefix.length, selected.locator.position)
        assertEquals("Next.", queue[selected.index + 1].text)
        assertTrue(queue.size <= 2_000)
        val (clauses, clauseStart) = speechQueueForTap(book, BookFormat.TXT, 0, "Clause.")
        assertEquals("First； Clause.", clauses[clauseStart].text)
    }

    @Test
    fun clauseOnlyTapSearchesLongLineOnce() {
        val book =
            TextBookAnalyzer.analyze(
                "Echo. ".repeat(40_000) + "First； Clause.",
                BookFormat.TXT,
                "clause.txt",
                HeadingRuleConfig(BookId("clause")),
            )
        var reads = 0
        val counted =
            object : AbstractList<TextBlock>() {
                override val size = book.blocks.size

                override fun get(index: Int): TextBlock {
                    reads++
                    return book.blocks[index]
                }
            }
        val (queue, start) = speechQueueForTap(book.copy(blocks = counted), BookFormat.TXT, 0, "Clause.")
        assertEquals("First； Clause.", queue[start].text)
        assertEquals(240_000, queue[start].locator.position)
        assertTrue("Read $reads of ${counted.size} blocks", reads < counted.size + 50)
    }

    @Test
    fun denseLookbackRetainsPreviousSentenceWithoutReadingEverySplit() {
        checkDenseLookback("\n", 1, 0)
    }

    @Test
    fun denseTargetLineRetainsPreviousSentenceWithoutReadingEverySplit() {
        checkDenseLookback(" ", 0, 240_012)
    }

    @Test
    fun unpunctuatedSplitsStillProvideBoundedSpeechHistory() {
        checkDenseLookback(" ", 0, 240_012, "文".repeat(240_000))
    }

    private fun checkDenseLookback(
        separator: String,
        line: Int,
        offset: Int,
        prefix: String = "Echo. ".repeat(40_000),
    ) {
        val book =
            TextBookAnalyzer.analyze(
                prefix + "Previous.${separator}Target.",
                BookFormat.TXT,
                "dense.txt",
                HeadingRuleConfig(BookId("dense")),
            )
        var reads = 0
        val counted =
            object : AbstractList<TextBlock>() {
                override val size = book.blocks.size

                override fun get(index: Int): TextBlock {
                    reads++
                    return book.blocks[index]
                }
            }
        val queue =
            TextBookAnalyzer.toTtsSentences(
                book.copy(blocks = counted),
                BookFormat.TXT,
                maxSentences = 20,
                targetLine = line,
                targetOffset = offset,
            )
        assertEquals(if (line == 0) prefix.length + 10 else 0, queue.last().locator.position)
        assertEquals("Target.", queue.last().text)
        assertEquals("Previous.", queue[queue.lastIndex - 1].text)
        assertEquals(prefix.length, queue[queue.lastIndex - 1].locator.position)
        assertTrue("Read $reads of ${counted.size} blocks", reads < 50)
    }

    @Test
    fun fullTextSplitsPreserveSpeechPositionsAndWholeCharacters() {
        val config = HeadingRuleConfig(BookId("synthetic"))
        val prefix = "  " + "x".repeat(1196) + ". "
        val raw = prefix + "Target.\n" + "y".repeat(1199) + "😀End."
        val book = TextBookAnalyzer.analyze(raw, BookFormat.TXT, "test.txt", config)
        val sentences = TextBookAnalyzer.toTtsSentences(book, BookFormat.TXT)
        assertEquals(prefix.length, sentences.single { it.text == "Target." }.locator.position)
        val parts = book.blocks.filterIsInstance<TextBlock.Paragraph>()
        assertTrue(parts.none { it.text.last().isHighSurrogate() || it.text.first().isLowSurrogate() })
        assertEquals(raw.replace("\n", ""), parts.joinToString("") { it.text })
    }

    @Test
    fun lateSpeechStartSkipsUnrelatedBlocks() {
        var reads = 0
        val blocks =
            object : AbstractList<TextBlock>() {
                override val size = 10_001

                override fun get(index: Int): TextBlock {
                    reads++
                    return TextBlock.Paragraph(index, index, 0.1, "Line $index.")
                }
            }
        val book = AnalyzedTextBook(blocks, emptyList(), emptyList(), "Late")
        val sentences = TextBookAnalyzer.toTtsSentences(book, BookFormat.TXT, startLineIndex = 9970, targetLine = 10000)
        assertEquals("Line 10000.", sentences.last().text)
        assertEquals(31, sentences.size)
        assertTrue("Read $reads blocks", reads < 100)
    }

    @Test
    fun repeatedSentencesKeepOffsetsAcrossSplitParagraphs() {
        val book =
            AnalyzedTextBook(
                blocks =
                    listOf(
                        TextBlock.Paragraph(index = 0, lineIndex = 7, progression = 0.1, text = "Echo.  Echo." + "文".repeat(1187) + "。"),
                        TextBlock.Paragraph(index = 1, lineIndex = 7, progression = 0.1, text = "  Echo."),
                        TextBlock.Paragraph(index = 2, lineIndex = 8, progression = 0.2, text = "Echo."),
                    ),
                tocItems = emptyList(),
                headings = emptyList(),
                suggestedTitle = "Speech",
            )
        val sentences = TextBookAnalyzer.toTtsSentences(book, BookFormat.TXT)
        val echoes = sentences.filter { it.text == "Echo." }
        assertEquals(listOf(0, 7, 1202, 0), echoes.map { it.locator.position })
        val target = echoes[2].locator
        val expected = sentences.indexOf(echoes[2])
        assertEquals(expected, speechStartIndex(sentences, 7, target))
        assertEquals(expected, speechStartIndex(sentences, 7, target.copy(position = 1204)))
        assertEquals(expected, speechStartIndex(sentences, 7, target.copy(position = 1200)))
        assertEquals(0, speechStartIndex(sentences, 7, target.copy(position = null)))
        assertEquals(0, speechStartIndex(sentences, 7, target.copy(href = "line:6")))
    }

    @Test
    fun denseTextBeforeSpeechStartDoesNotDisplaceTarget() {
        val book =
            AnalyzedTextBook(
                blocks =
                    List(25) { index ->
                        TextBlock.Paragraph(index, 6, 0.1, "Echo. ".repeat(100))
                    } + TextBlock.Paragraph(25, 7, 0.2, "Target. " + "Next. ".repeat(2100)),
                tocItems = emptyList(),
                headings = emptyList(),
                suggestedTitle = "Dense",
            )
        val sentences = TextBookAnalyzer.toTtsSentences(book, BookFormat.TXT, startLineIndex = 0, targetLine = 7)
        val start = speechStartIndex(sentences, 7, null)
        assertEquals("Target.", sentences[start].text)
        assertEquals("Next.", sentences[start + 1].text)
        assertEquals(2_000, sentences.size)
        assertEquals(sentences.indices.toList(), sentences.map { it.index })

        val offset = 8 + 2_050 * 6
        val locator = LocatorData("line:7", "text/plain", position = offset + 2)
        val late = TextBookAnalyzer.toTtsSentences(book, BookFormat.TXT, targetLine = 7, targetOffset = offset + 2)
        assertEquals(offset, late[speechStartIndex(late, 7, locator)].locator.position)
    }

    @Test
    fun pageSpeechStartIndexSkipsCutoffSentenceFromPreviousPage() {
        val book =
            AnalyzedTextBook(
                blocks =
                    listOf(
                        TextBlock.Paragraph(
                            index = 0,
                            lineIndex = 5,
                            progression = 0.2,
                            text = "First long sentence carried over from previous page. Second full sentence on this page.",
                        ),
                    ),
                tocItems = emptyList(),
                headings = emptyList(),
                suggestedTitle = "PageStart",
            )
        val sentences = TextBookAnalyzer.toTtsSentences(book, BookFormat.TXT)
        assertEquals(2, sentences.size)
        val midFirstSentence = LocatorData("line:5", "text/plain", position = 20)
        // Tap/resume still matches the containing sentence.
        assertEquals(0, speechStartIndex(sentences, 5, midFirstSentence))
        // Pressing Play on the page starts from the first full sentence on the page.
        val pageRange = TextPageRange(startLine = 5, startOffset = 20, endLine = 6, endOffset = 0)
        assertEquals(1, pageSpeechStartIndex(sentences, 5, midFirstSentence, pageRange))
        // If the whole page is inside one cut-off sentence, fall back without jumping ahead.
        val tinyRange = TextPageRange(startLine = 5, startOffset = 20, endLine = 5, endOffset = 40)
        assertEquals(0, pageSpeechStartIndex(sentences, 5, midFirstSentence, tinyRange))
    }

    @Test
    fun automaticAndManualFollowKeepSentenceOffset() {
        val navigator = TextReaderNavigatorController()
        val jumps = mutableListOf<Triple<Int, Int, Boolean>>()
        navigator.jumpToLine = { line, offset, automatic -> jumps.add(Triple(line, offset, automatic)) }
        val locator = LocatorData("line:7", "text/plain", position = 1202)
        navigator.followSpeech(locator, onlyIfOffscreen = true)
        navigator.followSpeech(locator, onlyIfOffscreen = false)
        assertEquals(listOf(Triple(7, 1202, true), Triple(7, 1202, false)), jumps)
    }
}
