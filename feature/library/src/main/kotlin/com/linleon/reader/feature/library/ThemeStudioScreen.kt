package com.linleon.reader.feature.library

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.CUSTOM_CURRENT_ILLUSTRATION_ID
import com.linleon.reader.core.ui.components.QuietAmbientIllustrationCanvas
import com.linleon.reader.core.ui.components.QuietAmbientThemeCard
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietPaletteSlider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.QuietThemeArtworkOptions
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.CustomTextureStore
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.core.ui.theme.localizedLabel
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.CustomBackgroundTexture
import com.linleon.reader.model.CustomThemePreset
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Dedicated secondary Theme Customization Studio screen reachable from Settings
 * or directly from the Reader Theme drawer ("Customize"). Pressing Back pops
 * cleanly back to whichever screen opened it.
 */
@Composable
fun ThemeStudioScreen(
    settings: ReaderSettings,
    accentColorHex: String?,
    onBack: () -> Unit,
    onUpdateAccentColor: (String?) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
    appIconPreview: (@Composable (aliasSuffix: String, modifier: Modifier) -> Unit)? = null,
) {
    val spacing = LocalReaderSpacing.current
    val context = LocalContext.current
    val systemDark = LocalReaderIsDark.current
    val resolved = remember(settings, systemDark) { ReaderThemeResolver.resolve(settings, systemDark) }
    val activeAccentHex = accentColorHex?.takeIf { ReaderSettings.isValidHexColor(it) } ?: "#8C98A0"
    val chrome =
        remember(resolved, activeAccentHex) {
            QuietReaderPalettes.deriveChrome(
                bgHex = resolved.backgroundHex,
                inkHex = resolved.textHex,
                accentHex = activeAccentHex,
            )
        }
    var activeAppIcon by remember(context) { mutableStateOf(currentAppIconVariant(context)) }
    var editingDark by remember(resolved.isDark) { mutableStateOf(resolved.isDark) }
    val lightPair = remember(settings) { ReaderThemeResolver.resolvedLightPair(settings) }
    val darkPair = remember(settings) { ReaderThemeResolver.resolvedDarkPair(settings) }
    val (editingBgHex, editingInkHex) = if (editingDark) darkPair else lightPair

    // Preserve the paper hue anchor while dragging Paper base lightness so deep dark drags never lose hue.
    var paperHueAnchorHex by remember(editingDark) { mutableStateOf(editingBgHex) }
    val activeSavedPreset =
        settings.activeCustomPresetId?.let { activeId ->
            settings.savedThemePresets.firstOrNull { it.id == activeId }
        }
    val latestSavedPreset = activeSavedPreset ?: settings.savedThemePresets.lastOrNull()
    val previewIllustrationId =
        activeSavedPreset?.illustrationId
            ?: latestSavedPreset?.illustrationId
            ?: CUSTOM_CURRENT_ILLUSTRATION_ID

    val studioContainerColor = if (resolved.isDark && settings.oledPureBlack) Color.Black else chrome.surface

    Scaffold(
        modifier = modifier,
        containerColor = studioContainerColor,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_theme_customization),
                containerColor = studioContainerColor,
                titleContentColor = chrome.ink,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Lucide.ChevronLeft, contentDescription = stringResource(UiR.string.action_back), tint = chrome.ink)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            ThemeStudioPinnedPreview(
                editingDark = editingDark,
                onEditingDarkChange = { nextDark ->
                    editingDark = nextDark
                    paperHueAnchorHex = if (nextDark) darkPair.first else lightPair.first
                },
                editingBgHex = editingBgHex,
                editingInkHex = editingInkHex,
                activeAccentHex = activeAccentHex,
                settings = settings,
                isPaperDark = resolved.isDark,
                illustrationId = previewIllustrationId,
                chrome = chrome,
                onUpdateSettings = onUpdateSettings,
                modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.xs),
            )
            QuietHairlineDivider(chrome)

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ThemeStudioPresetsSection(
                    settings = settings,
                    resolvedBgHex = resolved.backgroundHex,
                    resolvedInkHex = resolved.textHex,
                    isPaperDark = resolved.isDark,
                    systemDark = systemDark,
                    activeAccentHex = activeAccentHex,
                    editingDark = editingDark,
                    chrome = chrome,
                    onPaperAnchorChange = { paperHueAnchorHex = it },
                    onUpdateAccentColor = onUpdateAccentColor,
                    onUpdateSettings = onUpdateSettings,
                )

                ThemeStudioPaletteCard(
                    editingDark = editingDark,
                    isPaperDark = resolved.isDark,
                    editingBgHex = editingBgHex,
                    editingInkHex = editingInkHex,
                    paperHueAnchorHex = paperHueAnchorHex,
                    accentColorHex = accentColorHex,
                    activeAccentHex = activeAccentHex,
                    chrome = chrome,
                    onPaperAnchorChange = { paperHueAnchorHex = it },
                    onUpdateAccentColor = onUpdateAccentColor,
                    onUpdateSettings = onUpdateSettings,
                )

                ThemeStudioTextureCard(
                    settings = settings,
                    resolvedBgHex = editingBgHex,
                    chrome = chrome,
                    onUpdateSettings = onUpdateSettings,
                )

                ThemeStudioDisplayEnhancementsCard(
                    settings = settings,
                    chrome = chrome,
                    onUpdateSettings = onUpdateSettings,
                )

                ThemeStudioSavePresetCard(
                    settings = settings,
                    isPaperDark = resolved.isDark,
                    editingDark = editingDark,
                    lightPair = lightPair,
                    darkPair = darkPair,
                    editingBgHex = editingBgHex,
                    editingInkHex = editingInkHex,
                    activeAccentHex = activeAccentHex,
                    chrome = chrome,
                    onFlipDayNight = {
                        val nextDark = !editingDark
                        editingDark = nextDark
                        paperHueAnchorHex = if (nextDark) darkPair.first else lightPair.first
                    },
                    onApplySavedPreset = { saved ->
                        paperHueAnchorHex = saved.backgroundHexFor(editingDark)
                        onUpdateSettings { applySavedThemePreset(it, saved, resolved.isDark) }
                    },
                    onUpdateSettings = onUpdateSettings,
                )

                AppIconPickerCard(
                    activeIcon = activeAppIcon,
                    chrome = chrome,
                    appIconPreview = appIconPreview,
                    onSelectIcon = { variant ->
                        applyAppIconVariant(context, variant)
                        activeAppIcon = variant
                    },
                )
                Spacer(Modifier.height(spacing.lg))
            }
        }
    }
}

private enum class AppIconVariant(
    val aliasSuffix: String,
    val labelRes: Int,
    val bgColor: Color,
    val fgColor: Color,
    val isSimplified: Boolean = false,
) {
    AUTO(".LauncherClassic", UiR.string.settings_library_frame_auto, Color(0xFFF3EFE8), Color(0xFF2B2723)),
    LIGHT(".LauncherLight", UiR.string.reader_theme_light, Color(0xFFF3EFE8), Color(0xFF2B2723)),
    DARK(".LauncherDark", UiR.string.settings_dark, Color(0xFF1F272B), Color(0xFFECE9E2)),
    OAT_STUDY(".LauncherOatStudy", UiR.string.theme_preset_oat_ebony_name, Color(0xFFDCCFBE), Color(0xFF4E463E)),
    WARM_NIGHT(".LauncherWarmNight", UiR.string.theme_preset_warm_night_name, Color(0xFF231F1A), Color(0xFFC4B8A2)),
    SLATE(".LauncherSlate", UiR.string.theme_studio_app_icon_slate, Color(0xFF4A5C6B), Color(0xFFF4F1EC)),
    RIBBON_AUTO(
        ".LauncherRibbonAuto",
        UiR.string.settings_library_frame_auto,
        Color(0xFFEFEAE0),
        Color(0xFFB2956B),
        isSimplified = true,
    ),
    RIBBON_LIGHT(
        ".LauncherRibbonLight",
        UiR.string.reader_theme_light,
        Color(0xFFEFEAE0),
        Color(0xFFB09268),
        isSimplified = true,
    ),
    RIBBON_DARK(
        ".LauncherRibbonDark",
        UiR.string.settings_dark,
        Color(0xFF232830),
        Color(0xFFCFAF80),
        isSimplified = true,
    ),
    RIBBON_OAT_STUDY(
        ".LauncherRibbonOatStudy",
        UiR.string.theme_preset_oat_ebony_name,
        Color(0xFFE3D8CA),
        Color(0xFF634B39),
        isSimplified = true,
    ),
    RIBBON_WARM_NIGHT(
        ".LauncherRibbonWarmNight",
        UiR.string.theme_preset_warm_night_name,
        Color(0xFF26221D),
        Color(0xFFC99342),
        isSimplified = true,
    ),
    RIBBON_SLATE(
        ".LauncherRibbonSlate",
        UiR.string.theme_studio_app_icon_slate,
        Color(0xFF55697E),
        Color(0xFFDFD8C8),
        isSimplified = true,
    ),
}

@Volatile
private var cachedAppIconVariant: AppIconVariant? = null

suspend fun prewarmAppIconVariant(context: Context) {
    if (cachedAppIconVariant != null) return
    withContext(Dispatchers.IO) {
        currentAppIconVariant(context)
    }
}

internal fun currentAppIconAlias(context: Context): String = currentAppIconVariant(context).aliasSuffix

private fun currentAppIconVariant(context: Context): AppIconVariant {
    cachedAppIconVariant?.let { return it }
    val pm = context.packageManager
    val pkg = context.packageName
    val resolved =
        AppIconVariant.entries.firstOrNull { variant ->
            val state = pm.getComponentEnabledSetting(ComponentName(pkg, "$pkg${variant.aliasSuffix}"))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } ?: AppIconVariant.AUTO
    cachedAppIconVariant = resolved
    return resolved
}

private fun applyAppIconVariant(
    context: Context,
    selected: AppIconVariant,
) {
    cachedAppIconVariant = selected
    val pm = context.packageManager
    val pkg = context.packageName
    AppIconVariant.entries.forEach { variant ->
        val targetState =
            if (variant == selected) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
        runCatching {
            pm.setComponentEnabledSetting(
                ComponentName(pkg, "$pkg${variant.aliasSuffix}"),
                targetState,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}

@Composable
private fun AppIconPickerCard(
    activeIcon: AppIconVariant,
    chrome: QuietChromeTokens,
    appIconPreview: (@Composable (aliasSuffix: String, modifier: Modifier) -> Unit)?,
    onSelectIcon: (AppIconVariant) -> Unit,
) {
    val classicVariants = remember { AppIconVariant.entries.filterNot { it.isSimplified } }
    val simplifiedVariants = remember { AppIconVariant.entries.filter { it.isSimplified } }
    QuietGroupCard(chrome = chrome) {
        Text(
            text = stringResource(UiR.string.theme_studio_app_icon),
            style = MaterialTheme.typography.titleSmall,
            color = chrome.ink,
        )
        Text(
            text = stringResource(UiR.string.theme_studio_app_icon_desc),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        Text(
            text = stringResource(UiR.string.theme_studio_app_icon_classic),
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
            modifier = Modifier.padding(top = 4.dp),
        )
        AppIconVariantGrid(
            variants = classicVariants,
            activeIcon = activeIcon,
            chrome = chrome,
            appIconPreview = appIconPreview,
            onSelectIcon = onSelectIcon,
        )
        QuietHairlineDivider(chrome)
        Text(
            text = stringResource(UiR.string.theme_studio_app_icon_simplified),
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
        )
        AppIconVariantGrid(
            variants = simplifiedVariants,
            activeIcon = activeIcon,
            chrome = chrome,
            appIconPreview = appIconPreview,
            onSelectIcon = onSelectIcon,
        )
    }
}

@Composable
private fun AppIconVariantGrid(
    variants: List<AppIconVariant>,
    activeIcon: AppIconVariant,
    chrome: QuietChromeTokens,
    appIconPreview: (@Composable (aliasSuffix: String, modifier: Modifier) -> Unit)?,
    onSelectIcon: (AppIconVariant) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        variants.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowItems.forEach { variant ->
                    val selected = variant == activeIcon
                    val tileShape = RoundedCornerShape(14.dp)
                    Column(
                        modifier =
                            Modifier
                                .weight(1f)
                                .clip(tileShape)
                                .clickable { onSelectIcon(variant) }
                                .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(56.dp)
                                        .clip(tileShape)
                                        .background(variant.bgColor)
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) chrome.accent else chrome.borderSubtle,
                                            shape = tileShape,
                                        ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (appIconPreview != null) {
                                    appIconPreview(variant.aliasSuffix, Modifier.fillMaxSize())
                                } else {
                                    Icon(
                                        imageVector = Lucide.BookOpen,
                                        contentDescription = stringResource(variant.labelRes),
                                        tint = variant.fgColor,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                            if (selected) {
                                Box(
                                    modifier =
                                        Modifier
                                            .padding(3.dp)
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(chrome.accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Lucide.Check,
                                        contentDescription = null,
                                        tint = chrome.surface,
                                        modifier = Modifier.size(11.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = stringResource(variant.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) chrome.accent else chrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeStudioPinnedPreview(
    editingDark: Boolean,
    onEditingDarkChange: (Boolean) -> Unit,
    editingBgHex: String,
    editingInkHex: String,
    activeAccentHex: String,
    settings: ReaderSettings,
    isPaperDark: Boolean,
    illustrationId: String,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewRatio = QuietReaderPalettes.contrastRatio(editingBgHex, editingInkHex)
    val previewBadgeLabel =
        when {
            previewRatio >= 7.0 -> stringResource(UiR.string.theme_studio_contrast_aaa)
            previewRatio >= 4.5 -> stringResource(UiR.string.theme_studio_contrast_aa)
            else -> stringResource(UiR.string.theme_studio_contrast_low)
        }
    val previewContrastText = "${"%.1f".format(previewRatio)}:1 · $previewBadgeLabel"

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuietSegmentedControl(
                items = listOf(stringResource(UiR.string.reader_theme_light), stringResource(UiR.string.settings_dark)),
                selectedIndex = if (editingDark) 1 else 0,
                onSelect = { idx -> onEditingDarkChange(idx == 1) },
                chrome = chrome,
                modifier = Modifier.weight(1f),
            )
            if (previewRatio < 4.5) {
                StudioPill(
                    label = stringResource(UiR.string.theme_studio_soft_fix),
                    selected = true,
                    chrome = chrome,
                    onClick = {
                        val optimized = QuietReaderPalettes.autoOptimizeInkHex(editingBgHex, editingInkHex)
                        onUpdateSettings { current ->
                            updateCustomPaletteSlot(
                                current = current,
                                forDark = editingDark,
                                bgHex = editingBgHex,
                                textHex = optimized,
                                isCurrentlyDark = isPaperDark,
                            )
                        }
                    },
                )
            } else {
                Text(
                    text = "$editingBgHex · $editingInkHex",
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                    maxLines = 1,
                )
            }
        }
        PaletteLivePreviewSurface(
            bgHex = editingBgHex,
            inkHex = editingInkHex,
            accentHex = activeAccentHex,
            texture = settings.backgroundTexture,
            textureIntensity = settings.sanitizedTextureIntensity,
            textureScale = settings.sanitizedTextureScale,
            customTexture = settings.activeCustomTexture,
            isDarkSlot = editingDark,
            illustrationId = illustrationId,
            badgeText = previewContrastText,
            chrome = chrome,
        )
    }
}

@Composable
private fun ThemeStudioPresetsSection(
    settings: ReaderSettings,
    resolvedBgHex: String,
    resolvedInkHex: String,
    isPaperDark: Boolean,
    systemDark: Boolean,
    activeAccentHex: String,
    editingDark: Boolean,
    chrome: QuietChromeTokens,
    onPaperAnchorChange: (String) -> Unit,
    onUpdateAccentColor: (String?) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val featuredPresets = QuietReaderPalettes.readingPresets
    val activeMode = remember(settings) { ReaderThemeResolver.effectiveThemeMode(settings) }
    val lightPair = remember(settings) { ReaderThemeResolver.resolvedLightPair(settings) }
    val darkPair = remember(settings) { ReaderThemeResolver.resolvedDarkPair(settings) }
    val underlyingBgHex = if (isPaperDark) darkPair.first else lightPair.first
    val underlyingInkHex = if (isPaperDark) darkPair.second else lightPair.second

    val isBuiltInPresetSelected =
        settings.activeCustomPresetId == null &&
            featuredPresets.any { preset ->
                underlyingBgHex.equals(preset.backgroundHexFor(isPaperDark), ignoreCase = true) &&
                    underlyingInkHex.equals(preset.textHexFor(isPaperDark), ignoreCase = true)
            }
    val activeSavedPreset =
        settings.activeCustomPresetId?.let { activeId ->
            settings.savedThemePresets.firstOrNull { it.id == activeId }
        }
    val latestSavedPreset = activeSavedPreset ?: settings.savedThemePresets.lastOrNull()
    val isCustomActive =
        !isBuiltInPresetSelected &&
            (activeSavedPreset != null || settings.themePreset == ReaderThemePreset.CUSTOM)

    val modeOptions = listOf(AppThemeMode.LIGHT, AppThemeMode.DARK, AppThemeMode.SYSTEM)
    val modeLabels =
        listOf(
            stringResource(UiR.string.reader_theme_light),
            stringResource(UiR.string.settings_dark),
            stringResource(UiR.string.reader_theme_system),
        )
    QuietSegmentedControl(
        items = modeLabels,
        selectedIndex = modeOptions.indexOf(activeMode).coerceAtLeast(0),
        onSelect = { index ->
            val nextMode = modeOptions[index]
            onUpdateSettings { current ->
                val curLight = ReaderThemeResolver.resolvedLightPair(current)
                val curDark = ReaderThemeResolver.resolvedDarkPair(current)
                val targetDark =
                    when (nextMode) {
                        AppThemeMode.DARK -> true
                        AppThemeMode.LIGHT -> false
                        AppThemeMode.SYSTEM -> systemDark
                    }
                val (targetBg, targetFg) = if (targetDark) curDark else curLight
                current.copy(
                    readerThemeMode = nextMode,
                    followSystemTheme = nextMode == AppThemeMode.SYSTEM,
                    themePreset = ReaderThemePreset.CUSTOM,
                    customBackgroundHex = targetBg,
                    customTextHex = targetFg,
                    lightBackgroundHex = curLight.first,
                    lightTextHex = curLight.second,
                    darkBackgroundHex = curDark.first,
                    darkTextHex = curDark.second,
                )
            }
        },
        chrome = chrome,
    )

    StudioSectionLabel(stringResource(UiR.string.theme_studio_ambient_themes), chrome)
    featuredPresets.chunked(2).forEach { rowPresets ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            rowPresets.forEach { preset ->
                val presetBgHex = preset.backgroundHexFor(isPaperDark)
                val presetInkHex = preset.textHexFor(isPaperDark)
                val presetAccentHex = preset.accentHexFor(isPaperDark)
                val isSelected =
                    settings.activeCustomPresetId == null &&
                        underlyingBgHex.equals(presetBgHex, ignoreCase = true) &&
                        underlyingInkHex.equals(presetInkHex, ignoreCase = true)
                QuietAmbientThemeCard(
                    preset = preset,
                    bgHex = presetBgHex,
                    accentHex = presetAccentHex,
                    inkHex = presetInkHex,
                    selected = isSelected,
                    chrome = chrome,
                    onClick = {
                        onPaperAnchorChange(preset.backgroundHexFor(editingDark))
                        onUpdateSettings { current ->
                            val mode = ReaderThemeResolver.effectiveThemeMode(current)
                            val recommendedTexture = preset.recommendedTexture
                            val applyRecommendedTexture =
                                recommendedTexture != null && current.backgroundTexture == BackgroundTexture.NONE
                            current.copy(
                                readerThemeMode = mode,
                                followSystemTheme = mode == AppThemeMode.SYSTEM,
                                themePreset = ReaderThemePreset.CUSTOM,
                                customBackgroundHex = presetBgHex,
                                customTextHex = presetInkHex,
                                lightBackgroundHex = preset.lightBackgroundHex,
                                lightTextHex = preset.lightTextHex,
                                darkBackgroundHex = preset.darkBackgroundHex,
                                darkTextHex = preset.darkTextHex,
                                accentColorHex = presetAccentHex,
                                backgroundTexture =
                                    if (applyRecommendedTexture) recommendedTexture else current.backgroundTexture,
                                backgroundTextureIntensity =
                                    if (applyRecommendedTexture) WARM_NIGHT_TEXTURE_INTENSITY else current.backgroundTextureIntensity,
                                activeCustomPresetId = null,
                            )
                        }
                        onUpdateAccentColor(presetAccentHex)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            if (rowPresets.size == 1) {
                val savedBgHex = latestSavedPreset?.backgroundHexFor(isPaperDark)
                val savedInkHex = latestSavedPreset?.textHexFor(isPaperDark)
                val customCardTitle =
                    when {
                        isCustomActive -> activeSavedPreset?.name ?: stringResource(UiR.string.theme_studio_tab_custom)
                        latestSavedPreset != null -> latestSavedPreset.name
                        else -> stringResource(UiR.string.theme_studio_tab_custom)
                    }
                val customCardSubtitle =
                    when {
                        isCustomActive -> "$resolvedBgHex · $resolvedInkHex"
                        savedBgHex != null && savedInkHex != null -> "$savedBgHex · $savedInkHex"
                        else -> stringResource(UiR.string.theme_studio_custom_card_sub)
                    }
                val customCardBgHex = if (isCustomActive) resolvedBgHex else savedBgHex ?: resolvedBgHex
                val customCardInkHex = if (isCustomActive) resolvedInkHex else savedInkHex ?: resolvedInkHex
                val customCardAccentHex =
                    when {
                        isCustomActive -> activeAccentHex
                        savedBgHex != null && savedInkHex != null ->
                            QuietReaderPalettes.mixHexColors(savedInkHex, savedBgHex, 0.42f)
                        else -> activeAccentHex
                    }
                val customCardIllustrationId =
                    when {
                        isCustomActive -> activeSavedPreset?.illustrationId ?: CUSTOM_CURRENT_ILLUSTRATION_ID
                        latestSavedPreset != null -> latestSavedPreset.illustrationId ?: CUSTOM_CURRENT_ILLUSTRATION_ID
                        else -> CUSTOM_CURRENT_ILLUSTRATION_ID
                    }
                QuietAmbientThemeCard(
                    title = customCardTitle,
                    subtitle = customCardSubtitle,
                    illustrationId = customCardIllustrationId,
                    bgHex = customCardBgHex,
                    accentHex = customCardAccentHex,
                    inkHex = customCardInkHex,
                    selected = isCustomActive,
                    chrome = chrome,
                    onClick = {
                        if (!isCustomActive && latestSavedPreset != null) {
                            onPaperAnchorChange(latestSavedPreset.backgroundHexFor(editingDark))
                            onUpdateSettings { applySavedThemePreset(it, latestSavedPreset, isPaperDark) }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ThemeStudioPaletteCard(
    editingDark: Boolean,
    isPaperDark: Boolean,
    editingBgHex: String,
    editingInkHex: String,
    paperHueAnchorHex: String,
    accentColorHex: String?,
    activeAccentHex: String,
    chrome: QuietChromeTokens,
    onPaperAnchorChange: (String) -> Unit,
    onUpdateAccentColor: (String?) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val lightnessStops =
        remember(paperHueAnchorHex, editingDark) {
            QuietReaderPalettes.paperLightnessStopsFor(paperHueAnchorHex, editingDark)
        }
    val warmthStops =
        remember(editingBgHex, editingDark) {
            QuietReaderPalettes.paperWarmthStopsFor(editingBgHex, editingDark)
        }
    val inkStops = if (editingDark) QuietReaderPalettes.inkDarkStops else QuietReaderPalettes.inkLightStops

    var lightnessPos by remember(editingBgHex, editingDark) {
        mutableFloatStateOf(QuietReaderPalettes.estimatePaperLightness(editingBgHex, editingDark))
    }
    var warmthPos by remember(editingBgHex, editingDark) {
        mutableFloatStateOf(QuietReaderPalettes.estimatePaperWarmth(editingBgHex, editingDark))
    }
    var inkPos by remember(editingInkHex, editingDark) {
        mutableFloatStateOf(QuietReaderPalettes.estimateSliderPosition(inkStops, editingInkHex))
    }
    var accentPos by remember(activeAccentHex) {
        mutableFloatStateOf(QuietReaderPalettes.estimateSliderPosition(QuietReaderPalettes.accentStops, activeAccentHex))
    }
    var showFineTune by remember { mutableStateOf(false) }

    QuietGroupCard(chrome = chrome) {
        Text(
            text = stringResource(UiR.string.theme_studio_custom_palette),
            style = MaterialTheme.typography.titleSmall,
            color = chrome.ink,
        )

        SliderHeaderRow(stringResource(UiR.string.theme_studio_paper_base), editingBgHex, chrome)
        QuietPaletteSlider(
            position = lightnessPos,
            stops = lightnessStops,
            selectedColor = QuietReaderPalettes.parseHexColor(editingBgHex),
            borderColor = chrome.border,
            onPositionChange = { pos ->
                lightnessPos = pos
                val nextBg = QuietReaderPalettes.adjustPaperLightness(paperHueAnchorHex, pos, editingDark)
                onUpdateSettings { current ->
                    updateCustomPaletteSlot(
                        current = current,
                        forDark = editingDark,
                        bgHex = nextBg,
                        textHex = editingInkHex,
                        isCurrentlyDark = isPaperDark,
                    )
                }
            },
        )
        SliderCaptionRow(
            stringResource(UiR.string.theme_studio_caption_lighter),
            "",
            stringResource(UiR.string.theme_studio_caption_darker),
            chrome,
        )

        QuietHairlineDivider(chrome)

        val warmthPct = ((warmthPos - 0.5f) * 200f).roundToInt()
        val warmthLabel =
            when {
                warmthPct > 0 -> "+$warmthPct"
                else -> "$warmthPct"
            }
        SliderHeaderRow(stringResource(UiR.string.theme_studio_paper_warmth), warmthLabel, chrome)
        QuietPaletteSlider(
            position = warmthPos,
            stops = warmthStops,
            selectedColor = QuietReaderPalettes.parseHexColor(editingBgHex),
            borderColor = chrome.border,
            onPositionChange = { pos ->
                warmthPos = pos
                val nextBg = QuietReaderPalettes.adjustPaperWarmth(editingBgHex, pos, editingDark)
                onPaperAnchorChange(nextBg)
                onUpdateSettings { current ->
                    updateCustomPaletteSlot(
                        current = current,
                        forDark = editingDark,
                        bgHex = nextBg,
                        textHex = editingInkHex,
                        isCurrentlyDark = isPaperDark,
                    )
                }
            },
        )
        SliderCaptionRow(
            stringResource(UiR.string.theme_studio_caption_cool),
            stringResource(UiR.string.theme_studio_caption_neutral),
            stringResource(UiR.string.theme_studio_caption_warm),
            chrome,
        )

        QuietHairlineDivider(chrome)

        SliderHeaderRow(stringResource(UiR.string.theme_studio_ink_density), editingInkHex, chrome)
        QuietPaletteSlider(
            position = inkPos,
            stops = inkStops,
            selectedColor = QuietReaderPalettes.parseHexColor(editingInkHex),
            borderColor = chrome.border,
            onPositionChange = { pos ->
                inkPos = pos
                val nextInk = QuietReaderPalettes.sampleHexGradient(inkStops, pos)
                onUpdateSettings { current ->
                    updateCustomPaletteSlot(
                        current = current,
                        forDark = editingDark,
                        bgHex = editingBgHex,
                        textHex = nextInk,
                        isCurrentlyDark = isPaperDark,
                    )
                }
            },
        )
        SliderCaptionRow(
            if (editingDark) {
                stringResource(UiR.string.theme_studio_caption_warm_paper)
            } else {
                stringResource(UiR.string.theme_studio_caption_deep_umber)
            },
            "",
            if (editingDark) {
                stringResource(UiR.string.theme_studio_caption_muted_ash)
            } else {
                stringResource(UiR.string.theme_studio_caption_soft_slate)
            },
            chrome,
        )

        QuietHairlineDivider(chrome)

        SliderHeaderRow(stringResource(UiR.string.theme_studio_accent_color), activeAccentHex, chrome)
        QuietPaletteSlider(
            position = accentPos,
            stops = QuietReaderPalettes.accentStops,
            selectedColor = QuietReaderPalettes.parseHexColor(activeAccentHex),
            borderColor = chrome.border,
            onPositionChange = { pos ->
                accentPos = pos
                val nextAccent = QuietReaderPalettes.sampleHexGradient(QuietReaderPalettes.accentStops, pos)
                onUpdateAccentColor(nextAccent)
            },
        )
        SliderCaptionRow(
            stringResource(UiR.string.theme_studio_caption_mist_blue),
            stringResource(UiR.string.theme_studio_caption_sage_gray),
            stringResource(UiR.string.theme_studio_caption_clay_brown),
            chrome,
        )

        QuietHairlineDivider(chrome)

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showFineTune = !showFineTune }
                    .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(UiR.string.theme_studio_fine_tune_color),
                style = MaterialTheme.typography.titleSmall,
                color = chrome.ink,
            )
            Icon(
                imageVector = if (showFineTune) Lucide.ChevronUp else Lucide.ChevronDown,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        AnimatedVisibility(visible = showFineTune) {
            ThemeStudioFineTuneColorSection(
                editingDark = editingDark,
                isPaperDark = isPaperDark,
                editingBgHex = editingBgHex,
                editingInkHex = editingInkHex,
                accentColorHex = accentColorHex,
                activeAccentHex = activeAccentHex,
                chrome = chrome,
                onPaperAnchorChange = onPaperAnchorChange,
                onUpdateAccentColor = onUpdateAccentColor,
                onUpdateSettings = onUpdateSettings,
            )
        }
    }
}

@Composable
private fun ThemeStudioFineTuneColorSection(
    editingDark: Boolean,
    isPaperDark: Boolean,
    editingBgHex: String,
    editingInkHex: String,
    accentColorHex: String?,
    activeAccentHex: String,
    chrome: QuietChromeTokens,
    onPaperAnchorChange: (String) -> Unit,
    onUpdateAccentColor: (String?) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    var selectedChannel by remember { mutableStateOf(CustomColorChannel.PAPER) }
    val activeHex =
        when (selectedChannel) {
            CustomColorChannel.PAPER -> editingBgHex
            CustomColorChannel.INK -> editingInkHex
            CustomColorChannel.ACCENT -> activeAccentHex
        }
    val initialHsv = remember(selectedChannel, editingDark) { hexToHsv(activeHex) }
    var hue by remember(selectedChannel, editingDark) { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember(selectedChannel, editingDark) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(selectedChannel, editingDark) { mutableFloatStateOf(initialHsv[2]) }
    var hexInput by remember(selectedChannel, editingDark, activeHex) { mutableStateOf(activeHex) }

    LaunchedEffect(activeHex, selectedChannel, editingDark) {
        val currentPickerHex = hsvToHex(hue, sat, value)
        if (!currentPickerHex.equals(activeHex, ignoreCase = true)) {
            val next = hexToHsv(activeHex)
            if (next[1] > 0.01f && next[2] > 0.01f) {
                hue = next[0]
            }
            sat = next[1]
            value = next[2]
        }
        hexInput = activeHex
    }

    fun applyHexToActiveChannel(hex: String) {
        val normalized = hex.trim().uppercase()
        if (!ReaderSettings.isValidHexColor(normalized)) return
        when (selectedChannel) {
            CustomColorChannel.PAPER -> {
                onPaperAnchorChange(normalized)
                onUpdateSettings { current ->
                    updateCustomPaletteSlot(
                        current = current,
                        forDark = editingDark,
                        bgHex = normalized,
                        textHex = editingInkHex,
                        isCurrentlyDark = isPaperDark,
                    )
                }
            }
            CustomColorChannel.INK ->
                onUpdateSettings { current ->
                    updateCustomPaletteSlot(
                        current = current,
                        forDark = editingDark,
                        bgHex = editingBgHex,
                        textHex = normalized,
                        isCurrentlyDark = isPaperDark,
                    )
                }
            CustomColorChannel.ACCENT -> onUpdateAccentColor(normalized)
        }
    }

    val paperColor = QuietReaderPalettes.parseHexColor(editingBgHex)
    val inkColor = QuietReaderPalettes.parseHexColor(editingInkHex)
    val accentColor = QuietReaderPalettes.parseHexColor(activeAccentHex)

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelSelectorChip(
                label = stringResource(UiR.string.theme_studio_paper),
                color = paperColor,
                selected = selectedChannel == CustomColorChannel.PAPER,
                chrome = chrome,
                onClick = { selectedChannel = CustomColorChannel.PAPER },
                modifier = Modifier.weight(1f),
            )
            ChannelSelectorChip(
                label = stringResource(UiR.string.theme_studio_ink),
                color = inkColor,
                selected = selectedChannel == CustomColorChannel.INK,
                chrome = chrome,
                onClick = { selectedChannel = CustomColorChannel.INK },
                modifier = Modifier.weight(1f),
            )
            ChannelSelectorChip(
                label = stringResource(UiR.string.theme_studio_accent_color),
                color = accentColor,
                selected = selectedChannel == CustomColorChannel.ACCENT,
                chrome = chrome,
                onClick = { selectedChannel = CustomColorChannel.ACCENT },
                modifier = Modifier.weight(1f),
            )
        }

        if (selectedChannel == CustomColorChannel.ACCENT && !accentColorHex.isNullOrBlank()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = { onUpdateAccentColor(null) },
                    modifier = Modifier.height(32.dp),
                ) {
                    Text(stringResource(UiR.string.action_reset), color = chrome.inkMuted)
                }
            }
        }

        SaturationValueColorPlane(
            hue = hue,
            saturation = sat,
            value = value,
            borderColor = chrome.border,
            onChange = { nextSat, nextVal ->
                sat = nextSat
                value = nextVal
                val nextHex = hsvToHex(hue, nextSat, nextVal)
                hexInput = nextHex
                applyHexToActiveChannel(nextHex)
            },
        )

        SliderHeaderRow(stringResource(UiR.string.theme_studio_hue), "${hue.roundToInt()}°", chrome)
        HueSpectrumSlider(
            hue = hue,
            borderColor = chrome.border,
            onHueChange = { nextHue ->
                hue = nextHue
                val nextHex = hsvToHex(nextHue, sat, value)
                hexInput = nextHex
                applyHexToActiveChannel(nextHex)
            },
        )

        Text(
            text = stringResource(UiR.string.theme_studio_quick_swatches),
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
        )
        val swatches =
            remember(selectedChannel, editingDark) {
                when (selectedChannel) {
                    CustomColorChannel.PAPER -> if (editingDark) PAPER_DARK_QUICK_SWATCHES else PAPER_LIGHT_QUICK_SWATCHES
                    CustomColorChannel.INK -> if (editingDark) INK_DARK_QUICK_SWATCHES else INK_LIGHT_QUICK_SWATCHES
                    CustomColorChannel.ACCENT -> ACCENT_QUICK_SWATCHES
                }
            }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(swatches) { swatchHex ->
                val isSelected = activeHex.equals(swatchHex, ignoreCase = true)
                Box(
                    modifier =
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(QuietReaderPalettes.parseHexColor(swatchHex))
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) chrome.accent else chrome.border,
                                shape = CircleShape,
                            ).clickable {
                                val nextHsv = hexToHsv(swatchHex)
                                if (nextHsv[1] > 0.01f && nextHsv[2] > 0.01f) {
                                    hue = nextHsv[0]
                                }
                                sat = nextHsv[1]
                                value = nextHsv[2]
                                hexInput = swatchHex
                                applyHexToActiveChannel(swatchHex)
                            },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(QuietReaderPalettes.parseHexColor(activeHex))
                        .border(1.dp, chrome.border, RoundedCornerShape(10.dp)),
            )
            QuietTextInput(
                value = hexInput,
                onValueChange = { raw ->
                    hexInput = raw
                    if (ReaderSettings.isValidHexColor(raw)) {
                        val normalized = raw.trim().uppercase()
                        val nextHsv = hexToHsv(normalized)
                        if (nextHsv[1] > 0.01f && nextHsv[2] > 0.01f) {
                            hue = nextHsv[0]
                        }
                        sat = nextHsv[1]
                        value = nextHsv[2]
                        applyHexToActiveChannel(normalized)
                    }
                },
                label = stringResource(UiR.string.theme_studio_hex_code),
                placeholder = if (editingDark) "#231F1A" else "#DCCFBE",
                singleLine = true,
                chrome = chrome,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ThemeStudioTextureCard(
    settings: ReaderSettings,
    resolvedBgHex: String,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val texContext = LocalContext.current
    val texScope = rememberCoroutineScope()
    var isImportingTexture by remember { mutableStateOf(false) }
    val texturePickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null || isImportingTexture) return@rememberLauncherForActivityResult
            isImportingTexture = true
            texScope.launch {
                val result = withContext(Dispatchers.IO) { CustomTextureStore.importFromUri(texContext, uri) }
                result.onSuccess { imported ->
                    onUpdateSettings { current ->
                        current.copy(
                            backgroundTexture = BackgroundTexture.CUSTOM,
                            customBackgroundTextures = current.customBackgroundTextures + imported,
                            activeCustomTextureId = imported.id,
                        )
                    }
                }
                isImportingTexture = false
            }
        }
    val builtInTextures = remember { BackgroundTexture.entries.filter { it != BackgroundTexture.CUSTOM } }
    val activeCustomTex = settings.activeCustomTexture
    QuietGroupCard(chrome = chrome) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(UiR.string.theme_studio_paper_texture), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
            Text(
                text =
                    if (settings.backgroundTexture == BackgroundTexture.CUSTOM && activeCustomTex != null) {
                        activeCustomTex.name
                    } else {
                        settings.backgroundTexture.localizedLabel()
                    },
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
        }
        val textureListState = rememberLazyListState()
        val showLeftFade by remember { derivedStateOf { textureListState.canScrollBackward } }
        val showRightFade by remember { derivedStateOf { textureListState.canScrollForward } }
        val leftFadeAlpha by animateFloatAsState(
            targetValue = if (showLeftFade) 1f else 0f,
            animationSpec = tween(durationMillis = TEXTURE_EDGE_FADE_ANIM_MS),
            label = "studio texture left edge fade",
        )
        val rightFadeAlpha by animateFloatAsState(
            targetValue = if (showRightFade) 1f else 0f,
            animationSpec = tween(durationMillis = TEXTURE_EDGE_FADE_ANIM_MS),
            label = "studio texture right edge fade",
        )
        LazyRow(
            state = textureListState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = TEXTURE_RIGHT_BLEED_DP.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val bleedPx = TEXTURE_RIGHT_BLEED_DP.dp.roundToPx()
                        val maxW =
                            if (constraints.hasBoundedWidth) {
                                constraints.maxWidth + bleedPx
                            } else {
                                constraints.maxWidth
                            }
                        val minW = (constraints.minWidth + bleedPx).coerceAtMost(maxW)
                        val placeable = measurable.measure(constraints.copy(minWidth = minW, maxWidth = maxW))
                        layout(width = (placeable.width - bleedPx).coerceAtLeast(0), height = placeable.height) {
                            placeable.placeRelative(x = 0, y = 0)
                        }
                    }.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        val fadePx = TEXTURE_EDGE_FADE_DP.dp.toPx().coerceAtMost(size.width * TEXTURE_EDGE_FADE_MAX_RATIO)
                        if (fadePx > 0f && leftFadeAlpha > TEXTURE_EDGE_FADE_EPSILON) {
                            drawRect(
                                brush =
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Black.copy(alpha = 1f - leftFadeAlpha), Color.Black),
                                        startX = 0f,
                                        endX = fadePx,
                                    ),
                                topLeft = Offset.Zero,
                                size = Size(fadePx, size.height),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        if (fadePx > 0f && rightFadeAlpha > TEXTURE_EDGE_FADE_EPSILON) {
                            val startX = size.width - fadePx
                            drawRect(
                                brush =
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Black, Color.Black.copy(alpha = 1f - rightFadeAlpha)),
                                        startX = startX,
                                        endX = size.width,
                                    ),
                                topLeft = Offset(startX, 0f),
                                size = Size(fadePx, size.height),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    },
        ) {
            items(builtInTextures) { texture ->
                val selected = settings.backgroundTexture == texture
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) chrome.card else Color.Transparent,
                    border =
                        BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) chrome.accent else chrome.borderSubtle,
                        ),
                    modifier =
                        Modifier
                            .width(70.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onUpdateSettings { it.copy(backgroundTexture = texture) } },
                ) {
                    Column(
                        modifier = Modifier.padding(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TexturePreviewThumbnail(
                            paperColor = QuietReaderPalettes.parseHexColor(resolvedBgHex),
                            texture = texture,
                            borderColor = chrome.border,
                        )
                        Text(
                            text = texture.localizedLabel(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) chrome.ink else chrome.inkMuted,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            items(settings.customBackgroundTextures, key = { it.id }) { customTex ->
                val selected =
                    settings.backgroundTexture == BackgroundTexture.CUSTOM &&
                        settings.activeCustomTextureId == customTex.id
                StudioCustomTextureChip(
                    texture = customTex,
                    selected = selected,
                    chrome = chrome,
                    onSelect = {
                        onUpdateSettings {
                            it.copy(
                                backgroundTexture = BackgroundTexture.CUSTOM,
                                activeCustomTextureId = customTex.id,
                            )
                        }
                    },
                    onDelete = {
                        texScope.launch(Dispatchers.IO) { CustomTextureStore.deleteFiles(customTex) }
                        onUpdateSettings { cur ->
                            val remaining = cur.customBackgroundTextures.filterNot { it.id == customTex.id }
                            val deletedActive = cur.activeCustomTextureId == customTex.id
                            cur.copy(
                                customBackgroundTextures = remaining,
                                activeCustomTextureId =
                                    if (deletedActive) remaining.firstOrNull()?.id else cur.activeCustomTextureId,
                                backgroundTexture =
                                    if (deletedActive && remaining.isEmpty()) {
                                        BackgroundTexture.NONE
                                    } else {
                                        cur.backgroundTexture
                                    },
                            )
                        }
                    },
                )
            }
            item(key = "add_custom_texture") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, chrome.borderSubtle),
                    modifier =
                        Modifier
                            .width(70.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !isImportingTexture) {
                                texturePickerLauncher.launch(arrayOf("image/*"))
                            },
                ) {
                    Column(
                        modifier = Modifier.padding(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(0.75.dp, chrome.border, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Lucide.Plus,
                                contentDescription = "Add background image",
                                tint = chrome.inkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = if (isImportingTexture) "Adding…" else "Add image",
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (settings.backgroundTexture == BackgroundTexture.CUSTOM && activeCustomTex != null) {
            QuietSegmentedControl(
                items = listOf("Tile", "Fill page"),
                selectedIndex = if (activeCustomTex.tileRepeat) 0 else 1,
                onSelect = { idx ->
                    val tile = idx == 0
                    onUpdateSettings { cur ->
                        cur.copy(
                            customBackgroundTextures =
                                cur.customBackgroundTextures.map {
                                    if (it.id == activeCustomTex.id) it.copy(tileRepeat = tile) else it
                                },
                        )
                    }
                },
                chrome = chrome,
            )
        }
        var intensity by remember(settings.sanitizedTextureIntensity) { mutableFloatStateOf(settings.sanitizedTextureIntensity) }
        var textureScale by remember(settings.sanitizedTextureScale) { mutableFloatStateOf(settings.sanitizedTextureScale) }
        if (settings.backgroundTexture != BackgroundTexture.NONE) {
            SliderHeaderRow(stringResource(UiR.string.theme_studio_texture_strength), "${(intensity * 100f).roundToInt()}%", chrome)
            QuietThinSlider(
                value = intensity,
                onValueChange = {
                    intensity = it
                    onUpdateSettings { cur -> cur.copy(backgroundTextureIntensity = it) }
                },
                onValueChangeFinished = {
                    val value = intensity
                    onUpdateSettings { cur -> cur.copy(backgroundTextureIntensity = value) }
                },
                chrome = chrome,
                valueRange = ReaderSettings.MIN_TEXTURE_INTENSITY..ReaderSettings.MAX_TEXTURE_INTENSITY,
            )
            if (settings.backgroundTexture != BackgroundTexture.CUSTOM) {
                SliderHeaderRow(stringResource(UiR.string.theme_studio_texture_scale), "${(textureScale * 100f).roundToInt()}%", chrome)
                QuietThinSlider(
                    value = textureScale,
                    onValueChange = {
                        textureScale = it
                        onUpdateSettings { cur -> cur.copy(paperTextureOptions = cur.paperTextureOptions.copy(scale = it)) }
                    },
                    onValueChangeFinished = {
                        val value = textureScale
                        onUpdateSettings { cur -> cur.copy(paperTextureOptions = cur.paperTextureOptions.copy(scale = value)) }
                    },
                    chrome = chrome,
                    valueRange = ReaderSettings.MIN_TEXTURE_SCALE..ReaderSettings.MAX_TEXTURE_SCALE,
                )
                SliderCaptionRow(
                    left = stringResource(UiR.string.theme_studio_texture_scale_fine),
                    center = "",
                    right = stringResource(UiR.string.theme_studio_texture_scale_coarse),
                    chrome = chrome,
                )
            }
            QuietSwitchRow(
                title = stringResource(UiR.string.theme_studio_scroll_texture_with_text),
                subtitle = stringResource(UiR.string.theme_studio_scroll_texture_with_text_sub),
                checked = settings.scrollBackgroundTextureWithText,
                onCheckedChange = { enabled ->
                    onUpdateSettings { cur -> cur.copy(paperTextureOptions = cur.paperTextureOptions.copy(scrollWithText = enabled)) }
                },
                chrome = chrome,
            )
        }
    }
}

@Composable
private fun ThemeStudioDisplayEnhancementsCard(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    QuietGroupCard(chrome = chrome) {
        QuietSwitchRow(
            title = stringResource(UiR.string.theme_tab_oled_black),
            subtitle = stringResource(UiR.string.theme_tab_oled_black_sub),
            checked = settings.oledPureBlack,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(oledPureBlack = enabled) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.settings_extra_dim),
            subtitle = stringResource(UiR.string.settings_extra_dim_sub),
            checked = settings.extraDimEnabled,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(extraDimEnabled = enabled) } },
            chrome = chrome,
        )
        if (settings.extraDimEnabled) {
            var dimLevel by remember(settings.sanitizedExtraDimLevel) {
                mutableFloatStateOf(settings.sanitizedExtraDimLevel)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.settings_dim_strength),
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                )
                Text(
                    text = "${(dimLevel * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                )
            }
            QuietThinSlider(
                value = dimLevel,
                onValueChange = {
                    dimLevel = it
                    onUpdateSettings { current ->
                        current.copy(
                            extraDimLevel =
                                it.coerceIn(ReaderSettings.MIN_EXTRA_DIM_LEVEL, ReaderSettings.MAX_EXTRA_DIM_LEVEL),
                        )
                    }
                },
                chrome = chrome,
                valueRange = ReaderSettings.MIN_EXTRA_DIM_LEVEL..ReaderSettings.MAX_EXTRA_DIM_LEVEL,
            )
        }
    }
}

@Composable
private fun ThemeStudioSavePresetCard(
    settings: ReaderSettings,
    isPaperDark: Boolean,
    editingDark: Boolean,
    lightPair: Pair<String, String>,
    darkPair: Pair<String, String>,
    editingBgHex: String,
    editingInkHex: String,
    activeAccentHex: String,
    chrome: QuietChromeTokens,
    onFlipDayNight: () -> Unit,
    onApplySavedPreset: (CustomThemePreset) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val defaultPresetName = stringResource(UiR.string.theme_studio_default_preset_name)
    var presetName by remember(defaultPresetName) { mutableStateOf(defaultPresetName) }
    var selectedIllustrationId by remember { mutableStateOf(QuietThemeArtworkOptions.first().id) }
    val paperColor = QuietReaderPalettes.parseHexColor(editingBgHex)
    val inkColor = QuietReaderPalettes.parseHexColor(editingInkHex)
    val accentColor = QuietReaderPalettes.parseHexColor(activeAccentHex)

    QuietGroupCard(chrome = chrome) {
        QuietTextInput(
            value = presetName,
            onValueChange = { presetName = it },
            label = stringResource(UiR.string.theme_studio_save_as_preset),
            singleLine = true,
            chrome = chrome,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(UiR.string.theme_studio_theme_icon),
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(QuietThemeArtworkOptions, key = { it.id }) { option ->
                val isSelected = selectedIllustrationId == option.id
                val optionShape = RoundedCornerShape(12.dp)
                Column(
                    modifier =
                        Modifier
                            .width(74.dp)
                            .clip(optionShape)
                            .background(if (isSelected) chrome.accentSoft else Color.Transparent)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) chrome.accent else chrome.borderSubtle,
                                shape = optionShape,
                            ).clickable { selectedIllustrationId = option.id }
                            .padding(5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(paperColor),
                    ) {
                        QuietAmbientIllustrationCanvas(
                            illustrationId = option.id,
                            bgColor = paperColor,
                            accentColor = accentColor,
                            inkColor = inkColor,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isSelected) {
                            Box(
                                modifier =
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(3.dp)
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(chrome.accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Lucide.Check,
                                    contentDescription = null,
                                    tint = chrome.surface,
                                    modifier = Modifier.size(10.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(option.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) chrome.ink else chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onFlipDayNight,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, chrome.border),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(UiR.string.theme_studio_flip_day_night), color = chrome.ink)
            }
            Button(
                onClick = {
                    val item =
                        CustomThemePreset(
                            id = UUID.randomUUID().toString(),
                            name = presetName.trim().ifBlank { defaultPresetName },
                            backgroundHex = lightPair.first,
                            textHex = lightPair.second,
                            illustrationId = selectedIllustrationId,
                            darkBackgroundHex = darkPair.first,
                            darkTextHex = darkPair.second,
                        )
                    onUpdateSettings { current ->
                        val mode = ReaderThemeResolver.effectiveThemeMode(current)
                        val activeBg = if (isPaperDark) darkPair.first else lightPair.first
                        val activeFg = if (isPaperDark) darkPair.second else lightPair.second
                        current.copy(
                            readerThemeMode = mode,
                            followSystemTheme = mode == AppThemeMode.SYSTEM,
                            themePreset = ReaderThemePreset.CUSTOM,
                            customBackgroundHex = activeBg,
                            customTextHex = activeFg,
                            lightBackgroundHex = lightPair.first,
                            lightTextHex = lightPair.second,
                            darkBackgroundHex = darkPair.first,
                            darkTextHex = darkPair.second,
                            savedThemePresets = current.savedThemePresets + item,
                            activeCustomPresetId = item.id,
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(UiR.string.theme_studio_save_theme))
            }
        }

        if (settings.savedThemePresets.isNotEmpty()) {
            QuietHairlineDivider(chrome)
            Text(
                text = stringResource(UiR.string.theme_studio_saved_presets),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                settings.savedThemePresets.forEach { saved ->
                    val isActive = settings.activeCustomPresetId == saved.id
                    val previewBgHex = saved.backgroundHexFor(editingDark)
                    val previewInkHex = saved.textHexFor(editingDark)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isActive) chrome.card else Color.Transparent)
                                .border(
                                    width = if (isActive) 1.5.dp else 1.dp,
                                    color = if (isActive) chrome.accent else chrome.borderSubtle,
                                    shape = RoundedCornerShape(12.dp),
                                ).clickable { onApplySavedPreset(saved) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val savedBg = QuietReaderPalettes.parseHexColor(previewBgHex)
                        val savedInk = QuietReaderPalettes.parseHexColor(previewInkHex)
                        val savedAccent = QuietReaderPalettes.mixColor(savedInk, savedBg, 0.42f)
                        Box(
                            modifier =
                                Modifier
                                    .width(48.dp)
                                    .height(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(savedBg)
                                    .border(0.75.dp, chrome.border, RoundedCornerShape(8.dp)),
                        ) {
                            QuietAmbientIllustrationCanvas(
                                illustrationId = saved.illustrationId ?: "custom:${saved.id}",
                                bgColor = savedBg,
                                accentColor = savedAccent,
                                inkColor = savedInk,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Text(
                            text = saved.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            color = chrome.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        savedThemePresets = it.savedThemePresets.filterNot { p -> p.id == saved.id },
                                        activeCustomPresetId = if (it.activeCustomPresetId == saved.id) null else it.activeCustomPresetId,
                                    )
                                }
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.Trash2,
                                contentDescription = stringResource(UiR.string.action_remove),
                                tint = chrome.inkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class CustomColorChannel { PAPER, INK, ACCENT }

private fun updateCustomPaletteSlot(
    current: ReaderSettings,
    forDark: Boolean,
    bgHex: String,
    textHex: String,
    isCurrentlyDark: Boolean,
): ReaderSettings {
    val mode = ReaderThemeResolver.effectiveThemeMode(current)
    val lightPair = ReaderThemeResolver.resolvedLightPair(current)
    val darkPair = ReaderThemeResolver.resolvedDarkPair(current)
    val nextLightBg = if (forDark) lightPair.first else bgHex
    val nextLightFg = if (forDark) lightPair.second else textHex
    val nextDarkBg = if (forDark) bgHex else darkPair.first
    val nextDarkFg = if (forDark) textHex else darkPair.second
    val activeBg = if (isCurrentlyDark) nextDarkBg else nextLightBg
    val activeFg = if (isCurrentlyDark) nextDarkFg else nextLightFg
    return current.copy(
        readerThemeMode = mode,
        followSystemTheme = mode == AppThemeMode.SYSTEM,
        themePreset = ReaderThemePreset.CUSTOM,
        customBackgroundHex = activeBg,
        customTextHex = activeFg,
        lightBackgroundHex = nextLightBg,
        lightTextHex = nextLightFg,
        darkBackgroundHex = nextDarkBg,
        darkTextHex = nextDarkFg,
        activeCustomPresetId = null,
    )
}

private fun applySavedThemePreset(
    current: ReaderSettings,
    saved: CustomThemePreset,
    isCurrentlyDark: Boolean,
): ReaderSettings {
    val mode = ReaderThemeResolver.effectiveThemeMode(current)
    val lightPair = ReaderThemeResolver.resolvedLightPair(current)
    val darkPair = ReaderThemeResolver.resolvedDarkPair(current)
    val nextLightBg =
        if (saved.hasPairedDarkVariant || !ReaderThemeResolver.isHexDark(saved.backgroundHex)) {
            saved.backgroundHex
        } else {
            lightPair.first
        }
    val nextLightFg =
        if (saved.hasPairedDarkVariant || !ReaderThemeResolver.isHexDark(saved.backgroundHex)) {
            saved.textHex
        } else {
            lightPair.second
        }
    val nextDarkBg =
        if (saved.hasPairedDarkVariant) {
            saved.darkBackgroundHex ?: darkPair.first
        } else if (ReaderThemeResolver.isHexDark(saved.backgroundHex)) {
            saved.backgroundHex
        } else {
            darkPair.first
        }
    val nextDarkFg =
        if (saved.hasPairedDarkVariant) {
            saved.darkTextHex ?: darkPair.second
        } else if (ReaderThemeResolver.isHexDark(saved.backgroundHex)) {
            saved.textHex
        } else {
            darkPair.second
        }
    val activeBg = if (isCurrentlyDark) nextDarkBg else nextLightBg
    val activeFg = if (isCurrentlyDark) nextDarkFg else nextLightFg
    return current.copy(
        readerThemeMode = mode,
        followSystemTheme = mode == AppThemeMode.SYSTEM,
        themePreset = ReaderThemePreset.CUSTOM,
        customBackgroundHex = activeBg,
        customTextHex = activeFg,
        lightBackgroundHex = nextLightBg,
        lightTextHex = nextLightFg,
        darkBackgroundHex = nextDarkBg,
        darkTextHex = nextDarkFg,
        activeCustomPresetId = saved.id,
    )
}

@Composable
private fun ChannelSelectorChip(
    label: String,
    color: Color,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) chrome.accentSoft else chrome.card,
        modifier = modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(0.75.dp, chrome.border, CircleShape),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) chrome.ink else chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SaturationValueColorPlane(
    hue: Float,
    saturation: Float,
    value: Float,
    borderColor: Color,
    onChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnChange by rememberUpdatedState(onChange)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    val pureHueColor = remember(hue) { Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f))) }
    val selectedColor = remember(hue, saturation, value) { Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))) }

    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                .onSizeChanged {
                    widthPx = it.width.toFloat().coerceAtLeast(1f)
                    heightPx = it.height.toFloat().coerceAtLeast(1f)
                }.pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val nextSat = (offset.x / widthPx).coerceIn(0f, 1f)
                        val nextVal = (1f - offset.y / heightPx).coerceIn(0f, 1f)
                        currentOnChange(nextSat, nextVal)
                    }
                }.pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val nextSat = (change.position.x / widthPx).coerceIn(0f, 1f)
                        val nextVal = (1f - change.position.y / heightPx).coerceIn(0f, 1f)
                        currentOnChange(nextSat, nextVal)
                    }
                },
    ) {
        drawRect(brush = Brush.horizontalGradient(listOf(Color.White, pureHueColor)))
        drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))

        val thumbX = saturation.coerceIn(0f, 1f) * size.width
        val thumbY = (1f - value.coerceIn(0f, 1f)) * size.height
        val radius = 11.dp.toPx()
        drawCircle(
            color = Color.Black.copy(alpha = 0.28f),
            radius = radius + 1.5.dp.toPx(),
            center = Offset(thumbX, thumbY + 1.dp.toPx()),
        )
        drawCircle(
            color = selectedColor,
            radius = radius,
            center = Offset(thumbX, thumbY),
        )
        drawCircle(
            color = Color.White,
            radius = radius,
            center = Offset(thumbX, thumbY),
            style = Stroke(width = 2.5.dp.toPx()),
        )
    }
}

@Composable
private fun HueSpectrumSlider(
    hue: Float,
    borderColor: Color,
    onHueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnHueChange by rememberUpdatedState(onHueChange)
    var widthPx by remember { mutableFloatStateOf(1f) }
    val clampedHue = hue.coerceIn(0f, 360f)
    val selectedHueColor = remember(clampedHue) { Color(android.graphics.Color.HSVToColor(floatArrayOf(clampedHue, 1f, 1f))) }
    val spectrumColors =
        remember {
            listOf(
                Color(0xFFFF0000),
                Color(0xFFFFFF00),
                Color(0xFF00FF00),
                Color(0xFF00FFFF),
                Color(0xFF0000FF),
                Color(0xFFFF00FF),
                Color(0xFFFF0000),
            )
        }

    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        currentOnHueChange(((offset.x / widthPx).coerceIn(0f, 1f)) * 360f)
                    }
                }.pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        currentOnHueChange(((change.position.x / widthPx).coerceIn(0f, 1f)) * 360f)
                    }
                },
    ) {
        val barHeight = 14.dp.toPx()
        val thumbRadius = 11.dp.toPx()
        val startX = thumbRadius
        val endX = (size.width - thumbRadius).coerceAtLeast(startX + 1f)
        val centerY = size.height / 2f
        val thumbX = startX + (endX - startX) * (clampedHue / 360f)
        val corner = CornerRadius(barHeight / 2f, barHeight / 2f)

        drawRoundRect(
            brush = Brush.horizontalGradient(colors = spectrumColors, startX = startX, endX = endX),
            topLeft = Offset(startX, centerY - barHeight / 2f),
            size = Size(endX - startX, barHeight),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(startX, centerY - barHeight / 2f),
            size = Size(endX - startX, barHeight),
            cornerRadius = corner,
            style = Stroke(width = 1.dp.toPx()),
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.22f),
            radius = thumbRadius + 1.dp.toPx(),
            center = Offset(thumbX, centerY + 1.5.dp.toPx()),
        )
        drawCircle(
            color = selectedHueColor,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
        )
        drawCircle(
            color = Color.White,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
            style = Stroke(width = 2.5.dp.toPx()),
        )
    }
}

private fun hexToHsv(hex: String): FloatArray {
    val color = QuietReaderPalettes.parseHexColor(hex)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    return hsv
}

private fun hsvToHex(
    hue: Float,
    saturation: Float,
    value: Float,
): String {
    val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue.coerceIn(0f, 360f), saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f)))
    return String.format("#%06X", argb and 0xFFFFFF)
}

private val PAPER_LIGHT_QUICK_SWATCHES =
    listOf(
        "#FFFFFF",
        "#FBF8F1",
        "#F4EFE6",
        "#DCCFBE",
        "#EDE3D0",
        "#E6EFE8",
        "#EBF0F4",
        "#F2E6E2",
    )

private val PAPER_DARK_QUICK_SWATCHES =
    listOf(
        "#26221D",
        "#231F1A",
        "#211D24",
        "#1E2328",
        "#1B2026",
        "#1B221C",
        "#141414",
        "#000000",
    )

private val INK_LIGHT_QUICK_SWATCHES =
    listOf(
        "#1A1A1A",
        "#2B2723",
        "#4E463E",
        "#3D4954",
        "#243026",
        "#5A534C",
    )

private val INK_DARK_QUICK_SWATCHES =
    listOf(
        "#F4F1EC",
        "#E6E0D6",
        "#D8D2C5",
        "#C4B8A2",
        "#C2CDC2",
        "#B8C4CF",
    )

private val ACCENT_QUICK_SWATCHES =
    listOf(
        "#5E7D96",
        "#8C98A0",
        "#5D8A78",
        "#7E8F7B",
        "#B29A78",
        "#B5765B",
        "#A86B78",
        "#7E7499",
    )

@Composable
private fun PaletteLivePreviewSurface(
    bgHex: String,
    inkHex: String,
    accentHex: String,
    texture: BackgroundTexture,
    textureIntensity: Float,
    textureScale: Float = ReaderSettings.DEFAULT_TEXTURE_SCALE,
    customTexture: CustomBackgroundTexture?,
    isDarkSlot: Boolean,
    illustrationId: String,
    badgeText: String,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val paperColor = QuietReaderPalettes.parseHexColor(bgHex)
    val inkColor = QuietReaderPalettes.parseHexColor(inkHex)
    val accentColor = QuietReaderPalettes.parseHexColor(accentHex)
    val isPaperBgDark = QuietReaderPalettes.relativeLuminance(paperColor) < 0.24
    val markColor = if (isPaperBgDark) Color(0xFFE6D2AE) else Color(0xFF5A432B)
    val customFilePath =
        if (texture == BackgroundTexture.CUSTOM && customTexture != null) {
            if (isDarkSlot) customTexture.darkFilePath else customTexture.lightFilePath
        } else {
            null
        }
    val initialCustomBmp =
        remember(customFilePath) {
            customFilePath?.let { CustomTextureStore.cachedThumbnail(it)?.asImageBitmap() }
        }
    val customBmp =
        produceState<ImageBitmap?>(initialCustomBmp, customFilePath) {
            value =
                if (customFilePath == null) {
                    null
                } else {
                    initialCustomBmp
                        ?: withContext(Dispatchers.IO) {
                            CustomTextureStore.loadThumbnail(customFilePath)?.asImageBitmap()
                        }
                }
        }.value

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = paperColor,
        border = BorderStroke(1.dp, chrome.border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (customBmp != null) {
                Image(
                    bitmap = customBmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = (textureIntensity * 0.45f).coerceIn(0.08f, 0.45f),
                    modifier = Modifier.matchParentSize(),
                )
            } else if (texture != BackgroundTexture.NONE && texture != BackgroundTexture.CUSTOM) {
                val strength = textureIntensity.coerceIn(ReaderSettings.MIN_TEXTURE_INTENSITY, 1f)
                val grain = textureScale.coerceIn(ReaderSettings.MIN_TEXTURE_SCALE, ReaderSettings.MAX_TEXTURE_SCALE)
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawStudioTexturePattern(
                        texture = texture,
                        markColor = markColor,
                        isDark = isPaperBgDark,
                        strength = strength,
                        scale = grain,
                        compact = false,
                    )
                }
            }

            Box(
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxHeight()
                            .width(148.dp)
                            .graphicsLayer(
                                compositingStrategy = CompositingStrategy.Offscreen,
                                alpha = 0.78f,
                            ).drawWithContent {
                                drawContent()
                                drawRect(
                                    brush =
                                        Brush.horizontalGradient(
                                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black),
                                            startX = 0f,
                                            endX = size.width,
                                        ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                ) {
                    QuietAmbientIllustrationCanvas(
                        illustrationId = illustrationId,
                        bgColor = paperColor,
                        accentColor = accentColor,
                        inkColor = inkColor,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.theme_studio_live_preview_sample),
                    style = MaterialTheme.typography.bodyMedium,
                    color = inkColor,
                    modifier = Modifier.padding(end = 52.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(28.dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(accentColor),
                    )
                    Box(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(accentColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = accentColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TexturePreviewThumbnail(
    paperColor: Color,
    texture: BackgroundTexture,
    borderColor: Color,
) {
    val isDark = QuietReaderPalettes.relativeLuminance(paperColor) < 0.24
    val markColor = if (isDark) Color(0xFFE6D2AE) else Color(0xFF5A432B)
    Canvas(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(paperColor)
                .border(0.75.dp, borderColor, RoundedCornerShape(7.dp)),
    ) {
        drawStudioTexturePattern(
            texture = texture,
            markColor = markColor,
            isDark = isDark,
            strength = 0.72f,
            scale = 1f,
            compact = true,
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStudioTexturePattern(
    texture: BackgroundTexture,
    markColor: Color,
    isDark: Boolean,
    strength: Float,
    scale: Float,
    compact: Boolean,
) {
    val alphaBoost = if (compact) 1.0f else (0.35f + strength * 0.95f).coerceIn(0.25f, 1.3f)
    when (texture) {
        BackgroundTexture.NONE, BackgroundTexture.CUSTOM -> Unit
        BackgroundTexture.PAPER_GRAIN -> {
            val count = if (compact) 70 else 170
            var seed = 31
            repeat(count) {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val x = (seed % 1000) / 1000f * size.width
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val y = (seed % 1000) / 1000f * size.height
                val a = (0.09f * alphaBoost).coerceAtMost(0.20f)
                drawCircle(markColor.copy(alpha = a), radius = (0.65f * scale).coerceIn(0.45f, 1.25f), center = Offset(x, y))
            }
        }
        BackgroundTexture.WASHI -> {
            val silkColor = if (isDark) Color(0xFFF0E6D0) else Color(0xFF9C886C)
            val count = if (compact) 9 else 22
            var seed = 109
            repeat(count) {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val x = (seed % 1000) / 1000f * size.width
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val y = (seed % 1000) / 1000f * size.height
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val dx = (((seed % 200) - 100) / 100f) * (if (compact) 14.dp.toPx() else 28.dp.toPx()) * scale
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val dy = (((seed % 200) - 100) / 100f) * (if (compact) 10.dp.toPx() else 20.dp.toPx()) * scale
                val a = ((if (it % 2 == 0) 0.24f else 0.14f) * alphaBoost).coerceAtMost(0.36f)
                drawLine(silkColor.copy(alpha = a), Offset(x, y), Offset(x + dx, y + dy), strokeWidth = 1.05f)
            }
        }
        BackgroundTexture.COTTON -> {
            val step = (if (compact) 5.5f else 9f).dp.toPx() * scale.coerceIn(0.6f, 1.5f)
            val highlightColor = if (isDark) Color(0xFFEBE1D1) else Color(0xFFFFFFFF)
            val r = (step * 0.28f).coerceIn(1.1f, 3.6f)
            var y = step * 0.5f
            var row = 0
            while (y < size.height) {
                var x = if (row % 2 == 0) step * 0.5f else step
                while (x < size.width) {
                    drawCircle(markColor.copy(alpha = (0.13f * alphaBoost).coerceAtMost(0.24f)), radius = r, center = Offset(x + 0.6f, y + 0.6f))
                    drawCircle(highlightColor.copy(alpha = (0.18f * alphaBoost).coerceAtMost(0.32f)), radius = r * 0.85f, center = Offset(x - 0.5f, y - 0.5f))
                    x += step
                }
                y += step * 0.85f
                row++
            }
        }
        BackgroundTexture.LAID -> {
            val ribStep = (if (compact) 2.6f else 3.8f).dp.toPx() * scale.coerceIn(0.6f, 1.5f)
            var y = ribStep * 0.5f
            while (y < size.height) {
                drawLine(markColor.copy(alpha = (0.15f * alphaBoost).coerceAtMost(0.26f)), Offset(0f, y), Offset(size.width, y), strokeWidth = 0.8f)
                y += ribStep
            }
            val chainStep = (if (compact) 16f else 28f).dp.toPx() * scale.coerceIn(0.6f, 1.5f)
            var x = chainStep * 0.5f
            while (x < size.width) {
                drawLine(markColor.copy(alpha = (0.24f * alphaBoost).coerceAtMost(0.38f)), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.15f)
                x += chainStep
            }
        }
        BackgroundTexture.NEWSPRINT -> {
            val inkGray = if (isDark) Color(0xFFB8C2CC) else Color(0xFF3A3F45)
            val streakCount = if (compact) 14 else 32
            var seed = 73
            repeat(streakCount) {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val x = (seed % 1000) / 1000f * size.width
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val y = (seed % 1000) / 1000f * size.height
                val len = (if (compact) 7f else 14f).dp.toPx() * scale
                drawLine(inkGray.copy(alpha = (0.18f * alphaBoost).coerceAtMost(0.32f)), Offset(x, y), Offset(x + len, y), strokeWidth = 0.9f)
            }
            val fleckCount = if (compact) 36 else 95
            repeat(fleckCount) {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val x = (seed % 1000) / 1000f * size.width
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val y = (seed % 1000) / 1000f * size.height
                val a = ((if (it % 4 == 0) 0.28f else 0.14f) * alphaBoost).coerceAtMost(0.40f)
                drawCircle(inkGray.copy(alpha = a), radius = (if (it % 4 == 0) 1.25f else 0.75f) * scale.coerceIn(0.6f, 1.4f), center = Offset(x, y))
            }
        }
        BackgroundTexture.KRAFT -> {
            val kraftInk = if (isDark) Color(0xFFD2A675) else Color(0xFF5A381B)
            val streakCount = if (compact) 22 else 52
            var seed = 157
            repeat(streakCount) {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val x = (seed % 1000) / 1000f * size.width
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val y = (seed % 1000) / 1000f * size.height
                val len = (if (compact) 10f else 22f).dp.toPx() * scale
                drawLine(kraftInk.copy(alpha = (0.20f * alphaBoost).coerceAtMost(0.34f)), Offset(x, y), Offset(x + len, y + 1.2f), strokeWidth = 1.0f)
            }
            repeat(if (compact) 14 else 38) {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val x = (seed % 1000) / 1000f * size.width
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val y = (seed % 1000) / 1000f * size.height
                drawCircle(kraftInk.copy(alpha = (0.26f * alphaBoost).coerceAtMost(0.38f)), radius = 1.05f, center = Offset(x, y))
            }
        }
        BackgroundTexture.LINEN -> {
            val step = (if (compact) 4.5f else 7.5f).dp.toPx() * scale.coerceIn(0.6f, 1.5f)
            var y = step * 0.5f
            while (y < size.height) {
                drawLine(markColor.copy(alpha = (0.16f * alphaBoost).coerceAtMost(0.28f)), Offset(0f, y), Offset(size.width, y), strokeWidth = 0.9f)
                y += step
            }
            var x = step * 0.5f
            while (x < size.width) {
                drawLine(markColor.copy(alpha = (0.13f * alphaBoost).coerceAtMost(0.24f)), Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.9f)
                x += step
            }
        }
        BackgroundTexture.PARCHMENT_VIGNETTE -> {
            val edgeColor = if (isDark) Color(0xFF130E09) else Color(0xFF7B4B24)
            drawRect(
                brush =
                    Brush.radialGradient(
                        colors = listOf(Color.Transparent, edgeColor.copy(alpha = (0.24f * alphaBoost).coerceAtMost(0.38f))),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = maxOf(size.width, size.height) * 0.72f,
                    ),
            )
        }
        BackgroundTexture.RULED -> {
            val step = (if (compact) 6.5f else 11f).dp.toPx() * scale.coerceIn(0.6f, 1.5f)
            var y = step
            while (y < size.height) {
                drawLine(markColor.copy(alpha = (0.18f * alphaBoost).coerceAtMost(0.28f)), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }
        }
        BackgroundTexture.DOT_GRID -> {
            val step = (if (compact) 6.5f else 11f).dp.toPx() * scale.coerceIn(0.6f, 1.5f)
            var x = step * 0.5f
            while (x < size.width) {
                var y = step * 0.5f
                while (y < size.height) {
                    drawCircle(markColor.copy(alpha = (0.22f * alphaBoost).coerceAtMost(0.34f)), radius = 1f, center = Offset(x, y))
                    y += step
                }
                x += step
            }
        }
    }
}

@Composable
private fun SliderHeaderRow(
    title: String,
    valueText: String,
    chrome: QuietChromeTokens,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = chrome.ink)
        Text(text = valueText, style = MaterialTheme.typography.labelSmall, color = chrome.inkMuted)
    }
}

@Composable
private fun SliderCaptionRow(
    left: String,
    center: String,
    right: String,
    chrome: QuietChromeTokens,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = left, style = MaterialTheme.typography.labelSmall, color = chrome.inkMuted)
        if (center.isNotEmpty()) {
            Text(text = center, style = MaterialTheme.typography.labelSmall, color = chrome.inkMuted)
        }
        Text(text = right, style = MaterialTheme.typography.labelSmall, color = chrome.inkMuted)
    }
}

@Composable
private fun StudioPill(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(if (selected) chrome.accentSoft else chrome.card)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) chrome.accent else chrome.inkMuted,
        )
    }
}

@Composable
private fun StudioSectionLabel(
    text: String,
    chrome: QuietChromeTokens,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = chrome.inkMuted,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun StudioCustomTextureChip(
    texture: CustomBackgroundTexture,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val initialLightBmp =
        remember(texture.lightFilePath) {
            CustomTextureStore.cachedThumbnail(texture.lightFilePath)?.asImageBitmap()
        }
    val lightBmp =
        produceState<ImageBitmap?>(initialLightBmp, texture.lightFilePath) {
            if (value == null) {
                value =
                    withContext(Dispatchers.IO) {
                        CustomTextureStore.loadThumbnail(texture.lightFilePath)?.asImageBitmap()
                    }
            }
        }.value
    val initialDarkBmp =
        remember(texture.darkFilePath) {
            CustomTextureStore.cachedThumbnail(texture.darkFilePath)?.asImageBitmap()
        }
    val darkBmp =
        produceState<ImageBitmap?>(initialDarkBmp, texture.darkFilePath) {
            if (value == null) {
                value =
                    withContext(Dispatchers.IO) {
                        CustomTextureStore.loadThumbnail(texture.darkFilePath)?.asImageBitmap()
                    }
            }
        }.value
    Box(modifier = Modifier.width(70.dp)) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (selected) chrome.card else Color.Transparent,
            border =
                BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                ),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onSelect),
        ) {
            Column(
                modifier = Modifier.padding(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(0.75.dp, chrome.border, RoundedCornerShape(8.dp)),
                ) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFFF2ECE1))) {
                        lightBmp?.let {
                            Image(
                                bitmap = it,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFF1F2225))) {
                        darkBmp?.let {
                            Image(
                                bitmap = it,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                Text(
                    text = texture.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) chrome.ink else chrome.inkMuted,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Surface(
                shape = CircleShape,
                color = chrome.ink.copy(alpha = 0.85f),
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(16.dp)
                        .clickable(onClick = onDelete),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Lucide.X,
                        contentDescription = "Remove custom texture",
                        tint = chrome.card,
                        modifier = Modifier.size(10.dp),
                    )
                }
            }
        }
    }
}

private const val WARM_NIGHT_TEXTURE_INTENSITY = 0.38f
private const val TEXTURE_RIGHT_BLEED_DP = 14
private const val TEXTURE_EDGE_FADE_DP = 28
private const val TEXTURE_EDGE_FADE_MAX_RATIO = 0.25f
private const val TEXTURE_EDGE_FADE_EPSILON = 0.001f
private const val TEXTURE_EDGE_FADE_ANIM_MS = 180
