package com.linleon.reader.feature.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.linleon.reader.core.ui.theme.ReaderTheme
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        // Fast loads (<250ms) should not flash the loading screen.
        composeRule.onNodeWithText("Loading library").assertDoesNotExist()
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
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

    @Test
    fun swipingHorizontallySwitchesBetweenCollections() {
        val sciFiBook =
            Book(
                id = BookId("b1"),
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = "content://books/1.epub",
                format = BookFormat.EPUB,
                title = "Dune",
                author = "Frank Herbert",
                collectionIds = setOf("c1"),
            )
        val historyBook =
            Book(
                id = BookId("b2"),
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = "content://books/2.epub",
                format = BookFormat.EPUB,
                title = "Sapiens",
                author = "Yuval Noah Harari",
                collectionIds = setOf("c2"),
            )
        val all = listOf(sciFiBook, historyBook)
        val collections =
            listOf(
                BookCollection("c1", "Sci-Fi", bookCount = 1),
                BookCollection("c2", "History", bookCount = 1),
            )
        var selectedId by mutableStateOf<String?>(null)
        composeRule.setContent {
            ReaderTheme {
                val filtered = booksForCollectionPage(allBooks = all, fallbackBooks = all, collectionId = selectedId)
                LibraryScreen(
                    state =
                        LibraryUiState(
                            isLoading = false,
                            books = filtered,
                            allBooks = all,
                            collections = collections,
                            query = LibraryQuery(selectedCollectionId = selectedId),
                        ),
                    callbacks = noopCallbacks.copy(onCollectionSelected = { selectedId = it }),
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(null, selectedId)

        // Swipe left from All -> Sci-Fi (c1)
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals("c1", selectedId)

        // Swipe left from Sci-Fi (c1) -> History (c2)
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals("c2", selectedId)

        // Swipe right from History (c2) -> Sci-Fi (c1)
        composeRule.onRoot().performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals("c1", selectedId)
    }

    @Test
    fun oledToggleUpdatesSettingsInSettingsScreen() {
        var settings by mutableStateOf(ReaderSettings(oledPureBlack = false))
        composeRule.setContent {
            ReaderTheme(darkTheme = true, oledBlack = settings.oledPureBlack) {
                SettingsScreen(
                    selectedLanguageTag = "",
                    bookCount = 0,
                    folderCount = 0,
                    updateState = UpdateCheckUiState(),
                    onBack = {},
                    onOpenFileScan = {},
                    onSelectLanguage = {},
                    onToggleAutoCheckUpdates = {},
                    onCheckForUpdates = {},
                    onOpenUpdateUrl = {},
                    settings = settings,
                    onUpdateSettings = { transform -> settings = transform(settings) },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("OLED Black").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(settings.oledPureBlack)
    }

    @Test
    fun slidingPillBoundsInterpolateSmoothlyAcrossVariableWidthChips() {
        val lefts = listOf(0, 72, 180)
        val widths = listOf(60, 96, 120)

        val atZero = interpolateSlidingPillBounds(0f, lefts, widths)
        assertEquals(0f, atZero!!.first, 0.01f)
        assertEquals(60f, atZero.second, 0.01f)

        val halfway = interpolateSlidingPillBounds(0.5f, lefts, widths)
        assertEquals(36f, halfway!!.first, 0.01f)
        assertEquals(78f, halfway.second, 0.01f)

        val quarterNext = interpolateSlidingPillBounds(1.25f, lefts, widths)
        assertEquals(99f, quarterNext!!.first, 0.01f)
        assertEquals(102f, quarterNext.second, 0.01f)

        val clampedHigh = interpolateSlidingPillBounds(3.5f, lefts, widths)
        assertEquals(180f, clampedHigh!!.first, 0.01f)
        assertEquals(120f, clampedHigh.second, 0.01f)

        assertEquals(1f, chipActiveFraction(1f, 1), 0.001f)
        assertEquals(0.75f, chipActiveFraction(1.25f, 1), 0.001f)
        assertEquals(0.25f, chipActiveFraction(1.25f, 2), 0.001f)
        assertEquals(0f, chipActiveFraction(1.25f, 0), 0.001f)
    }

    @Test
    fun coverTargetSizeDownscalesExactlyToMaxDimension() {
        assertEquals(270 to 360, computeTargetCoverSize(srcWidth = 600, srcHeight = 800, maxDimPx = 360))
        assertEquals(360 to 270, computeTargetCoverSize(srcWidth = 800, srcHeight = 600, maxDimPx = 360))
        assertEquals(200 to 300, computeTargetCoverSize(srcWidth = 200, srcHeight = 300, maxDimPx = 360))
    }

    @Test
    fun coverFitTargetSizeMatchesActualCardBoundsWithoutUpscaling() {
        assertEquals(643 to 643, computeFitTargetCoverSize(srcWidth = 1000, srcHeight = 1000, targetWidthPx = 643, targetHeightPx = 918))
        assertEquals(459 to 918, computeFitTargetCoverSize(srcWidth = 500, srcHeight = 1000, targetWidthPx = 643, targetHeightPx = 918))
        assertEquals(643 to 909, computeFitTargetCoverSize(srcWidth = 905, srcHeight = 1280, targetWidthPx = 643, targetHeightPx = 918))
        assertEquals(300 to 420, computeFitTargetCoverSize(srcWidth = 300, srcHeight = 420, targetWidthPx = 643, targetHeightPx = 918))
        assertEquals(644, snapCoverTargetPx(643))
        assertEquals(640, snapCoverTargetPx(641))
    }

    @Test
    fun coverCacheBudgetClampsWithinSafeHeapBounds() {
        assertEquals(48 * 1024, computeCoverCacheBudgetKb(128L * 1024L * 1024L))
        assertEquals((512 * 1024) / 5, computeCoverCacheBudgetKb(512L * 1024L * 1024L))
        assertEquals(128 * 1024, computeCoverCacheBudgetKb(2048L * 1024L * 1024L))
    }

    @Test
    fun coverPrefetchOrdersNearestAheadFirstInScrollDirection() {
        val forward =
            computeCoverPrefetchIndices(
                totalCount = 100,
                firstVisible = 20,
                lastVisible = 25,
                scrollingForward = true,
                aheadCount = 4,
                behindCount = 2,
            )
        assertEquals(listOf(26, 27, 28, 29, 19, 18), forward)

        val backward =
            computeCoverPrefetchIndices(
                totalCount = 100,
                firstVisible = 20,
                lastVisible = 25,
                scrollingForward = false,
                aheadCount = 4,
                behindCount = 2,
            )
        assertEquals(listOf(19, 18, 17, 16, 26, 27), backward)
    }

    @Test
    fun bookHeroReleaseActionRequiresSecondLeftSwipeAfterTurningFromSpine() {
        // Mid-turn slow release snaps to nearest resting face (front < 0.5, spine >= 0.5).
        assertEquals(
            BookHeroReleaseAction.SNAP_FRONT,
            resolveBookHeroReleaseAction(
                turnProgress = 0.42f,
                startedAtFront = true,
                cumulativeDragX = 62f,
                velocityX = 0f,
                openSwipeThresholdPx = 120f,
                flingVelocityPx = 900f,
                canOpenBook = true,
            ),
        )
        assertEquals(
            BookHeroReleaseAction.SNAP_SPINE,
            resolveBookHeroReleaseAction(
                turnProgress = 0.52f,
                startedAtFront = true,
                cumulativeDragX = 78f,
                velocityX = 0f,
                openSwipeThresholdPx = 120f,
                flingVelocityPx = 900f,
                canOpenBook = true,
            ),
        )
        // Fast right flick snaps to spine even before halfway.
        assertEquals(
            BookHeroReleaseAction.SNAP_SPINE,
            resolveBookHeroReleaseAction(
                turnProgress = 0.25f,
                startedAtFront = true,
                cumulativeDragX = 40f,
                velocityX = 1200f,
                openSwipeThresholdPx = 120f,
                flingVelocityPx = 900f,
                canOpenBook = true,
            ),
        )
        // Dragging left from the spine (even far past 0) turns back to front without opening.
        assertEquals(
            BookHeroReleaseAction.SNAP_FRONT,
            resolveBookHeroReleaseAction(
                turnProgress = 0f,
                startedAtFront = false,
                cumulativeDragX = -260f,
                velocityX = -1400f,
                openSwipeThresholdPx = 120f,
                flingVelocityPx = 900f,
                canOpenBook = true,
            ),
        )
        // Second left swipe starting settled on front opens the book when readable.
        assertEquals(
            BookHeroReleaseAction.OPEN_BOOK,
            resolveBookHeroReleaseAction(
                turnProgress = 0f,
                startedAtFront = true,
                cumulativeDragX = -140f,
                velocityX = -200f,
                openSwipeThresholdPx = 120f,
                flingVelocityPx = 900f,
                canOpenBook = true,
            ),
        )
        // When not locally readable, swiping left from front stays on front.
        assertEquals(
            BookHeroReleaseAction.SNAP_FRONT,
            resolveBookHeroReleaseAction(
                turnProgress = 0f,
                startedAtFront = true,
                cumulativeDragX = -180f,
                velocityX = -1100f,
                openSwipeThresholdPx = 120f,
                flingVelocityPx = 900f,
                canOpenBook = false,
            ),
        )
    }
}
