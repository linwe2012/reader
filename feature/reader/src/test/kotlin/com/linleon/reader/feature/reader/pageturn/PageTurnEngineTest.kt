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

        var frames = 0
        var prevProgress = controller.progress
        while (controller.stepFrame(1f / 60f) && frames < 200) {
            frames++
            assertTrue("Progress should decrease monotonically during fall-back", controller.progress <= prevProgress + 1e-4f)
            prevProgress = controller.progress
        }
        assertTrue("Fall-back animation should glide smoothly over >= 10 frames (got $frames)", frames >= 10)
        assertEquals(PageTurnAnimMode.IDLE, controller.animMode)
        assertEquals(0f, controller.progress, 1e-4f)
        assertEquals(2, controller.currentPage)
        assertEquals(null, committedPage)
    }

    @Test
    fun pageTurnController_dragStart_catchesUpFromRightEdgeOver100ms() {
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 5,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
            )
        controller.updateViewport(1000f, 1800f)

        assertTrue(controller.onDragStart(Offset(600f, 900f), initialDx = -20f))
        controller.onDragMove(Offset(560f, 900f))
        assertTrue(controller.isCatchingUp)
        assertEquals(1000f, controller.displayedPointerPx.x, 1e-2f)

        // Halfway through 0.10s catch-up, displayed pointer is between right edge and finger.
        assertTrue(controller.stepFrame(0.05f))
        assertTrue(controller.displayedPointerPx.x in 561f..999f)

        // After 0.10s total, displayed pointer reaches finger 1:1.
        assertFalse(controller.stepFrame(0.06f))
        assertFalse(controller.isCatchingUp)
        assertEquals(560f, controller.displayedPointerPx.x, 1e-2f)
    }

    @Test
    fun pageTurnController_buildRenderParams_forwardsShowBackFaceText() {
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 3,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
            )
        val hidden = controller.buildRenderParams(deltaSec = 0.016f, paperBackColor = 0xFFF5F1E8.toInt(), showBackFaceText = false)
        val shown = controller.buildRenderParams(deltaSec = 0.016f, paperBackColor = 0xFFF5F1E8.toInt(), showBackFaceText = true)
        assertFalse(hidden.showBackFaceText)
        assertTrue(shown.showBackFaceText)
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

    @Test
    fun physicalCurlLighting_normalsAreFiniteAndUnitAcrossFoldAngles() {
        val angles = listOf(0f, 0.3f, 0.785398f, 1.570796f, 2.3f, 3.1415926f)
        val us = listOf(0f, 0.1f, 0.3f, 0.5f, 0.75f, 0.95f, 1f)
        for (angle in angles) {
            val nx = kotlin.math.cos(angle)
            val ny = kotlin.math.sin(angle)
            for (u in us) {
                val (bx, by, bz) = computeCurlCrestNormal(nx, ny, u)
                assertTrue("bx must be finite", bx.isFinite())
                assertTrue("by must be finite", by.isFinite())
                assertTrue("bz must be finite", bz.isFinite())
                val len = kotlin.math.sqrt(bx * bx + by * by + bz * bz)
                assertEquals("Bend normal must be unit length", 1f, len, 1e-4f)
            }
        }
        val (fx, fy, fz) = computeCurlCrestNormal(0.6f, 0.8f, 1f)
        assertEquals(0f, fx, 1e-5f)
        assertEquals(0f, fy, 1e-5f)
        assertEquals(1f, fz, 1e-5f)
    }

    @Test
    fun physicalCurlLighting_overlayRespectsEndpointsBandAndDarkModeCaps() {
        assertEquals(0f, computeCurlCrestOverlayAlpha(1f, 0f, 0.2f, 0f, isDark = false), 1e-6f)
        assertEquals(0f, computeCurlCrestOverlayAlpha(1f, 0f, 0.2f, 1f, isDark = false), 1e-6f)
        assertEquals(0f, computeCurlCrestOverlayAlpha(1f, 0f, 1f, 0.5f, isDark = false), 1e-6f)
        assertEquals(0f, computeCurlCrestOverlayAlpha(-0.6f, 0.8f, 1f, 0.5f, isDark = true), 1e-6f)

        var sawPositive = false
        var sawNegative = false
        for (angle in listOf(0f, 0.5f, 1.0f, 1.57f, 2.2f, 3.14f, 4.0f, 5.2f)) {
            val nx = kotlin.math.cos(angle)
            val ny = kotlin.math.sin(angle)
            for (u in listOf(0f, 0.15f, 0.35f, 0.6f, 0.85f)) {
                val lightAlpha = computeCurlCrestOverlayAlpha(nx, ny, u, 0.5f, isDark = false)
                val darkAlpha = computeCurlCrestOverlayAlpha(nx, ny, u, 0.5f, isDark = true)
                assertTrue("Light alpha out of bounds: $lightAlpha", lightAlpha in -CURL_MAX_DARKEN_LIGHT..CURL_MAX_BRIGHTEN_LIGHT)
                assertTrue("Dark alpha out of bounds: $darkAlpha", darkAlpha in -CURL_MAX_DARKEN_DARK..CURL_MAX_BRIGHTEN_DARK)
                if (lightAlpha > 1e-4f) sawPositive = true
                if (lightAlpha < -1e-4f) sawNegative = true
            }
        }
        assertTrue("Expected at least one brightened orientation under upper-left light", sawPositive)
        assertTrue("Expected at least one darkened orientation under upper-left light", sawNegative)
    }

    @Test
    fun physicalCurlShadow_offsetMatchesFixedUpperLeftLightAndFadesAtEndpoints() {
        val density = 2.5f
        val offset12Dp = computeCurlShadowOffsetPx(12f * density)
        assertEquals(4.62f, offset12Dp.x / density, 0.15f)
        assertEquals(8.46f, offset12Dp.y / density, 0.15f)

        val atStart = computeCurlShadowParams(0f, density, isDark = false)
        val atMidLight = computeCurlShadowParams(0.5f, density, isDark = false)
        val atMidDark = computeCurlShadowParams(0.5f, density, isDark = true)
        val atEnd = computeCurlShadowParams(1f, density, isDark = false)

        assertEquals(0f, atStart.contactAlpha, 1e-6f)
        assertEquals(0f, atStart.broadAlpha, 1e-6f)
        assertEquals(0f, atStart.frontFlapAlpha, 1e-6f)
        assertEquals(0f, atEnd.contactAlpha, 1e-6f)
        assertEquals(0f, atEnd.broadAlpha, 1e-6f)
        assertEquals(0f, atEnd.frontFlapAlpha, 1e-6f)

        assertTrue("Contact width should be 2..6 dp", atMidLight.contactWidthPx / density in 2f..6f)
        assertTrue("Broad width should be 10..40 dp", atMidLight.broadWidthPx / density in 10f..40f)
        assertTrue("Front flap blur should be 6..20 dp", atMidLight.frontFlapBlurPx / density in 6f..20f)
        assertTrue("Front flap shadow should be visible at mid-turn", atMidLight.frontFlapAlpha > 0.2f)
        assertTrue("Night mode contact shadow should be softer", atMidDark.contactAlpha < atMidLight.contactAlpha)
        assertTrue("Night mode broad shadow should be softer", atMidDark.broadAlpha < atMidLight.broadAlpha)
        assertTrue("Night mode front flap shadow should be softer", atMidDark.frontFlapAlpha < atMidLight.frontFlapAlpha)

        val atContact = computeCurlShadowParams(0.5f, density, isDark = false, distanceFactor = 0f)
        assertEquals(0f, atContact.offsetPx.x, 1e-6f)
        assertEquals(0f, atContact.offsetPx.y, 1e-6f)
        assertTrue("Lifted offset should exceed contact offset", atMidLight.offsetPx.x > atContact.offsetPx.x)
    }

    @Test
    fun pageTurnController_backwardRenderParams_invertsVisualProgressOnceAndForwardsDensityAndDark() {
        val controller =
            PageTurnController(
                initialPage = 3,
                totalPages = 6,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
            )
        controller.updateViewport(1000f, 1800f)
        assertTrue(controller.onDragStart(Offset(80f, 900f), initialDx = 30f))
        assertEquals(PageTurnDirection.PREVIOUS, controller.direction)
        controller.onDragMove(Offset(470f, 900f))
        val rawProgress = controller.progress
        val params =
            controller.buildRenderParams(
                deltaSec = 0.016f,
                paperBackColor = 0xFF1A1A1A.toInt(),
                density = 3.0f,
                isDark = true,
            )
        assertEquals(1f - rawProgress, params.progress, 1e-5f)
        assertEquals(3.0f, params.density, 1e-5f)
        assertTrue(params.isDark)

        controller.cancelActiveTurn()
        assertEquals(PageTurnAnimMode.IDLE, controller.animMode)
        assertEquals(0f, controller.progress, 1e-6f)
        assertEquals(3, controller.currentPage)
    }

    @Test
    fun physicalCurlGeometry_fallbackConvergesToMinusWidthAndZeroFlapArea() {
        val w = 1080f
        val h = 1920f
        for (cyNorm in listOf(0.06f, 0.25f, 0.5f, 0.85f, 0.94f)) {
            val cy = cyNorm * h
            val params =
                TurnRenderParams(
                    progress = 1f,
                    isDragging = false,
                    animMode = PageTurnAnimMode.IDLE,
                    direction = PageTurnDirection.NEXT,
                    curlAnchorYNorm = cyNorm,
                    pointerPx = Offset.Zero,
                    releaseStartPx = Offset.Zero,
                    releaseT = 1f,
                    ridgePushYNorm = 0.5f,
                    originNorm = Offset(0.95f, cyNorm),
                    deltaSec = 0.016f,
                    paperBackColor = 0xFFF5F1E8.toInt(),
                )
            val geom = computePhysicalCurlGeometry(w, h, params)
            assertEquals("Fallback peeledX must reach -width for cy=$cy", -w, geom.peeledX, 1e-3f)
            assertEquals("Fallback peeledY must reach cy=$cy", cy, geom.peeledY, 1e-3f)
            assertEquals("Fallback clipped flap area must reach 0 at p=1 for cy=$cy", 0f, geom.clippedFlapAreaPx, 1e-2f)
        }
    }

    @Test
    fun physicalCurlGeometry_forwardReleaseAndBackwardCancelReachZeroFlapArea() {
        val w = 1080f
        val h = 1920f

        // NEXT forward release reaches x = -width and 0 clipped flap area at releaseT = 1.
        val nextReleaseEnd =
            computePhysicalCurlGeometry(
                w,
                h,
                TurnRenderParams(
                    progress = 1f,
                    isDragging = false,
                    animMode = PageTurnAnimMode.FORWARD,
                    direction = PageTurnDirection.NEXT,
                    curlAnchorYNorm = 0.6f,
                    pointerPx = Offset(120f, h * 0.6f),
                    releaseStartPx = Offset(480f, h * 0.65f),
                    releaseT = 1f,
                    ridgePushYNorm = 0.6f,
                    originNorm = Offset(0.9f, 0.6f),
                    deltaSec = 0.016f,
                    paperBackColor = 0xFFF5F1E8.toInt(),
                ),
            )
        assertEquals(-w, nextReleaseEnd.peeledX, 1e-2f)
        assertEquals(0f, nextReleaseEnd.clippedFlapAreaPx, 1e-2f)

        // PREVIOUS spring-back (cancelled backward turn) returns peeled edge to -width -> 0 flap area.
        val prevCancelEnd =
            computePhysicalCurlGeometry(
                w,
                h,
                TurnRenderParams(
                    progress = 1f,
                    isDragging = false,
                    animMode = PageTurnAnimMode.SPRING_BACK,
                    direction = PageTurnDirection.PREVIOUS,
                    curlAnchorYNorm = 0.5f,
                    pointerPx = Offset(120f, h * 0.5f),
                    releaseStartPx = Offset(-200f, h * 0.5f),
                    releaseT = 1f,
                    ridgePushYNorm = 0.5f,
                    originNorm = Offset(0.08f, 0.5f),
                    deltaSec = 0.016f,
                    paperBackColor = 0xFFF5F1E8.toInt(),
                ),
            )
        assertEquals(-w, prevCancelEnd.peeledX, 1e-2f)
        assertEquals(0f, prevCancelEnd.clippedFlapAreaPx, 1e-2f)

        // PREVIOUS forward release completes smoothly back onto the right edge (anchorX = width, clamped <= width - 0.5f).
        val prevCommitEnd =
            computePhysicalCurlGeometry(
                w,
                h,
                TurnRenderParams(
                    progress = 0f,
                    isDragging = false,
                    animMode = PageTurnAnimMode.FORWARD,
                    direction = PageTurnDirection.PREVIOUS,
                    curlAnchorYNorm = 0.5f,
                    pointerPx = Offset(900f, h * 0.5f),
                    releaseStartPx = Offset(150f, h * 0.52f),
                    releaseT = 1f,
                    ridgePushYNorm = 0.5f,
                    originNorm = Offset(0.08f, 0.5f),
                    deltaSec = 0.016f,
                    paperBackColor = 0xFFF5F1E8.toInt(),
                ),
            )
        assertEquals(w, prevCommitEnd.peeledX, 0.51f)
    }

    @Test
    fun pageTurnController_preservesDragVelocityIntoReleaseDuration() {
        val slow =
            PageTurnController(
                initialPage = 1,
                totalPages = 10,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
            )
        val fast =
            PageTurnController(
                initialPage = 1,
                totalPages = 10,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
            )
        slow.updateViewport(1000f, 1800f)
        fast.updateViewport(1000f, 1800f)

        assertTrue(slow.onDragStart(Offset(920f, 900f), initialDx = -20f))
        assertTrue(fast.onDragStart(Offset(920f, 900f), initialDx = -20f))
        slow.onDragMove(Offset(400f, 900f))
        fast.onDragMove(Offset(400f, 900f))
        // Let the 0.10s edge-to-finger catch-up finish so both drags cross tipThreshold.
        repeat(7) {
            slow.stepFrame(1f / 60f)
            fast.stepFrame(1f / 60f)
        }
        assertTrue(slow.progress >= PageTurnStyle.PHYSICAL_CURL.tipThreshold)
        assertTrue(fast.progress >= PageTurnStyle.PHYSICAL_CURL.tipThreshold)

        // Both cross tip threshold (FORWARD mode); faster fling should finish in fewer frames.
        slow.onDragEnd(velocityXPxPerSec = -200f)
        fast.onDragEnd(velocityXPxPerSec = -3200f)
        assertEquals(PageTurnAnimMode.FORWARD, slow.animMode)
        assertEquals(PageTurnAnimMode.FORWARD, fast.animMode)

        var slowFrames = 0
        while (slow.stepFrame(1f / 60f) && slowFrames < 200) slowFrames++
        var fastFrames = 0
        while (fast.stepFrame(1f / 60f) && fastFrames < 200) fastFrames++

        assertTrue(
            "Faster fling should finish sooner than slow release (fast=$fastFrames, slow=$slowFrames)",
            fastFrames < slowFrames,
        )
    }

    @Test
    fun pageTurnController_triangleFoldMatchesHorizontalFallWindowAndUnfoldsCleanly() {
        fun countForwardReleaseFrames(
            startY: Float,
            endPos: Offset,
        ): Int {
            val ctrl =
                PageTurnController(
                    initialPage = 1,
                    totalPages = 10,
                    initialStyle = PageTurnStyle.PHYSICAL_CURL,
                )
            ctrl.updateViewport(1000f, 1800f)
            assertTrue(ctrl.onDragStart(Offset(920f, startY), initialDx = -20f))
            ctrl.onDragMove(endPos)
            repeat(7) { ctrl.stepFrame(1f / 60f) }
            ctrl.onDragEnd(velocityXPxPerSec = -250f)
            assertEquals(PageTurnAnimMode.FORWARD, ctrl.animMode)
            var frames = 0
            while (ctrl.stepFrame(1f / 60f) && frames < 120) frames++
            return frames
        }

        val horizontalFrames = countForwardReleaseFrames(startY = 900f, endPos = Offset(300f, 900f))
        val triangleFrames = countForwardReleaseFrames(startY = 1550f, endPos = Offset(300f, 220f))
        assertTrue(
            "Triangle fold ($triangleFrames frames) should finish in roughly the same crisp window as horizontal ($horizontalFrames frames)",
            kotlin.math.abs(triangleFrames - horizontalFrames) <= 4 && triangleFrames in 8..20,
        )

        // Mid-release of a steep triangle fold should have already unfolded most of the vertical offset.
        val midGeom =
            computePhysicalCurlGeometry(
                1000f,
                1800f,
                TurnRenderParams(
                    progress = 0.99f,
                    isDragging = false,
                    animMode = PageTurnAnimMode.FORWARD,
                    direction = PageTurnDirection.NEXT,
                    curlAnchorYNorm = 0.85f,
                    pointerPx = Offset(300f, 220f),
                    releaseStartPx = Offset(300f, 220f),
                    releaseT = 0.7f,
                    ridgePushYNorm = 0.85f,
                    originNorm = Offset(0.9f, 0.85f),
                    deltaSec = 0.016f,
                    paperBackColor = 0xFFF5F1E8.toInt(),
                ),
            )
        assertTrue(
            "Triangle fold should settle vertically toward anchorY before exit (peeledY=${midGeom.peeledY})",
            midGeom.peeledY > 1300f,
        )
    }

    @Test
    fun bitmapPinStore_retainsTargetThroughCommitAndHoldsOnCancelOrMissingTarget() {
        val traces = mutableListOf<String>()
        val store = PageTurnBitmapPinStore<String>(traceSink = { traces += it })
        val cache = mutableMapOf(0 to "bmp_p0", 1 to "bmp_p1", 2 to "bmp_p2")

        // 1. Rest on page 1 pins visible bitmap.
        val rest =
            store.resolve(
                currentPage = 1,
                targetPage = 1,
                isActive = false,
                isSpringBack = false,
                usesReversibleBackward = false,
                renderGeneration = 1L,
                cacheLookup = { cache[it] },
            )
        assertEquals("bmp_p1", rest?.fromBitmap)
        assertEquals("bmp_p1", rest?.toBitmap)

        // 2. Active backward turn (page 1 -> page 0) swaps from/to and pins target.
        val backActive =
            store.resolve(
                currentPage = 1,
                targetPage = 0,
                isActive = true,
                isSpringBack = false,
                usesReversibleBackward = true,
                renderGeneration = 1L,
                cacheLookup = { cache[it] },
            )
        assertEquals("bmp_p0", backActive?.fromBitmap)
        assertEquals("bmp_p1", backActive?.toBitmap)
        assertTrue(backActive?.targetReady == true)

        // 3. Evict entire LRU cache before commit: pinned target survives commit with no blank frame.
        cache.clear()
        store.onPageCommitted(committedPage = 0, renderGeneration = 2L)
        val postCommit =
            store.resolve(
                currentPage = 0,
                targetPage = 0,
                isActive = false,
                isSpringBack = false,
                usesReversibleBackward = false,
                renderGeneration = 2L,
                cacheLookup = { cache[it] },
            )
        assertEquals("bmp_p0", postCommit?.fromBitmap)
        assertEquals("bmp_p0", postCommit?.toBitmap)

        // 4. Missing target holds last complete frame instead of returning null.
        val missingTarget =
            store.resolve(
                currentPage = 0,
                targetPage = 1,
                isActive = true,
                isSpringBack = false,
                usesReversibleBackward = false,
                renderGeneration = 2L,
                cacheLookup = { cache[it] },
            )
        assertEquals("bmp_p0", missingTarget?.fromBitmap)
        assertEquals("bmp_p0", missingTarget?.toBitmap)
        assertFalse(missingTarget?.targetReady ?: true)

        // 5. Traces only contain synthetic page IDs and generations.
        assertTrue(traces.isNotEmpty())
        assertTrue(traces.all { it.contains("page=#") || it.contains("cur=#") })
    }

    @Test
    fun pageTurnController_speedMultiplier_scalesAllProceduralStylesAndPalmPushTapIsFast() {
        fun countProgrammaticFrames(
            style: PageTurnStyle,
            speed: Float,
        ): Int {
            val controller =
                PageTurnController(
                    initialPage = 0,
                    totalPages = 5,
                    initialStyle = style,
                )
            controller.updateViewport(1000f, 1800f)
            controller.speedMultiplier = speed
            assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
            var frames = 0
            while (controller.stepFrame(1f / 60f) && frames < 400) {
                frames++
            }
            return frames
        }

        val scaledStyles =
            listOf(
                PageTurnStyle.PHYSICAL_CURL,
                PageTurnStyle.RIDGE_PUSH,
                PageTurnStyle.PALM_PUSH,
                PageTurnStyle.BURN_THROUGH,
                PageTurnStyle.FLUID_INK_WASH,
                PageTurnStyle.SAND_GARDEN,
                PageTurnStyle.TEAR_STRIP,
            )
        for (style in scaledStyles) {
            val slowFrames = countProgrammaticFrames(style, 0.5f)
            val normalFrames = countProgrammaticFrames(style, 1.0f)
            val fastFrames = countProgrammaticFrames(style, 2.0f)
            assertTrue("Expected $style slow ($slowFrames) > normal ($normalFrames)", slowFrames > normalFrames)
            assertTrue("Expected $style normal ($normalFrames) > fast ($fastFrames)", normalFrames > fastFrames)
        }

        // Single-tap Palm push at 1.0x should be brisk (~0.42s, ~25 frames at 60fps).
        val palmPushNormalFrames = countProgrammaticFrames(PageTurnStyle.PALM_PUSH, 1.0f)
        assertTrue(
            "Expected brisk single-tap Palm push (~25 frames at 60fps), got $palmPushNormalFrames",
            palmPushNormalFrames in 20..30,
        )

        // Default ReaderSettings page-turn style should be Palm push.
        assertEquals(
            PageTurnStyle.PALM_PUSH,
            com.linleon.reader.model
                .ReaderSettings()
                .pageTurnStyle,
        )

        fun countDragReleaseFrames(speed: Float): Int {
            val controller =
                PageTurnController(
                    initialPage = 0,
                    totalPages = 5,
                    initialStyle = PageTurnStyle.PHYSICAL_CURL,
                )
            controller.updateViewport(1000f, 1800f)
            controller.speedMultiplier = speed
            assertTrue(controller.onDragStart(Offset(920f, 900f), initialDx = -20f))
            controller.onDragMove(Offset(860f, 900f))
            controller.onDragEnd(velocityXPxPerSec = -1200f)
            var frames = 0
            while (controller.stepFrame(1f / 60f) && frames < 400) {
                frames++
            }
            return frames
        }

        val slowRelease = countDragReleaseFrames(0.5f)
        val normalRelease = countDragReleaseFrames(1.0f)
        val fastRelease = countDragReleaseFrames(2.0f)
        assertTrue("Expected slow release ($slowRelease) > normal ($normalRelease)", slowRelease > normalRelease)
        assertTrue("Expected normal release ($normalRelease) > fast ($fastRelease)", normalRelease > fastRelease)
    }

    @Test
    fun burnThroughContour_climbsFasterUpwardAndStaysNonNegative() {
        val baseRadius = 400f
        val upAngle = (-Math.PI / 2.0).toFloat()
        val downAngle = (Math.PI / 2.0).toFloat()
        val upRadius = estimateBurnFrontRadiusPx(baseRadius, upAngle, timeSec = 0.25f)
        val downRadius = estimateBurnFrontRadiusPx(baseRadius, downAngle, timeSec = 0.25f)
        assertTrue("Upward burn radius ($upRadius) should exceed downward ($downRadius)", upRadius > downRadius)

        for (step in 0..36) {
            val angle = (step / 36f) * (2.0 * Math.PI).toFloat()
            val r = estimateBurnFrontRadiusPx(baseRadius, angle, timeSec = 0.5f)
            assertTrue("Burn contour radius must be finite and non-negative, got $r", r.isFinite() && r >= 0f)
        }
    }

    @Test
    fun pageTurnController_buildRenderParams_forwardsLightConfig() {
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 3,
                initialStyle = PageTurnStyle.BURN_THROUGH,
            )
        val params =
            controller.buildRenderParams(
                deltaSec = 0.008f,
                paperBackColor = 0xFFF5F1E8.toInt(),
                lightX = 0.15f,
                lightY = -0.25f,
                lightZ = 2.5f,
                lightIntensity = 0.7f,
                lightWarmth = 0.35f,
            )
        assertEquals(0.15f, params.lightX, 1e-5f)
        assertEquals(-0.25f, params.lightY, 1e-5f)
        assertEquals(2.5f, params.lightZ, 1e-5f)
        assertEquals(0.7f, params.lightIntensity, 1e-5f)
        assertEquals(0.35f, params.lightWarmth, 1e-5f)
    }

    @Test
    fun pageTurnController_burnThrough_supportsSlowMotion01xAnd02x() {
        fun countFrames(speed: Float): Int {
            val controller =
                PageTurnController(
                    initialPage = 0,
                    totalPages = 5,
                    initialStyle = PageTurnStyle.BURN_THROUGH,
                )
            controller.updateViewport(1000f, 1800f)
            controller.speedMultiplier = speed
            assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
            var frames = 0
            while (controller.stepFrame(1f / 60f) && frames < 1500) {
                frames++
            }
            assertEquals(PageTurnAnimMode.IDLE, controller.animMode)
            return frames
        }

        val frames1x = countFrames(1.0f)
        val frames02x = countFrames(0.2f)
        val frames01x = countFrames(0.1f)

        // 1.0x default is 1.68s (~100 frames at 60fps); 0.2x is ~5x; 0.1x is ~10x.
        assertTrue("Expected 1.0x burn-through around 1.68s (~100 frames), got $frames1x", frames1x in 95..110)
        assertTrue("Expected 0.2x (~5x duration) to be ~500 frames, got $frames02x", frames02x in 480..530)
        assertTrue("Expected 0.1x (~10x duration) to be ~1000 frames, got $frames01x", frames01x in 980..1040)
    }

    @Test
    fun pageTurnController_burnThrough_allowsEarlyInterruptOnceFireClears() {
        val committed = mutableListOf<Int>()
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 5,
                initialStyle = PageTurnStyle.BURN_THROUGH,
                onPageCommitted = { committed += it },
            )
        controller.updateViewport(1000f, 1800f)

        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
        // Early in the burn (fire still active), tapping again is ignored.
        repeat(10) { controller.stepFrame(1f / 60f) }
        assertTrue(controller.progress < PageTurnController.BURN_THROUGH_INTERRUPT_PROGRESS)
        assertFalse(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
        assertEquals(0, controller.currentPage)
        assertTrue(committed.isEmpty())

        // Advance until progress crosses BURN_THROUGH_INTERRUPT_PROGRESS (fire cleared, smoke tail).
        var guard = 0
        while (controller.progress < PageTurnController.BURN_THROUGH_INTERRUPT_PROGRESS && guard < 100) {
            controller.stepFrame(1f / 60f)
            guard++
        }
        assertEquals(PageTurnAnimMode.FORWARD, controller.animMode)
        assertTrue(controller.progress >= PageTurnController.BURN_THROUGH_INTERRUPT_PROGRESS)

        // Tapping NEXT now commits page 1 immediately and starts turning 1 -> 2.
        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
        assertEquals(listOf(1), committed)
        assertEquals(1, controller.currentPage)
        assertEquals(2, controller.targetPage)
        assertEquals(PageTurnAnimMode.FORWARD, controller.animMode)
        assertTrue(controller.progress < 0.05f)

        // Advance into the smoke tail again and tap PREVIOUS -> commits page 2 and turns 2 -> 1.
        guard = 0
        while (controller.progress < PageTurnController.BURN_THROUGH_INTERRUPT_PROGRESS && guard < 100) {
            controller.stepFrame(1f / 60f)
            guard++
        }
        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.PREVIOUS))
        assertEquals(listOf(1, 2), committed)
        assertEquals(2, controller.currentPage)
        assertEquals(1, controller.targetPage)
    }

    @Test
    fun composePageBitmapCache_invalidatesOnConfigAndRejectsStaleGenerations() {
        val cache = ComposePageBitmapCache<String>(maxEntries = 3)
        val pagesA = listOf("p0", "p1", "p2", "p3")
        val pagesB = listOf("p0", "p1", "p2", "p3")

        val gen1 = cache.configure(width = 1080, height = 2400, captureSignature = "sig1", pagesRef = pagesA)
        assertEquals(1L, gen1)
        assertTrue(cache.put(0, gen1, "bmp0"))
        assertTrue(cache.put(1, gen1, "bmp1"))
        assertTrue(cache.put(2, gen1, "bmp2"))
        assertEquals("bmp1", cache.getCached(1))

        // LRU eviction keeps maxEntries = 3 (touching 1 above makes 0 eldest).
        assertTrue(cache.put(3, gen1, "bmp3"))
        assertEquals(null, cache.getCached(0))
        assertEquals("bmp1", cache.getCached(1))
        assertEquals("bmp3", cache.getCached(3))

        // Same config/size/pages reference keeps cache intact without bumping generation.
        assertEquals(gen1, cache.configure(1080, 2400, "sig1", pagesA))
        assertEquals("bmp3", cache.getCached(3))

        // Changing signature invalidates cache and rejects stale generation writes.
        val gen2 = cache.configure(1080, 2400, "sig2", pagesA)
        assertEquals(2L, gen2)
        assertEquals(null, cache.getCached(1))
        assertFalse(cache.put(1, gen1, "stale_bmp"))
        assertEquals(null, cache.getCached(1))
        assertTrue(cache.put(1, gen2, "fresh_bmp"))
        assertEquals("fresh_bmp", cache.getCached(1))

        // Changing pages instance invalidates even if contents are equal.
        val gen3 = cache.configure(1080, 2400, "sig2", pagesB)
        assertEquals(3L, gen3)
        assertEquals(null, cache.getCached(1))
    }

    @Test
    fun pageSoundSynthesizer_producesAudibleNormalizedPcmForAllProceduralStyles() {
        val synth = PageSoundSynthesizer()
        try {
            val proceduralStyles =
                listOf(
                    PageTurnStyle.PHYSICAL_CURL,
                    PageTurnStyle.RIDGE_PUSH,
                    PageTurnStyle.BURN_THROUGH,
                    PageTurnStyle.FLUID_INK_WASH,
                )
            for (style in proceduralStyles) {
                val pcm = synth.synthesizePcm(style, seed = 20261228L)
                assertTrue("Expected non-empty PCM for $style", pcm.size >= PageSoundSynthesizer.SAMPLE_RATE / 5)
                var maxAbs = 0
                var sumSq = 0.0
                for (sample in pcm) {
                    val v = abs(sample.toInt())
                    if (v > maxAbs) maxAbs = v
                    val norm = sample.toDouble() / Short.MAX_VALUE
                    sumSq += norm * norm
                }
                val peakNorm = maxAbs.toDouble() / Short.MAX_VALUE
                val rmsNorm = kotlin.math.sqrt(sumSq / pcm.size)
                assertTrue("Expected audible peak (>= 0.50) for $style, got $peakNorm", peakNorm >= 0.50)
                assertTrue("Expected audible RMS (>= 0.12) for $style, got $rmsNorm", rmsNorm >= 0.12)
            }
            assertEquals(0, synth.synthesizePcm(PageTurnStyle.SLIDE, seed = 1L).size)
            assertEquals(0, synth.synthesizePcm(PageTurnStyle.NONE, seed = 1L).size)
        } finally {
            synth.release()
        }
    }

    @Test
    fun pageTurnController_syncExternalState_rebasesAndCancelsActiveTurnOnWindowShift() {
        val commits = mutableListOf<Int>()
        val controller =
            PageTurnController(
                initialPage = 29,
                totalPages = 40,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
                onPageCommitted = { commits += it },
            )
        controller.updateViewport(1080f, 2400f)
        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
        assertTrue(controller.isActive)

        // Window shift rebases current page from 29 -> 17 while new pageCount (42) is still > 29.
        controller.syncExternalState(page = 17, total = 42, forceRebase = true)
        assertEquals(17, controller.currentPage)
        assertFalse(controller.isActive)

        // Stepping frames after rebase must not commit the stale pre-shift page (30).
        repeat(30) { controller.stepFrame(1f / 60f) }
        assertTrue(commits.isEmpty())
    }

    @Test
    fun pageTurnController_syncExternalState_cancelsActiveTurnOnNonAdjacentJump() {
        val commits = mutableListOf<Int>()
        val controller =
            PageTurnController(
                initialPage = 29,
                totalPages = 40,
                initialStyle = PageTurnStyle.PHYSICAL_CURL,
                onPageCommitted = { commits += it },
            )
        controller.updateViewport(1080f, 2400f)
        assertTrue(controller.startProgrammaticTurn(PageTurnDirection.NEXT))
        assertTrue(controller.isActive)

        controller.syncExternalState(page = 17, total = 42, forceRebase = false)
        assertEquals(17, controller.currentPage)
        assertFalse(controller.isActive)
        repeat(30) { controller.stepFrame(1f / 60f) }
        assertTrue(commits.isEmpty())
    }

    @Test
    fun palmPushLocalizedRowWeightPeaksAtContactYAndPreservesArcLength() {
        val topContact = 0.20f
        val weightAtTap = computePalmPushRowWeight(v = topContact, contactV = topContact)
        val weightFarAway = computePalmPushRowWeight(v = 0.95f, contactV = topContact)
        assertEquals(1.0f, weightAtTap, 1e-4f)
        assertTrue(weightFarAway < weightAtTap)
        assertTrue(weightFarAway >= PalmPushRenderer.ROW_MIN_WEIGHT - 1e-4f)

        val width = 1080f
        val contactU = 0.65f
        val xOut = FloatArray(PalmPushRenderer.TOTAL_COLS + 1)
        val zOut = FloatArray(PalmPushRenderer.TOTAL_COLS + 1)
        computePalmPushRowProfile(
            width = width,
            contactU = contactU,
            rowAlpha = 1.6f,
            buckleCols = PalmPushRenderer.BUCKLE_COLS,
            tailCols = PalmPushRenderer.TAIL_COLS,
            xOut = xOut,
            zOut = zOut,
        )
        assertTrue(zOut[PalmPushRenderer.BUCKLE_COLS / 2] > 20f)
        assertEquals(0f, zOut[PalmPushRenderer.BUCKLE_COLS], 1e-2f)
        assertEquals(0f, zOut[PalmPushRenderer.TOTAL_COLS], 1e-4f)
        val tailLen = xOut[PalmPushRenderer.TOTAL_COLS] - xOut[PalmPushRenderer.BUCKLE_COLS]
        assertEquals(width * (1f - contactU), tailLen, 0.5f)
    }

    @Test
    fun palmPushControllerUsesPushSideModeAndFiresTipDetent() {
        assertEquals(PageTurnInteractionMode.PUSH_SIDE, PageTurnStyle.PALM_PUSH.interactionMode)
        var detentCount = 0
        val controller =
            PageTurnController(
                initialPage = 0,
                totalPages = 5,
                initialStyle = PageTurnStyle.PALM_PUSH,
                onHapticTick = { detentCount++ },
            )
        controller.updateViewport(1000f, 1800f)
        assertTrue(controller.onDragStart(Offset(850f, 360f), initialDx = -20f))
        controller.onDragMove(Offset(120f, 360f))
        assertTrue(controller.progress >= PageTurnController.RIDGE_TIP_DETENT_PROGRESS)
        assertEquals(1, detentCount)
    }

    @Test
    fun palmPushFlatQuadNormalFacesViewerAndShadingRampsSmoothlyFromZero() {
        val (nx, ny, nz) = computePalmPushQuadNormal(ux = 30f, uy = 0f, uz = 0f, vx = 0f, vy = 100f, vz = 0f)
        assertEquals(0f, nx, 1e-5f)
        assertEquals(0f, ny, 1e-5f)
        assertEquals(1f, nz, 1e-5f)

        // Rising left-to-right arch (uz > 0) tilts normal leftward (nx < 0) while still facing viewer (nz > 0).
        val (archNx, _, archNz) = computePalmPushQuadNormal(ux = 20f, uy = 0f, uz = 12f, vx = 0f, vy = 100f, vz = 0f)
        assertTrue("Expected leftward normal tilt on rising arch, got $archNx", archNx < -0.3f)
        assertTrue("Expected viewer-facing Z component, got $archNz", archNz > 0.5f)

        assertEquals(0f, computePalmPushShadingGain(0f), 1e-6f)
        assertTrue(computePalmPushShadingGain(0.05f) in 0.1f..0.6f)
        assertEquals(1f, computePalmPushShadingGain(PalmPushRenderer.SHADING_RAMP_END), 1e-6f)
        assertEquals(1f, computePalmPushShadingGain(0.8f), 1e-6f)
    }

    @Test
    fun palmPushSeparationLineJoinsFlatTailWithSoftZeroSlopeTangent() {
        val width = 1080f
        val contactU = 0.68f
        val xOut = FloatArray(PalmPushRenderer.TOTAL_COLS + 1)
        val zOut = FloatArray(PalmPushRenderer.TOTAL_COLS + 1)
        computePalmPushRowProfile(
            width = width,
            contactU = contactU,
            rowAlpha = PalmPushRenderer.MAX_ALPHA,
            buckleCols = PalmPushRenderer.BUCKLE_COLS,
            tailCols = PalmPushRenderer.TAIL_COLS,
            xOut = xOut,
            zOut = zOut,
        )
        val bc = PalmPushRenderer.BUCKLE_COLS
        val dxLast = xOut[bc] - xOut[bc - 1]
        val dzLast = zOut[bc] - zOut[bc - 1]
        // Soft C2 transition: final buckle segment enters the flat desk nearly horizontally (< 3 deg).
        assertTrue("Expected positive dx entering flat tail, got $dxLast", dxLast > 0f)
        assertTrue(
            "Expected soft tangent (|dz/dx| < 0.05) at separation line, got ${abs(dzLast / dxLast)}",
            abs(dzLast / dxLast) < 0.05f,
        )
        // Exact arc-length conservation across the buckled arch.
        var buckleArc = 0f
        for (i in 0 until bc) {
            buckleArc += hypot(xOut[i + 1] - xOut[i], zOut[i + 1] - zOut[i])
        }
        assertEquals(width * contactU, buckleArc, 1e-2f)
    }

    @Test
    fun palmPushPreviousDirectionUsesWiderRidgeAndGentlerBuckle() {
        val nextLeftTouch = palmPushContactUForDirection(rawX = 0.12f, direction = PageTurnDirection.NEXT)
        val prevLeftTouch = palmPushContactUForDirection(rawX = 0.12f, direction = PageTurnDirection.PREVIOUS)
        assertTrue("Forward left touch should stay on left, got $nextLeftTouch", nextLeftTouch < 0.25f)
        assertTrue(
            "Previous turn should anchor ridge widely instead of pinching left edge, got $prevLeftTouch",
            prevLeftTouch in 0.64f..0.82f,
        )
        assertTrue(
            "Previous turn peak buckle should be gentler than forward push",
            palmPushMaxAlpha(PageTurnDirection.PREVIOUS) < palmPushMaxAlpha(PageTurnDirection.NEXT) * 0.6f,
        )
    }
}
