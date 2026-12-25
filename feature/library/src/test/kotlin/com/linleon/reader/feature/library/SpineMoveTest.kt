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
}
