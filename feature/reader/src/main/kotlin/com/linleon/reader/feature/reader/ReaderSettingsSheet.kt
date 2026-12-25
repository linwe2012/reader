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
import androidx.compose.material3.OutlinedTextField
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
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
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
                    2 -> LayoutTabContent(settings, chrome, isFixedLayout, onUpdateSettings)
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
                text = "Typography overrides are disabled for fixed-layout publications and PDFs.",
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
                ).border(1.dp, chrome.border, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = sampleText.ifBlank { DEFAULT_SAMPLE_TEXT },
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
            text = "Selected imported font file is missing; falling back to system font.",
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
            Text("Typeface", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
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
                            contentDescription = "Add or manage fonts",
                            tint = chrome.accent,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = "Add",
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
        QuietSliderLabelRow("Font size", "${(draftFontScale * PERCENT_SCALE).roundToInt()}%", chrome)
        QuietThinSlider(
            value = draftFontScale,
            onValueChange = { draftFontScale = it },
            onValueChangeFinished = {
                val committed = draftFontScale
                onUpdateSettings { it.copy(fontSizeScale = committed) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_FONT_SCALE..ReaderSettings.MAX_FONT_SCALE,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow("Font weight", "$displayWeight", chrome)
        QuietThinSlider(
            value = draftFontWeight,
            onValueChange = { draftFontWeight = it },
            onValueChangeFinished = {
                val committed = ((draftFontWeight / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
                onUpdateSettings { it.copy(fontWeight = committed, publisherStyles = false) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_FONT_WEIGHT.toFloat()..ReaderSettings.MAX_FONT_WEIGHT.toFloat(),
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = "Respect publisher styles",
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
        Text("Chapter headings", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        QuietSwitchRow(
            title = "Bold headings",
            checked = settings.headingBold,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(headingBold = enabled) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow("Heading size", "${(draftHeadingScale * PERCENT_SCALE).roundToInt()}%", chrome)
        QuietThinSlider(
            value = draftHeadingScale,
            onValueChange = { draftHeadingScale = it },
            onValueChangeFinished = {
                val committed = draftHeadingScale
                onUpdateSettings { it.copy(headingSizeScale = committed) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_HEADING_SIZE_SCALE..ReaderSettings.MAX_HEADING_SIZE_SCALE,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow("Title top margin", "${formatMarginLines(draftHeadingTopLines)} lines", chrome)
        QuietThinSlider(
            value = draftHeadingTopLines,
            onValueChange = { draftHeadingTopLines = (it * 2f).roundToInt() / 2f },
            onValueChangeFinished = {
                val committed = draftHeadingTopLines
                onUpdateSettings { it.copy(chapterTitleTopMarginLines = committed) }
            },
            chrome = chrome,
            valueRange = 0f..ReaderSettings.MAX_CHAPTER_TITLE_TOP_MARGIN_LINES,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow("Title bottom margin", "${formatMarginLines(draftHeadingBottomLines)} lines", chrome)
        QuietThinSlider(
            value = draftHeadingBottomLines,
            onValueChange = { draftHeadingBottomLines = (it * 2f).roundToInt() / 2f },
            onValueChangeFinished = {
                val committed = draftHeadingBottomLines
                onUpdateSettings { it.copy(chapterTitleBottomMarginLines = committed) }
            },
            chrome = chrome,
            valueRange = 0f..ReaderSettings.MAX_CHAPTER_TITLE_BOTTOM_MARGIN_LINES,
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
) {
    if (isFixedLayout) {
        QuietGroupCard(chrome = chrome) {
            Text(
                text = "Reflowable layout controls are unavailable for fixed-layout documents.",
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

    QuietGroupCard(chrome = chrome) {
        QuietSliderLabelRow("Line spacing", "%.2f".format(draftLineHeight), chrome)
        QuietThinSlider(
            value = draftLineHeight,
            onValueChange = { draftLineHeight = it },
            onValueChangeFinished = {
                val committed = draftLineHeight
                onUpdateSettings { it.copy(lineHeight = committed, publisherStyles = false) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_LINE_HEIGHT..ReaderSettings.MAX_LINE_HEIGHT,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow("Paragraph spacing", "${"%.2f".format(draftParagraphSpacing)} em", chrome)
        QuietThinSlider(
            value = draftParagraphSpacing,
            onValueChange = { draftParagraphSpacing = it },
            onValueChangeFinished = {
                val committed = draftParagraphSpacing
                onUpdateSettings { it.copy(paragraphSpacingEm = committed, publisherStyles = false) }
            },
            chrome = chrome,
            valueRange = 0f..ReaderSettings.MAX_PARAGRAPH_SPACING,
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow("Letter spacing", "${"%.2f".format(draftLetterSpacing)} em", chrome)
        QuietThinSlider(
            value = draftLetterSpacing,
            onValueChange = { draftLetterSpacing = it },
            onValueChangeFinished = {
                val committed = draftLetterSpacing
                onUpdateSettings { it.copy(letterSpacingEm = committed, publisherStyles = false) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_LETTER_SPACING..ReaderSettings.MAX_LETTER_SPACING,
        )
    }

    QuietGroupCard(chrome = chrome) {
        QuietSliderLabelRow("Horizontal margin", "${draftHMargin.roundToInt()} dp", chrome)
        QuietThinSlider(
            value = draftHMargin,
            onValueChange = { draftHMargin = it },
            onValueChangeFinished = {
                val committed = draftHMargin.roundToInt()
                onUpdateSettings { it.copy(horizontalMarginDp = committed) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_MARGIN_DP.toFloat()..ReaderSettings.MAX_MARGIN_DP.toFloat(),
        )
        QuietHairlineDivider(chrome)
        QuietSliderLabelRow("Vertical margin", "${draftVMargin.roundToInt()} dp", chrome)
        QuietThinSlider(
            value = draftVMargin,
            onValueChange = { draftVMargin = it },
            onValueChangeFinished = {
                val committed = draftVMargin.roundToInt()
                onUpdateSettings { it.copy(verticalMarginDp = committed) }
            },
            chrome = chrome,
            valueRange = ReaderSettings.MIN_MARGIN_DP.toFloat()..ReaderSettings.MAX_MARGIN_DP.toFloat(),
        )
    }

    QuietGroupCard(chrome = chrome) {
        Text("Alignment", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        val alignments = TextAlignment.entries
        val alignLabels = listOf("Start", "Justify", "Center", "End")
        QuietSegmentedControl(
            items = alignLabels,
            selectedIndex = alignments.indexOf(settings.textAlignment).coerceAtLeast(0),
            onSelect = { idx ->
                onUpdateSettings { it.copy(textAlignment = alignments[idx], publisherStyles = false) }
            },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = "Hyphenation",
            checked = settings.hyphenation,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(hyphenation = enabled, publisherStyles = false) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        Text("Columns", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        val columnModes = listOf(ColumnMode.AUTO, ColumnMode.ONE_COLUMN, ColumnMode.TWO_COLUMNS)
        QuietSegmentedControl(
            items = listOf("Auto", "1 col", "2 cols"),
            selectedIndex = columnModes.indexOf(settings.columnMode).coerceAtLeast(0),
            onSelect = { idx -> onUpdateSettings { it.copy(columnMode = columnModes[idx]) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        Text("Chinese script (display only)", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        val scriptModes = com.linleon.reader.model.ChineseScriptMode.entries
        QuietSegmentedControl(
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
        Text("Reading mode", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        QuietSegmentedControl(
            items = listOf("Paginated", "Continuous scroll"),
            selectedIndex = if (settings.readingMode == ReadingMode.PAGINATED_HORIZONTAL) 0 else 1,
            onSelect = { idx ->
                val mode = if (idx == 0) ReadingMode.PAGINATED_HORIZONTAL else ReadingMode.CONTINUOUS_VERTICAL
                onUpdateSettings { it.copy(readingMode = mode) }
            },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = "Animate page turns",
            checked = settings.animatePageTurns,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(animatePageTurns = enabled) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = "Volume key page turns",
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
            title = "Bottom status bar",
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
            title = "Bottom tab bar",
            subtitle = "When off, drawer is minimal and tools fold into ⋯",
            checked = settings.showReaderBottomTabBar,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(showReaderBottomTabBar = enabled) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        OutlinedButton(
            onClick = onOpenGestureStudio,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, chrome.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(UiR.string.settings_gestures), color = chrome.ink)
        }
        QuietHairlineDivider(chrome)
        OutlinedButton(
            onClick = onOpenCustomizeControls,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, chrome.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Customize top & bottom bars", color = chrome.ink)
        }
    }

    QuietGroupCard(chrome = chrome) {
        Text("Screen awake timer", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
        Text(
            text =
                if (keepScreenOnRemainingSeconds > 0) {
                    "Screen awake · ${formatCountdown(keepScreenOnRemainingSeconds)} remaining"
                } else {
                    "Following system screen timeout"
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
                    Text("Cancel", color = chrome.inkMuted)
                }
            }
        }
    }
}

@Composable
private fun QuietSliderLabelRow(
    label: String,
    valueText: String,
    chrome: QuietChromeTokens,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = chrome.ink)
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
            FooterSlot("chapter", "Chapter", settings.showFooterChapter) { v ->
                onUpdateSettings { it.copy(showFooterChapter = v) }
            },
            FooterSlot("progress", "Progress %", settings.showFooterProgress) { v ->
                onUpdateSettings { it.copy(showFooterProgress = v) }
            },
            FooterSlot("page", "Page", settings.showFooterPageNumber) { v ->
                onUpdateSettings { it.copy(showFooterPageNumber = v) }
            },
            FooterSlot("progress_bar", "Bar", settings.showFooterProgressBar) { v ->
                onUpdateSettings { it.copy(showFooterProgressBar = v) }
            },
            FooterSlot("separator", "Divider", settings.showFooterSeparator) { v ->
                onUpdateSettings { it.copy(showFooterSeparator = v) }
            },
            FooterSlot("battery", "Battery %", settings.showFooterBattery) { v ->
                onUpdateSettings { it.copy(showFooterBattery = v) }
            },
            FooterSlot("time_h", "Hour", settings.footerTimeFormat == FooterTimeFormat.HOUR) { v ->
                onUpdateSettings { it.copy(footerTimeFormat = if (v) FooterTimeFormat.HOUR else FooterTimeFormat.OFF) }
            },
            FooterSlot("time_hm", "Hour:Min", settings.footerTimeFormat == FooterTimeFormat.HOUR_MINUTE) { v ->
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
            text = "Live preview · tap any wiggling part to remove, or tap + below to add.",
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
                                text = "Ch 4 · Quiet Mornings",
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
                        text = "Empty · tap + below to add items",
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
        title = { Text("Manage fonts", color = chrome.ink) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search device & imported fonts…", color = chrome.inkMuted) },
                    leadingIcon = {
                        Icon(
                            Lucide.Search,
                            contentDescription = null,
                            tint = chrome.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Tap a font to use it, or toggle + / × to customize your quick list.",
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
                                        text = if (font.available) "Imported" else "File missing",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (font.available) chrome.inkMuted else MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            if (font.isCustom) {
                                if (isSelected) {
                                    Icon(
                                        Lucide.Check,
                                        contentDescription = "Selected",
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
                                        contentDescription = if (isCurated) "Remove from list" else "Add to list",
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
                    Text("Import .ttf / .otf file")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = chrome.accent)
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
