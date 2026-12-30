package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BookIrCodecTest {
    @Test
    fun decodeManifestRoundTripsExpectedFields() {
        val out = BinaryWriter()
        out.writeHeader(kind = 1)
        out.writeU8(IrBookFormatKind.EPUB.code)
        out.writeString("Test Book")
        out.writeString("Jane Doe")
        out.writeString("en")
        out.writeString("images/cover.jpg")
        out.writeU8(IrFallbackReason.NONE.code)
        out.writeString("")
        // 1 chapter
        out.writeU32(1)
        out.writeU32(0)
        out.writeString("ch1.xhtml")
        out.writeString("Chapter 1")
        out.writeU32(1200)
        // 1 toc item
        out.writeU32(1)
        out.writeString("Chapter 1")
        out.writeString("ch1.xhtml")
        out.writeU32(0)
        out.writeString("")
        out.writeU8(1)

        val manifest = BookIrBinaryCodec.decodeManifest(out.toByteArray()).getOrThrow()
        assertEquals(IrBookFormatKind.EPUB, manifest.format)
        assertEquals("Test Book", manifest.title)
        assertEquals("Jane Doe", manifest.author)
        assertEquals("en", manifest.language)
        assertEquals("images/cover.jpg", manifest.coverResource)
        assertEquals(IrFallbackReason.NONE, manifest.fallbackReason)
        assertFalse(manifest.fallbackReason.requiresFallback)
        assertEquals(1, manifest.chapters.size)
        assertEquals("Chapter 1", manifest.chapters.first().title)
        assertEquals("ch1.xhtml", manifest.chapters.first().href)
        assertEquals(1200, manifest.chapters.first().estimatedChars)
        assertEquals(1, manifest.toc.size)
        assertEquals("Chapter 1", manifest.toc.first().title)
    }

    @Test
    fun decodeChapterAndFlattenSpansWorksForRichBlocks() {
        val out = BinaryWriter()
        out.writeHeader(kind = 2)
        out.writeU32(0)
        out.writeString("ch1.xhtml")
        out.writeString("Chapter 1")
        out.writeU8(IrFallbackReason.NONE.code)
        out.writeString("")
        // 3 blocks: Heading, Paragraph, Image
        out.writeU32(3)

        // Block 0: Heading (tag = 0)
        out.writeU8(0)
        out.writeU8(1) // level 1
        out.writeString("h1") // id
        out.writeBlockStyle(IrTextAlign.INHERIT.code, 0, 0, 0)
        out.writeU32(1) // 1 inline
        out.writeU8(0) // Text inline
        out.writeString("Opening")
        out.writeStyle(IrInlineStyle.FLAG_BOLD, 0, 100)

        // Block 1: Paragraph (tag = 1)
        out.writeU8(1)
        out.writeString("p1") // id
        out.writeBlockStyle(IrTextAlign.JUSTIFY.code, 200, 0, 0)
        out.writeU32(2) // 2 inlines
        out.writeU8(0) // Text
        out.writeString("Hello ")
        out.writeStyle(0, 0, 100)
        out.writeU8(1) // Link
        out.writeString("world")
        out.writeString("https://example.com")
        out.writeStyle(IrInlineStyle.FLAG_ITALIC, 0, 100)

        // Block 2: Image (tag = 5)
        out.writeU8(5)
        out.writeString("img1") // id
        out.writeString("images/fig1.png")
        out.writeString("Figure 1")
        out.writeString("A sample figure")
        out.writeU32(800)
        out.writeU32(600)

        val chapter = BookIrBinaryCodec.decodeChapter(out.toByteArray()).getOrThrow()
        assertEquals(3, chapter.blocks.size)

        val heading = chapter.blocks[0] as IrBlock.Heading
        assertEquals(1, heading.level)
        val (headingText, headingSpans) = flattenIrInlines(heading.inlines)
        assertEquals("Opening", headingText)
        assertEquals(1, headingSpans.size)
        assertTrue(headingSpans[0].style.isBold)

        val paragraph = chapter.blocks[1] as IrBlock.Paragraph
        assertEquals(IrTextAlign.JUSTIFY, paragraph.style.align)
        val (pText, pSpans) = flattenIrInlines(paragraph.inlines)
        assertEquals("Hello world", pText)
        assertEquals(1, pSpans.size)
        assertEquals(6, pSpans[0].start)
        assertEquals(11, pSpans[0].end)
        assertTrue(pSpans[0].style.isItalic)
        assertEquals("https://example.com", pSpans[0].linkHref)

        val image = chapter.blocks[2] as IrBlock.Image
        assertEquals("images/fig1.png", image.resourcePath)
        assertEquals("Figure 1", image.alt)
        assertEquals("A sample figure", image.caption)
        assertEquals(800, image.widthPx)
        assertEquals(600, image.heightPx)
    }

    @Test
    fun renderEngineModeMapCodecRoundTrips() {
        val original =
            mapOf(
                "book-1" to BookRenderEngineMode.FAST_IR,
                "book-2" to BookRenderEngineMode.COMPATIBILITY_WEBVIEW,
            )
        val encoded = BookRenderEngineModeCodec.encodeMap(original)
        val decoded = BookRenderEngineModeCodec.decodeMap(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun decodeV2ChapterSupportsSvgAndMathBlocksAndInlineMath() {
        val out = BinaryWriter()
        out.writeHeader(kind = 2, version = 2)
        out.writeU32(0)
        out.writeString("math.xhtml")
        out.writeString("Equations")
        out.writeU8(IrFallbackReason.NONE.code)
        out.writeString("")
        out.writeU32(3)

        // Block 0: Paragraph with inline Math
        out.writeU8(1)
        out.writeString("p1")
        out.writeBlockStyle(IrTextAlign.INHERIT.code, 0, 0, 0)
        out.writeU32(2)
        out.writeU8(0)
        out.writeString("Energy: ")
        out.writeStyle(0, 0, 100)
        out.writeU8(5) // Inline::Math
        out.writeU8(IrMathFormat.LATEX.code)
        out.writeString("E=mc^2")

        // Block 1: Svg (tag = 9)
        out.writeU8(9)
        out.writeString("svg1")
        out.writeString("<svg width=\"100\" height=\"50\"><circle cx=\"25\" cy=\"25\" r=\"20\"/></svg>")
        out.writeU32(100)
        out.writeU32(50)
        out.writeString("Circle")

        // Block 2: Math (tag = 10)
        out.writeU8(10)
        out.writeString("m1")
        out.writeU8(IrMathFormat.MATH_ML.code)
        out.writeU8(1)
        out.writeString("<math><mfrac><mi>a</mi><mi>b</mi></mfrac></math>")

        val chapter = BookIrBinaryCodec.decodeChapter(out.toByteArray()).getOrThrow()
        assertEquals(3, chapter.blocks.size)

        val p = chapter.blocks[0] as IrBlock.Paragraph
        val (pText, pSpans) = flattenIrInlines(p.inlines)
        assertEquals("Energy: E=mc^2", pText)
        assertEquals(1, pSpans.size)
        assertTrue(pSpans[0].style.isItalic)

        val svg = chapter.blocks[1] as IrBlock.Svg
        assertEquals(100, svg.widthPx)
        assertEquals(50, svg.heightPx)
        assertEquals("Circle", svg.alt)
        assertTrue(svg.svgXml.contains("<circle"))

        val math = chapter.blocks[2] as IrBlock.Math
        assertEquals(IrMathFormat.MATH_ML, math.format)
        assertTrue(math.display)
        assertTrue(math.source.contains("<mfrac>"))
    }

    @Test
    fun decodeV3ManifestAndChapterSupportsDirectionStructuredTablesFootnotesAndInternalLinks() {
        val manifestOut = BinaryWriter()
        manifestOut.writeHeader(kind = 1, version = 3)
        manifestOut.writeU8(IrBookFormatKind.EPUB.code)
        manifestOut.writeString("RTL Book")
        manifestOut.writeString("Author")
        manifestOut.writeString("ar")
        manifestOut.writeString("")
        manifestOut.writeU8(IrFallbackReason.NONE.code)
        manifestOut.writeString("")
        manifestOut.writeU32(0)
        manifestOut.writeU32(0)
        manifestOut.writeU8(IrWritingDirection.RTL.code)

        val manifest = BookIrBinaryCodec.decodeManifest(manifestOut.toByteArray()).getOrThrow()
        assertEquals(IrWritingDirection.RTL, manifest.writingDirection)

        val chOut = BinaryWriter()
        chOut.writeHeader(kind = 2, version = 3)
        chOut.writeU32(0)
        chOut.writeString("ch1.xhtml")
        chOut.writeString("Ch 1")
        chOut.writeU8(IrFallbackReason.NONE.code)
        chOut.writeString("")
        chOut.writeU32(3)

        // Block 0: Paragraph with RTL direction and InternalLink (footnote)
        chOut.writeU8(1)
        chOut.writeString("p1")
        chOut.writeBlockStyleV3(IrTextAlign.END.code, 0, 0, 0, IrWritingDirection.RTL.code)
        chOut.writeU32(2)
        chOut.writeU8(0)
        chOut.writeString("Claim")
        chOut.writeStyle(0, 0, 100)
        chOut.writeU8(6) // InternalLink
        chOut.writeString("[1]")
        chOut.writeU32(0)
        chOut.writeString("fn-1")
        chOut.writeU8(1) // isFootnote = true
        chOut.writeStyle(IrInlineStyle.FLAG_SUP, 0, 100)

        // Block 1: Structured Table (tag = 6, v3)
        chOut.writeU8(6)
        chOut.writeString("tbl1")
        chOut.writeU32(1) // 1 row
        chOut.writeU8(1) // isHeader = true
        chOut.writeU32(1) // 1 cell
        chOut.writeU16(2) // colSpan = 2
        chOut.writeU16(1) // rowSpan = 1
        chOut.writeU8(IrTextAlign.CENTER.code)
        chOut.writeU32(1) // 1 inline
        chOut.writeU8(0)
        chOut.writeString("Header")
        chOut.writeStyle(IrInlineStyle.FLAG_BOLD, 0, 100)

        // Block 2: Footnote (tag = 11)
        chOut.writeU8(11)
        chOut.writeString("fn-1")
        chOut.writeString("1")
        chOut.writeU32(1)
        chOut.writeU8(0)
        chOut.writeString("Note text")
        chOut.writeStyle(0, 0, 100)

        val chapter = BookIrBinaryCodec.decodeChapter(chOut.toByteArray()).getOrThrow()
        assertEquals(3, chapter.blocks.size)

        val p = chapter.blocks[0] as IrBlock.Paragraph
        assertEquals(IrWritingDirection.RTL, p.style.direction)
        val (pText, pSpans) = flattenIrInlines(p.inlines)
        assertEquals("Claim[1]", pText)
        assertEquals(1, pSpans.size)
        assertEquals(0, pSpans[0].internalChapterIndex)
        assertEquals("fn-1", pSpans[0].internalAnchorId)
        assertTrue(pSpans[0].isFootnote)
        assertTrue(pSpans[0].style.isSup)

        val tbl = chapter.blocks[1] as IrBlock.Table
        assertEquals(1, tbl.rows.size)
        assertTrue(tbl.rows[0].isHeader)
        assertEquals(2, tbl.rows[0].cells[0].colSpan)
        assertEquals(IrTextAlign.CENTER, tbl.rows[0].cells[0].align)
        assertEquals("Header", tbl.rows[0].cells[0].plainText)
        assertEquals(listOf(listOf("Header")), tbl.plainRows)

        val fn = chapter.blocks[2] as IrBlock.Footnote
        assertEquals("fn-1", fn.id)
        assertEquals("1", fn.label)
        assertEquals("Note text", flattenIrInlines(fn.inlines).first)
    }

    private class BinaryWriter {
        private val out = ByteArrayOutputStream()

        fun writeHeader(
            kind: Int,
            version: Int = 1,
        ) {
            out.write("RBIR".toByteArray(Charsets.US_ASCII))
            writeU16(version)
            writeU8(kind)
        }

        fun writeU8(v: Int) {
            out.write(v and 0xFF)
        }

        fun writeU16(v: Int) {
            val buf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort())
            out.write(buf.array())
        }

        fun writeU32(v: Int) {
            val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v)
            out.write(buf.array())
        }

        fun writeString(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            writeU32(bytes.size)
            out.write(bytes)
        }

        fun writeStyle(
            flags: Int,
            colorArgb: Int,
            scaleX100: Int,
        ) {
            writeU16(flags)
            writeU32(colorArgb)
            writeU16(scaleX100)
        }

        fun writeBlockStyle(
            align: Int,
            indentEmX100: Int,
            marginTopEmX100: Int,
            marginBottomEmX100: Int,
        ) {
            writeU8(align)
            writeU16(indentEmX100)
            writeU16(marginTopEmX100)
            writeU16(marginBottomEmX100)
        }

        fun writeBlockStyleV3(
            align: Int,
            indentEmX100: Int,
            marginTopEmX100: Int,
            marginBottomEmX100: Int,
            direction: Int,
        ) {
            writeBlockStyle(align, indentEmX100, marginTopEmX100, marginBottomEmX100)
            writeU8(direction)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }
}
