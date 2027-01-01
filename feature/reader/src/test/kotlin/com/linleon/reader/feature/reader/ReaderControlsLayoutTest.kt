package com.linleon.reader.feature.reader

import com.linleon.reader.model.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderControlsLayoutTest {
    @Test
    fun hidingBottomBarFoldsItemsIntoOverflowAndRestoresOrderWhenReopened() {
        val initial =
            ReaderSettings(
                showReaderBottomTabBar = true,
                readerTopBarItems = listOf("bookmark", "search"),
                readerBottomBarItems = listOf("voice", "chapters", "style"),
            )
        val hidden = initial.copy(showReaderBottomTabBar = false)
        val folded = resolveOverflowControls(hidden, isTextBook = false).map { it.id }
        assertEquals(listOf("voice", "chapters", "style"), folded.take(3))
        assertEquals(listOf("voice", "chapters", "style"), hidden.readerBottomBarItems)

        val restored = hidden.copy(showReaderBottomTabBar = true)
        assertEquals(listOf("voice", "chapters", "style"), restored.readerBottomBarItems)
        val menuOnly = resolveOverflowControls(restored, isTextBook = false).map { it.id }
        assertEquals(false, "voice" in menuOnly)
    }

    @Test
    fun moveControlToReordersAndMovesBetweenAllZones() {
        val start =
            ReaderSettings(
                readerTopBarItems = listOf("search", "bookmark"),
                readerBottomBarItems = listOf("chapters", "style", "voice"),
            )
        // Reorder within bottom bar: move voice to index 0
        val reordered = moveControlTo(start, "voice", ReaderControlPlacement.BOTTOM, targetIndex = 0)
        assertEquals(listOf("voice", "chapters", "style"), reordered.readerBottomBarItems)

        // Move bookmark from top bar into middle of bottom bar
        val movedToBottom = moveControlTo(reordered, "bookmark", ReaderControlPlacement.BOTTOM, targetIndex = 2)
        assertEquals(listOf("search"), movedToBottom.readerTopBarItems)
        assertEquals(listOf("voice", "chapters", "bookmark", "style"), movedToBottom.readerBottomBarItems)

        // Move chapters into top of overflow menu
        val movedToMenu = moveControlTo(movedToBottom, "chapters", ReaderControlPlacement.MENU, targetIndex = 0)
        assertEquals(listOf("voice", "bookmark", "style"), movedToMenu.readerBottomBarItems)
        assertEquals("chapters", resolveMenuOnlyControls(movedToMenu, isTextBook = false).first().id)
    }

    @Test
    fun allControlsVisibleByDefaultAndTrashHidesAndRestores() {
        val defaults = ReaderSettings()
        val menuIds = resolveMenuOnlyControls(defaults, isTextBook = true).map { it.id }
        assertEquals(true, "lookup" in menuIds)
        assertEquals(true, "headings" in menuIds)
        assertEquals(true, "focus" in menuIds)

        val trashed = moveControlTo(defaults, "lookup", ReaderControlPlacement.HIDDEN)
        assertEquals(true, "lookup" in trashed.readerHiddenControls)
        assertEquals(false, "lookup" in resolveMenuOnlyControls(trashed, isTextBook = true).map { it.id })
        assertEquals(false, "lookup" in resolveOverflowControls(trashed, isTextBook = true).map { it.id })
        assertEquals(listOf("lookup"), resolveHiddenControls(trashed, isTextBook = true).map { it.id })

        val restored = moveControlTo(trashed, "lookup", ReaderControlPlacement.TOP, targetIndex = 0)
        assertEquals(false, "lookup" in restored.readerHiddenControls)
        assertEquals("lookup", restored.readerTopBarItems.first())
    }
}
