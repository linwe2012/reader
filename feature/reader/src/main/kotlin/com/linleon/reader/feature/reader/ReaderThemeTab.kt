package com.linleon.reader.feature.reader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThemeSwatchCapsules
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.theme.CustomTextureStore
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.QuietThemePreset
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.core.ui.theme.localizedLabel
import com.linleon.reader.core.ui.theme.localizedName
import com.linleon.reader.core.ui.theme.localizedSubtitle
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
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
 * Quiet Reader Theme tab inside the Style (`Aa`) drawer:
 * 3-swatch horizontal capsule theme rows, Customize button to Theme Studio,
 * quick system/OLED/saved pills, horizontal tactile paper texture cards, and brightness slider.
 */
@Composable
internal fun ReaderThemeTabContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenThemeStudio: () -> Unit = {},
) {
    val appDark = LocalReaderIsDark.current
    val active = remember(settings, appDark) { ReaderThemeResolver.resolve(settings, appDark) }
    val activeMode = remember(settings) { ReaderThemeResolver.effectiveThemeMode(settings) }
    val defaultThemeName = stringResource(UiR.string.reader_theme_default_name)
    var editorOpen by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf(defaultThemeName) }
    var draftPaper by remember(active.backgroundHex) { mutableStateOf(active.backgroundHex) }
    var draftInk by remember(active.textHex) { mutableStateOf(active.textHex) }

    val modeOptions = listOf(AppThemeMode.LIGHT, AppThemeMode.DARK, AppThemeMode.SYSTEM)
    val modeLabels =
        listOf(
            stringResource(UiR.string.reader_theme_light),
            stringResource(UiR.string.settings_dark),
            stringResource(UiR.string.reader_theme_system),
        )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        // Explicit Light / Dark / System mode switcher — preserves remembered light & dark palettes
        QuietSegmentedControl(
            items = modeLabels,
            selectedIndex = modeOptions.indexOf(activeMode).coerceAtLeast(0),
            onSelect = { index ->
                val nextMode = modeOptions[index]
                onUpdateSettings { current ->
                    val lightPair = ReaderThemeResolver.resolvedLightPair(current)
                    val darkPair = ReaderThemeResolver.resolvedDarkPair(current)
                    val targetDark =
                        when (nextMode) {
                            AppThemeMode.DARK -> true
                            AppThemeMode.LIGHT -> false
                            AppThemeMode.SYSTEM -> appDark
                        }
                    val (targetBg, targetFg) = if (targetDark) darkPair else lightPair
                    current.copy(
                        readerThemeMode = nextMode,
                        followSystemTheme = nextMode == AppThemeMode.SYSTEM,
                        themePreset = ReaderThemePreset.CUSTOM,
                        customBackgroundHex = targetBg,
                        customTextHex = targetFg,
                        lightBackgroundHex = lightPair.first,
                        lightTextHex = lightPair.second,
                        darkBackgroundHex = darkPair.first,
                        darkTextHex = darkPair.second,
                    )
                }
            },
            chrome = chrome,
        )

        // Curated 3-swatch capsule rows adapted to the active Light/Dark polarity (no night flashbang)
        QuietReaderPalettes.readingPresets.forEach { preset ->
            val bgHex = preset.backgroundHexFor(active.isDark)
            val textHex = preset.textHexFor(active.isDark)
            val accentHex = preset.accentHexFor(active.isDark)
            val selected =
                settings.activeCustomPresetId == null &&
                    active.backgroundHex.equals(bgHex, ignoreCase = true) &&
                    active.textHex.equals(textHex, ignoreCase = true)
            QuietThemePresetRow(
                preset = preset,
                bgHex = bgHex,
                accentHex = accentHex,
                textHex = textHex,
                selected = selected,
                chrome = chrome,
                onClick = {
                    onUpdateSettings { current ->
                        val mode = ReaderThemeResolver.effectiveThemeMode(current)
                        val lightPair = ReaderThemeResolver.resolvedLightPair(current)
                        val darkPair = ReaderThemeResolver.resolvedDarkPair(current)
                        val recommendedTexture = preset.recommendedTexture
                        val applyRecommendedTexture =
                            recommendedTexture != null && current.backgroundTexture == BackgroundTexture.NONE
                        current.copy(
                            readerThemeMode = mode,
                            followSystemTheme = mode == AppThemeMode.SYSTEM,
                            themePreset = ReaderThemePreset.CUSTOM,
                            customBackgroundHex = bgHex,
                            customTextHex = textHex,
                            lightBackgroundHex = if (active.isDark) lightPair.first else bgHex,
                            lightTextHex = if (active.isDark) lightPair.second else textHex,
                            darkBackgroundHex = if (active.isDark) bgHex else darkPair.first,
                            darkTextHex = if (active.isDark) textHex else darkPair.second,
                            accentColorHex = accentHex,
                            backgroundTexture =
                                if (applyRecommendedTexture) recommendedTexture else current.backgroundTexture,
                            backgroundTextureIntensity =
                                if (applyRecommendedTexture) WARM_NIGHT_TEXTURE_INTENSITY else current.backgroundTextureIntensity,
                            activeCustomPresetId = null,
                        )
                    }
                },
            )
        }

        // Customize button -> opens dedicated Theme Customization Studio (Back returns to Reader)
        val customizeShape = RoundedCornerShape(14.dp)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(customizeShape)
                    .background(chrome.card)
                    .border(1.dp, chrome.border, customizeShape)
                    .clickable(onClick = onOpenThemeStudio)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Lucide.SlidersHorizontal,
                contentDescription = null,
                tint = chrome.accent,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(UiR.string.theme_tab_customize_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                )
                Text(
                    text = stringResource(UiR.string.theme_tab_customize_sub),
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                )
            }
            Icon(
                imageVector = Lucide.ChevronRight,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(17.dp),
            )
        }

        // Quick utility pills: OLED Black, matching-polarity saved presets, inline hex
        val matchingSavedPresets =
            remember(settings.savedThemePresets, active.isDark) {
                settings.savedThemePresets.filter { saved ->
                    ReaderThemeResolver.isHexDark(saved.backgroundHex) == active.isDark
                }
            }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuietQuickPill(
                label = stringResource(UiR.string.theme_tab_oled_black),
                selected =
                    active.isDark &&
                        active.backgroundHex.equals(ReaderThemeResolver.OLED_BG_HEX, ignoreCase = true),
                chrome = chrome,
                onClick = {
                    onUpdateSettings { current ->
                        val mode = ReaderThemeResolver.effectiveThemeMode(current)
                        val nextMode = if (mode == AppThemeMode.LIGHT) AppThemeMode.DARK else mode
                        val lightPair = ReaderThemeResolver.resolvedLightPair(current)
                        current.copy(
                            readerThemeMode = nextMode,
                            followSystemTheme = nextMode == AppThemeMode.SYSTEM,
                            themePreset = ReaderThemePreset.OLED_TRUE_BLACK,
                            customBackgroundHex = ReaderThemeResolver.OLED_BG_HEX,
                            customTextHex = ReaderThemeResolver.OLED_TEXT_HEX,
                            lightBackgroundHex = lightPair.first,
                            lightTextHex = lightPair.second,
                            darkBackgroundHex = ReaderThemeResolver.OLED_BG_HEX,
                            darkTextHex = ReaderThemeResolver.OLED_TEXT_HEX,
                            activeCustomPresetId = null,
                        )
                    }
                },
            )
            matchingSavedPresets.forEach { saved ->
                QuietQuickPill(
                    label = saved.name,
                    selected = settings.activeCustomPresetId == saved.id,
                    chrome = chrome,
                    onClick = {
                        onUpdateSettings { current ->
                            val mode = ReaderThemeResolver.effectiveThemeMode(current)
                            val lightPair = ReaderThemeResolver.resolvedLightPair(current)
                            val darkPair = ReaderThemeResolver.resolvedDarkPair(current)
                            val savedDark = ReaderThemeResolver.isHexDark(saved.backgroundHex)
                            current.copy(
                                readerThemeMode = mode,
                                followSystemTheme = mode == AppThemeMode.SYSTEM,
                                themePreset = ReaderThemePreset.CUSTOM,
                                customBackgroundHex = saved.backgroundHex,
                                customTextHex = saved.textHex,
                                lightBackgroundHex = if (savedDark) lightPair.first else saved.backgroundHex,
                                lightTextHex = if (savedDark) lightPair.second else saved.textHex,
                                darkBackgroundHex = if (savedDark) saved.backgroundHex else darkPair.first,
                                darkTextHex = if (savedDark) saved.textHex else darkPair.second,
                                activeCustomPresetId = saved.id,
                            )
                        }
                    },
                )
            }
            QuietQuickPill(
                label = stringResource(if (editorOpen) UiR.string.theme_tab_close_hex else UiR.string.theme_tab_quick_hex),
                selected = editorOpen,
                chrome = chrome,
                onClick = {
                    draftPaper = active.backgroundHex
                    draftInk = active.textHex
                    editorOpen = !editorOpen
                },
            )
        }

        if (editorOpen) {
            CustomThemeInlineEditor(
                draftName = draftName,
                draftPaper = draftPaper,
                draftInk = draftInk,
                activeCustomPresetId = settings.activeCustomPresetId,
                chrome = chrome,
                onNameChange = { draftName = it },
                onPaperChange = { draftPaper = it },
                onInkChange = { draftInk = it },
                onApply = {
                    onUpdateSettings { current ->
                        val bg = draftPaper.uppercase()
                        val fg = draftInk.uppercase()
                        val bgDark = ReaderThemeResolver.isHexDark(bg)
                        val mode = ReaderThemeResolver.effectiveThemeMode(current)
                        val nextMode =
                            if (bgDark == active.isDark) {
                                mode
                            } else if (bgDark) {
                                AppThemeMode.DARK
                            } else {
                                AppThemeMode.LIGHT
                            }
                        val lightPair = ReaderThemeResolver.resolvedLightPair(current)
                        val darkPair = ReaderThemeResolver.resolvedDarkPair(current)
                        current.copy(
                            readerThemeMode = nextMode,
                            followSystemTheme = nextMode == AppThemeMode.SYSTEM,
                            themePreset = ReaderThemePreset.CUSTOM,
                            customBackgroundHex = bg,
                            customTextHex = fg,
                            lightBackgroundHex = if (bgDark) lightPair.first else bg,
                            lightTextHex = if (bgDark) lightPair.second else fg,
                            darkBackgroundHex = if (bgDark) bg else darkPair.first,
                            darkTextHex = if (bgDark) fg else darkPair.second,
                            activeCustomPresetId = null,
                        )
                    }
                },
                onSave = {
                    val item =
                        CustomThemePreset(
                            UUID.randomUUID().toString(),
                            draftName.trim().ifBlank { defaultThemeName },
                            draftPaper.uppercase(),
                            draftInk.uppercase(),
                        )
                    onUpdateSettings { current ->
                        val bgDark = ReaderThemeResolver.isHexDark(item.backgroundHex)
                        val mode = ReaderThemeResolver.effectiveThemeMode(current)
                        val nextMode =
                            if (bgDark == active.isDark) {
                                mode
                            } else if (bgDark) {
                                AppThemeMode.DARK
                            } else {
                                AppThemeMode.LIGHT
                            }
                        val lightPair = ReaderThemeResolver.resolvedLightPair(current)
                        val darkPair = ReaderThemeResolver.resolvedDarkPair(current)
                        current.copy(
                            readerThemeMode = nextMode,
                            followSystemTheme = nextMode == AppThemeMode.SYSTEM,
                            themePreset = ReaderThemePreset.CUSTOM,
                            customBackgroundHex = item.backgroundHex,
                            customTextHex = item.textHex,
                            lightBackgroundHex = if (bgDark) lightPair.first else item.backgroundHex,
                            lightTextHex = if (bgDark) lightPair.second else item.textHex,
                            darkBackgroundHex = if (bgDark) item.backgroundHex else darkPair.first,
                            darkTextHex = if (bgDark) item.textHex else darkPair.second,
                            savedThemePresets = current.savedThemePresets + item,
                            activeCustomPresetId = item.id,
                        )
                    }
                    editorOpen = false
                },
                onDelete = {
                    onUpdateSettings {
                        it.copy(
                            savedThemePresets = it.savedThemePresets.filterNot { item -> item.id == settings.activeCustomPresetId },
                            activeCustomPresetId = null,
                        )
                    }
                },
            )
        }

        // Paper Texture Studio Card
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
        var intensity by remember(settings.sanitizedTextureIntensity) { mutableFloatStateOf(settings.sanitizedTextureIntensity) }
        val builtInTextures = remember { BackgroundTexture.entries.filter { it != BackgroundTexture.CUSTOM } }
        val activeCustomTex = settings.activeCustomTexture
        QuietGroupCard(chrome = chrome) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.theme_studio_paper_texture),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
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
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                items(builtInTextures) { texture ->
                    val selected = settings.backgroundTexture == texture
                    Surface(
                        modifier =
                            Modifier
                                .width(72.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onUpdateSettings { it.copy(backgroundTexture = texture) } },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) chrome.card else Color.Transparent,
                        border =
                            BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) chrome.accent else chrome.borderSubtle,
                            ),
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
                                        .readerBackgroundTexture(
                                            active.backgroundColor,
                                            texture,
                                            intensity,
                                            active.isDark,
                                        ).border(0.75.dp, chrome.border, RoundedCornerShape(8.dp)),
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
                    CustomTextureSplitChip(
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
                        modifier =
                            Modifier
                                .width(72.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isImportingTexture) {
                                    texturePickerLauncher.launch(arrayOf("image/*"))
                                },
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, chrome.borderSubtle),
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
                                    contentDescription = stringResource(UiR.string.theme_texture_add_bg_cd),
                                    tint = chrome.inkMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                text =
                                    stringResource(
                                        if (isImportingTexture) UiR.string.theme_texture_adding else UiR.string.theme_texture_add_image,
                                    ),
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
                    items =
                        listOf(
                            stringResource(UiR.string.theme_texture_tile),
                            stringResource(UiR.string.theme_texture_fill_page),
                        ),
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
            if (settings.backgroundTexture != BackgroundTexture.NONE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(UiR.string.theme_studio_texture_strength),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                    Text(
                        text = "${(intensity * PERCENT_SCALE).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                }
                QuietThinSlider(
                    value = intensity,
                    onValueChange = { intensity = it },
                    onValueChangeFinished = {
                        val value = intensity
                        onUpdateSettings { it.copy(backgroundTextureIntensity = value) }
                    },
                    chrome = chrome,
                    valueRange = ReaderSettings.MIN_TEXTURE_INTENSITY..ReaderSettings.MAX_TEXTURE_INTENSITY,
                )
                QuietSwitchRow(
                    title = stringResource(UiR.string.theme_studio_scroll_texture_with_text),
                    subtitle = stringResource(UiR.string.theme_studio_scroll_texture_with_text_sub),
                    checked = settings.scrollBackgroundTextureWithText,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(scrollBackgroundTextureWithText = enabled) }
                    },
                    chrome = chrome,
                )
            }
        }
    }
}

/** Standalone Lighting panel (screen brightness + extra dim filter), decoupled from Theme. */
@Composable
internal fun QuietLightingPanel(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val useSystemBrightness = settings.brightnessOverride == null
    var brightness by remember(settings.brightnessOverride) {
        mutableFloatStateOf(settings.brightnessOverride ?: DEFAULT_BRIGHTNESS)
    }
    Column(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        QuietGroupCard(chrome = chrome) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text =
                        if (useSystemBrightness) {
                            stringResource(UiR.string.theme_tab_brightness_system)
                        } else {
                            stringResource(
                                UiR.string.theme_tab_brightness_percent,
                                (brightness * PERCENT_SCALE).roundToInt(),
                            )
                        },
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                QuietQuickPill(
                    label = stringResource(UiR.string.reader_theme_system),
                    selected = useSystemBrightness,
                    chrome = chrome,
                    onClick = {
                        onUpdateSettings { current ->
                            current.copy(
                                brightnessOverride =
                                    if (useSystemBrightness) brightness.coerceIn(0.01f, 1f) else null,
                            )
                        }
                    },
                )
            }
            QuietThinSlider(
                value = brightness,
                onValueChange = {
                    brightness = it
                    onUpdateSettings { current ->
                        current.copy(brightnessOverride = it.coerceIn(0.01f, 1f))
                    }
                },
                chrome = chrome,
                valueRange = 0.01f..1f,
            )
            QuietHairlineDivider(chrome)
            QuietSwitchRow(
                title = stringResource(UiR.string.settings_extra_dim),
                subtitle = stringResource(UiR.string.settings_extra_dim_sub),
                checked = settings.extraDimEnabled,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(extraDimEnabled = enabled) }
                },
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
                        text = "${(dimLevel * PERCENT_SCALE).roundToInt()}%",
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
                                    it.coerceIn(
                                        ReaderSettings.MIN_EXTRA_DIM_LEVEL,
                                        ReaderSettings.MAX_EXTRA_DIM_LEVEL,
                                    ),
                            )
                        }
                    },
                    chrome = chrome,
                    valueRange = ReaderSettings.MIN_EXTRA_DIM_LEVEL..ReaderSettings.MAX_EXTRA_DIM_LEVEL,
                )
            }
            QuietHairlineDivider(chrome)
            QuietSwitchRow(
                title = stringResource(UiR.string.reader_lighting_float_edge),
                subtitle = stringResource(UiR.string.reader_lighting_float_edge_sub),
                checked = settings.showFloatingLightingControl,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(showFloatingLightingControl = enabled) }
                },
                chrome = chrome,
            )
        }
    }
}

@Composable
private fun QuietThemePresetRow(
    preset: QuietThemePreset,
    bgHex: String,
    accentHex: String,
    textHex: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (selected) chrome.card else chrome.groupBg)
                .then(
                    if (selected) {
                        Modifier.border(1.5.dp, chrome.accent, shape)
                    } else {
                        Modifier
                    },
                ).clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = preset.localizedName(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preset.localizedSubtitle(),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        QuietThemeSwatchCapsules(
            bgHex = bgHex,
            accentHex = accentHex,
            inkHex = textHex,
            borderColor = chrome.border,
        )
    }
}

@Composable
private fun QuietQuickPill(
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
                .background(if (selected) chrome.card else chrome.groupBg)
                .border(
                    width = if (selected) 1.25.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                    shape = shape,
                ).clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) chrome.ink else chrome.inkMuted,
        )
    }
}

@Composable
private fun CustomThemeInlineEditor(
    draftName: String,
    draftPaper: String,
    draftInk: String,
    activeCustomPresetId: String?,
    chrome: QuietChromeTokens,
    onNameChange: (String) -> Unit,
    onPaperChange: (String) -> Unit,
    onInkChange: (String) -> Unit,
    onApply: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    val validDraft = ReaderSettings.isValidHexColor(draftPaper) && ReaderSettings.isValidHexColor(draftInk)
    QuietGroupCard(chrome = chrome) {
        Text(stringResource(UiR.string.theme_tab_custom_colors), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        OutlinedTextField(
            value = draftName,
            onValueChange = onNameChange,
            label = { Text(stringResource(UiR.string.reader_theme_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = draftPaper,
                onValueChange = onPaperChange,
                label = { Text(stringResource(UiR.string.theme_studio_paper)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = draftInk,
                onValueChange = onInkChange,
                label = { Text(stringResource(UiR.string.theme_studio_ink)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(enabled = validDraft, onClick = onApply) { Text(stringResource(UiR.string.reader_theme_apply), color = chrome.ink) }
            TextButton(enabled = validDraft, onClick = onSave) { Text(stringResource(UiR.string.reader_theme_save), color = chrome.accent) }
            if (activeCustomPresetId != null) {
                TextButton(
                    onClick = onDelete,
                ) { Text(stringResource(UiR.string.reader_theme_delete), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun CustomTextureSplitChip(
    texture: CustomBackgroundTexture,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val lightBmp =
        produceState<ImageBitmap?>(null, texture.lightFilePath) {
            value =
                withContext(Dispatchers.IO) {
                    CustomTextureStore.loadThumbnail(texture.lightFilePath)?.asImageBitmap()
                }
        }.value
    val darkBmp =
        produceState<ImageBitmap?>(null, texture.darkFilePath) {
            value =
                withContext(Dispatchers.IO) {
                    CustomTextureStore.loadThumbnail(texture.darkFilePath)?.asImageBitmap()
                }
        }.value
    Box(modifier = Modifier.width(72.dp)) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onSelect),
            shape = RoundedCornerShape(12.dp),
            color = if (selected) chrome.card else Color.Transparent,
            border =
                BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                ),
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
                        contentDescription = stringResource(UiR.string.theme_texture_remove_cd),
                        tint = chrome.card,
                        modifier = Modifier.size(10.dp),
                    )
                }
            }
        }
    }
}

private const val PERCENT_SCALE = 100f
private const val DEFAULT_BRIGHTNESS = 0.5f
private const val WARM_NIGHT_TEXTURE_INTENSITY = 0.38f
