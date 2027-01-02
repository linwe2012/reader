package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderGesturesTest {
    @Test
    fun balancedPresetMatchesClassicThreeColumnZones() {
        val config = ReaderGestureConfig.forPreset(TapZonePreset.BALANCED)
        assertEquals(ReaderAction.PREVIOUS_PAGE, GestureResolver.resolveTapAction(0.15f, 0.50f, config))
        assertEquals(ReaderAction.TOGGLE_MENU, GestureResolver.resolveTapAction(0.50f, 0.50f, config))
        assertEquals(ReaderAction.NEXT_PAGE, GestureResolver.resolveTapAction(0.85f, 0.50f, config))
        assertEquals(ReaderAction.PREVIOUS_PAGE, GestureResolver.resolveTapAction(0.15f, 0.10f, config))
        assertEquals(ReaderAction.NEXT_PAGE, GestureResolver.resolveTapAction(0.85f, 0.90f, config))
        assertTrue(GestureResolver.hasMenuEscapeAction(config))
    }

    @Test
    fun rtlMirroringFlipsHorizontalZonesWhenEnabled() {
        val config = ReaderGestureConfig.forPreset(TapZonePreset.RIGHT_HAND)
        assertEquals(TapGridCell.TOP_LEFT, GestureResolver.resolveCell(0.10f, 0.10f, config, rtl = false))
        assertEquals(TapGridCell.TOP_RIGHT, GestureResolver.resolveCell(0.10f, 0.10f, config, rtl = true))

        val noMirror = config.copy(mirrorInRtl = false)
        assertEquals(TapGridCell.TOP_LEFT, GestureResolver.resolveCell(0.10f, 0.10f, noMirror, rtl = true))
    }

    @Test
    fun splitBoundariesAreClampedAndPreserveMinimumSpan() {
        val clamped =
            ReaderGestureConfig(
                leftSplit = 0.95f,
                rightSplit = 0.10f,
                topSplit = 0.01f,
                bottomSplit = 0.02f,
                edgeStripWidthDp = 99,
                topEdgeGuardDp = 99,
            ).sanitized()
        assertTrue(clamped.rightSplit - clamped.leftSplit >= ReaderGestureConfig.MIN_ZONE_SPAN - 0.001f)
        assertTrue(clamped.bottomSplit - clamped.topSplit >= ReaderGestureConfig.MIN_ZONE_SPAN - 0.001f)
        assertEquals(ReaderGestureConfig.MAX_EDGE_STRIP_DP, clamped.edgeStripWidthDp)
        assertEquals(ReaderGestureConfig.MAX_TOP_GUARD_DP, clamped.topEdgeGuardDp)

        val negativeGuard = ReaderGestureConfig(topEdgeGuardDp = -4).sanitized()
        assertEquals(ReaderGestureConfig.MIN_TOP_GUARD_DP, negativeGuard.topEdgeGuardDp)

        assertEquals(80, ReaderGestureConfig.MAX_TOP_GUARD_DP)
        assertTrue(ReaderGestureConfig().hasDefaultEdgeDrags())
        val customEdge =
            ReaderGestureConfig(
                leftEdgeDrag = EdgeDragAction.NONE,
                rightEdgeDrag = EdgeDragAction.EXTRA_DIM,
                edgeStripWidthDp = 32,
                topEdgeGuardDp = 80,
            )
        assertTrue(!customEdge.hasDefaultEdgeDrags())
        assertTrue(customEdge.withResetEdgeDrags().hasDefaultEdgeDrags())

        val (l, m, r) = GestureResolver.columnPercentages(ReaderGestureConfig())
        assertEquals(100, l + m + r)
    }

    @Test
    fun menuFocusPresetOnlyTurnsPagesOnMiddleEdges() {
        val config = ReaderGestureConfig.forPreset(TapZonePreset.MENU_FOCUS)
        assertEquals(TapZonePreset.MENU_FOCUS, config.preset)
        assertEquals(ReaderAction.PREVIOUS_PAGE, config.tapGrid[TapGridCell.MIDDLE_LEFT])
        assertEquals(ReaderAction.NEXT_PAGE, config.tapGrid[TapGridCell.MIDDLE_RIGHT])
        for (cell in TapGridCell.entries) {
            if (cell != TapGridCell.MIDDLE_LEFT && cell != TapGridCell.MIDDLE_RIGHT) {
                assertEquals(ReaderAction.TOGGLE_MENU, config.tapGrid[cell])
            }
        }
    }

    @Test
    fun codecRoundTripsAllFieldsAndHandlesCorruptInput() {
        val custom =
            ReaderGestureConfig
                .forPreset(TapZonePreset.GRID_3X3)
                .withCellAction(TapGridCell.BOTTOM_CENTER, ReaderAction.TOGGLE_FOCUS_MODE)
                .withSplits(left = 0.25f, right = 0.75f, top = 0.20f, bottom = 0.80f)
                .copy(
                    doubleTapCenter = ReaderAction.TOGGLE_BOOKMARK,
                    twoFingerTap = ReaderAction.OPEN_SEARCH,
                    twoFingerDoubleTap = ReaderAction.TOGGLE_FULLSCREEN,
                    leftEdgeDrag = EdgeDragAction.EXTRA_DIM,
                    rightEdgeDrag = EdgeDragAction.FONT_SIZE,
                    edgeStripWidthDp = 32,
                    topEdgeGuardDp = 12,
                    volumeKeyAction = VolumeKeyAction.CHAPTER_JUMP,
                    invertVolumeKeys = true,
                    mirrorInRtl = false,
                    imageOpenGestures = setOf(ImageOpenGesture.SINGLE_TAP, ImageOpenGesture.DOUBLE_TAP),
                )

        val encoded = ReaderGestureCodec.encode(custom)
        val decoded = ReaderGestureCodec.decode(encoded)
        assertEquals(custom, decoded)
        assertEquals(ReaderGestureConfig(), ReaderGestureCodec.decode("bad-payload"))

        val emptyImageGestures = custom.copy(imageOpenGestures = emptySet())
        assertEquals(
            emptySet<ImageOpenGesture>(),
            ReaderGestureCodec.decode(ReaderGestureCodec.encode(emptyImageGestures)).imageOpenGestures,
        )

        val legacy16FieldEncoded = encoded.split(";").take(16).joinToString(";")
        val decodedLegacy16 = ReaderGestureCodec.decode(legacy16FieldEncoded)
        assertEquals(ReaderGestureConfig.DEFAULT_TOP_GUARD_DP, decodedLegacy16.topEdgeGuardDp)
        assertEquals(ReaderGestureConfig.DEFAULT_IMAGE_OPEN_GESTURES, decodedLegacy16.imageOpenGestures)

        val legacy17FieldEncoded = encoded.split(";").take(17).joinToString(";")
        assertEquals(
            ReaderGestureConfig.DEFAULT_IMAGE_OPEN_GESTURES,
            ReaderGestureCodec.decode(legacy17FieldEncoded).imageOpenGestures,
        )
    }

    @Test
    fun detectsMissingMenuEscapeAction() {
        val locked =
            ReaderGestureConfig(
                tapGrid = TapGridCell.entries.associateWith { ReaderAction.NEXT_PAGE },
            )
        assertFalse(GestureResolver.hasMenuEscapeAction(locked))
    }

    @Test
    fun allMenuPresetMapsEveryCellToToggleMenu() {
        val config = ReaderGestureConfig.forPreset(TapZonePreset.ALL_MENU)
        assertEquals(TapZonePreset.ALL_MENU, config.preset)
        for (cell in TapGridCell.entries) {
            assertEquals(ReaderAction.TOGGLE_MENU, config.tapGrid[cell])
        }
        assertTrue(GestureResolver.hasMenuEscapeAction(config))
    }

    @Test
    fun continuousVerticalScrollDefaultsToAllMenu() {
        val settings = ReaderSettings()
        val vertical = settings.effectiveGestureConfig(ReadingMode.CONTINUOUS_VERTICAL)
        assertEquals(TapZonePreset.ALL_MENU, vertical.preset)
        assertEquals(ReaderAction.TOGGLE_MENU, GestureResolver.resolveTapAction(0.10f, 0.50f, vertical))
        assertEquals(ReaderAction.TOGGLE_MENU, GestureResolver.resolveTapAction(0.90f, 0.50f, vertical))
    }
}
