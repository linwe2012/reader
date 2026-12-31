package com.linleon.reader.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Sun
import com.linleon.reader.core.ui.components.GLASS_TINT_THEME
import com.linleon.reader.core.ui.components.LocalQuietGlassBackdrop
import com.linleon.reader.core.ui.components.LocalQuietGlassConfig
import com.linleon.reader.core.ui.components.LocalQuietGlassContentColor
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.QuietGlassStyleConfig
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.QuietGlassTier
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedRow
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.captureQuietGlassBackdrop
import com.linleon.reader.core.ui.components.isThemeGlassTint
import com.linleon.reader.core.ui.components.parseGlassTintHex
import com.linleon.reader.core.ui.components.rememberQuietGlassBackdropState
import com.linleon.reader.core.ui.components.resolveAdaptiveGlassAccent
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TtsPlayerGlassStyle
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Secondary customization studio for app-wide Solid / Frosted / Liquid Glass overlays
 * and the floating pill navigation bar, with a live interactive preview.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverlayGlassSettingsScreen(
    settings: ReaderSettings,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val localDensity = LocalDensity.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val activeStyle = settings.effectiveReaderOverlayGlassStyle
    val isGlass = activeStyle != TtsPlayerGlassStyle.SOLID
    val isLiquid = activeStyle == TtsPlayerGlassStyle.LIQUID_GLASS
    var previewIsDark by remember(chrome.isDark) { mutableStateOf(chrome.isDark) }
    val previewChrome =
        remember(previewIsDark, chrome.accent) {
            if (previewIsDark) {
                QuietReaderPalettes.deriveChrome(
                    bg = Color(0xFF14161A),
                    ink = Color(0xFFECEAE6),
                    accent = chrome.accent,
                )
            } else {
                QuietReaderPalettes.deriveChrome(
                    bg = Color(0xFFF6F6F3),
                    ink = Color(0xFF1A1816),
                    accent = chrome.accent,
                )
            }
        }
    var liquidTabIndex by remember { mutableIntStateOf(0) }
    var maxLiquidTabHeightPx by remember { mutableIntStateOf(0) }
    val previewConfig =
        remember(settings) {
            QuietGlassStyleConfig(
                frostedBlurRadiusDp = settings.sanitizedOverlayFrostedBlurRadiusDp,
                frostedDimLevel = settings.sanitizedOverlayFrostedDimLevel,
                frostedTransparency = settings.sanitizedOverlayFrostedTransparency,
                liquidBlurRadiusDp = settings.sanitizedOverlayLiquidBlurRadiusDp,
                liquidDimLevel = settings.sanitizedOverlayLiquidDimLevel,
                liquidTransparency = settings.sanitizedOverlayLiquidTransparency,
                liquidRefractionHeightDp = settings.sanitizedOverlayLiquidRefractionHeightDp,
                liquidRefraction = settings.sanitizedOverlayLiquidRefraction,
                liquidDispersion = settings.sanitizedOverlayLiquidDispersion,
                liquidHighlight = settings.sanitizedOverlayLiquidHighlight,
                liquidLensRefractionHeightDp = settings.sanitizedOverlayLiquidLensRefractionHeightDp,
                liquidLensRefraction = settings.sanitizedOverlayLiquidLensRefraction,
                liquidLensDispersion = settings.sanitizedOverlayLiquidLensDispersion,
                liquidLensHighlight = settings.sanitizedOverlayLiquidLensHighlight,
                liquidWiggle = settings.sanitizedOverlayLiquidWiggle,
                liquidCornerRadiusDp = settings.sanitizedOverlayLiquidCornerRadiusDp,
                liquidLargeBlurRadiusDp = settings.sanitizedOverlayLiquidLargeBlurRadiusDp,
                liquidLargeDimLevel = settings.sanitizedOverlayLiquidLargeDimLevel,
                liquidLargeTransparency = settings.sanitizedOverlayLiquidLargeTransparency,
                liquidLargeRefractionHeightDp = settings.sanitizedOverlayLiquidLargeRefractionHeightDp,
                liquidLargeRefraction = settings.sanitizedOverlayLiquidLargeRefraction,
                liquidLargeDispersion = settings.sanitizedOverlayLiquidLargeDispersion,
                liquidLargeHighlight = settings.sanitizedOverlayLiquidLargeHighlight,
                liquidLargeCornerRadiusDp = settings.sanitizedOverlayLiquidLargeCornerRadiusDp,
                liquidPopupBlurRadiusDp = settings.sanitizedOverlayLiquidPopupBlurRadiusDp,
                liquidPopupTintStrength = settings.sanitizedOverlayLiquidPopupTintStrength,
                liquidPopupDimLevel = settings.sanitizedOverlayLiquidPopupDimLevel,
                liquidPopupRefractionHeightDp = settings.sanitizedOverlayLiquidPopupRefractionHeightDp,
                liquidPopupRefraction = settings.sanitizedOverlayLiquidPopupRefraction,
                liquidPopupDispersion = settings.sanitizedOverlayLiquidPopupDispersion,
                liquidPopupHighlight = settings.sanitizedOverlayLiquidPopupHighlight,
                liquidPopupCornerRadiusDp = settings.sanitizedOverlayLiquidPopupCornerRadiusDp,
                popupTintColor = parseGlassTintHex(settings.overlayLiquidPopupTintHex),
                tintColor = parseGlassTintHex(settings.overlayGlassTintHex),
                popupTintUseTheme = isThemeGlassTint(settings.overlayLiquidPopupTintHex),
                tintUseTheme = isThemeGlassTint(settings.overlayGlassTintHex),
            )
        }
    val glassStyles =
        if (settings.developerOptionsEnabled) {
            listOf(
                TtsPlayerGlassStyle.SOLID,
                TtsPlayerGlassStyle.FROSTED,
                TtsPlayerGlassStyle.LIQUID_GLASS,
            )
        } else {
            listOf(
                TtsPlayerGlassStyle.SOLID,
                TtsPlayerGlassStyle.FROSTED,
            )
        }
    val glassStyleLabels =
        if (settings.developerOptionsEnabled) {
            listOf(
                stringResource(UiR.string.tts_player_style_solid_short),
                stringResource(UiR.string.tts_player_style_frosted_short),
                stringResource(UiR.string.tts_player_style_liquid_short),
            )
        } else {
            listOf(
                stringResource(UiR.string.tts_player_style_solid_short),
                stringResource(UiR.string.tts_player_style_frosted_short),
            )
        }

    val scrollState = rememberScrollState()
    val topBarHeightPx = with(localDensity) { GLASS_TOP_BAR_HEIGHT_DP.toPx() }
    val separatorThresholdPx = with(localDensity) { GLASS_SEPARATOR_REVEAL_SCROLL_DP.toPx() }
    val scrollPx = scrollState.value.toFloat()
    val titleScrollOffsetPx = scrollPx.coerceAtMost(topBarHeightPx)
    val dockFraction = (scrollPx / topBarHeightPx).coerceIn(0f, 1f)
    val titleAlpha = (1f - dockFraction * 1.35f).coerceIn(0f, 1f)
    val separatorAlpha = (scrollPx / separatorThresholdPx).coerceIn(0f, 1f)
    val topBarSpacerDp = with(localDensity) { (topBarHeightPx - titleScrollOffsetPx).coerceAtLeast(0f).toDp() }
    val previewHeight = lerp(GLASS_PREVIEW_EXPANDED_HEIGHT_DP, GLASS_PREVIEW_DOCKED_HEIGHT_DP, dockFraction)
    val defaultExpandedStagePx =
        with(localDensity) { (GLASS_PREVIEW_EXPANDED_HEIGHT_DP + spacing.sm * 2).roundToPx() }
    var expandedStageHeightPx by remember { mutableIntStateOf(defaultExpandedStagePx) }
    val expandedStageHeightDp = with(localDensity) { expandedStageHeightPx.toDp() }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(chrome.bg),
    ) {
        // Layer 1: Scrollable controls gliding underneath the sticky preview stage
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                    .navigationBarsPadding()
                    .verticalScroll(scrollState)
                    .padding(horizontal = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Spacer(Modifier.height(GLASS_TOP_BAR_HEIGHT_DP + expandedStageHeightDp))
            // Style mode + floating pill toggle
            QuietGroupCard(chrome = chrome) {
                QuietSegmentedRow(
                    title = stringResource(UiR.string.overlay_glass_style_title),
                    items = glassStyleLabels,
                    selectedIndex = glassStyles.indexOf(activeStyle).coerceAtLeast(0),
                    onSelect = { idx ->
                        val selected = glassStyles[idx]
                        onUpdateSettings { current ->
                            current.copy(
                                readerOverlayGlassStyle = selected,
                                readerOverlayBlurEnabled = selected != TtsPlayerGlassStyle.SOLID,
                                floatingLibraryBottomBar =
                                    if (selected == TtsPlayerGlassStyle.LIQUID_GLASS) {
                                        true
                                    } else {
                                        current.floatingLibraryBottomBar
                                    },
                            )
                        }
                    },
                    chrome = chrome,
                )
            }

            // Home navigation bar visibility, floating pill style, and visible tabs
            SettingsSectionLabel(stringResource(UiR.string.library_settings_home_nav_section), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_front_bottom_bar),
                    subtitle = stringResource(UiR.string.settings_front_bottom_bar_sub),
                    checked = settings.showLibraryBottomBar,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(showLibraryBottomBar = enabled) } },
                    chrome = chrome,
                )
                if (settings.showLibraryBottomBar) {
                    QuietHairlineDivider(chrome)
                    QuietSwitchRow(
                        title = stringResource(UiR.string.settings_floating_bottom_bar),
                        subtitle = stringResource(UiR.string.settings_floating_bottom_bar_sub),
                        checked = settings.floatingLibraryBottomBar,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(floatingLibraryBottomBar = enabled) }
                        },
                        chrome = chrome,
                    )
                    QuietHairlineDivider(chrome)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val barOptions =
                            listOf(
                                "collections" to stringResource(UiR.string.nav_collections),
                                "sources" to stringResource(UiR.string.nav_sources),
                                "toolbox" to stringResource(UiR.string.nav_toolbox),
                                "stats" to stringResource(UiR.string.nav_stats),
                                "settings" to stringResource(UiR.string.nav_settings),
                            )
                        for ((key, label) in barOptions) {
                            val active = key in settings.libraryBarItems
                            QuietSettingsPill(
                                label = label,
                                selected = active,
                                chrome = chrome,
                                onClick = {
                                    onUpdateSettings { current ->
                                        val next =
                                            if (key in current.libraryBarItems) {
                                                current.libraryBarItems - key
                                            } else {
                                                current.libraryBarItems + key
                                            }
                                        current.copy(libraryBarItems = next)
                                    }
                                },
                            )
                        }
                    }
                    Text(
                        text = stringResource(UiR.string.library_settings_bottom_bar_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
            }

            // Per-mode parameters
            when (activeStyle) {
                TtsPlayerGlassStyle.SOLID -> {
                    QuietGroupCard(chrome = chrome) {
                        Text(
                            text = stringResource(UiR.string.glass_studio_solid_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                }
                TtsPlayerGlassStyle.AUTO, TtsPlayerGlassStyle.FROSTED -> {
                    QuietGroupCard(chrome = chrome) {
                        GlassSliderRow(
                            label = stringResource(UiR.string.tts_player_blur_radius),
                            valueText = "${settings.sanitizedOverlayFrostedBlurRadiusDp.roundToInt()}dp",
                            value = settings.sanitizedOverlayFrostedBlurRadiusDp,
                            valueRange =
                                ReaderSettings.MIN_OVERLAY_FROSTED_BLUR_RADIUS_DP..ReaderSettings.MAX_OVERLAY_FROSTED_BLUR_RADIUS_DP,
                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_FROSTED_BLUR_RADIUS_DP,
                            onValueChange = { v -> onUpdateSettings { it.copy(overlayFrostedBlurRadiusDp = v) } },
                            chrome = chrome,
                        )
                        QuietHairlineDivider(chrome)
                        GlassSliderRow(
                            label = stringResource(UiR.string.tts_player_dimness),
                            valueText = "${(settings.sanitizedOverlayFrostedDimLevel * 100f).roundToInt()}%",
                            value = settings.sanitizedOverlayFrostedDimLevel,
                            valueRange = ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL..ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL,
                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_FROSTED_DIM_LEVEL,
                            onValueChange = { v -> onUpdateSettings { it.copy(overlayFrostedDimLevel = v) } },
                            chrome = chrome,
                        )
                        QuietHairlineDivider(chrome)
                        val frostedTintRange =
                            ReaderSettings.MIN_OVERLAY_LIQUID_POPUP_TINT_STRENGTH..ReaderSettings.MAX_OVERLAY_LIQUID_POPUP_TINT_STRENGTH
                        val frostedTintStrength = (1f - settings.sanitizedOverlayFrostedTransparency).coerceIn(0f, 0.95f)
                        val defaultFrostedTintStrength =
                            (1f - ReaderSettings.DEFAULT_OVERLAY_FROSTED_TRANSPARENCY).coerceIn(0f, 0.95f)
                        GlassSliderRow(
                            label = stringResource(UiR.string.glass_studio_tint_strength),
                            valueText = "${(frostedTintStrength * 100f).roundToInt()}%",
                            value = frostedTintStrength,
                            valueRange = frostedTintRange,
                            defaultValue = defaultFrostedTintStrength,
                            onValueChange = { strength ->
                                onUpdateSettings { it.copy(overlayFrostedTransparency = (1f - strength).coerceIn(0f, 1f)) }
                            },
                            chrome = chrome,
                        )
                        QuietHairlineDivider(chrome)
                        GlassTintSwatchRow(
                            selectedHex = settings.overlayGlassTintHex,
                            onSelectHex = { hex -> onUpdateSettings { it.copy(overlayGlassTintHex = hex) } },
                            chrome = chrome,
                        )
                        QuietHairlineDivider(chrome)
                        GlassResetRow(
                            chrome = chrome,
                            onReset = {
                                onUpdateSettings {
                                    it.copy(
                                        overlayFrostedBlurRadiusDp = ReaderSettings.DEFAULT_OVERLAY_FROSTED_BLUR_RADIUS_DP,
                                        overlayFrostedDimLevel = ReaderSettings.DEFAULT_OVERLAY_FROSTED_DIM_LEVEL,
                                        overlayFrostedTransparency = ReaderSettings.DEFAULT_OVERLAY_FROSTED_TRANSPARENCY,
                                        overlayGlassTintHex = null,
                                    )
                                }
                            },
                        )
                    }
                }
                TtsPlayerGlassStyle.LIQUID_GLASS -> {
                    val blurRange =
                        ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP..ReaderSettings.MAX_OVERLAY_LIQUID_BLUR_RADIUS_DP
                    val dimRange =
                        ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL..ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL
                    val tintStrengthRange =
                        ReaderSettings.MIN_OVERLAY_LIQUID_POPUP_TINT_STRENGTH..ReaderSettings.MAX_OVERLAY_LIQUID_POPUP_TINT_STRENGTH
                    val refractionRange =
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION..ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION
                    val bezelRange =
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP..ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP
                    val cornerRadiusRange =
                        ReaderSettings.MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP..ReaderSettings.MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP
                    val liquidTabLabels =
                        listOf(
                            stringResource(UiR.string.glass_studio_tab_regular),
                            stringResource(UiR.string.glass_studio_tab_active_lens),
                            stringResource(UiR.string.glass_studio_tab_large_area),
                            stringResource(UiR.string.glass_studio_tab_popups),
                        )
                    QuietUnderlineTabs(
                        labels = liquidTabLabels,
                        selectedIndex = liquidTabIndex,
                        onSelect = { liquidTabIndex = it },
                        chrome = chrome,
                    )
                    val minLiquidTabHeightDp = with(localDensity) { maxLiquidTabHeightPx.toDp() }
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = minLiquidTabHeightDp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { size ->
                                        if (size.height > maxLiquidTabHeightPx) {
                                            maxLiquidTabHeightPx = size.height
                                        }
                                    },
                        ) {
                            when (liquidTabIndex) {
                                0 -> {
                                    QuietGroupCard(chrome = chrome) {
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.tts_player_blur_radius),
                                            valueText = "${settings.sanitizedOverlayLiquidBlurRadiusDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidBlurRadiusDp,
                                            valueRange = blurRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_BLUR_RADIUS_DP,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidBlurRadiusDp = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.tts_player_dimness),
                                            valueText = "${(settings.sanitizedOverlayLiquidDimLevel * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidDimLevel,
                                            valueRange = dimRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_DIM_LEVEL,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidDimLevel = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        val regularTintStrength =
                                            (1f - settings.sanitizedOverlayLiquidTransparency).coerceIn(0f, 0.95f)
                                        val defaultRegularTintStrength =
                                            (1f - ReaderSettings.DEFAULT_OVERLAY_LIQUID_TRANSPARENCY).coerceIn(0f, 0.95f)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_tint_strength),
                                            valueText = "${(regularTintStrength * 100f).roundToInt()}%",
                                            value = regularTintStrength,
                                            valueRange = tintStrengthRange,
                                            defaultValue = defaultRegularTintStrength,
                                            onValueChange = { strength ->
                                                onUpdateSettings {
                                                    it.copy(overlayLiquidTransparency = (1f - strength).coerceIn(0f, 1f))
                                                }
                                            },
                                            chrome = chrome,
                                        )
                                        if (previewConfig.shouldNavBarUseAdaptiveAppearance()) {
                                            Text(
                                                text = stringResource(UiR.string.glass_studio_adaptive_nav_hint),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = chrome.accent,
                                                modifier = Modifier.padding(top = 2.dp),
                                            )
                                        }
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_bezel_width),
                                            valueText = "${settings.sanitizedOverlayLiquidRefractionHeightDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidRefractionHeightDp,
                                            valueRange = bezelRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidRefractionHeightDp = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_refraction),
                                            valueText = "${(settings.sanitizedOverlayLiquidRefraction * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidRefraction,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION..ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_REFRACTION,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidRefraction = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_dispersion),
                                            valueText = "${(settings.sanitizedOverlayLiquidDispersion * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidDispersion,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION..ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_DISPERSION,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidDispersion = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_highlight),
                                            valueText = "${(settings.sanitizedOverlayLiquidHighlight * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidHighlight,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT..ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_HIGHLIGHT,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidHighlight = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.tts_player_corner_radius),
                                            valueText = "${settings.sanitizedOverlayLiquidCornerRadiusDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidCornerRadiusDp,
                                            valueRange = cornerRadiusRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_CORNER_RADIUS_DP,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidCornerRadiusDp = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassTintSwatchRow(
                                            selectedHex = settings.overlayGlassTintHex,
                                            onSelectHex = { hex -> onUpdateSettings { it.copy(overlayGlassTintHex = hex) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassResetRow(
                                            chrome = chrome,
                                            onReset = {
                                                onUpdateSettings {
                                                    it.copy(
                                                        overlayLiquidBlurRadiusDp = ReaderSettings.DEFAULT_OVERLAY_LIQUID_BLUR_RADIUS_DP,
                                                        overlayLiquidDimLevel = ReaderSettings.DEFAULT_OVERLAY_LIQUID_DIM_LEVEL,
                                                        overlayLiquidTransparency = ReaderSettings.DEFAULT_OVERLAY_LIQUID_TRANSPARENCY,
                                                        overlayLiquidRefractionHeightDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                                                        overlayLiquidRefraction = ReaderSettings.DEFAULT_OVERLAY_LIQUID_REFRACTION,
                                                        overlayLiquidDispersion = ReaderSettings.DEFAULT_OVERLAY_LIQUID_DISPERSION,
                                                        overlayLiquidHighlight = ReaderSettings.DEFAULT_OVERLAY_LIQUID_HIGHLIGHT,
                                                        overlayLiquidCornerRadiusDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_CORNER_RADIUS_DP,
                                                        overlayGlassTintHex = null,
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                                1 -> {
                                    QuietGroupCard(chrome = chrome) {
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_bezel_width),
                                            valueText = "${settings.sanitizedOverlayLiquidLensRefractionHeightDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidLensRefractionHeightDp,
                                            valueRange = bezelRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LENS_REFRACTION_HEIGHT_DP,
                                            onValueChange = { v ->
                                                onUpdateSettings { it.copy(overlayLiquidLensRefractionHeightDp = v) }
                                            },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_refraction),
                                            valueText = "${(settings.sanitizedOverlayLiquidLensRefraction * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidLensRefraction,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION..ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LENS_REFRACTION,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLensRefraction = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_dispersion),
                                            valueText = "${(settings.sanitizedOverlayLiquidLensDispersion * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidLensDispersion,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION..ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LENS_DISPERSION,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLensDispersion = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_highlight),
                                            valueText = "${(settings.sanitizedOverlayLiquidLensHighlight * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidLensHighlight,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT..ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LENS_HIGHLIGHT,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLensHighlight = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_wiggle),
                                            valueText = "${(settings.sanitizedOverlayLiquidWiggle * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidWiggle,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_WIGGLE..ReaderSettings.MAX_OVERLAY_LIQUID_WIGGLE,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_WIGGLE,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidWiggle = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassResetRow(
                                            chrome = chrome,
                                            onReset = {
                                                onUpdateSettings {
                                                    it.copy(
                                                        overlayLiquidLensRefractionHeightDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LENS_REFRACTION_HEIGHT_DP,
                                                        overlayLiquidLensRefraction = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LENS_REFRACTION,
                                                        overlayLiquidLensDispersion = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LENS_DISPERSION,
                                                        overlayLiquidLensHighlight = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LENS_HIGHLIGHT,
                                                        overlayLiquidWiggle = ReaderSettings.DEFAULT_OVERLAY_LIQUID_WIGGLE,
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                                2 -> {
                                    val minLargeBlur = ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP
                                    val maxLargeBlur = ReaderSettings.MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP
                                    val largeBlurRange = minLargeBlur..maxLargeBlur
                                    QuietGroupCard(chrome = chrome) {
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.tts_player_blur_radius),
                                            valueText = "${settings.sanitizedOverlayLiquidLargeBlurRadiusDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidLargeBlurRadiusDp,
                                            valueRange = largeBlurRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLargeBlurRadiusDp = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.tts_player_dimness),
                                            valueText = "${(settings.sanitizedOverlayLiquidLargeDimLevel * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidLargeDimLevel,
                                            valueRange = dimRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_DIM_LEVEL,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLargeDimLevel = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        val largeTintStrength =
                                            (1f - settings.sanitizedOverlayLiquidLargeTransparency).coerceIn(0f, 0.95f)
                                        val defaultLargeTintStrength =
                                            (1f - ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_TRANSPARENCY).coerceIn(0f, 0.95f)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_tint_strength),
                                            valueText = "${(largeTintStrength * 100f).roundToInt()}%",
                                            value = largeTintStrength,
                                            valueRange = tintStrengthRange,
                                            defaultValue = defaultLargeTintStrength,
                                            onValueChange = { strength ->
                                                onUpdateSettings {
                                                    it.copy(overlayLiquidLargeTransparency = (1f - strength).coerceIn(0f, 1f))
                                                }
                                            },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_bezel_width),
                                            valueText = "${settings.sanitizedOverlayLiquidLargeRefractionHeightDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidLargeRefractionHeightDp,
                                            valueRange = bezelRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_REFRACTION_HEIGHT_DP,
                                            onValueChange = { v ->
                                                onUpdateSettings { it.copy(overlayLiquidLargeRefractionHeightDp = v) }
                                            },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_refraction),
                                            valueText = "${(settings.sanitizedOverlayLiquidLargeRefraction * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidLargeRefraction,
                                            valueRange = refractionRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_REFRACTION,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLargeRefraction = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_dispersion),
                                            valueText = "${(settings.sanitizedOverlayLiquidLargeDispersion * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidLargeDispersion,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION..ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_DISPERSION,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLargeDispersion = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_highlight),
                                            valueText = "${(settings.sanitizedOverlayLiquidLargeHighlight * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidLargeHighlight,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT..ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_HIGHLIGHT,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLargeHighlight = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.tts_player_corner_radius),
                                            valueText = "${settings.sanitizedOverlayLiquidLargeCornerRadiusDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidLargeCornerRadiusDp,
                                            valueRange = cornerRadiusRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_CORNER_RADIUS_DP,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidLargeCornerRadiusDp = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassTintSwatchRow(
                                            selectedHex = settings.overlayGlassTintHex,
                                            onSelectHex = { hex -> onUpdateSettings { it.copy(overlayGlassTintHex = hex) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassResetRow(
                                            chrome = chrome,
                                            onReset = {
                                                onUpdateSettings {
                                                    it.copy(
                                                        overlayLiquidLargeBlurRadiusDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP,
                                                        overlayLiquidLargeDimLevel =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_DIM_LEVEL,
                                                        overlayLiquidLargeTransparency =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_TRANSPARENCY,
                                                        overlayLiquidLargeRefractionHeightDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_REFRACTION_HEIGHT_DP,
                                                        overlayLiquidLargeRefraction =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_REFRACTION,
                                                        overlayLiquidLargeDispersion =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_DISPERSION,
                                                        overlayLiquidLargeHighlight =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_HIGHLIGHT,
                                                        overlayLiquidLargeCornerRadiusDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_LARGE_CORNER_RADIUS_DP,
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                                else -> {
                                    val minPopupBlur = ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP
                                    val maxPopupBlur = ReaderSettings.MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP
                                    val popupBlurRange = minPopupBlur..maxPopupBlur
                                    val minTintStrength = ReaderSettings.MIN_OVERLAY_LIQUID_POPUP_TINT_STRENGTH
                                    val maxTintStrength = ReaderSettings.MAX_OVERLAY_LIQUID_POPUP_TINT_STRENGTH
                                    val tintStrengthRange = minTintStrength..maxTintStrength
                                    QuietGroupCard(chrome = chrome) {
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.tts_player_blur_radius),
                                            valueText = "${settings.sanitizedOverlayLiquidPopupBlurRadiusDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidPopupBlurRadiusDp,
                                            valueRange = popupBlurRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_BLUR_RADIUS_DP,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidPopupBlurRadiusDp = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_tint_strength),
                                            valueText = "${(settings.sanitizedOverlayLiquidPopupTintStrength * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidPopupTintStrength,
                                            valueRange = tintStrengthRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_TINT_STRENGTH,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidPopupTintStrength = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_bezel_width),
                                            valueText = "${settings.sanitizedOverlayLiquidPopupRefractionHeightDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidPopupRefractionHeightDp,
                                            valueRange = bezelRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_REFRACTION_HEIGHT_DP,
                                            onValueChange = { v ->
                                                onUpdateSettings { it.copy(overlayLiquidPopupRefractionHeightDp = v) }
                                            },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_refraction),
                                            valueText = "${(settings.sanitizedOverlayLiquidPopupRefraction * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidPopupRefraction,
                                            valueRange = refractionRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_REFRACTION,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidPopupRefraction = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_dispersion),
                                            valueText = "${(settings.sanitizedOverlayLiquidPopupDispersion * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidPopupDispersion,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION..ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_DISPERSION,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidPopupDispersion = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.glass_studio_highlight),
                                            valueText = "${(settings.sanitizedOverlayLiquidPopupHighlight * 100f).roundToInt()}%",
                                            value = settings.sanitizedOverlayLiquidPopupHighlight,
                                            valueRange =
                                                ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT..ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_HIGHLIGHT,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidPopupHighlight = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassSliderRow(
                                            label = stringResource(UiR.string.tts_player_corner_radius),
                                            valueText = "${settings.sanitizedOverlayLiquidPopupCornerRadiusDp.roundToInt()}dp",
                                            value = settings.sanitizedOverlayLiquidPopupCornerRadiusDp,
                                            valueRange = cornerRadiusRange,
                                            defaultValue = ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_CORNER_RADIUS_DP,
                                            onValueChange = { v -> onUpdateSettings { it.copy(overlayLiquidPopupCornerRadiusDp = v) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassTintSwatchRow(
                                            selectedHex = settings.overlayLiquidPopupTintHex,
                                            onSelectHex = { hex -> onUpdateSettings { it.copy(overlayLiquidPopupTintHex = hex) } },
                                            chrome = chrome,
                                        )
                                        QuietHairlineDivider(chrome)
                                        GlassResetRow(
                                            chrome = chrome,
                                            onReset = {
                                                onUpdateSettings {
                                                    it.copy(
                                                        overlayLiquidPopupBlurRadiusDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_BLUR_RADIUS_DP,
                                                        overlayLiquidPopupTintStrength =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_TINT_STRENGTH,
                                                        overlayLiquidPopupDimLevel =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_DIM_LEVEL,
                                                        overlayLiquidPopupRefractionHeightDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_REFRACTION_HEIGHT_DP,
                                                        overlayLiquidPopupRefraction =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_REFRACTION,
                                                        overlayLiquidPopupDispersion =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_DISPERSION,
                                                        overlayLiquidPopupHighlight =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_HIGHLIGHT,
                                                        overlayLiquidPopupCornerRadiusDp =
                                                            ReaderSettings.DEFAULT_OVERLAY_LIQUID_POPUP_CORNER_RADIUS_DP,
                                                        overlayLiquidPopupTintHex = null,
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(spacing.lg))
        }

        // Layer 2: Sticky live preview stage that docks to the top as the title bar scrolls away
        Column(
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsTopHeight(WindowInsets.statusBarsIgnoringVisibility)
                        .background(chrome.bg),
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(topBarSpacerDp)
                        .background(chrome.bg),
            )
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(chrome.bg)
                        .onSizeChanged { size ->
                            if (scrollState.value == 0 && size.height > 0) {
                                expandedStageHeightPx = size.height
                            }
                        }.padding(
                            horizontal = spacing.md,
                            vertical = lerp(spacing.sm, spacing.xs, dockFraction),
                        ),
            ) {
                GlassStudioLivePreview(
                    isGlass = isGlass,
                    isLiquid = isLiquid,
                    activeLiquidTab = liquidTabIndex,
                    floatingPill = settings.floatingLibraryBottomBar,
                    config = previewConfig,
                    chrome = previewChrome,
                    previewHeight = previewHeight,
                )
                GlassPreviewThemeToggle(
                    isDark = previewIsDark,
                    onSelectDark = { previewIsDark = it },
                    chrome = chrome,
                    modifier = Modifier.align(Alignment.End).padding(top = 6.dp),
                )
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        chrome.bg.copy(alpha = 0.90f * separatorAlpha),
                                        chrome.bg.copy(alpha = 0f),
                                    ),
                            ),
                        ),
            )
        }

        // Layer 3: Top bar — title and back button scroll up & fade out as the preview docks
        if (titleAlpha > 0.01f) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                        .height(GLASS_TOP_BAR_HEIGHT_DP)
                        .graphicsLayer {
                            translationY = -titleScrollOffsetPx
                            alpha = titleAlpha
                        },
            ) {
                ReaderBackButton(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.CenterStart),
                ) {
                    Icon(
                        imageVector = Lucide.ArrowLeft,
                        contentDescription = stringResource(UiR.string.action_back),
                        tint = chrome.ink,
                    )
                }
                Text(
                    text = stringResource(UiR.string.glass_studio_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 60.dp, end = 20.dp)
                            .clickable(
                                enabled = titleAlpha > 0.05f,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onBack,
                            ).padding(vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun GlassStudioLivePreview(
    isGlass: Boolean,
    isLiquid: Boolean,
    activeLiquidTab: Int,
    floatingPill: Boolean,
    config: QuietGlassStyleConfig,
    chrome: QuietChromeTokens,
    previewHeight: Dp = GLASS_PREVIEW_EXPANDED_HEIGHT_DP,
) {
    val backdropState = rememberQuietGlassBackdropState()
    var previewTab by remember { mutableStateOf("library") }
    val previewShape = RoundedCornerShape(18.dp)
    val showLargeAreaPreview = isLiquid && activeLiquidTab == 2
    val showPopupPreview = isLiquid && activeLiquidTab == 3
    val cardRadius =
        when {
            showPopupPreview -> config.liquidPopupCornerRadiusDp.dp
            showLargeAreaPreview -> config.liquidLargeCornerRadiusDp.dp
            isLiquid -> config.liquidCornerRadiusDp.dp
            else -> 18.dp
        }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(previewHeight)
                .clip(previewShape)
                .border(1.dp, chrome.border, previewShape),
    ) {
        // Backdrop content: dense multi-line prose for Large Area preview, or bookshelf + reading text for Regular / Active lens
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .captureQuietGlassBackdrop(
                        state = backdropState,
                        enabled = isGlass,
                        captureVitro = isLiquid,
                        captureFrosted = isGlass && !isLiquid,
                    ).background(chrome.bg),
        ) {
            if (showLargeAreaPreview || showPopupPreview) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Chapter VII · The Glass Observatory", // i18n-ignore
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        maxLines = 1,
                    )
                    Text(
                        text =
                            "At dusk the gallery fell quiet, save for the faint click of pages turning beneath " +
                                "the arched clerestory. Long lines of serif type stretched from margin to margin, " +
                                "testing how a broad frosted sheet softens dense prose without sacrificing legibility. " +
                                "Every paragraph carried footnotes, dates, and crisp punctuation right underneath the panel, " +
                                "making higher blur and gentle tinting essential for comfortable reading overlays.", // i18n-ignore
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.ink.copy(alpha = 0.88f),
                        overflow = TextOverflow.Clip,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Chapter VII · The Glass Observatory", // i18n-ignore
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        maxLines = 1,
                    )
                    Text(
                        text =
                            "Sunlight bent smoothly across the curved lens while rows of cloth-bound volumes " +
                                "shifted softly beneath the floating bar in the quiet reading room.", // i18n-ignore
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.ink.copy(alpha = 0.82f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val coverGradients =
                            listOf(
                                Triple("VOL I", listOf(Color(0xFF1D3557), Color(0xFF457B9D)), Color.White),
                                Triple("VOL II", listOf(Color(0xFF6B2D38), Color(0xFFA64B58)), Color.White),
                                Triple("VOL III", listOf(Color(0xFF284B3C), Color(0xFF4C7C66)), Color.White),
                                Triple("VOL IV", listOf(Color(0xFFE9DFCE), Color(0xFFD5C5AA)), Color(0xFF2B241B)),
                            )
                        for ((label, colors, inkCol) in coverGradients) {
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Brush.verticalGradient(colors))
                                        .padding(horizontal = 6.dp, vertical = 8.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = inkCol.copy(alpha = 0.72f),
                                        maxLines = 1,
                                    )
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .height(2.dp)
                                                .background(inkCol.copy(alpha = 0.35f)),
                                    )
                                    Text(
                                        text = "EDITION", // i18n-ignore
                                        style = MaterialTheme.typography.labelSmall,
                                        color = inkCol.copy(alpha = 0.55f),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Foreground live glass surfaces
        CompositionLocalProvider(
            LocalQuietGlassBackdrop provides backdropState,
            LocalQuietGlassEnabled provides isGlass,
            LocalQuietGlassLiquid provides isLiquid,
            LocalQuietGlassConfig provides config,
        ) {
            if (showPopupPreview) {
                QuietGlassSurface(
                    chrome = chrome,
                    shape = RoundedCornerShape(cardRadius),
                    color = chrome.surface,
                    contentColor = chrome.ink,
                    border = BorderStroke(1.dp, chrome.borderSubtle),
                    shadowElevation = 18.dp,
                    isTextOverlay = true,
                    tier = QuietGlassTier.POPUP,
                    modifier =
                        Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    val adaptiveInk = LocalQuietGlassContentColor.current
                    val titleInk = adaptiveInk ?: chrome.ink
                    val subInk = adaptiveInk?.copy(alpha = 0.78f) ?: chrome.inkMuted
                    val accentInk = resolveAdaptiveGlassAccent(chrome.accent, adaptiveInk, chrome.isDark)
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.glass_studio_preview_popup_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = titleInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(UiR.string.glass_studio_preview_popup_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = subInk,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(UiR.string.glass_studio_preview_popup_cancel),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = subInk,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                            Box(
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(accentInk)
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.glass_studio_preview_popup_confirm),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (accentInk.luminance() > 0.5f) Color(0xFF1A1714) else Color.White,
                                )
                            }
                        }
                    }
                }
            } else if (showLargeAreaPreview) {
                QuietGlassSurface(
                    chrome = chrome,
                    shape = RoundedCornerShape(cardRadius),
                    color = chrome.surface,
                    contentColor = chrome.ink,
                    border = BorderStroke(1.dp, chrome.borderSubtle),
                    shadowElevation = 12.dp,
                    isTextOverlay = true,
                    modifier =
                        Modifier
                            .align(Alignment.Center)
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    val adaptiveInk = LocalQuietGlassContentColor.current
                    val titleInk = adaptiveInk ?: chrome.ink
                    val subInk = adaptiveInk?.copy(alpha = 0.76f) ?: chrome.inkMuted
                    val accentInk = resolveAdaptiveGlassAccent(chrome.accent, adaptiveInk, chrome.isDark)
                    Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.Sparkles,
                                contentDescription = null,
                                tint = accentInk,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(UiR.string.glass_studio_preview_large_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = titleInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = stringResource(UiR.string.glass_studio_preview_large_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = subInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(titleInk.copy(alpha = 0.12f)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Ch. 7 · The Glass Observatory", // i18n-ignore
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = accentInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "64%", // i18n-ignore
                                style = MaterialTheme.typography.labelSmall,
                                color = subInk,
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else {
                QuietGlassSurface(
                    chrome = chrome,
                    shape = RoundedCornerShape(cardRadius),
                    color = chrome.surface,
                    contentColor = chrome.ink,
                    border = BorderStroke(1.dp, chrome.borderSubtle),
                    shadowElevation = 10.dp,
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    val adaptiveInk = LocalQuietGlassContentColor.current
                    val titleInk = adaptiveInk ?: chrome.ink
                    val subInk = adaptiveInk?.copy(alpha = 0.74f) ?: chrome.inkMuted
                    val accentInk = resolveAdaptiveGlassAccent(chrome.accent, adaptiveInk, chrome.isDark)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.Sparkles,
                            contentDescription = null,
                            tint = accentInk,
                            modifier = Modifier.size(18.dp),
                        )
                        val previewTitleRes =
                            when {
                                !isGlass -> UiR.string.glass_studio_preview_solid_title
                                isLiquid -> UiR.string.glass_studio_preview_card_title
                                else -> UiR.string.glass_studio_preview_frosted_title
                            }
                        val previewSubRes =
                            when {
                                !isGlass -> UiR.string.glass_studio_preview_solid_sub
                                isLiquid -> UiR.string.glass_studio_preview_card_sub
                                else -> UiR.string.glass_studio_preview_frosted_sub
                            }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(previewTitleRes),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = titleInk,
                                maxLines = 1,
                            )
                            Text(
                                text = stringResource(previewSubRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = subInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                LibraryBottomBar(
                    enabledItems = setOf("collections", "sources", "settings"),
                    activeKey = previewTab,
                    floatingPill = floatingPill,
                    onLibrary = { previewTab = "library" },
                    onCollections = { previewTab = "collections" },
                    onSources = { previewTab = "sources" },
                    onSettings = { previewTab = "settings" },
                    applyNavigationBarsPadding = false,
                    chrome = chrome,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

@Composable
private fun GlassPreviewThemeToggle(
    isDark: Boolean,
    onSelectDark: (Boolean) -> Unit,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .clip(CircleShape)
                .background(chrome.groupBg)
                .border(1.dp, chrome.borderSubtle, CircleShape)
                .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val items =
            listOf(
                Triple(false, Lucide.Sun, stringResource(UiR.string.glass_studio_preview_light)),
                Triple(true, Lucide.Moon, stringResource(UiR.string.glass_studio_preview_dark)),
            )
        for ((darkOption, icon, label) in items) {
            val selected = isDark == darkOption
            Row(
                modifier =
                    Modifier
                        .clip(CircleShape)
                        .background(if (selected) chrome.accent.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onSelectDark(darkOption) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) chrome.accent else chrome.inkMuted,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) chrome.accent else chrome.inkMuted,
                )
            }
        }
    }
}

@Composable
private fun GlassSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    onValueChange: (Float) -> Unit,
    chrome: QuietChromeTokens,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = chrome.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(108.dp),
        )
        QuietThinSlider(
            value = value,
            onValueChange = onValueChange,
            chrome = chrome,
            modifier = Modifier.weight(1f),
            valueRange = valueRange,
            defaultValue = defaultValue,
            height = 30.dp,
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 38.dp),
        )
    }
}

@Composable
private fun GlassTintSwatchRow(
    selectedHex: String?,
    onSelectHex: (String?) -> Unit,
    chrome: QuietChromeTokens,
) {
    val swatches =
        listOf(
            null to stringResource(UiR.string.glass_studio_tint_auto),
            GLASS_TINT_THEME to stringResource(UiR.string.glass_studio_tint_theme),
            "#FFFFFF" to null,
            "#F5EFE6" to null,
            "#1B1E24" to null,
            "#2A4D69" to null,
            "#355E4B" to null,
            "#5C4033" to null,
        )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(UiR.string.glass_studio_tint_color),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = chrome.ink,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for ((hex, chipLabel) in swatches) {
                val isSelected =
                    if (hex == null) {
                        selectedHex.isNullOrBlank()
                    } else {
                        selectedHex.equals(hex, ignoreCase = true)
                    }
                if (hex == null || hex == GLASS_TINT_THEME) {
                    Row(
                        modifier =
                            Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) chrome.accent.copy(alpha = 0.14f) else chrome.surface)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) chrome.accent else chrome.border,
                                    shape = CircleShape,
                                ).clickable { onSelectHex(hex) }
                                .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (hex == GLASS_TINT_THEME) {
                            Canvas(
                                modifier =
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .border(0.75.dp, chrome.border, CircleShape),
                            ) {
                                drawArc(
                                    color = Color.White,
                                    startAngle = 135f,
                                    sweepAngle = 180f,
                                    useCenter = true,
                                )
                                drawArc(
                                    color = Color.Black,
                                    startAngle = 315f,
                                    sweepAngle = 180f,
                                    useCenter = true,
                                )
                            }
                        }
                        Text(
                            text = chipLabel.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) chrome.accent else chrome.ink,
                        )
                    }
                } else {
                    val swatchColor = parseGlassTintHex(hex) ?: chrome.surface
                    val checkTint = if (swatchColor.luminance() > 0.5f) Color(0xFF1A1714) else Color.White
                    Box(
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) chrome.accent else chrome.border,
                                    shape = CircleShape,
                                ).clickable { onSelectHex(hex) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Lucide.Check,
                                contentDescription = null,
                                tint = checkTint,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassResetRow(
    chrome: QuietChromeTokens,
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        TextButton(onClick = onReset) {
            Icon(
                imageVector = Lucide.RotateCcw,
                contentDescription = null,
                tint = chrome.accent,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(UiR.string.glass_studio_reset_mode),
                style = MaterialTheme.typography.labelLarge,
                color = chrome.accent,
            )
        }
    }
}

private val GLASS_TOP_BAR_HEIGHT_DP = 56.dp
private val GLASS_PREVIEW_EXPANDED_HEIGHT_DP = 216.dp
private val GLASS_PREVIEW_DOCKED_HEIGHT_DP = 180.dp
private val GLASS_SEPARATOR_REVEAL_SCROLL_DP = 28.dp
