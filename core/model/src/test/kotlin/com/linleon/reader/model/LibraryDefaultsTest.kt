package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryDefaultsTest {
    @Test
    fun gridDefaultsToCoverOnlyFrameless() {
        val settings = ReaderSettings()
        assertEquals(LibraryCardDisplayMode.COVER_ONLY, settings.libraryCardDisplayMode)
        assertEquals(LibraryCardFrameMode.FRAMELESS, settings.libraryCardFrameMode)
        assertEquals(LibraryCardDisplayMode.COVER_ONLY, settings.effectiveLibraryDisplayMode(isList = false))
        assertEquals(LibraryCardFrameMode.FRAMELESS, settings.effectiveLibraryFrameMode(isList = false))
    }

    @Test
    fun listDefaultsToCustomAllItemsFrameless() {
        val settings = ReaderSettings()
        val expectedItems = setOf("title", "author", "format", "status", "progress", "read_time")
        assertEquals(LibraryCardDisplayMode.CUSTOM, settings.libraryListDisplayMode)
        assertEquals(LibraryCardFrameMode.FRAMELESS, settings.libraryListFrameMode)
        assertEquals(expectedItems, settings.libraryListItems)
        assertEquals(LibraryCardDisplayMode.CUSTOM, settings.effectiveLibraryDisplayMode(isList = true))
        assertEquals(LibraryCardFrameMode.FRAMELESS, settings.effectiveLibraryFrameMode(isList = true))
        assertEquals(expectedItems, settings.effectiveLibraryItems(isList = true))
    }
}
