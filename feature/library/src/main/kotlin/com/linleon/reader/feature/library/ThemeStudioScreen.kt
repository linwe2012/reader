package com.linleon.reader.feature.library

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietPaletteSlider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.CustomTextureStore
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.QuietThemePreset
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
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
    var studioTab by remember { mutableIntStateOf(0) }
    var activeAppIcon by remember(context) { mutableStateOf(currentAppIconVariant(context)) }

    Scaffold(
        modifier = modifier,
        containerColor = chrome.surface,
        topBar = {
            ReaderTopBar(
                title = "Theme customization",
                containerColor = chrome.surface,
                titleContentColor = chrome.ink,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Lucide.ChevronLeft, contentDescription = "Back", tint = chrome.ink)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuietSegmentedControl(
                items = listOf("Presets", "Custom"),
                selectedIndex = studioTab,
                onSelect = { studioTab = it },
                chrome = chrome,
            )
            if (studioTab == 0) {
                PresetsStudioTab(
                    settings = settings,
                    resolvedBgHex = resolved.backgroundHex,
                    resolvedInkHex = resolved.textHex,
                    isPaperDark = resolved.isDark,
                    accentColorHex = accentColorHex,
                    chrome = chrome,
                    onUpdateAccentColor = onUpdateAccentColor,
                    onUpdateSettings = onUpdateSettings,
                )
            } else {
                CustomPaletteStudioTab(
                    settings = settings,
                    resolvedBgHex = resolved.backgroundHex,
                    resolvedInkHex = resolved.textHex,
                    accentColorHex = accentColorHex,
                    chrome = chrome,
                    onUpdateAccentColor = onUpdateAccentColor,
                    onUpdateSettings = onUpdateSettings,
                )
            }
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

private enum class AppIconVariant(
    val aliasSuffix: String,
    val label: String,
    val bgColor: Color,
    val fgColor: Color,
) {
    AUTO(".LauncherClassic", "Auto", Color(0xFFF3EFE8), Color(0xFF2B2723)),
    LIGHT(".LauncherLight", "Light", Color(0xFFF3EFE8), Color(0xFF2B2723)),
    DARK(".LauncherDark", "Dark", Color(0xFF1F272B), Color(0xFFECE9E2)),
    OAT_STUDY(".LauncherOatStudy", "Oat Study", Color(0xFFDCCFBE), Color(0xFF4E463E)),
    WARM_NIGHT(".LauncherWarmNight", "Warm Night", Color(0xFF231F1A), Color(0xFFC4B8A2)),
    SLATE(".LauncherSlate", "Slate", Color(0xFF4A5C6B), Color(0xFFF4F1EC)),
}

private fun currentAppIconVariant(context: Context): AppIconVariant {
    val pm = context.packageManager
    val pkg = context.packageName
    return AppIconVariant.entries.firstOrNull { variant ->
        val state = pm.getComponentEnabledSetting(ComponentName(pkg, "$pkg${variant.aliasSuffix}"))
        state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    } ?: AppIconVariant.AUTO
}

private fun applyAppIconVariant(
    context: Context,
    selected: AppIconVariant,
) {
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
    QuietGroupCard(chrome = chrome) {
        Text(
            text = "App icon",
            style = MaterialTheme.typography.titleSmall,
            color = chrome.ink,
        )
        Text(
            text = "Choose how Reader looks on your home screen.",
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppIconVariant.entries.chunked(3).forEach { rowItems ->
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
                                            contentDescription = variant.label,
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
                                text = variant.label,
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
}

@Composable
private fun PresetsStudioTab(
    settings: ReaderSettings,
    resolvedBgHex: String,
    resolvedInkHex: String,
    isPaperDark: Boolean,
    accentColorHex: String?,
    chrome: QuietChromeTokens,
    onUpdateAccentColor: (String?) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val featuredPresets = remember { QuietReaderPalettes.readingPresets.take(6) }
    val activeAccentHex = accentColorHex?.takeIf { ReaderSettings.isValidHexColor(it) } ?: "#8C98A0"
    val inkStops = if (isPaperDark) QuietReaderPalettes.inkDarkStops else QuietReaderPalettes.inkLightStops

    var basePos by remember(resolvedBgHex) {
        mutableFloatStateOf(QuietReaderPalettes.estimateSliderPosition(QuietReaderPalettes.paperBaseStops, resolvedBgHex))
    }
    var inkPos by remember(resolvedInkHex, isPaperDark) {
        mutableFloatStateOf(QuietReaderPalettes.estimateSliderPosition(inkStops, resolvedInkHex))
    }
    var accentPos by remember(activeAccentHex) {
        mutableFloatStateOf(QuietReaderPalettes.estimateSliderPosition(QuietReaderPalettes.accentStops, activeAccentHex))
    }

    StudioSectionLabel("Ambient reading themes", chrome)
    featuredPresets.chunked(2).forEach { rowPresets ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            rowPresets.forEach { preset ->
                val isSelected =
                    !settings.followSystemTheme &&
                        settings.themePreset == ReaderThemePreset.CUSTOM &&
                        settings.customBackgroundHex.equals(preset.backgroundHex, ignoreCase = true) &&
                        settings.customTextHex.equals(preset.textHex, ignoreCase = true)
                AmbientThemeCard(
                    preset = preset,
                    selected = isSelected,
                    chrome = chrome,
                    onClick = {
                        onUpdateSettings {
                            val recommendedTexture = preset.recommendedTexture
                            val applyRecommendedTexture =
                                recommendedTexture != null && it.backgroundTexture == BackgroundTexture.NONE
                            it.copy(
                                themePreset = ReaderThemePreset.CUSTOM,
                                followSystemTheme = false,
                                customBackgroundHex = preset.backgroundHex,
                                customTextHex = preset.textHex,
                                accentColorHex = preset.accentHex,
                                backgroundTexture =
                                    if (applyRecommendedTexture) recommendedTexture else it.backgroundTexture,
                                backgroundTextureIntensity =
                                    if (applyRecommendedTexture) WARM_NIGHT_TEXTURE_INTENSITY else it.backgroundTextureIntensity,
                                activeCustomPresetId = null,
                            )
                        }
                        onUpdateAccentColor(preset.accentHex)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    QuietGroupCard(chrome = chrome) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Custom palette", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
            Text(
                text = "$resolvedBgHex · $resolvedInkHex",
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
            )
        }

        SliderHeaderRow("Paper base", resolvedBgHex, chrome)
        QuietPaletteSlider(
            position = basePos,
            stops = QuietReaderPalettes.paperBaseStops,
            selectedColor = QuietReaderPalettes.parseHexColor(resolvedBgHex),
            borderColor = chrome.border,
            onPositionChange = { pos ->
                basePos = pos
                val nextBg = QuietReaderPalettes.sampleHexGradient(QuietReaderPalettes.paperBaseStops, pos)
                val nextDark = QuietReaderPalettes.relativeLuminance(QuietReaderPalettes.parseHexColor(nextBg)) < 0.24
                val nextInk =
                    if (nextDark != isPaperDark) {
                        if (nextDark) "#E6E0D6" else "#4E463E"
                    } else {
                        resolvedInkHex
                    }
                onUpdateSettings {
                    it.copy(
                        themePreset = ReaderThemePreset.CUSTOM,
                        followSystemTheme = false,
                        customBackgroundHex = nextBg,
                        customTextHex = nextInk,
                        activeCustomPresetId = null,
                    )
                }
            },
        )
        SliderCaptionRow("Warm white", "Oat linen", "Warm night", chrome)

        QuietHairlineDivider(chrome)

        SliderHeaderRow("Ink density", resolvedInkHex, chrome)
        QuietPaletteSlider(
            position = inkPos,
            stops = inkStops,
            selectedColor = QuietReaderPalettes.parseHexColor(resolvedInkHex),
            borderColor = chrome.border,
            onPositionChange = { pos ->
                inkPos = pos
                val nextInk = QuietReaderPalettes.sampleHexGradient(inkStops, pos)
                onUpdateSettings {
                    it.copy(
                        themePreset = ReaderThemePreset.CUSTOM,
                        followSystemTheme = false,
                        customBackgroundHex = resolvedBgHex,
                        customTextHex = nextInk,
                        activeCustomPresetId = null,
                    )
                }
            },
        )
        SliderCaptionRow(
            if (isPaperDark) "Warm paper" else "Deep umber",
            "",
            if (isPaperDark) "Muted ash" else "Soft slate",
            chrome,
        )

        QuietHairlineDivider(chrome)

        SliderHeaderRow("Accent color", activeAccentHex, chrome)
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
        SliderCaptionRow("Mist blue", "Sage gray", "Clay brown", chrome)
    }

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
            Text("Paper texture", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
            Text(
                text =
                    if (settings.backgroundTexture == BackgroundTexture.CUSTOM && activeCustomTex != null) {
                        activeCustomTex.name
                    } else {
                        settings.backgroundTexture.label
                    },
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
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
                            text = texture.label,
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
        if (settings.backgroundTexture != BackgroundTexture.NONE) {
            SliderHeaderRow("Texture strength", "${(intensity * 100f).roundToInt()}%", chrome)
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
        }
    }
}

@Composable
private fun CustomPaletteStudioTab(
    settings: ReaderSettings,
    resolvedBgHex: String,
    resolvedInkHex: String,
    accentColorHex: String?,
    chrome: QuietChromeTokens,
    onUpdateAccentColor: (String?) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    var paperInput by remember(resolvedBgHex) { mutableStateOf(resolvedBgHex) }
    var inkInput by remember(resolvedInkHex) { mutableStateOf(resolvedInkHex) }
    var accentInput by remember(accentColorHex) { mutableStateOf(accentColorHex.orEmpty()) }
    var presetName by remember { mutableStateOf("My paper") }

    val ratio = QuietReaderPalettes.contrastRatio(resolvedBgHex, resolvedInkHex)
    val badgeLabel =
        when {
            ratio >= 7.0 -> "AAA Comfort"
            ratio >= 4.5 -> "AA Readable"
            else -> "Low Contrast"
        }

    QuietGroupCard(chrome = chrome) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Contrast check", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
                Text(
                    text = "${"%.1f".format(ratio)}:1 · $badgeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
            StudioPill(
                label = "Soft fix",
                selected = ratio < 4.5,
                chrome = chrome,
                onClick = {
                    val optimized = QuietReaderPalettes.autoOptimizeInkHex(resolvedBgHex, resolvedInkHex)
                    inkInput = optimized
                    onUpdateSettings {
                        it.copy(
                            themePreset = ReaderThemePreset.CUSTOM,
                            followSystemTheme = false,
                            customBackgroundHex = resolvedBgHex,
                            customTextHex = optimized,
                            activeCustomPresetId = null,
                        )
                    }
                },
            )
        }
    }

    QuietGroupCard(chrome = chrome) {
        Text("Direct hex channels", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = paperInput,
                onValueChange = { raw ->
                    paperInput = raw
                    if (ReaderSettings.isValidHexColor(raw)) {
                        onUpdateSettings {
                            it.copy(
                                themePreset = ReaderThemePreset.CUSTOM,
                                followSystemTheme = false,
                                customBackgroundHex = raw.trim().uppercase(),
                                customTextHex = resolvedInkHex,
                                activeCustomPresetId = null,
                            )
                        }
                    }
                },
                label = { Text("Paper") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = inkInput,
                onValueChange = { raw ->
                    inkInput = raw
                    if (ReaderSettings.isValidHexColor(raw)) {
                        onUpdateSettings {
                            it.copy(
                                themePreset = ReaderThemePreset.CUSTOM,
                                followSystemTheme = false,
                                customBackgroundHex = resolvedBgHex,
                                customTextHex = raw.trim().uppercase(),
                                activeCustomPresetId = null,
                            )
                        }
                    }
                },
                label = { Text("Ink") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = accentInput,
                onValueChange = { raw ->
                    accentInput = raw
                    if (ReaderSettings.isValidHexColor(raw)) {
                        onUpdateAccentColor(raw.trim().uppercase())
                    }
                },
                label = { Text("Accent color") },
                placeholder = { Text("#8C98A0") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            if (!accentColorHex.isNullOrBlank()) {
                TextButton(
                    onClick = {
                        accentInput = ""
                        onUpdateAccentColor(null)
                    },
                ) {
                    Text("Reset", color = chrome.inkMuted)
                }
            }
        }
        OutlinedTextField(
            value = presetName,
            onValueChange = { presetName = it },
            label = { Text("Save as preset") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    val isDark = QuietReaderPalettes.relativeLuminance(QuietReaderPalettes.parseHexColor(resolvedBgHex)) < 0.24
                    val nextBg = if (isDark) "#DCCFBE" else "#231F1A"
                    val nextInk = if (isDark) "#4E463E" else "#C4B8A2"
                    paperInput = nextBg
                    inkInput = nextInk
                    onUpdateSettings {
                        it.copy(
                            themePreset = ReaderThemePreset.CUSTOM,
                            followSystemTheme = false,
                            customBackgroundHex = nextBg,
                            customTextHex = nextInk,
                            activeCustomPresetId = null,
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, chrome.border),
                modifier = Modifier.weight(1f),
            ) {
                Text("Flip day / night", color = chrome.ink)
            }
            Button(
                onClick = {
                    val item =
                        CustomThemePreset(
                            UUID.randomUUID().toString(),
                            presetName.trim().ifBlank { "My paper" },
                            resolvedBgHex,
                            resolvedInkHex,
                        )
                    onUpdateSettings {
                        it.copy(
                            themePreset = ReaderThemePreset.CUSTOM,
                            followSystemTheme = false,
                            customBackgroundHex = item.backgroundHex,
                            customTextHex = item.textHex,
                            savedThemePresets = it.savedThemePresets + item,
                            activeCustomPresetId = item.id,
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("Save theme")
            }
        }
    }
}

@Composable
private fun AmbientThemeCard(
    preset: QuietThemePreset,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val bgColor = QuietReaderPalettes.parseHexColor(preset.backgroundHex)
    val accentColor = QuietReaderPalettes.parseHexColor(preset.accentHex)
    val inkColor = QuietReaderPalettes.parseHexColor(preset.textHex)

    Surface(
        modifier = modifier.clip(shape).clickable(onClick = onClick),
        shape = shape,
        color = chrome.card,
        border =
            BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) chrome.accent else chrome.borderSubtle,
            ),
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(bgColor),
            ) {
                AmbientIllustrationCanvas(
                    presetId = preset.id,
                    bgColor = bgColor,
                    accentColor = accentColor,
                    inkColor = inkColor,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.24f))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(bgColor, accentColor, inkColor).forEach { dot ->
                        Box(
                            modifier =
                                Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(dot)
                                    .border(0.75.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                Text(
                    text = preset.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = preset.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AmbientIllustrationCanvas(
    presetId: String,
    bgColor: Color,
    accentColor: Color,
    inkColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (presetId) {
            "oat-ebony" -> {
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.12f),
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.82f),
                    cornerRadius = CornerRadius(10f, 10f),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.32f),
                    radius = h * 0.22f,
                    center = Offset(w * 0.74f, h * 0.30f),
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.65f),
                    topLeft = Offset(w * 0.19f, h * 0.34f),
                    size = Size(w * 0.09f, h * 0.66f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.45f),
                    topLeft = Offset(w * 0.31f, h * 0.26f),
                    size = Size(w * 0.10f, h * 0.74f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
                drawRoundRect(
                    color = inkColor.copy(alpha = 0.28f),
                    topLeft = Offset(w * 0.44f, h * 0.40f),
                    size = Size(w * 0.08f, h * 0.60f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
            }
            "warm-night" -> {
                drawCircle(
                    color = accentColor.copy(alpha = 0.18f),
                    radius = h * 0.56f,
                    center = Offset(w * 0.28f, h * 0.36f),
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.30f),
                    radius = h * 0.32f,
                    center = Offset(w * 0.28f, h * 0.36f),
                )
                drawCircle(
                    color = inkColor.copy(alpha = 0.72f),
                    radius = h * 0.13f,
                    center = Offset(w * 0.28f, h * 0.36f),
                )
                val deskHill =
                    Path().apply {
                        moveTo(0f, h * 0.78f)
                        quadraticTo(w * 0.44f, h * 0.60f, w, h * 0.80f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(deskHill, color = Color(0xFF171310).copy(alpha = 0.55f))
            }
            "ink-night" -> {
                drawCircle(
                    color = inkColor.copy(alpha = 0.85f),
                    radius = h * 0.17f,
                    center = Offset(w * 0.72f, h * 0.32f),
                )
                drawCircle(
                    color = bgColor,
                    radius = h * 0.15f,
                    center = Offset(w * 0.76f, h * 0.29f),
                )
                val hill =
                    Path().apply {
                        moveTo(0f, h * 0.76f)
                        quadraticTo(w * 0.38f, h * 0.56f, w, h * 0.82f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(hill, color = Color.Black.copy(alpha = 0.28f))
            }
            else -> {
                val backHill =
                    Path().apply {
                        moveTo(0f, h * 0.72f)
                        quadraticTo(w * 0.32f, h * 0.44f, w * 0.68f, h * 0.70f)
                        quadraticTo(w * 0.86f, h * 0.82f, w, h * 0.66f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(backHill, color = accentColor.copy(alpha = 0.42f))
                val frontHill =
                    Path().apply {
                        moveTo(0f, h * 0.86f)
                        quadraticTo(w * 0.45f, h * 0.62f, w, h * 0.84f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(frontHill, color = inkColor.copy(alpha = 0.32f))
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
        when (texture) {
            BackgroundTexture.NONE, BackgroundTexture.CUSTOM -> Unit
            BackgroundTexture.PAPER_GRAIN, BackgroundTexture.NEWSPRINT -> {
                val density = if (texture == BackgroundTexture.NEWSPRINT) 54 else 42
                var seed = if (texture == BackgroundTexture.NEWSPRINT) 73 else 31
                repeat(density) {
                    seed = (seed * 1103515245 + 12345) and 0x7fffffff
                    val x = (seed % 1000) / 1000f * size.width
                    seed = (seed * 1103515245 + 12345) and 0x7fffffff
                    val y = (seed % 1000) / 1000f * size.height
                    val alpha = if (it % 3 == 0) 0.22f else 0.13f
                    val radius = if (it % 5 == 0) 1.4f else 0.85f
                    drawCircle(markColor.copy(alpha = alpha), radius = radius, center = Offset(x, y))
                }
            }
            BackgroundTexture.DOT_GRID -> {
                val step = 7.dp.toPx()
                var x = step * 0.5f
                while (x < size.width) {
                    var y = step * 0.5f
                    while (y < size.height) {
                        drawCircle(markColor.copy(alpha = 0.22f), radius = 1f, center = Offset(x, y))
                        y += step
                    }
                    x += step
                }
            }
            BackgroundTexture.LINEN, BackgroundTexture.RULED -> {
                val step = 6.dp.toPx()
                var y = step
                while (y < size.height) {
                    drawLine(markColor.copy(alpha = 0.18f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
                if (texture == BackgroundTexture.LINEN) {
                    var x = step
                    while (x < size.width) {
                        drawLine(markColor.copy(alpha = 0.12f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        x += step
                    }
                }
            }
            else -> {
                drawRect(color = markColor.copy(alpha = 0.12f))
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
                .background(if (selected) chrome.card else Color.Transparent)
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
