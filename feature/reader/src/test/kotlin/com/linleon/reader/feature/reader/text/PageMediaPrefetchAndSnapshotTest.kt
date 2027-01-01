package com.linleon.reader.feature.reader.text

import androidx.compose.ui.text.style.TextOverflow
import com.linleon.reader.feature.reader.pageturn.ComposePageBitmapCache
import com.linleon.reader.model.HeadingSource
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.IrMathFormat
import com.linleon.reader.model.IrTextSpan
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextTableCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageMediaPrefetchAndSnapshotTest {
    @Test
    fun collectPageImagePathsIncludesBlockAndInlineImagesAcrossAllBlockTypes() {
        val plain = IrInlineStyle()
        val blocks =
            listOf(
                TextBlock.Image(
                    index = 0,
                    lineIndex = 0,
                    progression = 0.0,
                    resourcePath = "images/hero.png",
                ),
                TextBlock.Heading(
                    index = 1,
                    lineIndex = 1,
                    progression = 0.1,
                    level = 2,
                    text = "DK Common mistakes",
                    source = HeadingSource.EXPLICIT_MARKDOWN,
                    spans =
                        listOf(
                            IrTextSpan(
                                start = 0,
                                end = 2,
                                style = plain,
                                inlineImagePath = "images/icon_warning.png",
                                inlineImageAlt = "DK",
                            ),
                        ),
                ),
                TextBlock.Paragraph(
                    index = 2,
                    lineIndex = 2,
                    progression = 0.2,
                    text = "Note icon and repeat",
                    spans =
                        listOf(
                            IrTextSpan(start = 0, end = 4, style = plain, inlineImagePath = "images/icon_info.png"),
                            IrTextSpan(start = 5, end = 9, style = plain, inlineImagePath = "images/icon_warning.png"),
                            IrTextSpan(start = 10, end = 14, style = plain, inlineImagePath = "   "),
                        ),
                ),
                TextBlock.ListItem(
                    index = 3,
                    lineIndex = 3,
                    progression = 0.3,
                    marker = "•",
                    text = "Step",
                    spans = listOf(IrTextSpan(start = 0, end = 4, style = plain, inlineImagePath = "images/bullet.png")),
                ),
                TextBlock.BlockQuote(
                    index = 4,
                    lineIndex = 4,
                    progression = 0.4,
                    text = "Quote",
                    spans = listOf(IrTextSpan(start = 0, end = 5, style = plain, inlineImagePath = "images/quote.png")),
                ),
                TextBlock.Table(
                    index = 5,
                    lineIndex = 5,
                    progression = 0.5,
                    rows = listOf(listOf("Cell")),
                    richRows =
                        listOf(
                            listOf(
                                TextTableCell(
                                    text = "Cell",
                                    spans = listOf(IrTextSpan(start = 0, end = 4, style = plain, inlineImagePath = "images/cell.png")),
                                ),
                            ),
                        ),
                ),
            )

        val paths = collectPageImagePaths(blocks)

        assertEquals(
            listOf(
                "images/hero.png",
                "images/icon_warning.png",
                "images/icon_info.png",
                "images/bullet.png",
                "images/quote.png",
                "images/cell.png",
            ),
            paths,
        )
    }

    @Test
    fun composePageBitmapCacheInvalidatesWhenSignatureChangesForEmbeddedFonts() {
        val cache = ComposePageBitmapCache<String>(maxEntries = 4)
        val pagesRef = Any()
        val gen1 = cache.configure(1080, 2400, listOf("theme", emptyMap<String, Any>()), pagesRef)
        cache.put(pageIndex = 0, generation = gen1, bitmap = "page-with-fallback-font")
        assertEquals("page-with-fallback-font", cache.getCached(0))

        val gen2 = cache.configure(1080, 2400, listOf("theme", mapOf("dk-icons" to "loaded")), pagesRef)
        assertNull(cache.getCached(0))
        cache.put(pageIndex = 0, generation = gen2, bitmap = "page-with-embedded-font")
        assertEquals("page-with-embedded-font", cache.getCached(0))
    }

    @Test
    fun splitParagraphWithContinuationUsesVisibleOverflowToPreserveDescenders() {
        assertEquals(TextOverflow.Visible, resolveSplitParagraphOverflow(useContinuation = true))
        assertEquals(TextOverflow.Clip, resolveSplitParagraphOverflow(useContinuation = false))
    }

    @Test
    fun collectPageMathRequestsIncludesBlockAndInlineMathWithMatchingCacheParams() {
        val plain = IrInlineStyle()
        val textInk = 0xFF111111.toInt()
        val accentInk = 0xB8111111.toInt()
        val baseSp = 18f
        val blocks =
            listOf(
                TextBlock.Math(
                    index = 0,
                    lineIndex = 0,
                    progression = 0.0,
                    source = "E = mc^2",
                    format = IrMathFormat.LATEX,
                    display = true,
                ),
                TextBlock.Paragraph(
                    index = 1,
                    lineIndex = 1,
                    progression = 0.2,
                    text = "Inline x+1 and repeat x+1",
                    spans =
                        listOf(
                            IrTextSpan(start = 7, end = 10, style = plain, mathSource = "x+1", mathFormat = IrMathFormat.LATEX),
                            IrTextSpan(start = 22, end = 25, style = plain, mathSource = "x+1", mathFormat = IrMathFormat.LATEX),
                        ),
                ),
                TextBlock.BlockQuote(
                    index = 2,
                    lineIndex = 2,
                    progression = 0.4,
                    text = "Quote y",
                    spans =
                        listOf(
                            IrTextSpan(start = 6, end = 7, style = plain, mathSource = "y", mathFormat = IrMathFormat.MATH_ML),
                        ),
                ),
                TextBlock.Table(
                    index = 3,
                    lineIndex = 3,
                    progression = 0.6,
                    rows = listOf(listOf("z")),
                    richRows =
                        listOf(
                            listOf(
                                TextTableCell(
                                    text = "z",
                                    spans =
                                        listOf(
                                            IrTextSpan(
                                                start = 0,
                                                end = 1,
                                                style = plain,
                                                mathSource = "z",
                                                mathFormat = IrMathFormat.LATEX,
                                            ),
                                        ),
                                ),
                            ),
                        ),
                ),
            )

        val requests =
            collectPageMathRequests(
                blocks = blocks,
                baseFontSizeSp = baseSp,
                headingSizeScale = 1f,
                textInkArgb = textInk,
                accentInkArgb = accentInk,
                spToPx = { it * 2f },
            )

        assertEquals(
            listOf(
                PageMathPrefetchRequest(
                    source = "E = mc^2",
                    format = IrMathFormat.LATEX,
                    display = true,
                    fontSizePx = baseSp * 1.12f * 2f,
                    maxWidthPx = 1400,
                    inkColorArgb = textInk,
                ),
                PageMathPrefetchRequest(
                    source = "x+1",
                    format = IrMathFormat.LATEX,
                    display = false,
                    fontSizePx = baseSp * 1.05f * 2f,
                    maxWidthPx = 1200,
                    inkColorArgb = textInk,
                ),
                PageMathPrefetchRequest(
                    source = "y",
                    format = IrMathFormat.MATH_ML,
                    display = false,
                    fontSizePx = baseSp * 1.05f * 2f,
                    maxWidthPx = 1200,
                    inkColorArgb = accentInk,
                ),
                PageMathPrefetchRequest(
                    source = "z",
                    format = IrMathFormat.LATEX,
                    display = false,
                    fontSizePx = baseSp * 0.88f * 1.05f * 2f,
                    maxWidthPx = 1200,
                    inkColorArgb = textInk,
                ),
            ),
            requests,
        )
    }

    @Test
    fun collectPageSvgRequestsCollectsAndDeduplicatesSvgBlocks() {
        val ink = 0xFF222222.toInt()
        val blocks =
            listOf(
                TextBlock.Svg(
                    index = 0,
                    lineIndex = 0,
                    progression = 0.0,
                    svgXml = "<svg><rect/></svg>",
                    widthPx = 640,
                ),
                TextBlock.Svg(
                    index = 1,
                    lineIndex = 1,
                    progression = 0.1,
                    svgXml = "<svg><rect/></svg>",
                    widthPx = 640,
                ),
                TextBlock.Svg(
                    index = 2,
                    lineIndex = 2,
                    progression = 0.2,
                    svgXml = "<svg><circle/></svg>",
                    widthPx = 0,
                ),
            )

        assertEquals(
            listOf(
                PageSvgPrefetchRequest(svgXml = "<svg><rect/></svg>", maxWidthPx = 640, inkColorArgb = ink),
                PageSvgPrefetchRequest(svgXml = "<svg><circle/></svg>", maxWidthPx = 1080, inkColorArgb = ink),
            ),
            collectPageSvgRequests(blocks, ink),
        )
    }
}
