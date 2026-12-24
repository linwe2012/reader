package com.linleon.reader.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.ReaderTheme
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.style.AvailableFontFamily
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Quiet Reader in-book bottom sheet: restrained paper-and-mineral studio uniting
 * Theme (3-swatch capsules, texture studio, WCAG contrast meter, gradient & HSV sliders),
 * Font (live book preview, off-main-thread discovery, custom import),
 * Layout (spacing, margins, alignment, columns), and Navigation controls,
 * with a two-height draggable surface and focused controls in each tab.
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
    var selectedTab by remember { mutableIntStateOf(0) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var expanded by remember { mutableStateOf(false) }
    val tabs = listOf("Theme", "Font", "Layout", "Nav")

    val systemDark = LocalReaderIsDark.current
    val sheetDark = ReaderThemeResolver.resolve(settings, systemDark).isDark
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findReaderActivity() }
    DisposableEffect(activity, sheetDark) {
        val controller = activity?.window?.let { WindowInsetsControllerCompat(it, view) }
        val previousStatusAppearance = controller?.isAppearanceLightStatusBars
        val previousNavigationAppearance = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = !sheetDark
        controller?.isAppearanceLightNavigationBars = !sheetDark
        onDispose {
            if (controller != null && previousStatusAppearance != null) {
                controller.isAppearanceLightStatusBars = previousStatusAppearance
            }
            if (controller != null && previousNavigationAppearance != null) {
                controller.isAppearanceLightNavigationBars = previousNavigationAppearance
            }
        }
    }
    ReaderTheme(darkTheme = sheetDark) {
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
                        .graphicsLayer { translationY = dragOffsetY }
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)),
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = 14.dp,
            ) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Column(
                        Modifier.fillMaxWidth().pointerInput(expanded, dragThreshold) {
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
                                    dragOffsetY = (dragOffsetY + amount).coerceIn(-availableHeightPx * 0.34f, availableHeightPx * 0.6f)
                                },
                            )
                        },
                    ) {
                        SheetDragHandle(expanded = expanded, onToggle = { expanded = !expanded })
                        SegmentedTabBar(
                            labels = tabs,
                            selectedIndex = selectedTab,
                            onSelect = { selectedTab = it },
                            onDismiss = onDismiss,
                            modifier = Modifier.padding(horizontal = spacing.xs),
                        )
                    }
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(
                                    1f,
                                ).verticalScroll(rememberScrollState())
                                .padding(horizontal = spacing.md, vertical = spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        when (selectedTab) {
                            0 -> ReaderThemeTabContent(settings, onUpdateSettings)
                            1 -> FontTabContent(settings, isFixedLayout, sampleText, onUpdateSettings, onPickCustomFont)
                            2 -> LayoutTabContent(settings, isFixedLayout, onUpdateSettings)
                            else ->
                                NavigationTabContent(
                                    settings,
                                    keepScreenOnRemainingSeconds,
                                    onExtendKeepScreenOn,
                                    onCancelKeepScreenOn,
                                    onUpdateSettings,
                                )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetDragHandle(
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .clickable(
                    onClickLabel = if (expanded) "Collapse reader settings" else "Expand reader settings",
                    onClick = onToggle,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(
                    36.dp,
                ).height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        )
    }
}

@Composable
private fun SegmentedTabBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { index, label ->
            val active = index == selectedIndex
            Column(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelect(index) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(7.dp))
                Box(
                    Modifier
                        .fillMaxWidth(
                            0.72f,
                        ).height(
                            2.dp,
                        ).clip(RoundedCornerShape(1.dp))
                        .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent),
                )
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
            Icon(Lucide.X, contentDescription = "Close settings", tint = MaterialTheme.colorScheme.onSurface)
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
        QuietStudioCard(title = "Typography") {
            Text(
                text = "Typography overrides are disabled for fixed-layout publications and PDFs.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    var fontQuery by remember { mutableStateOf("") }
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
    val filteredFonts = remember(allFonts, fontQuery) { SystemFontCatalog.filterFonts(allFonts, fontQuery) }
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

    // Live book sample preview with active paper + texture + ink + font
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
                ).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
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

    QuietStudioCard(title = "Size & Weight") {
        LabeledSwitchRow(
            label = "Respect publisher styles",
            checked = settings.publisherStyles,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(publisherStyles = enabled) } },
        )
        Text(
            text = "Font size · ${(draftFontScale * PERCENT_SCALE).roundToInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            text = "Font weight · $displayWeight",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    }

    QuietStudioCard(title = "Typeface") {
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
                    if (font.isCustom && !font.available) "${font.displayName} (missing)" else font.displayName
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
        FilledTonalButton(
            onClick = onPickCustomFont,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("Import TTF / OTF / WOFF2 font")
        }
    }
}

@Composable
private fun LayoutTabContent(
    settings: ReaderSettings,
    isFixedLayout: Boolean,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    if (isFixedLayout) {
        QuietStudioCard(title = "Layout") {
            Text(
                text = "Reflowable layout controls are unavailable for fixed-layout documents.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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

    QuietStudioCard(title = "Line & Paragraph Rhythm") {
        Text(
            "Line spacing · ${"%.2f".format(draftLineHeight)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
            "Paragraph spacing · ${"%.2f".format(draftParagraphSpacing)} em",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            "Letter spacing · ${"%.2f".format(draftLetterSpacing)} em",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    }

    QuietStudioCard(title = "Page Margins") {
        Text(
            "Horizontal margin · ${draftHMargin.roundToInt()} dp",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            "Vertical margin · ${draftVMargin.roundToInt()} dp",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    }

    QuietStudioCard(title = "Alignment & Columns") {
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
}

@Composable
private fun NavigationTabContent(
    settings: ReaderSettings,
    keepScreenOnRemainingSeconds: Int,
    onExtendKeepScreenOn: () -> Unit,
    onCancelKeepScreenOn: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    QuietStudioCard(title = "Reading Flow") {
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
    }

    QuietStudioCard(title = "Bottom Status Bar") {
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
    }

    QuietStudioCard(title = "Screen Awake Timer") {
        Text(
            text =
                if (keepScreenOnRemainingSeconds > 0) {
                    "Screen awake · ${formatCountdown(keepScreenOnRemainingSeconds)} remaining"
                } else {
                    "Following system screen timeout"
                },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onExtendKeepScreenOn,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(UiR.string.keep_screen_on_10m))
            }
            if (keepScreenOnRemainingSeconds > 0) {
                TextButton(onClick = onCancelKeepScreenOn) {
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
private fun QuietStudioCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            content()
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

internal fun formatCountdown(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

private const val PERCENT_SCALE = 100f
private const val DEFAULT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHTNESS = 0.05f
private const val WEIGHT_STEP = 100
private const val SAMPLE_BASE_SP = 15f
private const val MAX_VISIBLE_FONTS = 60
private const val DEFAULT_SAMPLE_TEXT = "The quick brown fox jumps over the lazy dog. 0123456789"

private tailrec fun Context.findReaderActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findReaderActivity()
        else -> null
    }
