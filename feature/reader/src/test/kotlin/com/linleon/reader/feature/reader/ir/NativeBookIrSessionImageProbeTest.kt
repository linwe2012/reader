package com.linleon.reader.feature.reader.ir

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeBookIrSessionImageProbeTest {
    @Test
    fun resolveImageDimensionsPreservesAspectRatioForPartialDeclarations() {
        assertEquals(300 to 600, NativeBookIrSession.resolveImageDimensions(300, 0, 600 to 1200))
        assertEquals(200 to 400, NativeBookIrSession.resolveImageDimensions(0, 400, 600 to 1200))
        assertEquals(500 to 400, NativeBookIrSession.resolveImageDimensions(500, 400, 600 to 1200))
        assertEquals(600 to 1200, NativeBookIrSession.resolveImageDimensions(0, 0, 600 to 1200))
        assertEquals(300 to 0, NativeBookIrSession.resolveImageDimensions(300, 0, null))
    }

    @Test
    fun parseSvgDimensionsReadsExplicitUnitsAndViewBox() {
        val pxSvg = """<svg xmlns="http://www.w3.org/2000/svg" width="320px" height="240px"></svg>""".toByteArray()
        assertEquals(320 to 240, NativeBookIrSession.parseSvgDimensions(pxSvg))

        val ptSvg = """<svg width="72pt" height="144pt"></svg>""".toByteArray()
        assertEquals(96 to 192, NativeBookIrSession.parseSvgDimensions(ptSvg))

        val vbSvg = """<?xml version="1.0"?><svg width="100%" height="100%" viewBox="0 0 800 600"></svg>""".toByteArray()
        assertEquals(800 to 600, NativeBookIrSession.parseSvgDimensions(vbSvg))

        val emptySvg = """<svg xmlns="http://www.w3.org/2000/svg"></svg>""".toByteArray()
        assertNull(NativeBookIrSession.parseSvgDimensions(emptySvg))
    }

    @Test
    fun readJpegExifOrientationHandlesLittleAndBigEndianTags() {
        val littleEndianOrientation6 = buildMinimalJpegWithExif(littleEndian = true, orientation = 6)
        assertEquals(6, NativeBookIrSession.readJpegExifOrientation(littleEndianOrientation6))

        val bigEndianOrientation8 = buildMinimalJpegWithExif(littleEndian = false, orientation = 8)
        assertEquals(8, NativeBookIrSession.readJpegExifOrientation(bigEndianOrientation8))

        val notJpeg = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(1, NativeBookIrSession.readJpegExifOrientation(notJpeg))
    }

    private fun buildMinimalJpegWithExif(
        littleEndian: Boolean,
        orientation: Int,
    ): ByteArray {
        val tiff =
            if (littleEndian) {
                byteArrayOf(
                    'I'.code.toByte(),
                    'I'.code.toByte(),
                    0x2A,
                    0x00,
                    0x08,
                    0x00,
                    0x00,
                    0x00,
                    0x01,
                    0x00,
                    0x12,
                    0x01,
                    0x03,
                    0x00,
                    0x01,
                    0x00,
                    0x00,
                    0x00,
                    orientation.toByte(),
                    0x00,
                    0x00,
                    0x00,
                )
            } else {
                byteArrayOf(
                    'M'.code.toByte(),
                    'M'.code.toByte(),
                    0x00,
                    0x2A,
                    0x00,
                    0x00,
                    0x00,
                    0x08,
                    0x00,
                    0x01,
                    0x01,
                    0x12,
                    0x00,
                    0x03,
                    0x00,
                    0x00,
                    0x00,
                    0x01,
                    0x00,
                    orientation.toByte(),
                    0x00,
                    0x00,
                )
            }
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII) + tiff
        val segLen = payload.size + 2
        return byteArrayOf(
            0xFF.toByte(),
            0xD8.toByte(),
            0xFF.toByte(),
            0xE1.toByte(),
            ((segLen ushr 8) and 0xFF).toByte(),
            (segLen and 0xFF).toByte(),
        ) + payload + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    }
}
