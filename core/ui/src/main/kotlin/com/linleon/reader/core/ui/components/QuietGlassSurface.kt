package com.linleon.reader.core.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import kotlin.math.roundToInt

/** Whether the current reader overlay scope should render with Gaussian blur and translucent glass. */
val LocalQuietGlassEnabled = compositionLocalOf { false }

/** Live backdrop layer captured from the underlying reader surface for in-window Gaussian blur. */
val LocalQuietGlassBackdrop = compositionLocalOf<QuietGlassBackdropState?> { null }

/** Holds the recorded [GraphicsLayer] and root-space origin of the reader background surface. */
@Stable
class QuietGlassBackdropState(
    val layer: GraphicsLayer,
) {
    var originInRoot by mutableStateOf(Offset.Zero)
}

/** Creates and remembers a [QuietGlassBackdropState] for live in-window Gaussian backdrop blur. */
@Composable
fun rememberQuietGlassBackdropState(): QuietGlassBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { QuietGlassBackdropState(layer) }
}

/**
 * Records the reader content layer into [state] when [enabled] is true so sibling overlays can
 * composite a live Gaussian-blurred backdrop behind their translucent surfaces.
 * When [enabled] is false, this modifier is a zero-overhead no-op.
 */
fun Modifier.captureQuietGlassBackdrop(
    state: QuietGlassBackdropState,
    enabled: Boolean,
): Modifier {
    if (!enabled) return this
    return this
        .onGloballyPositioned { coords ->
            state.originInRoot = coords.positionInRoot()
        }.drawWithContent {
            if (size.width >= 1f && size.height >= 1f) {
                state.layer.record {
                    this@drawWithContent.drawContent()
                }
                drawLayer(state.layer)
            } else {
                drawContent()
            }
        }
}

/** Returns a translucent container tint when [enabled] is true, or [baseColor] unchanged when false. */
fun quietGlassContainerColor(
    baseColor: Color,
    isDark: Boolean,
    enabled: Boolean,
    lightAlpha: Float = DEFAULT_LIGHT_GLASS_ALPHA,
    darkAlpha: Float = DEFAULT_DARK_GLASS_ALPHA,
): Color = if (enabled) baseColor.copy(alpha = if (isDark) darkAlpha else lightAlpha) else baseColor

/** Returns a subtle frosted hairline border color when [enabled] is true, or [fallback] otherwise. */
fun quietGlassBorderColor(
    isDark: Boolean,
    fallback: Color,
    enabled: Boolean,
): Color =
    if (enabled) {
        if (isDark) {
            Color.White.copy(alpha = DARK_GLASS_BORDER_ALPHA)
        } else {
            Color.White.copy(alpha = LIGHT_GLASS_BORDER_ALPHA)
        }
    } else {
        fallback
    }

/**
 * Applies a live Gaussian backdrop blur (on Android 12+ / API 31+) combined with a translucent
 * frosted tint and subtle top specular highlight when [enabled] is true.
 * Falls back cleanly to a frosted translucent background on API < 31 or when no backdrop is present.
 */
private fun scaleBorderStroke(
    border: BorderStroke?,
    alphaScale: Float,
): BorderStroke? {
    if (border == null || alphaScale <= 0.01f) return null
    val brush = border.brush
    return if (brush is SolidColor) {
        BorderStroke(border.width, brush.value.copy(alpha = brush.value.alpha * alphaScale))
    } else {
        border
    }
}

fun Modifier.quietGlassBackground(
    color: Color,
    isDark: Boolean,
    shape: Shape = RectangleShape,
    enabled: Boolean = true,
    blurRadius: Dp = DEFAULT_GLASS_BLUR_RADIUS,
    lightAlpha: Float = DEFAULT_LIGHT_GLASS_ALPHA,
    darkAlpha: Float = DEFAULT_DARK_GLASS_ALPHA,
    border: BorderStroke? = null,
    shadowElevation: Dp = 0.dp,
    sheenStrength: Float = 1f,
    surfaceAlphaMultiplier: Float = 1f,
): Modifier =
    composed {
        val alphaScale = surfaceAlphaMultiplier.coerceIn(0f, 1f)
        val effectiveShadow = shadowElevation * alphaScale
        val tintColor =
            quietGlassContainerColor(
                baseColor = color,
                isDark = isDark,
                enabled = enabled,
                lightAlpha = lightAlpha,
                darkAlpha = darkAlpha,
            ).let { it.copy(alpha = it.alpha * alphaScale) }
        if (!enabled) {
            val scaledBorder = scaleBorderStroke(border, alphaScale)
            return@composed this
                .then(if (effectiveShadow > 0.dp) Modifier.shadow(effectiveShadow, shape, clip = false) else Modifier)
                .clip(shape)
                .background(color.copy(alpha = color.alpha * alphaScale), shape)
                .then(if (scaledBorder != null) Modifier.border(scaledBorder, shape) else Modifier)
        }

        val backdrop = LocalQuietGlassBackdrop.current
        val density = LocalDensity.current
        val blurRadiusPx = remember(blurRadius, density) { with(density) { blurRadius.toPx() } }
        val blurLayer =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdrop != null) {
                rememberGraphicsLayer()
            } else {
                null
            }
        var myOriginInRoot by remember { mutableStateOf(Offset.Zero) }
        val clampedSheen = sheenStrength.coerceIn(0f, 1.8f)
        val sheenTop =
            Color.White.copy(
                alpha = (if (isDark) DARK_SHEEN_ALPHA else LIGHT_SHEEN_ALPHA) * clampedSheen * alphaScale,
            )
        val sheenBrush = remember(sheenTop) { Brush.verticalGradient(listOf(sheenTop, Color.Transparent)) }
        val effectiveBorder =
            if (alphaScale <= 0.01f) {
                null
            } else {
                border?.let {
                    val baseBorderAlpha = if (isDark) DARK_GLASS_BORDER_ALPHA else LIGHT_GLASS_BORDER_ALPHA
                    BorderStroke(
                        width = it.width,
                        color = Color.White.copy(alpha = (baseBorderAlpha * clampedSheen * alphaScale).coerceIn(0f, 0.85f)),
                    )
                }
            }

        this
            .then(if (effectiveShadow > 0.dp) Modifier.shadow(effectiveShadow, shape, clip = false) else Modifier)
            .onGloballyPositioned { coords ->
                myOriginInRoot = coords.positionInRoot()
            }.clip(shape)
            .drawBehind {
                if (alphaScale <= 0.001f) return@drawBehind
                if (
                    alphaScale > 0.01f &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    backdrop != null &&
                    blurLayer != null &&
                    size.width >= 1f &&
                    size.height >= 1f &&
                    backdrop.layer.size != IntSize.Zero
                ) {
                    val dx = -(myOriginInRoot.x - backdrop.originInRoot.x)
                    val dy = -(myOriginInRoot.y - backdrop.originInRoot.y)
                    blurLayer.alpha = alphaScale
                    blurLayer.renderEffect =
                        if (blurRadiusPx > 0.5f) {
                            BlurEffect(
                                radiusX = blurRadiusPx,
                                radiusY = blurRadiusPx,
                                edgeTreatment = TileMode.Clamp,
                            )
                        } else {
                            null
                        }
                    blurLayer.record(
                        size = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
                    ) {
                        translate(left = dx, top = dy) {
                            drawLayer(backdrop.layer)
                        }
                    }
                    drawLayer(blurLayer)
                }
                drawRect(color = tintColor)
                drawRect(brush = sheenBrush)
            }.then(if (effectiveBorder != null) Modifier.border(effectiveBorder, shape) else Modifier)
    }

/**
 * Drop-in surface for reader overlays, popovers, bars, drawers, and floating controls.
 * Renders a standard opaque [Surface] when [glassEnabled] is false, and a live Gaussian-blurred
 * frosted glass surface when [glassEnabled] is true.
 */
@Composable
fun QuietGlassSurface(
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    color: Color = chrome.surface,
    contentColor: Color = chrome.ink,
    border: BorderStroke? = null,
    shadowElevation: Dp = 0.dp,
    tonalElevation: Dp = 0.dp,
    blurRadius: Dp = DEFAULT_GLASS_BLUR_RADIUS,
    lightAlpha: Float = DEFAULT_LIGHT_GLASS_ALPHA,
    darkAlpha: Float = DEFAULT_DARK_GLASS_ALPHA,
    sheenStrength: Float = 1f,
    surfaceAlphaMultiplier: Float = 1f,
    glassEnabled: Boolean = LocalQuietGlassEnabled.current,
    content: @Composable BoxScope.() -> Unit,
) {
    val alphaScale = surfaceAlphaMultiplier.coerceIn(0f, 1f)
    if (!glassEnabled) {
        Surface(
            modifier = modifier,
            shape = shape,
            color = color.copy(alpha = color.alpha * alphaScale),
            contentColor = contentColor,
            border = scaleBorderStroke(border, alphaScale),
            shadowElevation = shadowElevation * alphaScale,
            tonalElevation = tonalElevation * alphaScale,
        ) {
            Box(propagateMinConstraints = true, content = content)
        }
    } else {
        Box(
            modifier =
                modifier.quietGlassBackground(
                    color = color,
                    isDark = chrome.isDark,
                    shape = shape,
                    enabled = true,
                    blurRadius = blurRadius,
                    lightAlpha = lightAlpha,
                    darkAlpha = darkAlpha,
                    border = border,
                    shadowElevation = shadowElevation,
                    sheenStrength = sheenStrength,
                    surfaceAlphaMultiplier = alphaScale,
                ),
            propagateMinConstraints = true,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                content()
            }
        }
    }
}

/**
 * Applies native Android 12+ (API 31+) window Gaussian blur behind a [Dialog], [AlertDialog],
 * or [ModalBottomSheet] window when [enabled] is true. Safe no-op on API < 31 or when disabled.
 */
@Composable
fun ApplyGlassWindowBlur(
    enabled: Boolean = LocalQuietGlassEnabled.current,
    blurRadius: Dp = DEFAULT_DIALOG_BLUR_RADIUS,
) {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val view = LocalView.current
    val density = LocalDensity.current
    val blurPx = remember(blurRadius, density) { with(density) { blurRadius.toPx().roundToInt() } }
    DisposableEffect(view, enabled, blurPx) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.setBackgroundBlurRadius(blurPx)
            val attrs = window.attributes
            attrs.blurBehindRadius = blurPx
            window.attributes = attrs
        }
        onDispose {
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setBackgroundBlurRadius(0)
                val attrs = window.attributes
                attrs.blurBehindRadius = 0
                window.attributes = attrs
            }
        }
    }
}

private val DEFAULT_GLASS_BLUR_RADIUS = 22.dp
private val DEFAULT_DIALOG_BLUR_RADIUS = 26.dp
private const val DEFAULT_LIGHT_GLASS_ALPHA = 0.72f
private const val DEFAULT_DARK_GLASS_ALPHA = 0.68f
private const val LIGHT_GLASS_BORDER_ALPHA = 0.58f
private const val DARK_GLASS_BORDER_ALPHA = 0.18f
private const val LIGHT_SHEEN_ALPHA = 0.24f
private const val DARK_SHEEN_ALPHA = 0.08f
