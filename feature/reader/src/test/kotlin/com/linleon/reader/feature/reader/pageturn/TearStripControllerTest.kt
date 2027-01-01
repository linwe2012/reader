package com.linleon.reader.feature.reader.pageturn

import androidx.compose.ui.geometry.Offset
import com.linleon.reader.model.PageTurnStyle
import com.linleon.reader.model.ReaderSettings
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
    fun backwardTurnStacksPreviousPaperBoardWithoutPerforationTicks() {
        var tickCount = 0
        var haptics = 0
        var soundDirection: PageTurnDirection? = null
        val controller =
            PageTurnController(
                initialPage = 2,
                totalPages = 5,
                initialStyle = PageTurnStyle.TEAR_STRIP,
                onHapticTick = { haptics++ },
                onTearTick = { tickCount++ },
                onPlayDirectionalSound = { _, dir -> soundDirection = dir },
            )
        controller.updateViewport(1000f, 2000f)

        assertTrue(controller.onDragStart(Offset(100f, 900f), initialDx = 30f))
        assertEquals(PageTurnDirection.PREVIOUS, controller.direction)
        assertFalse(controller.usesReversibleBackwardGeometry)

        controller.onDragMove(Offset(550f, 900f))
        assertTrue(controller.progress > 0.45f)
        assertEquals("Stacking previous paper board should not emit tear ticks", 0, tickCount)
        assertEquals("Stacking previous paper board should not emit tear haptics", 0, haptics)

        controller.onDragEnd(velocityXPxPerSec = 500f)
        assertEquals(PageTurnDirection.PREVIOUS, soundDirection)

        val start = TearStripRenderer.computePreviousSheetTransform(0f, 1000f, 2000f, 0.35f, 2.75f)
        assertEquals(-1000f, start.translateX, 1e-3f)
        assertTrue(start.scale > 1.02f)
        assertEquals(1f, start.lift, 1e-4f)

        val mid = TearStripRenderer.computePreviousSheetTransform(0.5f, 1000f, 2000f, 0.35f, 2.75f)
        assertEquals(-500f, mid.translateX, 1e-3f)
        assertTrue(mid.scale in 1.001f..start.scale)
        assertTrue(mid.shadowAlpha > 0f)

        val end = TearStripRenderer.computePreviousSheetTransform(1f, 1000f, 2000f, 0.35f, 2.75f)
        assertEquals(0f, end.translateX, 1e-4f)
        assertEquals(0f, end.translateY, 1e-4f)
        assertEquals(1f, end.scale, 1e-4f)
        assertEquals(0f, end.rotationDeg, 1e-4f)
        assertEquals(0f, end.lift, 1e-4f)
        assertEquals(0f, end.shadowAlpha, 1e-4f)
    }

    @Test
    fun tearStripSoundSynthesisProducesNonSilentRipTickAndBoardSettleWaveforms() {
        val synth = PageSoundSynthesizer()
        val rip = synth.synthesizePcm(PageTurnStyle.TEAR_STRIP, seed = 42L, direction = PageTurnDirection.NEXT)
        assertTrue("Full tear rip waveform should be non-empty", rip.size > PageSoundSynthesizer.SAMPLE_RATE / 4)
        assertTrue("Full tear rip waveform should be audible", rip.maxOf { abs(it.toInt()) } > 4000)

        val settle = synth.synthesizePcm(PageTurnStyle.TEAR_STRIP, seed = 42L, direction = PageTurnDirection.PREVIOUS)
        assertTrue("Previous paper-board settle waveform should be non-empty", settle.size > PageSoundSynthesizer.SAMPLE_RATE / 6)
        assertTrue("Previous paper-board settle waveform should be audible", settle.maxOf { abs(it.toInt()) } > 4000)
        assertTrue("Previous settle should be shorter than full tear+fall rip", settle.size < rip.size)

        val tick = synth.synthesizeTearTickPcm(progress = 0.35f, seed = 42L)
        assertTrue("Live tear tick waveform should be non-empty", tick.size > 500)
        assertTrue("Live tear tick waveform should be audible", tick.maxOf { abs(it.toInt()) } > 3000)

        assertTrue(
            "MODE_STATIC AudioTrack starts in STATE_NO_STATIC_DATA before write()",
            PageSoundSynthesizer.isStaticTrackReadyForWrite(android.media.AudioTrack.STATE_NO_STATIC_DATA),
        )
        assertTrue(
            PageSoundSynthesizer.isStaticTrackReadyForWrite(android.media.AudioTrack.STATE_INITIALIZED),
        )
        assertFalse(
            PageSoundSynthesizer.isStaticTrackReadyForWrite(android.media.AudioTrack.STATE_UNINITIALIZED),
        )

        assertEquals(0.50f, ReaderSettings.DEFAULT_PAGE_TURN_SOUND_VOLUME, 1e-4f)
        assertEquals(0.50f, ReaderSettings().sanitizedPageTurnSoundVolume, 1e-4f)
        assertEquals(
            ReaderSettings.MIN_PAGE_TURN_SOUND_VOLUME,
            ReaderSettings(pageTurnSoundVolume = -1f).sanitizedPageTurnSoundVolume,
            1e-4f,
        )
        assertEquals(
            ReaderSettings.MAX_PAGE_TURN_SOUND_VOLUME,
            ReaderSettings(pageTurnSoundVolume = 2f).sanitizedPageTurnSoundVolume,
            1e-4f,
        )
        assertEquals(0.50f, PageSoundSynthesizer.clampVolume(Float.NaN), 1e-4f)
        assertEquals(0f, PageSoundSynthesizer.clampVolume(-0.2f), 1e-4f)
        assertEquals(1f, PageSoundSynthesizer.clampVolume(1.5f), 1e-4f)
    }

    @Test
    fun programmaticTurnsUpdateTurnIdAndRegenerateStripAtTappedY() {
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 5,
                initialStyle = PageTurnStyle.TEAR_STRIP,
            )
        controller.updateViewport(1000f, 2000f)

        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT, Offset(0.82f, 0.22f)))
        val firstParams = controller.buildRenderParams(deltaSec = 0.016f, paperBackColor = 0xFFFFFFFF.toInt())
        assertEquals(1, firstParams.turnId)
        assertEquals(0.22f, firstParams.curlAnchorYNorm, 1e-4f)

        val density = 2.75f
        val stripHeight = TearStripRenderer.computeTearStripHeight(height = 2000f, density = density)
        val firstStripY = TearStripRenderer.computeTearStripY(firstParams.curlAnchorYNorm, 2000f, stripHeight, density)
        assertEquals(440f, firstStripY, 1f)

        // Same turn, same position should not regenerate geometry mid-animation.
        assertFalse(
            TearStripRenderer.shouldRegenerateTearGeometry(
                turnActive = true,
                activeTurnId = firstParams.turnId,
                paramsTurnId = firstParams.turnId,
                generatedWidth = 1000f,
                width = 1000f,
                generatedStripHeight = stripHeight,
                stripHeight = stripHeight,
                generatedStripY = firstStripY,
                stripY = firstStripY,
                cachedForward = true,
                forward = true,
            ),
        )

        // Finish first turn without calling renderer.draw() at progress == 0f/1f (mirrors PageTurnStage).
        repeat(80) { controller.stepFrame(0.016f) }
        assertEquals(PageTurnAnimMode.IDLE, controller.animMode)

        // Second single tap at a different Y position must advance turnId and regenerate strip at new Y.
        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT, Offset(0.82f, 0.78f)))
        val secondParams = controller.buildRenderParams(deltaSec = 0.016f, paperBackColor = 0xFFFFFFFF.toInt())
        assertEquals(2, secondParams.turnId)
        assertEquals(0.78f, secondParams.curlAnchorYNorm, 1e-4f)
        val secondStripY = TearStripRenderer.computeTearStripY(secondParams.curlAnchorYNorm, 2000f, stripHeight, density)
        assertEquals(1560f, secondStripY, 1f)

        assertTrue(
            TearStripRenderer.shouldRegenerateTearGeometry(
                turnActive = true,
                activeTurnId = firstParams.turnId,
                paramsTurnId = secondParams.turnId,
                generatedWidth = 1000f,
                width = 1000f,
                generatedStripHeight = stripHeight,
                stripHeight = stripHeight,
                generatedStripY = firstStripY,
                stripY = secondStripY,
                cachedForward = true,
                forward = true,
            ),
        )

        // Even tapping the exact same Y on a subsequent turn must regenerate so commit state resets.
        assertTrue(
            TearStripRenderer.shouldRegenerateTearGeometry(
                turnActive = true,
                activeTurnId = firstParams.turnId,
                paramsTurnId = secondParams.turnId,
                generatedWidth = 1000f,
                width = 1000f,
                generatedStripHeight = stripHeight,
                stripHeight = stripHeight,
                generatedStripY = firstStripY,
                stripY = firstStripY,
                cachedForward = true,
                forward = true,
            ),
        )
    }

    @Test
    fun interruptedTearStripTurnStartsNextTearAtNewTapY() {
        var committedPage = -1
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 5,
                initialStyle = PageTurnStyle.TEAR_STRIP,
                onPageCommitted = { committedPage = it },
            )
        controller.updateViewport(1000f, 2000f)

        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT, Offset(0.8f, 0.20f)))
        assertEquals(1, controller.turnId)
        while (controller.progress < PageTurnController.TEAR_STRIP_INTERRUPT_PROGRESS) {
            controller.stepFrame(0.016f)
        }

        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT, Offset(0.8f, 0.80f)))
        assertEquals(1, committedPage)
        assertEquals(2, controller.turnId)
        assertEquals(0.80f, controller.curlAnchorYNorm, 1e-4f)
    }

    @Test
    fun springBackCancelFollowedByTapStartsAtNewTapY() {
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 5,
                initialStyle = PageTurnStyle.TEAR_STRIP,
            )
        controller.updateViewport(1000f, 2000f)

        assertTrue(controller.onDragStart(Offset(900f, 400f), initialDx = -24f))
        assertEquals(1, controller.turnId)
        controller.onDragMove(Offset(700f, 400f))
        controller.onDragEnd(velocityXPxPerSec = -50f)
        repeat(40) { controller.stepFrame(0.016f) }
        assertEquals(PageTurnAnimMode.IDLE, controller.animMode)

        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT, Offset(0.85f, 0.75f)))
        assertEquals(2, controller.turnId)
        assertEquals(0.75f, controller.curlAnchorYNorm, 1e-4f)
    }
}
