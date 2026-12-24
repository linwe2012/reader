package com.linleon.reader.feature.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowLeftRight
import com.composables.icons.lucide.BookmarkPlus
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.style.AvailableFontFamily
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.CustomThemePreset
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Clean bottom sheet with Theme (including full HSV color picker & saved presets),
 * Font (off-main-thread discovery & smooth drag drafts), Layout, and Navigation tabs,
 * plus an always-visible header handle/close button and pinned bottom close bar.
 */
@Composable
fun ReaderSettingsSheet(
    settings: ReaderSettings,
    isFixedLayout: Boolean,
    sampleText: String,
    keepScreenOnRemainingSeconds: Int,
    onExtendKeepScreenOn: () -> Unit,
    onCancelKeepScreenOn: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { SWIPE_DISMISS_THRESHOLD_DP.dp.toPx() }
    var selectedTab by remember { mutableIntStateOf(0) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val tabs = listOf("Theme", "Font", "Layout", "Navigation")

    // IMPORTANT: pass explicit contentColor = onSurface and solid surface color so Material 3
    // never falls back to black LocalContentColor from outside the sheet.
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = dragOffsetY },
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
        ) {
            // Interactive swipe-down handle (pull down to dismiss, no redundant top X)
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .pointerInput(dismissThresholdPx) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (dragOffsetY > dismissThresholdPx) {
                                        dragOffsetY = 0f
                                        onDismiss()
                                    } else {
                                        dragOffsetY = 0f
                                    }
                                },
                                onDragCancel = { dragOffsetY = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                },
                            )
                        },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .width(44.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)),
                )
            }
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.primary,
            ) {
                tabs.forEachIndexed { index, label ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(label, maxLines = 1) },
                    )
                }
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(SHEET_BODY_HEIGHT_DP.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                when (selectedTab) {
                    0 -> ThemeTabContent(settings, onUpdateSettings)
                    1 -> FontTabContent(settings, isFixedLayout, sampleText, onUpdateSettings, onPickCustomFont)
                    2 -> LayoutTabContent(settings, isFixedLayout, onUpdateSettings)
                    else ->
                        NavigationTabContent(
                            settings = settings,
                            keepScreenOnRemainingSeconds = keepScreenOnRemainingSeconds,
                            onExtendKeepScreenOn = onExtendKeepScreenOn,
                            onCancelKeepScreenOn = onCancelKeepScreenOn,
                            onUpdateSettings = onUpdateSettings,
                        )
                }
            }
            // Pinned bottom bar so Close/Done is ALWAYS visible without scrolling
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isSystemDark = com.linleon.reader.core.ui.theme.LocalReaderIsDark.current
                val activePalette = remember(settings, isSystemDark) { ReaderThemeResolver.resolve(settings, isSystemDark) }
                val activeLabel =
                    when {
                        settings.followSystemTheme -> "System theme"
                        settings.themePreset == ReaderThemePreset.CUSTOM -> {
                            settings.savedThemePresets
                                .firstOrNull { it.id == settings.activeCustomPresetId }
                                ?.name
                                ?: "Custom theme"
                        }
                        else ->
                            when (settings.themePreset) {
                                ReaderThemePreset.LIGHT -> "Light"
                                ReaderThemePreset.WARM_SEPIA -> "Sepia"
                                ReaderThemePreset.DARK_GRAY -> "Dark"
                                ReaderThemePreset.OLED_TRUE_BLACK -> "OLED"
                                ReaderThemePreset.CUSTOM -> "Custom"
                            }
                    }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(activePalette.backgroundColor)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    )
                    Text(
                        text = activeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = onDismiss,
                    modifier = Modifier.height(40.dp),
                ) {
                    Icon(
                        Lucide.X,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Close")
                }
            }
        }
    }
}

@Composable
private fun ThemeTabContent(
    settings: ReaderSettings,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val isSystemDark = com.linleon.reader.core.ui.theme.LocalReaderIsDark.current
    var showColorEditor by remember(settings.themePreset) {
        mutableStateOf(settings.themePreset == ReaderThemePreset.CUSTOM && !settings.followSystemTheme)
    }

    // Visual swatch cards for built-in presets
    val builtInCards =
        listOf(
            Triple("System", if (isSystemDark) "#1F2124" else "#FFFFFF", if (isSystemDark) "#E2E4E8" else "#1A1A1A") to null,
            Triple("Light", "#FFFFFF", "#1A1A1A") to ReaderThemePreset.LIGHT,
            Triple("Sepia", "#F6EFE0", "#3D3024") to ReaderThemePreset.WARM_SEPIA,
            Triple("Dark", "#1F2124", "#E2E4E8") to ReaderThemePreset.DARK_GRAY,
            Triple("OLED", "#000000", "#D8D8D8") to ReaderThemePreset.OLED_TRUE_BLACK,
        )

    Text("Presets", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        for ((meta, preset) in builtInCards) {
            val (label, bgHex, fgHex) = meta
            val selected =
                if (preset == null) {
                    settings.followSystemTheme
                } else {
                    !settings.followSystemTheme && settings.themePreset == preset
                }
            ThemeSwatchCard(
                label = label,
                bgColor = parseHexToColor(bgHex),
                fgColor = parseHexToColor(fgHex),
                selected = selected,
                onClick = {
                    if (preset == null) {
                        onUpdateSettings { it.copy(followSystemTheme = true, activeCustomPresetId = null) }
                        showColorEditor = false
                    } else {
                        onUpdateSettings {
                            it.copy(
                                themePreset = preset,
                                followSystemTheme = false,
                                activeCustomPresetId = null,
                            )
                        }
                        showColorEditor = false
                    }
                },
            )
        }
        // Custom entry card
        ThemeSwatchCard(
            label = "Custom",
            bgColor = parseHexToColor(settings.customBackgroundHex),
            fgColor = parseHexToColor(settings.customTextHex),
            selected =
                !settings.followSystemTheme && settings.themePreset == ReaderThemePreset.CUSTOM && settings.activeCustomPresetId == null,
            onClick = {
                onUpdateSettings {
                    it.copy(
                        themePreset = ReaderThemePreset.CUSTOM,
                        followSystemTheme = false,
                        activeCustomPresetId = null,
                    )
                }
                showColorEditor = true
            },
        )
    }

    // User-saved custom theme presets
    if (settings.savedThemePresets.isNotEmpty()) {
        Text("Saved presets", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(settings.savedThemePresets, key = { it.id }) { preset ->
                val isSelected =
                    !settings.followSystemTheme &&
                        settings.themePreset == ReaderThemePreset.CUSTOM &&
                        settings.activeCustomPresetId == preset.id
                SavedPresetCard(
                    preset = preset,
                    selected = isSelected,
                    onClick = {
                        onUpdateSettings {
                            it.copy(
                                themePreset = ReaderThemePreset.CUSTOM,
                                followSystemTheme = false,
                                customBackgroundHex = preset.backgroundHex,
                                customTextHex = preset.textHex,
                                activeCustomPresetId = preset.id,
                            )
                        }
                    },
                    onDelete = {
                        onUpdateSettings { current ->
                            current.copy(
                                savedThemePresets = current.savedThemePresets.filterNot { it.id == preset.id },
                                activeCustomPresetId =
                                    if (current.activeCustomPresetId ==
                                        preset.id
                                    ) {
                                        null
                                    } else {
                                        current.activeCustomPresetId
                                    },
                            )
                        }
                    },
                )
            }
        }
    }

    // Brightness slider
    val brightness = settings.brightnessOverride ?: DEFAULT_BRIGHTNESS
    var draftBrightness by remember(brightness) { mutableFloatStateOf(brightness) }
    Text(
        "Brightness: ${(draftBrightness * PERCENT_SCALE).roundToInt()}%",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = draftBrightness,
        onValueChange = { value ->
            draftBrightness = value
            onUpdateSettings { it.copy(brightnessOverride = value) }
        },
        valueRange = MIN_BRIGHTNESS..1f,
    )

    // Procedural background texture picker + strength slider
    val activePalette = remember(settings, isSystemDark) { ReaderThemeResolver.resolve(settings, isSystemDark) }
    var draftTextureIntensity by remember(settings.sanitizedTextureIntensity) {
        mutableFloatStateOf(settings.sanitizedTextureIntensity)
    }
    Text(
        "Background texture",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(BackgroundTexture.entries) { texture ->
            val selected = settings.backgroundTexture == texture
            val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier
                        .width(68.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onUpdateSettings { it.copy(backgroundTexture = texture) } }
                        .padding(vertical = 2.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 60.dp, height = 40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .readerBackgroundTexture(
                                baseColor = activePalette.backgroundColor,
                                texture = texture,
                                intensity = draftTextureIntensity,
                                isDark = activePalette.isDark,
                            ).border(if (selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Aa",
                        color = activePalette.textColor,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = texture.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (settings.backgroundTexture != BackgroundTexture.NONE) {
        Text(
            "Texture strength: ${(draftTextureIntensity * PERCENT_SCALE).roundToInt()}%",
            style = MaterialTheme.typography.labelMedium,
        )
        Slider(
            value = draftTextureIntensity,
            onValueChange = { next -> draftTextureIntensity = next },
            onValueChangeFinished = {
                val committed = draftTextureIntensity
                onUpdateSettings { it.copy(backgroundTextureIntensity = committed) }
            },
            valueRange = ReaderSettings.MIN_TEXTURE_INTENSITY..ReaderSettings.MAX_TEXTURE_INTENSITY,
        )
    }

    // Toggle button for the visual color editor
    OutlinedButton(
        onClick = {
            showColorEditor = !showColorEditor
            if (showColorEditor && settings.themePreset != ReaderThemePreset.CUSTOM) {
                val basePalette = ReaderThemeResolver.resolve(settings, isSystemDark)
                onUpdateSettings {
                    it.copy(
                        themePreset = ReaderThemePreset.CUSTOM,
                        followSystemTheme = false,
                        customBackgroundHex = basePalette.backgroundHex,
                        customTextHex = basePalette.textHex,
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Lucide.Palette, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (showColorEditor) "Hide color editor" else "Customize colors & save preset")
    }

    if (showColorEditor) {
        CustomColorEditor(
            backgroundHex = settings.customBackgroundHex,
            textHex = settings.customTextHex,
            onCommitColors = { bg, fg ->
                onUpdateSettings {
                    it.copy(
                        themePreset = ReaderThemePreset.CUSTOM,
                        followSystemTheme = false,
                        customBackgroundHex = bg,
                        customTextHex = fg,
                        activeCustomPresetId = null,
                    )
                }
            },
            onSavePreset = { name, bg, fg ->
                val cleanName = name.trim().ifBlank { "Preset ${settings.savedThemePresets.size + 1}" }
                val newPreset =
                    CustomThemePreset(
                        id = UUID.randomUUID().toString(),
                        name = cleanName,
                        backgroundHex = bg,
                        textHex = fg,
                    )
                onUpdateSettings {
                    it.copy(
                        themePreset = ReaderThemePreset.CUSTOM,
                        followSystemTheme = false,
                        customBackgroundHex = bg,
                        customTextHex = fg,
                        savedThemePresets = it.savedThemePresets + newPreset,
                        activeCustomPresetId = newPreset.id,
                    )
                }
            },
        )
    }
}

@Composable
private fun ThemeSwatchCard(
    label: String,
    bgColor: Color,
    fgColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val borderWidth = if (selected) 2.dp else 1.dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .width(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 2.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = 56.dp, height = 40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bgColor)
                    .border(borderWidth, borderColor, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Aa",
                color = fgColor,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SavedPresetCard(
    preset: CustomThemePreset,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier =
            Modifier
                .border(if (selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
                .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 6.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(parseHexToColor(preset.backgroundHex))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "A",
                    color = parseHexToColor(preset.textHex),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = preset.name,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    Lucide.X,
                    contentDescription = "Delete preset ${preset.name}",
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CustomColorEditor(
    backgroundHex: String,
    textHex: String,
    onCommitColors: (bgHex: String, fgHex: String) -> Unit,
    onSavePreset: (name: String, bgHex: String, fgHex: String) -> Unit,
) {
    var editingBackground by remember { mutableStateOf(true) }
    var draftBgHex by remember(backgroundHex) { mutableStateOf(ReaderSettings.normalizeHexColor(backgroundHex, "#FFFFFF")) }
    var draftFgHex by remember(textHex) { mutableStateOf(ReaderSettings.normalizeHexColor(textHex, "#1A1A1A")) }
    var presetName by remember { mutableStateOf("") }

    val activeHex = if (editingBackground) draftBgHex else draftFgHex
    val activeHsv = remember(activeHex) { hexToHsv(activeHex) }
    var hue by remember(editingBackground, activeHex) { mutableFloatStateOf(activeHsv[0]) }
    var sat by remember(editingBackground, activeHex) { mutableFloatStateOf(activeHsv[1]) }
    var value by remember(editingBackground, activeHex) { mutableFloatStateOf(activeHsv[2]) }
    var hexInput by remember(editingBackground, activeHex) { mutableStateOf(activeHex) }

    val previewBg = parseHexToColor(draftBgHex)
    val previewFg = parseHexToColor(draftFgHex)
    val contrast = remember(draftBgHex, draftFgHex) { contrastRatio(previewBg, previewFg) }

    fun applyHsvLocally(
        h: Float,
        s: Float,
        v: Float,
    ) {
        val hex = hsvToHex(h, s, v)
        hexInput = hex
        if (editingBackground) {
            draftBgHex = hex
        } else {
            draftFgHex = hex
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Live preview card + contrast badge
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(previewBg)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "阅读预览 · Sample text",
                        color = previewFg,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val rating =
                        when {
                            contrast >= 7.0 -> "AAA"
                            contrast >= 4.5 -> "AA"
                            else -> "Low"
                        }
                    Text(
                        text = "${"%.1f".format(contrast)}:1 $rating",
                        color = previewFg.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }

            // Target selector: Background / Text / Swap / Auto-contrast
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = editingBackground,
                    onClick = { editingBackground = true },
                    leadingIcon = {
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(previewBg)
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                        )
                    },
                    label = { Text("Background") },
                )
                FilterChip(
                    selected = !editingBackground,
                    onClick = { editingBackground = false },
                    leadingIcon = {
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(previewFg)
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                        )
                    },
                    label = { Text("Text") },
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = {
                        val newBg = draftFgHex
                        val newFg = draftBgHex
                        draftBgHex = newBg
                        draftFgHex = newFg
                        onCommitColors(newBg, newFg)
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Lucide.ArrowLeftRight, contentDescription = "Swap colors")
                }
            }

            // Quick curated swatches
            val swatches = if (editingBackground) BACKGROUND_SWATCHES else TEXT_SWATCHES
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(swatches) { hex ->
                    val swatchColor = parseHexToColor(hex)
                    val isPicked = activeHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier =
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (isPicked) 2.5.dp else 1.dp,
                                    color = if (isPicked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape,
                                ).clickable {
                                    if (editingBackground) {
                                        draftBgHex = hex
                                        onCommitColors(hex, draftFgHex)
                                    } else {
                                        draftFgHex = hex
                                        onCommitColors(draftBgHex, hex)
                                    }
                                },
                    )
                }
            }

            // Smooth HSV gradient sliders
            GradientColorSlider(
                label = "Hue",
                value = hue,
                valueRange = 0f..360f,
                gradientColors = HUE_GRADIENT_COLORS,
                onValueChange = { next ->
                    hue = next
                    applyHsvLocally(next, sat, value)
                },
                onValueChangeFinished = { onCommitColors(draftBgHex, draftFgHex) },
            )
            GradientColorSlider(
                label = "Saturation",
                value = sat,
                valueRange = 0f..1f,
                gradientColors = listOf(hsvToColor(hue, 0f, value), hsvToColor(hue, 1f, value)),
                onValueChange = { next ->
                    sat = next
                    applyHsvLocally(hue, next, value)
                },
                onValueChangeFinished = { onCommitColors(draftBgHex, draftFgHex) },
            )
            GradientColorSlider(
                label = "Tone",
                value = value,
                valueRange = 0f..1f,
                gradientColors = listOf(Color.Black, hsvToColor(hue, sat, 1f)),
                onValueChange = { next ->
                    value = next
                    applyHsvLocally(hue, sat, next)
                },
                onValueChangeFinished = { onCommitColors(draftBgHex, draftFgHex) },
            )

            // Exact hex field + Auto-contrast helper
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        hexInput = raw
                        if (ReaderSettings.isValidHexColor(raw)) {
                            val norm = raw.trim().uppercase()
                            if (editingBackground) {
                                draftBgHex = norm
                                onCommitColors(norm, draftFgHex)
                            } else {
                                draftFgHex = norm
                                onCommitColors(draftBgHex, norm)
                            }
                        }
                    },
                    label = { Text(if (editingBackground) "Background hex" else "Text hex") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        val lum = relativeLuminance(parseHexToColor(draftBgHex))
                        val autoFg = if (lum > 0.35) "#1A1A1A" else "#E6E6EA"
                        draftFgHex = autoFg
                        onCommitColors(draftBgHex, autoFg)
                    },
                ) {
                    Text("Auto text")
                }
            }

            // Save current custom color pair as a named reusable preset
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Preset name") },
                    placeholder = { Text("e.g. Night paper") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        onSavePreset(presetName, draftBgHex, draftFgHex)
                        presetName = ""
                    },
                ) {
                    Icon(Lucide.BookmarkPlus, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save")
                }
            }
        }
    }
}

@Composable
private fun GradientColorSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    gradientColors: List<Color>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(10.dp),
            ) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(gradientColors),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                )
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = valueRange,
                colors =
                    SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onSurface,
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun FontTabContent(
    settings: ReaderSettings,
    isFixedLayout: Boolean,
    sampleText: String,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit,
) {
    if (isFixedLayout) {
        Text(
            text = "Typography overrides are disabled for fixed-layout publications and PDFs.",
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    var fontQuery by remember { mutableStateOf("") }
    // Render built-in fonts immediately (< 1 ms); discover /system/fonts off the UI thread.
    val initialFonts =
        remember {
            SystemFontCatalog.builtInFamilies.map { name ->
                AvailableFontFamily(id = name, displayName = name, isSystemDiscovered = false)
            }
        }
    var allFonts by remember { mutableStateOf(initialFonts) }
    LaunchedEffect(settings.customFonts) {
        allFonts =
            withContext(Dispatchers.IO) {
                SystemFontCatalog.listAvailableFonts(settings.customFonts)
            }
    }
    val filteredFonts =
        remember(allFonts, fontQuery) {
            SystemFontCatalog.filterFonts(allFonts, fontQuery)
        }
    val selectedCustom =
        remember(settings.customFonts, settings.customFontId) {
            settings.customFonts.firstOrNull { it.id == settings.customFontId }
        }
    var missingSelected by remember(selectedCustom?.filePath) { mutableStateOf(false) }
    LaunchedEffect(selectedCustom?.filePath) {
        val path = selectedCustom?.filePath
        missingSelected =
            if (path == null) {
                false
            } else {
                withContext(Dispatchers.IO) { !SystemFontCatalog.resolveFontFileExists(path) }
            }
    }
    val isSystemDark = com.linleon.reader.core.ui.theme.LocalReaderIsDark.current
    val palette =
        remember(settings, isSystemDark) {
            ReaderThemeResolver.resolve(settings, systemIsDark = isSystemDark)
        }
    val previewFontFamily =
        remember(settings.fontFamily, selectedCustom) {
            SystemFontCatalog.resolveComposeFontFamily(settings.fontFamily, selectedCustom)
        }
    // Local slider drafts keep preview 120 FPS and commit full-book re-pagination once on release.
    var draftFontScale by remember(settings.sanitizedFontSizeScale) { mutableFloatStateOf(settings.sanitizedFontSizeScale) }
    var draftFontWeight by remember(settings.sanitizedFontWeight) { mutableFloatStateOf(settings.sanitizedFontWeight.toFloat()) }
    val displayWeight =
        ((draftFontWeight / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
            .coerceIn(ReaderSettings.MIN_FONT_WEIGHT, ReaderSettings.MAX_FONT_WEIGHT)

    // Live sample preview from the open book (Phase 7)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = palette.backgroundColor,
        tonalElevation = 0.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
    ) {
        Text(
            text = sampleText.ifBlank { DEFAULT_SAMPLE_TEXT },
            color = palette.textColor,
            fontFamily = previewFontFamily,
            fontWeight = FontWeight(displayWeight),
            fontSize = (SAMPLE_BASE_SP * draftFontScale).coerceIn(12f, 28f).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .background(palette.backgroundColor)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
    if (missingSelected) {
        Text(
            text = "Selected imported font file is missing; falling back to system font.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    LabeledSwitchRow(
        label = "Respect publisher styles",
        checked = settings.publisherStyles,
        onCheckedChange = { enabled -> onUpdateSettings { it.copy(publisherStyles = enabled) } },
    )
    Text(
        text = "Font size: ${(draftFontScale * PERCENT_SCALE).roundToInt()}%",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = draftFontScale,
        onValueChange = { scale -> draftFontScale = scale },
        onValueChangeFinished = {
            val committed = draftFontScale
            onUpdateSettings { it.copy(fontSizeScale = committed) }
        },
        valueRange = ReaderSettings.MIN_FONT_SCALE..ReaderSettings.MAX_FONT_SCALE,
    )
    Text(
        text = "Font weight: $displayWeight",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = draftFontWeight,
        onValueChange = { weight -> draftFontWeight = weight },
        onValueChangeFinished = {
            val committed = ((draftFontWeight / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
            onUpdateSettings { it.copy(fontWeight = committed, publisherStyles = false) }
        },
        valueRange = ReaderSettings.MIN_FONT_WEIGHT.toFloat()..ReaderSettings.MAX_FONT_WEIGHT.toFloat(),
    )
    OutlinedTextField(
        value = fontQuery,
        onValueChange = { fontQuery = it },
        label = { Text("Search device & imported fonts") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    val visibleFonts = remember(filteredFonts) { filteredFonts.take(MAX_VISIBLE_FONTS) }
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(visibleFonts, key = { it.id }) { font ->
            val isSelected =
                if (font.isCustom) {
                    settings.customFontId == font.customFontId
                } else {
                    settings.customFontId == null && settings.fontFamily == font.displayName
                }
            val label =
                if (font.isCustom && !font.available) {
                    "${font.displayName} (missing)"
                } else {
                    font.displayName
                }
            FilterChip(
                selected = isSelected,
                onClick = {
                    onUpdateSettings {
                        if (font.isCustom && font.available) {
                            it.copy(
                                fontFamily = font.displayName,
                                customFontId = font.customFontId,
                                publisherStyles = false,
                            )
                        } else {
                            it.copy(
                                fontFamily = if (font.available) font.displayName else "System Serif",
                                customFontId = null,
                                publisherStyles = false,
                            )
                        }
                    }
                },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
    if (filteredFonts.isEmpty()) {
        Text(
            text = "No matching fonts found on this device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Button(onClick = onPickCustomFont) {
        Text("Import TTF / OTF / WOFF2 font")
    }
}

@Composable
private fun LayoutTabContent(
    settings: ReaderSettings,
    isFixedLayout: Boolean,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    if (isFixedLayout) {
        Text(
            text = "Reflowable layout controls are unavailable for fixed-layout documents.",
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    var draftLineHeight by remember(settings.sanitizedLineHeight) { mutableFloatStateOf(settings.sanitizedLineHeight) }
    var draftParagraphSpacing by remember(
        settings.sanitizedParagraphSpacingEm,
    ) { mutableFloatStateOf(settings.sanitizedParagraphSpacingEm) }
    var draftLetterSpacing by remember(settings.sanitizedLetterSpacingEm) { mutableFloatStateOf(settings.sanitizedLetterSpacingEm) }
    var draftHMargin by remember(
        settings.sanitizedHorizontalMarginDp,
    ) { mutableFloatStateOf(settings.sanitizedHorizontalMarginDp.toFloat()) }
    var draftVMargin by remember(settings.sanitizedVerticalMarginDp) { mutableFloatStateOf(settings.sanitizedVerticalMarginDp.toFloat()) }

    Text("Line spacing: ${"%.2f".format(draftLineHeight)}", style = MaterialTheme.typography.labelMedium)
    Slider(
        value = draftLineHeight,
        onValueChange = { v -> draftLineHeight = v },
        onValueChangeFinished = {
            val committed = draftLineHeight
            onUpdateSettings { it.copy(lineHeight = committed, publisherStyles = false) }
        },
        valueRange = ReaderSettings.MIN_LINE_HEIGHT..ReaderSettings.MAX_LINE_HEIGHT,
    )
    Text(
        "Paragraph spacing: ${"%.2f".format(draftParagraphSpacing)} em",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = draftParagraphSpacing,
        onValueChange = { v -> draftParagraphSpacing = v },
        onValueChangeFinished = {
            val committed = draftParagraphSpacing
            onUpdateSettings { it.copy(paragraphSpacingEm = committed, publisherStyles = false) }
        },
        valueRange = 0f..ReaderSettings.MAX_PARAGRAPH_SPACING,
    )
    Text(
        "Letter spacing: ${"%.2f".format(draftLetterSpacing)} em",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = draftLetterSpacing,
        onValueChange = { v -> draftLetterSpacing = v },
        onValueChangeFinished = {
            val committed = draftLetterSpacing
            onUpdateSettings { it.copy(letterSpacingEm = committed, publisherStyles = false) }
        },
        valueRange = ReaderSettings.MIN_LETTER_SPACING..ReaderSettings.MAX_LETTER_SPACING,
    )
    Text(
        "Horizontal margin: ${draftHMargin.roundToInt()} dp",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = draftHMargin,
        onValueChange = { v -> draftHMargin = v },
        onValueChangeFinished = {
            val committed = draftHMargin.roundToInt()
            onUpdateSettings { it.copy(horizontalMarginDp = committed) }
        },
        valueRange = ReaderSettings.MIN_MARGIN_DP.toFloat()..ReaderSettings.MAX_MARGIN_DP.toFloat(),
    )
    Text(
        "Vertical margin: ${draftVMargin.roundToInt()} dp",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = draftVMargin,
        onValueChange = { v -> draftVMargin = v },
        onValueChangeFinished = {
            val committed = draftVMargin.roundToInt()
            onUpdateSettings { it.copy(verticalMarginDp = committed) }
        },
        valueRange = ReaderSettings.MIN_MARGIN_DP.toFloat()..ReaderSettings.MAX_MARGIN_DP.toFloat(),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        for (align in TextAlignment.entries) {
            FilterChip(
                selected = settings.textAlignment == align,
                onClick = { onUpdateSettings { it.copy(textAlignment = align, publisherStyles = false) } },
                label = { Text(align.name.lowercase().replaceFirstChar(Char::uppercase)) },
            )
        }
    }
    LabeledSwitchRow(
        label = "Hyphenation",
        checked = settings.hyphenation,
        onCheckedChange = { enabled -> onUpdateSettings { it.copy(hyphenation = enabled, publisherStyles = false) } },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        val modes =
            listOf(
                ColumnMode.AUTO to "Auto cols",
                ColumnMode.ONE_COLUMN to "1 col",
                ColumnMode.TWO_COLUMNS to "2 cols",
            )
        for ((mode, label) in modes) {
            FilterChip(
                selected = settings.columnMode == mode,
                onClick = { onUpdateSettings { it.copy(columnMode = mode) } },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun NavigationTabContent(
    settings: ReaderSettings,
    keepScreenOnRemainingSeconds: Int,
    onExtendKeepScreenOn: () -> Unit,
    onCancelKeepScreenOn: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        FilterChip(
            selected = settings.readingMode == ReadingMode.PAGINATED_HORIZONTAL,
            onClick = { onUpdateSettings { it.copy(readingMode = ReadingMode.PAGINATED_HORIZONTAL) } },
            label = { Text("Horizontal pages") },
        )
        FilterChip(
            selected = settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL,
            onClick = { onUpdateSettings { it.copy(readingMode = ReadingMode.CONTINUOUS_VERTICAL) } },
            label = { Text("Continuous scroll") },
        )
    }
    Spacer(Modifier.height(4.dp))
    LabeledSwitchRow(
        label = "Animate page turns",
        checked = settings.animatePageTurns,
        onCheckedChange = { enabled -> onUpdateSettings { it.copy(animatePageTurns = enabled) } },
    )
    LabeledSwitchRow(
        label = "Volume key page turns",
        checked = settings.volumeKeyNavigation,
        onCheckedChange = { enabled -> onUpdateSettings { it.copy(volumeKeyNavigation = enabled) } },
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    LabeledSwitchRow(
        label = "Show bottom status bar",
        checked = settings.showFooterBar,
        onCheckedChange = { enabled -> onUpdateSettings { it.copy(showFooterBar = enabled) } },
    )
    if (settings.showFooterBar) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            FilterChip(
                selected = settings.showFooterChapter,
                onClick = { onUpdateSettings { it.copy(showFooterChapter = !it.showFooterChapter) } },
                label = { Text("Chapter") },
            )
            FilterChip(
                selected = settings.showFooterProgress,
                onClick = { onUpdateSettings { it.copy(showFooterProgress = !it.showFooterProgress) } },
                label = { Text("Progress %") },
            )
            FilterChip(
                selected = settings.showFooterPageNumber,
                onClick = { onUpdateSettings { it.copy(showFooterPageNumber = !it.showFooterPageNumber) } },
                label = { Text("Page / line") },
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(4.dp))
    Text(
        text =
            if (keepScreenOnRemainingSeconds > 0) {
                "Screen awake: ${formatCountdown(keepScreenOnRemainingSeconds)} remaining"
            } else {
                "Screen timeout: following system setting"
            },
        style = MaterialTheme.typography.labelMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onExtendKeepScreenOn) {
            Text("Keep screen on +10 min")
        }
        if (keepScreenOnRemainingSeconds > 0) {
            TextButton(onClick = onCancelKeepScreenOn) {
                Text("Cancel")
            }
        }
    }
}

@Composable
private fun LabeledSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

internal fun formatCountdown(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "%d:%02d".format(mins, secs)
}

private fun parseHexToColor(hex: String): Color {
    val clean = hex.trim().removePrefix("#")
    val rgb = clean.toLongOrNull(16) ?: 0L
    return Color(0xFF000000L or rgb)
}

private fun hexToHsv(hex: String): FloatArray {
    val color = parseHexToColor(hex)
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val h =
        when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
    val s = if (max == 0f) 0f else delta / max
    return floatArrayOf(h, s, max)
}

private fun hsvToColor(
    h: Float,
    s: Float,
    v: Float,
): Color {
    val c = v * s
    val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = v - c
    val (r1, g1, b1) =
        when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
    )
}

private fun hsvToHex(
    h: Float,
    s: Float,
    v: Float,
): String {
    val color = hsvToColor(h, s, v)
    val r = (color.red * 255f).roundToInt().coerceIn(0, 255)
    val g = (color.green * 255f).roundToInt().coerceIn(0, 255)
    val b = (color.blue * 255f).roundToInt().coerceIn(0, 255)
    return "#%02X%02X%02X".format(r, g, b)
}

private fun relativeLuminance(color: Color): Double {
    fun channel(c: Float): Double {
        val d = c.toDouble()
        return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
}

private fun contrastRatio(
    bg: Color,
    fg: Color,
): Double {
    val l1 = relativeLuminance(bg)
    val l2 = relativeLuminance(fg)
    val lighter = maxOf(l1, l2)
    val darker = minOf(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)
}

private val BACKGROUND_SWATCHES =
    listOf(
        "#FFFFFF",
        "#FBF7EE",
        "#F6EFE0",
        "#EDE3CC",
        "#EBF0EC",
        "#E9EEF4",
        "#30343F",
        "#242428",
        "#1C1A17",
        "#141416",
        "#0E1522",
        "#000000",
    )

private val TEXT_SWATCHES =
    listOf(
        "#111111",
        "#1F2328",
        "#3D3024",
        "#2C3440",
        "#4A4E57",
        "#686B73",
        "#F2F2F5",
        "#E2E4E8",
        "#D8D8D8",
        "#E6D9C3",
        "#C4CBD6",
        "#FFFFFF",
    )

private val HUE_GRADIENT_COLORS =
    listOf(
        Color(0xFFFF0000),
        Color(0xFFFFFF00),
        Color(0xFF00FF00),
        Color(0xFF00FFFF),
        Color(0xFF0000FF),
        Color(0xFFFF00FF),
        Color(0xFFFF0000),
    )

private const val SWIPE_DISMISS_THRESHOLD_DP = 72f
private const val SHEET_BODY_HEIGHT_DP = 320
private const val PERCENT_SCALE = 100f
private const val DEFAULT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHTNESS = 0.05f
private const val WEIGHT_STEP = 100
private const val SAMPLE_BASE_SP = 15f
private const val MAX_VISIBLE_FONTS = 60
private const val DEFAULT_SAMPLE_TEXT = "The quick brown fox jumps over the lazy dog. 0123456789"
