package com.linleon.reader.core.ui.components

import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

/** High-level material mode selected for a surface or scope. */
enum class QuietGlassStyleMode {
    SOLID,
    FROSTED,
    LIQUID,
}

/** Concrete rendering path selected by the pure glass policy resolver. */
enum class QuietGlassEffectivePath {
    SOLID,
    FROSTED_LAYER,
    WINDOW_BLUR,
    VITRO_LIQUID,
}

/** Host container kind that determines which backdrop mechanisms are valid. */
enum class QuietGlassHostKind {
    COMPOSE_SCENE,
    SAME_WINDOW_OVERLAY,
    DIALOG_WINDOW,
    ANDROID_VIEW_SURFACE,
}

/** Declarative request submitted by a glass consumer to resolve its rendering path and demand. */
@Immutable
data class QuietGlassConsumerRequest(
    val role: QuietMaterialRole,
    val style: QuietGlassStyleMode,
    val hostKind: QuietGlassHostKind = QuietGlassHostKind.COMPOSE_SCENE,
    val visible: Boolean = true,
    val interactiveLens: Boolean = false,
    val transitionFrozen: Boolean = false,
)

/** Device and accessibility capability snapshot used by [resolveQuietGlassDecision]. */
@Immutable
data class QuietGlassCapability(
    val apiLevel: Int,
    val allowBackdropEffects: Boolean,
    val allowLiveBlur: Boolean,
    val allowLiveRefraction: Boolean,
    val reduceMotion: Boolean,
    val highContrast: Boolean,
    val powerSaveMode: Boolean,
)

/** Pure, deterministic output of [resolveQuietGlassDecision]. */
@Immutable
data class QuietGlassDecision(
    val effectivePath: QuietGlassEffectivePath,
    val needsVitroCapture: Boolean,
    val needsFrostedCapture: Boolean,
    val needsWindowBlur: Boolean,
    val allowActiveLens: Boolean,
    val allowAdaptiveTint: Boolean,
    val freezeSampling: Boolean,
)

/** Aggregated backdrop and lens demand for a glass scene scope. */
@Immutable
data class QuietGlassSceneDemand(
    val needsVitroCapture: Boolean = false,
    val needsFrostedCapture: Boolean = false,
    val needsWindowBlur: Boolean = false,
    val hasActiveLens: Boolean = false,
    val transitionFrozen: Boolean = false,
)

/**
 * Rim-bounded refraction geometry computed from a surface's measured short side and corner radius.
 * Keeps rim refraction crisp on small pills and bars while keeping the interior of large menus
 * and panels optically quiet.
 */
@Immutable
data class QuietGlassGeometry(
    val sizeFactor: Float,
    val refractionHeightDp: Float,
    val refractionAmountDp: Float,
    val edgeBandFraction: Float,
)

private const val GEOMETRY_SHORT_SIDE_MIN_DP = 56f
private const val GEOMETRY_SHORT_SIDE_MAX_DP = 240f
private const val MIN_WINDOW_BLUR_API = 31

/** Converts the boolean glass flags used by existing call sites into [QuietGlassStyleMode]. */
fun resolveQuietGlassStyleMode(
    glassEnabled: Boolean,
    liquidGlass: Boolean,
): QuietGlassStyleMode =
    when {
        !glassEnabled -> QuietGlassStyleMode.SOLID
        liquidGlass -> QuietGlassStyleMode.LIQUID
        else -> QuietGlassStyleMode.FROSTED
    }

/** Maps a runtime [QuietGlassRuntimePolicy] into a pure [QuietGlassCapability] snapshot. */
fun QuietGlassRuntimePolicy.toQuietGlassCapability(apiLevel: Int = Build.VERSION.SDK_INT): QuietGlassCapability =
    QuietGlassCapability(
        apiLevel = apiLevel,
        allowBackdropEffects = allowBackdropEffects,
        allowLiveBlur = allowLiveBlur,
        allowLiveRefraction = allowLiveRefraction,
        reduceMotion = reduceMotion,
        highContrast = highContrast,
        powerSaveMode = isPowerSave,
    )

/**
 * Pure policy resolver mapping a [QuietGlassConsumerRequest] and [QuietGlassCapability]
 * to a deterministic [QuietGlassDecision].
 *
 * Guarantees:
 * - Solid mode, hidden consumers, and [QuietMaterialRole.CARD_CONTENT] never request backdrop
 *   capture, window blur, active lenses, or adaptive sampling.
 * - Frosted mode never requests Vitro capture, active lenses, or adaptive tinting.
 * - High-contrast, power-saver, or disabled-backdrop capabilities fall back to [QuietGlassEffectivePath.SOLID].
 * - [QuietGlassHostKind.ANDROID_VIEW_SURFACE] never attempts live Vitro refraction or Compose backdrop capture.
 * - [QuietGlassHostKind.DIALOG_WINDOW] uses native [QuietGlassEffectivePath.WINDOW_BLUR] on API 31+ only.
 * - [QuietGlassConsumerRequest.transitionFrozen] halts new capture sampling, lenses, and adaptive updates.
 */
fun resolveQuietGlassDecision(
    request: QuietGlassConsumerRequest,
    capability: QuietGlassCapability,
): QuietGlassDecision {
    val frozen = request.transitionFrozen
    val solidDecision =
        QuietGlassDecision(
            effectivePath = QuietGlassEffectivePath.SOLID,
            needsVitroCapture = false,
            needsFrostedCapture = false,
            needsWindowBlur = false,
            allowActiveLens = false,
            allowAdaptiveTint = false,
            freezeSampling = frozen,
        )
    if (!request.visible || request.style == QuietGlassStyleMode.SOLID || request.role == QuietMaterialRole.CARD_CONTENT) {
        return solidDecision
    }
    if (!capability.allowBackdropEffects || capability.highContrast || capability.powerSaveMode) {
        return solidDecision
    }
    if (request.hostKind == QuietGlassHostKind.ANDROID_VIEW_SURFACE) {
        return solidDecision
    }
    if (request.hostKind == QuietGlassHostKind.DIALOG_WINDOW) {
        val canWindowBlur = capability.allowLiveBlur && capability.apiLevel >= MIN_WINDOW_BLUR_API
        return if (canWindowBlur) {
            QuietGlassDecision(
                effectivePath = QuietGlassEffectivePath.WINDOW_BLUR,
                needsVitroCapture = false,
                needsFrostedCapture = false,
                needsWindowBlur = true,
                allowActiveLens = false,
                allowAdaptiveTint = false,
                freezeSampling = frozen,
            )
        } else {
            solidDecision
        }
    }
    return when (request.style) {
        QuietGlassStyleMode.SOLID -> solidDecision
        QuietGlassStyleMode.FROSTED -> {
            if (capability.allowLiveBlur) {
                QuietGlassDecision(
                    effectivePath = QuietGlassEffectivePath.FROSTED_LAYER,
                    needsVitroCapture = false,
                    needsFrostedCapture = !frozen,
                    needsWindowBlur = false,
                    allowActiveLens = false,
                    allowAdaptiveTint = false,
                    freezeSampling = frozen,
                )
            } else {
                solidDecision
            }
        }
        QuietGlassStyleMode.LIQUID -> {
            when {
                capability.allowLiveRefraction -> {
                    val allowAdaptive =
                        request.role != QuietMaterialRole.FLOATING_MENU &&
                            request.role != QuietMaterialRole.LARGE_PANEL &&
                            request.role != QuietMaterialRole.MODAL_DIALOG &&
                            !capability.reduceMotion &&
                            !frozen
                    QuietGlassDecision(
                        effectivePath = QuietGlassEffectivePath.VITRO_LIQUID,
                        needsVitroCapture = !frozen,
                        needsFrostedCapture = false,
                        needsWindowBlur = false,
                        allowActiveLens = request.interactiveLens && !capability.reduceMotion && !frozen,
                        allowAdaptiveTint = allowAdaptive,
                        freezeSampling = frozen,
                    )
                }
                capability.allowLiveBlur -> {
                    QuietGlassDecision(
                        effectivePath = QuietGlassEffectivePath.FROSTED_LAYER,
                        needsVitroCapture = false,
                        needsFrostedCapture = !frozen,
                        needsWindowBlur = false,
                        allowActiveLens = false,
                        allowAdaptiveTint = false,
                        freezeSampling = frozen,
                    )
                }
                else -> solidDecision
            }
        }
    }
}

/** Combines multiple consumer [QuietGlassDecision]s into a single scene-level demand summary. */
fun combineQuietGlassDemand(decisions: Iterable<QuietGlassDecision>): QuietGlassSceneDemand {
    var needsVitro = false
    var needsFrosted = false
    var needsWindowBlur = false
    var hasActiveLens = false
    var transitionFrozen = false
    for (decision in decisions) {
        if (decision.freezeSampling) transitionFrozen = true
        if (decision.needsVitroCapture) needsVitro = true
        if (decision.needsFrostedCapture) needsFrosted = true
        if (decision.needsWindowBlur) needsWindowBlur = true
        if (decision.allowActiveLens) hasActiveLens = true
    }
    return QuietGlassSceneDemand(
        needsVitroCapture = !transitionFrozen && needsVitro,
        needsFrostedCapture = !transitionFrozen && needsFrosted,
        needsWindowBlur = needsWindowBlur,
        hasActiveLens = !transitionFrozen && hasActiveLens,
        transitionFrozen = transitionFrozen,
    )
}

/**
 * Computes rim-bounded refraction geometry from a surface's [shortSideDp] and [cornerRadiusDp].
 *
 * Normalizes [shortSideDp] between 56dp and 240dp with smoothstep `t * t * (3 - 2 * t)` and bounds
 * refraction height and amount against the actual corner radius and short side so the interior of
 * menus and large panels remains legible and undistorted.
 */
fun computeQuietGlassGeometry(
    shortSideDp: Float,
    cornerRadiusDp: Float,
    requestedRefractionHeightDp: Float,
    requestedRefractionAmountDp: Float,
): QuietGlassGeometry {
    val safeShortSide = shortSideDp.coerceAtLeast(0f)
    val safeCorner = cornerRadiusDp.coerceIn(0f, safeShortSide * 0.5f)
    val rawT =
        ((safeShortSide - GEOMETRY_SHORT_SIDE_MIN_DP) / (GEOMETRY_SHORT_SIDE_MAX_DP - GEOMETRY_SHORT_SIDE_MIN_DP))
            .coerceIn(0f, 1f)
    val sizeFactor = rawT * rawT * (3f - 2f * rawT)

    // Bound the optical rim width by both the corner radius and a conservative fraction of shortSide
    // so larger surfaces (menus, panels) never warp their text-bearing interior.
    val maxHeightByCorner = if (safeCorner > 0f) safeCorner * 0.72f else safeShortSide * 0.12f
    val maxHeightByShortSide = safeShortSide * (0.28f - 0.14f * sizeFactor)
    val heightCap = min(maxHeightByCorner, maxHeightByShortSide).coerceAtLeast(0f)
    val boundedHeight = requestedRefractionHeightDp.coerceIn(0f, heightCap)

    // Gently taper refraction displacement on larger surfaces so edge refraction stays crisp while
    // center pixels stay quiet.
    val amountScale = 1f - 0.35f * sizeFactor
    val maxAmountByGeometry = (heightCap * 2.2f).coerceAtLeast(0f)
    val boundedAmount =
        (requestedRefractionAmountDp.coerceAtLeast(0f) * amountScale)
            .coerceAtMost(maxAmountByGeometry)

    val edgeBandFraction =
        if (safeShortSide > 0f) {
            (boundedHeight / safeShortSide).coerceIn(0f, 0.5f)
        } else {
            0f
        }

    return QuietGlassGeometry(
        sizeFactor = sizeFactor,
        refractionHeightDp = boundedHeight,
        refractionAmountDp = boundedAmount,
        edgeBandFraction = edgeBandFraction,
    )
}

/** Immutable snapshot of [QuietGlassDiagnostics] counters for assertions and debug overlays. */
@Immutable
data class QuietGlassDiagnosticsSnapshot(
    val vitroBackdropAllocations: Int,
    val frostedLayerAllocations: Int,
    val vitroCaptureRecords: Int,
    val frostedCaptureRecords: Int,
    val lensPasses: Int,
    val adaptiveSamples: Int,
    val windowBlurRequests: Int,
)

/**
 * Lightweight debug-oriented instrumentation counters verifying zero-work isolation in Solid and
 * Frosted modes and tracking Liquid Glass backdrop/lens activity.
 */
object QuietGlassDiagnostics {
    @Volatile
    var enabled: Boolean = true

    private val vitroBackdropAllocationsCount = AtomicInteger(0)
    private val frostedLayerAllocationsCount = AtomicInteger(0)
    private val vitroCaptureRecordsCount = AtomicInteger(0)
    private val frostedCaptureRecordsCount = AtomicInteger(0)
    private val lensPassesCount = AtomicInteger(0)
    private val adaptiveSamplesCount = AtomicInteger(0)
    private val windowBlurRequestsCount = AtomicInteger(0)

    val vitroBackdropAllocations: Int
        get() = vitroBackdropAllocationsCount.get()

    val frostedLayerAllocations: Int
        get() = frostedLayerAllocationsCount.get()

    val vitroCaptureRecords: Int
        get() = vitroCaptureRecordsCount.get()

    val frostedCaptureRecords: Int
        get() = frostedCaptureRecordsCount.get()

    val lensPasses: Int
        get() = lensPassesCount.get()

    val adaptiveSamples: Int
        get() = adaptiveSamplesCount.get()

    val windowBlurRequests: Int
        get() = windowBlurRequestsCount.get()

    fun recordVitroBackdropAllocation() {
        if (enabled) vitroBackdropAllocationsCount.incrementAndGet()
    }

    fun recordFrostedLayerAllocation() {
        if (enabled) frostedLayerAllocationsCount.incrementAndGet()
    }

    fun recordVitroCaptureRecord() {
        if (enabled) vitroCaptureRecordsCount.incrementAndGet()
    }

    fun recordFrostedCaptureRecord() {
        if (enabled) frostedCaptureRecordsCount.incrementAndGet()
    }

    fun recordLensPass() {
        if (enabled) lensPassesCount.incrementAndGet()
    }

    fun recordAdaptiveSample() {
        if (enabled) adaptiveSamplesCount.incrementAndGet()
    }

    fun recordWindowBlurRequest() {
        if (enabled) windowBlurRequestsCount.incrementAndGet()
    }

    fun snapshot(): QuietGlassDiagnosticsSnapshot =
        QuietGlassDiagnosticsSnapshot(
            vitroBackdropAllocations = vitroBackdropAllocationsCount.get(),
            frostedLayerAllocations = frostedLayerAllocationsCount.get(),
            vitroCaptureRecords = vitroCaptureRecordsCount.get(),
            frostedCaptureRecords = frostedCaptureRecordsCount.get(),
            lensPasses = lensPassesCount.get(),
            adaptiveSamples = adaptiveSamplesCount.get(),
            windowBlurRequests = windowBlurRequestsCount.get(),
        )

    fun reset() {
        vitroBackdropAllocationsCount.set(0)
        frostedLayerAllocationsCount.set(0)
        vitroCaptureRecordsCount.set(0)
        frostedCaptureRecordsCount.set(0)
        lensPassesCount.set(0)
        adaptiveSamplesCount.set(0)
        windowBlurRequestsCount.set(0)
    }
}

/**
 * Scoped glass environment binding root/window identity, device capability, shared content backdrop,
 * declarative scene demand, and a coarse motion-freeze flag for transitions.
 */
@Stable
class QuietGlassEnvironment(
    val windowKey: Any,
    val capability: QuietGlassCapability,
    val style: QuietGlassStyleMode,
    val contentBackdrop: QuietGlassBackdropState?,
    val demand: QuietGlassSceneDemand = QuietGlassSceneDemand(),
    val isMotionFrozen: Boolean = false,
) {
    /** Returns the shared content backdrop only when it is actively capturing for the requested path. */
    fun activeBackdropFor(windowIdentity: Any): QuietGlassBackdropState? =
        if (windowIdentity == windowKey && !isMotionFrozen) contentBackdrop else null
}

/** Scoped glass environment provided by top-level hosts (MainActivity, LibraryScreen, ReaderScreen). */
val LocalQuietGlassEnvironment = compositionLocalOf<QuietGlassEnvironment?> { null }
