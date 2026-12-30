package com.linleon.reader.feature.library

import androidx.compose.ui.graphics.Color
import com.linleon.reader.core.ui.components.ImageEdgeAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverThumbnailDiskCacheTest {
    @Test
    fun computeKeyChangesWhenMetadataOrDimensionsChange() {
        val base = CoverThumbnailDiskCache.computeKey("/covers/a.jpg", 12_345L, 1_000L, 360, 540)
        assertEquals(base, CoverThumbnailDiskCache.computeKey("/covers/a.jpg", 12_345L, 1_000L, 360, 540))
        assertNotEquals(base, CoverThumbnailDiskCache.computeKey("/covers/b.jpg", 12_345L, 1_000L, 360, 540))
        assertNotEquals(base, CoverThumbnailDiskCache.computeKey("/covers/a.jpg", 12_346L, 1_000L, 360, 540))
        assertNotEquals(base, CoverThumbnailDiskCache.computeKey("/covers/a.jpg", 12_345L, 2_000L, 360, 540))
        assertNotEquals(base, CoverThumbnailDiskCache.computeKey("/covers/a.jpg", 12_345L, 1_000L, 364, 540))
    }

    @Test
    fun edgeAnalysisRoundTripsAllVariants() {
        val allUniform =
            ImageEdgeAnalysis(
                fillColor = Color(12, 34, 56),
                topColor = Color(10, 30, 50),
                bottomColor = Color(14, 38, 62),
                leftColor = Color(11, 32, 54),
                rightColor = Color(13, 36, 58),
                uniformAllEdges = true,
            )
        assertEquals(allUniform, CoverThumbnailDiskCache.decodeEdgeAnalysis(CoverThumbnailDiskCache.encodeEdgeAnalysis(allUniform)))

        val verticalOnly =
            ImageEdgeAnalysis(
                topColor = Color(255, 128, 0),
                bottomColor = Color(0, 64, 255),
                uniformVerticalEdges = true,
            )
        assertEquals(
            verticalOnly,
            CoverThumbnailDiskCache.decodeEdgeAnalysis(CoverThumbnailDiskCache.encodeEdgeAnalysis(verticalOnly)),
        )

        val empty = ImageEdgeAnalysis()
        assertEquals(empty, CoverThumbnailDiskCache.decodeEdgeAnalysis(CoverThumbnailDiskCache.encodeEdgeAnalysis(empty)))
    }

    @Test
    fun decodeEdgeAnalysisRejectsInvalidBytes() {
        assertNull(CoverThumbnailDiskCache.decodeEdgeAnalysis(byteArrayOf()))
        assertNull(CoverThumbnailDiskCache.decodeEdgeAnalysis(ByteArray(17) { 0x00 }))
        assertNull(CoverThumbnailDiskCache.decodeEdgeAnalysis(ByteArray(10) { 0x45 }))
    }
}
