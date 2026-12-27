package com.linleon.reader.feature.library

import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySelectionTest {
    private fun book(
        id: String,
        collectionIds: Set<String> = emptySet(),
    ): Book =
        Book(
            id = BookId(id),
            sourceType = BookSourceType.LOCAL_SAF,
            sourceUri = "content://books/$id.epub",
            format = BookFormat.EPUB,
            title = "Book $id",
            collectionIds = collectionIds,
        )

    @Test
    fun enterMultiSelectStartsActiveWithSingleBook() {
        val state = enterMultiSelectWith("b1")
        assertTrue(state.isActive)
        assertEquals(setOf("b1"), state.selectedIds)
        assertEquals(1, state.count)
        assertTrue(state.canOpenDetails)
        assertTrue(state.canAct)
    }

    @Test
    fun toggleBookSelectionAddsAndRemovesAndGatesDetails() {
        var state = enterMultiSelectWith("b1")
        state = toggleBookSelection(state, "b2")
        assertEquals(setOf("b1", "b2"), state.selectedIds)
        assertFalse(state.canOpenDetails)
        assertTrue(state.canAct)

        state = toggleBookSelection(state, "b1")
        assertEquals(setOf("b2"), state.selectedIds)
        assertTrue(state.canOpenDetails)

        state = toggleBookSelection(state, "b2")
        assertTrue(state.selectedIds.isEmpty())
        assertFalse(state.canOpenDetails)
        assertFalse(state.canAct)
    }

    @Test
    fun toggleSelectAllTogglesVisibleIdsWithoutDroppingHiddenSelections() {
        val initial = enterMultiSelectWith("hidden")
        val allVisible = toggleSelectAll(initial, listOf("b1", "b2"))
        assertEquals(setOf("hidden", "b1", "b2"), allVisible.selectedIds)

        val clearedVisible = toggleSelectAll(allVisible, listOf("b1", "b2"))
        assertEquals(setOf("hidden"), clearedVisible.selectedIds)
    }

    @Test
    fun selectedBooksResolveAcrossCollectionsAndIgnoreRemovedIds() {
        val hidden = book("hidden", setOf("c1"))
        val visible = book("visible", setOf("c2"))
        val unselected = book("other", setOf("c2"))
        val state =
            LibraryUiState(
                isLoading = false,
                books = listOf(visible, unselected),
                allBooks = listOf(hidden, visible, unselected),
            )
        val selectedIds = setOf("hidden", "visible", "removed")

        assertEquals(listOf(hidden, visible), resolveSelectedLibraryBooks(state, selectedIds))
        assertEquals(listOf(hidden), resolveSelectedLibraryBooks(state, setOf("hidden", "removed")))
        assertTrue(resolveSelectedLibraryBooks(state, setOf("removed")).isEmpty())
    }

    @Test
    fun collectionMembershipReportsNonePartialAndAll() {
        val b1 = book("b1", setOf("c1"))
        val b2 = book("b2", setOf("c1", "c2"))
        assertEquals(CollectionMembership.ALL, collectionMembershipFor(listOf(b1, b2), "c1"))
        assertEquals(CollectionMembership.PARTIAL, collectionMembershipFor(listOf(b1, b2), "c2"))
        assertEquals(CollectionMembership.NONE, collectionMembershipFor(listOf(b1, b2), "c3"))
        assertEquals(CollectionMembership.NONE, collectionMembershipFor(emptyList(), "c1"))
    }

    @Test
    fun batchCollectionAssignmentAddsAndRemovesCleanly() {
        assertEquals(setOf("c1", "c2"), computeBatchCollectionAssignment(setOf("c1"), "c2", assign = true))
        assertEquals(setOf("c1"), computeBatchCollectionAssignment(setOf("c1", "c2"), "c2", assign = false))
    }
}
