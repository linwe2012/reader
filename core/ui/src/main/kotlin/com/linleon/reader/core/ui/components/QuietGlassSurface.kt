package com.linleon.reader.core.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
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
import com.linleon.reader.model.LiquidGlassVariant
import io.github.itshedimisawi.vitro.Glass
import io.github.itshedimisawi.vitro.GlassAppearance
import io.github.itshedimisawi.vitro.GlassBackdrop
import io.github.itshedimisawi.vitro.LocalGlassDarkTheme
import io.github.itshedimisawi.vitro.glassBackdrop
import io.github.itshedimisawi.vitro.glassEffect
import io.github.itshedimisawi.vitro.rememberGlassBackdrop
import io.github.itshedimisawi.vitro.rememberGlassEffectState
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.exp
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

/** Unified Phase 1 Liquid Glass optical recipe shared across all Liquid Glass surfaces. */
@Immutable
data class QuietLiquidGlassRecipe(
    val variant: LiquidGlassVariant,
    val isDark: Boolean,
    val transmission: Float,
    val saturation: Float,
    val blurRadius: Dp,
    val neutralAnchor: Color,
    val innerHighlightWidth: Dp,
    val innerHighlightAlpha: Float,
    val maxRefractionDp: Float,
    val dispersion: Float,
    val contentInk: Color,
    val selectionFillColor: Color,
) {
    val colorMatrixValues: FloatArray
        get() = buildQuietLiquidGlassColorMatrix(this)
}

/** Resolves the single authoritative Liquid Glass recipe for [variant] and theme polarity [isDark]. */
fun resolveQuietLiquidGlassRecipe(
    variant: LiquidGlassVariant,
    isDark: Boolean,
): QuietLiquidGlassRecipe {
    val transmission = if (variant == LiquidGlassVariant.CLEAR) 0.32f else 0.18f
    val saturation = if (variant == LiquidGlassVariant.CLEAR) 0.42f else 0.32f
    val blurRadius = if (variant == LiquidGlassVariant.CLEAR) 14.dp else 22.dp
    val neutralAnchor = if (isDark) Color(0xFF20242A) else Color(0xFFF5F5F7)
    val contentInk = if (isDark) Color(0xFFF6F3EE) else Color(0xFF181614)
    val selectionFillColor =
        if (isDark) {
            Color(0xFFF6F3EE).copy(alpha = 0.10f)
        } else {
            Color(0xFF181614).copy(alpha = 0.07f)
        }
    return QuietLiquidGlassRecipe(
        variant = variant,
        isDark = isDark,
        transmission = transmission,
        saturation = saturation,
        blurRadius = blurRadius,
        neutralAnchor = neutralAnchor,
        innerHighlightWidth = 1.dp,
        innerHighlightAlpha = 0.12f,
        maxRefractionDp = 4f,
        dispersion = 0f,
        contentInk = contentInk,
        selectionFillColor = selectionFillColor,
    )
}

/** Builds the 4x5 sRGB ColorMatrix implementing `interior = (1 - t) * N + t * (Y + s * (B - Y))`. */
fun buildQuietLiquidGlassColorMatrix(recipe: QuietLiquidGlassRecipe): FloatArray {
    val t = recipe.transmission
    val s = recipe.saturation
    val invS = 1f - s
    val invT = 1f - t
    val nR = recipe.neutralAnchor.red * 255f
    val nG = recipe.neutralAnchor.green * 255f
    val nB = recipe.neutralAnchor.blue * 255f
    return floatArrayOf(
        t * (invS * 0.2126f + s),
        t * invS * 0.7152f,
        t * invS * 0.0722f,
        0f,
        invT * nR,
        t * invS * 0.2126f,
        t * (invS * 0.7152f + s),
        t * invS * 0.0722f,
        0f,
        invT * nG,
        t * invS * 0.2126f,
        t * invS * 0.7152f,
        t * (invS * 0.0722f + s),
        0f,
        invT * nB,
        0f,
        0f,
        0f,
        1f,
        0f,
    )
}

/** Evaluates the exact Liquid Glass backdrop normalization formula on a single sRGB [backdrop] color. */
fun normalizeQuietLiquidGlassBackdrop(
    backdrop: Color,
    recipe: QuietLiquidGlassRecipe,
): Color {
    val y = 0.2126f * backdrop.red + 0.7152f * backdrop.green + 0.0722f * backdrop.blue
    val mutedR = y + recipe.saturation * (backdrop.red - y)
    val mutedG = y + recipe.saturation * (backdrop.green - y)
    val mutedB = y + recipe.saturation * (backdrop.blue - y)
    val invT = 1f - recipe.transmission
    val r = (invT * recipe.neutralAnchor.red + recipe.transmission * mutedR).coerceIn(0f, 1f)
    val g = (invT * recipe.neutralAnchor.green + recipe.transmission * mutedG).coerceIn(0f, 1f)
    val b = (invT * recipe.neutralAnchor.blue + recipe.transmission * mutedB).coerceIn(0f, 1f)
    return Color(red = r, green = g, blue = b, alpha = 1f)
}

/** Optional full-root backdrop bitmap injected by host Compose/Robolectric tests for exact blur + ColorMatrix compositing. */
val LocalQuietGlassTestBackdropBitmap = compositionLocalOf<Bitmap?> { null }

/** Per-mode Frosted and Liquid Glass appearance configuration provided at the app root. */
@Immutable
data class QuietGlassStyleConfig(
    val liquidVariant: LiquidGlassVariant = LiquidGlassVariant.REGULAR,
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
        val activeVitro = enabled && captureVitro && !isFrozen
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
    useThemeAppearance: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val effectiveTier =
        tier ?: if (isTextOverlay) QuietGlassTier.LARGE_AREA else QuietGlassTier.REGULAR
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
    } else if (liquidGlass) {
        val styleConfig = LocalQuietGlassConfig.current
        val recipe =
            remember(styleConfig.liquidVariant, chrome.isDark) { resolveQuietLiquidGlassRecipe(styleConfig.liquidVariant, chrome.isDark) }
        val density = LocalDensity.current
        val testBackdrop = LocalQuietGlassTestBackdropBitmap.current
        val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
        val activeVitroBackdrop = backdrop?.takeIf { it.isCapturingVitro }?.vitroBackdrop
        val frostedSourceLayer = backdrop?.takeIf { it.isCapturingFrosted }?.layer
        val cornerShape = shape as? CornerBasedShape ?: RoundedCornerShape(0.dp)
        val effectiveShadow = shadowElevation * alphaScale
        val blurRadiusPx = remember(recipe.blurRadius, density) { with(density) { recipe.blurRadius.toPx() } }
        val highlightHeightPx =
            remember(recipe.innerHighlightWidth, density) { with(density) { recipe.innerHighlightWidth.toPx().coerceAtLeast(1f) } }
        val highlightTopColor = Color.White.copy(alpha = (recipe.innerHighlightAlpha * alphaScale).coerceIn(0f, 1f))
        val matrixValues = remember(recipe) { recipe.colorMatrixValues }
        val colorFilter = remember(matrixValues) { ColorFilter.colorMatrix(ColorMatrix(matrixValues)) }

        Box(
            modifier =
                modifier
                    .then(if (effectiveShadow > 0.dp) Modifier.shadow(effectiveShadow, shape, clip = false) else Modifier)
                    .then(if (alphaScale < 0.999f) Modifier.alpha(alphaScale) else Modifier),
            propagateMinConstraints = true,
        ) {
            if (testBackdrop != null) {
                var myOriginInRoot by remember { mutableStateOf(Offset.Zero) }
                var surfaceSizePx by remember { mutableStateOf(IntSize.Zero) }
                val blurredCrop =
                    remember(testBackdrop, myOriginInRoot, surfaceSizePx, blurRadiusPx) {
                        if (surfaceSizePx.width > 0 && surfaceSizePx.height > 0) {
                            blurAndCropTestBackdrop(
                                source = testBackdrop,
                                leftPx = myOriginInRoot.x.roundToInt(),
                                topPx = myOriginInRoot.y.roundToInt(),
                                widthPx = surfaceSizePx.width,
                                heightPx = surfaceSizePx.height,
                                blurRadiusPx = blurRadiusPx,
                            ).asImageBitmap()
                        } else {
                            null
                        }
                    }
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .onGloballyPositioned { myOriginInRoot = it.positionInRoot() }
                            .onSizeChanged { surfaceSizePx = it }
                            .clip(shape)
                            .drawBehind {
                                if (blurredCrop != null) {
                                    drawImage(image = blurredCrop, colorFilter = colorFilter)
                                } else {
                                    drawRect(color = recipe.neutralAnchor.copy(alpha = (1f - recipe.transmission).coerceIn(0f, 1f)))
                                }
                                drawRect(
                                    brush =
                                        Brush.verticalGradient(
                                            colors = listOf(highlightTopColor, Color.Transparent),
                                            startY = 0f,
                                            endY = highlightHeightPx,
                                        ),
                                    size = Size(size.width, highlightHeightPx),
                                )
                            },
                )
            } else if (activeVitroBackdrop != null && policy.allowLiveRefraction && !envFrozen) {
                var surfaceSizePx by remember { mutableStateOf(IntSize.Zero) }
                val isClearRegular = styleConfig.liquidVariant == LiquidGlassVariant.CLEAR && effectiveTier == QuietGlassTier.REGULAR
                CompositionLocalProvider(LocalGlassDarkTheme provides chrome.isDark) {
                    val glassState = rememberGlassEffectState()
                    val baseDim =
                        when {
                            backdropDimAlpha > 0.001f -> backdropDimAlpha
                            effectiveTier == QuietGlassTier.POPUP -> styleConfig.liquidPopupDimLevel
                            effectiveTier == QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeDimLevel
                            else -> styleConfig.liquidDimLevel
                        }
                    val effectiveDimAlpha = (baseDim * if (isClearRegular) 0.55f else 1f).coerceIn(0f, 0.85f) * alphaScale
                    val clampedSheen = sheenStrength.coerceIn(0f, 1.8f)
                    val rawBlurDp =
                        if (blurRadius == DEFAULT_GLASS_BLUR_RADIUS) {
                            when (effectiveTier) {
                                QuietGlassTier.POPUP -> styleConfig.liquidPopupBlurRadiusDp
                                QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeBlurRadiusDp
                                QuietGlassTier.REGULAR -> styleConfig.liquidBlurRadiusDp
                            }
                        } else {
                            (blurRadius.value * 0.35f).coerceIn(0f, 40f)
                        }
                    val baseBlurDp = (rawBlurDp * if (isClearRegular) 0.60f else 1f).coerceIn(0f, 40f)
                    val tintSource =
                        when (effectiveTier) {
                            QuietGlassTier.POPUP -> styleConfig.resolvePopupTintColor(chrome.isDark)
                            else -> styleConfig.resolveTintColor(isDark = chrome.isDark, fallback = color)
                        }
                    val rawTintAlpha =
                        when {
                            lightAlpha != DEFAULT_LIGHT_GLASS_ALPHA || darkAlpha != DEFAULT_DARK_GLASS_ALPHA -> {
                                val raw = if (chrome.isDark) darkAlpha else lightAlpha
                                if (isTextOverlay) {
                                    raw.coerceIn(0.12f, 0.90f) * alphaScale
                                } else {
                                    (raw * 0.66f).coerceIn(0.24f, 0.74f) * alphaScale
                                }
                            }
                            effectiveTier == QuietGlassTier.POPUP ->
                                styleConfig.liquidPopupTintStrength.coerceIn(0f, 0.95f) * alphaScale
                            effectiveTier == QuietGlassTier.LARGE_AREA ->
                                (1f - styleConfig.liquidLargeTransparency).coerceIn(0f, 0.95f) * alphaScale
                            else ->
                                (1f - styleConfig.liquidTransparency).coerceIn(0f, 0.95f) * alphaScale
                        }
                    val glassTintAlpha = (rawTintAlpha * if (isClearRegular) 0.55f else 1f).coerceIn(0f, 0.95f)
                    val rawRefractionHeightDp =
                        when (effectiveTier) {
                            QuietGlassTier.POPUP -> styleConfig.liquidPopupRefractionHeightDp
                            QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeRefractionHeightDp
                            QuietGlassTier.REGULAR -> styleConfig.liquidRefractionHeightDp
                        }.coerceIn(0f, 32f)
                    val refractionNorm =
                        when (effectiveTier) {
                            QuietGlassTier.POPUP -> styleConfig.liquidPopupRefraction
                            QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeRefraction
                            QuietGlassTier.REGULAR -> styleConfig.liquidRefraction
                        }.coerceIn(0f, 1f)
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
                    val dispersionNorm =
                        when (effectiveTier) {
                            QuietGlassTier.POPUP -> styleConfig.liquidPopupDispersion
                            QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeDispersion
                            QuietGlassTier.REGULAR -> styleConfig.liquidDispersion
                        }.coerceIn(0f, 1f)
                    val highlightBase =
                        when (effectiveTier) {
                            QuietGlassTier.POPUP -> styleConfig.liquidPopupHighlight
                            QuietGlassTier.LARGE_AREA -> styleConfig.liquidLargeHighlight
                            QuietGlassTier.REGULAR -> styleConfig.liquidHighlight
                        }.coerceIn(0f, 1.5f)
                    val reduceMotion = policy.reduceMotion
                    val lockThemePolarity =
                        useThemeAppearance ||
                            effectiveTier == QuietGlassTier.LARGE_AREA ||
                            effectiveTier == QuietGlassTier.POPUP ||
                            reduceMotion
                    val resolvedAppearance =
                        if (lockThemePolarity) {
                            if (chrome.isDark) GlassAppearance.Dark else GlassAppearance.Light
                        } else {
                            GlassAppearance.Automatic
                        }
                    val baseGlassPreset = if (isClearRegular) Glass.Clear else Glass.Regular
                    val glassConfig =
                        remember(
                            baseGlassPreset,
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
                            baseGlassPreset.copy(
                                blurRadius = baseBlurDp.dp,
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
                            Modifier
                                .matchParentSize()
                                .onSizeChanged { surfaceSizePx = it }
                                .glassEffect(
                                    backdrop = activeVitroBackdrop,
                                    glass = glassConfig,
                                    shape = cornerShape,
                                    state = glassState,
                                ),
                    )
                    CompositionLocalProvider(
                        LocalContentColor provides adaptiveContentColor,
                        LocalQuietGlassContentColor provides adaptiveContentColor,
                        LocalInsideQuietGlassSurface provides true,
                        LocalInsideLiquidGlass provides true,
                    ) {
                        content()
                    }
                }
            } else {
                val blurLayer =
                    if (policy.allowLiveBlur && frostedSourceLayer != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        rememberGraphicsLayer()
                    } else {
                        null
                    }
                var myOriginInRoot by remember { mutableStateOf(Offset.Zero) }
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .onGloballyPositioned { myOriginInRoot = it.positionInRoot() }
                            .clip(shape)
                            .drawBehind {
                                if (
                                    policy.allowLiveBlur &&
                                    backdrop != null &&
                                    frostedSourceLayer != null &&
                                    blurLayer != null &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    size.width >= 1f &&
                                    size.height >= 1f &&
                                    frostedSourceLayer.size != IntSize.Zero
                                ) {
                                    val dx = -(myOriginInRoot.x - backdrop.originInRoot.x)
                                    val dy = -(myOriginInRoot.y - backdrop.originInRoot.y)
                                    val colorFx = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrixValues))
                                    val chainedFx =
                                        if (blurRadiusPx > 0.5f) {
                                            RenderEffect.createChainEffect(
                                                colorFx,
                                                RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP),
                                            )
                                        } else {
                                            colorFx
                                        }
                                    blurLayer.clip = true
                                    blurLayer.renderEffect = chainedFx.asComposeRenderEffect()
                                    blurLayer.record(
                                        size = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
                                    ) {
                                        translate(left = dx, top = dy) {
                                            drawLayer(frostedSourceLayer)
                                        }
                                    }
                                    drawLayer(blurLayer)
                                } else {
                                    drawRect(color = recipe.neutralAnchor.copy(alpha = (1f - recipe.transmission).coerceIn(0f, 1f)))
                                }
                                drawRect(
                                    brush =
                                        Brush.verticalGradient(
                                            colors = listOf(highlightTopColor, Color.Transparent),
                                            startY = 0f,
                                            endY = highlightHeightPx,
                                        ),
                                    size = Size(size.width, highlightHeightPx),
                                )
                            },
                )
                CompositionLocalProvider(
                    LocalContentColor provides recipe.contentInk,
                    LocalQuietGlassContentColor provides recipe.contentInk,
                    LocalInsideQuietGlassSurface provides true,
                    LocalInsideLiquidGlass provides true,
                ) {
                    content()
                }
            }
            if (testBackdrop != null) {
                CompositionLocalProvider(
                    LocalContentColor provides recipe.contentInk,
                    LocalQuietGlassContentColor provides recipe.contentInk,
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
    // When a dedicated local lensBackdrop is supplied, never fall back to the outer screen
    // backdrop before lensBackdrop.isCapturing commits — sampling an ancestor RenderNode
    // creates a recursive HWUI RenderNode cycle.
    val effectiveVitroBackdrop =
        if (lensBackdrop != null) {
            lensBackdrop.takeIf { it.isCapturing }?.vitroBackdrop
        } else {
            backdrop?.takeIf { it.isCapturingVitro }?.vitroBackdrop
        }
    val styleConfig = LocalQuietGlassConfig.current
    if (glassEnabled && liquidGlass && effectiveVitroBackdrop != null && policy.allowLiveRefraction && expand > 0.01f) {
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
    } else {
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
        val restBorder =
            if (isBackdropDark) {
                Color.White.copy(alpha = 0.16f)
            } else {
                Color.Black.copy(alpha = 0.08f)
            }
        Box(
            modifier =
                modifier
                    .clip(CircleShape)
                    .background(restFill)
                    .border(0.5.dp, restBorder, CircleShape),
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
 * sheets. In Liquid Glass mode, uses the configured Modals / Large Area (or Regular) transparency
 * and dimness so the live blurred backdrop reads clearly through the glass.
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
    val alpha = (tintStrength + dimLevel * 0.25f).coerceIn(0.32f, 0.92f)
    return baseSurface.copy(alpha = alpha)
}

/**
 * Resolves the border stroke for separate-window popups, menus, dialogs, and sheets. In Liquid
 * Glass mode, renders a specular rim scaled by the active tier's highlight setting.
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
            isPopup -> styleConfig.liquidPopupHighlight
            isLargeArea -> styleConfig.liquidLargeHighlight
            else -> styleConfig.liquidHighlight
        }.coerceIn(0f, 1.5f)
    val topAlpha = ((if (isDark) 0.34f else 0.72f) * highlight).coerceIn(0.06f, 0.90f)
    val midAlpha = ((if (isDark) 0.10f else 0.24f) * highlight).coerceIn(0.02f, 0.45f)
    val bottomAlpha = ((if (isDark) 0.20f else 0.44f) * highlight).coerceIn(0.04f, 0.65f)
    return BorderStroke(1.dp, diagonalGlassRimBrush(topAlpha, midAlpha, bottomAlpha))
}

/**
 * Adds a subtle top-edge specular Liquid Glass highlight to separate-window popups, menus,
 * dialogs, and modal sheets.
 */
@Composable
fun Modifier.quietLiquidPopupSheen(
    isDark: Boolean,
    shape: Shape,
    enabled: Boolean = LocalQuietGlassEnabled.current,
): Modifier {
    if (!enabled || !LocalQuietGlassLiquid.current) return this
    val styleConfig = LocalQuietGlassConfig.current
    val highlight = styleConfig.liquidLargeHighlight.coerceIn(0f, 1.5f)
    val topAlpha = ((if (isDark) 0.12f else 0.30f) * highlight).coerceIn(0.02f, 0.45f)
    return this.background(
        brush =
            Brush.verticalGradient(
                colorStops =
                    arrayOf(
                        0.0f to Color.White.copy(alpha = topAlpha),
                        0.16f to Color.Transparent,
                        1.0f to Color.Transparent,
                    ),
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
    // When a dedicated local lensBackdrop is supplied, never fall back to the outer screen
    // backdrop before lensBackdrop.isCapturing commits — sampling an ancestor RenderNode
    // creates a recursive HWUI RenderNode cycle (RenderThread SIGSEGV).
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

private fun blurAndCropTestBackdrop(
    source: Bitmap,
    leftPx: Int,
    topPx: Int,
    widthPx: Int,
    heightPx: Int,
    blurRadiusPx: Float,
): Bitmap {
    val w = widthPx.coerceAtLeast(1)
    val h = heightPx.coerceAtLeast(1)
    val srcW = source.width.coerceAtLeast(1)
    val srcH = source.height.coerceAtLeast(1)
    val sigma = (blurRadiusPx / 2f).coerceAtLeast(0.5f)
    val radius = if (blurRadiusPx > 0.5f) ceil(2.5f * sigma).toInt().coerceIn(1, 64) else 0
    val padW = w + radius * 2
    val padH = h + radius * 2
    val raw = IntArray(padW * padH)
    for (y in 0 until padH) {
        val sy = (topPx - radius + y).coerceIn(0, srcH - 1)
        val rowOff = y * padW
        for (x in 0 until padW) {
            val sx = (leftPx - radius + x).coerceIn(0, srcW - 1)
            raw[rowOff + x] = source.getPixel(sx, sy)
        }
    }
    if (radius == 0) {
        return Bitmap.createBitmap(raw, w, h, Bitmap.Config.ARGB_8888)
    }
    val kernelSize = radius * 2 + 1
    val kernel = FloatArray(kernelSize)
    var sum = 0f
    val twoSigmaSq = 2f * sigma * sigma
    for (i in -radius..radius) {
        val v = exp(-(i * i) / twoSigmaSq)
        kernel[i + radius] = v
        sum += v
    }
    for (i in kernel.indices) kernel[i] /= sum

    val tmpR = FloatArray(w * padH)
    val tmpG = FloatArray(w * padH)
    val tmpB = FloatArray(w * padH)
    for (y in 0 until padH) {
        val srcRow = y * padW
        val dstRow = y * w
        for (x in 0 until w) {
            var r = 0f
            var g = 0f
            var b = 0f
            val cx = x + radius
            for (k in -radius..radius) {
                val px = raw[srcRow + cx + k]
                val weight = kernel[k + radius]
                r += ((px ushr 16) and 0xFF) * weight
                g += ((px ushr 8) and 0xFF) * weight
                b += (px and 0xFF) * weight
            }
            tmpR[dstRow + x] = r
            tmpG[dstRow + x] = g
            tmpB[dstRow + x] = b
        }
    }
    val out = IntArray(w * h)
    for (y in 0 until h) {
        val cy = y + radius
        val dstRow = y * w
        for (x in 0 until w) {
            var r = 0f
            var g = 0f
            var b = 0f
            for (k in -radius..radius) {
                val idx = (cy + k) * w + x
                val weight = kernel[k + radius]
                r += tmpR[idx] * weight
                g += tmpG[idx] * weight
                b += tmpB[idx] * weight
            }
            val ri = r.roundToInt().coerceIn(0, 255)
            val gi = g.roundToInt().coerceIn(0, 255)
            val bi = b.roundToInt().coerceIn(0, 255)
            out[dstRow + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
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
