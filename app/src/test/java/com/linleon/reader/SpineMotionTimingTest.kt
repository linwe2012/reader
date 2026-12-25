package com.linleon.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpineMotionTimingTest {
    private fun at(elapsed: Float) = SpineMotionTiming.close(1f - elapsed)

    @Test
    fun endpointsAndHandoff() {
        val start = at(0f)
        assertEquals(1f, start.hinge, .001f)
        assertEquals(1f, start.expand, .001f)
        assertEquals(1f, start.turn, .001f)
        assertEquals(1f, start.neighbors, .001f)
        val landed = at(SpineMotionTiming.HANDOFF + .0001f)
        assertEquals(0f, landed.hinge, .001f)
        assertEquals(0f, landed.expand, .001f)
        assertEquals(0f, landed.turn, .001f)
        assertTrue(landed.neighbors > 0f)
        assertEquals(0f, at(1f).neighbors, .001f)
    }

    @Test
    fun turnOverlapsHingeAndNeighborsSettleAfterHinge() {
        assertEquals(1f, at(.37f).turn, .001f)
        val overlap = at(.52f)
        assertTrue(overlap.hinge > 0f && overlap.hinge < 1f)
        assertTrue(overlap.turn > 0f && overlap.turn < .90f)
        assertTrue(overlap.expand > 0f && overlap.expand < 1f)
        assertEquals(1f, overlap.neighbors, .001f)
        assertEquals(0f, at(.65f).hinge, .001f)
        assertTrue(at(.80f).neighbors < 1f)
    }

    @Test
    fun reversingUsesTheSameContinuousPath() {
        var previous = at(0f)
        for (i in 1..100) {
            val current = at(i / 100f)
            assertTrue(current.hinge <= previous.hinge + .001f)
            assertTrue(current.expand <= previous.expand + .001f)
            assertTrue(current.turn <= previous.turn + .001f)
            assertTrue(current.neighbors <= previous.neighbors + .001f)
            previous = current
        }
        assertEquals(at(.51f), at(.51f))
    }
}
