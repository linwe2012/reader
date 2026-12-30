package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BookIrLayoutCodecTest {
    private fun encodeHeader(
        major: Int = 1,
        minor: Int = 0,
        chapterIndex: Int = 0,
        blockCount: Int = 3,
        fingerprint: Long = 123456789L,
        emittedFeatures: Int = IrLayoutFeatures.ALL,
        unsupportedFlags: Int = 0,
        records: List<Pair<Int, ByteArray>> = emptyList(),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val hdr = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put('R'.code.toByte())
        hdr.put('B'.code.toByte())
        hdr.put('E'.code.toByte())
        hdr.put('X'.code.toByte())
        hdr.putShort(major.toShort())
        hdr.putShort(minor.toShort())
        hdr.putInt(chapterIndex)
        hdr.putInt(blockCount)
        hdr.putLong(fingerprint)
        hdr.putInt(emittedFeatures)
        hdr.putInt(unsupportedFlags)
        hdr.putInt(records.size)
        out.write(hdr.array())
        for ((recType, payload) in records) {
            val recHdr = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
            recHdr.putShort(recType.toShort())
            recHdr.putInt(payload.size)
            out.write(recHdr.array())
            out.write(payload)
        }
        return out.toByteArray()
    }

    private fun ByteBuffer.putCssLength(length: IrCssLength) {
        put(length.unit.code.toByte())
        putInt(length.valueX100)
    }

    private fun encodeTypographyRecord(
        blockIndex: Int,
        presentFlags: Int,
        fontWeight: Int = 700,
        fontStyle: Int = 1,
        fontSizeX100: Int = 125,
    ): Pair<Int, ByteArray> {
        val buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(blockIndex)
        buf.putShort(presentFlags.toShort())
        buf.putShort(fontWeight.toShort())
        buf.put(fontStyle.toByte())
        buf.putShort(fontSizeX100.toShort())
        buf.putCssLength(IrCssLength(IrCssLengthUnit.UNITLESS, 160))
        buf.put(IrTextAlign.CENTER.code.toByte())
        buf.put(IrWritingDirection.RTL.code.toByte())
        buf.putCssLength(IrCssLength(IrCssLengthUnit.EM, 200))
        buf.putCssLength(IrCssLength(IrCssLengthUnit.PX, 1200))
        buf.putCssLength(IrCssLength(IrCssLengthUnit.PX, 800))
        buf.putCssLength(IrCssLength.ABSENT)
        buf.putCssLength(IrCssLength.ABSENT)
        buf.put(1.toByte()) // underline
        return 1 to buf.array()
    }

    private fun encodeGroupRecord(
        groupId: Int,
        parentGroupId: Int = 0,
        kind: IrLayoutGroupKind = IrLayoutGroupKind.FIGURE,
        startBlock: Int,
        endBlockExclusive: Int,
        captionBlockIndex: Int = -1,
    ): Pair<Int, ByteArray> {
        val buf = ByteBuffer.allocate(73).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(groupId)
        buf.putInt(parentGroupId)
        buf.put(kind.code.toByte())
        buf.putInt(startBlock)
        buf.putInt(endBlockExclusive)
        buf.putInt(captionBlockIndex)
        buf.put(IrTextAlign.CENTER.code.toByte())
        buf.putCssLength(IrCssLength(IrCssLengthUnit.PERCENT, 8000))
        buf.putCssLength(IrCssLength.ABSENT)
        buf.putCssLength(IrCssLength.ABSENT)
        buf.putCssLength(IrCssLength.ABSENT)
        buf.putCssLength(IrCssLength.ABSENT)
        buf.putCssLength(IrCssLength.ABSENT)
        buf.putCssLength(IrCssLength(IrCssLengthUnit.PX, 1000))
        buf.putCssLength(IrCssLength(IrCssLengthUnit.PX, 1000))
        buf.putShort(100.toShort())
        buf.put(IrBorderStyleKind.SOLID.code.toByte())
        buf.putInt(0xFF333333.toInt())
        buf.putInt(0x22000000)
        return 2 to buf.array()
    }

    @Test
    fun `decodes valid RBEX v1 payload and skips unknown optional records`() {
        val chapter =
            BookIrChapter(
                chapterIndex = 2,
                href = "ch2.xhtml",
                title = "Ch",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                blocks =
                    listOf(
                        IrBlock.Paragraph(
                            id = "p1",
                            style = IrBlockStyle(),
                            inlines = listOf(IrInline.Text("Hello", style = IrInlineStyle())),
                        ),
                        IrBlock.Image(id = "img1", resourcePath = "images/a.png", alt = "", caption = "", widthPx = 0, heightPx = 0),
                        IrBlock.Paragraph(
                            id = "cap1",
                            style = IrBlockStyle(),
                            inlines = listOf(IrInline.Text("Caption", style = IrInlineStyle())),
                        ),
                    ),
            )
        val fp = computeChapterBaselineFingerprint(chapter)
        val bytes =
            encodeHeader(
                chapterIndex = 2,
                blockCount = 3,
                fingerprint = fp,
                records =
                    listOf(
                        encodeTypographyRecord(
                            blockIndex = 0,
                            presentFlags = IrTypographyFlags.FONT_WEIGHT or IrTypographyFlags.FONT_SIZE or IrTypographyFlags.TEXT_ALIGN,
                        ),
                        encodeGroupRecord(
                            groupId = 1,
                            startBlock = 1,
                            endBlockExclusive = 3,
                            captionBlockIndex = 2,
                        ),
                        99 to byteArrayOf(1, 2, 3, 4), // unknown future record
                    ),
            )

        val decoded = BookIrLayoutCodec.decode(bytes).getOrThrow()
        assertEquals(2, decoded.chapterIndex)
        assertEquals(3, decoded.blockCount)
        assertEquals(fp, decoded.baselineFingerprint)
        assertEquals(1, decoded.typography.size)
        assertEquals(700, decoded.typography[0].fontWeight)
        assertEquals(125, decoded.typography[0].fontSizeX100)
        assertEquals(1, decoded.groups.size)
        assertEquals(2, decoded.groups[0].captionBlockIndex)
    }

    @Test
    fun `rejects bad major version truncated payload and crossing groups`() {
        val badMajor = encodeHeader(major = 2)
        assertTrue(BookIrLayoutCodec.decode(badMajor).isFailure)

        val truncated = byteArrayOf('R'.code.toByte(), 'B'.code.toByte(), 'E'.code.toByte(), 'X'.code.toByte(), 1, 0)
        assertTrue(BookIrLayoutCodec.decode(truncated).isFailure)

        val crossing =
            encodeHeader(
                blockCount = 4,
                records =
                    listOf(
                        encodeGroupRecord(groupId = 1, startBlock = 0, endBlockExclusive = 2),
                        encodeGroupRecord(groupId = 2, startBlock = 1, endBlockExclusive = 3),
                    ),
            )
        assertTrue(BookIrLayoutCodec.decode(crossing).isFailure)
    }

    @Test
    fun `baseline fingerprint changes when chapter block structure changes`() {
        val chA =
            BookIrChapter(
                chapterIndex = 0,
                href = "ch0.xhtml",
                title = "T",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                blocks =
                    listOf(
                        IrBlock.Paragraph(id = "p1", style = IrBlockStyle(), inlines = listOf(IrInline.Text("A", style = IrInlineStyle()))),
                    ),
            )
        val chB =
            BookIrChapter(
                chapterIndex = 0,
                href = "ch0.xhtml",
                title = "T",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                blocks =
                    listOf(
                        IrBlock.Paragraph(id = "p1", style = IrBlockStyle(), inlines = listOf(IrInline.Text("A", style = IrInlineStyle()))),
                        IrBlock.Paragraph(id = "p2", style = IrBlockStyle(), inlines = listOf(IrInline.Text("B", style = IrInlineStyle()))),
                    ),
            )
        assertFalse(computeChapterBaselineFingerprint(chA) == computeChapterBaselineFingerprint(chB))
    }
}
