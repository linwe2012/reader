package com.linleon.reader.feature.reader.text

import com.linleon.reader.feature.reader.ir.NativeBookIrSession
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowPaginationStabilityTest {
    private val phoneMetrics =
        PageMetrics(
            widthUnitsPerLine = 26.0,
            usableHeightPx = 1800f,
            lineHeightPx = 56f,
            paragraphGapPx = 24f,
            headingSizeScale = 1.25f,
            chapterTitleTopMarginLines = 1.0f,
            chapterTitleBottomMarginLines = 0.6f,
            baseFontSizeSp = 16f,
            contentWidthPx = 960f,
            density = 2.75f,
            respectPublisherStyles = true,
        )

    private fun heading(
        text: String,
        level: Int = 1,
    ) = IrBlock.Heading(
        level = level,
        id = "",
        style = IrBlockStyle(),
        inlines = listOf(IrInline.Text(text, IrInlineStyle())),
    )

    private fun paragraph(text: String) =
        IrBlock.Paragraph(
            id = "",
            style = IrBlockStyle(),
            inlines = listOf(IrInline.Text(text, IrInlineStyle())),
        )

    private fun image(
        resourcePath: String,
        alt: String,
        widthPx: Int,
        heightPx: Int,
    ) = IrBlock.Image(
        id = "",
        resourcePath = resourcePath,
        alt = alt,
        caption = "",
        widthPx = widthPx,
        heightPx = heightPx,
    )

    private fun chapter(
        index: Int,
        title: String,
        blocks: List<IrBlock>,
    ) = BookIrChapter(
        chapterIndex = index,
        href = "xhtml/ch$index.xhtml",
        title = title,
        fallbackReason = IrFallbackReason.NONE,
        fallbackDetail = "",
        blocks = blocks,
    )

    private fun pageSignature(page: RenderedPage): String =
        buildString {
            append(page.firstLineIndex)
            append(':')
            append(page.charOffsetInLine)
            append('|')
            append(
                page.blocks.joinToString(",") { blk ->
                    when (blk) {
                        is TextBlock.Heading -> "H(${blk.text})"
                        is TextBlock.Paragraph -> "P(${blk.text.take(24)}:${blk.text.length})"
                        is TextBlock.Image -> "I(${blk.resourcePath})"
                        is TextBlock.ThematicBreak -> "HR"
                        is TextBlock.PageBreak -> "PB"
                        else -> blk::class.simpleName.orEmpty()
                    }
                },
            )
        }

    private fun buildVisualEpubFixture(): Pair<BookIrManifest, List<BookIrChapter>> {
        val chapters =
            listOf(
                chapter(
                    index = 0,
                    title = "Cover",
                    blocks = listOf(image("OEBPS/images/cover.jpg", "Cover", 1200, 1500)),
                ),
                chapter(
                    index = 1,
                    title = "Half Title",
                    blocks = listOf(image("OEBPS/images/halftitle.jpg", "Half Title", 1200, 1500)),
                ),
                chapter(
                    index = 2,
                    title = "Contents",
                    blocks =
                        listOf(heading("Contents")) +
                            (1..18).map { idx ->
                                paragraph("Section $idx: Strength training anatomy and exercise mechanics overview.")
                            },
                ),
                chapter(
                    index = 3,
                    title = "How to Use This Book",
                    blocks =
                        listOf(
                            heading("How to Use This Book"),
                            paragraph("This visual guide explains muscle mechanics, exercise form, and programming."),
                        ),
                ),
                chapter(
                    index = 4,
                    title = "Introduction",
                    blocks =
                        listOf(
                            heading("Introduction"),
                            paragraph(
                                "Strength training builds muscle mass, bone density, and joint resilience. ".repeat(8),
                            ),
                            IrBlock.PageBreak,
                            image("OEBPS/images/Page-006_1.jpg", "Introduction diagram", 1200, 900),
                            paragraph(
                                "Progressive overload drives long-term adaptation across every training block. ".repeat(6),
                            ),
                        ),
                ),
                chapter(
                    index = 5,
                    title = "Human Physiology",
                    blocks =
                        listOf(
                            heading("Human Physiology"),
                            image("OEBPS/images/Page-010_1.jpg", "Physiology", 1000, 1200),
                            paragraph(
                                "Skeletal muscle fibers contract via actin and myosin cross-bridge cycling. ".repeat(8),
                            ),
                        ),
                ),
            )
        val manifest =
            BookIrManifest(
                format = IrBookFormatKind.EPUB,
                title = "Science of Strength Training",
                author = "Austin Current",
                language = "en",
                coverResource = "OEBPS/images/cover.jpg",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                chapters =
                    chapters.map { ch ->
                        IrChapterRef(
                            index = ch.chapterIndex,
                            href = ch.href,
                            title = ch.title,
                            estimatedChars = 1_000,
                        )
                    },
                toc = emptyList(),
            )
        return manifest to chapters
    }

    @Test
    fun `chapter pages stay bit-for-bit identical across forward and backward window shifts`() =
        runBlocking {
            val (manifest, chapters) = buildVisualEpubFixture()
            val starts = IntArray(chapters.size) { it * 1_000 }
            val totalLines = chapters.size * 1_000

            suspend fun paginateSlice(range: IntRange): List<RenderedPage> {
                val analyzed =
                    NativeBookIrSession.buildWindowAnalyzedTextBook(
                        manifest = manifest,
                        indexedChapters = range.map { idx -> idx to chapters[idx] },
                        chapterStartLines = starts,
                        totalVirtualLines = totalLines,
                    )
                return paginateBlocksForViewport(analyzed.blocks, phoneMetrics)
            }

            val initialPages = paginateSlice(0..1)
            val expandedPages = paginateSlice(0..3)
            val shiftedForwardPages = paginateSlice(2..5)
            val shiftedBackPages = paginateSlice(0..4)

            // Turning from page 0 -> page 1 triggers [0..1] -> [0..3]; page 0 and page 1 must NOT mutate.
            assertEquals(2, initialPages.size)
            assertEquals(pageSignature(initialPages[0]), pageSignature(expandedPages[0]))
            assertEquals(pageSignature(initialPages[1]), pageSignature(expandedPages[1]))
            assertEquals(pageSignature(initialPages[0]), pageSignature(shiftedBackPages[0]))
            assertEquals(pageSignature(initialPages[1]), pageSignature(shiftedBackPages[1]))

            // Every page belonging to chapters 2 and 3 must be identical whether the window starts at 0 or 2.
            val ch23InExpanded = expandedPages.filter { it.firstLineIndex in 2_000 until 4_000 }.map(::pageSignature)
            val ch23InShiftedForward =
                shiftedForwardPages.filter { it.firstLineIndex in 2_000 until 4_000 }.map(::pageSignature)
            val ch23InShiftedBack = shiftedBackPages.filter { it.firstLineIndex in 2_000 until 4_000 }.map(::pageSignature)
            assertTrue(ch23InExpanded.isNotEmpty())
            assertEquals(ch23InExpanded, ch23InShiftedForward)
            assertEquals(ch23InExpanded, ch23InShiftedBack)

            // Anchor resolution across a forward shift + backward turn lands on the exact same page.
            val anchor = expandedPages[2]
            val resolvedAfterShift = resolvePageForAnchor(shiftedForwardPages, anchor.firstLineIndex, anchor.charOffsetInLine)
            assertEquals(pageSignature(anchor), pageSignature(shiftedForwardPages[resolvedAfterShift]))
        }

    @Test
    fun `explicit PageBreak flushes page without creating blank pages`() =
        runBlocking {
            val blocks =
                listOf(
                    TextBlock.PageBreak(index = 0, lineIndex = 0, progression = 0.0),
                    TextBlock.Paragraph(index = 1, lineIndex = 1, progression = 0.2, text = "First page"),
                    TextBlock.PageBreak(index = 2, lineIndex = 2, progression = 0.4),
                    TextBlock.PageBreak(index = 3, lineIndex = 3, progression = 0.5),
                    TextBlock.Paragraph(index = 4, lineIndex = 4, progression = 0.8, text = "Second page"),
                    TextBlock.PageBreak(index = 5, lineIndex = 5, progression = 1.0),
                )
            val pages = paginateBlocksForViewport(blocks, phoneMetrics)
            assertEquals(2, pages.size)
            assertEquals(1, pages[0].firstLineIndex)
            assertEquals(4, pages[1].firstLineIndex)
        }

    @Test
    fun `resolveWindowShiftDirection never overlaps forward and backward zones on short windows`() {
        for (itemCount in listOf(2, 4, 6, 10, 12, 16)) {
            // Start of window must shift backward (-1), NEVER forward (+1), even when itemCount <= prefetchMargin.
            assertEquals(
                "itemCount=$itemCount at index 0 should shift backward",
                -1,
                resolveWindowShiftDirection(
                    currentIndex = 0,
                    itemCount = itemCount,
                    prefetchMargin = 12,
                    hasMoreBefore = true,
                    hasMoreAfter = true,
                ),
            )
            // End of window must shift forward (+1).
            assertEquals(
                "itemCount=$itemCount at last index should shift forward",
                1,
                resolveWindowShiftDirection(
                    currentIndex = itemCount - 1,
                    itemCount = itemCount,
                    prefetchMargin = 12,
                    hasMoreBefore = true,
                    hasMoreAfter = true,
                ),
            )
            // Middle of window (>= 4 pages) must be a stable no-shift zone.
            if (itemCount >= 4) {
                assertEquals(
                    "itemCount=$itemCount at middle should not shift",
                    0,
                    resolveWindowShiftDirection(
                        currentIndex = itemCount / 2,
                        itemCount = itemCount,
                        prefetchMargin = 12,
                        hasMoreBefore = true,
                        hasMoreAfter = true,
                    ),
                )
            }
        }

        // Large window preserves full prefetchMargin = 12 on both ends with a wide middle safe zone.
        assertEquals(-1, resolveWindowShiftDirection(11, 60, 12, hasMoreBefore = true, hasMoreAfter = true))
        assertEquals(0, resolveWindowShiftDirection(12, 60, 12, hasMoreBefore = true, hasMoreAfter = true))
        assertEquals(0, resolveWindowShiftDirection(47, 60, 12, hasMoreBefore = true, hasMoreAfter = true))
        assertEquals(1, resolveWindowShiftDirection(48, 60, 12, hasMoreBefore = true, hasMoreAfter = true))
    }

    @Test
    fun `textBlockCharacterOffsets keeps continuous keys unique across empty-text blocks`() {
        val blocks =
            listOf(
                TextBlock.PageBreak(index = 0, lineIndex = 1000, progression = 0.1),
                TextBlock.Image(index = 1, lineIndex = 1000, progression = 0.1, resourcePath = "a.jpg"),
                TextBlock.ThematicBreak(index = 2, lineIndex = 1000, progression = 0.1),
                TextBlock.Paragraph(index = 3, lineIndex = 1000, progression = 0.1, text = "Caption"),
            )
        val offsets = textBlockCharacterOffsets(blocks)
        val keys = blocks.indices.map { i -> continuousBlockKey(blocks[i].lineIndex, offsets[i]) }
        assertEquals(blocks.size, keys.toSet().size)
    }

    @Test
    fun `image dimension resolver populates zero-sized EPUB images and prevents overpacking pages`() =
        runBlocking {
            val ch =
                chapter(
                    index = 0,
                    title = "Muscles",
                    blocks =
                        listOf(
                            image("OEBPS/images/fig1.jpg", "Fig 1", 0, 0),
                            image("OEBPS/images/fig2.jpg", "Fig 2", 0, 0),
                        ),
                )
            val manifest =
                BookIrManifest(
                    format = IrBookFormatKind.EPUB,
                    title = "Science of Strength Training",
                    author = "Austin Current",
                    language = "en",
                    coverResource = "",
                    fallbackReason = IrFallbackReason.NONE,
                    fallbackDetail = "",
                    chapters = listOf(IrChapterRef(0, ch.href, ch.title, 500)),
                    toc = emptyList(),
                )
            val analyzed =
                NativeBookIrSession.buildWindowAnalyzedTextBook(
                    manifest = manifest,
                    indexedChapters = listOf(0 to ch),
                    chapterStartLines = intArrayOf(0),
                    totalVirtualLines = 1_000,
                    imageDimensionResolver = { 1200 to 1600 },
                )
            val images = analyzed.blocks.filterIsInstance<TextBlock.Image>()
            assertEquals(2, images.size)
            assertEquals(1200, images[0].widthPx)
            assertEquals(1600, images[0].heightPx)

            // Two tall portrait images (each capped near maxPageImageHeightDp) must not overpack a single page.
            val pages = paginateBlocksForViewport(analyzed.blocks, phoneMetrics)
            assertEquals(2, pages.size)

            // Even without probed dimensions, fallback height stays conservative so 2 unknown images never overpack.
            val unknownAnalyzed =
                NativeBookIrSession.buildWindowAnalyzedTextBook(
                    manifest = manifest,
                    indexedChapters = listOf(0 to ch),
                    chapterStartLines = intArrayOf(0),
                    totalVirtualLines = 1_000,
                )
            val unknownPages = paginateBlocksForViewport(unknownAnalyzed.blocks, phoneMetrics)
            assertEquals(2, unknownPages.size)
        }
}
