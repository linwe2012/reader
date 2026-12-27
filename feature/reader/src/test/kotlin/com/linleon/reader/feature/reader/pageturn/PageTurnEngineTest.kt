package com.linleon.reader.feature.reader.pageturn

import androidx.compose.ui.geometry.Offset
import com.linleon.reader.feature.reader.style.computeSobelNormalPixels
import com.linleon.reader.model.PageTurnStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

class PageTurnEngineTest {
    @Test
    fun clampCurlToSpine_enforcesDualSpineInextensibility() {
        val rng = Random(20261226)
        val w = 1080f
        val h = 1920f
        val eps = 1e-3f

        repeat(500) {
            val cy = rng.nextFloat() * h
            val px = (rng.nextFloat() * 4f - 2f) * w // [-2W, 2W]
            val py = (rng.nextFloat() * 3f - 1f) * h // [-H, 2H]

            val clamped = clampCurlToSpine(px, py, w, h, cy)
            val maxTop = hypot(w, cy)
            val maxBot = hypot(w, h - cy)
            val distTop = hypot(clamped.x, clamped.y)
            val distBot = hypot(clamped.x, clamped.y - h)

            assertTrue(
                "Top spine constraint violated for cy=$cy, raw=($px,$py), clamped=$clamped: $distTop > $maxTop",
                distTop <= maxTop + eps,
            )
            assertTrue(
                "Bottom spine constraint violated for cy=$cy, raw=($px,$py), clamped=$clamped: $distBot > $maxBot",
                distBot <= maxBot + eps,
            )
        }
    }

    @Test
    fun computeElasticaProfile_conservesArcLengthAndTouchesDesk() {
        val width = 1080f
        val n = RidgePushRenderer.STRIPS
        val xOut = FloatArray(n + 1)
        val zOut = FloatArray(n + 1)

        for (alpha in listOf(0.2f, 1.0f, 1.98f)) {
            computeElasticaProfile(width, alpha, n, xOut, zOut)

            var arcLength = 0f
            for (i in 0 until n) {
                arcLength += hypot(xOut[i + 1] - xOut[i], zOut[i + 1] - zOut[i])
            }

            assertEquals(
                "Arc length must equal sheet width for alpha=$alpha",
                width,
                arcLength,
                1e-2f,
            )
            assertTrue(
                "Right edge must remain on desk (|z(N)| < 1e-4 * W) for alpha=$alpha, got ${zOut[n]}",
                abs(zOut[n]) < 1e-4f * width,
            )
        }
    }

    @Test
    fun pageTurnController_slowDragBelowTipThreshold_springsBackWithoutCommit() {
        var committedPage: Int? = null
        val controller =
            PageTurnController(
                initialPage = 2,
                totalPages = 10,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
                onPageCommitted = { committedPage = it },
            )
        controller.updateViewport(1000f, 1800f)

        assertTrue(controller.onDragStart(Offset(920f, 900f), initialDx = -20f))
        controller.onDragMove(Offset(800f, 900f))
        assertTrue("Progress should stay below tipThreshold", controller.progress < PageTurnStyle.PHYSICAL_CURL.tipThreshold)

        controller.onDragEnd(velocityXPxPerSec = -120f)
        assertEquals(PageTurnAnimMode.SPRING_BACK, controller.animMode)

        var safety = 0
        while (controller.stepFrame(1f / 60f) && safety < 200) {
            safety++
        }
        assertEquals(PageTurnAnimMode.IDLE, controller.animMode)
        assertEquals(0f, controller.progress, 1e-4f)
        assertEquals(2, controller.currentPage)
        assertEquals(null, committedPage)
    }

    @Test
    fun pageTurnController_fastLeftFling_commitsNextPage() {
        var committedPage: Int? = null
        val controller =
            PageTurnController(
                initialPage = 2,
                totalPages = 10,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
                onPageCommitted = { committedPage = it },
            )
        controller.updateViewport(1000f, 1800f)

        assertTrue(controller.onDragStart(Offset(920f, 900f), initialDx = -20f))
        controller.onDragMove(Offset(860f, 900f))
        controller.onDragEnd(velocityXPxPerSec = -1200f)
        assertEquals(PageTurnAnimMode.FORWARD, controller.animMode)

        var safety = 0
        while (controller.stepFrame(1f / 60f) && safety < 200) {
            safety++
        }
        assertEquals(PageTurnAnimMode.IDLE, controller.animMode)
        assertEquals(3, controller.currentPage)
        assertEquals(3, committedPage)
    }

    @Test
    fun pageTurnController_backwardDragAndTurn_decrementsCurrentPage() {
        var committedPage: Int? = null
        val controller =
            PageTurnController(
                initialPage = 4,
                totalPages = 10,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
                onPageCommitted = { committedPage = it },
            )
        controller.updateViewport(1000f, 1800f)

        // Drag starting inside left spine zone (x < 0.15 * width) triggers backward turn.
        assertTrue(controller.onDragStart(Offset(80f, 900f), initialDx = 25f))
        assertEquals(PageTurnDirection.PREVIOUS, controller.direction)
        controller.onDragMove(Offset(500f, 900f))
        controller.onDragEnd(velocityXPxPerSec = 1100f)

        var safety = 0
        while (controller.stepFrame(1f / 60f) && safety < 200) {
            safety++
        }
        assertEquals(3, controller.currentPage)
        assertEquals(3, committedPage)

        // Programmatic backward turn also decrements page.
        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.PREVIOUS))
        safety = 0
        while (controller.stepFrame(1f / 60f) && safety < 200) {
            safety++
        }
        assertEquals(2, controller.currentPage)
        assertEquals(2, committedPage)
    }

    @Test
    fun pageTurnController_ridgePush_firesHapticDetentOnceAtTipThreshold() {
        var hapticCount = 0
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 5,
                initialStyle = PageTurnStyle.RIDGE_PUSH,
                onHapticTick = { hapticCount++ },
            )
        controller.updateViewport(1000f, 1800f)

        assertTrue(controller.onDragStart(Offset(950f, 900f), initialDx = -20f))
        // Below 0.62 -> no haptic
        controller.onDragMove(Offset(600f, 900f))
        assertTrue(controller.progress < PageTurnController.RIDGE_TIP_DETENT_PROGRESS)
        assertEquals(0, hapticCount)

        // Crosses 0.62 -> fires once
        controller.onDragMove(Offset(350f, 900f))
        assertTrue(controller.progress >= PageTurnController.RIDGE_TIP_DETENT_PROGRESS)
        assertEquals(1, hapticCount)

        // Further movement past 0.62 -> does not re-fire
        controller.onDragMove(Offset(200f, 900f))
        assertEquals(1, hapticCount)

        // Completing the turn does not re-fire haptic
        controller.onDragEnd(velocityXPxPerSec = -500f)
        var safety = 0
        while (controller.stepFrame(1f / 60f) && safety < 200) {
            safety++
        }
        assertEquals(1, hapticCount)
        assertEquals(1, controller.currentPage)
    }

    @Test
    fun pageTurnController_cannotTurnPastBounds() {
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 1,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
            )
        controller.updateViewport(1000f, 1800f)
        assertFalse(controller.onDragStart(Offset(900f, 900f), initialDx = -20f))
        assertFalse(controller.onDragStart(Offset(50f, 900f), initialDx = 20f))
        assertFalse(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
        assertFalse(controller.startProgrammaticTurn(PageTurnDirection.PREVIOUS))
    }

    @Test
    fun computeSobelNormalPixels_flatHeightfieldProducesNeutralUpNormals() {
        val w = 8
        val h = 8
        val flat = FloatArray(w * h) { 0.25f }
        val pixels = computeSobelNormalPixels(flat, w, h, strength = 2.0f)
        assertEquals(w * h, pixels.size)
        for (px in pixels) {
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            assertEquals(128, r)
            assertEquals(128, g)
            assertEquals(255, b)
        }
    }

    @Test
    fun computeSobelNormalPixels_horizontalSlopeTiltsRedChannelNegatively() {
        val w = 8
        val h = 8
        // Rising height left-to-right at x=3..4 produces positive gx -> negative nx -> r < 128.
        val heights = FloatArray(w * h) { idx -> if ((idx % w) >= 4) 0.5f else -0.5f }
        val pixels = computeSobelNormalPixels(heights, w, h, strength = 1.5f)
        val edgePixel = pixels[4 * w + 3]
        val r = (edgePixel ushr 16) and 0xFF
        val g = (edgePixel ushr 8) and 0xFF
        val b = edgePixel and 0xFF
        assertTrue("Expected negative X normal tilt (r < 120), got r=$r", r < 120)
        assertEquals(128, g)
        assertTrue("Expected positive Z normal component (b > 128), got b=$b", b > 128)
    }
}
