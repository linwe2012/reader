package com.linleon.reader.feature.reader.ir

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeBookIrSessionImageCacheTest {
    @Test
    fun computeImageCacheBytesScalesWithHeapAndClampsWithinBounds() {
        val mib = 1024L * 1024L
        assertEquals(NativeBookIrSession.MIN_IMAGE_CACHE_BYTES, NativeBookIrSession.computeImageCacheBytes(0L))
        assertEquals(NativeBookIrSession.MIN_IMAGE_CACHE_BYTES, NativeBookIrSession.computeImageCacheBytes(128L * mib))
        assertEquals(102_400 * 1024, NativeBookIrSession.computeImageCacheBytes(500L * mib))
        assertEquals(NativeBookIrSession.MAX_IMAGE_CACHE_BYTES, NativeBookIrSession.computeImageCacheBytes(1024L * mib))
    }

    @Test
    fun imageCacheKeyIncludesInkColorOnlyForSvgResources() {
        assertEquals("images/fig1.png", NativeBookIrSession.imageCacheKey("images/fig1.png", 0xFF112233.toInt()))
        assertEquals(
            "images/diagram.svg#${0xFF112233.toInt()}",
            NativeBookIrSession.imageCacheKey("images/diagram.svg", 0xFF112233.toInt()),
        )
        assertEquals(
            "images/DIAGRAM.SVG#${0xFF000000.toInt()}",
            NativeBookIrSession.imageCacheKey("images/DIAGRAM.SVG", 0xFF000000.toInt()),
        )
    }
}
