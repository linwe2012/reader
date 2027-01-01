package com.linleon.reader.feature.library

import com.linleon.reader.model.LibraryTitleBarMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCollectionsBarCollapseStateTest {
    @Test
    fun singleCollectionExpandedShowsBarAndAddButtonWithoutGlassPill() {
        val state =
            computeLibraryCollectionsBarCollapseState(
                customCollectionCount = 0,
                headerCollapseProgress = 0f,
                useLiquidHeader = true,
            )
        assertFalse(state.hasMultipleCollections)
        assertTrue(state.showBar)
        assertEquals(1f, state.barAlpha, 1e-4f)
        assertTrue(state.showAddButton)
        assertEquals(1f, state.addButtonAlpha, 1e-4f)
        assertFalse(state.showGlassPill)
        assertEquals(0f, state.glassPillProgress, 1e-4f)
    }

    @Test
    fun singleCollectionCollapsedHidesBarAddButtonAndLiquidGlassPill() {
        val liquidCollapsed =
            computeLibraryCollectionsBarCollapseState(
                customCollectionCount = 0,
                headerCollapseProgress = 1f,
                useLiquidHeader = true,
            )
        assertFalse(liquidCollapsed.hasMultipleCollections)
        assertFalse(liquidCollapsed.showBar)
        assertEquals(0f, liquidCollapsed.barAlpha, 1e-4f)
        assertFalse(liquidCollapsed.showAddButton)
        assertEquals(0f, liquidCollapsed.addButtonAlpha, 1e-4f)
        assertFalse(liquidCollapsed.showGlassPill)
        assertEquals(0f, liquidCollapsed.glassPillProgress, 1e-4f)

        val solidCollapsed =
            computeLibraryCollectionsBarCollapseState(
                customCollectionCount = 0,
                headerCollapseProgress = 1f,
                useLiquidHeader = false,
            )
        assertFalse(solidCollapsed.showBar)
        assertFalse(solidCollapsed.showAddButton)
        assertFalse(solidCollapsed.showGlassPill)
    }

    @Test
    fun singleCollectionMidCollapseNeverShowsEmptyLiquidGlassPill() {
        val mid =
            computeLibraryCollectionsBarCollapseState(
                customCollectionCount = 0,
                headerCollapseProgress = 0.4f,
                useLiquidHeader = true,
            )
        assertFalse(mid.showGlassPill)
        assertEquals(0f, mid.glassPillProgress, 1e-4f)
        assertTrue(mid.barAlpha in 0.01f..0.99f)
        assertEquals(mid.barAlpha, mid.addButtonAlpha, 1e-4f)
    }

    @Test
    fun multipleCollectionsCollapsedKeepsCollectionsAndLiquidGlassPillButHidesAddButton() {
        val liquidCollapsed =
            computeLibraryCollectionsBarCollapseState(
                customCollectionCount = 2,
                headerCollapseProgress = 1f,
                useLiquidHeader = true,
            )
        assertTrue(liquidCollapsed.hasMultipleCollections)
        assertTrue(liquidCollapsed.showBar)
        assertEquals(1f, liquidCollapsed.barAlpha, 1e-4f)
        assertFalse(liquidCollapsed.showAddButton)
        assertEquals(0f, liquidCollapsed.addButtonAlpha, 1e-4f)
        assertTrue(liquidCollapsed.showGlassPill)
        assertEquals(1f, liquidCollapsed.glassPillProgress, 1e-4f)

        val solidCollapsed =
            computeLibraryCollectionsBarCollapseState(
                customCollectionCount = 1,
                headerCollapseProgress = 1f,
                useLiquidHeader = false,
            )
        assertTrue(solidCollapsed.hasMultipleCollections)
        assertTrue(solidCollapsed.showBar)
        assertFalse(solidCollapsed.showAddButton)
        assertFalse(solidCollapsed.showGlassPill)
        assertEquals(0f, solidCollapsed.glassPillProgress, 1e-4f)
    }

    @Test
    fun twoRowHeaderModeFollowsScrollCollapseAndReservesExpandedClearance() {
        val expanded =
            computeLibraryHeaderState(
                titleBarMode = LibraryTitleBarMode.TWO_ROW,
                isScrollCollapsed = false,
                forceHeaderExpanded = false,
                customCollectionCount = 0,
            )
        assertFalse(expanded.effectiveCollapsed)
        assertEquals(0f, expanded.targetCollapseProgress, 1e-4f)
        assertFalse(expanded.showCompactTitle)
        assertTrue(expanded.reserveExpandedClearance)

        val collapsed =
            computeLibraryHeaderState(
                titleBarMode = LibraryTitleBarMode.TWO_ROW,
                isScrollCollapsed = true,
                forceHeaderExpanded = false,
                customCollectionCount = 2,
            )
        assertTrue(collapsed.effectiveCollapsed)
        assertEquals(1f, collapsed.targetCollapseProgress, 1e-4f)
        assertFalse(collapsed.showCompactTitle)
        assertTrue(collapsed.reserveExpandedClearance)

        val forcedExpanded =
            computeLibraryHeaderState(
                titleBarMode = LibraryTitleBarMode.TWO_ROW,
                isScrollCollapsed = true,
                forceHeaderExpanded = true,
                customCollectionCount = 2,
            )
        assertFalse(forcedExpanded.effectiveCollapsed)
        assertEquals(0f, forcedExpanded.targetCollapseProgress, 1e-4f)
        assertTrue(forcedExpanded.reserveExpandedClearance)
    }

    @Test
    fun oneRowHeaderModePinsCollapsedAndShowsCompactTitleWhenNoCustomCollections() {
        val withoutCollections =
            computeLibraryHeaderState(
                titleBarMode = LibraryTitleBarMode.ONE_ROW,
                isScrollCollapsed = false,
                forceHeaderExpanded = true,
                customCollectionCount = 0,
            )
        assertTrue(withoutCollections.effectiveCollapsed)
        assertEquals(1f, withoutCollections.targetCollapseProgress, 1e-4f)
        assertTrue(withoutCollections.showCompactTitle)
        assertFalse(withoutCollections.reserveExpandedClearance)

        val withCollections =
            computeLibraryHeaderState(
                titleBarMode = LibraryTitleBarMode.ONE_ROW,
                isScrollCollapsed = false,
                forceHeaderExpanded = false,
                customCollectionCount = 2,
            )
        assertTrue(withCollections.effectiveCollapsed)
        assertEquals(1f, withCollections.targetCollapseProgress, 1e-4f)
        assertFalse(withCollections.showCompactTitle)
        assertFalse(withCollections.reserveExpandedClearance)
    }
}
