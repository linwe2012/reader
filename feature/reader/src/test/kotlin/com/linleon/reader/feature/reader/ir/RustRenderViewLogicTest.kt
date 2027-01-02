package com.linleon.reader.feature.reader.ir

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RustRenderViewLogicTest {
    @Test
    fun resolveRustTargetPage_handlesSentinelAndClamping() {
        assertEquals(0, resolveRustTargetPage(0, 0))
        assertEquals(0, resolveRustTargetPage(RUST_LAST_PAGE_SENTINEL, 0))
        assertEquals(0, resolveRustTargetPage(RUST_LAST_PAGE_SENTINEL, 1))
        assertEquals(4, resolveRustTargetPage(RUST_LAST_PAGE_SENTINEL, 5))
        assertEquals(2, resolveRustTargetPage(2, 5))
        assertEquals(4, resolveRustTargetPage(99, 5))
        assertEquals(0, resolveRustTargetPage(-5, 5))
    }

    @Test
    fun isRtlScriptText_detectsArabicAndHebrewScripts() {
        assertTrue(isRtlScriptText("مرحبا بالعالم في هذا الكتاب"))
        assertTrue(isRtlScriptText("שלום עולם 123"))
        assertFalse(isRtlScriptText("Hello world, this is an English book."))
        assertFalse(isRtlScriptText("这是一本中文书籍"))
        assertFalse(isRtlScriptText("1234567890 !@#"))
        assertFalse(isRtlScriptText(""))
    }

    @Test
    fun overscrollState_triggersForwardAndBackwardInNormalDirection() {
        val state = RustOverscrollChapterState()

        // Pulling right at page 0 triggers previous chapter (-1).
        assertEquals(
            0,
            state.onPostScrollDelta(
                delta = 40f,
                atStart = true,
                atEnd = false,
                canStepPrev = true,
                canStepNext = true,
                thresholdPx = 80f,
                reverseDirection = false,
            ),
        )
        assertEquals(
            -1,
            state.onPostScrollDelta(
                delta = 45f,
                atStart = true,
                atEnd = false,
                canStepPrev = true,
                canStepNext = true,
                thresholdPx = 80f,
                reverseDirection = false,
            ),
        )
        // Guard prevents duplicate firing during the same gesture.
        assertEquals(
            0,
            state.onPostScrollDelta(
                delta = 50f,
                atStart = true,
                atEnd = false,
                canStepPrev = true,
                canStepNext = true,
                thresholdPx = 80f,
                reverseDirection = false,
            ),
        )
        // Resetting on gesture end/cancel allows immediate re-trigger on next gesture.
        state.reset()
        assertEquals(
            1,
            state.onPostScrollDelta(
                delta = -90f,
                atStart = false,
                atEnd = true,
                canStepPrev = true,
                canStepNext = true,
                thresholdPx = 80f,
                reverseDirection = false,
            ),
        )
    }

    @Test
    fun overscrollState_triggersReversedForRtlAndVerticalMode() {
        val state = RustOverscrollChapterState()

        // In RTL / vertical CJK, pulling left (negative delta) at page 0 steps to previous chapter (-1).
        assertEquals(
            -1,
            state.onPostScrollDelta(
                delta = -85f,
                atStart = true,
                atEnd = false,
                canStepPrev = true,
                canStepNext = true,
                thresholdPx = 80f,
                reverseDirection = true,
            ),
        )
        state.reset()
        // Pulling right (positive delta) at last page steps to next chapter (+1).
        assertEquals(
            1,
            state.onPostScrollDelta(
                delta = 85f,
                atStart = false,
                atEnd = true,
                canStepPrev = true,
                canStepNext = true,
                thresholdPx = 80f,
                reverseDirection = true,
            ),
        )
    }

    @Test
    fun overscrollState_resetsOnDirectionReversalAndRespectsBounds() {
        val state = RustOverscrollChapterState()
        state.onPostScrollDelta(
            delta = 50f,
            atStart = true,
            atEnd = false,
            canStepPrev = true,
            canStepNext = true,
            thresholdPx = 80f,
            reverseDirection = false,
        )
        assertTrue(state.accum > 0f)
        state.onPreScrollDelta(-10f)
        assertEquals(0f, state.accum, 0.001f)
        assertFalse(state.triggered)

        // Cannot step past first or last chapter.
        assertEquals(
            0,
            state.onPostScrollDelta(
                delta = 200f,
                atStart = true,
                atEnd = false,
                canStepPrev = false,
                canStepNext = true,
                thresholdPx = 80f,
                reverseDirection = false,
            ),
        )
        assertEquals(
            0,
            state.onPostScrollDelta(
                delta = -200f,
                atStart = false,
                atEnd = true,
                canStepPrev = true,
                canStepNext = false,
                thresholdPx = 80f,
                reverseDirection = false,
            ),
        )
    }
}
