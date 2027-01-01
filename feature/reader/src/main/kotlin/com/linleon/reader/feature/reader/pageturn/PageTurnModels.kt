package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import com.linleon.reader.model.PageTurnStyle

/** Interaction model governing how pointer gestures drive each procedural page-turn engine. */
enum class PageTurnInteractionMode {
    DRAG_EDGE,
    PUSH_SIDE,
    DRAG_HORIZONTAL,
    TAP_ORIGIN,
}

/** Animation playback phase inside [PageTurnController]. */
enum class PageTurnAnimMode {
    IDLE,
    FORWARD,
    SPRING_BACK,
}

/** Turn direction for active gesture or programmatic animation. */
enum class PageTurnDirection {
    NEXT,
    PREVIOUS,
}

/** Extension metadata mapping each [PageTurnStyle] to its interaction mode and commit threshold. */
val PageTurnStyle.interactionMode: PageTurnInteractionMode
    get() =
        when (this) {
            PageTurnStyle.PHYSICAL_CURL -> PageTurnInteractionMode.DRAG_EDGE
            PageTurnStyle.RIDGE_PUSH, PageTurnStyle.PALM_PUSH -> PageTurnInteractionMode.PUSH_SIDE
            PageTurnStyle.BURN_THROUGH -> PageTurnInteractionMode.TAP_ORIGIN
            PageTurnStyle.FLUID_INK_WASH -> PageTurnInteractionMode.TAP_ORIGIN
            PageTurnStyle.SAND_GARDEN, PageTurnStyle.TEAR_STRIP -> PageTurnInteractionMode.DRAG_HORIZONTAL
            PageTurnStyle.SLIDE, PageTurnStyle.NONE -> PageTurnInteractionMode.DRAG_HORIZONTAL
        }

val PageTurnStyle.tipThreshold: Float
    get() =
        when (this) {
            PageTurnStyle.PHYSICAL_CURL -> 0.32f
            PageTurnStyle.RIDGE_PUSH, PageTurnStyle.PALM_PUSH -> 0.44f
            PageTurnStyle.BURN_THROUGH -> 0f
            PageTurnStyle.FLUID_INK_WASH -> 0f
            PageTurnStyle.TEAR_STRIP -> 0.50f
            PageTurnStyle.SAND_GARDEN, PageTurnStyle.SLIDE, PageTurnStyle.NONE -> 0.35f
        }

/** Per-frame immutable render parameters passed from [PageTurnController] to a [PageTurnRenderer]. */
data class TurnRenderParams(
    val progress: Float,
    val isDragging: Boolean,
    val animMode: PageTurnAnimMode,
    val direction: PageTurnDirection,
    val curlAnchorYNorm: Float,
    val pointerPx: Offset,
    val releaseStartPx: Offset,
    val releaseT: Float,
    val ridgePushYNorm: Float,
    val originNorm: Offset,
    val deltaSec: Float,
    val paperBackColor: Int,
    val turnId: Int = 0,
    val paperTextureBitmap: Bitmap? = null,
    val paperNormalBitmap: Bitmap? = null,
    val paperTextureTileRepeat: Boolean = true,
    val paperTextureAlpha: Float = 0f,
    val paperNormalStrength: Float = 0f,
    val showBackFaceText: Boolean = true,
    val density: Float = 2.75f,
    val isDark: Boolean = false,
    val lightX: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_X,
    val lightY: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_Y,
    val lightZ: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_Z,
    val lightIntensity: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_INTENSITY,
    val lightWarmth: Float = com.linleon.reader.model.CoverLightConfig.DEFAULT_WARMTH,
)

/** Common contract implemented by all four procedural page-turn renderers. */
interface PageTurnRenderer {
    /**
     * Draw one frame of the transition from [fromPage] to [toPage] onto [canvas].
     * Implementations MUST avoid per-frame allocations inside [draw].
     */
    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        fromPage: Bitmap,
        toPage: Bitmap,
        params: TurnRenderParams,
    )

    /** Reset transient particle or shader state when switching books or styles. */
    fun reset() {}
}
