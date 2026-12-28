package com.linleon.reader.core.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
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
import io.github.itshedimisawi.vitro.Glass
import io.github.itshedimisawi.vitro.GlassAppearance
import io.github.itshedimisawi.vitro.GlassBackdrop
import io.github.itshedimisawi.vitro.LocalGlassDarkTheme
import io.github.itshedimisawi.vitro.glassBackdrop
import io.github.itshedimisawi.vitro.glassEffect
import io.github.itshedimisawi.vitro.rememberGlassBackdrop
import io.github.itshedimisawi.vitro.rememberGlassEffectState
import kotlin.math.roundToInt

/** Whether the current reader overlay scope should render with Gaussian blur and translucent glass. */
val LocalQuietGlassEnabled = compositionLocalOf { false }

/** Live backdrop layer captured from the underlying reader surface for in-window glass rendering. */
val LocalQuietGlassBackdrop = compositionLocalOf<QuietGlassBackdropState?> { null }

/**
 * Adaptive foreground ink color resolved by Liquid Glass against the live sampled backdrop.
 * Non-null only inside a real Liquid Glass surface; callers can use it to keep text and icons legible.
 */
val LocalQuietGlassContentColor = compositionLocalOf<Color?> { null }

/** Holds the recorded frosted [GraphicsLayer], Vitro [GlassBackdrop], and root-space origin. */
@Stable
class QuietGlassBackdropState(
    val layer: GraphicsLayer,
    val vitroBackdrop: GlassBackdrop,
) {
    var originInRoot by mutableStateOf(Offset.Zero)
}

/** Creates and remembers a [QuietGlassBackdropState] for live in-window frosted and liquid glass. */
@Composable
fun rememberQuietGlassBackdropState(): QuietGlassBackdropState {
    val layer = rememberGraphicsLayer()
    val vitroBackdrop = rememberGlassBackdrop()
    return remember(layer, vitroBackdrop) { QuietGlassBackdropState(layer, vitroBackdrop) }
}

/**
 * Records the reader content layer into [state] when [enabled] is true so sibling overlays can
 * composite a live frosted Gaussian blur and/or real Vitro Liquid Glass backdrop behind their surfaces.
 * Place this modifier *before* `.background(...)` when [captureVitro] is true so Vitro captures the
 * background color as well as foreground content.
 */
fun Modifier.captureQuietGlassBackdrop(
    state: QuietGlassBackdropState,
    enabled: Boolean,
    captureVitro: Boolean = false,
    captureFrosted: Boolean = !captureVitro,
): Modifier {
    if (!enabled || (!captureVitro && !captureFrosted)) return this
    val withVitro = if (captureVitro) this.glassBackdrop(state.vitroBackdrop) else this
    if (!captureFrosted) return withVitro
    return withVitro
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
    liquidGlass: Boolean = false,
    backdropDimAlpha: Float = 0f,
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
        val effectiveDimAlpha = backdropDimAlpha.coerceIn(0f, 0.85f) * alphaScale
        val rawTintColor =
            quietGlassContainerColor(
                baseColor = color,
                isDark = isDark,
                enabled = enabled,
                lightAlpha = lightAlpha,
                darkAlpha = darkAlpha,
            )
        val tintColor =
            if (enabled && liquidGlass) {
                rawTintColor.copy(
                    alpha = rawTintColor.alpha * (if (isDark) LIQUID_DARK_TINT_FACTOR else LIQUID_LIGHT_TINT_FACTOR) * alphaScale,
                )
            } else {
                rawTintColor.copy(alpha = rawTintColor.alpha * alphaScale)
            }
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

        // Liquid glass specular caustics (top refraction highlight + subtle bottom bounce rim)
        val liquidSpecularFactor = (0.55f + clampedSheen * 0.65f).coerceIn(0.45f, 1.55f)
        val liquidVerticalBrush =
            if (liquidGlass) {
                val topHighlight =
                    Color.White.copy(
                        alpha = ((if (isDark) 0.24f else 0.56f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.85f),
                    )
                val midHighlight =
                    Color.White.copy(
                        alpha = ((if (isDark) 0.05f else 0.14f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.35f),
                    )
                val bottomBounce =
                    Color.White.copy(
                        alpha = ((if (isDark) 0.10f else 0.26f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.45f),
                    )
                remember(topHighlight, midHighlight, bottomBounce) {
                    Brush.verticalGradient(
                        colorStops =
                            arrayOf(
                                0.0f to topHighlight,
                                0.24f to midHighlight,
                                0.55f to Color.Transparent,
                                0.84f to Color.Transparent,
                                1.0f to bottomBounce,
                            ),
                    )
                }
            } else {
                null
            }
        val liquidEdgeBrush =
            if (liquidGlass) {
                val edgeHighlight =
                    Color.White.copy(
                        alpha = ((if (isDark) 0.12f else 0.30f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.45f),
                    )
                remember(edgeHighlight) {
                    Brush.horizontalGradient(
                        colorStops =
                            arrayOf(
                                0.0f to edgeHighlight,
                                0.12f to Color.Transparent,
                                0.88f to Color.Transparent,
                                1.0f to edgeHighlight,
                            ),
                    )
                }
            } else {
                null
            }

        val effectiveBorder =
            if (alphaScale <= 0.01f) {
                null
            } else if (liquidGlass) {
                val borderWidth = ((border?.width?.value ?: 1f) + clampedSheen * 0.35f).dp
                val rimTop =
                    Color.White.copy(
                        alpha = ((if (isDark) 0.46f else 0.82f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.95f),
                    )
                val rimMid =
                    Color.White.copy(
                        alpha = ((if (isDark) 0.14f else 0.32f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.55f),
                    )
                val rimBottom =
                    Color.White.copy(
                        alpha = ((if (isDark) 0.28f else 0.54f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.72f),
                    )
                BorderStroke(
                    width = borderWidth,
                    brush =
                        Brush.verticalGradient(
                            colorStops =
                                arrayOf(
                                    0.0f to rimTop,
                                    0.45f to rimMid,
                                    1.0f to rimBottom,
                                ),
                        ),
                )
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
                    blurLayer.clip = true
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
                if (effectiveDimAlpha > 0.001f) {
                    drawRect(color = Color.Black.copy(alpha = effectiveDimAlpha))
                }
                drawRect(color = tintColor)
                if (liquidGlass) {
                    liquidVerticalBrush?.let { drawRect(brush = it) }
                    liquidEdgeBrush?.let { drawRect(brush = it) }
                } else {
                    drawRect(brush = sheenBrush)
                }
            }.then(if (effectiveBorder != null) Modifier.border(effectiveBorder, shape) else Modifier)
    }

/**
 * Drop-in surface for reader overlays, popovers, bars, drawers, and floating controls.
 * Renders a standard opaque [Surface] when [glassEnabled] is false, and a live Gaussian-blurred
 * frosted or liquid glass surface when [glassEnabled] is true.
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
    liquidGlass: Boolean = false,
    backdropDimAlpha: Float = 0f,
    content: @Composable BoxScope.() -> Unit,
) {
    val alphaScale = surfaceAlphaMultiplier.coerceIn(0f, 1f)
    val backdrop = LocalQuietGlassBackdrop.current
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
    } else if (liquidGlass && backdrop != null) {
        CompositionLocalProvider(LocalGlassDarkTheme provides chrome.isDark) {
            val glassState = rememberGlassEffectState()
            val cornerShape = shape as? CornerBasedShape ?: RoundedCornerShape(0.dp)
            val effectiveDimAlpha = backdropDimAlpha.coerceIn(0f, 0.85f) * alphaScale
            val clampedSheen = sheenStrength.coerceIn(0f, 1.8f)
            val rawTintAlpha = (if (chrome.isDark) darkAlpha else lightAlpha) * alphaScale
            val glassTintAlpha = (rawTintAlpha * 0.42f).coerceIn(0f, 0.65f)
            val effectiveShadow = shadowElevation * alphaScale
            val glassConfig =
                remember(
                    blurRadius,
                    clampedSheen,
                    effectiveDimAlpha,
                    color,
                    glassTintAlpha,
                    effectiveShadow,
                    alphaScale,
                ) {
                    Glass.Regular.copy(
                        blurRadius = (blurRadius.value * 0.25f).coerceIn(0f, 16f).dp,
                        refractionHeight = (10f + clampedSheen * 4f).dp,
                        refractionAmount = (20f + clampedSheen * 10f).dp,
                        dispersion = (clampedSheen * 0.35f).coerceIn(0f, 0.7f),
                        dimming = effectiveDimAlpha,
                        tint = if (glassTintAlpha > 0.01f) color.copy(alpha = glassTintAlpha) else Color.Unspecified,
                        highlightIntensity = (0.85f + clampedSheen * 0.35f).coerceIn(0.6f, 1.5f),
                        shadowRadius = (effectiveShadow.value * 1.4f).coerceAtLeast(0f).dp,
                        shadowOpacity = if (effectiveShadow > 0.dp) (0.22f * alphaScale).coerceIn(0f, 0.35f) else 0f,
                        appearance = GlassAppearance.Automatic,
                    )
                }
            val adaptiveContentColor =
                when {
                    effectiveDimAlpha >= 0.35f -> if (chrome.isDark) contentColor else Color(0xFFF5F2EC)
                    glassState.contentColor == Color.White -> if (chrome.isDark) contentColor else Color(0xFFF5F2EC)
                    else -> if (!chrome.isDark) contentColor else Color(0xFF1A1714)
                }
            Box(
                modifier =
                    modifier
                        .then(if (alphaScale < 0.999f) Modifier.alpha(alphaScale) else Modifier)
                        .glassEffect(
                            backdrop = backdrop.vitroBackdrop,
                            glass = glassConfig,
                            shape = cornerShape,
                            state = glassState,
                        ),
                propagateMinConstraints = true,
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides adaptiveContentColor,
                    LocalQuietGlassContentColor provides adaptiveContentColor,
                ) {
                    content()
                }
            }
        }
    } else {
        Box(
            modifier =
                modifier.quietGlassBackground(
                    color = color,
                    isDark = chrome.isDark,
                    shape = shape,
                    enabled = true,
                    liquidGlass = liquidGlass,
                    backdropDimAlpha = backdropDimAlpha,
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
private const val LIQUID_LIGHT_TINT_FACTOR = 0.48f
private const val LIQUID_DARK_TINT_FACTOR = 0.42f
private const val LIGHT_GLASS_BORDER_ALPHA = 0.58f
private const val DARK_GLASS_BORDER_ALPHA = 0.18f
private const val LIGHT_SHEEN_ALPHA = 0.24f
private const val DARK_SHEEN_ALPHA = 0.08f
