package com.linleon.reader

import androidx.compose.ui.geometry.Rect
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookAnimationSpeed
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookOpenRenderQuality
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.CoverLightConfig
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
    fun openImmediatelyMountsBookDirectlyInOpenPhaseAndClosesCleanly() {
        val controller = BookStageController()
        val scope = CoroutineScope(SupervisorJob() + PausedDispatcher())

        controller.openImmediately(
            book = sampleBook,
            speed = BookAnimationSpeed.STANDARD,
            scope = scope,
        )

        assertEquals(BookStagePhase.OPEN, controller.phase)
        assertEquals(sampleBook, controller.activeBook)
        assertNull(controller.activeOrigin)
        assertTrue(controller.isBookMounted)
        assertFalse(controller.isTransitioning)
        assertTrue(controller.useFallbackAnimation)
        assertEquals(1f, controller.rawProgress.value, 0.0001f)

        controller.close(
            latestOrigin = sampleOrigin,
            speed = BookAnimationSpeed.STANDARD,
            reduceMotion = false,
            scope = scope,
        )

        assertEquals(BookStagePhase.CLOSING, controller.phase)
        assertEquals(sampleOrigin, controller.activeOrigin)
        assertFalse(controller.useFallbackAnimation)
        assertTrue(controller.useSpineClosePath)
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

    @Test
    fun computeCoverRenderSizePreservesAspectAndUpscalesOffscreenLayer() {
        // Typical BookDetail / Grid cover (420 x 618, aspect ~0.68) on a tall 1440 x 3200 phone.
        val render = computeCoverRenderSize(coverLayoutW = 420f, coverLayoutH = 618f, stageHeightPx = 3200f)
        assertEquals(1920f, render.heightPx, 0.01f)
        assertEquals(420f / 618f, render.widthPx / render.heightPx, 0.0001f)

        // Shorter viewport should match viewport height without exceeding it.
        val shortStage = computeCoverRenderSize(coverLayoutW = 200f, coverLayoutH = 294f, stageHeightPx = 1280f)
        assertEquals(1280f, shortStage.heightPx, 0.01f)
        assertEquals(200f / 294f, shortStage.widthPx / shortStage.heightPx, 0.0001f)
    }

    @Test
    fun computeCoverScaleKeepsUniformAspectThroughoutEnlargement() {
        val coverLayoutW = 420f
        val coverLayoutH = 618f
        val render = computeCoverRenderSize(coverLayoutW, coverLayoutH, stageHeightPx = 3200f)

        // At launch (u = 0): rendered dimensions match startRect exactly with sx == sy.
        val (sx0, sy0) = computeCoverScale(coverLayoutW, coverLayoutH, render.widthPx, render.heightPx, isSheet = false)
        assertEquals(sx0, sy0, 0.0001f)
        assertEquals(coverLayoutW, render.widthPx * sx0, 0.1f)
        assertEquals(coverLayoutH, render.heightPx * sy0, 0.1f)

        // Mid-open (u = 0.5 on 1440x3200): currW = 930, currH = 1909 -> sx must still equal sy (no vertical stretch).
        val (sxMid, syMid) = computeCoverScale(930f, 1909f, render.widthPx, render.heightPx, isSheet = false)
        assertEquals(sxMid, syMid, 0.0001f)
        assertEquals(1909f, render.heightPx * syMid, 0.1f)
        assertTrue("Offscreen FBO should not upscale mid-open", syMid <= 1.0f)

        // PDF sheets stay uniform using min(rawSx, rawSy).
        val (pdfSx, pdfSy) = computeCoverScale(930f, 1909f, render.widthPx, render.heightPx, isSheet = true)
        assertEquals(pdfSx, pdfSy, 0.0001f)
        assertEquals(930f, render.widthPx * pdfSx, 0.1f)
    }

    @Test
    fun computeBookOpenEffectiveLightMatchesBaseAtRest() {
        val base = CoverLightConfig(x = -0.3f, y = 0.2f, z = 2.8f, intensity = 0.25f, warmth = 0.4f)
        val atRest = computeBookOpenEffectiveLight(base, openLift = 0f)
        assertEquals(base.sanitized(), atRest)
    }

    @Test
    fun computeBookOpenEffectiveLightBringsHighZLowIntensityCloserWhenOpening() {
        val base = CoverLightConfig(x = -0.3f, y = 0.2f, z = 2.8f, intensity = 0.25f, warmth = 0.4f)
        val opened = computeBookOpenEffectiveLight(base, openLift = 1f)
        assertTrue("Expected effective Z to move closer when opening, got ${opened.z}", opened.z <= 0.95f)
        assertTrue("Expected effective Z within MIN_Z, got ${opened.z}", opened.z >= CoverLightConfig.MIN_Z)
        assertTrue("Expected dim resting intensity to lift when opening, got ${opened.intensity}", opened.intensity > base.intensity)
        assertEquals(base.x, opened.x, 0.0001f)
        assertEquals(base.y, opened.y, 0.0001f)
        assertEquals(base.warmth, opened.warmth, 0.0001f)
    }

    @Test
    fun computeBookOpenEffectiveLightPreservesZeroIntensity() {
        val off = CoverLightConfig(x = 0.1f, y = -0.1f, z = 2.6f, intensity = 0f, warmth = 0.35f)
        val opened = computeBookOpenEffectiveLight(off, openLift = 1f)
        assertEquals(0f, opened.intensity, 0.0001f)
    }

    @Test
    fun computeBookOpenEffectiveLightInterpolatesSmoothlyMidOpen() {
        val base = CoverLightConfig(x = 0.2f, y = -0.2f, z = 2.5f, intensity = 0.3f, warmth = 0.5f)
        val mid = computeBookOpenEffectiveLight(base, openLift = 0.5f)
        val full = computeBookOpenEffectiveLight(base, openLift = 1f)
        assertTrue(mid.z < base.z && mid.z > full.z)
        assertTrue(mid.intensity > base.intensity && mid.intensity < full.intensity)
        assertTrue(mid.z in CoverLightConfig.MIN_Z..CoverLightConfig.MAX_Z)
        assertTrue(mid.intensity in CoverLightConfig.MIN_INTENSITY..CoverLightConfig.MAX_INTENSITY)
    }

    @Test
    fun bookOpenRenderQualityAutoSkipsHighResBelow780Ms() {
        assertFalse(BookOpenRenderQuality.AUTO.useHighResCover(304))
        assertFalse(BookOpenRenderQuality.AUTO.useHighResCover(760))
        assertFalse(BookOpenRenderQuality.AUTO.useHighResCover(779))
        assertTrue(BookOpenRenderQuality.AUTO.useHighResCover(780))
        assertTrue(BookOpenRenderQuality.AUTO.useHighResCover(1900))

        assertFalse(BookOpenRenderQuality.STANDARD.useHighResCover(1900))
        assertTrue(BookOpenRenderQuality.HIGH.useHighResCover(304))
    }

    @Test
    fun bookStageCameraDistanceUsesNarrowFov() {
        assertTrue(BOOK_STAGE_CAMERA_DISTANCE_MULT >= 60f)
        assertTrue(SPINE_STAGE_CAMERA_DISTANCE_MULT >= 60f)
    }

    @Test
    fun computeInsetPageBoundsInsetsMidOpenAndLandsFullScreenAtRest() {
        val mid = computeInsetPageBounds(leftPx = 100f, topPx = 200f, currW = 600f, currH = 900f, openProgress = 0.35f, isSheet = false)
        assertEquals(100f, mid.leftPx, 0.01f)
        assertEquals(mid.rightInsetPx, mid.vertInsetPx, 0.01f)
        assertTrue("Expected top inset while opening", mid.topPx > 200f)
        assertTrue("Expected page width smaller than cover while opening", mid.widthPx < 600f)
        assertTrue("Expected page height smaller than cover while opening", mid.heightPx < 900f)
        assertEquals(1f, mid.insetWeight, 0.001f)

        val easeOut = computeInsetPageBounds(leftPx = 20f, topPx = 40f, currW = 900f, currH = 1600f, openProgress = 0.85f, isSheet = false)
        assertTrue("Expected inset weight to ease toward zero near open", easeOut.insetWeight in 0.01f..0.99f)

        val open = computeInsetPageBounds(leftPx = 0f, topPx = 0f, currW = 1080f, currH = 2400f, openProgress = 1f, isSheet = false)
        assertEquals(0f, open.leftPx, 0.01f)
        assertEquals(0f, open.topPx, 0.01f)
        assertEquals(1080f, open.widthPx, 0.01f)
        assertEquals(2400f, open.heightPx, 0.01f)
        assertEquals(0f, open.insetWeight, 0.001f)

        val pdf = computeInsetPageBounds(leftPx = 100f, topPx = 200f, currW = 600f, currH = 900f, openProgress = 0.35f, isSheet = true)
        assertEquals(600f, pdf.widthPx, 0.01f)
        assertEquals(900f, pdf.heightPx, 0.01f)
        assertEquals(0f, pdf.insetWeight, 0.001f)
    }

    @Test
    fun computeUniformPageTransformPreventsSqueezeAndCompensatesWithPageStack() {
        val mid =
            computeUniformPageTransform(
                outerLeftPx = 100f,
                outerTopPx = 200f,
                currW = 710f,
                currH = 1000f,
                stageWidthPx = 1080f,
                stageHeightPx = 2400f,
                openProgress = 0.2f,
                isSheet = false,
            )
        assertTrue("Expected positive right page-stack gap to compensate aspect ratio", mid.rightGapLocalPx > 100f)
        assertTrue("Expected page width to remain un-squeezed inside book", 1080f * mid.scale < 710f)

        val open =
            computeUniformPageTransform(
                outerLeftPx = 0f,
                outerTopPx = 0f,
                currW = 1080f,
                currH = 2400f,
                stageWidthPx = 1080f,
                stageHeightPx = 2400f,
                openProgress = 1f,
                isSheet = false,
            )
        assertEquals(1f, open.scale, 0.0001f)
        assertEquals(0f, open.rightGapLocalPx, 0.01f)
        assertEquals(0f, open.vertGapLocalPx, 0.01f)
    }

    @Test
    fun computeStackEdgeShadingDarkensBottomEdgeUnderTopDownLight() {
        val defaultShading = computeStackEdgeShading(CoverLightConfig.DEFAULT)
        assertTrue(
            "Expected bottom edge (${defaultShading.bottomDiffuse}) darker than right edge (${defaultShading.rightDiffuse})",
            defaultShading.bottomDiffuse < defaultShading.rightDiffuse,
        )
        assertTrue(
            "Expected bottom edge (${defaultShading.bottomDiffuse}) darker than top edge (${defaultShading.topDiffuse})",
            defaultShading.bottomDiffuse < defaultShading.topDiffuse,
        )
        assertEquals(CoverLightConfig.DEFAULT.warmth, defaultShading.warmTint, 0.001f)

        val rightLit = computeStackEdgeShading(CoverLightConfig(x = 0.7f, y = -0.2f, z = 1.0f, intensity = 1.0f, warmth = 0.5f))
        assertTrue("Right-side lamp should brighten fore-edge", rightLit.rightDiffuse > defaultShading.rightDiffuse)
        assertTrue(rightLit.rightDiffuse in 0.12f..1f)
        assertTrue(rightLit.bottomDiffuse in 0.12f..1f)
        assertTrue(rightLit.topDiffuse in 0.12f..1f)
    }

    @Test
    fun resolveBookOpenEffectsHonorsSurfaceAndSpeedThreshold() {
        val defaults =
            com.linleon.reader.model
                .ReaderSettings()
        val fastLib = defaults.resolveBookOpenEffects(fromDetailPage = false, effectiveDurationMs = 380)
        assertTrue(fastLib.liveCoverPbr)
        assertEquals(false, fastLib.coverPom)
        assertEquals(false, fastLib.pageLightingOverlay)
        assertEquals(1080f, fastLib.maxCoverRenderHeightPx, 0.01f)

        val slowLib = defaults.resolveBookOpenEffects(fromDetailPage = false, effectiveDurationMs = 900)
        assertTrue(slowLib.liveCoverPbr)
        assertTrue(slowLib.coverPom)
        assertTrue(slowLib.pageLightingOverlay)
        assertEquals(1920f, slowLib.maxCoverRenderHeightPx, 0.01f)

        val detailFast = defaults.resolveBookOpenEffects(fromDetailPage = true, effectiveDurationMs = 300)
        assertTrue(detailFast.liveCoverPbr)
        assertTrue(detailFast.coverPom)
        assertTrue(detailFast.pageLightingOverlay)
        assertEquals(1920f, detailFast.maxCoverRenderHeightPx, 0.01f)

        val offLib =
            defaults
                .copy(
                    pbrLibraryOpenMode =
                        com.linleon.reader.model.BookOpenShaderMode.OFF,
                ).resolveBookOpenEffects(fromDetailPage = false, effectiveDurationMs = 1200)
        assertEquals(false, offLib.liveCoverPbr)
        assertEquals(false, offLib.coverPom)
        assertEquals(false, offLib.pageLightingOverlay)
    }

    @Test
    fun shouldKeepBookStageVisibleUnderNavOnlyForPushedRoutesOverMountedBook() {
        assertTrue(
            shouldKeepBookStageVisibleUnderNav(
                isBookMounted = true,
                isStageOnTop = false,
                currentRoute = "gesture_studio",
                stageHostRoute = "library",
            ),
        )
        assertEquals(
            false,
            shouldKeepBookStageVisibleUnderNav(
                isBookMounted = true,
                isStageOnTop = true,
                currentRoute = "library",
                stageHostRoute = "library",
            ),
        )
        assertEquals(
            false,
            shouldKeepBookStageVisibleUnderNav(
                isBookMounted = true,
                isStageOnTop = false,
                currentRoute = "library",
                stageHostRoute = "library",
            ),
        )
        assertEquals(
            false,
            shouldKeepBookStageVisibleUnderNav(
                isBookMounted = false,
                isStageOnTop = false,
                currentRoute = "gesture_studio",
                stageHostRoute = "library",
            ),
        )
        assertEquals(
            false,
            shouldKeepBookStageVisibleUnderNav(
                isBookMounted = true,
                isStageOnTop = false,
                currentRoute = "book_detail/{bookId}",
                stageHostRoute = "library",
                pendingCloseToBookDetail = true,
            ),
        )
    }

    @Test
    fun isOpeningReadyForInteractionUnlocksAtNinetyPercentExpand() {
        val controller = BookStageController()
        val scope = CoroutineScope(SupervisorJob() + PausedDispatcher())
        val gridOrigin =
            ResolvedLaunchOrigin(
                bookId = sampleBook.id.value,
                mode = LibraryViewMode.GRID,
                localBounds = Rect(left = 20f, top = 40f, right = 220f, bottom = 340f),
            )

        controller.open(
            book = sampleBook,
            origin = gridOrigin,
            speed = BookAnimationSpeed.STANDARD,
            reduceMotion = false,
            scope = scope,
        )
        assertEquals(BookStagePhase.OPENING, controller.phase)
        assertFalse(controller.isOpeningReadyForInteraction)

        kotlinx.coroutines.runBlocking {
            controller.rawProgress.snapTo(0.89f)
        }
        assertFalse(controller.isOpeningReadyForInteraction)

        kotlinx.coroutines.runBlocking {
            controller.rawProgress.snapTo(OPENING_INTERACTIVE_EXPAND_THRESHOLD)
        }
        assertTrue(controller.isOpeningReadyForInteraction)
    }

    @Test
    fun finishOpeningImmediatelySettlesOpeningStageAndIgnoresClosing() {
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

        controller.finishOpeningImmediately(scope)

        assertEquals(BookStagePhase.OPEN, controller.phase)
        assertTrue(controller.isOpeningReadyForInteraction)
        assertFalse(controller.isTransitioning)

        controller.close(
            latestOrigin = sampleOrigin,
            speed = BookAnimationSpeed.STANDARD,
            reduceMotion = false,
            scope = scope,
        )
        assertEquals(BookStagePhase.CLOSING, controller.phase)
        controller.finishOpeningImmediately(scope)
        assertEquals(BookStagePhase.CLOSING, controller.phase)
    }
}
