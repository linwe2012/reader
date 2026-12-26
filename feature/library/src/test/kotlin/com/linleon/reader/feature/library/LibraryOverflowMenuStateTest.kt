package com.linleon.reader.feature.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryOverflowMenuStateTest {
    @Test
    fun showsPlusWhenOnlyScanImportBookAndFolderArePresent() {
        val state =
            computeLibraryOverflowMenuState(
                isTabMode = true,
                showBottomBar = true,
                barItems = setOf("collections", "sources", "toolbox", "settings"),
            )
        assertTrue(state.showPlusIcon)
        assertFalse(state.showSources)
        assertFalse(state.showCollections)
        assertFalse(state.showToolbox)
        assertFalse(state.showNotes)
        assertFalse(state.showStats)
        assertFalse(state.showNewCollection)
        assertFalse(state.showSettings)
    }

    @Test
    fun showsPlusWhenRemoteSourcesIsTheOnlyExtraItemBeyondScanAndImports() {
        val state =
            computeLibraryOverflowMenuState(
                isTabMode = true,
                showBottomBar = true,
                barItems = setOf("collections", "toolbox", "settings"),
            )
        assertTrue(state.showPlusIcon)
        assertTrue(state.showSources)
        assertFalse(state.showCollections)
        assertFalse(state.showToolbox)
        assertFalse(state.showNotes)
        assertFalse(state.showStats)
        assertFalse(state.showNewCollection)
        assertFalse(state.showSettings)
    }

    @Test
    fun showsThreeDotsWhenToolboxCollectionsOrSettingsAreInMenu() {
        val missingToolbox =
            computeLibraryOverflowMenuState(
                isTabMode = true,
                showBottomBar = true,
                barItems = setOf("collections", "sources", "settings"),
            )
        assertFalse(missingToolbox.showPlusIcon)
        assertTrue(missingToolbox.showToolbox)
        assertFalse(missingToolbox.showStats)

        val missingCollections =
            computeLibraryOverflowMenuState(
                isTabMode = true,
                showBottomBar = true,
                barItems = setOf("sources", "toolbox", "settings"),
            )
        assertFalse(missingCollections.showPlusIcon)
        assertTrue(missingCollections.showCollections)
        assertTrue(missingCollections.showNewCollection)

        val missingSettings =
            computeLibraryOverflowMenuState(
                isTabMode = true,
                showBottomBar = true,
                barItems = setOf("collections", "sources", "toolbox"),
            )
        assertFalse(missingSettings.showPlusIcon)
        assertTrue(missingSettings.showSettings)
        assertTrue(missingSettings.showNotes)
        assertTrue(missingSettings.showStats)

        val missingSettingsWithStatsTab =
            computeLibraryOverflowMenuState(
                isTabMode = true,
                showBottomBar = true,
                barItems = setOf("collections", "sources", "toolbox", "stats"),
            )
        assertFalse(missingSettingsWithStatsTab.showPlusIcon)
        assertTrue(missingSettingsWithStatsTab.showSettings)
        assertTrue(missingSettingsWithStatsTab.showNotes)
        assertFalse(missingSettingsWithStatsTab.showStats)

        val barHidden =
            computeLibraryOverflowMenuState(
                isTabMode = false,
                showBottomBar = false,
                barItems = setOf("collections", "sources", "toolbox", "stats", "settings"),
            )
        assertFalse(barHidden.showPlusIcon)
        assertTrue(barHidden.showSources)
        assertTrue(barHidden.showToolbox)
        assertTrue(barHidden.showNotes)
        assertTrue(barHidden.showStats)
        assertTrue(barHidden.showSettings)
    }
}
