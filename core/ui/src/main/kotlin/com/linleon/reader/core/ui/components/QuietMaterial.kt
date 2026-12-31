package com.linleon.reader.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.linleon.reader.core.ui.theme.QuietChromeTokens

/**
 * Semantic surface hierarchy for Reader. Call sites choose *what* a surface is
 * rather than hand-picking blur radii, refraction caps, window hosts, or alphas.
 */
enum class QuietMaterialRole {
    /** Floating navigation bars, reader HUD bars, and floating selection toolbars. */
    CHROME_BAR,

    /** Interactive morphing thumb, pill, slider lens, or resize handle. */
    ACTIVE_LENS,

    /** Anchored popup/overflow/sort menus. */
    FLOATING_MENU,

    /** Large floating panels, bottom sheets, drawers, and rule/editor modals. */
    LARGE_PANEL,

    /** Centered confirmation, picker, or form dialogs. */
    MODAL_DIALOG,

    /** Grouped cards resting inside an already-framed screen (always flat/opaque). */
    CARD_CONTENT,
}

/** Resolved rendering parameters derived from a [QuietMaterialRole]. */
@Immutable
data class QuietMaterialSpec(
    val isTextOverlay: Boolean,
    val defaultCornerRadius: Dp,
    val shadowElevation: Dp,
    val scrimAlpha: Float,
    val useGlass: Boolean = true,
    val glassTier: QuietGlassTier = QuietGlassTier.REGULAR,
    val lensMaxRefractionHeightDp: Float = 0f,
    val lensMaxRefractionAmountDp: Float = 0f,
)

/** Returns the single authoritative [QuietMaterialSpec] for this semantic [QuietMaterialRole]. */
fun QuietMaterialRole.spec(): QuietMaterialSpec =
    when (this) {
        QuietMaterialRole.CHROME_BAR ->
            QuietMaterialSpec(
                isTextOverlay = false,
                defaultCornerRadius = 24.dp,
                shadowElevation = 12.dp,
                scrimAlpha = 0f,
            )
        QuietMaterialRole.ACTIVE_LENS ->
            QuietMaterialSpec(
                isTextOverlay = false,
                defaultCornerRadius = 999.dp,
                shadowElevation = 4.dp,
                scrimAlpha = 0f,
                lensMaxRefractionHeightDp = 11f,
                lensMaxRefractionAmountDp = 26f,
            )
        QuietMaterialRole.FLOATING_MENU ->
            QuietMaterialSpec(
                isTextOverlay = true,
                defaultCornerRadius = 22.dp,
                shadowElevation = 18.dp,
                scrimAlpha = 0f,
                glassTier = QuietGlassTier.LARGE_AREA,
            )
        QuietMaterialRole.LARGE_PANEL ->
            QuietMaterialSpec(
                isTextOverlay = true,
                defaultCornerRadius = 28.dp,
                shadowElevation = 18.dp,
                scrimAlpha = 0.28f,
                glassTier = QuietGlassTier.LARGE_AREA,
            )
        QuietMaterialRole.MODAL_DIALOG ->
            QuietMaterialSpec(
                isTextOverlay = true,
                defaultCornerRadius = 24.dp,
                shadowElevation = 20.dp,
                scrimAlpha = 0.32f,
                glassTier = QuietGlassTier.POPUP,
            )
        QuietMaterialRole.CARD_CONTENT ->
            QuietMaterialSpec(
                isTextOverlay = false,
                defaultCornerRadius = 16.dp,
                shadowElevation = 0.dp,
                scrimAlpha = 0f,
                useGlass = false,
            )
    }

/**
 * Single semantic surface entry point. Automatically resolves Solid, Frosted, Liquid Glass,
 * and Compatibility Mode degradation from the active theme, [LocalQuietGlassConfig], and
 * [LocalQuietGlassRuntimePolicy] based on [role].
 */
@Composable
fun QuietSurface(
    role: QuietMaterialRole,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(role.spec().defaultCornerRadius),
    color: Color = if (role == QuietMaterialRole.CARD_CONTENT) chrome.groupBg else chrome.surface,
    contentColor: Color = chrome.ink,
    border: BorderStroke? = null,
    shadowElevation: Dp = role.spec().shadowElevation,
    backdropDimAlpha: Float = 0f,
    useThemeAppearance: Boolean = false,
    surfaceAlphaMultiplier: Float = 1f,
    content: @Composable BoxScope.() -> Unit,
) {
    val spec = role.spec()
    if (!spec.useGlass) {
        val alphaScale = surfaceAlphaMultiplier.coerceIn(0f, 1f)
        Surface(
            modifier = modifier,
            shape = shape,
            color = color.copy(alpha = (color.alpha * alphaScale).coerceIn(0f, 1f)),
            contentColor = contentColor,
            border = border,
            shadowElevation = shadowElevation * alphaScale,
            tonalElevation = 0.dp,
        ) {
            Box(propagateMinConstraints = true, content = content)
        }
        return
    }
    QuietGlassSurface(
        chrome = chrome,
        modifier = modifier,
        shape = shape,
        color = color,
        contentColor = contentColor,
        border = border,
        shadowElevation = shadowElevation,
        surfaceAlphaMultiplier = surfaceAlphaMultiplier,
        isTextOverlay = spec.isTextOverlay,
        tier = spec.glassTier,
        backdropDimAlpha = backdropDimAlpha,
        useThemeAppearance = useThemeAppearance,
        content = content,
    )
}

/**
 * Centered semantic modal dialog. When Liquid Glass is enabled over a live in-window
 * [LocalQuietGlassBackdrop] and [LocalQuietPopupOverlay] is mounted, renders directly in the
 * Activity window so Vitro genuinely refracts the underlying screen instead of falling back to
 * a transparent separate Android [Dialog] window.
 */
@Composable
fun QuietModalDialog(
    onDismissRequest: () -> Unit,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    role: QuietMaterialRole = QuietMaterialRole.MODAL_DIALOG,
    shape: CornerBasedShape = RoundedCornerShape(role.spec().defaultCornerRadius),
    maxHeight: Dp = Dp.Unspecified,
    useThemeAppearance: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spec = role.spec()
    val glassEnabled = LocalQuietGlassEnabled.current
    val isLiquid = glassEnabled && LocalQuietGlassLiquid.current
    val backdrop = LocalQuietGlassBackdrop.current
    val overlayState = LocalQuietPopupOverlay.current
    val styleConfig = LocalQuietGlassConfig.current
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val modalId = remember { Any() }

    if (isLiquid && policy.allowLiveRefraction && overlayState != null && backdrop != null && backdrop.isCapturingVitro) {
        LaunchedEffect(
            modalId,
            role,
            shape,
            chrome,
            backdrop,
            styleConfig,
            glassEnabled,
            maxHeight,
            useThemeAppearance,
            onDismissRequest,
            content,
        ) {
            overlayState.upsertModal(
                ActiveQuietModal(
                    id = modalId,
                    role = role,
                    placement = QuietModalPlacement.CENTERED,
                    shape = shape,
                    chrome = chrome,
                    backdrop = backdrop,
                    styleConfig = styleConfig,
                    glassEnabled = glassEnabled,
                    liquidGlass = true,
                    scrimColor = Color.Black.copy(alpha = spec.scrimAlpha),
                    maxHeight = maxHeight,
                    useThemeAppearance = useThemeAppearance,
                    onDismissRequest = onDismissRequest,
                    content = content,
                ),
            )
        }
        DisposableEffect(modalId) {
            onDispose {
                overlayState.removeModal(modalId)
            }
        }
        return
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ApplyGlassWindowBlur(
            enabled = glassEnabled,
            isLargeArea = spec.isTextOverlay,
            isPopup = spec.glassTier == QuietGlassTier.POPUP,
        )
        val enterProgress = remember { Animatable(if (policy.reduceMotion) 1f else 0f) }
        LaunchedEffect(policy.reduceMotion) {
            if (policy.reduceMotion) {
                enterProgress.snapTo(1f)
            } else {
                enterProgress.animateTo(
                    targetValue = 1f,
                    animationSpec =
                        spring(
                            dampingRatio = QUIET_MODAL_SPRING_DAMPING,
                            stiffness = QUIET_MODAL_SPRING_STIFFNESS,
                        ),
                )
            }
        }
        val heightMod = if (maxHeight != Dp.Unspecified) Modifier.heightIn(max = maxHeight) else Modifier
        QuietSurface(
            role = role,
            chrome = chrome,
            shape = shape,
            color = chrome.surface,
            contentColor = chrome.ink,
            border =
                BorderStroke(
                    width = 1.dp,
                    color =
                        quietGlassBorderColor(
                            isDark = chrome.isDark,
                            fallback = chrome.border,
                            enabled = glassEnabled,
                        ),
                ),
            useThemeAppearance = useThemeAppearance,
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .graphicsLayer {
                        val raw = enterProgress.value
                        alpha = (raw / 0.55f).coerceIn(0f, 1f)
                        val s = 0.86f + 0.14f * raw
                        scaleX = s
                        scaleY = s
                    }.then(heightMod),
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

/**
 * Semantic bottom sheet container. When Liquid Glass is enabled over a live in-window
 * [LocalQuietGlassBackdrop] and [LocalQuietPopupOverlay] is mounted, renders directly in the
 * Activity window so the sheet genuinely refracts the pixels behind it. Falls back seamlessly
 * to Material 3 [ModalBottomSheet] with Frosted/Solid styling otherwise.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuietModalSheet(
    onDismissRequest: () -> Unit,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    role: QuietMaterialRole = QuietMaterialRole.MODAL_DIALOG,
    shape: CornerBasedShape =
        RoundedCornerShape(
            topStart = role.spec().defaultCornerRadius,
            topEnd = role.spec().defaultCornerRadius,
        ),
    showDragHandle: Boolean = true,
    useThemeAppearance: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spec = role.spec()
    val glassEnabled = LocalQuietGlassEnabled.current
    val isLiquid = glassEnabled && LocalQuietGlassLiquid.current
    val backdrop = LocalQuietGlassBackdrop.current
    val overlayState = LocalQuietPopupOverlay.current
    val styleConfig = LocalQuietGlassConfig.current
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val modalId = remember { Any() }

    if (isLiquid && policy.allowLiveRefraction && overlayState != null && backdrop != null && backdrop.isCapturingVitro) {
        LaunchedEffect(
            modalId,
            role,
            shape,
            chrome,
            backdrop,
            styleConfig,
            glassEnabled,
            showDragHandle,
            useThemeAppearance,
            onDismissRequest,
            content,
        ) {
            overlayState.upsertModal(
                ActiveQuietModal(
                    id = modalId,
                    role = role,
                    placement = QuietModalPlacement.BOTTOM_SHEET,
                    shape = shape,
                    chrome = chrome,
                    backdrop = backdrop,
                    styleConfig = styleConfig,
                    glassEnabled = glassEnabled,
                    liquidGlass = true,
                    scrimColor = Color.Black.copy(alpha = spec.scrimAlpha),
                    showDragHandle = showDragHandle,
                    useThemeAppearance = useThemeAppearance,
                    onDismissRequest = onDismissRequest,
                    content = content,
                ),
            )
        }
        DisposableEffect(modalId) {
            onDispose {
                overlayState.removeModal(modalId)
            }
        }
        return
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = shape,
        containerColor =
            quietLiquidPopupContainerColor(
                baseColor = chrome.surface,
                isDark = chrome.isDark,
                enabled = glassEnabled,
                isLargeArea = spec.isTextOverlay,
                isPopup = spec.glassTier == QuietGlassTier.POPUP,
            ),
        contentColor = chrome.ink,
        tonalElevation = 0.dp,
        dragHandle =
            if (showDragHandle) {
                {
                    ApplyGlassWindowBlur(
                        enabled = glassEnabled,
                        isLargeArea = spec.isTextOverlay,
                        isPopup = spec.glassTier == QuietGlassTier.POPUP,
                    )
                    Box(modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)) {
                        QuietSheetDragHandle(chrome = chrome)
                    }
                }
            } else {
                {
                    ApplyGlassWindowBlur(
                        enabled = glassEnabled,
                        isLargeArea = spec.isTextOverlay,
                        isPopup = spec.glassTier == QuietGlassTier.POPUP,
                    )
                }
            },
        modifier = modifier,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .quietLiquidPopupSheen(isDark = chrome.isDark, shape = shape, enabled = glassEnabled)
                    .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime)),
            content = content,
        )
    }
}

/**
 * Semantic confirmation / form alert dialog backed by [QuietModalDialog].
 * Replaces raw Material [androidx.compose.material3.AlertDialog] so every dialog automatically
 * inherits Solid, Frosted, in-window Liquid Glass refraction, and Compatibility Mode rules.
 */
@Composable
fun QuietAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    chrome: QuietChromeTokens = rememberMaterialQuietChrome(),
    role: QuietMaterialRole = QuietMaterialRole.MODAL_DIALOG,
    shape: CornerBasedShape = RoundedCornerShape(role.spec().defaultCornerRadius),
) {
    QuietModalDialog(
        onDismissRequest = onDismissRequest,
        chrome = chrome,
        role = role,
        shape = shape,
        modifier = modifier,
    ) {
        val adapted = chrome.adaptedForQuietGlass()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CompositionLocalProvider(LocalContentColor provides adapted.accent) {
                        icon()
                    }
                }
            }
            if (title != null) {
                CompositionLocalProvider(LocalContentColor provides adapted.ink) {
                    ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                        title()
                    }
                }
            }
            if (text != null) {
                CompositionLocalProvider(LocalContentColor provides adapted.inkMuted) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                        text()
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dismissButton != null) {
                    dismissButton()
                }
                confirmButton()
            }
        }
    }
}
