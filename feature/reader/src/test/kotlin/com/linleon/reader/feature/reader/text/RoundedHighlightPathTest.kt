package com.linleon.reader.feature.reader.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundedHighlightPathTest {
    @Test
    fun `single line produces clean four-vertex rectangle with outer vertical padding`() {
        val polygons =
            buildHighlightPolygons(
                rawBoxes = listOf(HighlightLineBox(left = 40f, top = 10f, right = 220f, bottom = 36f)),
                padV = 2f,
                minTop = 0f,
            )

        assertEquals(1, polygons.size)
        assertEquals(
            listOf(
                HighlightPoint(40f, 8f),
                HighlightPoint(40f, 38f),
                HighlightPoint(220f, 38f),
                HighlightPoint(220f, 8f),
            ),
            polygons.single(),
        )
    }

    @Test
    fun `three line stepped highlight merges into one eight-vertex polygon with inner step junctions`() {
        val polygons =
            buildHighlightPolygons(
                rawBoxes =
                    listOf(
                        HighlightLineBox(left = 100f, top = 0f, right = 300f, bottom = 30f),
                        HighlightLineBox(left = 0f, top = 30f, right = 300f, bottom = 60f),
                        HighlightLineBox(left = 0f, top = 60f, right = 180f, bottom = 90f),
                    ),
                padV = 0f,
                minTop = 0f,
            )

        assertEquals(1, polygons.size)
        val poly = polygons.single()
        assertEquals(8, poly.size)
        assertEquals(
            listOf(
                HighlightPoint(100f, 0f),
                HighlightPoint(100f, 30f),
                HighlightPoint(0f, 30f),
                HighlightPoint(0f, 90f),
                HighlightPoint(180f, 90f),
                HighlightPoint(180f, 60f),
                HighlightPoint(300f, 60f),
                HighlightPoint(300f, 0f),
            ),
            poly,
        )
    }

    @Test
    fun `overlapping line bands snap to midpoint seam with zero vertical overlap`() {
        val normalized =
            normalizeGroup(
                group =
                    listOf(
                        HighlightLineBox(left = 80f, top = 10f, right = 300f, bottom = 44f),
                        HighlightLineBox(left = 0f, top = 38f, right = 260f, bottom = 72f),
                    ),
                padV = 2f,
                minTop = 0f,
                edgeSnapTolerancePx = 2f,
            )

        assertEquals(2, normalized.size)
        assertEquals(8f, normalized[0].top, 0.001f)
        assertEquals(41f, normalized[0].bottom, 0.001f)
        assertEquals(41f, normalized[1].top, 0.001f)
        assertEquals(74f, normalized[1].bottom, 0.001f)
    }

    @Test
    fun `nearly aligned stacked lines snap sides and simplify to four vertices`() {
        val polygons =
            buildHighlightPolygons(
                rawBoxes =
                    listOf(
                        HighlightLineBox(left = 10.0f, top = 0f, right = 299.2f, bottom = 30f),
                        HighlightLineBox(left = 10.9f, top = 30f, right = 300.0f, bottom = 60f),
                        HighlightLineBox(left = 10.4f, top = 60f, right = 298.8f, bottom = 90f),
                    ),
                padV = 0f,
                edgeSnapTolerancePx = 2.5f,
            )

        assertEquals(1, polygons.size)
        assertEquals(4, polygons.single().size)
        assertEquals(
            listOf(
                HighlightPoint(10.0f, 0f),
                HighlightPoint(10.0f, 90f),
                HighlightPoint(300.0f, 90f),
                HighlightPoint(300.0f, 0f),
            ),
            polygons.single(),
        )
    }

    @Test
    fun `horizontally disjoint consecutive lines split into two separate polygons`() {
        val polygons =
            buildHighlightPolygons(
                rawBoxes =
                    listOf(
                        HighlightLineBox(left = 250f, top = 0f, right = 300f, bottom = 30f),
                        HighlightLineBox(left = 0f, top = 30f, right = 60f, bottom = 60f),
                    ),
                padV = 0f,
            )

        assertEquals(2, polygons.size)
        assertEquals(4, polygons[0].size)
        assertEquals(4, polygons[1].size)
    }

    @Test
    fun `vertically separated lines split into separate polygons`() {
        val polygons =
            buildHighlightPolygons(
                rawBoxes =
                    listOf(
                        HighlightLineBox(left = 0f, top = 0f, right = 200f, bottom = 30f),
                        HighlightLineBox(left = 0f, top = 80f, right = 200f, bottom = 110f),
                    ),
                padV = 1.5f,
                verticalJoinTolerancePx = 4f,
            )

        assertEquals(2, polygons.size)
        assertTrue(polygons.all { it.size == 4 })
    }

    @Test
    fun `mergeOverlappingRanges coalesces overlapping and adjacent spans`() {
        val merged =
            mergeOverlappingRanges(
                listOf(
                    10..20,
                    15..28,
                    29..35,
                    50..60,
                    0..4,
                ),
            )

        assertEquals(listOf(0..4, 10..35, 50..60), merged)
    }
}
