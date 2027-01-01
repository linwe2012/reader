package com.linleon.reader.core.ui.components

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt

/** Whether the current reader overlay scope should render with Gaussian blur and translucent glass. */
val LocalQuietGlassEnabled = compositionLocalOf { false }

/** Whether the current glass scope should use real Vitro Liquid Glass refraction instead of frosted blur. */
val LocalQuietGlassLiquid = compositionLocalOf { false }

/** Runtime capability and accessibility policy governing live blur, refraction, and motion for glass surfaces. */
@Immutable
data class QuietGlassRuntimePolicy(
    val reduceMotion: Boolean = false,
    val isPowerSave: Boolean = false,
    val isLowRam: Boolean = false,
    val highContrast: Boolean = false,
    val supportsBlur: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    val supportsShaderRefraction: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
) {
    val allowBackdropEffects: Boolean
        get() = !isPowerSave && !isLowRam && !highContrast

    val allowLiveRefraction: Boolean
        get() = allowBackdropEffects && supportsShaderRefraction

    val allowLiveBlur: Boolean
        get() = allowBackdropEffects && supportsBlur
}

/** Optional override for [QuietGlassRuntimePolicy] (e.g., tests, previews, or scoped overrides). */
val LocalQuietGlassRuntimePolicy = compositionLocalOf<QuietGlassRuntimePolicy?> { null }

/** Reads live system capability and accessibility flags once per [Context] for glass degradation. */
@Composable
fun rememberQuietGlassRuntimePolicy(): QuietGlassRuntimePolicy {
    val ctx = LocalContext.current
    return remember(ctx) {
        val reduceMotion =
            runCatching {
                Settings.Global.getFloat(
                    ctx.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) == 0f
            }.getOrDefault(false)
        val isPowerSave =
            (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
        val isLowRam =
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
        val highContrast =
            runCatching {
                Settings.Secure.getInt(
                    ctx.contentResolver,
                    "high_text_contrast_enabled",
                    0,
                ) == 1
            }.getOrDefault(false)
        QuietGlassRuntimePolicy(
            reduceMotion = reduceMotion,
            isPowerSave = isPowerSave,
            isLowRam = isLowRam,
            highContrast = highContrast,
        )
    }
}

/** Glass tier selecting which Liquid Glass parameter set applies to a surface. */
enum class QuietGlassTier {
    /** Navigation bars, HUD bars, and compact cards. */
    REGULAR,

    /** Large sheets, drawers, and text-heavy panels. */
    LARGE_AREA,

    /** Pop-ups, menus, and centered dialogs using heavier Apple-style tint for legibility. */
    POPUP,
}

/** Per-mode Frosted and Liquid Glass appearance configuration provided at the app root. */
@Immutable
data class QuietGlassStyleConfig(
    val frostedBlurRadiusDp: Float = 22f,
    val frostedDimLevel: Float = 0.12f,
    val frostedTransparency: Float = 0.28f,
    val liquidBlurRadiusDp: Float = 2f,
    val liquidDimLevel: Float = 0.10f,
    val liquidTransparency: Float = 0.68f,
    val liquidRefractionHeightDp: Float = 8f,
    val liquidRefraction: Float = 0.35f,
    val liquidDispersion: Float = 0.0f,
    val liquidHighlight: Float = 0.75f,
    val liquidLensRefractionHeightDp: Float = 20f,
    val liquidLensRefraction: Float = 0.15f,
    val liquidLensDispersion: Float = 0.02f,
    val liquidLensHighlight: Float = 0.85f,
    val liquidWiggle: Float = 0.55f,
    val liquidCornerRadiusDp: Float = 24f,
    val liquidLargeBlurRadiusDp: Float = 10f,
    val liquidLargeDimLevel: Float = 0.18f,
    val liquidLargeTransparency: Float = 0.64f,
    val liquidLargeRefractionHeightDp: Float = 10f,
    val liquidLargeRefraction: Float = 0.66f,
    val liquidLargeDispersion: Float = 0.0f,
    val liquidLargeHighlight: Float = 0.65f,
    val liquidLargeCornerRadiusDp: Float = 24f,
    val liquidPopupBlurRadiusDp: Float = 18f,
    val liquidPopupTintStrength: Float = 0.58f,
    val liquidPopupDimLevel: Float = 0.0f,
    val liquidPopupRefractionHeightDp: Float = 10f,
    val liquidPopupRefraction: Float = 0.30f,
    val liquidPopupDispersion: Float = 0.0f,
    val liquidPopupHighlight: Float = 0.75f,
    val liquidPopupCornerRadiusDp: Float = 24f,
    val popupTintColor: Color? = null,
    val tintColor: Color? = null,
    val popupTintUseTheme: Boolean = false,
    val tintUseTheme: Boolean = false,
) {
    fun resolveTintColor(
        isDark: Boolean,
        fallback: Color,
    ): Color =
        when {
            tintUseTheme -> if (isDark) Color.Black else Color.White
            tintColor != null -> tintColor
            else -> fallback
        }

    fun resolvePopupTintColor(isDark: Boolean): Color =
        when {
            popupTintUseTheme -> if (isDark) Color.Black else Color.White
            popupTintColor != null -> popupTintColor
            else -> if (isDark) Color(0xFF1C1F26) else Color.White
        }

    fun shouldNavBarUseAdaptiveAppearance(): Boolean {
        val tintStrength = (1f - liquidTransparency).coerceIn(0f, 0.95f)
        return tintStrength <= ADAPTIVE_GLASS_TINT_THRESHOLD
    }
}

/** Regular glass tint strength threshold at or below which the floating nav bar enables live backdrop-adaptive color. */
const val ADAPTIVE_GLASS_TINT_THRESHOLD = 0.25f

/** Active Frosted / Liquid Glass parameters for in-window overlays and floating navigation bars. */
val LocalQuietGlassConfig = compositionLocalOf { QuietGlassStyleConfig() }

/** Live backdrop layer captured from the underlying reader surface for in-window glass rendering. */
val LocalQuietGlassBackdrop = compositionLocalOf<QuietGlassBackdropState?> { null }

/**
 * Adaptive foreground ink color resolved by Liquid Glass against the live sampled backdrop.
 * Non-null only inside a real Liquid Glass surface; callers can use it to keep text and icons legible.
 */
val LocalQuietGlassContentColor = compositionLocalOf<Color?> { null }

/** True only inside an active Frosted or Liquid Glass [QuietGlassSurface] subtree. */
val LocalInsideQuietGlassSurface = compositionLocalOf { false }

/** True only inside an active Liquid Glass [QuietGlassSurface] subtree. */
val LocalInsideLiquidGlass = compositionLocalOf { false }

/**
 * Exact opaque background color of the nearest enclosing opaque container (such as [QuietGroupCard]),
 * so local Vitro active-lens backdrops match their parent container seamlessly without a visible box.
 */
val LocalQuietOpaqueSurfaceColor = compositionLocalOf<Color?> { null }

/**
 * Extra bottom clearance reserved for a floating overlay bottom navigation bar so scrollable tab
 * screens can scroll all the way past the floating pill while still rendering behind it for glass
 * refraction.
 */
val LocalFloatingBottomBarClearance = compositionLocalOf { 0.dp }

/**
 * Adapts [QuietChromeTokens] for controls nested inside an active Frosted or Liquid Glass surface,
 * keeping ink, accent, translucent wells, and glass rim borders crisp against live refracted backdrops.
 */
@Composable
fun QuietChromeTokens.adaptedForQuietGlass(): QuietChromeTokens {
    val insideGlass = LocalInsideQuietGlassSurface.current
    if (!insideGlass) return this
    val insideLiquid = LocalInsideLiquidGlass.current
    val adaptiveInk = LocalQuietGlassContentColor.current
    val effectiveInk = adaptiveInk ?: ink
    val darkGlass = effectiveInk.luminance() > 0.5f
    val adaptedAccent = resolveAdaptiveGlassAccent(accent, adaptiveInk, fallbackDark = darkGlass)
    val glassCard =
        if (darkGlass) {
            Color.White.copy(alpha = if (insideLiquid) 0.14f else 0.11f)
        } else {
            Color.White.copy(alpha = if (insideLiquid) 0.56f else 0.64f)
        }
    val glassGroupBg =
        if (darkGlass) {
            Color.White.copy(alpha = if (insideLiquid) 0.08f else 0.07f)
        } else {
            Color.White.copy(alpha = if (insideLiquid) 0.34f else 0.44f)
        }
    val glassBorder =
        if (darkGlass) {
            Color.White.copy(alpha = if (insideLiquid) 0.18f else 0.14f)
        } else {
            Color.White.copy(alpha = if (insideLiquid) 0.52f else 0.46f)
        }
    val glassBorderSubtle =
        if (darkGlass) {
            Color.White.copy(alpha = 0.11f)
        } else {
            effectiveInk.copy(alpha = 0.10f)
        }
    val glassAccentSoft = adaptedAccent.copy(alpha = if (darkGlass) 0.24f else 0.18f)
    return copy(
        isDark = darkGlass,
        ink = effectiveInk,
        inkMuted = effectiveInk.copy(alpha = 0.78f),
        accent = adaptedAccent,
        accentSoft = glassAccentSoft,
        card = glassCard,
        groupBg = glassGroupBg,
        border = glassBorder,
        borderSubtle = glassBorderSubtle,
    )
}

/** Sentinel tint value that follows the active theme with pure white (light) or pure black (dark). */
const val GLASS_TINT_THEME = "THEME"

/** Returns true when [hex] selects the theme-adaptive black/white tint option. */
fun isThemeGlassTint(hex: String?): Boolean = hex?.trim()?.equals(GLASS_TINT_THEME, ignoreCase = true) == true

/** Parses an optional `#RRGGBB` / `#AARRGGBB` hex string into a Compose [Color], returning null if blank or invalid. */
fun parseGlassTintHex(hex: String?): Color? {
    val cleaned = hex?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (cleaned.equals(GLASS_TINT_THEME, ignoreCase = true)) return null
    return runCatching { Color(android.graphics.Color.parseColor(cleaned)) }.getOrNull()
}

/**
 * Adjusts [accent] lightness in HSL space so it maintains crisp legibility against the live glass backdrop
 * (brightened over dark backdrops, deepened over light backdrops) instead of blending into scrolled content.
 */
fun resolveAdaptiveGlassAccent(
    accent: Color,
    adaptiveInk: Color?,
    fallbackDark: Boolean,
): Color {
    val isBackdropDark =
        if (adaptiveInk != null) {
            adaptiveInk.luminance() > 0.5f
        } else {
            fallbackDark
        }
    val r = accent.red
    val g = accent.green
    val b = accent.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val l = (max + min) / 2f
    val s =
        if (delta == 0f) {
            0f
        } else {
            delta / (1f - kotlin.math.abs(2f * l - 1f))
        }
    val h =
        when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
    val isAchromatic = s <= 0.06f
    val adjS =
        if (isAchromatic) {
            0f
        } else if (isBackdropDark) {
            (s * 1.38f + 0.22f).coerceIn(0.68f, 0.95f)
        } else {
            (s * 1.36f + 0.20f).coerceIn(0.66f, 0.94f)
        }
    val hueLumBias =
        when {
            isAchromatic -> 0f
            h in 45f..165f -> -0.04f
            h in 215f..285f -> 0.04f
            else -> 0f
        }
    val adjL =
        if (isAchromatic) {
            if (isBackdropDark) 0.96f else 0.14f
        } else if (isBackdropDark) {
            (l.coerceIn(0.60f, 0.70f) + hueLumBias).coerceIn(0.56f, 0.74f)
        } else {
            (l.coerceIn(0.28f, 0.42f) + hueLumBias).coerceIn(0.24f, 0.46f)
        }
    return Color.hsl(
        hue = h.coerceIn(0f, 360f),
        saturation = adjS.coerceIn(0f, 1f),
        lightness = adjL.coerceIn(0f, 1f),
        alpha = accent.alpha,
    )
}

/**
 * Holds lazily allocated frosted [GraphicsLayer], Vitro [GlassBackdrop], and root-space origin.
 * Allocates zero GPU layers or Vitro backdrops until a capture modifier is actively enabled.
 */
@Stable
class QuietGlassBackdropState {
    var layer: GraphicsLayer? by mutableStateOf(null)
        internal set
    var vitroBackdrop: GlassBackdrop? by mutableStateOf(null)
        internal set
    var originInRoot by mutableStateOf(Offset.Zero)
    var isCapturingVitro by mutableStateOf(false)
    var isCapturingFrosted by mutableStateOf(false)
}

/**
 * Creates and remembers a lazy [QuietGlassBackdropState] for live in-window frosted and liquid glass.
 * Performs zero [GraphicsLayer] or [GlassBackdrop] allocations until capture is enabled.
 */
@Composable
fun rememberQuietGlassBackdropState(): QuietGlassBackdropState = remember { QuietGlassBackdropState() }

/**
 * Holds a lazily allocated Vitro [GlassBackdrop] for a floating optical Liquid Glass lens overlay
 * (e.g. tab bar droplet or control thumb). Allocates zero GPU resources while inactive.
 */
@Stable
class QuietGlassLensBackdropState internal constructor() {
    internal var vitroBackdrop: GlassBackdrop? by mutableStateOf(null)
    var isCapturing by mutableStateOf(false)
        internal set
}

/** Creates and remembers a lazy [QuietGlassLensBackdropState] with zero eager GPU allocation. */
@Composable
fun rememberQuietGlassLensBackdrop(): QuietGlassLensBackdropState = remember { QuietGlassLensBackdropState() }

/**
 * Records the composable subtree into [state] when [enabled] is true so a top-layer
 * [QuietGlassLensPill] or active lens can refract it live. Returns `this` immediately with zero
 * composition or allocation cost when [enabled] is false.
 */
fun Modifier.captureQuietGlassLensBackdrop(
    state: QuietGlassLensBackdropState,
    enabled: Boolean,
): Modifier {
    if (!enabled) return this
    return this.composed {
        val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
        if (envFrozen) return@composed this
        val allocatedVitro = rememberGlassBackdrop()
        remember(allocatedVitro) {
            QuietGlassDiagnostics.recordVitroBackdropAllocation()
            true
        }
        DisposableEffect(state, allocatedVitro) {
            state.vitroBackdrop = allocatedVitro
            state.isCapturing = true
            onDispose {
                state.isCapturing = false
                if (state.vitroBackdrop === allocatedVitro) {
                    state.vitroBackdrop = null
                }
            }
        }
        QuietGlassDiagnostics.recordVitroCaptureRecord()
        this.glassBackdrop(allocatedVitro)
    }
}

/**
 * Records the content layer into [state] when [enabled] is true so sibling overlays can composite
 * a live frosted Gaussian blur and/or real Vitro Liquid Glass backdrop behind their surfaces.
 * Place this modifier *before* `.background(...)` when [captureVitro] is true so Vitro captures the
 * background color as well as foreground content.
 *
 * Returns `this` immediately with zero composition or GPU allocation cost when disabled.
 * When [freezeSampling] (or [QuietGlassEnvironment.isMotionFrozen]) is true, suppresses new
 * backdrop recording during active transitions without tearing down the layout tree.
 */
fun Modifier.captureQuietGlassBackdrop(
    state: QuietGlassBackdropState,
    enabled: Boolean,
    captureVitro: Boolean = false,
    captureFrosted: Boolean = !captureVitro,
    freezeSampling: Boolean = false,
): Modifier {
    if (!enabled || (!captureVitro && !captureFrosted)) return this
    return this.composed {
        val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
        val isFrozen = freezeSampling || envFrozen
        // Keep an already-requested Vitro backdrop alive during motion freezes so Liquid Glass
        // surfaces never tear down and bounce to Frosted/Solid mid-page-flip.
        val activeVitro = enabled && captureVitro
        val activeFrosted = enabled && captureFrosted
        val allocatedVitro =
            if (activeVitro) {
                val backdrop = rememberGlassBackdrop()
                remember(backdrop) {
                    QuietGlassDiagnostics.recordVitroBackdropAllocation()
                    true
                }
                backdrop
            } else {
                null
            }
        val allocatedLayer =
            if (activeFrosted) {
                val layer = rememberGraphicsLayer()
                remember(layer) {
                    QuietGlassDiagnostics.recordFrostedLayerAllocation()
                    true
                }
                layer
            } else {
                null
            }
        DisposableEffect(state, allocatedVitro, allocatedLayer, activeVitro, activeFrosted) {
            state.vitroBackdrop = allocatedVitro
            state.layer = allocatedLayer
            state.isCapturingVitro = activeVitro && allocatedVitro != null
            state.isCapturingFrosted = activeFrosted && allocatedLayer != null
            onDispose {
                state.isCapturingVitro = false
                state.isCapturingFrosted = false
                if (state.vitroBackdrop === allocatedVitro) {
                    state.vitroBackdrop = null
                }
                if (state.layer === allocatedLayer) {
                    state.layer = null
                }
            }
        }
        if (allocatedVitro == null && allocatedLayer == null) return@composed this
        val withVitro =
            if (allocatedVitro != null) {
                QuietGlassDiagnostics.recordVitroCaptureRecord()
                this.glassBackdrop(allocatedVitro)
            } else {
                this
            }
        if (allocatedLayer == null) return@composed withVitro
        withVitro
            .onGloballyPositioned { coords ->
                state.originInRoot = coords.positionInRoot()
            }.drawWithContent {
                if (!isFrozen && size.width >= 1f && size.height >= 1f) {
                    allocatedLayer.record {
                        this@drawWithContent.drawContent()
                    }
                    QuietGlassDiagnostics.recordFrostedCaptureRecord()
                    drawLayer(allocatedLayer)
                } else {
                    drawContent()
                }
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
private fun diagonalGlassRimBrush(
    topAlpha: Float,
    midAlpha: Float,
    bottomAlpha: Float,
): Brush =
    Brush.linearGradient(
        colorStops =
            arrayOf(
                0.0f to Color.White.copy(alpha = topAlpha.coerceIn(0f, 1f)),
                0.45f to Color.White.copy(alpha = midAlpha.coerceIn(0f, 1f)),
                1.0f to Color.White.copy(alpha = bottomAlpha.coerceIn(0f, 1f)),
            ),
        start = Offset.Zero,
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
    )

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
        val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
        val density = LocalDensity.current
        val blurRadiusPx = remember(blurRadius, density) { with(density) { blurRadius.toPx() } }
        val frostedSourceLayer = backdrop?.takeIf { it.isCapturingFrosted }?.layer
        val blurLayer =
            if (policy.allowLiveBlur && frostedSourceLayer != null) {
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
                    ((if (isDark) 0.46f else 0.82f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.95f)
                val rimMid =
                    ((if (isDark) 0.14f else 0.32f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.55f)
                val rimBottom =
                    ((if (isDark) 0.28f else 0.54f) * liquidSpecularFactor * alphaScale).coerceIn(0f, 0.72f)
                BorderStroke(
                    width = borderWidth,
                    brush = diagonalGlassRimBrush(rimTop, rimMid, rimBottom),
                )
            } else {
                border?.let {
                    val baseBorderAlpha = if (isDark) DARK_GLASS_BORDER_ALPHA else LIGHT_GLASS_BORDER_ALPHA
                    BorderStroke(
                        width = it.width,
                        brush =
                            diagonalGlassRimBrush(
                                topAlpha = (baseBorderAlpha * 1.15f * clampedSheen * alphaScale).coerceIn(0f, 0.85f),
                                midAlpha = (baseBorderAlpha * 0.42f * clampedSheen * alphaScale).coerceIn(0f, 0.45f),
                                bottomAlpha = (baseBorderAlpha * 0.78f * clampedSheen * alphaScale).coerceIn(0f, 0.65f),
                            ),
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
                    policy.allowLiveBlur &&
                    backdrop != null &&
                    frostedSourceLayer != null &&
                    blurLayer != null &&
                    size.width >= 1f &&
                    size.height >= 1f &&
                    frostedSourceLayer.size != IntSize.Zero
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
                            drawLayer(frostedSourceLayer)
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
    liquidGlass: Boolean = LocalQuietGlassLiquid.current,
    backdropDimAlpha: Float = 0f,
    isTextOverlay: Boolean = false,
    tier: QuietGlassTier? = null,
    targetTier: QuietGlassTier? = null,
    tierBlend: Float = 0f,
    useThemeAppearance: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val effectiveTier =
        tier ?: if (isTextOverlay) QuietGlassTier.POPUP else QuietGlassTier.REGULAR
    val clampedTierBlend =
        if (targetTier != null && targetTier != effectiveTier) tierBlend.coerceIn(0f, 1f) else 0f
    val blendedTargetTier = if (clampedTierBlend > 0.001f && targetTier != null) targetTier else effectiveTier
    val alphaScale = surfaceAlphaMultiplier.coerceIn(0f, 1f)
    val backdrop = LocalQuietGlassBackdrop.current
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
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
    } else if (!policy.allowBackdropEffects) {
        val fallbackAlpha = ((if (policy.highContrast) 0.96f else 0.92f) * alphaScale).coerceIn(0f, 1f)
        val fallbackBorder =
            if (border == null) {
                if (alphaScale <= 0.01f) {
                    null
                } else {
                    BorderStroke(
                        width = 0.5.dp,
                        brush =
                            diagonalGlassRimBrush(
                                topAlpha = (if (chrome.isDark) 0.28f else 0.65f) * alphaScale,
                                midAlpha = (if (chrome.isDark) 0.10f else 0.24f) * alphaScale,
                                bottomAlpha = (if (chrome.isDark) 0.18f else 0.42f) * alphaScale,
                            ),
                    )
                }
            } else {
                scaleBorderStroke(border, alphaScale)
            }
        Surface(
            modifier = modifier,
            shape = shape,
            color = color.copy(alpha = fallbackAlpha),
            contentColor = contentColor,
            border = fallbackBorder,
            shadowElevation = shadowElevation * alphaScale,
            tonalElevation = tonalElevation * alphaScale,
        ) {
            Box(propagateMinConstraints = true) {
                CompositionLocalProvider(
                    LocalContentColor provides contentColor,
                    LocalQuietGlassContentColor provides contentColor,
                    LocalInsideQuietGlassSurface provides true,
                    LocalInsideLiquidGlass provides false,
                ) {
                    content()
                }
            }
        }
    } else if (
        liquidGlass &&
        backdrop != null &&
        backdrop.isCapturingVitro &&
        backdrop.vitroBackdrop != null &&
        policy.allowLiveRefraction &&
        LocalQuietGlassEnvironment.current?.isMotionFrozen != true
    ) {
        val activeVitroBackdrop = backdrop.vitroBackdrop!!
        val styleConfig = LocalQuietGlassConfig.current
        val density = LocalDensity.current
        var surfaceSizePx by remember { mutableStateOf(IntSize.Zero) }
        CompositionLocalProvider(LocalGlassDarkTheme provides chrome.isDark) {
            val glassState = rememberGlassEffectState()
            val cornerShape = shape as? CornerBasedShape ?: RoundedCornerShape(0.dp)

            fun tierDim(t: QuietGlassTier): Float =
                when (t) {
                    QuietGlassTier.POPUP -> styleConfig.liquidPopupDimLevel
                    QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeDimLevel
                    QuietGlassTier.REGULAR -> styleConfig.liquidDimLevel
                }

            fun tierBlur(t: QuietGlassTier): Float =
                when (t) {
                    QuietGlassTier.POPUP -> styleConfig.liquidPopupBlurRadiusDp
                    QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeBlurRadiusDp
                    QuietGlassTier.REGULAR -> styleConfig.liquidBlurRadiusDp
                }

            fun tierTint(t: QuietGlassTier): Color =
                when (t) {
                    QuietGlassTier.POPUP -> styleConfig.resolvePopupTintColor(chrome.isDark)
                    else -> styleConfig.resolveTintColor(isDark = chrome.isDark, fallback = color)
                }

            fun tierTintAlpha(t: QuietGlassTier): Float =
                when (t) {
                    QuietGlassTier.POPUP -> styleConfig.liquidPopupTintStrength
                    QuietGlassTier.LARGE_AREA -> 1f - styleConfig.liquidLargeTransparency
                    QuietGlassTier.REGULAR -> 1f - styleConfig.liquidTransparency
                }.coerceIn(0f, 0.95f)

            fun tierRefractionHeight(t: QuietGlassTier): Float =
                when (t) {
                    QuietGlassTier.POPUP -> styleConfig.liquidPopupRefractionHeightDp
                    QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeRefractionHeightDp
                    QuietGlassTier.REGULAR -> styleConfig.liquidRefractionHeightDp
                }.coerceIn(0f, 32f)

            fun tierRefraction(t: QuietGlassTier): Float =
                when (t) {
                    QuietGlassTier.POPUP -> styleConfig.liquidPopupRefraction
                    QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeRefraction
                    QuietGlassTier.REGULAR -> styleConfig.liquidRefraction
                }.coerceIn(0f, 1f)

            fun tierDispersion(t: QuietGlassTier): Float =
                when (t) {
                    QuietGlassTier.POPUP -> styleConfig.liquidPopupDispersion
                    QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeDispersion
                    QuietGlassTier.REGULAR -> styleConfig.liquidDispersion
                }.coerceIn(0f, 1f)

            fun tierHighlight(t: QuietGlassTier): Float =
                when (t) {
                    QuietGlassTier.POPUP -> styleConfig.liquidPopupHighlight
                    QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeHighlight
                    QuietGlassTier.REGULAR -> styleConfig.liquidHighlight
                }.coerceIn(0f, 1.5f)

            fun mix(
                a: Float,
                b: Float,
            ): Float = a + (b - a) * clampedTierBlend

            val baseDim =
                if (backdropDimAlpha > 0.001f) {
                    backdropDimAlpha
                } else {
                    mix(tierDim(effectiveTier), tierDim(blendedTargetTier))
                }
            val effectiveDimAlpha = baseDim.coerceIn(0f, 0.85f) * alphaScale
            val clampedSheen = sheenStrength.coerceIn(0f, 1.8f)
            val baseBlurDp =
                if (blurRadius == DEFAULT_GLASS_BLUR_RADIUS) {
                    mix(tierBlur(effectiveTier), tierBlur(blendedTargetTier))
                } else {
                    (blurRadius.value * 0.35f).coerceIn(0f, 40f)
                }
            val tintSource =
                if (clampedTierBlend > 0.001f) {
                    androidx.compose.ui.graphics
                        .lerp(tierTint(effectiveTier), tierTint(blendedTargetTier), clampedTierBlend)
                } else {
                    tierTint(effectiveTier)
                }
            val glassTintAlpha =
                when {
                    lightAlpha != DEFAULT_LIGHT_GLASS_ALPHA || darkAlpha != DEFAULT_DARK_GLASS_ALPHA -> {
                        val raw = if (chrome.isDark) darkAlpha else lightAlpha
                        if (isTextOverlay) {
                            raw.coerceIn(0.12f, 0.90f) * alphaScale
                        } else {
                            (raw * 0.66f).coerceIn(0.24f, 0.74f) * alphaScale
                        }
                    }
                    else ->
                        mix(tierTintAlpha(effectiveTier), tierTintAlpha(blendedTargetTier)) * alphaScale
                }
            val effectiveShadow = shadowElevation * alphaScale
            val rawRefractionHeightDp = mix(tierRefractionHeight(effectiveTier), tierRefractionHeight(blendedTargetTier))
            val refractionNorm = mix(tierRefraction(effectiveTier), tierRefraction(blendedTargetTier))
            val rawRefractionAmountDp = (refractionNorm * 36f).coerceIn(0f, 36f)
            val geometry =
                remember(surfaceSizePx, cornerShape, density, rawRefractionHeightDp, rawRefractionAmountDp) {
                    if (surfaceSizePx.width > 0 && surfaceSizePx.height > 0) {
                        val sizeF = Size(surfaceSizePx.width.toFloat(), surfaceSizePx.height.toFloat())
                        val shortSideDp = with(density) { min(surfaceSizePx.width, surfaceSizePx.height).toDp().value }
                        val cornerPx = cornerShape.topStart.toPx(sizeF, density)
                        val cornerDp = with(density) { cornerPx.toDp().value }
                        computeQuietGlassGeometry(
                            shortSideDp = shortSideDp,
                            cornerRadiusDp = cornerDp,
                            requestedRefractionHeightDp = rawRefractionHeightDp,
                            requestedRefractionAmountDp = rawRefractionAmountDp,
                        )
                    } else {
                        null
                    }
                }
            val refractionHeightDp = geometry?.refractionHeightDp ?: rawRefractionHeightDp
            val refractionAmountDp = geometry?.refractionAmountDp ?: rawRefractionAmountDp
            val dispersionNorm = mix(tierDispersion(effectiveTier), tierDispersion(blendedTargetTier))
            val highlightBase = mix(tierHighlight(effectiveTier), tierHighlight(blendedTargetTier))
            val reduceMotion = policy.reduceMotion
            val lockThemePolarity =
                useThemeAppearance ||
                    effectiveTier == QuietGlassTier.LARGE_AREA ||
                    effectiveTier == QuietGlassTier.POPUP ||
                    (blendedTargetTier != QuietGlassTier.REGULAR && clampedTierBlend >= 0.5f) ||
                    reduceMotion
            val resolvedAppearance =
                if (lockThemePolarity) {
                    if (chrome.isDark) GlassAppearance.Dark else GlassAppearance.Light
                } else {
                    GlassAppearance.Automatic
                }
            val glassConfig =
                remember(
                    baseBlurDp,
                    clampedSheen,
                    effectiveDimAlpha,
                    tintSource,
                    glassTintAlpha,
                    effectiveShadow,
                    alphaScale,
                    refractionHeightDp,
                    refractionAmountDp,
                    dispersionNorm,
                    highlightBase,
                    reduceMotion,
                    resolvedAppearance,
                ) {
                    Glass.Regular.copy(
                        blurRadius = baseBlurDp.coerceIn(0f, 40f).dp,
                        refractionHeight = refractionHeightDp.dp,
                        refractionAmount = refractionAmountDp.dp,
                        dispersion = (dispersionNorm * 0.6f).coerceIn(0f, 0.6f),
                        dimming = effectiveDimAlpha,
                        tint = if (glassTintAlpha > 0.01f) tintSource.copy(alpha = glassTintAlpha) else Color.Unspecified,
                        highlightIntensity =
                            (highlightBase * (0.8f + clampedSheen * 0.2f) * (if (reduceMotion) 0.75f else 1f))
                                .coerceIn(0f, 1.5f),
                        shadowRadius = (effectiveShadow.value * 1.4f).coerceAtLeast(0f).dp,
                        shadowOpacity = if (effectiveShadow > 0.dp) (0.22f * alphaScale).coerceIn(0f, 0.35f) else 0f,
                        appearance = resolvedAppearance,
                    )
                }
            val rawDarkBackdrop =
                when {
                    effectiveDimAlpha >= 0.35f -> true
                    lockThemePolarity -> chrome.isDark
                    else -> {
                        QuietGlassDiagnostics.recordAdaptiveSample()
                        glassState.contentColor.luminance() > 0.5f
                    }
                }
            var debouncedDarkBackdrop by remember(chrome.isDark) { mutableStateOf(chrome.isDark) }
            LaunchedEffect(rawDarkBackdrop, lockThemePolarity) {
                if (lockThemePolarity) {
                    debouncedDarkBackdrop = rawDarkBackdrop
                } else if (rawDarkBackdrop != debouncedDarkBackdrop) {
                    delay(420L)
                    debouncedDarkBackdrop = rawDarkBackdrop
                }
            }
            val adaptiveContentColor by animateColorAsState(
                targetValue = if (debouncedDarkBackdrop) Color(0xFFF6F3EE) else Color(0xFF181614),
                animationSpec = if (reduceMotion || lockThemePolarity) snap() else tween(durationMillis = 380),
                label = "quiet_glass_adaptive_ink",
            )
            Box(
                modifier =
                    modifier
                        .onSizeChanged { surfaceSizePx = it }
                        .then(if (alphaScale < 0.999f) Modifier.alpha(alphaScale) else Modifier)
                        .glassEffect(
                            backdrop = activeVitroBackdrop,
                            glass = glassConfig,
                            shape = cornerShape,
                            state = glassState,
                        ),
                propagateMinConstraints = true,
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides adaptiveContentColor,
                    LocalQuietGlassContentColor provides adaptiveContentColor,
                    LocalInsideQuietGlassSurface provides true,
                    LocalInsideLiquidGlass provides true,
                ) {
                    content()
                }
            }
        }
    } else {
        val styleConfig = LocalQuietGlassConfig.current
        val usePopupFallback = effectiveTier == QuietGlassTier.POPUP && liquidGlass
        val effectiveBlur =
            when {
                blurRadius != DEFAULT_GLASS_BLUR_RADIUS -> blurRadius
                usePopupFallback -> styleConfig.liquidPopupBlurRadiusDp.coerceAtLeast(8f).dp
                else -> styleConfig.frostedBlurRadiusDp.dp
            }
        val effectiveDim =
            when {
                backdropDimAlpha > 0.001f -> backdropDimAlpha
                usePopupFallback -> styleConfig.liquidPopupDimLevel
                else -> styleConfig.frostedDimLevel * 0.78f
            }
        val effectiveLightAlpha =
            if (lightAlpha == DEFAULT_LIGHT_GLASS_ALPHA) {
                if (usePopupFallback) {
                    styleConfig.liquidPopupTintStrength.coerceIn(0f, 0.95f)
                } else {
                    (1f - styleConfig.frostedTransparency).coerceIn(0f, 0.95f)
                }
            } else {
                lightAlpha
            }
        val effectiveDarkAlpha =
            if (darkAlpha == DEFAULT_DARK_GLASS_ALPHA) {
                if (usePopupFallback) {
                    styleConfig.liquidPopupTintStrength.coerceIn(0f, 0.95f)
                } else {
                    (1f - styleConfig.frostedTransparency).coerceIn(0f, 0.95f)
                }
            } else {
                darkAlpha
            }
        val effectiveTint =
            if (usePopupFallback) {
                styleConfig.resolvePopupTintColor(chrome.isDark)
            } else {
                styleConfig.resolveTintColor(isDark = chrome.isDark, fallback = color)
            }
        Box(
            modifier =
                modifier.quietGlassBackground(
                    color = effectiveTint,
                    isDark = chrome.isDark,
                    shape = shape,
                    enabled = true,
                    liquidGlass = false,
                    backdropDimAlpha = effectiveDim,
                    blurRadius = effectiveBlur,
                    lightAlpha = effectiveLightAlpha,
                    darkAlpha = effectiveDarkAlpha,
                    border = border,
                    shadowElevation = shadowElevation,
                    sheenStrength = sheenStrength,
                    surfaceAlphaMultiplier = alphaScale,
                ),
            propagateMinConstraints = true,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides contentColor,
                LocalQuietGlassContentColor provides contentColor,
                LocalInsideQuietGlassSurface provides true,
                LocalInsideLiquidGlass provides false,
            ) {
                content()
            }
        }
    }
}

/**
 * Floating iOS 26-style Liquid Glass lens capsule (used for the active tab droplet in the floating nav bar).
 * When [expandProgress] rises during a tab switch or horizontal drag, the droplet lifts, boosts refraction
 * and specular highlight, and magnifies the live backdrop beneath it.
 */
@Composable
fun QuietGlassLensPill(
    isBackdropDark: Boolean,
    expandProgress: Float,
    modifier: Modifier = Modifier,
    lensBackdrop: QuietGlassLensBackdropState? = null,
    accentColor: Color? = null,
    glassEnabled: Boolean = LocalQuietGlassEnabled.current,
    liquidGlass: Boolean = LocalQuietGlassLiquid.current,
    maxRefractionHeightDp: Float = 14f,
    maxRefractionAmountDp: Float = 24f,
) {
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
    val expand = if (policy.reduceMotion || envFrozen) 0f else expandProgress.coerceIn(0f, 1f)
    val backdrop = LocalQuietGlassBackdrop.current
    // Never fall back to the outer screen backdrop when an explicit lensBackdrop was supplied:
    // on frame 1 before lensBackdrop's DisposableEffect flips isCapturing=true, sampling the outer
    // backdrop from inside a child of that outer backdrop creates an HWUI RenderNode cycle (SIGSEGV).
    val effectiveVitroBackdrop =
        if (lensBackdrop != null) {
            lensBackdrop.takeIf { it.isCapturing }?.vitroBackdrop
        } else {
            backdrop?.takeIf { it.isCapturingVitro }?.vitroBackdrop
        }
    val styleConfig = LocalQuietGlassConfig.current
    if (glassEnabled && liquidGlass && effectiveVitroBackdrop != null && policy.allowLiveRefraction && expand > 0.002f) {
        QuietGlassDiagnostics.recordLensPass()
        val lensHeightDp = styleConfig.liquidLensRefractionHeightDp.coerceIn(0f, maxRefractionHeightDp)
        val lensRefractionNorm = styleConfig.liquidLensRefraction.coerceIn(0f, 1f)
        val lensDispersionNorm = styleConfig.liquidLensDispersion.coerceIn(0f, 1f)
        val lensHighlightBase = styleConfig.liquidLensHighlight.coerceIn(0f, 1.5f)
        val glassAppearance = if (isBackdropDark) GlassAppearance.Dark else GlassAppearance.Light
        val glassConfig =
            remember(
                lensHeightDp,
                lensRefractionNorm,
                lensDispersionNorm,
                lensHighlightBase,
                expand,
                glassAppearance,
                maxRefractionAmountDp,
            ) {
                // Use Glass.Clear (not Glass.Regular) with unspecified tint and zero dimming/blur so the
                // active lens stays transparent in all cases instead of flipping to a white frosted veil.
                Glass.Clear.copy(
                    blurRadius = 0.dp,
                    refractionHeight = (expand * lensHeightDp).coerceIn(0f, maxRefractionHeightDp).dp,
                    refractionAmount = (expand * lensRefractionNorm * 44f).coerceIn(0f, maxRefractionAmountDp).dp,
                    dispersion = (expand * lensDispersionNorm * 0.60f).coerceIn(0f, 0.60f),
                    dimming = 0f,
                    tint = Color.Unspecified,
                    highlightIntensity = (expand * lensHighlightBase * 0.55f).coerceIn(0f, 0.90f),
                    shadowRadius = (expand * 6f).dp,
                    shadowOpacity = (expand * 0.14f).coerceIn(0f, 0.18f),
                    appearance = glassAppearance,
                )
            }
        val activeRim =
            remember(isBackdropDark, expand) {
                if (isBackdropDark) {
                    diagonalGlassRimBrush(
                        topAlpha = 0.24f * expand,
                        midAlpha = 0.03f * expand,
                        bottomAlpha = 0.12f * expand,
                    )
                } else {
                    diagonalGlassRimBrush(
                        topAlpha = 0.42f * expand,
                        midAlpha = 0.08f * expand,
                        bottomAlpha = 0.22f * expand,
                    )
                }
            }
        CompositionLocalProvider(LocalGlassDarkTheme provides isBackdropDark) {
            Box(
                modifier =
                    modifier
                        .glassEffect(
                            backdrop = effectiveVitroBackdrop,
                            glass = glassConfig,
                            shape = CircleShape,
                        ).border(0.6.dp, activeRim, CircleShape),
            )
        }
    } else if (lensBackdrop == null) {
        // At rest: high-contrast translucent inset pill that cushions the active icon/label over bright or dark covers.
        // Never draw the opaque rest pill when lensBackdrop was explicitly provided for a floating clear-lens overlay.
        val restFill =
            if (isBackdropDark) {
                val base =
                    accentColor?.let {
                        androidx.compose.ui.graphics
                            .lerp(Color.Black, it, 0.16f)
                    } ?: Color.Black
                base.copy(alpha = 0.30f)
            } else {
                val base =
                    accentColor?.let {
                        androidx.compose.ui.graphics
                            .lerp(Color.White, it, 0.12f)
                    } ?: Color.White
                base.copy(alpha = 0.56f)
            }
        Box(
            modifier =
                modifier
                    .clip(CircleShape)
                    .background(restFill),
        )
    }
}

/**
 * Applies native Android 12+ (API 31+) window-scoped background blur to a [Dialog], [AlertDialog],
 * or [ModalBottomSheet] window when [enabled] is true. Uses ONLY [Window.setBackgroundBlurRadius]
 * (never `FLAG_BLUR_BEHIND` / `blurBehindRadius`) so only the dialog/sheet surface itself is
 * blurred and the reading page outside the popover stays completely sharp. Safe no-op on API < 31,
 * on [Popup] windows, or when disabled.
 */
@Composable
fun ApplyGlassWindowBlur(
    enabled: Boolean = LocalQuietGlassEnabled.current,
    blurRadius: Dp = Dp.Unspecified,
    isLargeArea: Boolean = true,
    isPopup: Boolean = false,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val isLiquid = LocalQuietGlassLiquid.current
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val decision =
        resolveQuietGlassDecision(
            request =
                QuietGlassConsumerRequest(
                    role = if (isPopup) QuietMaterialRole.MODAL_DIALOG else QuietMaterialRole.LARGE_PANEL,
                    style = resolveQuietGlassStyleMode(glassEnabled = enabled, liquidGlass = isLiquid),
                    hostKind = QuietGlassHostKind.DIALOG_WINDOW,
                    visible = enabled,
                ),
            capability = policy.toQuietGlassCapability(),
        )
    val allowBlur = decision.needsWindowBlur
    val styleConfig = LocalQuietGlassConfig.current
    val resolvedBlurRadius =
        if (!allowBlur) {
            0.dp
        } else if (blurRadius != Dp.Unspecified) {
            blurRadius
        } else if (isLiquid) {
            val rawDp =
                when {
                    isPopup -> styleConfig.liquidPopupBlurRadiusDp
                    isLargeArea -> styleConfig.liquidLargeBlurRadiusDp
                    else -> styleConfig.liquidBlurRadiusDp
                }
            rawDp.coerceIn(8f, 36f).dp
        } else {
            styleConfig.frostedBlurRadiusDp.coerceIn(8f, 36f).dp
        }
    val view = LocalView.current
    val density = LocalDensity.current
    val blurPx = remember(resolvedBlurRadius, density) { with(density) { resolvedBlurRadius.toPx().roundToInt() } }
    DisposableEffect(view, allowBlur, blurPx) {
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        if (dialogWindow != null) {
            dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            if (allowBlur && blurPx > 0) {
                QuietGlassDiagnostics.recordWindowBlurRequest()
                dialogWindow.setBackgroundBlurRadius(blurPx)
            } else {
                dialogWindow.setBackgroundBlurRadius(0)
            }
        }
        onDispose {
            if (dialogWindow != null) {
                dialogWindow.setBackgroundBlurRadius(0)
            }
        }
    }
}

/**
 * Resolves the translucent container color for separate-window popups, menus, dialogs, and modal
 * sheets. In Liquid Glass mode, uses the configured Large Area (or Regular) transparency and
 * dimness so the live blurred backdrop reads clearly through the glass.
 */
@Composable
fun quietLiquidPopupContainerColor(
    baseColor: Color,
    isDark: Boolean,
    enabled: Boolean = LocalQuietGlassEnabled.current,
    isLargeArea: Boolean = true,
    isPopup: Boolean = false,
): Color {
    if (!enabled) return baseColor
    if (!LocalQuietGlassLiquid.current) {
        return quietGlassContainerColor(baseColor = baseColor, isDark = isDark, enabled = true)
    }
    val styleConfig = LocalQuietGlassConfig.current
    if (isPopup) {
        val baseSurface = styleConfig.resolvePopupTintColor(isDark)
        val alpha = (styleConfig.liquidPopupTintStrength + styleConfig.liquidPopupDimLevel * 0.2f).coerceIn(0.42f, 0.95f)
        return baseSurface.copy(alpha = alpha)
    }
    val tintStrength =
        if (isLargeArea) {
            (1f - styleConfig.liquidLargeTransparency).coerceIn(0f, 0.95f)
        } else {
            (1f - styleConfig.liquidTransparency).coerceIn(0f, 0.95f)
        }
    val dimLevel =
        if (isLargeArea) {
            styleConfig.liquidLargeDimLevel.coerceIn(0f, 1f)
        } else {
            styleConfig.liquidDimLevel.coerceIn(0f, 1f)
        }
    val baseSurface = styleConfig.resolveTintColor(isDark = isDark, fallback = baseColor)
    val targetAlpha = (tintStrength + dimLevel * 0.16f).coerceIn(0.08f, 0.95f)
    return baseSurface.copy(alpha = targetAlpha)
}

/**
 * Resolves the border stroke for separate-window popups, menus, dialogs, and sheets. In Liquid
 * Glass mode, renders a crisp diagonal specular glass bevel rim.
 */
@Composable
fun quietLiquidPopupBorder(
    isDark: Boolean,
    fallback: Color,
    enabled: Boolean = LocalQuietGlassEnabled.current,
    isLargeArea: Boolean = true,
    isPopup: Boolean = false,
): BorderStroke {
    if (!enabled || !LocalQuietGlassLiquid.current) {
        return BorderStroke(1.dp, quietGlassBorderColor(isDark = isDark, fallback = fallback, enabled = enabled))
    }
    val styleConfig = LocalQuietGlassConfig.current
    val highlight =
        when {
            isPopup -> styleConfig.liquidPopupHighlight.coerceIn(0.25f, 1.5f)
            isLargeArea -> styleConfig.liquidLargeHighlight.coerceIn(0.25f, 1.5f)
            else -> styleConfig.liquidHighlight.coerceIn(0.25f, 1.5f)
        }
    val strength = highlight * 1.15f
    val rimTop = (if (isDark) 0.34f else 0.78f) * strength
    val rimMid = (if (isDark) 0.12f else 0.28f) * strength
    val rimBottom = (if (isDark) 0.24f else 0.56f) * strength
    return BorderStroke(
        width = 1.25.dp,
        brush = diagonalGlassRimBrush(topAlpha = rimTop, midAlpha = rimMid, bottomAlpha = rimBottom),
    )
}

/**
 * Adds a subtle diagonal specular gloss sheen to separate-window Liquid Glass popups, menus,
 * dialogs, and modal sheets.
 */
@Composable
fun Modifier.quietLiquidPopupSheen(
    isDark: Boolean,
    shape: Shape,
    enabled: Boolean = LocalQuietGlassEnabled.current,
): Modifier {
    if (!enabled || !LocalQuietGlassLiquid.current) return this
    val topAlpha = if (isDark) 0.13f else 0.30f
    val midAlpha = if (isDark) 0.03f else 0.08f
    return this.background(
        brush =
            Brush.linearGradient(
                colorStops =
                    arrayOf(
                        0.0f to Color.White.copy(alpha = topAlpha),
                        0.45f to Color.White.copy(alpha = midAlpha),
                        1.0f to Color.Transparent,
                    ),
                start = Offset.Zero,
                end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            ),
        shape = shape,
    )
}

/**
 * Applies an iOS 26–style clear refractive Liquid Glass active lens to an interactive control thumb,
 * sliding segmented pill, or gesture handle while [active] is true. Uses real Vitro shader refraction
 * when a live [LocalQuietGlassBackdrop] is available, and falls back to a crisp translucent specular
 * droplet rim on screens without a captured backdrop.
 */
@Composable
fun Modifier.quietLiquidGlassActiveLens(
    active: Boolean,
    shape: CornerBasedShape,
    chrome: QuietChromeTokens,
    lensBackdrop: QuietGlassLensBackdropState? = null,
    maxRefractionHeightDp: Float = 20f,
    maxRefractionAmountDp: Float = 36f,
    expandProgress: Float = 1f,
): Modifier =
    quietLiquidGlassActiveLens(
        active = active,
        shape = shape,
        isDark = chrome.isDark,
        lensBackdrop = lensBackdrop,
        maxRefractionHeightDp = maxRefractionHeightDp,
        maxRefractionAmountDp = maxRefractionAmountDp,
        expandProgress = expandProgress,
    )

@Composable
fun Modifier.quietLiquidGlassActiveLens(
    active: Boolean,
    shape: CornerBasedShape,
    isDark: Boolean,
    lensBackdrop: QuietGlassLensBackdropState? = null,
    maxRefractionHeightDp: Float = 20f,
    maxRefractionAmountDp: Float = 36f,
    expandProgress: Float = 1f,
): Modifier {
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
    val expand = if (policy.reduceMotion || envFrozen) 0f else expandProgress.coerceIn(0f, 1f)
    if (!active || expand <= 0.01f) return this
    val outerBackdrop = LocalQuietGlassBackdrop.current
    // Same HWUI RenderNode cycle guard: when a dedicated lensBackdrop is supplied, never fall back
    // to outerBackdrop while lensBackdrop.isCapturing is still false on frame 1.
    val effectiveVitroBackdrop =
        if (lensBackdrop != null) {
            lensBackdrop.takeIf { it.isCapturing }?.vitroBackdrop
        } else {
            outerBackdrop?.takeIf { it.isCapturingVitro }?.vitroBackdrop
        }
    val styleConfig = LocalQuietGlassConfig.current
    val rimBrush =
        diagonalGlassRimBrush(
            topAlpha = (if (isDark) 0.42f else 0.90f) * expand,
            midAlpha = (if (isDark) 0.14f else 0.34f) * expand,
            bottomAlpha = (if (isDark) 0.30f else 0.66f) * expand,
        )
    if (effectiveVitroBackdrop != null && policy.allowLiveRefraction) {
        QuietGlassDiagnostics.recordLensPass()
        val glassState = rememberGlassEffectState()
        val glassAppearance = if (isDark) GlassAppearance.Dark else GlassAppearance.Light
        val effHeightDp = (styleConfig.liquidLensRefractionHeightDp.coerceIn(0f, maxRefractionHeightDp) * expand)
        val effAmountDp = ((styleConfig.liquidLensRefraction * 60f).coerceIn(0f, maxRefractionAmountDp) * expand)
        val effDispersion = (styleConfig.liquidLensDispersion * 0.65f * expand).coerceIn(0f, 0.65f)
        val effHighlight = (styleConfig.liquidLensHighlight * 0.75f * expand).coerceIn(0f, 1.15f)
        val lensGlass =
            remember(effHeightDp, effAmountDp, effDispersion, effHighlight, glassAppearance) {
                Glass.Clear.copy(
                    blurRadius = 0.dp,
                    refractionHeight = effHeightDp.dp,
                    refractionAmount = effAmountDp.dp,
                    dispersion = effDispersion,
                    dimming = 0f,
                    tint = Color.Unspecified,
                    highlightIntensity = effHighlight,
                    shadowRadius = 0.dp,
                    shadowOpacity = 0f,
                    appearance = glassAppearance,
                )
            }
        return this
            .glassEffect(
                backdrop = effectiveVitroBackdrop,
                glass = lensGlass,
                shape = shape,
                state = glassState,
            ).border(BorderStroke(1.dp, rimBrush), shape)
    }
    val topAlpha = (if (isDark) 0.22f else 0.38f) * expand
    val bottomAlpha = (if (isDark) 0.06f else 0.10f) * expand
    return this
        .clip(shape)
        .background(
            brush =
                Brush.verticalGradient(
                    colors =
                        listOf(
                            Color.White.copy(alpha = topAlpha),
                            Color.White.copy(alpha = bottomAlpha),
                        ),
                ),
            shape = shape,
        ).border(BorderStroke(1.dp, rimBrush), shape)
}

/**
 * Floating crystal-clear Liquid Glass capsule styled with the Active Lens tier (`Glass.Clear`),
 * with live backdrop-adaptive content color so icons and labels stay legible over both bright
 * and dark content scrolling underneath.
 */
@Composable
fun QuietActiveLensGlassSurface(
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    shape: CornerBasedShape = CircleShape,
    alphaScale: Float = 1f,
    shadowElevation: Dp = 10.dp,
    adaptiveContentColor: Boolean = true,
    onAdaptiveContentColorChanged: ((Color) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val clampedAlpha = alphaScale.coerceIn(0f, 1f)
    val backdrop = LocalQuietGlassBackdrop.current
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val styleConfig = LocalQuietGlassConfig.current
    val rimBrush =
        diagonalGlassRimBrush(
            topAlpha = (if (chrome.isDark) 0.44f else 0.90f) * clampedAlpha,
            midAlpha = (if (chrome.isDark) 0.14f else 0.34f) * clampedAlpha,
            bottomAlpha = (if (chrome.isDark) 0.30f else 0.66f) * clampedAlpha,
        )
    val activeVitroBackdrop = backdrop?.takeIf { it.isCapturingVitro }?.vitroBackdrop
    val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
    if (activeVitroBackdrop != null && policy.allowLiveRefraction && !envFrozen && clampedAlpha > 0.01f) {
        QuietGlassDiagnostics.recordLensPass()
        val glassState = rememberGlassEffectState()
        val reduceMotion = policy.reduceMotion
        val effHeightDp = styleConfig.liquidLensRefractionHeightDp.coerceIn(0f, 16f) * clampedAlpha
        val effAmountDp = (styleConfig.liquidLensRefraction * 44f).coerceIn(0f, 36f) * clampedAlpha
        val effDispersion = (styleConfig.liquidLensDispersion * 0.65f * clampedAlpha).coerceIn(0f, 0.65f)
        val effHighlight = (styleConfig.liquidLensHighlight * 0.85f * clampedAlpha).coerceIn(0f, 1.25f)
        val allowAdaptive = adaptiveContentColor && !reduceMotion
        val resolvedAppearance =
            if (allowAdaptive) {
                GlassAppearance.Automatic
            } else if (chrome.isDark) {
                GlassAppearance.Dark
            } else {
                GlassAppearance.Light
            }
        val lensGlass =
            remember(
                effHeightDp,
                effAmountDp,
                effDispersion,
                effHighlight,
                shadowElevation,
                clampedAlpha,
                resolvedAppearance,
            ) {
                Glass.Clear.copy(
                    blurRadius = 0.dp,
                    refractionHeight = effHeightDp.dp,
                    refractionAmount = effAmountDp.dp,
                    dispersion = effDispersion,
                    dimming = 0f,
                    tint = Color.Unspecified,
                    highlightIntensity = effHighlight,
                    shadowRadius = (shadowElevation.value * 1.2f).coerceAtLeast(0f).dp,
                    shadowOpacity = if (shadowElevation > 0.dp) (0.20f * clampedAlpha).coerceIn(0f, 0.30f) else 0f,
                    appearance = resolvedAppearance,
                )
            }
        val rawDarkBackdrop =
            if (allowAdaptive) {
                QuietGlassDiagnostics.recordAdaptiveSample()
                glassState.contentColor.luminance() > 0.5f
            } else {
                chrome.isDark
            }
        var debouncedDarkBackdrop by remember(chrome.isDark) { mutableStateOf(chrome.isDark) }
        LaunchedEffect(rawDarkBackdrop, allowAdaptive) {
            if (!allowAdaptive) {
                debouncedDarkBackdrop = chrome.isDark
            } else if (rawDarkBackdrop != debouncedDarkBackdrop) {
                delay(260L)
                debouncedDarkBackdrop = rawDarkBackdrop
            }
        }
        val resolvedInk by animateColorAsState(
            targetValue = if (debouncedDarkBackdrop) Color(0xFFF6F3EE) else Color(0xFF181614),
            animationSpec = if (reduceMotion) snap() else tween(durationMillis = 260),
            label = "quiet_active_lens_adaptive_ink",
        )
        LaunchedEffect(resolvedInk) {
            onAdaptiveContentColorChanged?.invoke(resolvedInk)
        }
        Box(
            modifier =
                modifier
                    .then(if (clampedAlpha < 0.999f) Modifier.alpha(clampedAlpha) else Modifier)
                    .glassEffect(
                        backdrop = activeVitroBackdrop,
                        glass = lensGlass,
                        shape = shape,
                        state = glassState,
                    ).border(BorderStroke(1.dp, rimBrush), shape),
            propagateMinConstraints = true,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides resolvedInk,
                LocalQuietGlassContentColor provides resolvedInk,
                LocalInsideQuietGlassSurface provides true,
                LocalInsideLiquidGlass provides true,
            ) {
                content()
            }
        }
    } else {
        LaunchedEffect(chrome.ink) {
            onAdaptiveContentColorChanged?.invoke(chrome.ink)
        }
        val topAlpha = (if (chrome.isDark) 0.22f else 0.38f) * clampedAlpha
        val bottomAlpha = (if (chrome.isDark) 0.06f else 0.10f) * clampedAlpha
        Box(
            modifier =
                modifier
                    .clip(shape)
                    .background(
                        brush =
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        Color.White.copy(alpha = topAlpha),
                                        Color.White.copy(alpha = bottomAlpha),
                                    ),
                            ),
                        shape = shape,
                    ).border(BorderStroke(1.dp, rimBrush), shape),
            propagateMinConstraints = true,
        ) {
            content()
        }
    }
}

/**
 * Applies a real Vitro [Glass.Regular] Liquid Glass surface directly against a local
 * [QuietGlassLensBackdropState] (used by in-window floating toolbars like the Reader
 * text-selection toolbar so feature modules don't need a direct Vitro dependency).
 */
@Composable
fun Modifier.quietLiquidGlassLensBackdropPanel(
    backdrop: QuietGlassLensBackdropState,
    shape: CornerBasedShape,
    surfaceColor: Color,
    isDark: Boolean,
    shadowRadius: Dp = 12.dp,
): Modifier {
    val activeVitroBackdrop = backdrop.takeIf { it.isCapturing }?.vitroBackdrop ?: return this.background(surfaceColor, shape)
    val styleConfig = LocalQuietGlassConfig.current
    val glassState = rememberGlassEffectState()
    val glassAppearance = if (isDark) GlassAppearance.Dark else GlassAppearance.Light
    val tintSource = styleConfig.resolveTintColor(isDark = isDark, fallback = surfaceColor)
    val tintAlpha = (1f - styleConfig.liquidTransparency).coerceIn(0f, 0.95f)
    val panelGlass =
        remember(styleConfig, tintSource, tintAlpha, glassAppearance, shadowRadius) {
            Glass.Regular.copy(
                blurRadius = styleConfig.liquidBlurRadiusDp.coerceIn(0f, 36f).dp,
                refractionHeight = styleConfig.liquidRefractionHeightDp.coerceIn(0f, 20f).dp,
                refractionAmount = (styleConfig.liquidRefraction * 28f).coerceIn(0f, 28f).dp,
                dispersion = (styleConfig.liquidDispersion * 0.5f).coerceIn(0f, 0.5f),
                dimming = styleConfig.liquidDimLevel.coerceIn(0f, 0.6f),
                tint = tintSource.copy(alpha = tintAlpha),
                highlightIntensity = styleConfig.liquidHighlight.coerceIn(0f, 1.4f),
                shadowRadius = shadowRadius,
                shadowOpacity = 0.22f,
                appearance = glassAppearance,
            )
        }
    return this.glassEffect(
        backdrop = activeVitroBackdrop,
        glass = panelGlass,
        shape = shape,
        state = glassState,
    )
}

/**
 * Applies a fully clear, zero-blur refractive Vitro [Glass.Clear] Liquid Glass surface against
 * an already-blurred local [QuietGlassLensBackdropState] (used by the Library long-press overlay
 * so cards refract the blurred background with zero extra Gaussian blur).
 */
@Composable
fun Modifier.quietClearLiquidGlassPanel(
    backdrop: QuietGlassLensBackdropState,
    shape: CornerBasedShape,
    isDark: Boolean,
    shadowRadius: Dp = 14.dp,
    highlightScale: Float = 1f,
    dimming: Float = 0f,
): Modifier {
    val activeVitroBackdrop = backdrop.takeIf { it.isCapturing }?.vitroBackdrop
    val styleConfig = LocalQuietGlassConfig.current
    val rimBrush =
        remember(isDark, highlightScale) {
            if (isDark) {
                diagonalGlassRimBrush(
                    topAlpha = (0.34f * highlightScale).coerceIn(0f, 0.65f),
                    midAlpha = (0.10f * highlightScale).coerceIn(0f, 0.30f),
                    bottomAlpha = (0.22f * highlightScale).coerceIn(0f, 0.50f),
                )
            } else {
                diagonalGlassRimBrush(
                    topAlpha = (0.62f * highlightScale).coerceIn(0f, 0.82f),
                    midAlpha = (0.20f * highlightScale).coerceIn(0f, 0.42f),
                    bottomAlpha = (0.38f * highlightScale).coerceIn(0f, 0.60f),
                )
            }
        }
    val glossBrush =
        remember(isDark) {
            Brush.verticalGradient(
                colorStops =
                    arrayOf(
                        0.0f to Color.White.copy(alpha = if (isDark) 0.06f else 0.14f),
                        0.28f to Color.White.copy(alpha = if (isDark) 0.015f else 0.03f),
                        0.72f to Color.Transparent,
                        1.0f to Color.White.copy(alpha = if (isDark) 0.03f else 0.06f),
                    ),
            )
        }
    if (activeVitroBackdrop == null) {
        return this
            .background(glossBrush, shape)
            .border(BorderStroke(1.dp, rimBrush), shape)
    }
    val glassState = rememberGlassEffectState()
    val glassAppearance = if (isDark) GlassAppearance.Dark else GlassAppearance.Light
    val refractionHeightDp = styleConfig.liquidLargeRefractionHeightDp.coerceIn(12f, 24f)
    val refractionNorm = styleConfig.liquidLargeRefraction.coerceIn(0.45f, 1f)
    val dispersionNorm = styleConfig.liquidLargeDispersion.coerceIn(0.08f, 0.6f)
    val highlightBase = (styleConfig.liquidLargeHighlight * highlightScale).coerceIn(0.28f, 0.72f)
    val clampedDimming = dimming.coerceIn(0f, 0.85f)
    val panelGlass =
        remember(
            refractionHeightDp,
            refractionNorm,
            dispersionNorm,
            highlightBase,
            clampedDimming,
            glassAppearance,
            shadowRadius,
        ) {
            Glass.Clear.copy(
                blurRadius = 0.dp,
                refractionHeight = refractionHeightDp.dp,
                refractionAmount = (refractionNorm * 40f).coerceIn(16f, 40f).dp,
                dispersion = (dispersionNorm * 0.45f).coerceIn(0.03f, 0.45f),
                dimming = clampedDimming,
                tint = Color.Unspecified,
                highlightIntensity = highlightBase,
                shadowRadius = shadowRadius,
                shadowOpacity = if (shadowRadius > 0.dp) 0.22f else 0f,
                appearance = glassAppearance,
            )
        }
    return this
        .glassEffect(
            backdrop = activeVitroBackdrop,
            glass = panelGlass,
            shape = shape,
            state = glassState,
        ).background(glossBrush, shape)
        .border(BorderStroke(1.dp, rimBrush), shape)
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
