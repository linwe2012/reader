package com.linleon.reader.feature.reader.ir

import com.linleon.reader.feature.reader.goToSearchMatch
import com.linleon.reader.feature.reader.text.TextReaderNavigatorController
import com.linleon.reader.feature.reader.toSearchMatch
import com.linleon.reader.model.BookIrChapter
import com.linleon.reader.model.BookIrManifest
import com.linleon.reader.model.IrBlock
import com.linleon.reader.model.IrBlockStyle
import com.linleon.reader.model.IrBookFormatKind
import com.linleon.reader.model.IrChapterRef
import com.linleon.reader.model.IrFallbackReason
import com.linleon.reader.model.IrInline
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.TextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeChapterSearchTest {
    private val manifest =
        BookIrManifest(
            IrBookFormatKind.EPUB,
            "Book",
            "",
            "en",
            "",
            IrFallbackReason.NONE,
            "",
            listOf(IrChapterRef(0, "a", "A", 200), IrChapterRef(1, "b", "B", 400)),
            emptyList(),
        )

    private fun paragraph(text: String) = IrBlock.Paragraph("", IrBlockStyle(), listOf(IrInline.Text(text, IrInlineStyle())))

    private val chapter =
        BookIrChapter(
            1,
            "b",
            "B",
            IrFallbackReason.NONE,
            "",
            listOf(paragraph("𠮷Marker𠮷" + "x".repeat(1300) + "marker"), paragraph(" "), IrBlock.ThematicBreak, paragraph("marker")),
        )

    private fun hits() = NativeBookIrSession.searchChapter(manifest, chapter, 1, 200, 600, 599.0, "marker", 10, 1) { false }

    @Test
    fun searchesOnlyVisibleTitlesOnceAtTrimmedOffset() {
        val title = "  𠮷Marker  "
        val book = chapter.copy(title = title, blocks = listOf(paragraph("body")))
        val heading = IrBlock.Heading(1, "", IrBlockStyle(), listOf(IrInline.Text(title, IrInlineStyle())))
        for (variant in listOf(book, book.copy(blocks = listOf(heading) + book.blocks))) {
            val results = NativeBookIrSession.searchChapter(manifest, variant, 1, 200, 600, 599.0, "marker", 10, 1) { false }
            assertEquals(listOf(200 to 2), results.map { it.lineIndex to it.charOffsetInLine })
            assertEquals("𠮷Marker", results.single().snippet)
        }
        val single = manifest.copy(chapters = manifest.chapters.take(1))
        val hidden = NativeBookIrSession.searchChapter(single, book.copy(chapterIndex = 0), 0, 0, 200, 199.0, "marker", 10, 1) { false }
        assertEquals(emptyList<Any>(), hidden)
    }

    @Test
    fun targetsMatchWindowIncludingImplicitTitleAndOmittedBlank() {
        val window = NativeBookIrSession.buildWindowAnalyzedTextBook(manifest, listOf(1 to chapter), intArrayOf(0, 200), 600)
        assertEquals(window.blocks.filterIsInstance<TextBlock.Paragraph>().map { it.lineIndex }, hits().map { it.lineIndex })
    }

    @Test
    fun repeatedMatchesKeepOffsetsAcrossSplitParagraph() {
        val targets = mutableListOf<Pair<Int, Int>>()
        val navigator = TextReaderNavigatorController()
        navigator.jumpToLine = { line, offset, _ -> targets += line to offset }
        hits().forEach { navigator.goToSearchMatch(it.toSearchMatch()) }
        assertEquals(listOf(300 to 2, 300 to 1310, 500 to 0), targets)
    }

    @Test
    fun snippetKeepsBothSupplementaryCharacters() {
        val hit = hits().first()
        assertEquals("𠮷Marker𠮷…", hit.snippet)
        assertEquals("Marker", hit.snippet.substring(hit.matchStartInSnippet, hit.matchEndInSnippet))
    }

    @Test
    fun splitParagraphRetainsSupplementaryCharacterInBothConversions() {
        val text = "x".repeat(1199) + "𠮷marker"
        val book = chapter.copy(blocks = listOf(paragraph(text)))
        val window = NativeBookIrSession.buildWindowAnalyzedTextBook(manifest, listOf(1 to book), intArrayOf(0, 200), 600)
        val full = NativeBookIrSession.buildAnalyzedTextBook(manifest, listOf(book))
        for (result in listOf(window, full)) {
            val parts = result.blocks.filterIsInstance<TextBlock.Paragraph>()
            assertEquals(text, parts.joinToString("") { it.text.toByteArray().decodeToString() })
        }
    }

    @Test
    fun limitedSearchCountsLaterLinesWithoutFlatteningAllTheirInlines() {
        var reads = 0
        val tail =
            object : AbstractList<IrInline>() {
                override val size = 10000

                override fun get(index: Int): IrInline {
                    reads++
                    return IrInline.Text("word", IrInlineStyle())
                }
            }
        val book = chapter.copy(blocks = chapter.blocks + IrBlock.Paragraph("", IrBlockStyle(), tail))
        val limited = NativeBookIrSession.searchChapter(manifest, book, 1, 200, 600, 599.0, "marker", 1, 1) { false }
        assertEquals(listOf(280 to 2), limited.map { it.lineIndex to it.charOffsetInLine })
        assertEquals(1, reads)
    }

    @Test
    fun matchAcrossInlineBatchesKeepsItsOffset() {
        val parts =
            List(255) { IrInline.Text("x", IrInlineStyle()) } +
                listOf(IrInline.Text("Mar", IrInlineStyle()), IrInline.Text("ker", IrInlineStyle()))
        val book = chapter.copy(blocks = listOf(IrBlock.Paragraph("", IrBlockStyle(), parts)))
        val hit = NativeBookIrSession.searchChapter(manifest, book, 1, 200, 600, 599.0, "marker", 1, 1) { false }.single()
        assertEquals(400 to 255, hit.lineIndex to hit.charOffsetInLine)
        assertEquals("Marker", hit.snippet.substring(hit.matchStartInSnippet, hit.matchEndInSnippet))
    }

    @Test
    fun cancellationStopsInlineReadsEvenWhileCountingTrailingSlots() {
        for (capped in listOf(false, true)) {
            var reads = 0
            val blank =
                object : AbstractList<IrInline>() {
                    override val size = 10000

                    override fun get(index: Int): IrInline {
                        reads++
                        return IrInline.LineBreak
                    }
                }
            val blocks = listOfNotNull(if (capped) paragraph("marker") else null, IrBlock.Paragraph("", IrBlockStyle(), blank))
            val book = chapter.copy(blocks = blocks)
            val results = NativeBookIrSession.searchChapter(manifest, book, 1, 200, 600, 599.0, "marker", 1, 1) { reads >= 100 }
            assertEquals(emptyList<Any>(), results)
            assertTrue("Read $reads inlines with cancellation requested at 100", reads in 100..356)
        }
    }

    @Test
    fun cancellationBeforeDistantMatchStopsWithinParagraph() {
        val book = chapter.copy(blocks = listOf(paragraph("x".repeat(100000) + "marker")))
        var checks = 0
        val results = NativeBookIrSession.searchChapter(manifest, book, 1, 200, 600, 599.0, "marker", 1, 1) { ++checks >= 5 }
        assertEquals(emptyList<Any>(), results)
    }

    @Test
    fun cancellationStopsLargeTableReads() {
        var reads = 0
        val cells =
            object : AbstractList<com.linleon.reader.model.IrTableCell>() {
                override val size = 8

                override fun get(index: Int): com.linleon.reader.model.IrTableCell {
                    reads++
                    return com.linleon.reader.model.IrTableCell
                        .plain("cell")
                }
            }
        val row =
            com.linleon.reader.model
                .IrTableRow(isHeader = false, cells = cells)
        val book = chapter.copy(blocks = listOf(IrBlock.Table("", List(1250) { row })))
        val results = NativeBookIrSession.searchChapter(manifest, book, 1, 200, 600, 599.0, "cell", 1, 1) { reads >= 100 }
        assertEquals(emptyList<Any>(), results)
        assertTrue("Read $reads cells with cancellation requested at 100", reads in 100..356)
    }

    @Test
    fun tableMatchKeepsCellAndRowSeparators() {
        val table =
            IrBlock.Table(
                "",
                listOf(
                    com.linleon.reader.model.IrTableRow(
                        isHeader = true,
                        cells =
                            listOf(
                                com.linleon.reader.model.IrTableCell
                                    .plain("𠮷"),
                                com.linleon.reader.model.IrTableCell
                                    .plain("first"),
                            ),
                    ),
                    com.linleon.reader.model.IrTableRow(
                        isHeader = false,
                        cells =
                            listOf(
                                com.linleon.reader.model.IrTableCell
                                    .plain("second"),
                            ),
                    ),
                ),
            )
        val book = chapter.copy(blocks = listOf(table))
        val hit = NativeBookIrSession.searchChapter(manifest, book, 1, 200, 600, 599.0, "first second", 1, 1) { false }.single()
        assertEquals(400 to 3, hit.lineIndex to hit.charOffsetInLine)
        assertEquals("first second", hit.snippet.substring(hit.matchStartInSnippet, hit.matchEndInSnippet))
    }
}
