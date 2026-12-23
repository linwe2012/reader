package com.linleon.reader.feature.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.linleon.reader.core.ui.theme.ReaderTheme
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.LibraryQuery
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val noopCallbacks =
        LibraryScreenCallbacks(
            onOpenBook = {},
            onPickFile = {},
            onPickFolder = {},
            onOpenSources = {},
            onSearchTextChanged = {},
            onSortOrderChanged = {},
            onCollectionSelected = {},
            onToggleViewMode = {},
            onCreateCollection = {},
            onSaveMetadata = { _, _, _ -> },
            onSetCollections = { _, _ -> },
            onRefreshBook = {},
            onRemoveBook = {},
            onDownloadBook = {},
            onDismissStatus = {},
        )

    @Test
    fun displaysLoadingEmptyPopulatedFilteredAndErrorStates() {
        val sampleBook =
            Book(
                id = BookId("b1"),
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = "content://books/1.epub",
                format = BookFormat.EPUB,
                title = "The Left Hand of Darkness",
                author = "Ursula K. Le Guin",
            )
        var currentState by mutableStateOf(LibraryUiState(isLoading = true))
        composeRule.setContent {
            ReaderTheme {
                LibraryScreen(state = currentState, callbacks = noopCallbacks)
            }
        }
        composeRule.onNodeWithText("Loading library").assertIsDisplayed()

        currentState = LibraryUiState(isLoading = false, books = emptyList())
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Your library is empty").assertIsDisplayed()

        currentState =
            LibraryUiState(
                isLoading = false,
                books = listOf(sampleBook),
                collections = listOf(BookCollection("c1", "Sci-Fi", bookCount = 1)),
            )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("The Left Hand of Darkness").assertIsDisplayed()
        composeRule.onNodeWithText("Sci-Fi (1)").assertIsDisplayed()

        currentState =
            LibraryUiState(
                isLoading = false,
                books = emptyList(),
                query = LibraryQuery(searchText = "Nonexistent"),
            )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No matching books").assertIsDisplayed()

        currentState =
            LibraryUiState(
                isLoading = false,
                books = emptyList(),
                errorMessage = "Disk read failure",
            )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Disk read failure").assertIsDisplayed()
    }
}
