package com.linleon.reader.feature.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpineMoveTest {
    @Test
    fun `same row slides horizontally without fading`() {
        assertEquals(
            SpineMove(startOffsetX = 42f, fadeIn = false),
            planSpineMove(SpinePlacement(0, 70f, 30f), SpinePlacement(0, 28f, 30f), 14f, 200f),
        )
    }

    @Test
    fun `wrapped books enter their receiving row from the appropriate edge`() {
        val lastOnFirst = SpinePlacement(0, 160f, 30f)
        val firstOnSecond = SpinePlacement(1, 14f, 30f)
        assertEquals(SpineMove(-30f, fadeIn = true), planSpineMove(lastOnFirst, firstOnSecond, 14f, 200f))
        assertEquals(SpineMove(40f, fadeIn = true), planSpineMove(firstOnSecond, lastOnFirst, 14f, 200f))
    }

    @Test
    fun `new and unchanged books do not animate`() {
        val position = SpinePlacement(1, 14f, 30f)
        assertNull(planSpineMove(null, position, 14f, 200f))
        assertNull(planSpineMove(position, position, 14f, 200f))
    }

    @Test
    fun `promoting second book holds the left group clear of the turning cover`() {
        val before =
            mapOf(
                "A" to SpinePlacement(0, 14f, 38f),
                "B" to SpinePlacement(0, 56f, 38f),
                "C" to SpinePlacement(0, 98f, 38f),
                "D" to SpinePlacement(0, 140f, 38f),
            )
        val after =
            before +
                mapOf(
                    "A" to SpinePlacement(0, 56f, 38f),
                    "B" to SpinePlacement(0, 14f, 38f),
                )
        val source =
            ShelfNeighborMetrics(
                rowIndex = 0,
                tappedIndexInRow = 1,
                shiftLeftPx = 26f,
                shiftRightPx = 110f,
                overflowRightPx = 0f,
                targetLeftPx = 56f,
                targetWidthPx = 38f,
            )
        assertEquals(SpineGroupClearance(left = -42f), planSpineGroupClearance(before, after, "B", source))
        assertEquals(-1, spineClearanceSide(before["A"], 0, source))
        assertEquals(1, spineClearanceSide(before["C"], 0, source))
        assertEquals(0, spineClearanceSide(before["C"], 1, source))
    }

    @Test
    fun `return clearance uses the new slot and keeps right neighbors together`() {
        val destination =
            ShelfNeighborMetrics(
                rowIndex = 0,
                tappedIndexInRow = 0,
                shiftLeftPx = 26f,
                shiftRightPx = 110f,
                overflowRightPx = 0f,
                targetLeftPx = 14f,
                targetWidthPx = 38f,
            )
        val a = SpinePlacement(0, 56f, 38f)
        val c = SpinePlacement(0, 98f, 38f)
        assertEquals(1, spineClearanceSide(a, 0, destination))
        assertEquals(1, spineClearanceSide(c, 0, destination))
        assertEquals(0, spineClearanceSide(SpinePlacement(1, 14f, 38f), 1, destination))
    }
}
