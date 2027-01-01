package com.linleon.reader.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import kotlin.math.roundToInt

/** Standard icon size shared by every item inside [QuietPopupMenu]. */
val QUIET_POPUP_MENU_ICON_SIZE: Dp = 20.dp

/** Shared bouncy spring tuning for anchored pop-up menus. */
const val QUIET_POPOVER_SPRING_DAMPING: Float = 0.60f
const val QUIET_POPOVER_SPRING_STIFFNESS: Float = 480f

/** Shared bouncy spring tuning for floating popover panels and centered modal dialogs. */
const val QUIET_MODAL_SPRING_DAMPING: Float = 0.62f
const val QUIET_MODAL_SPRING_STIFFNESS: Float = 440f

private const val QUIET_SHEET_SPRING_DAMPING: Float = 0.70f
private const val QUIET_SHEET_SPRING_STIFFNESS: Float = 400f

private val QUIET_POPUP_MENU_ICON_SLOT_SIZE: Dp = 22.dp
private val QUIET_POPUP_MENU_MIN_WIDTH: Dp = 236.dp
private val QUIET_POPUP_MENU_MAX_WIDTH: Dp = 292.dp
private val QUIET_POPUP_MENU_ITEM_MIN_HEIGHT: Dp = 48.dp

/** Active in-window Liquid Glass popup menu registered with [QuietPopupOverlayHost]. */
internal data class ActiveQuietPopup(
    val id: Any,
    val anchorBoundsInRoot: Rect,
    val chrome: QuietChromeTokens,
    val backdrop: QuietGlassBackdropState,
    val styleConfig: QuietGlassStyleConfig,
    val glassEnabled: Boolean,
    val liquidGlass: Boolean,
    val minWidth: Dp,
    val maxWidth: Dp,
    val bottomClearance: Dp = 0.dp,
    val onDismissRequest: () -> Unit,
    val content: @Composable ColumnScope.() -> Unit,
)

internal enum class QuietModalPlacement {
    CENTERED,
    BOTTOM_SHEET,
}

/** Active in-window Liquid Glass modal dialog or bottom sheet registered with [QuietPopupOverlayHost]. */
internal data class ActiveQuietModal(
    val id: Any,
    val role: QuietMaterialRole,
    val placement: QuietModalPlacement,
    val shape: CornerBasedShape,
    val chrome: QuietChromeTokens,
    val backdrop: QuietGlassBackdropState,
    val styleConfig: QuietGlassStyleConfig,
    val glassEnabled: Boolean,
    val liquidGlass: Boolean,
    val scrimColor: Color,
    val maxHeight: Dp = Dp.Unspecified,
    val showDragHandle: Boolean = true,
    val useThemeAppearance: Boolean = false,
    val onDismissRequest: () -> Unit,
    val content: @Composable ColumnScope.() -> Unit,
)

/** Host state allowing [QuietPopupMenu], [QuietModalDialog], and [QuietModalSheet] to render in-window. */
@Stable
class QuietPopupOverlayState {
    internal var activePopup by mutableStateOf<ActiveQuietPopup?>(null)
    internal val activeModals = mutableStateListOf<ActiveQuietModal>()

    internal fun upsertModal(modal: ActiveQuietModal) {
        val idx = activeModals.indexOfFirst { it.id == modal.id }
        if (idx >= 0) {
            activeModals[idx] = modal
        } else {
            activeModals.add(modal)
        }
    }

    internal fun removeModal(id: Any) {
        activeModals.removeAll { it.id == id }
    }
}

/** Provides an in-window overlay host so [QuietPopupMenu] can refract live screen backdrops. */
val LocalQuietPopupOverlay = compositionLocalOf<QuietPopupOverlayState?> { null }

/**
 * Full-screen in-window overlay host mounted at the top of the Activity window. Renders any
 * active Liquid Glass [QuietPopupMenu] inside a real [QuietGlassSurface] (Large Area config)
 * without creating a separate Android PopupWindow or blurring the rest of the screen.
 */
@Composable
fun QuietPopupOverlayHost(
    state: QuietPopupOverlayState,
    modifier: Modifier = Modifier,
) {
    val popup = state.activePopup
    val modals = state.activeModals
    if (popup == null && modals.isEmpty()) return
    val density = LocalDensity.current
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    if (popup != null) {
        var menuSize by remember(popup.id) { mutableStateOf(IntSize.Zero) }
        var hostOriginInRoot by remember { mutableStateOf(Offset.Zero) }
        val popProgress = remember(popup.id) { Animatable(if (policy.reduceMotion) 1f else 0f) }
        val marginPx = with(density) { 12.dp.toPx() }
        val gapPx = with(density) { 6.dp.toPx() }
        val topInsetPx = WindowInsets.statusBars.getTop(density).toFloat()
        val bottomInsetPx =
            maxOf(
                WindowInsets.navigationBars.getBottom(density).toFloat(),
                with(density) { popup.bottomClearance.toPx() },
            )

        BackHandler(enabled = modals.isEmpty(), onBack = popup.onDismissRequest)
        BoxWithConstraints(
            modifier =
                modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        hostOriginInRoot = coords.positionInRoot()
                    }.pointerInput(popup.id) {
                        detectTapGestures { popup.onDismissRequest() }
                    },
        ) {
            val hostWidthPx = with(density) { maxWidth.toPx() }
            val hostHeightPx = with(density) { maxHeight.toPx() }
            val hasAnchor = !popup.anchorBoundsInRoot.isEmpty
            val localAnchor = popup.anchorBoundsInRoot.translate(-hostOriginInRoot.x, -hostOriginInRoot.y)
            val menuW = menuSize.width.toFloat().coerceAtLeast(with(density) { popup.minWidth.toPx() })
            val menuH = menuSize.height.toFloat()
            val topLimitPx = topInsetPx + marginPx
            val bottomLimitPx = (hostHeightPx - bottomInsetPx - marginPx).coerceAtLeast(topLimitPx)
            val totalAvailablePx = (bottomLimitPx - topLimitPx).coerceAtLeast(with(density) { 120.dp.toPx() })
            val spaceBelowPx = (bottomLimitPx - (localAnchor.bottom + gapPx)).coerceAtLeast(0f)
            val spaceAbovePx = ((localAnchor.top - gapPx) - topLimitPx).coerceAtLeast(0f)
            val openBelow =
                when {
                    menuH <= 1f -> true
                    menuH <= spaceBelowPx -> true
                    menuH <= spaceAbovePx -> false
                    else -> spaceBelowPx >= spaceAbovePx
                }
            val constrainedMaxPx =
                if (menuH > 1f && menuH > spaceBelowPx && menuH > spaceAbovePx) {
                    maxOf(spaceBelowPx, spaceAbovePx).coerceAtLeast(with(density) { 120.dp.toPx() })
                } else {
                    totalAvailablePx
                }
            val effectiveMenuH = menuH.coerceAtMost(constrainedMaxPx)

            val preferredX =
                (localAnchor.right - menuW).coerceIn(
                    marginPx,
                    (hostWidthPx - menuW - marginPx).coerceAtLeast(marginPx),
                )
            val preferredY =
                if (openBelow) {
                    (localAnchor.bottom + gapPx)
                        .coerceIn(topLimitPx, (bottomLimitPx - effectiveMenuH).coerceAtLeast(topLimitPx))
                } else {
                    (localAnchor.top - effectiveMenuH - gapPx)
                        .coerceIn(topLimitPx, (bottomLimitPx - effectiveMenuH).coerceAtLeast(topLimitPx))
                }
            val readyToShow = hasAnchor && menuSize != IntSize.Zero
            val menuMaxHeightDp = with(density) { constrainedMaxPx.toDp() }
            LaunchedEffect(popup.id, readyToShow, policy.reduceMotion) {
                if (!readyToShow) return@LaunchedEffect
                if (policy.reduceMotion) {
                    popProgress.snapTo(1f)
                } else {
                    popProgress.animateTo(
                        targetValue = 1f,
                        animationSpec =
                            spring(
                                dampingRatio = QUIET_POPOVER_SPRING_DAMPING,
                                stiffness = QUIET_POPOVER_SPRING_STIFFNESS,
                            ),
                    )
                }
            }
            val pivotX = ((localAnchor.center.x - preferredX) / menuW.coerceAtLeast(1f)).coerceIn(0.15f, 0.85f)
            val pivotY = if (openBelow) 0f else 1f

            CompositionLocalProvider(
                LocalQuietGlassBackdrop provides popup.backdrop,
                LocalQuietGlassConfig provides popup.styleConfig,
                LocalQuietGlassEnabled provides popup.glassEnabled,
                LocalQuietGlassLiquid provides popup.liquidGlass,
            ) {
                val menuShape = RoundedCornerShape(QuietMaterialRole.FLOATING_MENU.spec().defaultCornerRadius)
                Box(
                    modifier =
                        Modifier
                            .offset { IntOffset(preferredX.roundToInt(), preferredY.roundToInt()) }
                            // Never scaleX/scaleY the outer Vitro glass RenderNode: scaling stretches and bounces
                            // sampled backdrop text inside the card instead of rendering live 1:1 glass.
                            .graphicsLayer {
                                val raw = if (readyToShow) popProgress.value else 0f
                                alpha = (raw / 0.50f).coerceIn(0f, 1f)
                            }.onSizeChanged { menuSize = it }
                            .pointerInput(popup.id) {
                                detectTapGestures { /* absorb taps inside menu card */ }
                            },
                ) {
                    QuietSurface(
                        role = QuietMaterialRole.FLOATING_MENU,
                        chrome = popup.chrome,
                        shape = menuShape,
                        color = popup.chrome.surface,
                        contentColor = popup.chrome.ink,
                        useThemeAppearance = true,
                        modifier =
                            Modifier
                                .widthIn(min = popup.minWidth, max = popup.maxWidth)
                                .heightIn(max = menuMaxHeightDp),
                    ) {
                        Column(
                            modifier =
                                Modifier
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 8.dp)
                                    .graphicsLayer {
                                        val raw = if (readyToShow) popProgress.value else 0f
                                        val contentScale = (0.95f + 0.05f * raw).coerceIn(0.92f, 1.03f)
                                        scaleX = contentScale
                                        scaleY = contentScale
                                        transformOrigin = TransformOrigin(pivotX, pivotY)
                                    },
                            content = popup.content,
                        )
                    }
                }
            }
        }
    }
    modals.forEachIndexed { index, modal ->
        QuietModalOverlayLayer(
            modal = modal,
            isTopmost = index == modals.lastIndex,
            modifier = modifier,
        )
    }
}

@Composable
private fun QuietModalOverlayLayer(
    modal: ActiveQuietModal,
    isTopmost: Boolean,
    modifier: Modifier = Modifier,
) {
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val enterProgress = remember(modal.id) { Animatable(if (policy.reduceMotion) 1f else 0f) }
    LaunchedEffect(modal.id, policy.reduceMotion, modal.placement) {
        if (policy.reduceMotion) {
            enterProgress.snapTo(1f)
        } else if (modal.placement == QuietModalPlacement.BOTTOM_SHEET) {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec =
                    spring(
                        dampingRatio = QUIET_SHEET_SPRING_DAMPING,
                        stiffness = QUIET_SHEET_SPRING_STIFFNESS,
                    ),
            )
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
    val rawProgress = enterProgress.value
    val scrimProgress = rawProgress.coerceIn(0f, 1f)
    BackHandler(enabled = isTopmost, onBack = modal.onDismissRequest)
    val alignment =
        if (modal.placement == QuietModalPlacement.BOTTOM_SHEET) {
            Alignment.BottomCenter
        } else {
            Alignment.Center
        }
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(modal.scrimColor.copy(alpha = modal.scrimColor.alpha * scrimProgress))
                .pointerInput(modal.id) {
                    detectTapGestures { modal.onDismissRequest() }
                }.imePadding(),
        contentAlignment = alignment,
    ) {
        CompositionLocalProvider(
            LocalQuietGlassBackdrop provides modal.backdrop,
            LocalQuietGlassConfig provides modal.styleConfig,
            LocalQuietGlassEnabled provides modal.glassEnabled,
            LocalQuietGlassLiquid provides modal.liquidGlass,
        ) {
            val density = LocalDensity.current
            val heightMod =
                if (modal.maxHeight != Dp.Unspecified) {
                    Modifier.heightIn(max = modal.maxHeight)
                } else {
                    Modifier
                }
            val placementMod =
                if (modal.placement == QuietModalPlacement.BOTTOM_SHEET) {
                    val slideOffsetPx = with(density) { 48.dp.toPx() }
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = (rawProgress / 0.50f).coerceIn(0f, 1f)
                            translationY = (1f - rawProgress) * slideOffsetPx
                        }
                } else {
                    // Never scaleX/scaleY the outer Vitro glass RenderNode: keep sampled backdrop 1:1 stationary.
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 24.dp)
                        .graphicsLayer {
                            alpha = (rawProgress / 0.50f).coerceIn(0f, 1f)
                        }
                }
            QuietSurface(
                role = modal.role,
                chrome = modal.chrome,
                shape = modal.shape,
                color = modal.chrome.surface,
                contentColor = modal.chrome.ink,
                useThemeAppearance = modal.useThemeAppearance,
                modifier =
                    placementMod
                        .then(heightMod)
                        .pointerInput(modal.id) {
                            detectTapGestures { /* absorb taps inside modal surface */ }
                        },
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (modal.placement == QuietModalPlacement.BOTTOM_SHEET) {
                                    Modifier.windowInsetsPadding(
                                        WindowInsets.navigationBars.exclude(WindowInsets.ime),
                                    )
                                } else {
                                    Modifier.graphicsLayer {
                                        val contentScale = (0.95f + 0.05f * rawProgress).coerceIn(0.92f, 1.03f)
                                        scaleX = contentScale
                                        scaleY = contentScale
                                    }
                                },
                            ),
                ) {
                    if (modal.placement == QuietModalPlacement.BOTTOM_SHEET && modal.showDragHandle) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            QuietSheetDragHandle(chrome = modal.chrome)
                        }
                    }
                    modal.content(this)
                }
            }
        }
    }
}

/**
 * Centralized pop-up menu container styled with Quiet Reader chrome tokens. When Liquid Glass
 * is active over a live [LocalQuietGlassBackdrop] and [LocalQuietPopupOverlay] is available,
 * renders in-window using a real Vitro [QuietGlassSurface] (Large Area) so the menu genuinely
 * refracts and blurs only its own area over the reading page.
 */
@Composable
fun QuietPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    minWidth: Dp = QUIET_POPUP_MENU_MIN_WIDTH,
    maxWidth: Dp = QUIET_POPUP_MENU_MAX_WIDTH,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glassEnabled = LocalQuietGlassEnabled.current
    val isLiquid = glassEnabled && LocalQuietGlassLiquid.current
    val backdrop = LocalQuietGlassBackdrop.current
    val overlayState = LocalQuietPopupOverlay.current
    val styleConfig = LocalQuietGlassConfig.current
    val bottomClearance = LocalFloatingBottomBarClearance.current
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()

    val popupId = remember { Any() }
    var anchorBounds by remember { mutableStateOf(Rect.Zero) }

    Box(
        modifier =
            Modifier
                .size(0.dp)
                .onGloballyPositioned { coords ->
                    val parent = coords.parentLayoutCoordinates
                    anchorBounds =
                        when {
                            parent != null && parent.isAttached && parent.size != IntSize.Zero ->
                                Rect(parent.positionInRoot(), parent.size.toSize())
                            coords.isAttached -> coords.boundsInRoot()
                            else -> Rect.Zero
                        }
                },
    )

    val menuDecision =
        resolveQuietGlassDecision(
            request =
                QuietGlassConsumerRequest(
                    role = QuietMaterialRole.FLOATING_MENU,
                    style = resolveQuietGlassStyleMode(glassEnabled = glassEnabled, liquidGlass = isLiquid),
                    hostKind = QuietGlassHostKind.SAME_WINDOW_OVERLAY,
                    visible = expanded,
                    transitionFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true,
                ),
            capability = policy.toQuietGlassCapability(),
        )
    if (
        menuDecision.effectivePath == QuietGlassEffectivePath.VITRO_LIQUID &&
        overlayState != null &&
        backdrop != null &&
        backdrop.isCapturingVitro
    ) {
        LaunchedEffect(
            expanded,
            anchorBounds,
            chrome,
            backdrop,
            styleConfig,
            glassEnabled,
            isLiquid,
            minWidth,
            maxWidth,
            bottomClearance,
            content,
        ) {
            if (expanded) {
                overlayState.activePopup =
                    ActiveQuietPopup(
                        id = popupId,
                        anchorBoundsInRoot = anchorBounds,
                        chrome = chrome,
                        backdrop = backdrop,
                        styleConfig = styleConfig,
                        glassEnabled = glassEnabled,
                        liquidGlass = isLiquid,
                        minWidth = minWidth,
                        maxWidth = maxWidth,
                        bottomClearance = bottomClearance,
                        onDismissRequest = onDismissRequest,
                        content = content,
                    )
            } else if (overlayState.activePopup?.id == popupId) {
                overlayState.activePopup = null
            }
        }
        DisposableEffect(popupId) {
            onDispose {
                if (overlayState.activePopup?.id == popupId) {
                    overlayState.activePopup = null
                }
            }
        }
        return
    }

    val menuShape = RoundedCornerShape(if (isLiquid) 20.dp else 16.dp)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = menuShape,
        containerColor =
            quietLiquidPopupContainerColor(
                baseColor = chrome.surface,
                isDark = chrome.isDark,
                enabled = glassEnabled,
                isLargeArea = true,
                isPopup = false,
            ),
        tonalElevation = 0.dp,
        shadowElevation = if (isLiquid) 14.dp else 8.dp,
        border = quietLiquidPopupBorder(chrome.isDark, chrome.border, glassEnabled, isLargeArea = true, isPopup = false),
        modifier =
            modifier
                .widthIn(min = minWidth, max = maxWidth)
                .quietLiquidPopupSheen(isDark = chrome.isDark, shape = menuShape, enabled = glassEnabled),
    ) {
        val fallbackPopProgress = remember(expanded) { Animatable(if (policy.reduceMotion) 1f else 0f) }
        LaunchedEffect(expanded, policy.reduceMotion) {
            if (!expanded) return@LaunchedEffect
            if (policy.reduceMotion) {
                fallbackPopProgress.snapTo(1f)
            } else {
                fallbackPopProgress.animateTo(
                    targetValue = 1f,
                    animationSpec =
                        spring(
                            dampingRatio = QUIET_POPOVER_SPRING_DAMPING,
                            stiffness = QUIET_POPOVER_SPRING_STIFFNESS,
                        ),
                )
            }
        }
        Column(
            modifier =
                Modifier.graphicsLayer {
                    val raw = fallbackPopProgress.value
                    val scale = 0.88f + 0.12f * raw
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    alpha = (raw / 0.55f).coerceIn(0f, 1f)
                },
            content = content,
        )
    }
}

/**
 * Centralized pop-up menu row enforcing identical icon size ([QUIET_POPUP_MENU_ICON_SIZE]),
 * typography (15 sp), vertical alignment, and touch-target height across all items.
 */
@Composable
fun QuietPopupMenuItem(
    text: String,
    icon: ImageVector,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = Color.Unspecified,
    subtitleMaxLines: Int = 1,
    iconTint: Color = Color.Unspecified,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val effectiveChrome = chrome.adaptedForQuietGlass()
    val resolvedIconTint = if (iconTint == Color.Unspecified) effectiveChrome.ink.copy(alpha = 0.86f) else iconTint
    QuietPopupMenuItem(
        text = text,
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = resolvedIconTint,
                modifier = Modifier.size(QUIET_POPUP_MENU_ICON_SIZE),
            )
        },
        chrome = effectiveChrome,
        onClick = onClick,
        modifier = modifier,
        subtitle = subtitle,
        subtitleColor = subtitleColor,
        subtitleMaxLines = subtitleMaxLines,
        trailingContent = trailingContent,
    )
}

/**
 * Overload of [QuietPopupMenuItem] accepting a custom [leadingIcon] composable inside the
 * same fixed [QUIET_POPUP_MENU_ICON_SLOT_SIZE] bounding box.
 */
@Composable
fun QuietPopupMenuItem(
    text: String,
    leadingIcon: @Composable () -> Unit,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = Color.Unspecified,
    subtitleMaxLines: Int = 1,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val effectiveChrome = chrome.adaptedForQuietGlass()
    val resolvedSubtitleColor = if (subtitleColor == Color.Unspecified) effectiveChrome.accent else subtitleColor
    val glassEnabled = LocalQuietGlassEnabled.current
    val isLiquid = glassEnabled && LocalQuietGlassLiquid.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    text = text,
                    style =
                        MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                    color = effectiveChrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp),
                        color = resolvedSubtitleColor,
                        maxLines = subtitleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
        },
        leadingIcon = {
            Box(
                modifier = Modifier.size(QUIET_POPUP_MENU_ICON_SLOT_SIZE),
                contentAlignment = Alignment.Center,
            ) {
                leadingIcon()
            }
        },
        trailingIcon = trailingContent,
        onClick = onClick,
        interactionSource = interactionSource,
        contentPadding =
            PaddingValues(
                horizontal = 16.dp,
                vertical = if (subtitle.isNullOrBlank()) 4.dp else 6.dp,
            ),
        modifier =
            modifier
                .heightIn(min = QUIET_POPUP_MENU_ITEM_MIN_HEIGHT)
                .padding(horizontal = if (isLiquid) 6.dp else 0.dp)
                .quietLiquidGlassActiveLens(
                    active = isPressed && isLiquid,
                    shape = RoundedCornerShape(12.dp),
                    chrome = effectiveChrome,
                ),
    )
}

/** Subtle group divider for separating logical sections inside [QuietPopupMenu]. */
@Composable
fun QuietPopupMenuDivider(chrome: QuietChromeTokens) {
    val effectiveChrome = chrome.adaptedForQuietGlass()
    HorizontalDivider(
        thickness = 1.dp,
        color = effectiveChrome.borderSubtle,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}
