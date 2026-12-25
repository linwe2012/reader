package com.linleon.reader.feature.library

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookshelfSpineRenderingTest {
    @Test
    fun `tokenizeSpineTitle groups short Latin into tate-chu-yoko and preserves colons`() {
        val segments = tokenizeSpineTitle("围棋：我和AI五五开")
        assertEquals(
            listOf(
                SpineTitleSegment.UprightChar("围"),
                SpineTitleSegment.UprightChar("棋"),
                SpineTitleSegment.UprightChar("："),
                SpineTitleSegment.UprightChar("我"),
                SpineTitleSegment.UprightChar("和"),
                SpineTitleSegment.CompactLatin("AI"),
                SpineTitleSegment.UprightChar("五"),
                SpineTitleSegment.UprightChar("五"),
                SpineTitleSegment.UprightChar("开"),
            ),
            segments,
        )
        assertEquals(9, segments.size)
    }

    @Test
    fun `tokenizeSpineTitle rotates 4-plus char Latin words and keeps punctuation intact`() {
        val segments = tokenizeSpineTitle("Android3D指南")
        assertEquals(
            listOf(
                SpineTitleSegment.RotatedLatin("Android3D"),
                SpineTitleSegment.UprightChar("指"),
                SpineTitleSegment.UprightChar("南"),
            ),
            segments,
        )

        val narrative = tokenizeSpineTitle("她说：明天会更好")
        assertEquals(8, narrative.size)
        assertEquals(SpineTitleSegment.UprightChar("："), narrative[2])
    }

    @Test
    fun `fitSpineTitleSegments applies dynamic sizing tiers and truncates at floor`() {
        val shortPlan = fitSpineTitleSegments(tokenizeSpineTitle("我的报告"), availableHeightDp = 120f)
        assertEquals(11f, shortPlan.fontSizeSp, 0.01f)
        assertEquals(1.5f, shortPlan.slotSpacingDp, 0.01f)

        val mediumPlan = fitSpineTitleSegments(tokenizeSpineTitle("她说：明天会更好"), availableHeightDp = 120f)
        assertEquals(10.5f, mediumPlan.fontSizeSp, 0.01f)
        assertEquals(1.0f, mediumPlan.slotSpacingDp, 0.01f)

        val nineSlotPlan = fitSpineTitleSegments(tokenizeSpineTitle("围棋：我和AI五五开"), availableHeightDp = 120f)
        assertEquals(9.5f, nineSlotPlan.fontSizeSp, 0.01f)
        assertEquals(9, nineSlotPlan.segments.size)

        val tightPlan =
            fitSpineTitleSegments(
                tokenizeSpineTitle("这是一个非常非常长的中文书名用于测试截断效果"),
                availableHeightDp = 90f,
            )
        assertEquals(8.5f, tightPlan.fontSizeSp, 0.01f)
        assertTrue(tightPlan.segments.last() == SpineTitleSegment.UprightChar("…"))
    }

    @Test
    fun `visibleRibbonCount enforces 0, 1, and hard cap of 2 and respects toggle`() {
        assertEquals(0, visibleRibbonCount(bookmarkCount = 0, showBookmarkRibbons = true))
        assertEquals(1, visibleRibbonCount(bookmarkCount = 1, showBookmarkRibbons = true))
        assertEquals(2, visibleRibbonCount(bookmarkCount = 2, showBookmarkRibbons = true))
        assertEquals(2, visibleRibbonCount(bookmarkCount = 3, showBookmarkRibbons = true))
        assertEquals(2, visibleRibbonCount(bookmarkCount = 12, showBookmarkRibbons = true))

        assertEquals(0, visibleRibbonCount(bookmarkCount = 1, showBookmarkRibbons = false))
        assertEquals(0, visibleRibbonCount(bookmarkCount = 3, showBookmarkRibbons = false))
    }

    @Test
    fun `dustyClayRibbonPalette returns exact dark and light tokens`() {
        val dark = dustyClayRibbonPalette(isDarkTheme = true)
        assertEquals(Color(0xFF9E685E), dark.primary)
        assertEquals(Color(0xFF7D4F47), dark.secondary)
        assertEquals(Color(0x29FFFFFF), dark.topEdgeHighlight)
        assertEquals(Color(0x6B000000), dark.shadow)

        val light = dustyClayRibbonPalette(isDarkTheme = false)
        assertEquals(Color(0xFFA4665B), light.primary)
        assertEquals(Color(0xFF804D44), light.secondary)
        assertEquals(Color(0x3DFFFFFF), light.topEdgeHighlight)
        assertEquals(Color(0x38000000), light.shadow)
    }
}
