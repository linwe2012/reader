package com.linleon.reader.feature.reader.ir

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RustDisplayListTest {
    @Test
    fun parseRustDisplayListDecodesAllSixOpcodes() {
        val fontBytes = "serif".toByteArray(Charsets.UTF_8)
        val textBytes = "Hello 世界".toByteArray(Charsets.UTF_8)
        val imgBytes = "images/cover.png".toByteArray(Charsets.UTF_8)

        val buf = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RBDL".toByteArray(Charsets.US_ASCII))
        buf.putShort(1) // version
        buf.putShort(0) // flags
        buf.putFloat(1080f) // width
        buf.putFloat(2400f) // height
        buf.putInt(0xFFFFFFFF.toInt()) // bg
        buf.putInt(6) // cmd_count

        // 1. FillRect
        buf.put(1)
        buf.putFloat(10f)
        buf.putFloat(20f)
        buf.putFloat(100f)
        buf.putFloat(30f)
        buf.putFloat(4f)
        buf.putInt(0x40FFD54F)

        // 2. StrokeLine
        buf.put(2)
        buf.putFloat(10f)
        buf.putFloat(60f)
        buf.putFloat(200f)
        buf.putFloat(60f)
        buf.putFloat(2f)
        buf.putInt(0xFF333333.toInt())

        // 3. DrawTextRun
        buf.put(3)
        buf.putFloat(12f)
        buf.putFloat(44f)
        buf.putFloat(18f)
        buf.putFloat(90f)
        buf.putInt(0xFF111111.toInt())
        buf.put(1) // BOLD
        buf.putShort(fontBytes.size.toShort())
        buf.put(fontBytes)
        buf.putInt(textBytes.size)
        buf.put(textBytes)

        // 4. DrawImageRef
        buf.put(4)
        buf.putFloat(0f)
        buf.putFloat(100f)
        buf.putFloat(300f)
        buf.putFloat(200f)
        buf.putInt(imgBytes.size)
        buf.put(imgBytes)

        // 5. PushClipRect
        buf.put(5)
        buf.putFloat(0f)
        buf.putFloat(0f)
        buf.putFloat(500f)
        buf.putFloat(500f)

        // 6. PopClip
        buf.put(6)

        val bytes = ByteArray(buf.position())
        buf.flip()
        buf.get(bytes)

        val parsed = parseRustDisplayList(bytes)
        assertNotNull(parsed)
        parsed!!
        assertEquals(1080f, parsed.widthPx, 0.01f)
        assertEquals(2400f, parsed.heightPx, 0.01f)
        assertEquals(6, parsed.commands.size)
        assertEquals(
            RustDisplayCommand.DrawTextRun(
                x = 12f,
                baselineY = 44f,
                fontSizePx = 18f,
                widthPx = 90f,
                argb = 0xFF111111.toInt(),
                styleFlags = 1,
                fontFamily = "serif",
                text = "Hello 世界",
            ),
            parsed.commands[2],
        )
        assertEquals(
            RustDisplayCommand.DrawImageRef(
                x = 0f,
                y = 100f,
                w = 300f,
                h = 200f,
                resourcePath = "images/cover.png",
            ),
            parsed.commands[3],
        )
        assertEquals(RustDisplayCommand.PopClip, parsed.commands[5])
    }

    @Test
    fun parseRustDisplayListRejectsBadMagicOrTruncatedBuffer() {
        assertNull(parseRustDisplayList(null))
        assertNull(parseRustDisplayList(ByteArray(10)))
        val badMagic = ByteArray(24)
        badMagic[0] = 'X'.code.toByte()
        assertNull(parseRustDisplayList(badMagic))
    }

    @Test
    fun parseRustDisplayListDecodesRubyInlineBitmapMediaCardAndHitTestsImages() {
        val fontBytes = "serif".toByteArray(Charsets.UTF_8)
        val baseBytes = "漢字".toByteArray(Charsets.UTF_8)
        val annoBytes = "かんじ".toByteArray(Charsets.UTF_8)
        val rgba =
            byteArrayOf(
                255.toByte(),
                0,
                0,
                255.toByte(),
                0,
                255.toByte(),
                0,
                255.toByte(),
                0,
                0,
                255.toByte(),
                255.toByte(),
                255.toByte(),
                255.toByte(),
                0,
                255.toByte(),
            )
        val audioPathBytes = "audio/ch1.mp3".toByteArray(Charsets.UTF_8)
        val audioTitleBytes = "Chapter 1 Narration".toByteArray(Charsets.UTF_8)
        val imgBytes = "images/fig1.png".toByteArray(Charsets.UTF_8)

        val buf = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RBDL".toByteArray(Charsets.US_ASCII))
        buf.putShort(1)
        buf.putShort(0)
        buf.putFloat(1000f)
        buf.putFloat(2000f)
        buf.putInt(0xFFFFFFFF.toInt())
        buf.putInt(4)

        // 1. DrawImageRef
        buf.put(4)
        buf.putFloat(100f)
        buf.putFloat(200f)
        buf.putFloat(400f)
        buf.putFloat(300f)
        buf.putInt(imgBytes.size)
        buf.put(imgBytes)

        // 2. DrawRuby (opcode 7)
        buf.put(7)
        buf.putFloat(50f)
        buf.putFloat(600f)
        buf.putFloat(24f)
        buf.putFloat(48f)
        buf.putInt(0xFF111111.toInt())
        buf.put(0)
        buf.putFloat(12f)
        buf.putShort(fontBytes.size.toShort())
        buf.put(fontBytes)
        buf.putInt(baseBytes.size)
        buf.put(baseBytes)
        buf.putInt(annoBytes.size)
        buf.put(annoBytes)

        // 3. DrawInlineBitmap (opcode 8)
        buf.put(8)
        buf.putFloat(60f)
        buf.putFloat(700f)
        buf.putFloat(120f)
        buf.putFloat(40f)
        buf.putInt(2)
        buf.putInt(2)
        buf.putInt(rgba.size)
        buf.put(rgba)

        // 4. DrawMediaCard (opcode 9)
        buf.put(9)
        buf.putFloat(40f)
        buf.putFloat(800f)
        buf.putFloat(920f)
        buf.putFloat(72f)
        buf.put(0) // audio
        buf.putInt(audioPathBytes.size)
        buf.put(audioPathBytes)
        buf.putInt(audioTitleBytes.size)
        buf.put(audioTitleBytes)

        val bytes = ByteArray(buf.position())
        buf.flip()
        buf.get(bytes)

        val parsed = parseRustDisplayList(bytes)
        assertNotNull(parsed)
        parsed!!
        assertEquals(4, parsed.commands.size)

        val ruby = parsed.commands[1] as RustDisplayCommand.DrawRuby
        assertEquals("漢字", ruby.baseText)
        assertEquals("かんじ", ruby.annotation)
        assertEquals(24f, ruby.fontSizePx, 0.01f)

        val bmp = parsed.commands[2] as RustDisplayCommand.DrawInlineBitmap
        assertEquals(2, bmp.pixelW)
        assertEquals(2, bmp.pixelH)
        assertEquals(16, bmp.rgba.size)

        val cards = parsed.extractMediaCards()
        assertEquals(1, cards.size)
        assertEquals(false, cards[0].isVideo)
        assertEquals("audio/ch1.mp3", cards[0].resourcePath)
        assertEquals("Chapter 1 Narration", cards[0].label)

        val targets = parsed.extractImageTargets()
        assertEquals(1, targets.size)
        assertEquals("images/fig1.png", targets[0].resourcePath)

        val hit = parsed.hitTestImage(tapX = 250f, tapY = 350f, viewportWidthPx = 1000f, viewportHeightPx = 2000f)
        assertNotNull(hit)
        assertEquals("images/fig1.png", hit!!.resourcePath)

        val miss = parsed.hitTestImage(tapX = 10f, tapY = 10f, viewportWidthPx = 1000f, viewportHeightPx = 2000f)
        assertNull(miss)
    }
}
