package com.linleon.reader.feature.reader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietAmbientThemeCard
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.theme.CustomTextureStore
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.core.ui.theme.localizedLabel
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.BookThemeOverride
import com.linleon.reader.model.CustomBackgroundTexture
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    bookId: String? = null,
    hasBookThemeOverride: Boolean = false,
    onOpenThemeStudio: (bookId: String?) -> Unit = {},
) {
    val activeBookId = bookId?.takeIf { it.isNotBlank() }
    var applyToBook by remember(activeBookId) { mutableStateOf(activeBookId != null && hasBookThemeOverride) }
    LaunchedEffect(hasBookThemeOverride) {
        if (hasBookThemeOverride && activeBookId != null) {
            applyToBook = true
        }
    }
    val updateThemeSettings: ((ReaderSettings) -> ReaderSettings) -> Unit = { transform ->
        onUpdateSettings { current ->
            if (activeBookId != null && applyToBook) {
                val updated = transform(current.effectiveThemeForBook(activeBookId))
                current
                    .copy(
                        customBackgroundTextures = updated.customBackgroundTextures,
                        savedThemePresets = updated.savedThemePresets,
                    ).withBookThemeOverride(activeBookId, BookThemeOverride.fromSettings(updated))
            } else {
                transform(current)
            }
        }
    }
    val appDark = LocalReaderIsDark.current
    val active = remember(settings, appDark) { ReaderThemeResolver.resolve(settings, appDark) }
    val activeMode = remember(settings) { ReaderThemeResolver.effectiveThemeMode(settings) }
    val darkPair = remember(settings) { ReaderThemeResolver.resolvedDarkPair(settings) }
    val underlyingBgHex = if (active.isDark) darkPair.first else active.backgroundHex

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

        if (activeBookId != null) {
            BookThemeScopeSection(
                applyToBook = applyToBook,
                hasBookThemeOverride = hasBookThemeOverride,
                chrome = chrome,
                onSelectScope = { applyToBook = it },
                onResetToDefault = {
                    onUpdateSettings { it.withoutBookThemeOverride(activeBookId) }
                    applyToBook = false
                },
            )
        }

        // Horizontal scrollable visual theme cards (all 7 curated presets + matching custom themes)
        val matchingSavedPresets =
            remember(settings.savedThemePresets, active.isDark) {
                settings.savedThemePresets.filter { saved ->
                    saved.hasPairedDarkVariant || ReaderThemeResolver.isHexDark(saved.backgroundHex) == active.isDark
                }
            }
        val themeListState = rememberLazyListState()
        val showThemeLeftFade by remember { derivedStateOf { themeListState.canScrollBackward } }
        val showThemeRightFade by remember { derivedStateOf { themeListState.canScrollForward } }
        val themeLeftFadeAlpha by animateFloatAsState(
            targetValue = if (showThemeLeftFade) 1f else 0f,
            animationSpec = tween(durationMillis = TEXTURE_EDGE_FADE_ANIM_MS),
            label = "reader theme left edge fade",
        )
        val themeRightFadeAlpha by animateFloatAsState(
            targetValue = if (showThemeRightFade) 1f else 0f,
            animationSpec = tween(durationMillis = TEXTURE_EDGE_FADE_ANIM_MS),
            label = "reader theme right edge fade",
        )
        LazyRow(
            state = themeListState,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                        if (fadePx > 0f && themeLeftFadeAlpha > TEXTURE_EDGE_FADE_EPSILON) {
                            drawRect(
                                brush =
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Black.copy(alpha = 1f - themeLeftFadeAlpha), Color.Black),
                                        startX = 0f,
                                        endX = fadePx,
                                    ),
                                topLeft = Offset.Zero,
                                size = Size(fadePx, size.height),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        if (fadePx > 0f && themeRightFadeAlpha > TEXTURE_EDGE_FADE_EPSILON) {
                            val startX = size.width - fadePx
                            drawRect(
                                brush =
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Black, Color.Black.copy(alpha = 1f - themeRightFadeAlpha)),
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
            items(QuietReaderPalettes.readingPresets, key = { it.id }) { preset ->
                val bgHex = preset.backgroundHexFor(active.isDark)
                val textHex = preset.textHexFor(active.isDark)
                val accentHex = preset.accentHexFor(active.isDark)
                val selected =
                    settings.activeCustomPresetId == null &&
                        underlyingBgHex.equals(bgHex, ignoreCase = true) &&
                        active.textHex.equals(textHex, ignoreCase = true)
                QuietAmbientThemeCard(
                    preset = preset,
                    bgHex = bgHex,
                    accentHex = accentHex,
                    inkHex = textHex,
                    selected = selected,
                    chrome = chrome,
                    onClick = {
                        updateThemeSettings { current ->
                            val mode = ReaderThemeResolver.effectiveThemeMode(current)
                            val recommendedTexture = preset.recommendedTexture
                            val applyRecommendedTexture =
                                recommendedTexture != null && current.backgroundTexture == BackgroundTexture.NONE
                            current.copy(
                                readerThemeMode = mode,
                                followSystemTheme = mode == AppThemeMode.SYSTEM,
                                themePreset = ReaderThemePreset.CUSTOM,
                                customBackgroundHex = bgHex,
                                customTextHex = textHex,
                                lightBackgroundHex = preset.lightBackgroundHex,
                                lightTextHex = preset.lightTextHex,
                                darkBackgroundHex = preset.darkBackgroundHex,
                                darkTextHex = preset.darkTextHex,
                                accentColorHex = accentHex,
                                backgroundTexture =
                                    if (applyRecommendedTexture) recommendedTexture else current.backgroundTexture,
                                backgroundTextureIntensity =
                                    if (applyRecommendedTexture) WARM_NIGHT_TEXTURE_INTENSITY else current.backgroundTextureIntensity,
                                activeCustomPresetId = null,
                            )
                        }
                    },
                    modifier = Modifier.width(THEME_CARD_WIDTH_DP.dp),
                )
            }
            items(matchingSavedPresets, key = { "saved_${it.id}" }) { saved ->
                val savedBgHex = saved.backgroundHexFor(active.isDark)
                val savedTextHex = saved.textHexFor(active.isDark)
                val derivedAccentHex =
                    QuietReaderPalettes.mixHexColors(savedTextHex, savedBgHex, CUSTOM_ACCENT_MIX_FRACTION)
                QuietAmbientThemeCard(
                    title = saved.name,
                    subtitle = "$savedBgHex · $savedTextHex",
                    illustrationId = saved.illustrationId ?: "custom:${saved.id}",
                    bgHex = savedBgHex,
                    accentHex = derivedAccentHex,
                    inkHex = savedTextHex,
                    selected = settings.activeCustomPresetId == saved.id,
                    chrome = chrome,
                    onClick = {
                        updateThemeSettings { current ->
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
                            current.copy(
                                readerThemeMode = mode,
                                followSystemTheme = mode == AppThemeMode.SYSTEM,
                                themePreset = ReaderThemePreset.CUSTOM,
                                customBackgroundHex = savedBgHex,
                                customTextHex = savedTextHex,
                                lightBackgroundHex = nextLightBg,
                                lightTextHex = nextLightFg,
                                darkBackgroundHex = nextDarkBg,
                                darkTextHex = nextDarkFg,
                                activeCustomPresetId = saved.id,
                            )
                        }
                    },
                    modifier = Modifier.width(THEME_CARD_WIDTH_DP.dp),
                )
            }
        }

        // OLED Pure Black toggle (left) + Customize theme action (right) on a single row
        val actionRowShape = RoundedCornerShape(12.dp)
        val oledBg by animateColorAsState(
            targetValue = if (settings.oledPureBlack) chrome.accentSoft else chrome.card,
            label = "oled black pill bg",
        )
        val oledBorder by animateColorAsState(
            targetValue = if (settings.oledPureBlack) chrome.accent else chrome.border,
            label = "oled black pill border",
        )
        val oledTextColor by animateColorAsState(
            targetValue = if (settings.oledPureBlack) chrome.accent else chrome.ink,
            label = "oled black pill text",
        )
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .clip(actionRowShape)
                        .background(oledBg, actionRowShape)
                        .border(if (settings.oledPureBlack) 1.5.dp else 1.dp, oledBorder, actionRowShape)
                        .toggleable(
                            value = settings.oledPureBlack,
                            role = Role.Switch,
                            onValueChange = { enabled ->
                                updateThemeSettings { current -> current.copy(oledPureBlack = enabled) }
                            },
                        ).padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(UiR.string.theme_tab_oled_black),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (settings.oledPureBlack) FontWeight.SemiBold else FontWeight.Medium,
                    color = oledTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(actionRowShape)
                        .background(chrome.card, actionRowShape)
                        .border(1.dp, chrome.border, actionRowShape)
                        .clickable {
                            onOpenThemeStudio(if (activeBookId != null && applyToBook) activeBookId else null)
                        }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Lucide.SlidersHorizontal,
                    contentDescription = null,
                    tint = chrome.accent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(UiR.string.theme_tab_customize_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Lucide.ChevronRight,
                    contentDescription = null,
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        QuietHairlineDivider(
            chrome = chrome,
            modifier = Modifier.padding(vertical = 2.dp),
        )

        // Paper Texture section (borderless on sheet canvas, separated by hairline divider)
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
                        updateThemeSettings { current ->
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
        var textureScale by remember(settings.sanitizedTextureScale) { mutableFloatStateOf(settings.sanitizedTextureScale) }
        val builtInTextures = remember { BackgroundTexture.entries.filter { it != BackgroundTexture.CUSTOM } }
        val activeCustomTex = settings.activeCustomTexture
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
            val textureListState = rememberLazyListState()
            val showLeftFade by remember { derivedStateOf { textureListState.canScrollBackward } }
            val showRightFade by remember { derivedStateOf { textureListState.canScrollForward } }
            val leftFadeAlpha by animateFloatAsState(
                targetValue = if (showLeftFade) 1f else 0f,
                animationSpec = tween(durationMillis = TEXTURE_EDGE_FADE_ANIM_MS),
                label = "reader texture left edge fade",
            )
            val rightFadeAlpha by animateFloatAsState(
                targetValue = if (showRightFade) 1f else 0f,
                animationSpec = tween(durationMillis = TEXTURE_EDGE_FADE_ANIM_MS),
                label = "reader texture right edge fade",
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
                        modifier =
                            Modifier
                                .width(72.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { updateThemeSettings { it.copy(backgroundTexture = texture) } },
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
                                            baseColor = active.backgroundColor,
                                            texture = texture,
                                            intensity = intensity.coerceAtLeast(0.55f),
                                            isDark = active.isDark,
                                            textureScale = textureScale,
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
                            updateThemeSettings {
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
                                val cleanedOverrides =
                                    cur.bookThemeOverrides.mapValues { (_, ov) ->
                                        if (ov.activeCustomTextureId == customTex.id) {
                                            ov.copy(
                                                activeCustomTextureId = remaining.firstOrNull()?.id,
                                                backgroundTexture =
                                                    if (remaining.isEmpty()) {
                                                        BackgroundTexture.NONE
                                                    } else {
                                                        ov.backgroundTexture
                                                    },
                                            )
                                        } else {
                                            ov
                                        }
                                    }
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
                                    bookThemeOverrides = cleanedOverrides,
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
                    onValueChange = {
                        intensity = it
                        updateThemeSettings { cur -> cur.copy(backgroundTextureIntensity = it) }
                    },
                    onValueChangeFinished = {
                        val value = intensity
                        updateThemeSettings { it.copy(backgroundTextureIntensity = value) }
                    },
                    chrome = chrome,
                    valueRange = ReaderSettings.MIN_TEXTURE_INTENSITY..ReaderSettings.MAX_TEXTURE_INTENSITY,
                )
                if (settings.backgroundTexture != BackgroundTexture.CUSTOM) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(UiR.string.theme_studio_texture_scale),
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.inkMuted,
                        )
                        Text(
                            text = "${(textureScale * PERCENT_SCALE).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.inkMuted,
                        )
                    }
                    QuietThinSlider(
                        value = textureScale,
                        onValueChange = {
                            textureScale = it
                            updateThemeSettings { cur -> cur.copy(paperTextureOptions = cur.paperTextureOptions.copy(scale = it)) }
                        },
                        onValueChangeFinished = {
                            val value = textureScale
                            updateThemeSettings { cur -> cur.copy(paperTextureOptions = cur.paperTextureOptions.copy(scale = value)) }
                        },
                        chrome = chrome,
                        valueRange = ReaderSettings.MIN_TEXTURE_SCALE..ReaderSettings.MAX_TEXTURE_SCALE,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(UiR.string.theme_studio_texture_scale_fine),
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.inkMuted,
                        )
                        Text(
                            text = stringResource(UiR.string.theme_studio_texture_scale_coarse),
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.inkMuted,
                        )
                    }
                }
                QuietSwitchRow(
                    title = stringResource(UiR.string.theme_studio_scroll_texture_with_text),
                    subtitle = stringResource(UiR.string.theme_studio_scroll_texture_with_text_sub),
                    checked = settings.scrollBackgroundTextureWithText,
                    onCheckedChange = { enabled ->
                        updateThemeSettings { cur -> cur.copy(paperTextureOptions = cur.paperTextureOptions.copy(scrollWithText = enabled)) }
                    },
                    chrome = chrome,
                    fullBleedInCard = false,
                )
            }
        }
    }
}

@Composable
private fun BookThemeScopeSection(
    applyToBook: Boolean,
    hasBookThemeOverride: Boolean,
    chrome: QuietChromeTokens,
    onSelectScope: (Boolean) -> Unit,
    onResetToDefault: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        QuietSegmentedControl(
            items =
                listOf(
                    stringResource(UiR.string.theme_tab_scope_default),
                    stringResource(UiR.string.theme_tab_scope_this_book),
                ),
            selectedIndex = if (applyToBook) 1 else 0,
            onSelect = { index -> onSelectScope(index == 1) },
            chrome = chrome,
        )
        if (hasBookThemeOverride) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.theme_tab_custom_for_book_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(UiR.string.theme_tab_reset_to_default),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.accent,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onResetToDefault)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        } else if (applyToBook) {
            Text(
                text = stringResource(UiR.string.theme_tab_using_default_hint),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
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
                QuietChoicePill(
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
                title = stringResource(UiR.string.settings_night_warmth),
                subtitle = stringResource(UiR.string.settings_night_warmth_sub),
                checked = settings.nightWarmthEnabled,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(nightWarmthEnabled = enabled) }
                },
                chrome = chrome,
            )
            if (settings.nightWarmthEnabled) {
                var warmthLevel by remember(settings.sanitizedNightWarmthLevel) {
                    mutableFloatStateOf(settings.sanitizedNightWarmthLevel)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(UiR.string.settings_night_warmth_strength),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                    Text(
                        text = "${(warmthLevel * PERCENT_SCALE).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                }
                QuietThinSlider(
                    value = warmthLevel,
                    onValueChange = {
                        warmthLevel = it
                        onUpdateSettings { current ->
                            current.copy(
                                nightWarmthLevel =
                                    it.coerceIn(
                                        ReaderSettings.MIN_NIGHT_WARMTH_LEVEL,
                                        ReaderSettings.MAX_NIGHT_WARMTH_LEVEL,
                                    ),
                            )
                        }
                    },
                    chrome = chrome,
                    valueRange = ReaderSettings.MIN_NIGHT_WARMTH_LEVEL..ReaderSettings.MAX_NIGHT_WARMTH_LEVEL,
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
private const val TEXTURE_RIGHT_BLEED_DP = 16
private const val TEXTURE_EDGE_FADE_DP = 28
private const val TEXTURE_EDGE_FADE_MAX_RATIO = 0.25f
private const val TEXTURE_EDGE_FADE_EPSILON = 0.001f
private const val TEXTURE_EDGE_FADE_ANIM_MS = 180
private const val THEME_CARD_WIDTH_DP = 144
private const val CUSTOM_ACCENT_MIX_FRACTION = 0.42f
