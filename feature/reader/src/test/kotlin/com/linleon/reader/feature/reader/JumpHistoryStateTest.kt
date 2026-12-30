package com.linleon.reader.feature.reader

import com.linleon.reader.model.LocatorData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JumpHistoryStateTest {
    private fun loc(
        href: String,
        pos: Int = 0,
    ) = LocatorData(href = href, type = "text/html", position = pos)

    @Test
    fun pushKeepsChapterAndSearchInLifoOrder() {
        val state =
            JumpHistoryState()
                .push(loc("ch1.xhtml"), "Ch 1", 0.12, kind = JumpOriginKind.GENERAL)
                .push(loc("ch5.xhtml"), "Ch 5", 0.48, kind = JumpOriginKind.SEARCH)

        assertEquals(2, state.depth)
        assertEquals(JumpOriginKind.SEARCH, state.latest?.kind)
        assertEquals("ch5.xhtml", state.latest?.locator?.href)
        assertEquals(
            "ch1.xhtml",
            state.entries
                .first()
                .locator
                .href,
        )
    }

    @Test
    fun pushDeduplicatesSameSpotAndUpgradesToSearchKind() {
        val state =
            JumpHistoryState()
                .push(loc("ch3.xhtml", 10), "Ch 3", 0.30, kind = JumpOriginKind.GENERAL)
                .push(loc("ch3.xhtml", 10), "Ch 3", 0.3005, kind = JumpOriginKind.SEARCH)

        assertEquals(1, state.depth)
        assertEquals(JumpOriginKind.SEARCH, state.latest?.kind)
    }

    @Test
    fun popThroughDropsTargetAndNewerEntries() {
        val state =
            JumpHistoryState()
                .push(loc("ch1.xhtml"), "Ch 1", 0.10)
                .push(loc("ch2.xhtml"), "Ch 2", 0.25)
                .push(loc("ch3.xhtml"), "Ch 3", 0.60, kind = JumpOriginKind.SEARCH)

        val (target, remaining) = state.popThrough(1)
        assertEquals("ch2.xhtml", target?.locator?.href)
        assertEquals(1, remaining.depth)
        assertEquals("ch1.xhtml", remaining.latest?.locator?.href)

        val (missing, unchanged) = remaining.popThrough(5)
        assertNull(missing)
        assertEquals(1, unchanged.depth)
    }

    @Test
    fun removeAtRemovesOnlySelectedEntry() {
        val state =
            JumpHistoryState()
                .push(loc("ch1.xhtml"), "Ch 1", 0.10)
                .push(loc("ch2.xhtml"), "Ch 2", 0.25)
                .push(loc("ch3.xhtml"), "Ch 3", 0.60, kind = JumpOriginKind.SEARCH)

        val afterMiddle = state.removeAt(1)
        assertEquals(2, afterMiddle.depth)
        assertEquals(listOf("ch1.xhtml", "ch3.xhtml"), afterMiddle.entries.map { it.locator.href })

        val unchanged = afterMiddle.removeAt(-1)
        assertEquals(2, unchanged.depth)
    }
}
