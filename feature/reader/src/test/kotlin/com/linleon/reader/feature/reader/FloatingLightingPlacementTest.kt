package com.linleon.reader.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingLightingPlacementTest {
    private val viewportW = 1080f
    private val viewportH = 2400f
    private val handleW = 102f
    private val handleH = 162f
    private val topBarH = 220f
    private val navBarH = 120f
    private val edgeMargin = 36f
    private val drawerClearance = 36f

    @Test
    fun restingCenterLeftPositionMatchesDefaultDocking() {
        val layout =
            FloatingLightingPlacement.resolveHandleLayout(
                xFraction = 0f,
                yFraction = 0.5f,
                viewportWidthPx = viewportW,
                viewportHeightPx = viewportH,
                handleWidthPx = handleW,
                handleHeightPx = handleH,
                topObstructionPx = topBarH,
                bottomObstructionPx = 280f,
                navBarBottomPx = navBarH,
                edgeMarginPx = edgeMargin,
                drawerClearancePx = drawerClearance,
            )

        assertEquals(0f, layout.leftPx, 0.01f)
        assertEquals(FloatingLightingDockSide.LEFT, layout.dockSide)
        assertEquals(layout.originalTopPx, layout.topPx, 0.01f)
        assertFalse(layout.avoidingDrawer)
        assertFalse(layout.snappedBackToOriginal)
    }

    @Test
    fun risingDrawerPushesButtonUpWhenRoomRemains() {
        // Button resting near bottom (yFraction = 0.85f), drawer rises to half screen (1200px).
        val layout =
            FloatingLightingPlacement.resolveHandleLayout(
                xFraction = 1f,
                yFraction = 0.85f,
                viewportWidthPx = viewportW,
                viewportHeightPx = viewportH,
                handleWidthPx = handleW,
                handleHeightPx = handleH,
                topObstructionPx = topBarH,
                bottomObstructionPx = 1200f,
                navBarBottomPx = navBarH,
                edgeMarginPx = edgeMargin,
                drawerClearancePx = drawerClearance,
            )

        val expectedAvoidTop = viewportH - 1200f - drawerClearance - handleH
        assertEquals(viewportW - handleW, layout.leftPx, 0.01f)
        assertEquals(FloatingLightingDockSide.RIGHT, layout.dockSide)
        assertEquals(expectedAvoidTop, layout.topPx, 0.01f)
        assertTrue(layout.topPx < layout.originalTopPx)
        assertTrue(layout.avoidingDrawer)
        assertFalse(layout.snappedBackToOriginal)
    }

    @Test
    fun fullDrawerReachingTopSnapsButtonBackToOriginalPosition() {
        // Drawer reaches near the top (2050px tall on a 2400px screen -> only 350px left,
        // while topBar + margin + handle + clearance needs 220 + 36 + 162 + 36 = 454px).
        val layout =
            FloatingLightingPlacement.resolveHandleLayout(
                xFraction = 0f,
                yFraction = 0.75f,
                viewportWidthPx = viewportW,
                viewportHeightPx = viewportH,
                handleWidthPx = handleW,
                handleHeightPx = handleH,
                topObstructionPx = topBarH,
                bottomObstructionPx = 2050f,
                navBarBottomPx = navBarH,
                edgeMarginPx = edgeMargin,
                drawerClearancePx = drawerClearance,
            )

        assertEquals(layout.originalTopPx, layout.topPx, 0.01f)
        assertFalse(layout.avoidingDrawer)
        assertTrue(layout.snappedBackToOriginal)
    }

    @Test
    fun droppedPositionSnapsMagneticallyToLeftOrRightEdgeAndKeepsFreeMiddle() {
        val minTop = topBarH + edgeMargin
        val maxTop = viewportH - navBarH - edgeMargin - handleH

        val (leftX, leftY) =
            FloatingLightingPlacement.resolveDroppedFractions(
                dragLeftPx = 40f,
                dragTopPx = minTop + (maxTop - minTop) * 0.3f,
                viewportWidthPx = viewportW,
                handleWidthPx = handleW,
                minTopPx = minTop,
                baseMaxTopPx = maxTop,
            )
        assertEquals(0f, leftX, 0.001f)
        assertEquals(0.3f, leftY, 0.001f)

        val (rightX, _) =
            FloatingLightingPlacement.resolveDroppedFractions(
                dragLeftPx = viewportW - handleW - 50f,
                dragTopPx = minTop,
                viewportWidthPx = viewportW,
                handleWidthPx = handleW,
                minTopPx = minTop,
                baseMaxTopPx = maxTop,
            )
        assertEquals(1f, rightX, 0.001f)

        val (midX, midY) =
            FloatingLightingPlacement.resolveDroppedFractions(
                dragLeftPx = (viewportW - handleW) * 0.5f,
                dragTopPx = minTop + (maxTop - minTop) * 0.6f,
                viewportWidthPx = viewportW,
                handleWidthPx = handleW,
                minTopPx = minTop,
                baseMaxTopPx = maxTop,
            )
        assertEquals(0.5f, midX, 0.001f)
        assertEquals(0.6f, midY, 0.001f)
    }

    @Test
    fun expandedPanelOpensInsideViewportFromBothLeftAndRightSides() {
        val panelW = 600f
        val panelH = 702f

        val fromRight =
            FloatingLightingPlacement.resolveExpandedPanelLayout(
                handleLeftPx = viewportW - handleW,
                handleTopPx = viewportH - 300f,
                handleWidthPx = handleW,
                handleHeightPx = handleH,
                panelWidthPx = panelW,
                panelHeightPx = panelH,
                viewportWidthPx = viewportW,
                viewportHeightPx = viewportH,
                topObstructionPx = topBarH,
                navBarBottomPx = navBarH,
                edgeMarginPx = edgeMargin,
            )
        assertTrue(fromRight.opensToLeft)
        assertTrue(fromRight.leftPx >= edgeMargin)
        assertTrue(fromRight.leftPx + panelW <= viewportW - edgeMargin + 0.01f)
        assertTrue(fromRight.topPx + panelH <= viewportH - navBarH - edgeMargin + 0.01f)

        val fromLeft =
            FloatingLightingPlacement.resolveExpandedPanelLayout(
                handleLeftPx = 0f,
                handleTopPx = topBarH,
                handleWidthPx = handleW,
                handleHeightPx = handleH,
                panelWidthPx = panelW,
                panelHeightPx = panelH,
                viewportWidthPx = viewportW,
                viewportHeightPx = viewportH,
                topObstructionPx = topBarH,
                navBarBottomPx = navBarH,
                edgeMarginPx = edgeMargin,
            )
        assertFalse(fromLeft.opensToLeft)
        assertTrue(fromLeft.leftPx >= edgeMargin)
        assertTrue(fromLeft.topPx >= topBarH + edgeMargin - 0.01f)
    }

    @Test
    fun visibleTtsMiniPlayerAboveDrawerPushesLightingButtonHigher() {
        val drawerHeight = 500f
        val miniLift = 380f
        val miniHeight = 360f
        val combinedObstruction =
            FloatingLightingPlacement.resolveBottomObstructionPx(
                drawerHeightPx = drawerHeight,
                miniPlayerVisible = true,
                miniPlayerHeightPx = miniHeight,
                miniPlayerLiftPx = miniLift,
            )
        assertEquals(740f, combinedObstruction, 0.01f)

        val layout =
            FloatingLightingPlacement.resolveHandleLayout(
                xFraction = 0f,
                yFraction = 0.85f,
                viewportWidthPx = viewportW,
                viewportHeightPx = viewportH,
                handleWidthPx = handleW,
                handleHeightPx = handleH,
                topObstructionPx = topBarH,
                bottomObstructionPx = combinedObstruction,
                navBarBottomPx = navBarH,
                edgeMarginPx = edgeMargin,
                drawerClearancePx = drawerClearance,
            )

        val expectedAvoidTop = viewportH - combinedObstruction - drawerClearance - handleH
        assertEquals(expectedAvoidTop, layout.topPx, 0.01f)
        assertTrue(layout.avoidingDrawer)
        assertFalse(layout.snappedBackToOriginal)
    }

    @Test
    fun hiddenTtsMiniPlayerFallsBackToDrawerHeightOnly() {
        val combinedObstruction =
            FloatingLightingPlacement.resolveBottomObstructionPx(
                drawerHeightPx = 500f,
                miniPlayerVisible = false,
                miniPlayerHeightPx = 360f,
                miniPlayerLiftPx = 380f,
            )
        assertEquals(500f, combinedObstruction, 0.01f)
    }

    @Test
    fun liftedTtsMiniPlayerLeavingNoClearanceSnapsBackToOriginal() {
        // Drawer + lifted TTS mini-player reaches 2050px tall, leaving no room below topBarH.
        val combinedObstruction =
            FloatingLightingPlacement.resolveBottomObstructionPx(
                drawerHeightPx = 1750f,
                miniPlayerVisible = true,
                miniPlayerHeightPx = 420f,
                miniPlayerLiftPx = 1630f,
            )
        assertEquals(2050f, combinedObstruction, 0.01f)

        val layout =
            FloatingLightingPlacement.resolveHandleLayout(
                xFraction = 1f,
                yFraction = 0.70f,
                viewportWidthPx = viewportW,
                viewportHeightPx = viewportH,
                handleWidthPx = handleW,
                handleHeightPx = handleH,
                topObstructionPx = topBarH,
                bottomObstructionPx = combinedObstruction,
                navBarBottomPx = navBarH,
                edgeMarginPx = edgeMargin,
                drawerClearancePx = drawerClearance,
            )

        assertEquals(layout.originalTopPx, layout.topPx, 0.01f)
        assertFalse(layout.avoidingDrawer)
        assertTrue(layout.snappedBackToOriginal)
    }
}
