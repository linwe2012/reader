package com.linleon.reader.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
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
                    1 -> FontTabContent(settings, isFixedLayout, onUpdateSettings, onPickCustomFont)
                    2 -> LayoutTabContent(settings, isFixedLayout, onUpdateSettings)
                    else -> NavigationTabContent(settings, onUpdateSettings)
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
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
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
    val builtInFonts = listOf("System Serif", "System Sans", "Literata", "Monospace")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        for (family in builtInFonts) {
            FilterChip(
                selected = settings.customFontId == null && settings.fontFamily == family,
                onClick = {
                    onUpdateSettings {
                        it.copy(fontFamily = family, customFontId = null, publisherStyles = false)
                    }
                },
                label = { Text(family) },
            )
        }
    }
    if (settings.customFonts.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            for (font in settings.customFonts) {
                FilterChip(
                    selected = settings.customFontId == font.id,
                    onClick = {
                        onUpdateSettings {
                            it.copy(fontFamily = font.displayName, customFontId = font.id, publisherStyles = false)
                        }
                    },
                    label = { Text(font.displayName) },
                )
            }
        }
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
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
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

private const val SHEET_ALPHA = 0.94f
private const val SHEET_BODY_HEIGHT_DP = 280
private const val PERCENT_SCALE = 100f
private const val DEFAULT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHTNESS = 0.05f
private const val WEIGHT_STEP = 100
