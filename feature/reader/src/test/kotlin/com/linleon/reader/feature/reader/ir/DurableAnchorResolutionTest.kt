package com.linleon.reader.feature.reader.ir

import com.linleon.reader.feature.reader.text.PageMetrics
import com.linleon.reader.feature.reader.text.buildLocatorForBlock
import com.linleon.reader.feature.reader.text.paginateBlocksForViewport
import com.linleon.reader.feature.reader.text.resolveInitialBlockIndex
import com.linleon.reader.feature.reader.text.resolvePageForLocator
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookIrChapter
import com.linleon.reader.model.BookIrManifest
import com.linleon.reader.model.IrBlock
import com.linleon.reader.model.IrBlockStyle
import com.linleon.reader.model.IrBookFormatKind
import com.linleon.reader.model.IrChapterRef
import com.linleon.reader.model.IrFallbackReason
import com.linleon.reader.model.IrInline
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DurableAnchorResolutionTest {
    private fun paragraph(
        id: String,
        text: String,
    ): IrBlock.Paragraph =
        IrBlock.Paragraph(
            id = id,
            style = IrBlockStyle(),
            inlines = listOf(IrInline.Text(text = text, style = IrInlineStyle())),
        )

    private fun testMetrics(
        width: Double,
        height: Float,
        lineHeight: Float = 12f,
    ): PageMetrics =
        PageMetrics(
            widthUnitsPerLine = width,
            usableHeightPx = height,
            lineHeightPx = lineHeight,
            paragraphGapPx = 0f,
            headingSizeScale = 1f,
            chapterTitleTopMarginLines = 0f,
            chapterTitleBottomMarginLines = 0f,
        )

    private fun sampleChapter(
        chapterIndex: Int = 2,
        blocks: List<IrBlock>,
    ): Pair<BookIrManifest, BookIrChapter> {
        val chapter =
            BookIrChapter(
                chapterIndex = chapterIndex,
                href = "ch$chapterIndex.xhtml",
                title = "Chapter $chapterIndex",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                blocks = blocks,
            )
        val manifest =
            BookIrManifest(
                format = IrBookFormatKind.EPUB,
                title = "Anchor Book",
                author = "",
                language = "en",
                coverResource = "",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                chapters =
                    listOf(
                        IrChapterRef(
                            index = chapterIndex,
                            title = "Chapter $chapterIndex",
                            href = "ch$chapterIndex.xhtml",
                            estimatedChars = 2000,
                        ),
                    ),
                toc = emptyList(),
            )
        return manifest to chapter
    }

    @Test
    fun buildWindowAnalyzedTextBookThreadsSourceIdentityOntoBlocks() {
        val (manifest, chapter) =
            sampleChapter(
                chapterIndex = 3,
                blocks =
                    listOf(
                        paragraph(id = "intro-p", text = "Opening paragraph."),
                        paragraph(id = "long-p", text = "L".repeat(1500)),
                    ),
            )
        val analyzed =
            NativeBookIrSession.buildWindowAnalyzedTextBook(
                manifest = manifest,
                indexedChapters = listOf(0 to chapter),
                chapterStartLines = intArrayOf(300),
                totalVirtualLines = 1300,
            )
        val first = analyzed.blocks[0] as TextBlock.Paragraph
        assertEquals(3, first.sourceChapterIndex)
        assertEquals(0, first.sourceBlockIndex)
        assertEquals("intro-p", first.sourceBlockId)
        assertEquals(null, first.lineOffset)

        val chunk0 = analyzed.blocks[1] as TextBlock.Paragraph
        val chunk1 = analyzed.blocks[2] as TextBlock.Paragraph
        assertEquals(3, chunk0.sourceChapterIndex)
        assertEquals(1, chunk0.sourceBlockIndex)
        assertEquals("long-p", chunk0.sourceBlockId)
        assertEquals(null, chunk0.lineOffset)
        assertEquals(3, chunk1.sourceChapterIndex)
        assertEquals(1, chunk1.sourceBlockIndex)
        assertEquals("long-p", chunk1.sourceBlockId)
        assertEquals(1200, chunk1.lineOffset)
    }

    @Test
    fun exactBlockIdAndUtf16OffsetSurviveFontAndPaginationChanges() =
        runBlocking {
            val targetPhrase = "The lantern trembled above the dark harbor water"
            val longLead = "Before midnight every bell in the old town stayed quiet. ".repeat(6)
            val fullTargetParagraph = "$longLead$targetPhrase as the tide turned inward."
            val (manifest, chapter) =
                sampleChapter(
                    chapterIndex = 1,
                    blocks =
                        listOf(
                            paragraph(id = "p0", text = "Introductory text. ".repeat(10)),
                            paragraph(id = "p1-lantern", text = fullTargetParagraph),
                            paragraph(id = "p2", text = "Closing text. ".repeat(10)),
                        ),
                )
            val analyzed =
                NativeBookIrSession.buildWindowAnalyzedTextBook(
                    manifest = manifest,
                    indexedChapters = listOf(0 to chapter),
                    chapterStartLines = intArrayOf(0),
                    totalVirtualLines = 1000,
                )

            val smallFontPages = paginateBlocksForViewport(analyzed.blocks, testMetrics(width = 24.0, height = 48f))
            assertTrue("expected multiple pages", smallFontPages.size > 4)
            val targetOffset = fullTargetParagraph.indexOf(targetPhrase)
            assertTrue(targetOffset > 0)

            val savedLocator =
                buildLocatorForBlock(
                    href = "line:${smallFontPages[0].firstLineIndex}",
                    mimeType = BookFormat.EPUB.mimeType,
                    title = "Chapter 1",
                    progression = 0.4,
                    totalProgression = 0.4,
                    position = 0,
                    firstBlock = analyzed.blocks[1],
                    localUtf16Offset = targetOffset,
                    contextBlocks = analyzed.blocks,
                ).copy(highlightText = targetPhrase)

            val decoded = LocatorCodec.decode(savedLocator.toJson())
            assertNotNull(decoded)
            assertEquals(1, decoded!!.chapterIndex)
            assertEquals("p1-lantern", decoded.blockId)
            assertEquals(1, decoded.blockIndex)
            assertEquals(targetOffset, decoded.utf16Offset)
            assertEquals(LocatorData.CURRENT_ANCHOR_VERSION, decoded.anchorVersion)

            // Repaginate with a completely different viewport width/height (simulating font resize).
            val resizedPages = paginateBlocksForViewport(analyzed.blocks, testMetrics(width = 16.0, height = 60f))
            val resolvedIdx = resolvePageForLocator(resizedPages, decoded)
            val resolvedPageText =
                resizedPages[resolvedIdx]
                    .blocks
                    .joinToString(" ") { (it as? TextBlock.Paragraph)?.text.orEmpty() }
            assertTrue(
                "expected resized page to contain target phrase, got: $resolvedPageText",
                resolvedPageText.contains("lantern") || resolvedPageText.contains(targetPhrase.take(12)),
            )

            // Also verify chapter-level IR resolver matches BLOCK_ID directly.
            val chapterMatch =
                resolveAnchorInChapter(
                    chapter = chapter,
                    locator = decoded,
                    hasSynthesizedHeading = false,
                    chapterStartLine = 0,
                    chapterEndLineExclusive = 1000,
                )
            assertNotNull(chapterMatch)
            assertEquals(AnchorMatchKind.BLOCK_ID, chapterMatch!!.matchKind)
            assertEquals(1, chapterMatch.blockIndex)
            assertEquals("p1-lantern", chapterMatch.blockId)
            assertEquals(targetOffset, chapterMatch.utf16Offset)
        }

    @Test
    fun blockIndexFallbackResolvesWhenBlockIdIsEmpty() {
        val (_, chapter) =
            sampleChapter(
                chapterIndex = 4,
                blocks =
                    listOf(
                        paragraph(id = "", text = "First un-identified paragraph."),
                        paragraph(id = "", text = "Second paragraph with memorable phrasing at dusk."),
                        paragraph(id = "", text = "Third paragraph."),
                    ),
            )
        val locator =
            LocatorData(
                href = "line:0",
                chapterIndex = 4,
                blockId = null,
                blockIndex = 1,
                utf16Offset = 7,
                highlightText = "paragraph with memorable phrasing",
                anchorVersion = LocatorData.CURRENT_ANCHOR_VERSION,
            )
        val resolved =
            resolveAnchorInChapter(
                chapter = chapter,
                locator = locator,
                hasSynthesizedHeading = false,
                chapterStartLine = 4000,
                chapterEndLineExclusive = 5000,
            )
        assertNotNull(resolved)
        assertEquals(AnchorMatchKind.BLOCK_INDEX, resolved!!.matchKind)
        assertEquals(1, resolved.blockIndex)
        assertEquals("", resolved.blockId)
        assertEquals(7, resolved.utf16Offset)
    }

    @Test
    fun quoteContextFallbackRecoversWhenParserRenumbersBlocks() {
        val targetSentence = "The silver compass spun twice before settling north."
        val (oldManifest, oldChapter) =
            sampleChapter(
                chapterIndex = 2,
                blocks =
                    listOf(
                        paragraph(id = "p-0", text = "Repeated nod. He nodded."),
                        paragraph(id = "p-1", text = "Earlier scene. $targetSentence After that he smiled."),
                        paragraph(id = "p-2", text = "Later scene. $targetSentence Then rain fell."),
                    ),
            )
        val oldLocator =
            LocatorData(
                href = "line:9999",
                chapterIndex = 2,
                blockId = "p-1",
                blockIndex = 1,
                utf16Offset = 15,
                highlightText = targetSentence,
                textBefore = "Earlier scene. ",
                textAfter = " After that he smiled.",
                anchorVersion = LocatorData.CURRENT_ANCHOR_VERSION,
            )

        // Simulate a Rust parser upgrade that inserts 2 wrapper blocks and renumbers/re-IDs everything.
        val (newManifest, newChapter) =
            sampleChapter(
                chapterIndex = 2,
                blocks =
                    listOf(
                        paragraph(id = "v2-0", text = "Inserted epigraph line one."),
                        paragraph(id = "v2-1", text = "Inserted epigraph line two."),
                        paragraph(id = "v2-2", text = "Repeated nod. He nodded."),
                        paragraph(id = "v2-3", text = "Earlier scene. $targetSentence After that he smiled."),
                        paragraph(id = "v2-4", text = "Later scene. $targetSentence Then rain fell."),
                    ),
            )
        assertEquals(3, oldChapter.blocks.size)
        assertEquals(5, newChapter.blocks.size)
        assertEquals(oldManifest.chapters.size, newManifest.chapters.size)

        // Chapter-level resolution falls back cleanly to QUOTE_CONTEXT and picks block 3 (NOT 4!).
        val chapterResolved =
            resolveAnchorInChapter(
                chapter = newChapter,
                locator = oldLocator,
                hasSynthesizedHeading = false,
                chapterStartLine = 2000,
                chapterEndLineExclusive = 3000,
            )
        assertNotNull(chapterResolved)
        assertEquals(AnchorMatchKind.QUOTE_CONTEXT, chapterResolved!!.matchKind)
        assertEquals(3, chapterResolved.blockIndex)
        assertEquals("v2-3", chapterResolved.blockId)

        // Block-index resolution in TextBookReaderView also picks block 3 using textBefore/textAfter.
        val newAnalyzed =
            NativeBookIrSession.buildWindowAnalyzedTextBook(
                manifest = newManifest,
                indexedChapters = listOf(0 to newChapter),
                chapterStartLines = intArrayOf(2000),
                totalVirtualLines = 3000,
            )
        assertEquals(3, resolveInitialBlockIndex(newAnalyzed.blocks, oldLocator))
    }

    @Test
    fun snippetMismatchOnRenumberedBlockIndexFallsBackToQuoteContext() {
        val targetQuote = "Quiet harbor waves lapped against the cedar pier."
        val (manifest, chapter) =
            sampleChapter(
                chapterIndex = 0,
                blocks =
                    listOf(
                        paragraph(id = "b0", text = "Totally different inserted heading text."),
                        paragraph(id = "b1", text = "Another unrelated paragraph about mountain snow."),
                        paragraph(id = "b2", text = "By sunset, $targetQuote Nobody spoke."),
                    ),
            )
        val staleLocator =
            LocatorData(
                href = "line:0",
                chapterIndex = 0,
                blockId = "old-id",
                blockIndex = 1,
                utf16Offset = 11,
                highlightText = targetQuote,
                textBefore = "By sunset, ",
                textAfter = " Nobody spoke.",
                anchorVersion = LocatorData.CURRENT_ANCHOR_VERSION,
            )
        val resolved =
            resolveAnchorInChapter(
                chapter = chapter,
                locator = staleLocator,
                hasSynthesizedHeading = false,
                chapterStartLine = 0,
                chapterEndLineExclusive = 1000,
            )
        assertNotNull(resolved)
        assertEquals(AnchorMatchKind.QUOTE_CONTEXT, resolved!!.matchKind)
        assertEquals(2, resolved.blockIndex)

        val analyzed =
            NativeBookIrSession.buildWindowAnalyzedTextBook(
                manifest = manifest,
                indexedChapters = listOf(0 to chapter),
                chapterStartLines = intArrayOf(0),
                totalVirtualLines = 1000,
            )
        assertEquals(2, resolveInitialBlockIndex(analyzed.blocks, staleLocator))
    }
}
