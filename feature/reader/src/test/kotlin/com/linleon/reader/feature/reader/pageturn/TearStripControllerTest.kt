package com.linleon.reader.feature.reader.pageturn

import androidx.compose.ui.geometry.Offset
import com.linleon.reader.model.PageTurnStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TearStripControllerTest {
    @Test
    fun dragBelowThresholdHealsBackWithoutCommittingOrPlayingTearSound() {
        var committedPage = -1
        var playedSounds = 0
        var tickCount = 0
        var haptics = 0
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 5,
                initialStyle = PageTurnStyle.TEAR_STRIP,
                onPageCommitted = { committedPage = it },
                onHapticTick = { haptics++ },
                onTearTick = { tickCount++ },
                onPlaySound = { playedSounds++ },
            )
        controller.updateViewport(1000f, 2000f)

        assertTrue(controller.onDragStart(Offset(920f, 800f), initialDx = -24f))
        assertEquals(PageTurnDirection.NEXT, controller.direction)
        assertEquals(PageTurnInteractionMode.DRAG_HORIZONTAL, PageTurnStyle.TEAR_STRIP.interactionMode)

        controller.onDragMove(Offset(700f, 800f))
        assertTrue("Progress should stay below tipThreshold", controller.progress < PageTurnStyle.TEAR_STRIP.tipThreshold)
        assertTrue("Dragging forward across perforations should emit tear ticks", tickCount > 0)
        assertEquals(tickCount, haptics)

        controller.onDragEnd(velocityXPxPerSec = -100f)
        assertEquals(PageTurnAnimMode.SPRING_BACK, controller.animMode)
        assertEquals(0, playedSounds)

        repeat(40) { controller.stepFrame(0.016f) }
        assertEquals(PageTurnAnimMode.IDLE, controller.animMode)
        assertEquals(0f, controller.progress, 1e-4f)
        assertEquals(-1, committedPage)
    }

    @Test
    fun dragPastThresholdCommitsPlaysSoundAndAdvancesPage() {
        var committedPage = -1
        var playedStyle: PageTurnStyle? = null
        val controller =
            PageTurnController(
                initialPage = 1,
                totalPages = 5,
                initialStyle = PageTurnStyle.TEAR_STRIP,
                onPageCommitted = { committedPage = it },
                onPlaySound = { playedStyle = it },
            )
        controller.updateViewport(1000f, 2000f)

        assertTrue(controller.onDragStart(Offset(900f, 1100f), initialDx = -20f))
        controller.onDragMove(Offset(350f, 1100f))
        assertTrue(controller.progress >= PageTurnStyle.TEAR_STRIP.tipThreshold)

        controller.onDragEnd(velocityXPxPerSec = -200f)
        assertEquals(PageTurnAnimMode.FORWARD, controller.animMode)
        assertEquals(PageTurnStyle.TEAR_STRIP, playedStyle)

        repeat(80) { controller.stepFrame(0.016f) }
        assertEquals(PageTurnAnimMode.IDLE, controller.animMode)
        assertEquals(2, committedPage)
        assertEquals(2, controller.currentPage)
    }

    @Test
    fun backwardTearUsesMirroredForwardProgressWithoutReversingGeometry() {
        val controller =
            PageTurnController(
                initialPage = 2,
                totalPages = 5,
                initialStyle = PageTurnStyle.TEAR_STRIP,
            )
        controller.updateViewport(1000f, 2000f)

        assertTrue(controller.onDragStart(Offset(100f, 900f), initialDx = 30f))
        assertEquals(PageTurnDirection.PREVIOUS, controller.direction)
        assertFalse(controller.usesReversibleBackwardGeometry)

        controller.onDragMove(Offset(550f, 900f))
        assertTrue(controller.progress > 0.45f)
    }

    @Test
    fun tearStripSoundSynthesisProducesNonSilentRipAndTickWaveforms() {
        val synth = PageSoundSynthesizer()
        val rip = synth.synthesizePcm(PageTurnStyle.TEAR_STRIP, seed = 42L)
        assertTrue("Full tear rip waveform should be non-empty", rip.size > PageSoundSynthesizer.SAMPLE_RATE / 4)
        assertTrue("Full tear rip waveform should be audible", rip.maxOf { abs(it.toInt()) } > 4000)

        val tick = synth.synthesizeTearTickPcm(progress = 0.35f, seed = 42L)
        assertTrue("Live tear tick waveform should be non-empty", tick.size > 500)
        assertTrue("Live tear tick waveform should be audible", tick.maxOf { abs(it.toInt()) } > 3000)
    }
}
