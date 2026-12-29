package com.linleon.reader.feature.reader.pageturn

import androidx.compose.ui.geometry.Offset
import com.linleon.reader.model.PageTurnStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandGardenControllerTest {
    @Test
    fun horizontalDragTracksFingerAndCancelsOrCommitsInBothDirections() {
        val commits = mutableListOf<Int>()
        val controller =
            PageTurnController(
                initialPage = 2,
                totalPages = 5,
                initialStyle = PageTurnStyle.SAND_GARDEN,
                onPageCommitted = { commits.add(it) },
            )
        controller.updateViewport(1000f, 1600f)
        assertEquals(PageTurnInteractionMode.DRAG_HORIZONTAL, PageTurnStyle.SAND_GARDEN.interactionMode)
        assertTrue(controller.onDragStart(Offset(800f, 600f), -10f))
        controller.onDragMove(Offset(644f, 600f))
        assertEquals(0.2f, controller.progress, 0.001f)
        assertEquals(Offset(0.8f, 0.375f), controller.originNorm)
        controller.onDragMove(Offset(722f, 600f))
        assertEquals(0.1f, controller.progress, 0.001f)
        controller.onDragEnd(0f)
        assertEquals(PageTurnAnimMode.SPRING_BACK, controller.animMode)
        repeat(40) { controller.stepFrame(0.05f) }
        assertEquals(2, controller.currentPage)
        assertTrue(commits.isEmpty())
        assertFalse(controller.isActive)

        assertTrue(controller.onDragStart(Offset(800f, 600f), -10f))
        controller.onDragMove(Offset(410f, 600f))
        assertEquals(PageTurnDirection.NEXT, controller.direction)
        controller.onDragEnd(0f)
        repeat(40) { controller.stepFrame(0.05f) }
        assertEquals(3, controller.currentPage)

        assertTrue(controller.onDragStart(Offset(200f, 900f), 10f))
        controller.onDragMove(Offset(590f, 900f))
        assertEquals(PageTurnDirection.PREVIOUS, controller.direction)
        assertEquals(0.5f, controller.progress, 0.001f)
        controller.onDragEnd(0f)
        repeat(40) { controller.stepFrame(0.05f) }
        assertEquals(2, controller.currentPage)
        assertEquals(listOf(3, 2), commits)
    }

    @Test
    fun tapsUseOriginAndCommitWithoutDragging() {
        val commits = mutableListOf<Int>()
        val controller =
            PageTurnController(
                initialPage = 1,
                totalPages = 3,
                initialStyle = PageTurnStyle.SAND_GARDEN,
                onPageCommitted = { commits.add(it) },
            )
        val origin = Offset(0.18f, 0.67f)
        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.PREVIOUS, origin))
        assertEquals(origin, controller.originNorm)
        repeat(40) { controller.stepFrame(0.05f) }
        assertEquals(0, controller.currentPage)
        assertEquals(listOf(0), commits)
        assertFalse(controller.startProgrammaticTurn(PageTurnDirection.PREVIOUS))
        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
        controller.cancelActiveTurn()
        assertEquals(0, controller.currentPage)
        assertFalse(controller.isActive)
        assertEquals(listOf(0), commits)
    }
}
