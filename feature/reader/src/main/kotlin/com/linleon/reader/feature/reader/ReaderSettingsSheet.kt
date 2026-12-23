package com.linleon.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import kotlin.math.roundToInt

/** Compact translucent bottom sheet with Theme, Font, Layout, and Navigation tabs. */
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
    val tabs = listOf("Theme", "Font", "Layout", "Navigation")

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = SHEET_ALPHA),
        tonalElevation = 6.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, label ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(label) },
                    )
                }
            }
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(SHEET_BODY_HEIGHT_DP.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(spacing.md),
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text("Done") }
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
    var bgHex by remember(settings.customBackgroundHex) { mutableStateOf(settings.customBackgroundHex) }
    var textHex by remember(settings.customTextHex) { mutableStateOf(settings.customTextHex) }

    val presets =
        listOf(
            ReaderThemePreset.LIGHT to "Light",
            ReaderThemePreset.WARM_SEPIA to "Sepia",
            ReaderThemePreset.DARK_GRAY to "Dark",
            ReaderThemePreset.OLED_TRUE_BLACK to "OLED",
            ReaderThemePreset.CUSTOM to "Custom",
        )
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        for ((preset, label) in presets) {
            FilterChip(
                selected = settings.themePreset == preset,
                onClick = { onUpdateSettings { it.copy(themePreset = preset) } },
                label = { Text(label) },
            )
        }
    }
    if (settings.themePreset == ReaderThemePreset.CUSTOM) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = bgHex,
                onValueChange = {
                    bgHex = it
                    if (ReaderSettings.isValidHexColor(it)) {
                        onUpdateSettings { s -> s.copy(customBackgroundHex = it.uppercase()) }
                    }
                },
                label = { Text("Background hex") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = textHex,
                onValueChange = {
                    textHex = it
                    if (ReaderSettings.isValidHexColor(it)) {
                        onUpdateSettings { s -> s.copy(customTextHex = it.uppercase()) }
                    }
                },
                label = { Text("Text hex") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
    val brightness = settings.brightnessOverride ?: DEFAULT_BRIGHTNESS
    Text("Brightness: ${(brightness * PERCENT_SCALE).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
    Slider(
        value = brightness,
        onValueChange = { value -> onUpdateSettings { it.copy(brightnessOverride = value) } },
        valueRange = MIN_BRIGHTNESS..1f,
    )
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
    val allFonts =
        remember(settings.customFonts) {
            SystemFontCatalog.listAvailableFonts(settings.customFonts)
        }
    val filteredFonts =
        remember(allFonts, fontQuery) {
            SystemFontCatalog.filterFonts(allFonts, fontQuery)
        }
    val selectedCustom = settings.customFonts.firstOrNull { it.id == settings.customFontId }
    val missingSelected = selectedCustom != null && !SystemFontCatalog.resolveFontFileExists(selectedCustom.filePath)
    val palette = remember(settings) { ReaderThemeResolver.resolve(settings) }
    val previewFontFamily =
        remember(settings.fontFamily, selectedCustom) {
            SystemFontCatalog.resolveComposeFontFamily(settings.fontFamily, selectedCustom)
        }

    // Live sample preview from the open book (Phase 7)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = palette.backgroundColor,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = sampleText.ifBlank { DEFAULT_SAMPLE_TEXT },
            color = palette.textColor,
            fontFamily = previewFontFamily,
            fontWeight = FontWeight(settings.sanitizedFontWeight),
            fontSize = (SAMPLE_BASE_SP * settings.sanitizedFontSizeScale).coerceIn(12f, 28f).sp,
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
        text = "Font size: ${(settings.sanitizedFontSizeScale * PERCENT_SCALE).roundToInt()}%",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = settings.sanitizedFontSizeScale,
        onValueChange = { scale -> onUpdateSettings { it.copy(fontSizeScale = scale) } },
        valueRange = ReaderSettings.MIN_FONT_SCALE..ReaderSettings.MAX_FONT_SCALE,
    )
    Text(
        text = "Font weight: ${settings.sanitizedFontWeight}",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = settings.sanitizedFontWeight.toFloat(),
        onValueChange = { weight ->
            val stepped = ((weight / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
            onUpdateSettings { it.copy(fontWeight = stepped, publisherStyles = false) }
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
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        for (font in filteredFonts.take(MAX_VISIBLE_FONTS)) {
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
    Text("Line spacing: ${"%.2f".format(settings.sanitizedLineHeight)}", style = MaterialTheme.typography.labelMedium)
    Slider(
        value = settings.sanitizedLineHeight,
        onValueChange = { v -> onUpdateSettings { it.copy(lineHeight = v, publisherStyles = false) } },
        valueRange = ReaderSettings.MIN_LINE_HEIGHT..ReaderSettings.MAX_LINE_HEIGHT,
    )
    Text(
        "Paragraph spacing: ${"%.2f".format(settings.sanitizedParagraphSpacingEm)} em",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = settings.sanitizedParagraphSpacingEm,
        onValueChange = { v -> onUpdateSettings { it.copy(paragraphSpacingEm = v, publisherStyles = false) } },
        valueRange = 0f..ReaderSettings.MAX_PARAGRAPH_SPACING,
    )
    Text(
        "Letter spacing: ${"%.2f".format(settings.sanitizedLetterSpacingEm)} em",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = settings.sanitizedLetterSpacingEm,
        onValueChange = { v -> onUpdateSettings { it.copy(letterSpacingEm = v, publisherStyles = false) } },
        valueRange = ReaderSettings.MIN_LETTER_SPACING..ReaderSettings.MAX_LETTER_SPACING,
    )
    Text(
        "Horizontal margin: ${settings.sanitizedHorizontalMarginDp} dp",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = settings.sanitizedHorizontalMarginDp.toFloat(),
        onValueChange = { v -> onUpdateSettings { it.copy(horizontalMarginDp = v.roundToInt()) } },
        valueRange = ReaderSettings.MIN_MARGIN_DP.toFloat()..ReaderSettings.MAX_MARGIN_DP.toFloat(),
    )
    Text(
        "Vertical margin: ${settings.sanitizedVerticalMarginDp} dp",
        style = MaterialTheme.typography.labelMedium,
    )
    Slider(
        value = settings.sanitizedVerticalMarginDp.toFloat(),
        onValueChange = { v -> onUpdateSettings { it.copy(verticalMarginDp = v.roundToInt()) } },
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

private const val SHEET_ALPHA = 0.94f
private const val SHEET_BODY_HEIGHT_DP = 320
private const val PERCENT_SCALE = 100f
private const val DEFAULT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHTNESS = 0.05f
private const val WEIGHT_STEP = 100
private const val SAMPLE_BASE_SP = 15f
private const val MAX_VISIBLE_FONTS = 60
private const val DEFAULT_SAMPLE_TEXT = "The quick brown fox jumps over the lazy dog. 0123456789"
