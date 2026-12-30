package com.linleon.reader.feature.reader.text

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.sp
import com.linleon.reader.feature.reader.ir.NativeBookIrSession
import com.linleon.reader.model.BookIrChapter
import com.linleon.reader.model.BookIrManifest
import com.linleon.reader.model.IrBlock
import com.linleon.reader.model.IrBlockStyle
import com.linleon.reader.model.IrBookFormatKind
import com.linleon.reader.model.IrChapterRef
import com.linleon.reader.model.IrCssLength
import com.linleon.reader.model.IrCssLengthUnit
import com.linleon.reader.model.IrFallbackReason
import com.linleon.reader.model.IrFontFamilyKind
import com.linleon.reader.model.IrInline
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.IrMathFormat
import com.linleon.reader.model.IrTextAlign
import com.linleon.reader.model.IrTextSpan
import com.linleon.reader.model.IrTocNode
import com.linleon.reader.model.IrTypographyFlags
import com.linleon.reader.model.IrTypographyRecord
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.flattenIrInlines
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IrViewportFidelityTest {
    private val metrics = PageMetrics(20.0, 640f, 24f, 4f, 1.2f, 0f, 0f)

    @Test
    fun tableLastRowShouldPaginateAndBeVisible() =
        runBlocking {
            val rows = (1..60).map { listOf("Row $it", "Value $it") }
            val table = TextBlock.Table(index = 0, lineIndex = 0, progression = 0.0, rows = rows)
            val pages = paginateBlocksForViewport(listOf(table), metrics)
            assertTrue("60-row table should split across multiple pages", pages.size > 1)
            val allPaginatedRows =
                pages
                    .flatMap { it.blocks }
                    .filterIsInstance<TextBlock.Table>()
                    .flatMap { it.rows }
            assertEquals(60, allPaginatedRows.size)
            assertEquals(listOf("Row 60", "Value 60"), allPaginatedRows.last())
            val lastPageTables = pages.last().blocks.filterIsInstance<TextBlock.Table>()
            assertTrue("Last page of split table should retain trailing rows", lastPageTables.isNotEmpty())
            assertEquals(listOf("Row 60", "Value 60"), lastPageTables.last().rows.last())
        }

    @Test
    fun splitBoldSpanShouldMoveToContinuation() =
        runBlocking {
            val text = "国".repeat(550) + "CHECK"
            val block =
                TextBlock.Paragraph(
                    index = 0,
                    lineIndex = 0,
                    progression = 0.0,
                    text = text,
                    spans = listOf(IrTextSpan(550, 555, IrInlineStyle(flags = IrInlineStyle.FLAG_BOLD))),
                )
            val pages = paginateBlocksForViewport(listOf(block), metrics)
            assertEquals(2, pages.size)
            val first = pages[0].blocks.single() as TextBlock.Paragraph
            val end = pages[1].blocks.single() as TextBlock.Paragraph
            assertTrue("First page should not carry out-of-range continuation span", first.spans.isEmpty())
            assertEquals(1, end.spans.size)
            assertEquals(end.text.indexOf("CHECK"), end.spans.single().start)
            assertEquals(end.text.indexOf("CHECK") + "CHECK".length, end.spans.single().end)
        }

    @Test
    fun tocAnchorResolvesToTargetBlockLine() {
        val manifest =
            BookIrManifest(
                format = IrBookFormatKind.EPUB,
                title = "Anchor Test",
                author = "Author",
                language = "en",
                coverResource = "",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                chapters = listOf(IrChapterRef(0, "ch1.xhtml", "Ch 1", 200)),
                toc =
                    listOf(
                        IrTocNode("Start", "ch1.xhtml", 0, "", 0),
                        IrTocNode("Section Two", "ch1.xhtml#sec2", 0, "sec2", 1),
                    ),
            )
        val chapter =
            BookIrChapter(
                chapterIndex = 0,
                href = "ch1.xhtml",
                title = "Ch 1",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                blocks =
                    listOf(
                        IrBlock.Paragraph("p0", IrBlockStyle(), listOf(IrInline.Text("Intro", IrInlineStyle()))),
                        IrBlock.Paragraph("p1", IrBlockStyle(), listOf(IrInline.Text("Middle", IrInlineStyle()))),
                        IrBlock.Heading(2, "sec2", IrBlockStyle(), listOf(IrInline.Text("Section Two", IrInlineStyle()))),
                    ),
            )
        val analyzed = NativeBookIrSession.buildAnalyzedTextBook(manifest, listOf(chapter))
        assertEquals("line:0", analyzed.tocItems[0].href)
        assertEquals("line:2", analyzed.tocItems[1].href)
    }

    @Test
    fun inlineMathPreservesStructure() {
        val (fracText, _) =
            flattenIrInlines(
                listOf(IrInline.Math(IrMathFormat.MATH_ML, "<math><mfrac><mi>x</mi><mn>2</mn></mfrac></math>")),
            )
        val (supText, _) =
            flattenIrInlines(
                listOf(IrInline.Math(IrMathFormat.MATH_ML, "<math><msup><mi>x</mi><mn>2</mn></msup></math>")),
            )
        assertNotEquals(fracText, supText)
        assertTrue(fracText.contains("/"))
        assertTrue(supText.contains("^"))
    }

    @Test
    fun applyTypographyGatesPublisherStylesAndPrefersEmbeddedFonts() {
        val base =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = 18.sp,
                lineHeight = 27.sp,
                textAlign = TextAlign.Start,
            )
        val typo =
            IrTypographyRecord(
                blockIndex = 0,
                presentFlags =
                    IrTypographyFlags.FONT_SIZE or
                        IrTypographyFlags.FONT_FAMILY or
                        IrTypographyFlags.TEXT_INDENT or
                        IrTypographyFlags.TEXT_ALIGN or
                        IrTypographyFlags.FONT_STYLE,
                fontSizeX100 = 150,
                fontStyle = 1,
                textAlign = IrTextAlign.JUSTIFY,
                textIndent = IrCssLength(IrCssLengthUnit.EM, 200),
                fontFamilyKind = IrFontFamilyKind.SERIF,
                fontFamilyName = "Bookerly",
            )
        val embedded = mapOf("bookerly" to FontFamily.Cursive)

        val respected = applyTypographyToTextStyle(base, typo, 18f, respectPublisherStyles = true, embeddedFonts = embedded)
        assertEquals(27.sp, respected.fontSize)
        assertEquals(FontFamily.Cursive, respected.fontFamily)
        assertEquals(TextAlign.Justify, respected.textAlign)
        assertEquals(TextIndent(firstLine = 54.sp), respected.textIndent)
        assertEquals(FontStyle.Italic, respected.fontStyle)

        val ignored = applyTypographyToTextStyle(base, typo, 18f, respectPublisherStyles = false, embeddedFonts = embedded)
        assertEquals(18.sp, ignored.fontSize)
        assertEquals(FontFamily.SansSerif, ignored.fontFamily)
        assertEquals(TextAlign.Start, ignored.textAlign)
        assertEquals(base.textIndent, ignored.textIndent)
        assertEquals(FontStyle.Italic, ignored.fontStyle)
    }

    @Test
    fun sfntMagicValidationAcceptsTtfOtfAndRejectsGarbage() {
        val ttf = byteArrayOf(0x00, 0x01, 0x00, 0x00, 0, 1, 0, 0, 0, 0, 0, 0)
        val otf = "OTTO00000000".toByteArray()
        val woff = "wOFF00000000".toByteArray()
        assertTrue(NativeBookIrSession.isValidSfntFont(ttf))
        assertTrue(NativeBookIrSession.isValidSfntFont(otf))
        assertFalse(NativeBookIrSession.isValidSfntFont(woff))
        assertFalse(NativeBookIrSession.isValidSfntFont(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun inlineSpanResolvesEmbeddedCustomFontWhenRespectingPublisherStyles() {
        val iconFont = FontFamily.Cursive
        val embedded = mapOf("dk eyewitness travelfont" to iconFont)
        val (text, spans) =
            flattenIrInlines(
                listOf(
                    IrInline.Text(
                        text = "n",
                        style = IrInlineStyle(fontFamilyName = "DK Eyewitness Travelfont"),
                    ),
                    IrInline.Text(
                        text = " Double-tap image to read the labels",
                        style = IrInlineStyle(),
                    ),
                ),
            )
        assertEquals("n Double-tap image to read the labels", text)
        assertEquals(1, spans.size)
        assertEquals(0, spans[0].start)
        assertEquals(1, spans[0].end)

        val respected =
            irSpanToStyle(
                span = spans[0],
                accentColor = Color.Blue,
                codeBg = Color.LightGray,
                respectPublisherStyles = true,
                irEmbeddedFonts = embedded,
            )
        assertEquals(iconFont, respected.fontFamily)

        val ignored =
            irSpanToStyle(
                span = spans[0],
                accentColor = Color.Blue,
                codeBg = Color.LightGray,
                respectPublisherStyles = false,
                irEmbeddedFonts = embedded,
            )
        assertEquals(null, ignored.fontFamily)
    }
}
