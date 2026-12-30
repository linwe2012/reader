package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BookIrCodecTest {
    @Test
    fun decodeV4ManifestRoundTripsAndRejectsNonV4Versions() {
        val pool = StringPool()
        val identity =
            ByteWriter().apply {
                writeU8(IrBookFormatKind.EPUB.code)
                writeU8(IrFallbackReason.NONE.code)
                writeU8(IrWritingDirection.RTL.code)
                writeU8(0)
                writeStrRef(pool.intern("Test Book"))
                writeStrRef(pool.intern("Jane Doe"))
                writeStrRef(pool.intern("ar"))
                writeStrRef(pool.intern("images/cover.jpg"))
                writeStrRef(pool.intern(""))
            }
        val chapters =
            ByteWriter().apply {
                writeU32(0)
                writeStrRef(pool.intern("ch1.xhtml"))
                writeStrRef(pool.intern("Chapter 1"))
                writeU32(1200)
            }
        val toc =
            ByteWriter().apply {
                writeStrRef(pool.intern("Chapter 1"))
                writeStrRef(pool.intern("ch1.xhtml"))
                writeI32(0)
                writeStrRef(pool.intern("c1"))
                writeU8(1)
                writeBytes(ByteArray(3))
            }

        val wire =
            assembleV4Container(
                kind = KIND_MANIFEST,
                headerFlags = 0,
                sections =
                    listOf(
                        RawSec(1, SECTION_FLAG_REQUIRED, 1, identity.toByteArray()),
                        RawSec(2, SECTION_FLAG_REQUIRED, pool.count, pool.toByteArray()),
                        RawSec(3, SECTION_FLAG_REQUIRED, 1, chapters.toByteArray()),
                        RawSec(4, SECTION_FLAG_REQUIRED, 1, toc.toByteArray()),
                    ),
            )

        val manifest = BookIrBinaryCodec.decodeManifest(wire).getOrThrow()
        assertEquals(IrBookFormatKind.EPUB, manifest.format)
        assertEquals("Test Book", manifest.title)
        assertEquals("Jane Doe", manifest.author)
        assertEquals("ar", manifest.language)
        assertEquals("images/cover.jpg", manifest.coverResource)
        assertEquals(IrWritingDirection.RTL, manifest.writingDirection)
        assertFalse(manifest.fallbackReason.requiresFallback)
        assertEquals(1, manifest.chapters.size)
        assertEquals("Chapter 1", manifest.chapters.first().title)
        assertEquals("ch1.xhtml", manifest.chapters.first().href)
        assertEquals(1200, manifest.chapters.first().estimatedChars)
        assertEquals(1, manifest.toc.size)
        assertEquals("c1", manifest.toc.first().anchorId)

        // Reject v3 and v5 headers
        val badV3 = wire.copyOf()
        badV3[4] = 3
        badV3[5] = 0
        assertTrue(BookIrBinaryCodec.decodeManifest(badV3).isFailure)

        val badV5 = wire.copyOf()
        badV5[4] = 5
        badV5[5] = 0
        assertTrue(BookIrBinaryCodec.decodeManifest(badV5).isFailure)
    }

    @Test
    fun decodeV4ChapterSupportsAllBlocksFontFamilySelectiveSkipAndOptionalDiscard() {
        val wire = buildSampleV4ChapterWire()

        // Full decode with all layout features
        val full = BookIrBinaryCodec.decodeChapterFull(wire, IrLayoutFeatures.ALL).getOrThrow()
        assertEquals(0, full.discardedPresentationSections)
        val ch = full.chapter
        assertEquals(4, ch.blocks.size)

        val heading = ch.blocks[0] as IrBlock.Heading
        assertEquals(1, heading.level)
        val (hText, hSpans) = flattenIrInlines(heading.inlines)
        assertEquals("Opening", hText)
        assertTrue(hSpans[0].style.isBold)
        assertEquals(IrFontFamilyKind.SANS_SERIF, hSpans[0].style.fontFamilyKind)
        assertEquals("DK Eyewitness Travelfont", hSpans[0].style.fontFamilyName)

        val p = ch.blocks[1] as IrBlock.Paragraph
        assertEquals(IrWritingDirection.RTL, p.style.direction)
        val (pText, pSpans) = flattenIrInlines(p.inlines)
        assertEquals("Claim[1]", pText)
        assertEquals(0, pSpans[0].internalChapterIndex)
        assertEquals("fn-1", pSpans[0].internalAnchorId)
        assertTrue(pSpans[0].isFootnote)

        val img = ch.blocks[2] as IrBlock.Image
        assertEquals("images/fig1.png", img.resourcePath)
        assertEquals(800, img.widthPx)

        val tbl = ch.blocks[3] as IrBlock.Table
        assertEquals(1, tbl.rows.size)
        assertEquals("Header", tbl.rows[0].cells[0].plainText)

        val ext = full.chapter.layoutExt
        assertNotNull(ext)
        assertEquals(2, ext!!.typography.size)
        assertEquals(IrFontFamilyKind.SERIF, ext.typography[0].fontFamilyKind)
        assertEquals("Georgia", ext.typography[0].fontFamilyName)
        assertEquals(135, ext.typography[0].fontSizeX100)
        assertEquals(1, ext.groups.size)
        assertEquals(1, ext.imageSizes.size)
        assertEquals(1, ext.tableHeaders.size)

        // Selective feature-mask skip: mask=0 skips all presentation sections
        val baseOnly = BookIrBinaryCodec.decodeChapterFull(wire, IrLayoutFeatures.NONE).getOrThrow()
        assertEquals(ch.blocks, baseOnly.chapter.blocks)
        assertNull(baseOnly.chapter.layoutExt)

        // Selective feature-mask: TYPOGRAPHY only
        val typoOnly = BookIrBinaryCodec.decodeChapterFull(wire, IrLayoutFeatures.TYPOGRAPHY).getOrThrow()
        val typoExt = typoOnly.chapter.layoutExt!!
        assertEquals(2, typoExt.typography.size)
        assertTrue(typoExt.groups.isEmpty())
        assertTrue(typoExt.imageSizes.isEmpty())
        assertTrue(typoExt.tableHeaders.isEmpty())

        // Corrupt optional style dictionary -> discarded cleanly, baseline still succeeds
        val corrupted = wire.copyOf()
        val dirCount = readShortLe(corrupted, 12)
        var dictOffset = -1
        var dictEntryPos = -1
        for (i in 0 until dirCount) {
            val base = 16 + i * 16
            val secType = readShortLe(corrupted, base)
            if (secType == 5) {
                dictEntryPos = base
                dictOffset = readIntLe(corrupted, base + 4)
                break
            }
        }
        assertTrue(dictOffset > 0)
        // Byte 7 of StyleDictEntry is lineHeight.unit -> invalid enum 250
        corrupted[dictOffset + 7] = 250.toByte()

        val recovered = BookIrBinaryCodec.decodeChapterFull(corrupted, IrLayoutFeatures.ALL).getOrThrow()
        val recoveredExt = recovered.chapter.layoutExt!!
        assertEquals(1, recovered.discardedPresentationSections)
        assertTrue(recoveredExt.typography.isEmpty())
        assertEquals(1, recoveredExt.groups.size)

        // Same corruption with SECTION_FLAG_REQUIRED set -> entire decode fails
        val requiredCorrupt = corrupted.copyOf()
        val reqFlags = (SECTION_FLAG_REQUIRED or SECTION_FLAG_PRESENTATION).toShort()
        putShortLe(requiredCorrupt, dictEntryPos + 2, reqFlags)
        assertTrue(BookIrBinaryCodec.decodeChapterFull(requiredCorrupt, IrLayoutFeatures.ALL).isFailure)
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
    fun v4BoundedDecoderHandlesTruncationsAndRandomMutationsWithoutThrowing() {
        val base = buildSampleV4ChapterWire()
        for (len in 0 until base.size) {
            val res = BookIrBinaryCodec.decodeChapterFull(base.copyOf(len), IrLayoutFeatures.ALL)
            assertTrue("Truncation at $len should fail cleanly", res.isFailure)
        }
        var seed = 0x1234_5678_9ABC_DEF0L

        fun nextLong(): Long {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            return seed
        }
        repeat(200) {
            val mutated = base.copyOf()
            val flips = ((nextLong() ushr 1) % 5 + 1).toInt()
            repeat(flips) {
                val pos = ((nextLong() ushr 1) % mutated.size).toInt()
                mutated[pos] = (mutated[pos].toInt() xor (nextLong() and 0xFF).toInt()).toByte()
            }
            // Must return Result.success or Result.failure without ever throwing uncaught exceptions.
            BookIrBinaryCodec.decodeChapterFull(mutated, IrLayoutFeatures.ALL)
        }
    }

    private fun buildSampleV4ChapterWire(): ByteArray {
        val pool = StringPool()
        val inlines = ByteWriter()
        val cells = ByteWriter()
        val rows = ByteWriter()
        val blocks = ByteWriter()

        // Inline 0: "Opening" (bold + custom inline font)
        inlines.writeU8(0)
        inlines.writeStrRef(pool.intern("Opening"))
        inlines.writeStyle(
            IrInlineStyle.FLAG_BOLD,
            0,
            100,
            IrFontFamilyKind.SANS_SERIF.code,
            pool.intern("DK Eyewitness Travelfont"),
        )
        // Inline 1: "Claim"
        inlines.writeU8(0)
        inlines.writeStrRef(pool.intern("Claim"))
        inlines.writeStyle(0, 0, 100)
        // Inline 2: "[1]" (footnote internal link)
        inlines.writeU8(6)
        inlines.writeStrRef(pool.intern("[1]"))
        inlines.writeI32(0)
        inlines.writeStrRef(pool.intern("fn-1"))
        inlines.writeU8(1)
        inlines.writeStyle(IrInlineStyle.FLAG_SUP, 0, 100)
        // Inline 3: "Header" (bold)
        inlines.writeU8(0)
        inlines.writeStrRef(pool.intern("Header"))
        inlines.writeStyle(IrInlineStyle.FLAG_BOLD, 0, 100)

        // Table cell 0
        cells.writeU16(2)
        cells.writeU16(1)
        cells.writeU8(IrTextAlign.CENTER.code)
        cells.writeU32(3)
        cells.writeU32(1)

        // Table row 0
        rows.writeU8(1)
        rows.writeU32(0)
        rows.writeU32(1)

        val sec4 =
            ByteWriter().apply {
                writeU32(4)
                writeBytes(inlines.toByteArray())
                writeU32(1)
                writeBytes(cells.toByteArray())
                writeU32(1)
                writeBytes(rows.toByteArray())
            }

        // Block 0: Heading
        blocks.writeU8(0)
        blocks.writeU8(1)
        blocks.writeStrRef(pool.intern("h1"))
        blocks.writeBlockStyle(IrTextAlign.CENTER.code, 0, 0, 0, IrWritingDirection.LTR.code)
        blocks.writeU32(0)
        blocks.writeU32(1)
        // Block 1: Paragraph
        blocks.writeU8(1)
        blocks.writeStrRef(pool.intern("p1"))
        blocks.writeBlockStyle(IrTextAlign.END.code, 0, 0, 0, IrWritingDirection.RTL.code)
        blocks.writeU32(1)
        blocks.writeU32(2)
        // Block 2: Image
        blocks.writeU8(5)
        blocks.writeStrRef(pool.intern("img1"))
        blocks.writeStrRef(pool.intern("images/fig1.png"))
        blocks.writeStrRef(pool.intern("Fig 1"))
        blocks.writeStrRef(pool.intern("Cap 1"))
        blocks.writeU32(800)
        blocks.writeU32(600)
        // Block 3: Table
        blocks.writeU8(6)
        blocks.writeStrRef(pool.intern("tbl1"))
        blocks.writeU32(0)
        blocks.writeU32(1)

        // Style dictionary (1 deduplicated entry shared by block 0 and block 1)
        val styleDict =
            ByteWriter().apply {
                val flags = IrTypographyFlags.FONT_SIZE or IrTypographyFlags.FONT_FAMILY
                writeU16(flags)
                writeU16(700)
                writeU8(0)
                writeU16(135)
                writeCssLength(IrCssLength.ABSENT)
                writeU8(IrTextAlign.INHERIT.code)
                writeU8(IrWritingDirection.INHERIT.code)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeU8(0)
                writeU8(IrFontFamilyKind.SERIF.code)
                writeStrRef(pool.intern("Georgia"))
            }
        val blockStyles =
            ByteWriter().apply {
                writeU32(0)
                writeU32(0)
                writeU32(1)
                writeU32(0)
            }
        val groups =
            ByteWriter().apply {
                writeU32(1)
                writeU32(0)
                writeU8(IrLayoutGroupKind.FIGURE.code)
                writeU8(IrTextAlign.CENTER.code)
                writeU8(IrBorderStyleKind.NONE.code)
                writeU8(0)
                writeU32(2)
                writeU32(3)
                writeU32(-1)
                writeCssLength(IrCssLength(IrCssLengthUnit.PERCENT, 8000))
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeU16(0)
                writeU16(0)
                writeU32(0)
                writeU32(0)
            }
        val imageSizes =
            ByteWriter().apply {
                writeU32(2)
                writeU32(1)
                writeCssLength(IrCssLength(IrCssLengthUnit.PERCENT, 5000))
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeCssLength(IrCssLength.ABSENT)
                writeU8(IrImageAspectPolicy.PRESERVE_WIDTH.code)
                writeU8(1)
                writeCssLength(IrCssLength(IrCssLengthUnit.PERCENT, 4000))
            }
        val tableHeaders =
            ByteWriter().apply {
                writeU32(3)
                writeU8(1)
                writeU32(1)
                writeU16(0)
                writeU16(0)
                writeU8(1)
                writeU8(IrTableHeaderScope.COL.code)
            }

        val identity =
            ByteWriter().apply {
                writeU32(0)
                writeU8(IrFallbackReason.NONE.code)
                writeBytes(ByteArray(3))
                writeStrRef(pool.intern("ch1.xhtml"))
                writeStrRef(pool.intern("Ch 1"))
                writeStrRef(pool.intern(""))
                writeU64(0L)
                writeU32(IrLayoutFeatures.ALL)
                writeU32(0)
            }

        return assembleV4Container(
            kind = KIND_CHAPTER,
            headerFlags = 0,
            sections =
                listOf(
                    RawSec(1, SECTION_FLAG_REQUIRED, 1, identity.toByteArray()),
                    RawSec(2, SECTION_FLAG_REQUIRED, pool.count, pool.toByteArray()),
                    RawSec(3, SECTION_FLAG_REQUIRED, 4, blocks.toByteArray()),
                    RawSec(4, SECTION_FLAG_REQUIRED, 6, sec4.toByteArray()),
                    RawSec(5, SECTION_FLAG_PRESENTATION, 1, styleDict.toByteArray()),
                    RawSec(6, SECTION_FLAG_PRESENTATION, 2, blockStyles.toByteArray()),
                    RawSec(7, SECTION_FLAG_PRESENTATION, 1, groups.toByteArray()),
                    RawSec(8, SECTION_FLAG_PRESENTATION, 1, imageSizes.toByteArray()),
                    RawSec(9, SECTION_FLAG_PRESENTATION, 1, tableHeaders.toByteArray()),
                ),
        )
    }

    private data class RawSec(
        val type: Int,
        val flags: Int,
        val count: Int,
        val payload: ByteArray,
    )

    private fun assembleV4Container(
        kind: Int,
        headerFlags: Int,
        sections: List<RawSec>,
    ): ByteArray {
        fun align4(n: Int): Int = (n + 3) and 3.inv()
        val dirEnd = 16 + sections.size * 16
        val offsets = IntArray(sections.size)
        var cursor = align4(dirEnd)
        for (i in sections.indices) {
            offsets[i] = cursor
            cursor = align4(cursor + sections[i].payload.size)
        }
        val totalLen = cursor
        val out = ByteWriter()
        out.writeBytes("RBIR".toByteArray(Charsets.US_ASCII))
        out.writeU16(BookIrBinaryCodec.FORMAT_VERSION)
        out.writeU8(kind)
        out.writeU8(headerFlags)
        out.writeU32(totalLen)
        out.writeU16(sections.size)
        out.writeU16(0)
        for (i in sections.indices) {
            val s = sections[i]
            out.writeU16(s.type)
            out.writeU16(s.flags)
            out.writeU32(offsets[i])
            out.writeU32(s.payload.size)
            out.writeU32(s.count)
        }
        for (i in sections.indices) {
            while (out.size() < offsets[i]) out.writeU8(0)
            out.writeBytes(sections[i].payload)
        }
        while (out.size() < totalLen) out.writeU8(0)
        return out.toByteArray()
    }

    private class StringPool {
        private val out = ByteArrayOutputStream()
        private val intern = HashMap<String, Pair<Int, Int>>()
        var count = 0
            private set

        fun intern(s: String): Pair<Int, Int> {
            if (s.isEmpty()) return 0 to 0
            intern[s]?.let { return it }
            val bytes = s.toByteArray(Charsets.UTF_8)
            val span = out.size() to bytes.size
            out.write(bytes)
            intern[s] = span
            count++
            return span
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private class ByteWriter {
        private val out = ByteArrayOutputStream()

        fun size(): Int = out.size()

        fun writeBytes(b: ByteArray) = out.write(b)

        fun writeU8(v: Int) = out.write(v and 0xFF)

        fun writeU16(v: Int) {
            val buf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(v.toShort())
            out.write(buf.array())
        }

        fun writeU32(v: Int) {
            val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(v)
            out.write(buf.array())
        }

        fun writeI32(v: Int) = writeU32(v)

        fun writeU64(v: Long) {
            val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            buf.putLong(v)
            out.write(buf.array())
        }

        fun writeStrRef(span: Pair<Int, Int>) {
            writeU32(span.first)
            writeU32(span.second)
        }

        fun writeStyle(
            flags: Int,
            colorArgb: Int,
            scaleX100: Int,
            fontFamilyKind: Int = IrFontFamilyKind.INHERIT.code,
            fontFamilyNameRef: Pair<Int, Int> = 0 to 0,
        ) {
            writeU16(flags)
            writeU32(colorArgb)
            writeU16(scaleX100)
            writeU8(fontFamilyKind)
            writeStrRef(fontFamilyNameRef)
        }

        fun writeBlockStyle(
            align: Int,
            indentEmX100: Int,
            marginTopEmX100: Int,
            marginBottomEmX100: Int,
            direction: Int,
        ) {
            writeU8(align)
            writeU16(indentEmX100)
            writeU16(marginTopEmX100)
            writeU16(marginBottomEmX100)
            writeU8(direction)
        }

        fun writeCssLength(len: IrCssLength) {
            writeU8(len.unit.code)
            writeI32(len.valueX100)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun readShortLe(
        bytes: ByteArray,
        offset: Int,
    ): Int {
        val buf = ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.LITTLE_ENDIAN)
        return buf.short.toInt()
    }

    private fun readIntLe(
        bytes: ByteArray,
        offset: Int,
    ): Int {
        val buf = ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN)
        return buf.int
    }

    private fun putShortLe(
        bytes: ByteArray,
        offset: Int,
        value: Short,
    ) {
        val buf = ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(value)
    }

    companion object {
        private const val KIND_MANIFEST = 1
        private const val KIND_CHAPTER = 2
        private const val SECTION_FLAG_REQUIRED = 1 shl 0
        private const val SECTION_FLAG_PRESENTATION = 1 shl 1
    }
}
