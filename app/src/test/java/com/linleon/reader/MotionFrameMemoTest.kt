package com.linleon.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class MotionFrameMemoTest {
    @Test
    fun reusesOnlyTheCurrentProgressForOneGeometry() {
        var calculations = 0

        fun memo(width: Float) =
            MotionFrameMemo { progress ->
                calculations++
                Frame(width * progress)
            }

        val first = memo(100f)
        val frame = first.at(0.25f)
        assertSame(frame, first.at(0.25f))
        assertEquals(1, calculations)

        assertNotSame(frame, first.at(0.5f))
        assertEquals(2, calculations)

        val resized = memo(200f)
        assertNotSame(frame, resized.at(0.25f))
        assertEquals(3, calculations)
        assertEquals(50f, resized.at(0.25f).position, 0f)
        assertEquals(3, calculations)
    }

    private data class Frame(
        val position: Float,
    )
}
