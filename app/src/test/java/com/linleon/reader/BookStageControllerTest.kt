package com.linleon.reader

import androidx.compose.ui.geometry.Rect
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookAnimationSpeed
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.LibraryViewMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class BookStageControllerTest {
    private val sampleBook =
        Book(
            id = BookId("book-1"),
            sourceType = BookSourceType.LOCAL_SAF,
            sourceUri = "content://books/1",
            format = BookFormat.EPUB,
            title = "Sample Book",
        )

    private val sampleOrigin =
        ResolvedLaunchOrigin(
            bookId = sampleBook.id.value,
            mode = LibraryViewMode.SPINE_SHELF,
            localBounds = Rect(left = 20f, top = 40f, right = 80f, bottom = 260f),
            spineWidthPx = 60f,
            spineHeightPx = 220f,
        )

    private class PausedDispatcher : CoroutineDispatcher() {
        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) = Unit
    }

    @Test
    fun finishClosingImmediatelyClearsClosingStageState() {
        val controller = BookStageController()
        val scope = CoroutineScope(SupervisorJob() + PausedDispatcher())

        controller.open(
            book = sampleBook,
            origin = sampleOrigin,
            speed = BookAnimationSpeed.STANDARD,
            reduceMotion = false,
            scope = scope,
        )
        controller.close(
            latestOrigin = sampleOrigin,
            speed = BookAnimationSpeed.STANDARD,
            reduceMotion = false,
            scope = scope,
        )
        assertEquals(BookStagePhase.CLOSING, controller.phase)
        assertTrue(controller.isBookMounted)
        assertTrue(controller.isTransitioning)

        controller.finishClosingImmediately(scope)

        assertEquals(BookStagePhase.CLOSED, controller.phase)
        assertNull(controller.activeBook)
        assertNull(controller.activeOrigin)
        assertFalse(controller.isBookMounted)
        assertFalse(controller.isTransitioning)
        assertFalse(controller.useFallbackAnimation)
        assertFalse(controller.useSpineClosePath)
        assertEquals(0f, controller.shelfRecedeProgress(), 0.0001f)
    }

    @Test
    fun finishClosingImmediatelyDoesNotAffectOpeningStage() {
        val controller = BookStageController()
        val scope = CoroutineScope(SupervisorJob() + PausedDispatcher())

        controller.open(
            book = sampleBook,
            origin = sampleOrigin,
            speed = BookAnimationSpeed.STANDARD,
            reduceMotion = false,
            scope = scope,
        )
        assertEquals(BookStagePhase.OPENING, controller.phase)

        controller.finishClosingImmediately(scope)

        assertEquals(BookStagePhase.OPENING, controller.phase)
        assertEquals(sampleBook, controller.activeBook)
        assertTrue(controller.isBookMounted)
    }

    @Test
    fun isBookStageOnTopHidesStageWhenSwitchingLibraryTabs() {
        assertTrue(
            isBookStageOnTop(
                isBookMounted = true,
                currentRoute = "library",
                stageHostRoute = "library",
                activeTab = "library",
                stageHostTab = "library",
            ),
        )
        assertFalse(
            isBookStageOnTop(
                isBookMounted = true,
                currentRoute = "library",
                stageHostRoute = "library",
                activeTab = "settings",
                stageHostTab = "library",
            ),
        )
        assertTrue(
            isBookStageOnTop(
                isBookMounted = true,
                currentRoute = "library",
                stageHostRoute = "library",
                activeTab = "stats",
                stageHostTab = "stats",
            ),
        )
        assertFalse(
            isBookStageOnTop(
                isBookMounted = true,
                currentRoute = "settings",
                stageHostRoute = "library",
                activeTab = "library",
                stageHostTab = "library",
            ),
        )
        assertTrue(
            isBookStageOnTop(
                isBookMounted = true,
                currentRoute = "search",
                stageHostRoute = "search",
                activeTab = "settings",
                stageHostTab = "library",
            ),
        )
        assertFalse(
            isBookStageOnTop(
                isBookMounted = false,
                currentRoute = "library",
                stageHostRoute = "library",
                activeTab = "library",
                stageHostTab = "library",
            ),
        )
    }
}
