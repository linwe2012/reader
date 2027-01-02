package com.linleon.reader.model

/** Grouping used by the Gesture Studio action picker sheet. */
enum class ReaderActionCategory(
    val label: String,
) {
    NAVIGATION("Navigation"),
    CONTROLS("Controls & tools"),
    AUDIO_AND_MODE("Reading & audio"),
    NONE("Disabled"),
}

/** Discrete reader actions assignable to tap zones and multi-touch gestures. */
enum class ReaderAction(
    val label: String,
    val shortLabel: String,
    val category: ReaderActionCategory,
) {
    NONE("None", "None", ReaderActionCategory.NONE),
    PREVIOUS_PAGE("Previous page", "Prev", ReaderActionCategory.NAVIGATION),
    NEXT_PAGE("Next page", "Next", ReaderActionCategory.NAVIGATION),
    PREVIOUS_CHAPTER("Previous chapter", "Prev ch.", ReaderActionCategory.NAVIGATION),
    NEXT_CHAPTER("Next chapter", "Next ch.", ReaderActionCategory.NAVIGATION),
    TOGGLE_MENU("Show / hide menu", "Menu", ReaderActionCategory.CONTROLS),
    OPEN_CHAPTERS("Open contents", "Contents", ReaderActionCategory.CONTROLS),
    OPEN_STYLE("Open appearance", "Style", ReaderActionCategory.CONTROLS),
    OPEN_SEARCH("Lookup / search", "Search", ReaderActionCategory.CONTROLS),
    TOGGLE_BOOKMARK("Toggle bookmark", "Bookmark", ReaderActionCategory.CONTROLS),
    OPEN_VOICE("Open read aloud", "Voice", ReaderActionCategory.AUDIO_AND_MODE),
    TOGGLE_FOCUS_MODE("Toggle focus mode", "Focus", ReaderActionCategory.AUDIO_AND_MODE),
    TOGGLE_FULLSCREEN("Toggle full-screen", "Full screen", ReaderActionCategory.AUDIO_AND_MODE),
}

/** Continuous actions assignable to left/right vertical edge drags. */
enum class EdgeDragAction(
    val label: String,
    val shortLabel: String,
) {
    NONE("Disabled", "Off"),
    BRIGHTNESS("Brightness", "Bright"),
    EXTRA_DIM("Extra dim", "Dim"),
    FONT_SIZE("Font size", "Aa"),
}

/** Hardware volume button bindings while reading. */
enum class VolumeKeyAction(
    val label: String,
) {
    SYSTEM_VOLUME("System volume"),
    PAGE_TURN("Turn pages"),
    CHAPTER_JUMP("Jump chapters"),
    BRIGHTNESS("Adjust brightness"),
}

/** Gestures that can open or enlarge an inline image while reading. */
enum class ImageOpenGesture(
    val label: String,
) {
    SINGLE_TAP("Single tap"),
    DOUBLE_TAP("Double tap"),
    LONG_PRESS("Long press"),
    PINCH_ZOOM("Pinch to zoom"),
}

/** Normalized 3x3 grid cells representing clickable areas of the reading viewport. */
enum class TapGridCell {
    TOP_LEFT,
    TOP_CENTER,
    TOP_RIGHT,
    MIDDLE_LEFT,
    MIDDLE_CENTER,
    MIDDLE_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_CENTER,
    BOTTOM_RIGHT,
}

/** One-tap curated gesture & tap-zone layouts. */
enum class TapZonePreset(
    val label: String,
) {
    BALANCED("Balanced"),
    RIGHT_HAND("Right hand"),
    LEFT_HAND("Left hand"),
    SIMPLE_NEXT("Simple next"),
    MENU_FOCUS("More menu"),
    ALL_MENU("All menu"),
    GRID_3X3("3×3 grid"),
    CUSTOM("Custom"),
}

/** User-customizable tap-zone layout, edge drags, multi-touch gestures, and volume key bindings. */
data class ReaderGestureConfig(
    val preset: TapZonePreset = TapZonePreset.BALANCED,
    val leftSplit: Float = DEFAULT_LEFT_SPLIT,
    val rightSplit: Float = DEFAULT_RIGHT_SPLIT,
    val topSplit: Float = DEFAULT_TOP_SPLIT,
    val bottomSplit: Float = DEFAULT_BOTTOM_SPLIT,
    val tapGrid: Map<TapGridCell, ReaderAction> = defaultBalancedGrid(),
    val doubleTapCenter: ReaderAction = ReaderAction.NONE,
    val twoFingerTap: ReaderAction = ReaderAction.TOGGLE_BOOKMARK,
    val twoFingerDoubleTap: ReaderAction = ReaderAction.NONE,
    val leftEdgeDrag: EdgeDragAction = EdgeDragAction.BRIGHTNESS,
    val rightEdgeDrag: EdgeDragAction = EdgeDragAction.NONE,
    val edgeStripWidthDp: Int = DEFAULT_EDGE_STRIP_DP,
    val topEdgeGuardDp: Int = DEFAULT_TOP_GUARD_DP,
    val volumeKeyAction: VolumeKeyAction = VolumeKeyAction.PAGE_TURN,
    val invertVolumeKeys: Boolean = false,
    val mirrorInRtl: Boolean = true,
    val imageOpenGestures: Set<ImageOpenGesture> = DEFAULT_IMAGE_OPEN_GESTURES,
) {
    /** Returns a copy with split ratios and strip widths clamped to safe non-overlapping ranges. */
    fun sanitized(): ReaderGestureConfig {
        val safeLeft = leftSplit.coerceIn(MIN_ZONE_SPAN, MAX_FIRST_SPLIT)
        val safeRight = rightSplit.coerceIn(safeLeft + MIN_ZONE_SPAN, 1f - MIN_ZONE_SPAN)
        val safeTop = topSplit.coerceIn(MIN_ZONE_SPAN, MAX_FIRST_SPLIT)
        val safeBottom = bottomSplit.coerceIn(safeTop + MIN_ZONE_SPAN, 1f - MIN_ZONE_SPAN)
        val fullGrid = TapGridCell.entries.associateWith { cell -> tapGrid[cell] ?: ReaderAction.NONE }
        return copy(
            leftSplit = safeLeft,
            rightSplit = safeRight,
            topSplit = safeTop,
            bottomSplit = safeBottom,
            tapGrid = fullGrid,
            edgeStripWidthDp = edgeStripWidthDp.coerceIn(MIN_EDGE_STRIP_DP, MAX_EDGE_STRIP_DP),
            topEdgeGuardDp = topEdgeGuardDp.coerceIn(MIN_TOP_GUARD_DP, MAX_TOP_GUARD_DP),
        )
    }

    /** Updates one cell's action and marks the layout as [TapZonePreset.CUSTOM]. */
    fun withCellAction(
        cell: TapGridCell,
        action: ReaderAction,
    ): ReaderGestureConfig =
        sanitized().copy(
            preset = TapZonePreset.CUSTOM,
            tapGrid = tapGrid + (cell to action),
        )

    /** Applies updated split boundaries while marking the layout as [TapZonePreset.CUSTOM]. */
    fun withSplits(
        left: Float = leftSplit,
        right: Float = rightSplit,
        top: Float = topSplit,
        bottom: Float = bottomSplit,
    ): ReaderGestureConfig =
        copy(
            preset = TapZonePreset.CUSTOM,
            leftSplit = left,
            rightSplit = right,
            topSplit = top,
            bottomSplit = bottom,
        ).sanitized()

    /** True when all edge-drag controls (left/right actions, strip width, and top guard) are at defaults. */
    fun hasDefaultEdgeDrags(): Boolean =
        leftEdgeDrag == EdgeDragAction.BRIGHTNESS &&
            rightEdgeDrag == EdgeDragAction.NONE &&
            edgeStripWidthDp == DEFAULT_EDGE_STRIP_DP &&
            topEdgeGuardDp == DEFAULT_TOP_GUARD_DP

    /** Resets only the edge-drag controls back to their default values. */
    fun withResetEdgeDrags(): ReaderGestureConfig =
        copy(
            leftEdgeDrag = EdgeDragAction.BRIGHTNESS,
            rightEdgeDrag = EdgeDragAction.NONE,
            edgeStripWidthDp = DEFAULT_EDGE_STRIP_DP,
            topEdgeGuardDp = DEFAULT_TOP_GUARD_DP,
        )

    companion object {
        const val MIN_ZONE_SPAN = 0.12f
        const val MAX_FIRST_SPLIT = 0.76f
        const val DEFAULT_LEFT_SPLIT = 0.30f
        const val DEFAULT_RIGHT_SPLIT = 0.70f
        const val DEFAULT_TOP_SPLIT = 0.33f
        const val DEFAULT_BOTTOM_SPLIT = 0.67f
        const val MIN_EDGE_STRIP_DP = 16
        const val MAX_EDGE_STRIP_DP = 40
        const val DEFAULT_EDGE_STRIP_DP = 24
        const val MIN_TOP_GUARD_DP = 0
        const val MAX_TOP_GUARD_DP = 80
        const val DEFAULT_TOP_GUARD_DP = 5

        val DEFAULT_IMAGE_OPEN_GESTURES: Set<ImageOpenGesture> =
            setOf(
                ImageOpenGesture.DOUBLE_TAP,
                ImageOpenGesture.LONG_PRESS,
                ImageOpenGesture.PINCH_ZOOM,
            )

        fun defaultBalancedGrid(): Map<TapGridCell, ReaderAction> =
            mapOf(
                TapGridCell.TOP_LEFT to ReaderAction.PREVIOUS_PAGE,
                TapGridCell.TOP_CENTER to ReaderAction.TOGGLE_MENU,
                TapGridCell.TOP_RIGHT to ReaderAction.NEXT_PAGE,
                TapGridCell.MIDDLE_LEFT to ReaderAction.PREVIOUS_PAGE,
                TapGridCell.MIDDLE_CENTER to ReaderAction.TOGGLE_MENU,
                TapGridCell.MIDDLE_RIGHT to ReaderAction.NEXT_PAGE,
                TapGridCell.BOTTOM_LEFT to ReaderAction.PREVIOUS_PAGE,
                TapGridCell.BOTTOM_CENTER to ReaderAction.TOGGLE_MENU,
                TapGridCell.BOTTOM_RIGHT to ReaderAction.NEXT_PAGE,
            )

        fun defaultAllMenuGrid(): Map<TapGridCell, ReaderAction> = TapGridCell.entries.associateWith { ReaderAction.TOGGLE_MENU }

        fun defaultVerticalScroll(): ReaderGestureConfig = forPreset(TapZonePreset.ALL_MENU)

        fun forPreset(
            preset: TapZonePreset,
            current: ReaderGestureConfig = ReaderGestureConfig(),
        ): ReaderGestureConfig =
            when (preset) {
                TapZonePreset.BALANCED ->
                    current.copy(
                        preset = preset,
                        leftSplit = DEFAULT_LEFT_SPLIT,
                        rightSplit = DEFAULT_RIGHT_SPLIT,
                        topSplit = DEFAULT_TOP_SPLIT,
                        bottomSplit = DEFAULT_BOTTOM_SPLIT,
                        tapGrid = defaultBalancedGrid(),
                    )
                TapZonePreset.RIGHT_HAND ->
                    current.copy(
                        preset = preset,
                        leftSplit = RIGHT_HAND_LEFT_SPLIT,
                        rightSplit = RIGHT_HAND_RIGHT_SPLIT,
                        topSplit = RIGHT_HAND_TOP_SPLIT,
                        bottomSplit = RIGHT_HAND_BOTTOM_SPLIT,
                        tapGrid =
                            mapOf(
                                TapGridCell.TOP_LEFT to ReaderAction.TOGGLE_MENU,
                                TapGridCell.TOP_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.TOP_RIGHT to ReaderAction.NEXT_PAGE,
                                TapGridCell.MIDDLE_LEFT to ReaderAction.PREVIOUS_PAGE,
                                TapGridCell.MIDDLE_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.MIDDLE_RIGHT to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_LEFT to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_CENTER to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_RIGHT to ReaderAction.NEXT_PAGE,
                            ),
                    )
                TapZonePreset.LEFT_HAND ->
                    current.copy(
                        preset = preset,
                        leftSplit = LEFT_HAND_LEFT_SPLIT,
                        rightSplit = LEFT_HAND_RIGHT_SPLIT,
                        topSplit = RIGHT_HAND_TOP_SPLIT,
                        bottomSplit = RIGHT_HAND_BOTTOM_SPLIT,
                        tapGrid =
                            mapOf(
                                TapGridCell.TOP_LEFT to ReaderAction.NEXT_PAGE,
                                TapGridCell.TOP_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.TOP_RIGHT to ReaderAction.TOGGLE_MENU,
                                TapGridCell.MIDDLE_LEFT to ReaderAction.NEXT_PAGE,
                                TapGridCell.MIDDLE_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.MIDDLE_RIGHT to ReaderAction.PREVIOUS_PAGE,
                                TapGridCell.BOTTOM_LEFT to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_CENTER to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_RIGHT to ReaderAction.NEXT_PAGE,
                            ),
                    )
                TapZonePreset.SIMPLE_NEXT ->
                    current.copy(
                        preset = preset,
                        leftSplit = SIMPLE_LEFT_SPLIT,
                        rightSplit = SIMPLE_RIGHT_SPLIT,
                        topSplit = SIMPLE_TOP_SPLIT,
                        bottomSplit = SIMPLE_BOTTOM_SPLIT,
                        tapGrid =
                            mapOf(
                                TapGridCell.TOP_LEFT to ReaderAction.PREVIOUS_PAGE,
                                TapGridCell.TOP_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.TOP_RIGHT to ReaderAction.NEXT_PAGE,
                                TapGridCell.MIDDLE_LEFT to ReaderAction.PREVIOUS_PAGE,
                                TapGridCell.MIDDLE_CENTER to ReaderAction.NEXT_PAGE,
                                TapGridCell.MIDDLE_RIGHT to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_LEFT to ReaderAction.PREVIOUS_PAGE,
                                TapGridCell.BOTTOM_CENTER to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_RIGHT to ReaderAction.NEXT_PAGE,
                            ),
                    )
                TapZonePreset.MENU_FOCUS ->
                    current.copy(
                        preset = preset,
                        leftSplit = MENU_FOCUS_LEFT_SPLIT,
                        rightSplit = MENU_FOCUS_RIGHT_SPLIT,
                        topSplit = MENU_FOCUS_TOP_SPLIT,
                        bottomSplit = MENU_FOCUS_BOTTOM_SPLIT,
                        tapGrid =
                            mapOf(
                                TapGridCell.TOP_LEFT to ReaderAction.TOGGLE_MENU,
                                TapGridCell.TOP_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.TOP_RIGHT to ReaderAction.TOGGLE_MENU,
                                TapGridCell.MIDDLE_LEFT to ReaderAction.PREVIOUS_PAGE,
                                TapGridCell.MIDDLE_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.MIDDLE_RIGHT to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_LEFT to ReaderAction.TOGGLE_MENU,
                                TapGridCell.BOTTOM_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.BOTTOM_RIGHT to ReaderAction.TOGGLE_MENU,
                            ),
                    )
                TapZonePreset.ALL_MENU ->
                    current.copy(
                        preset = preset,
                        leftSplit = DEFAULT_LEFT_SPLIT,
                        rightSplit = DEFAULT_RIGHT_SPLIT,
                        topSplit = DEFAULT_TOP_SPLIT,
                        bottomSplit = DEFAULT_BOTTOM_SPLIT,
                        tapGrid = defaultAllMenuGrid(),
                    )
                TapZonePreset.GRID_3X3 ->
                    current.copy(
                        preset = preset,
                        leftSplit = GRID_LEFT_SPLIT,
                        rightSplit = GRID_RIGHT_SPLIT,
                        topSplit = GRID_TOP_SPLIT,
                        bottomSplit = GRID_BOTTOM_SPLIT,
                        tapGrid =
                            mapOf(
                                TapGridCell.TOP_LEFT to ReaderAction.OPEN_CHAPTERS,
                                TapGridCell.TOP_CENTER to ReaderAction.OPEN_SEARCH,
                                TapGridCell.TOP_RIGHT to ReaderAction.TOGGLE_BOOKMARK,
                                TapGridCell.MIDDLE_LEFT to ReaderAction.PREVIOUS_PAGE,
                                TapGridCell.MIDDLE_CENTER to ReaderAction.TOGGLE_MENU,
                                TapGridCell.MIDDLE_RIGHT to ReaderAction.NEXT_PAGE,
                                TapGridCell.BOTTOM_LEFT to ReaderAction.OPEN_STYLE,
                                TapGridCell.BOTTOM_CENTER to ReaderAction.OPEN_VOICE,
                                TapGridCell.BOTTOM_RIGHT to ReaderAction.NEXT_PAGE,
                            ),
                    )
                TapZonePreset.CUSTOM -> current.copy(preset = TapZonePreset.CUSTOM)
            }.sanitized()

        private const val MENU_FOCUS_LEFT_SPLIT = 0.24f
        private const val MENU_FOCUS_RIGHT_SPLIT = 0.76f
        private const val MENU_FOCUS_TOP_SPLIT = 0.28f
        private const val MENU_FOCUS_BOTTOM_SPLIT = 0.72f
        private const val RIGHT_HAND_LEFT_SPLIT = 0.24f
        private const val RIGHT_HAND_RIGHT_SPLIT = 0.62f
        private const val RIGHT_HAND_TOP_SPLIT = 0.28f
        private const val RIGHT_HAND_BOTTOM_SPLIT = 0.68f
        private const val LEFT_HAND_LEFT_SPLIT = 0.38f
        private const val LEFT_HAND_RIGHT_SPLIT = 0.76f
        private const val SIMPLE_LEFT_SPLIT = 0.20f
        private const val SIMPLE_RIGHT_SPLIT = 0.65f
        private const val SIMPLE_TOP_SPLIT = 0.24f
        private const val SIMPLE_BOTTOM_SPLIT = 0.76f
        private const val GRID_LEFT_SPLIT = 0.33f
        private const val GRID_RIGHT_SPLIT = 0.67f
        private const val GRID_TOP_SPLIT = 0.33f
        private const val GRID_BOTTOM_SPLIT = 0.67f
    }
}

/** Pure-Kotlin resolver mapping normalized tap coordinates to cells and actions. */
object GestureResolver {
    fun resolveCell(
        normalizedX: Float,
        normalizedY: Float,
        config: ReaderGestureConfig,
        rtl: Boolean = false,
    ): TapGridCell {
        val safe = config.sanitized()
        val rawX = normalizedX.coerceIn(0f, 1f)
        val x = if (rtl && safe.mirrorInRtl) 1f - rawX else rawX
        val y = normalizedY.coerceIn(0f, 1f)
        val col =
            when {
                x < safe.leftSplit -> 0
                x > safe.rightSplit -> 2
                else -> 1
            }
        val row =
            when {
                y < safe.topSplit -> 0
                y > safe.bottomSplit -> 2
                else -> 1
            }
        return TapGridCell.entries[row * COLUMNS + col]
    }

    fun resolveTapAction(
        normalizedX: Float,
        normalizedY: Float,
        config: ReaderGestureConfig,
        rtl: Boolean = false,
    ): ReaderAction {
        val cell = resolveCell(normalizedX, normalizedY, config, rtl)
        return config.tapGrid[cell] ?: ReaderAction.NONE
    }

    /** Returns true if at least one tap zone can still open the reader overlay/menu. */
    fun hasMenuEscapeAction(config: ReaderGestureConfig): Boolean = ReaderAction.TOGGLE_MENU in config.tapGrid.values

    /** Summarizes the three column percentages (always summing to 100). */
    fun columnPercentages(config: ReaderGestureConfig): Triple<Int, Int, Int> {
        val safe = config.sanitized()
        val left = (safe.leftSplit * PERCENT_SCALE).toInt()
        val right = ((1f - safe.rightSplit) * PERCENT_SCALE).toInt()
        return Triple(left, PERCENT_SCALE - left - right, right)
    }

    /** Summarizes the three row percentages (always summing to 100). */
    fun rowPercentages(config: ReaderGestureConfig): Triple<Int, Int, Int> {
        val safe = config.sanitized()
        val top = (safe.topSplit * PERCENT_SCALE).toInt()
        val bottom = ((1f - safe.bottomSplit) * PERCENT_SCALE).toInt()
        return Triple(top, PERCENT_SCALE - top - bottom, bottom)
    }

    private const val COLUMNS = 3
    private const val PERCENT_SCALE = 100
}

/** Zero-dependency deterministic string codec for persisting [ReaderGestureConfig] in DataStore. */
object ReaderGestureCodec {
    private const val VERSION = "v1"
    private const val FIELD_SEP = ";"
    private const val ENTRY_SEP = ","
    private const val KV_SEP = "="

    fun encode(config: ReaderGestureConfig): String {
        val safe = config.sanitized()
        val grid = TapGridCell.entries.joinToString(ENTRY_SEP) { cell -> "${cell.name}$KV_SEP${safe.tapGrid[cell]}" }
        return listOf(
            VERSION,
            safe.preset.name,
            safe.leftSplit.toString(),
            safe.rightSplit.toString(),
            safe.topSplit.toString(),
            safe.bottomSplit.toString(),
            grid,
            safe.doubleTapCenter.name,
            safe.twoFingerTap.name,
            safe.twoFingerDoubleTap.name,
            safe.leftEdgeDrag.name,
            safe.rightEdgeDrag.name,
            safe.edgeStripWidthDp.toString(),
            safe.volumeKeyAction.name,
            safe.invertVolumeKeys.toString(),
            safe.mirrorInRtl.toString(),
            safe.topEdgeGuardDp.toString(),
            encodeImageOpenGestures(safe.imageOpenGestures),
        ).joinToString(FIELD_SEP)
    }

    fun decode(raw: String): ReaderGestureConfig {
        if (raw.isBlank()) return ReaderGestureConfig()
        val parts = raw.split(FIELD_SEP)
        if (parts.size < EXPECTED_FIELDS || parts[0] != VERSION) return ReaderGestureConfig()
        val grid = decodeGrid(parts[IDX_GRID])
        return ReaderGestureConfig(
            preset = enumOr(parts[IDX_PRESET], TapZonePreset.BALANCED),
            leftSplit = parts[IDX_LEFT].toFloatOrNull() ?: ReaderGestureConfig.DEFAULT_LEFT_SPLIT,
            rightSplit = parts[IDX_RIGHT].toFloatOrNull() ?: ReaderGestureConfig.DEFAULT_RIGHT_SPLIT,
            topSplit = parts[IDX_TOP].toFloatOrNull() ?: ReaderGestureConfig.DEFAULT_TOP_SPLIT,
            bottomSplit = parts[IDX_BOTTOM].toFloatOrNull() ?: ReaderGestureConfig.DEFAULT_BOTTOM_SPLIT,
            tapGrid = grid,
            doubleTapCenter = enumOr(parts[IDX_DOUBLE_TAP], ReaderAction.NONE),
            twoFingerTap = enumOr(parts[IDX_TWO_FINGER], ReaderAction.TOGGLE_BOOKMARK),
            twoFingerDoubleTap = enumOr(parts[IDX_TWO_FINGER_DOUBLE], ReaderAction.NONE),
            leftEdgeDrag = enumOr(parts[IDX_LEFT_EDGE], EdgeDragAction.BRIGHTNESS),
            rightEdgeDrag = enumOr(parts[IDX_RIGHT_EDGE], EdgeDragAction.NONE),
            edgeStripWidthDp = parts[IDX_EDGE_WIDTH].toIntOrNull() ?: ReaderGestureConfig.DEFAULT_EDGE_STRIP_DP,
            volumeKeyAction = enumOr(parts[IDX_VOLUME_ACTION], VolumeKeyAction.PAGE_TURN),
            invertVolumeKeys = parts[IDX_VOLUME_INVERT].toBooleanStrictOrNull() ?: false,
            mirrorInRtl = parts[IDX_MIRROR_RTL].toBooleanStrictOrNull() ?: true,
            topEdgeGuardDp =
                parts
                    .getOrNull(IDX_TOP_GUARD)
                    ?.toIntOrNull()
                    ?: ReaderGestureConfig.DEFAULT_TOP_GUARD_DP,
            imageOpenGestures = decodeImageOpenGestures(parts.getOrNull(IDX_IMAGE_OPEN_GESTURES)),
        ).sanitized()
    }

    private fun encodeImageOpenGestures(gestures: Set<ImageOpenGesture>): String =
        if (gestures.isEmpty()) {
            NONE_SENTINEL
        } else {
            gestures.sortedBy { it.ordinal }.joinToString(ENTRY_SEP) { it.name }
        }

    private fun decodeImageOpenGestures(raw: String?): Set<ImageOpenGesture> {
        if (raw.isNullOrBlank()) return ReaderGestureConfig.DEFAULT_IMAGE_OPEN_GESTURES
        if (raw == NONE_SENTINEL) return emptySet()
        return raw
            .split(ENTRY_SEP)
            .mapNotNull { name -> runCatching { ImageOpenGesture.valueOf(name) }.getOrNull() }
            .toSet()
    }

    private fun decodeGrid(raw: String): Map<TapGridCell, ReaderAction> {
        val defaults = ReaderGestureConfig.defaultBalancedGrid().toMutableMap()
        if (raw.isBlank()) return defaults
        for (entry in raw.split(ENTRY_SEP)) {
            val idx = entry.indexOf(KV_SEP)
            if (idx <= 0) continue
            val cell = runCatching { TapGridCell.valueOf(entry.substring(0, idx)) }.getOrNull() ?: continue
            val action = runCatching { ReaderAction.valueOf(entry.substring(idx + 1)) }.getOrNull() ?: continue
            defaults[cell] = action
        }
        return defaults
    }

    private inline fun <reified T : Enum<T>> enumOr(
        name: String,
        fallback: T,
    ): T = runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)

    private const val EXPECTED_FIELDS = 16
    private const val IDX_PRESET = 1
    private const val IDX_LEFT = 2
    private const val IDX_RIGHT = 3
    private const val IDX_TOP = 4
    private const val IDX_BOTTOM = 5
    private const val IDX_GRID = 6
    private const val IDX_DOUBLE_TAP = 7
    private const val IDX_TWO_FINGER = 8
    private const val IDX_TWO_FINGER_DOUBLE = 9
    private const val IDX_LEFT_EDGE = 10
    private const val IDX_RIGHT_EDGE = 11
    private const val IDX_EDGE_WIDTH = 12
    private const val IDX_VOLUME_ACTION = 13
    private const val IDX_VOLUME_INVERT = 14
    private const val IDX_MIRROR_RTL = 15
    private const val IDX_TOP_GUARD = 16
    private const val IDX_IMAGE_OPEN_GESTURES = 17
    private const val NONE_SENTINEL = "NONE"
}
