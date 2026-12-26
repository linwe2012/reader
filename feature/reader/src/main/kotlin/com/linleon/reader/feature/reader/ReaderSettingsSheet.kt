package com.linleon.reader.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSegmentedRow
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderTheme
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.style.AvailableFontFamily
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.FooterTimeFormat
import com.linleon.reader.model.PageTurnStyle
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Embeddable Style (`Aa`) panel for the unified 3-tab bottom drawer in [ReaderScreen].
 * Contains 4 underline sub-tabs: Theme, Font, Layout, and Nav.
 */
@Composable
fun ReaderStyleDrawerContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isFixedLayout: Boolean,
    sampleText: String,
    keepScreenOnRemainingSeconds: Int,
    onExtendKeepScreenOn: () -> Unit,
    onCancelKeepScreenOn: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit,
    onOpenThemeStudio: () -> Unit = {},
    onOpenGestureStudio: () -> Unit = {},
    onOpenCustomizeControls: () -> Unit = {},
    onLayoutDragChange: (ActiveLayoutDrag?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs =
        listOf(
            stringResource(UiR.string.reader_tab_theme),
            stringResource(UiR.string.reader_tab_font),
            stringResource(UiR.string.reader_tab_layout),
            stringResource(UiR.string.reader_tab_nav),
        )

    Column(modifier = modifier.fillMaxWidth()) {
        QuietUnderlineTabs(
            labels = tabs,
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            chrome = chrome,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        AnimatedContent(
            targetState = selectedTab,
            modifier = Modifier.fillMaxWidth().weight(1f),
            transitionSpec = {
                val direction = if (targetState >= initialState) 1 else -1
                val slideSpec = tween<IntOffset>(durationMillis = 240, easing = FastOutSlowInEasing)
                (
                    slideInHorizontally(animationSpec = slideSpec) { fullWidth ->
                        direction * (fullWidth * 0.45f).roundToInt()
                    } + fadeIn(animationSpec = tween(durationMillis = 200))
                ) togetherWith
                    (
                        slideOutHorizontally(animationSpec = slideSpec) { fullWidth ->
                            -direction * (fullWidth * 0.35f).roundToInt()
                        } + fadeOut(animationSpec = tween(durationMillis = 150))
                    ) using SizeTransform(clip = true)
            },
            label = "reader style sub-tab",
        ) { tab ->
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (tab) {
                    0 -> ReaderThemeTabContent(settings, chrome, onUpdateSettings, onOpenThemeStudio)
                    1 -> FontTabContent(settings, chrome, isFixedLayout, sampleText, onUpdateSettings, onPickCustomFont)
                    2 -> LayoutTabContent(settings, chrome, isFixedLayout, onUpdateSettings, onLayoutDragChange)
                    else ->
                        NavigationTabContent(
                            settings = settings,
                            chrome = chrome,
                            keepScreenOnRemainingSeconds = keepScreenOnRemainingSeconds,
                            onExtendKeepScreenOn = onExtendKeepScreenOn,
                            onCancelKeepScreenOn = onCancelKeepScreenOn,
                            onUpdateSettings = onUpdateSettings,
                            onOpenGestureStudio = onOpenGestureStudio,
                            onOpenCustomizeControls = onOpenCustomizeControls,
                        )
                }
            }
        }
    }
}

/** Standalone sheet wrapper kept for compatibility if invoked outside the unified drawer. */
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
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var expanded by remember { mutableStateOf(false) }

    val systemDark = LocalReaderIsDark.current
    val resolved = remember(settings, systemDark) { ReaderThemeResolver.resolve(settings, systemDark) }
    val chrome =
        remember(resolved, settings.accentColorHex) {
            QuietReaderPalettes.deriveChrome(resolved.backgroundHex, resolved.textHex, settings.accentColorHex)
        }
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findReaderActivity() }
    DisposableEffect(activity, resolved.isDark) {
        val controller = activity?.window?.let { WindowInsetsControllerCompat(it, view) }
        val previousStatusAppearance = controller?.isAppearanceLightStatusBars
        val previousNavigationAppearance = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = !resolved.isDark
        controller?.isAppearanceLightNavigationBars = !resolved.isDark
        onDispose {
            if (controller != null && previousStatusAppearance != null) {
                controller.isAppearanceLightStatusBars = previousStatusAppearance
            }
            if (controller != null && previousNavigationAppearance != null) {
                controller.isAppearanceLightNavigationBars = previousNavigationAppearance
            }
        }
    }
    ReaderTheme(darkTheme = resolved.isDark) {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val topInset = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
            val availableHeight = (maxHeight - topInset).coerceAtLeast(0.dp)
            val availableHeightPx = with(density) { availableHeight.toPx() }
            val targetHeight = availableHeight * if (expanded) 0.90f else 0.56f
            val sheetHeight by animateDpAsState(targetHeight, label = "reader settings sheet height")
            val dragThreshold = with(density) { 64.dp.toPx() }
            Surface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(sheetHeight)
                        .graphicsLayer { translationY = dragOffsetY },
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                color = chrome.surface,
                contentColor = chrome.ink,
                tonalElevation = 0.dp,
                shadowElevation = 14.dp,
            ) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .pointerInput(expanded, dragThreshold) {
                                    var total = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = { total = 0f },
                                        onDragEnd = {
                                            if (total < -dragThreshold) {
                                                expanded = true
                                            } else if (total > dragThreshold) {
                                                if (expanded) expanded = false else onDismiss()
                                            }
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = { dragOffsetY = 0f },
                                        onVerticalDrag = { change, amount ->
                                            total += amount
                                            change.consume()
                                            dragOffsetY =
                                                (dragOffsetY + amount).coerceIn(-availableHeightPx * 0.34f, availableHeightPx * 0.6f)
                                        },
                                    )
                                }.clickable { expanded = !expanded },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(chrome.inkMuted.copy(alpha = 0.35f)),
                        )
                    }
                    ReaderStyleDrawerContent(
                        settings = settings,
                        chrome = chrome,
                        isFixedLayout = isFixedLayout,
                        sampleText = sampleText,
                        keepScreenOnRemainingSeconds = keepScreenOnRemainingSeconds,
                        onExtendKeepScreenOn = onExtendKeepScreenOn,
                        onCancelKeepScreenOn = onCancelKeepScreenOn,
                        onUpdateSettings = onUpdateSettings,
                        onPickCustomFont = onPickCustomFont,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun FontTabContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isFixedLayout: Boolean,
    sampleText: String,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit,
) {
    if (isFixedLayout) {
        QuietGroupCard(chrome = chrome) {
            Text(
                text = stringResource(UiR.string.reader_typography_disabled),
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.inkMuted,
            )
        }
        return
    }
    var showManageFontsDialog by remember { mutableStateOf(false) }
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
    val curatedSet =
        remember(settings.curatedFontFamilies) {
            settings.curatedFontFamilies.map { it.lowercase() }.toSet()
        }
    val curatedVisibleFonts =
        remember(allFonts, curatedSet, settings.fontFamily, settings.customFontId) {
            val customEntries = allFonts.filter { it.isCustom }
            val activeLower = settings.fontFamily.lowercase()
            val curatedEntries =
                allFonts.filter { font ->
                    !font.isCustom &&
                        (
                            font.displayName.lowercase() in curatedSet ||
                                (settings.customFontId == null && font.displayName.lowercase() == activeLower)
                        )
                }
            customEntries + curatedEntries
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
    val isSystemDark = LocalReaderIsDark.current
    val palette = remember(settings, isSystemDark) { ReaderThemeResolver.resolve(settings, systemIsDark = isSystemDark) }
    val previewFontFamily =
        remember(settings.fontFamily, selectedCustom) {
            SystemFontCatalog.resolveComposeFontFamily(settings.fontFamily, selectedCustom)
        }
    var draftFontScale by remember(settings.sanitizedFontSizeScale) { mutableFloatStateOf(settings.sanitizedFontSizeScale) }
    var draftFontWeight by remember(settings.sanitizedFontWeight) { mutableFloatStateOf(settings.sanitizedFontWeight.toFloat()) }
    val displayWeight =
        ((draftFontWeight / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
            .coerceIn(ReaderSettings.MIN_FONT_WEIGHT, ReaderSettings.MAX_FONT_WEIGHT)

    // Live book sample preview in active paper + texture + ink + font
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .readerBackgroundTexture(
                    baseColor = palette.backgroundColor,
                    texture = settings.backgroundTexture,
                    intensity = settings.sanitizedTextureIntensity,
                    isDark = palette.isDark,
                    customTexture = settings.activeCustomTexture,
                ).border(1.dp, chrome.border, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = sampleText.ifBlank { stringResource(UiR.string.reader_font_preview_sample) },
            color = palette.textColor,
            fontFamily = previewFontFamily,
            fontWeight = FontWeight(displayWeight),
            fontSize = (SAMPLE_BASE_SP * draftFontScale).coerceIn(12f, 28f).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (missingSelected) {
        Text(
            text = stringResource(UiR.string.reader_imported_font_missing),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    // Horizontal Font Cards + Import Card
    QuietGroupCard(chrome = chrome) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(UiR.string.reader_typeface), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
            Text(settings.fontFamily, style = MaterialTheme.typography.labelMedium, color = chrome.inkMuted)
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(curatedVisibleFonts, key = { it.id }) { font ->
                val isSelected =
                    if (font.isCustom) {
                        settings.customFontId == font.customFontId
                    } else {
                        settings.customFontId == null && settings.fontFamily == font.displayName
                    }
                val itemCustom =
                    remember(settings.customFonts, font.customFontId) {
                        settings.customFonts.firstOrNull { it.id == font.customFontId }
                    }
                val itemFontFamily =
                    remember(font.displayName, itemCustom) {
                        SystemFontCatalog.resolveComposeFontFamily(font.displayName, itemCustom)
                    }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) chrome.card else Color.Transparent,
                    border =
                        BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) chrome.accent else chrome.borderSubtle,
                        ),
                    modifier =
                        Modifier
                            .width(86.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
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
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Aa",
                            fontFamily = itemFontFamily,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text = font.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) chrome.ink else chrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            item(key = "manage-fonts-card") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, chrome.border),
                    modifier =
                        Modifier
                            .width(86.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showManageFontsDialog = true },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Lucide.Plus,
                            contentDescription = stringResource(UiR.string.reader_add_manage_fonts),
                            tint = chrome.accent,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = stringResource(UiR.string.action_add),
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.inkMuted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (showManageFontsDialog) {
        ManageFontsDialog(
            allFonts = allFonts,
            settings = settings,
            chrome = chrome,
            onDismiss = { showManageFontsDialog = false },
            onToggleCurated = { fontName ->
                onUpdateSettings { current ->
                    val existing = current.curatedFontFamilies
                    val isInList = existing.any { it.equals(fontName, ignoreCase = true) }
                    if (isInList) {
                        val remaining = existing.filterNot { it.equals(fontName, ignoreCase = true) }
                        if (remaining.isEmpty()) {
                            current
                        } else {
                            val removedActive =
                                current.customFontId == null && current.fontFamily.equals(fontName, ignoreCase = true)
                            current.copy(
                                curatedFontFamilies = remaining,
                                fontFamily = if (removedActive) remaining.first() else current.fontFamily,
                            )
                        }
                    } else {
                        current.copy(curatedFontFamilies = existing + fontName)
                    }
                }
            },
            onSelectFont = { font ->
                onUpdateSettings { current ->
                    if (font.isCustom && font.available) {
                        current.copy(
                            fontFamily = font.displayName,
                            customFontId = font.customFontId,
                            publisherStyles = false,
                        )
                    } else {
                        val updatedCurated =
                            if (current.curatedFontFamilies.any { it.equals(font.displayName, ignoreCase = true) }) {
                                current.curatedFontFamilies
                            } else {
                                current.curatedFontFamilies + font.displayName
                            }
                        current.copy(
                            fontFamily = if (font.available) font.displayName else "System Serif",
                            customFontId = null,
                            curatedFontFamilies = updatedCurated,
                            publisherStyles = false,
                        )
                    }
                }
            },
            onImportFont = {
                showManageFontsDialog = false
                onPickCustomFont()
            },
        )
    }

    // Size & Weight Card
    QuietGroupCard(chrome = chrome) {
        QuietSliderLabelRow(stringResource(UiR.string.reader_font_size), "${(draftFontScale * PERCENT_SCALE).roundToInt()}%", chrome)
        QuietThinSlider(
            value = draftFontScale,
            onValueChange = { draftFontScale = it },
            onValueChangeFinished = {
                val committed = draftFontScale
                onUpdateSettings { it.copy(fontSizeScale = committed) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_FONT_SCALE..ReaderSettings.MAX_FONT_SCALE,
            defaultValue = ReaderSettings.DEFAULT_FONT_SCALE,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow(stringResource(UiR.string.reader_font_weight), "$displayWeight", chrome)
        QuietThinSlider(
            value = draftFontWeight,
            onValueChange = { draftFontWeight = it },
            onValueChangeFinished = {
                val committed = ((draftFontWeight / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
                onUpdateSettings { it.copy(fontWeight = committed, publisherStyles = false) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_FONT_WEIGHT.toFloat()..ReaderSettings.MAX_FONT_WEIGHT.toFloat(),
            defaultValue = ReaderSettings.DEFAULT_FONT_WEIGHT.toFloat(),
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_respect_publisher),
            checked = settings.publisherStyles,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(publisherStyles = enabled) } },
            chrome = chrome,
        )
    }

    // Chapter Headings Card
    var draftHeadingScale by remember(settings.sanitizedHeadingSizeScale) {
        mutableFloatStateOf(settings.sanitizedHeadingSizeScale)
    }
    var draftHeadingTopLines by remember(settings.sanitizedChapterTitleTopMarginLines) {
        mutableFloatStateOf(settings.sanitizedChapterTitleTopMarginLines)
    }
    var draftHeadingBottomLines by remember(settings.sanitizedChapterTitleBottomMarginLines) {
        mutableFloatStateOf(settings.sanitizedChapterTitleBottomMarginLines)
    }
    QuietGroupCard(chrome = chrome) {
        Text(stringResource(UiR.string.reader_chapter_headings), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_bold_headings),
            checked = settings.headingBold,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(headingBold = enabled) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow(stringResource(UiR.string.reader_heading_size), "${(draftHeadingScale * PERCENT_SCALE).roundToInt()}%", chrome)
        QuietThinSlider(
            value = draftHeadingScale,
            onValueChange = { draftHeadingScale = it },
            onValueChangeFinished = {
                val committed = draftHeadingScale
                onUpdateSettings { it.copy(headingSizeScale = committed) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_HEADING_SIZE_SCALE..ReaderSettings.MAX_HEADING_SIZE_SCALE,
            defaultValue = ReaderSettings.DEFAULT_HEADING_SIZE_SCALE,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow(
            stringResource(UiR.string.reader_heading_top_margin),
            stringResource(UiR.string.reader_margin_lines_value, formatMarginLines(draftHeadingTopLines)),
            chrome,
        )
        QuietThinSlider(
            value = draftHeadingTopLines,
            onValueChange = { draftHeadingTopLines = (it * 2f).roundToInt() / 2f },
            onValueChangeFinished = {
                val committed = draftHeadingTopLines
                onUpdateSettings { it.copy(chapterTitleTopMarginLines = committed) }
            },
            chrome = chrome,
            valueRange = 0f..ReaderSettings.MAX_CHAPTER_TITLE_TOP_MARGIN_LINES,
            defaultValue = ReaderSettings.DEFAULT_CHAPTER_TITLE_TOP_MARGIN_LINES,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow(
            stringResource(UiR.string.reader_heading_bottom_margin),
            stringResource(UiR.string.reader_margin_lines_value, formatMarginLines(draftHeadingBottomLines)),
            chrome,
        )
        QuietThinSlider(
            value = draftHeadingBottomLines,
            onValueChange = { draftHeadingBottomLines = (it * 2f).roundToInt() / 2f },
            onValueChangeFinished = {
                val committed = draftHeadingBottomLines
                onUpdateSettings { it.copy(chapterTitleBottomMarginLines = committed) }
            },
            chrome = chrome,
            valueRange = 0f..ReaderSettings.MAX_CHAPTER_TITLE_BOTTOM_MARGIN_LINES,
            defaultValue = ReaderSettings.DEFAULT_CHAPTER_TITLE_BOTTOM_MARGIN_LINES,
        )
    }
}

private fun formatMarginLines(lines: Float): String {
    val snapped = (lines * 2f).roundToInt() / 2f
    return if (snapped % 1f == 0f) "${snapped.toInt()}" else "%.1f".format(java.util.Locale.US, snapped)
}

@Composable
private fun LayoutTabContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isFixedLayout: Boolean,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onLayoutDragChange: (ActiveLayoutDrag?) -> Unit = {},
) {
    DisposableEffect(Unit) {
        onDispose { onLayoutDragChange(null) }
    }
    if (isFixedLayout) {
        QuietGroupCard(chrome = chrome) {
            Text(
                text = stringResource(UiR.string.reader_layout_disabled),
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.inkMuted,
            )
        }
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
    var draggingMetric by remember { mutableStateOf<LayoutDragMetric?>(null) }

    val lineLabel = stringResource(UiR.string.reader_line_spacing)
    val paraLabel = stringResource(UiR.string.reader_paragraph_spacing)
    val letterLabel = stringResource(UiR.string.reader_letter_spacing)
    val hMarginLabel = stringResource(UiR.string.reader_h_margin)
    val vMarginLabel = stringResource(UiR.string.reader_v_margin)

    val lineRange = ReaderSettings.MIN_LINE_HEIGHT..ReaderSettings.MAX_LINE_HEIGHT
    val paraRange = 0f..ReaderSettings.MAX_PARAGRAPH_SPACING
    val letterRange = ReaderSettings.MIN_LETTER_SPACING..ReaderSettings.MAX_LETTER_SPACING
    val marginRange = ReaderSettings.MIN_MARGIN_DP.toFloat()..ReaderSettings.MAX_MARGIN_DP.toFloat()

    fun fractionOf(
        value: Float,
        range: ClosedFloatingPointRange<Float>,
    ): Float = ((value - range.start) / (range.endInclusive - range.start).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)

    fun buildDragState(
        metric: LayoutDragMetric,
        value: Float,
    ): ActiveLayoutDrag =
        when (metric) {
            LayoutDragMetric.LINE_HEIGHT ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = lineLabel,
                    valueText = "%.2f".format(value),
                    fraction = fractionOf(value, lineRange),
                    defaultFraction = fractionOf(ReaderSettings.DEFAULT_LINE_HEIGHT, lineRange),
                )
            LayoutDragMetric.PARAGRAPH_SPACING ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = paraLabel,
                    valueText = "${"%.2f".format(value)} em",
                    fraction = fractionOf(value, paraRange),
                    defaultFraction = fractionOf(ReaderSettings.DEFAULT_PARAGRAPH_SPACING, paraRange),
                )
            LayoutDragMetric.LETTER_SPACING ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = letterLabel,
                    valueText = "${"%.2f".format(value)} em",
                    fraction = fractionOf(value, letterRange),
                    defaultFraction = fractionOf(0f, letterRange),
                    bipolarOriginFraction = fractionOf(0f, letterRange),
                )
            LayoutDragMetric.HORIZONTAL_MARGIN ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = hMarginLabel,
                    valueText = "${value.roundToInt()} dp",
                    fraction = fractionOf(value, marginRange),
                    defaultFraction = fractionOf(ReaderSettings.DEFAULT_HORIZONTAL_MARGIN_DP.toFloat(), marginRange),
                )
            LayoutDragMetric.VERTICAL_MARGIN ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = vMarginLabel,
                    valueText = "${value.roundToInt()} dp",
                    fraction = fractionOf(value, marginRange),
                    defaultFraction = fractionOf(ReaderSettings.DEFAULT_VERTICAL_MARGIN_DP.toFloat(), marginRange),
                )
        }

    QuietGroupCard(chrome = chrome) {
        QuietSliderLabelRow(
            label = lineLabel,
            valueText = "%.2f".format(draftLineHeight),
            chrome = chrome,
            leadingIcon = { LayoutMetricIcon(LayoutDragMetric.LINE_HEIGHT, tint = chrome.inkMuted) },
        )
        QuietThinSlider(
            value = draftLineHeight,
            onValueChange = { next ->
                draftLineHeight = next
                onUpdateSettings { it.copy(lineHeight = next, publisherStyles = false) }
                if (draggingMetric == LayoutDragMetric.LINE_HEIGHT) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.LINE_HEIGHT, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.LINE_HEIGHT else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.LINE_HEIGHT, draftLineHeight) else null)
            },
            onValueChangeFinished = {
                val committed = draftLineHeight
                onUpdateSettings { it.copy(lineHeight = committed, publisherStyles = false) }
            },
            chrome = chrome,
            valueRange = lineRange,
            defaultValue = ReaderSettings.DEFAULT_LINE_HEIGHT,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow(
            label = paraLabel,
            valueText = "${"%.2f".format(draftParagraphSpacing)} em",
            chrome = chrome,
            leadingIcon = { LayoutMetricIcon(LayoutDragMetric.PARAGRAPH_SPACING, tint = chrome.inkMuted) },
        )
        QuietThinSlider(
            value = draftParagraphSpacing,
            onValueChange = { next ->
                draftParagraphSpacing = next
                onUpdateSettings { it.copy(paragraphSpacingEm = next, publisherStyles = false) }
                if (draggingMetric == LayoutDragMetric.PARAGRAPH_SPACING) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.PARAGRAPH_SPACING, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.PARAGRAPH_SPACING else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.PARAGRAPH_SPACING, draftParagraphSpacing) else null)
            },
            onValueChangeFinished = {
                val committed = draftParagraphSpacing
                onUpdateSettings { it.copy(paragraphSpacingEm = committed, publisherStyles = false) }
            },
            chrome = chrome,
            valueRange = paraRange,
            defaultValue = ReaderSettings.DEFAULT_PARAGRAPH_SPACING,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow(
            label = letterLabel,
            valueText = "${"%.2f".format(draftLetterSpacing)} em",
            chrome = chrome,
            leadingIcon = { LayoutMetricIcon(LayoutDragMetric.LETTER_SPACING, tint = chrome.inkMuted) },
        )
        QuietThinSlider(
            value = draftLetterSpacing,
            onValueChange = { next ->
                draftLetterSpacing = next
                onUpdateSettings { it.copy(letterSpacingEm = next, publisherStyles = false) }
                if (draggingMetric == LayoutDragMetric.LETTER_SPACING) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.LETTER_SPACING, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.LETTER_SPACING else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.LETTER_SPACING, draftLetterSpacing) else null)
            },
            onValueChangeFinished = {
                val committed = draftLetterSpacing
                onUpdateSettings { it.copy(letterSpacingEm = committed, publisherStyles = false) }
            },
            chrome = chrome,
            valueRange = letterRange,
            defaultValue = 0f,
            bipolarOrigin = 0f,
        )
    }

    QuietGroupCard(chrome = chrome) {
        QuietSliderLabelRow(
            label = hMarginLabel,
            valueText = "${draftHMargin.roundToInt()} dp",
            chrome = chrome,
            leadingIcon = { LayoutMetricIcon(LayoutDragMetric.HORIZONTAL_MARGIN, tint = chrome.inkMuted) },
        )
        QuietThinSlider(
            value = draftHMargin,
            onValueChange = { next ->
                val prevDp = draftHMargin.roundToInt()
                draftHMargin = next
                val nextDp = next.roundToInt()
                if (nextDp != prevDp) {
                    onUpdateSettings { it.copy(horizontalMarginDp = nextDp) }
                }
                if (draggingMetric == LayoutDragMetric.HORIZONTAL_MARGIN) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.HORIZONTAL_MARGIN, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.HORIZONTAL_MARGIN else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.HORIZONTAL_MARGIN, draftHMargin) else null)
            },
            onValueChangeFinished = {
                val committed = draftHMargin.roundToInt()
                onUpdateSettings { it.copy(horizontalMarginDp = committed) }
            },
            chrome = chrome,
            valueRange = marginRange,
            defaultValue = ReaderSettings.DEFAULT_HORIZONTAL_MARGIN_DP.toFloat(),
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow(
            label = vMarginLabel,
            valueText = "${draftVMargin.roundToInt()} dp",
            chrome = chrome,
            leadingIcon = { LayoutMetricIcon(LayoutDragMetric.VERTICAL_MARGIN, tint = chrome.inkMuted) },
        )
        QuietThinSlider(
            value = draftVMargin,
            onValueChange = { next ->
                val prevDp = draftVMargin.roundToInt()
                draftVMargin = next
                val nextDp = next.roundToInt()
                if (nextDp != prevDp) {
                    onUpdateSettings { it.copy(verticalMarginDp = nextDp) }
                }
                if (draggingMetric == LayoutDragMetric.VERTICAL_MARGIN) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.VERTICAL_MARGIN, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.VERTICAL_MARGIN else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.VERTICAL_MARGIN, draftVMargin) else null)
            },
            onValueChangeFinished = {
                val committed = draftVMargin.roundToInt()
                onUpdateSettings { it.copy(verticalMarginDp = committed) }
            },
            chrome = chrome,
            valueRange = marginRange,
            defaultValue = ReaderSettings.DEFAULT_VERTICAL_MARGIN_DP.toFloat(),
        )
    }

    QuietGroupCard(chrome = chrome) {
        val alignments = TextAlignment.entries
        val alignLabels =
            listOf(
                stringResource(UiR.string.reader_align_start),
                stringResource(UiR.string.reader_align_justify),
                stringResource(UiR.string.reader_align_center),
                stringResource(UiR.string.reader_align_end),
            )
        QuietSegmentedRow(
            title = stringResource(UiR.string.reader_alignment),
            items = alignLabels,
            selectedIndex = alignments.indexOf(settings.textAlignment).coerceAtLeast(0),
            onSelect = { idx ->
                onUpdateSettings { it.copy(textAlignment = alignments[idx], publisherStyles = false) }
            },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_hyphenation),
            checked = settings.hyphenation,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(hyphenation = enabled, publisherStyles = false) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        val columnModes = listOf(ColumnMode.AUTO, ColumnMode.ONE_COLUMN, ColumnMode.TWO_COLUMNS)
        QuietSegmentedRow(
            title = stringResource(UiR.string.reader_columns),
            items =
                listOf(
                    stringResource(UiR.string.label_auto),
                    stringResource(UiR.string.reader_col_1),
                    stringResource(UiR.string.reader_col_2),
                ),
            selectedIndex = columnModes.indexOf(settings.columnMode).coerceAtLeast(0),
            onSelect = { idx -> onUpdateSettings { it.copy(columnMode = columnModes[idx]) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        val scriptModes = com.linleon.reader.model.ChineseScriptMode.entries
        QuietSegmentedRow(
            title = stringResource(UiR.string.reader_chinese_script),
            items = scriptModes.map { it.shortLabel },
            selectedIndex = scriptModes.indexOf(settings.chineseScriptMode).coerceAtLeast(0),
            onSelect = { idx -> onUpdateSettings { it.copy(chineseScriptMode = scriptModes[idx]) } },
            chrome = chrome,
        )
    }
}

@Composable
private fun NavigationTabContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    keepScreenOnRemainingSeconds: Int,
    onExtendKeepScreenOn: () -> Unit,
    onCancelKeepScreenOn: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenGestureStudio: () -> Unit = {},
    onOpenCustomizeControls: () -> Unit = {},
) {
    QuietGroupCard(chrome = chrome) {
        QuietSegmentedRow(
            title = stringResource(UiR.string.reader_reading_mode),
            items = listOf(stringResource(UiR.string.reader_mode_paginated), stringResource(UiR.string.reader_mode_scroll)),
            selectedIndex = if (settings.readingMode == ReadingMode.PAGINATED_HORIZONTAL) 0 else 1,
            onSelect = { idx ->
                val mode = if (idx == 0) ReadingMode.PAGINATED_HORIZONTAL else ReadingMode.CONTINUOUS_VERTICAL
                onUpdateSettings { it.copy(readingMode = mode) }
            },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        val turnStyles = listOf(PageTurnStyle.FLIP_3D, PageTurnStyle.SLIDE, PageTurnStyle.NONE)
        val effectiveTurnStyle =
            if (!settings.animatePageTurns) {
                PageTurnStyle.NONE
            } else {
                settings.pageTurnStyle
            }
        QuietSegmentedRow(
            title = stringResource(UiR.string.reader_page_turn_style),
            items =
                listOf(
                    stringResource(UiR.string.reader_turn_3d_flip),
                    stringResource(UiR.string.reader_turn_slide),
                    stringResource(UiR.string.reader_turn_none),
                ),
            selectedIndex = turnStyles.indexOf(effectiveTurnStyle).coerceAtLeast(0),
            onSelect = { idx ->
                val style = turnStyles[idx]
                onUpdateSettings {
                    it.copy(
                        pageTurnStyle = style,
                        animatePageTurns = style != PageTurnStyle.NONE,
                    )
                }
            },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_volume_turns),
            checked = settings.gestureConfig.volumeKeyAction != com.linleon.reader.model.VolumeKeyAction.SYSTEM_VOLUME,
            onCheckedChange = { enabled ->
                onUpdateSettings { current ->
                    val nextAction =
                        if (enabled) {
                            com.linleon.reader.model.VolumeKeyAction.PAGE_TURN
                        } else {
                            com.linleon.reader.model.VolumeKeyAction.SYSTEM_VOLUME
                        }
                    current.copy(
                        volumeKeyNavigation = enabled,
                        gestureConfig = current.gestureConfig.copy(volumeKeyAction = nextAction),
                    )
                }
            },
            chrome = chrome,
        )
    }

    QuietGroupCard(chrome = chrome) {
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_bottom_status_bar),
            checked = settings.showFooterBar,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(showFooterBar = enabled) } },
            chrome = chrome,
        )
        if (settings.showFooterBar) {
            QuietHairlineDivider(chrome)
            FooterStatusBarBuilder(
                settings = settings,
                chrome = chrome,
                onUpdateSettings = onUpdateSettings,
            )
        }
    }

    QuietGroupCard(chrome = chrome) {
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_bottom_tab_bar_short),
            subtitle = stringResource(UiR.string.reader_bottom_tab_bar_minimal),
            checked = settings.showReaderBottomTabBar,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(showReaderBottomTabBar = enabled) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        ReaderSettingsNavRow(
            icon = Lucide.SlidersHorizontal,
            title = stringResource(UiR.string.settings_gestures),
            subtitle =
                stringResource(
                    UiR.string.settings_gestures_sub,
                    settings.gestureConfig.preset.localizedLabel(),
                    settings.gestureConfig.leftEdgeDrag.localizedLabel(),
                ),
            chrome = chrome,
            onClick = onOpenGestureStudio,
        )
        QuietHairlineDivider(chrome)
        ReaderSettingsNavRow(
            icon = Lucide.LayoutGrid,
            title = stringResource(UiR.string.reader_customize_bars),
            subtitle =
                if (settings.showReaderBottomTabBar) {
                    stringResource(
                        UiR.string.settings_reader_layout_sub,
                        settings.readerTopBarItems.size,
                        settings.readerBottomBarItems.size,
                    )
                } else {
                    stringResource(UiR.string.settings_reader_layout_hidden_sub)
                },
            chrome = chrome,
            onClick = onOpenCustomizeControls,
        )
    }

    QuietGroupCard(chrome = chrome) {
        Text(stringResource(UiR.string.reader_screen_awake_timer), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        Text(
            text =
                if (keepScreenOnRemainingSeconds > 0) {
                    stringResource(UiR.string.reader_screen_awake_remaining, formatCountdown(keepScreenOnRemainingSeconds))
                } else {
                    stringResource(UiR.string.reader_screen_timeout_system)
                },
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onExtendKeepScreenOn,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, chrome.border),
            ) {
                Text(stringResource(UiR.string.keep_screen_on_10m), color = chrome.ink)
            }
            if (keepScreenOnRemainingSeconds > 0) {
                TextButton(onClick = onCancelKeepScreenOn) {
                    Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
                }
            }
        }
    }
}

@Composable
private fun ReaderSettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietPressHighlight(
                    chrome = chrome,
                    onClick = onClick,
                    bleedHorizontal = 8.dp,
                    bleedVertical = 4.dp,
                ).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(chrome.card),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = chrome.accent,
            )
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        Icon(
            imageVector = Lucide.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = chrome.inkMuted,
        )
    }
}

@Composable
private fun QuietSliderLabelRow(
    label: String,
    valueText: String,
    chrome: QuietChromeTokens,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leadingIcon != null) {
                leadingIcon()
            }
            Text(text = label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = chrome.ink)
        }
        Text(text = valueText, style = MaterialTheme.typography.labelMedium, color = chrome.inkMuted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FooterStatusBarBuilder(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    data class FooterSlot(
        val key: String,
        val label: String,
        val active: Boolean,
        val onToggle: (Boolean) -> Unit,
    )

    val slots =
        listOf(
            FooterSlot("chapter", stringResource(UiR.string.reader_footer_chapter), settings.showFooterChapter) { v ->
                onUpdateSettings { it.copy(showFooterChapter = v) }
            },
            FooterSlot("progress", stringResource(UiR.string.reader_footer_progress), settings.showFooterProgress) { v ->
                onUpdateSettings { it.copy(showFooterProgress = v) }
            },
            FooterSlot("page", stringResource(UiR.string.reader_footer_page), settings.showFooterPageNumber) { v ->
                onUpdateSettings { it.copy(showFooterPageNumber = v) }
            },
            FooterSlot("progress_bar", stringResource(UiR.string.reader_footer_bar), settings.showFooterProgressBar) { v ->
                onUpdateSettings { it.copy(showFooterProgressBar = v) }
            },
            FooterSlot("separator", stringResource(UiR.string.reader_footer_divider), settings.showFooterSeparator) { v ->
                onUpdateSettings { it.copy(showFooterSeparator = v) }
            },
            FooterSlot("battery", stringResource(UiR.string.reader_footer_battery), settings.showFooterBattery) { v ->
                onUpdateSettings { it.copy(showFooterBattery = v) }
            },
            FooterSlot("time_h", stringResource(UiR.string.reader_footer_hour), settings.footerTimeFormat == FooterTimeFormat.HOUR) { v ->
                onUpdateSettings { it.copy(footerTimeFormat = if (v) FooterTimeFormat.HOUR else FooterTimeFormat.OFF) }
            },
            FooterSlot(
                "time_hm",
                stringResource(UiR.string.reader_footer_hour_min),
                settings.footerTimeFormat == FooterTimeFormat.HOUR_MINUTE,
            ) { v ->
                onUpdateSettings {
                    it.copy(footerTimeFormat = if (v) FooterTimeFormat.HOUR_MINUTE else FooterTimeFormat.OFF)
                }
            },
        )
    val batteryPreview = rememberBatteryPercent(settings.showFooterBattery) ?: 84
    val clockHourPreview = rememberFormattedClock(FooterTimeFormat.HOUR).ifBlank { "15" }
    val clockHourMinPreview = rememberFormattedClock(FooterTimeFormat.HOUR_MINUTE).ifBlank { "15:54" }
    val activeSlots = slots.filter { it.active }
    val traySlots = slots.filterNot { it.active }
    val hasRightMetrics =
        settings.showFooterPageNumber ||
            settings.showFooterProgress ||
            settings.showFooterBattery ||
            settings.footerTimeFormat != FooterTimeFormat.OFF

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(UiR.string.reader_footer_preview_hint),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        // Mini realistic reader page showing the actual final bottom status bar result.
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = chrome.bg,
            border = BorderStroke(1.dp, chrome.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Subtle mock prose lines to frame the bottom status bar in context
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(0.88f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(chrome.borderSubtle),
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(0.62f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(chrome.borderSubtle),
                )
                Spacer(Modifier.height(4.dp))

                // Real divider line (clickable + wiggling)
                if (settings.showFooterSeparator) {
                    val divJiggle = rememberJiggleRotation(seed = 101, active = true, amplitudeDeg = 0.5f)
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer { rotationZ = divJiggle }
                                .clickable { onUpdateSettings { it.copy(showFooterSeparator = false) } }
                                .padding(vertical = 4.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(chrome.ink.copy(alpha = 0.25f)),
                        )
                    }
                }

                // Real progress bar track + fill (clickable + wiggling)
                if (settings.showFooterProgressBar) {
                    val barJiggle = rememberJiggleRotation(seed = 202, active = true, amplitudeDeg = 0.6f)
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer { rotationZ = barJiggle }
                                .clickable { onUpdateSettings { it.copy(showFooterProgressBar = false) } }
                                .padding(vertical = 3.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(chrome.ink.copy(alpha = 0.14f)),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth(0.39f)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(chrome.accent.copy(alpha = 0.75f)),
                            )
                        }
                    }
                }

                // Real bottom text row (chapter left, metrics right — each part wiggles and taps out)
                if (settings.showFooterChapter || hasRightMetrics) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (settings.showFooterChapter) {
                            val chJiggle = rememberJiggleRotation(seed = 303, active = true, amplitudeDeg = 1.0f)
                            Text(
                                text = stringResource(UiR.string.reader_footer_sample_chapter),
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.ink.copy(alpha = 0.68f),
                                maxLines = 1,
                                modifier =
                                    Modifier
                                        .weight(1f, fill = false)
                                        .graphicsLayer { rotationZ = chJiggle }
                                        .clickable { onUpdateSettings { it.copy(showFooterChapter = false) } }
                                        .padding(vertical = 2.dp, horizontal = 2.dp),
                            )
                        } else {
                            Spacer(Modifier.width(4.dp))
                        }
                        if (hasRightMetrics) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                var renderedAny = false
                                if (settings.showFooterBattery) {
                                    renderedAny = true
                                    val jiggle = rememberJiggleRotation(seed = 606, active = true, amplitudeDeg = 1.6f)
                                    Box(
                                        modifier =
                                            Modifier
                                                .graphicsLayer { rotationZ = jiggle }
                                                .clickable { onUpdateSettings { it.copy(showFooterBattery = false) } }
                                                .padding(vertical = 2.dp, horizontal = 2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BatteryLevelIcon(
                                            percent = batteryPreview,
                                            tint = chrome.ink.copy(alpha = 0.72f),
                                        )
                                    }
                                }
                                val textParts =
                                    buildList {
                                        if (settings.showFooterPageNumber) {
                                            add(Triple(404, "124/318") { onUpdateSettings { it.copy(showFooterPageNumber = false) } })
                                        }
                                        if (settings.showFooterProgress) {
                                            add(Triple(505, "39.0%") { onUpdateSettings { it.copy(showFooterProgress = false) } })
                                        }
                                        when (settings.footerTimeFormat) {
                                            FooterTimeFormat.HOUR ->
                                                add(
                                                    Triple(707, clockHourPreview) {
                                                        onUpdateSettings { it.copy(footerTimeFormat = FooterTimeFormat.OFF) }
                                                    },
                                                )
                                            FooterTimeFormat.HOUR_MINUTE ->
                                                add(
                                                    Triple(808, clockHourMinPreview) {
                                                        onUpdateSettings { it.copy(footerTimeFormat = FooterTimeFormat.OFF) }
                                                    },
                                                )
                                            FooterTimeFormat.OFF -> Unit
                                        }
                                    }
                                textParts.forEachIndexed { idx, (seed, text, onRemove) ->
                                    if (renderedAny || idx > 0) {
                                        Text(
                                            text = "·",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = chrome.inkMuted,
                                        )
                                    }
                                    val jiggle = rememberJiggleRotation(seed = seed, active = true, amplitudeDeg = 1.6f)
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chrome.ink.copy(alpha = 0.72f),
                                        modifier =
                                            Modifier
                                                .graphicsLayer { rotationZ = jiggle }
                                                .clickable(onClick = onRemove)
                                                .padding(vertical = 2.dp, horizontal = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                } else if (activeSlots.isEmpty()) {
                    Text(
                        text = stringResource(UiR.string.reader_footer_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
            }
        }
        if (traySlots.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (slot in traySlots) {
                    FooterSlotChip(
                        label = "+ ${slot.label}",
                        inBar = false,
                        chrome = chrome,
                        onClick = { slot.onToggle(true) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FooterSlotChip(
    label: String,
    inBar: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val bg = if (inBar) chrome.accentSoft else chrome.card
    val borderColor = if (inBar) chrome.accent else chrome.borderSubtle
    val textColor = if (inBar) chrome.accent else chrome.ink
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ManageFontsDialog(
    allFonts: List<AvailableFontFamily>,
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onToggleCurated: (String) -> Unit,
    onSelectFont: (AvailableFontFamily) -> Unit,
    onImportFont: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(allFonts, query) { SystemFontCatalog.filterFonts(allFonts, query) }
    val curatedLower =
        remember(settings.curatedFontFamilies) {
            settings.curatedFontFamilies.map { it.lowercase() }.toSet()
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = chrome.surface,
        title = { Text(stringResource(UiR.string.reader_manage_fonts), color = chrome.ink) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuietSearchBox(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(UiR.string.reader_search_fonts_placeholder),
                    chrome = chrome,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(UiR.string.reader_manage_fonts_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(filtered, key = { it.id }) { font ->
                        val isCurated = font.isCustom || font.displayName.lowercase() in curatedLower
                        val isSelected =
                            if (font.isCustom) {
                                settings.customFontId == font.customFontId
                            } else {
                                settings.customFontId == null && settings.fontFamily.equals(font.displayName, ignoreCase = true)
                            }
                        val itemCustom =
                            remember(settings.customFonts, font.customFontId) {
                                settings.customFonts.firstOrNull { it.id == font.customFontId }
                            }
                        val itemFontFamily =
                            remember(font.displayName, itemCustom) {
                                SystemFontCatalog.resolveComposeFontFamily(font.displayName, itemCustom)
                            }
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) chrome.accentSoft else Color.Transparent)
                                    .clickable { onSelectFont(font) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = font.displayName,
                                    fontFamily = itemFontFamily,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) chrome.accent else chrome.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (font.isCustom) {
                                    Text(
                                        text =
                                            stringResource(
                                                if (font.available) {
                                                    UiR.string.reader_font_imported
                                                } else {
                                                    UiR.string.reader_font_file_missing
                                                },
                                            ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (font.available) chrome.inkMuted else MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            if (font.isCustom) {
                                if (isSelected) {
                                    Icon(
                                        Lucide.Check,
                                        contentDescription = stringResource(UiR.string.action_selected),
                                        tint = chrome.accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                val canRemove = isCurated && settings.curatedFontFamilies.size > 1
                                IconButton(
                                    onClick = { onToggleCurated(font.displayName) },
                                    enabled = !isCurated || canRemove,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isCurated) Lucide.X else Lucide.Plus,
                                        contentDescription =
                                            stringResource(
                                                if (isCurated) UiR.string.reader_font_remove_list else UiR.string.reader_font_add_list,
                                            ),
                                        tint = if (isCurated) chrome.inkMuted else chrome.accent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onImportFont,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Lucide.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(UiR.string.reader_import_font_file))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.action_done), color = chrome.accent)
            }
        },
    )
}

internal fun formatCountdown(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

private const val PERCENT_SCALE = 100f
private const val WEIGHT_STEP = 100
private const val SAMPLE_BASE_SP = 15f
private const val DEFAULT_SAMPLE_TEXT = "The quick brown fox jumps over the lazy dog. 0123456789"

private tailrec fun Context.findReaderActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findReaderActivity()
        else -> null
    }
