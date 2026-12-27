package com.linleon.reader.feature.library

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietHsvColorPicker
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverBinding
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverFontStyle
import com.linleon.reader.model.BookCoverFrame
import com.linleon.reader.model.BookCoverMaterial
import com.linleon.reader.model.BookCoverMotif
import com.linleon.reader.model.BookCoverMotifPosition
import com.linleon.reader.model.BookCoverMotifSize
import com.linleon.reader.model.BookCoverMotifTint
import com.linleon.reader.model.BookCoverPattern
import com.linleon.reader.model.BookCoverPatternIntensity
import com.linleon.reader.model.BookCoverPatternPlacement
import com.linleon.reader.model.BookCoverPreset
import com.linleon.reader.model.BookCoverPresets
import com.linleon.reader.model.BookCoverRenderMode
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookCoverTextLayout
import android.graphics.Canvas as AndroidCanvas
import com.linleon.reader.core.ui.R as UiR

/**
 * Full 4-layer book cover customizer styled identically to the app's Quiet/Material chrome.
 * Keeps the three tactile cover materials (`BOOK_CLOTH`, `BINDERY_WEAVE`, `MATTE_BOARD`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookCoverCustomizer(
    book: Book,
    coverStyle: BookCoverStyle,
    activeSwatchColor: Color,
    activeHex: String,
    activeTextHex: String,
    isCustomNonPresetColor: Boolean,
    isCustomNonPresetTextColor: Boolean,
    chrome: QuietChromeTokens,
    onUpdateCoverStyle: (BookCoverStyle) -> Unit,
    onSpineTabSelectedChanged: (Boolean) -> Unit = {},
) {
    var selectedTab by remember(book.id.value) { mutableIntStateOf(0) }
    var showCustomColorPicker by remember(book.id.value) { mutableStateOf(false) }
    var showCustomTextColorPicker by remember(book.id.value) { mutableStateOf(false) }
    var showCustomSpineColorPicker by remember(book.id.value) { mutableStateOf(false) }
    val initialMatchesLegacy = remember(book.id.value) { BookCoverPresets.legacy.any { coverStyle.matchesPreset(it) } }
    var showMorePresets by remember(book.id.value) { mutableStateOf(initialMatchesLegacy) }
    val undoStack = remember(book.id.value) { mutableStateListOf<BookCoverStyle>() }

    fun applyStyle(next: BookCoverStyle) {
        if (next == coverStyle) return
        if (undoStack.size >= 24) undoStack.removeAt(0)
        undoStack.add(coverStyle)
        onUpdateCoverStyle(next)
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        // 5 featured curated presets + collapsible More (12 legacy presets) + Undo/Reset
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.cover_presets_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (undoStack.isNotEmpty()) {
                        Text(
                            text = stringResource(UiR.string.cover_undo_action),
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.accent,
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        val previous = undoStack.removeAt(undoStack.lastIndex)
                                        onUpdateCoverStyle(previous)
                                    }.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (!coverStyle.hasDefaultDesign || coverStyle.sanitizedColorHex != null) {
                        Text(
                            text = stringResource(UiR.string.cover_reset_action),
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.accent,
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        applyStyle(
                                            BookCoverStyle(
                                                renderMode = coverStyle.renderMode,
                                                material = coverStyle.material,
                                            ),
                                        )
                                    }.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text =
                            stringResource(
                                if (showMorePresets) UiR.string.cover_presets_less else UiR.string.cover_presets_more,
                            ),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showMorePresets = !showMorePresets }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            // 5-tile featured preset row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BookCoverPresets.featured.forEach { preset ->
                    val presetStyle =
                        remember(preset) {
                            BookCoverStyle(renderMode = BookCoverRenderMode.GENERATED).applyPreset(preset)
                        }
                    PresetThumbnailCard(
                        book = book,
                        preset = preset,
                        presetStyle = presetStyle,
                        selected = coverStyle.matchesPreset(preset),
                        chrome = chrome,
                        onClick = { applyStyle(coverStyle.applyPreset(preset)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            // Collapsible 12 legacy presets
            AnimatedVisibility(
                visible = showMorePresets,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BookCoverPresets.legacy.forEach { preset ->
                        val presetStyle =
                            remember(preset) {
                                BookCoverStyle(renderMode = BookCoverRenderMode.GENERATED).applyPreset(preset)
                            }
                        PresetThumbnailCard(
                            book = book,
                            preset = preset,
                            presetStyle = presetStyle,
                            selected = coverStyle.matchesPreset(preset),
                            chrome = chrome,
                            onClick = { applyStyle(coverStyle.applyPreset(preset)) },
                            modifier = Modifier.width(64.dp),
                        )
                    }
                }
            }
        }

        QuietUnderlineTabs(
            labels =
                listOf(
                    stringResource(UiR.string.cover_tab_finish),
                    stringResource(UiR.string.cover_tab_typography),
                    stringResource(UiR.string.cover_tab_decoration),
                    stringResource(UiR.string.cover_tab_spine),
                ),
            selectedIndex = selectedTab,
            onSelect = {
                selectedTab = it
                onSpineTabSelectedChanged(it == 3)
            },
            chrome = chrome,
        )

        when (selectedTab) {
            0 ->
                FinishAndColorsTab(
                    coverStyle = coverStyle,
                    activeSwatchColor = activeSwatchColor,
                    activeHex = activeHex,
                    activeTextHex = activeTextHex,
                    isCustomNonPresetColor = isCustomNonPresetColor,
                    isCustomNonPresetTextColor = isCustomNonPresetTextColor,
                    showCustomColorPicker = showCustomColorPicker,
                    showCustomTextColorPicker = showCustomTextColorPicker,
                    onToggleCustomColor = { showCustomColorPicker = !showCustomColorPicker },
                    onHideCustomColor = { showCustomColorPicker = false },
                    onToggleCustomTextColor = { showCustomTextColorPicker = !showCustomTextColorPicker },
                    onHideCustomTextColor = { showCustomTextColorPicker = false },
                    chrome = chrome,
                    onUpdateCoverStyle = ::applyStyle,
                )
            1 -> TextAndRibbonTab(coverStyle = coverStyle, chrome = chrome, onUpdate = ::applyStyle)
            2 ->
                Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                    PatternAndFrameTab(
                        coverStyle = coverStyle,
                        activeSwatchColor = activeSwatchColor,
                        chrome = chrome,
                        onUpdate = ::applyStyle,
                    )
                    MotifTab(
                        coverStyle = coverStyle,
                        activeSwatchColor = activeSwatchColor,
                        activeTextHex = activeTextHex,
                        chrome = chrome,
                        onUpdate = ::applyStyle,
                    )
                }
            else ->
                SpineTab(
                    coverStyle = coverStyle,
                    activeCoverHex = activeHex,
                    showCustomSpineColorPicker = showCustomSpineColorPicker,
                    onToggleCustomSpineColor = { showCustomSpineColorPicker = !showCustomSpineColorPicker },
                    onHideCustomSpineColor = { showCustomSpineColorPicker = false },
                    chrome = chrome,
                    onUpdateCoverStyle = ::applyStyle,
                )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun PresetThumbnailCard(
    book: Book,
    preset: BookCoverPreset,
    presetStyle: BookCoverStyle,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    val bg = QuietReaderPalettes.parseHexColor(preset.defaultColorHex)
    val ink =
        QuietReaderPalettes.parseHexColor(
            preset.defaultTextColorHex ?: BookCoverColorPresets.contrastInkHex(preset.defaultColorHex),
        )
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(if (selected) chrome.card else chrome.groupBg)
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                    shape = shape,
                ).clickable(onClick = onClick)
                .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.68f)
                    .clip(RoundedCornerShape(6.dp)),
        ) {
            ClothboundGeneratedCover(
                book = book,
                bgColor = bg,
                fgColor = ink,
                compact = true,
                material = presetStyle.material,
                coverStyle = presetStyle,
                persistToDisk = false,
            )
        }
        Text(
            text = stringResource(presetLabelRes(preset.id)),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) chrome.ink else chrome.inkMuted,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Suppress("LongParameterList")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FinishAndColorsTab(
    coverStyle: BookCoverStyle,
    activeSwatchColor: Color,
    activeHex: String,
    activeTextHex: String,
    isCustomNonPresetColor: Boolean,
    isCustomNonPresetTextColor: Boolean,
    showCustomColorPicker: Boolean,
    showCustomTextColorPicker: Boolean,
    onToggleCustomColor: () -> Unit,
    onHideCustomColor: () -> Unit,
    onToggleCustomTextColor: () -> Unit,
    onHideCustomTextColor: () -> Unit,
    chrome: QuietChromeTokens,
    onUpdateCoverStyle: (BookCoverStyle) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
        // Existing tactile material selector (kept identical)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.book_detail_material),
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                )
                QuietChoicePill(
                    label =
                        if (coverStyle.materialAuto) {
                            "${stringResource(UiR.string.cover_material_auto)} · " +
                                stringResource(materialLabelRes(coverStyle.resolveMaterial()))
                        } else {
                            stringResource(UiR.string.cover_material_auto)
                        },
                    selected = coverStyle.materialAuto,
                    chrome = chrome,
                    onClick = { onUpdateCoverStyle(coverStyle.copy(materialAuto = !coverStyle.materialAuto)) },
                )
            }
            val materialRows =
                listOf(
                    listOf(
                        BookCoverMaterial.BOOK_CLOTH,
                        BookCoverMaterial.BINDERY_WEAVE,
                        BookCoverMaterial.MATTE_BOARD,
                    ),
                    listOf(
                        BookCoverMaterial.GLOSSY_JACKET,
                        BookCoverMaterial.BURNISHED_LEATHER,
                        BookCoverMaterial.MULBERRY_PAPER,
                    ),
                )
            val resolvedMaterial = coverStyle.resolveMaterial()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                materialRows.forEach { rowItems ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { material ->
                            val selected = resolvedMaterial == material
                            val shape = RoundedCornerShape(12.dp)
                            Column(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clip(shape)
                                        .background(if (selected) chrome.card else chrome.groupBg)
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) chrome.accent else chrome.borderSubtle,
                                            shape = shape,
                                        ).clickable {
                                            onUpdateCoverStyle(
                                                coverStyle.copy(material = material, materialAuto = false),
                                            )
                                        }.padding(7.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                MaterialSwatchPreview(
                                    material = material,
                                    color = activeSwatchColor,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(7.dp)),
                                )
                                Text(
                                    text = stringResource(materialLabelRes(material)),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) chrome.ink else chrome.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            QuietSwitchRow(
                title = stringResource(UiR.string.cover_gold_foil_label),
                subtitle = stringResource(UiR.string.cover_gold_foil_sub),
                checked = coverStyle.goldFoilEnabled,
                onCheckedChange = { enabled -> onUpdateCoverStyle(coverStyle.copy(goldFoilEnabled = enabled)) },
                chrome = chrome,
                fullBleedInCard = false,
            )
        }

        // Physical binding selector
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(UiR.string.cover_binding_label),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookCoverBinding.entries.forEach { binding ->
                    QuietChoicePill(
                        label = stringResource(bindingLabelRes(binding)),
                        selected = coverStyle.binding == binding,
                        chrome = chrome,
                        onClick = { onUpdateCoverStyle(coverStyle.copy(binding = binding)) },
                    )
                }
            }
        }

        // Cover background color swatches
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(UiR.string.book_detail_cover_color),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                QuietChoicePill(
                    label = stringResource(UiR.string.book_detail_color_default),
                    selected = coverStyle.sanitizedColorHex == null && !showCustomColorPicker,
                    chrome = chrome,
                    onClick = {
                        onHideCustomColor()
                        onUpdateCoverStyle(coverStyle.copy(colorHex = null))
                    },
                )
                BookCoverColorPresets.swatches.forEach { hex ->
                    ColorSwatchCircle(
                        hex = hex,
                        selected = coverStyle.sanitizedColorHex.equals(hex, ignoreCase = true),
                        chrome = chrome,
                        onClick = { onUpdateCoverStyle(coverStyle.copy(colorHex = hex)) },
                    )
                }
                QuietChoicePill(
                    label = stringResource(UiR.string.theme_studio_tab_custom),
                    selected = showCustomColorPicker || isCustomNonPresetColor,
                    chrome = chrome,
                    onClick = onToggleCustomColor,
                )
            }
            AnimatedVisibility(
                visible = showCustomColorPicker,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                QuietHsvColorPicker(
                    hexColor = activeHex,
                    chrome = chrome,
                    onColorChange = { nextHex -> onUpdateCoverStyle(coverStyle.copy(colorHex = nextHex)) },
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        // Text / Ink color swatches
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(UiR.string.book_detail_text_color),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                QuietChoicePill(
                    label = stringResource(UiR.string.book_detail_color_default),
                    selected = coverStyle.sanitizedTextColorHex == null && !showCustomTextColorPicker,
                    chrome = chrome,
                    onClick = {
                        onHideCustomTextColor()
                        onUpdateCoverStyle(coverStyle.copy(textColorHex = null))
                    },
                )
                BookCoverColorPresets.textSwatches.forEach { hex ->
                    ColorSwatchCircle(
                        hex = hex,
                        selected = coverStyle.sanitizedTextColorHex.equals(hex, ignoreCase = true),
                        chrome = chrome,
                        onClick = { onUpdateCoverStyle(coverStyle.copy(textColorHex = hex)) },
                    )
                }
                QuietChoicePill(
                    label = stringResource(UiR.string.theme_studio_tab_custom),
                    selected = showCustomTextColorPicker || isCustomNonPresetTextColor,
                    chrome = chrome,
                    onClick = onToggleCustomTextColor,
                )
            }
            AnimatedVisibility(
                visible = showCustomTextColorPicker,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                QuietHsvColorPicker(
                    hexColor = activeTextHex,
                    chrome = chrome,
                    onColorChange = { nextHex -> onUpdateCoverStyle(coverStyle.copy(textColorHex = nextHex)) },
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatternAndFrameTab(
    coverStyle: BookCoverStyle,
    activeSwatchColor: Color,
    chrome: QuietChromeTokens,
    onUpdate: (BookCoverStyle) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(UiR.string.cover_frame_label),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookCoverFrame.entries.forEach { frame ->
                    QuietChoicePill(
                        label = stringResource(frameLabelRes(frame)),
                        selected = coverStyle.frame == frame,
                        chrome = chrome,
                        onClick = { onUpdate(coverStyle.copy(frame = frame)) },
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(UiR.string.cover_pattern_label),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            val patternRows = remember { BookCoverPattern.entries.chunked(4) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                patternRows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { pattern ->
                            PatternSwatchButton(
                                pattern = pattern,
                                bgColor = activeSwatchColor,
                                selected = coverStyle.pattern == pattern,
                                label = stringResource(patternLabelRes(pattern)),
                                chrome = chrome,
                                onClick = { onUpdate(coverStyle.copy(pattern = pattern)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(visible = coverStyle.pattern != BookCoverPattern.NONE) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(UiR.string.cover_pattern_intensity),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BookCoverPatternIntensity.entries.forEach { intensity ->
                            QuietChoicePill(
                                label = stringResource(intensityLabelRes(intensity)),
                                selected = coverStyle.patternIntensity == intensity,
                                chrome = chrome,
                                onClick = { onUpdate(coverStyle.copy(patternIntensity = intensity)) },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(UiR.string.cover_pattern_placement),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BookCoverPatternPlacement.entries.forEach { placement ->
                            QuietChoicePill(
                                label = stringResource(placementLabelRes(placement)),
                                selected = coverStyle.patternPlacement == placement,
                                chrome = chrome,
                                onClick = { onUpdate(coverStyle.copy(patternPlacement = placement)) },
                            )
                        }
                    }
                }
                QuietSwitchRow(
                    title = stringResource(UiR.string.cover_blind_emboss_label),
                    subtitle = stringResource(UiR.string.cover_blind_emboss_sub),
                    checked = coverStyle.blindEmbossPattern,
                    onCheckedChange = { enabled -> onUpdate(coverStyle.copy(blindEmbossPattern = enabled)) },
                    chrome = chrome,
                    fullBleedInCard = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MotifTab(
    coverStyle: BookCoverStyle,
    activeSwatchColor: Color,
    activeTextHex: String,
    chrome: QuietChromeTokens,
    onUpdate: (BookCoverStyle) -> Unit,
) {
    val activeInkColor = remember(activeTextHex) { QuietReaderPalettes.parseHexColor(activeTextHex) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(UiR.string.cover_motif_label),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            val motifRows = remember { BookCoverMotif.entries.chunked(6) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                motifRows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowItems.forEach { motif ->
                            MotifSwatchButton(
                                motif = motif,
                                bgColor = activeSwatchColor,
                                inkColor = activeInkColor,
                                tint = coverStyle.motifTint,
                                selected = coverStyle.motif == motif,
                                label = stringResource(motifLabelRes(motif)),
                                chrome = chrome,
                                onClick = { onUpdate(coverStyle.copy(motif = motif)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(visible = coverStyle.motif != BookCoverMotif.NONE) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(UiR.string.cover_motif_position),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BookCoverMotifPosition.entries.forEach { pos ->
                            QuietChoicePill(
                                label = stringResource(motifPosLabelRes(pos)),
                                selected = coverStyle.motifPosition == pos,
                                chrome = chrome,
                                onClick = { onUpdate(coverStyle.copy(motifPosition = pos)) },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(UiR.string.cover_motif_size),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BookCoverMotifSize.entries.forEach { size ->
                            QuietChoicePill(
                                label = stringResource(motifSizeLabelRes(size)),
                                selected = coverStyle.motifSize == size,
                                chrome = chrome,
                                onClick = { onUpdate(coverStyle.copy(motifSize = size)) },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(UiR.string.cover_motif_tint),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BookCoverMotifTint.entries.forEach { tint ->
                            QuietChoicePill(
                                label = stringResource(motifTintLabelRes(tint)),
                                selected = coverStyle.motifTint == tint,
                                chrome = chrome,
                                onClick = { onUpdate(coverStyle.copy(motifTint = tint)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextAndRibbonTab(
    coverStyle: BookCoverStyle,
    chrome: QuietChromeTokens,
    onUpdate: (BookCoverStyle) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(UiR.string.cover_text_layout_label),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookCoverTextLayout.entries.forEach { layout ->
                    QuietChoicePill(
                        label = stringResource(textLayoutLabelRes(layout)),
                        selected = coverStyle.textLayout == layout,
                        chrome = chrome,
                        onClick = { onUpdate(coverStyle.copy(textLayout = layout)) },
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(UiR.string.cover_font_style_label),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookCoverFontStyle.entries.forEach { font ->
                    QuietChoicePill(
                        label = stringResource(fontStyleLabelRes(font)),
                        selected = coverStyle.fontStyle == font,
                        chrome = chrome,
                        onClick = { onUpdate(coverStyle.copy(fontStyle = font)) },
                    )
                }
            }
        }
        QuietSwitchRow(
            title = stringResource(UiR.string.cover_spot_uv_label),
            subtitle = stringResource(UiR.string.cover_spot_uv_sub),
            checked = coverStyle.spotUvTitle,
            onCheckedChange = { checked -> onUpdate(coverStyle.copy(spotUvTitle = checked)) },
            chrome = chrome,
            fullBleedInCard = false,
        )
        QuietSwitchRow(
            title = stringResource(UiR.string.cover_ribbon_label),
            subtitle = stringResource(UiR.string.cover_ribbon_sub),
            checked = coverStyle.showRibbon,
            onCheckedChange = { checked -> onUpdate(coverStyle.copy(showRibbon = checked)) },
            chrome = chrome,
            fullBleedInCard = false,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpineTab(
    coverStyle: BookCoverStyle,
    activeCoverHex: String,
    showCustomSpineColorPicker: Boolean,
    onToggleCustomSpineColor: () -> Unit,
    onHideCustomSpineColor: () -> Unit,
    chrome: QuietChromeTokens,
    onUpdateCoverStyle: (BookCoverStyle) -> Unit,
) {
    val activeSpineHex = coverStyle.sanitizedSpineColorHex ?: activeCoverHex
    val isCustomNonPresetSpineColor =
        coverStyle.sanitizedSpineColorHex != null &&
            BookCoverColorPresets.swatches.none { it.equals(coverStyle.sanitizedSpineColorHex, ignoreCase = true) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(UiR.string.book_detail_spine_color),
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            QuietChoicePill(
                label = stringResource(UiR.string.book_detail_color_default),
                selected = coverStyle.sanitizedSpineColorHex == null && !showCustomSpineColorPicker,
                chrome = chrome,
                onClick = {
                    onHideCustomSpineColor()
                    onUpdateCoverStyle(coverStyle.copy(spineColorHex = null))
                },
            )
            BookCoverColorPresets.swatches.forEach { hex ->
                ColorSwatchCircle(
                    hex = hex,
                    selected = coverStyle.sanitizedSpineColorHex.equals(hex, ignoreCase = true),
                    chrome = chrome,
                    onClick = { onUpdateCoverStyle(coverStyle.copy(spineColorHex = hex)) },
                )
            }
            QuietChoicePill(
                label = stringResource(UiR.string.theme_studio_tab_custom),
                selected = showCustomSpineColorPicker || isCustomNonPresetSpineColor,
                chrome = chrome,
                onClick = onToggleCustomSpineColor,
            )
        }
        AnimatedVisibility(
            visible = showCustomSpineColorPicker,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            QuietHsvColorPicker(
                hexColor = activeSpineHex,
                chrome = chrome,
                onColorChange = { nextHex -> onUpdateCoverStyle(coverStyle.copy(spineColorHex = nextHex)) },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun PatternSwatchButton(
    pattern: BookCoverPattern,
    bgColor: Color,
    selected: Boolean,
    label: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val isLightBg = bgColor.luminance() >= 0.45f
    val density = LocalDensity.current.density
    val previewBitmap =
        remember(pattern, bgColor, isLightBg, density) {
            if (pattern == BookCoverPattern.NONE) {
                null
            } else {
                val w = (76f * density).toInt().coerceIn(96, 256)
                val h = (48f * density).toInt().coerceIn(64, 160)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = AndroidCanvas(bmp)
                canvas.drawColor(bgColor.toArgb())
                BookCoverPatternsAndMotifs.drawPattern(
                    canvas = canvas,
                    width = w.toFloat(),
                    height = h.toFloat(),
                    pattern = pattern,
                    intensity = BookCoverPatternIntensity.BOLD,
                    placement = BookCoverPatternPlacement.FULL,
                    isLightBg = isLightBg,
                    scaleFactor = (density * 0.42f).coerceIn(0.6f, 1.35f),
                )
                bmp.asImageBitmap()
            }
        }
    Box(
        modifier =
            modifier
                .height(48.dp)
                .clip(shape)
                .background(if (pattern == BookCoverPattern.NONE) chrome.groupBg else bgColor)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                    shape = shape,
                ).clickable(onClick = onClick)
                .semantics {
                    this.contentDescription = label
                    this.role = Role.Button
                    this.selected = selected
                },
        contentAlignment = Alignment.Center,
    ) {
        if (previewBitmap != null) {
            Image(
                bitmap = previewBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Lucide.Ban,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun MotifSwatchButton(
    motif: BookCoverMotif,
    bgColor: Color,
    inkColor: Color,
    tint: BookCoverMotifTint,
    selected: Boolean,
    label: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val isLightBg = bgColor.luminance() >= 0.45f
    val inkArgb = inkColor.toArgb()
    Box(
        modifier =
            modifier
                .height(52.dp)
                .clip(shape)
                .background(if (motif == BookCoverMotif.NONE) chrome.groupBg else bgColor)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                    shape = shape,
                ).clickable(onClick = onClick)
                .semantics {
                    this.contentDescription = label
                    this.role = Role.Button
                    this.selected = selected
                },
        contentAlignment = Alignment.Center,
    ) {
        if (motif == BookCoverMotif.NONE) {
            Icon(
                imageVector = Lucide.Ban,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                val drawSize = minOf(size.width, size.height) * 0.96f
                drawIntoCanvas { canvas ->
                    BookCoverPatternsAndMotifs.drawMotif(
                        canvas = canvas.nativeCanvas,
                        motif = motif,
                        centerX = size.width * 0.5f,
                        centerY = size.height * 0.5f,
                        sizePx = drawSize,
                        primaryColor = inkArgb,
                        accentColor = inkArgb,
                        isLightBg = isLightBg,
                        tint = tint,
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchCircle(
    hex: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val swatchColor = QuietReaderPalettes.parseHexColor(hex)
    val checkColor = QuietReaderPalettes.parseHexColor(BookCoverColorPresets.contrastInkHex(hex))
    Box(
        modifier =
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(swatchColor)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.border,
                    shape = CircleShape,
                ).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Lucide.Check,
                contentDescription = null,
                tint = checkColor,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun presetLabelRes(id: String): Int =
    when (id) {
        "oxblood" -> UiR.string.cover_preset_oxblood
        "midnight" -> UiR.string.cover_preset_midnight
        "field_notes" -> UiR.string.cover_preset_field_notes
        "ink_wash" -> UiR.string.cover_preset_ink_wash
        "signal" -> UiR.string.cover_preset_signal
        "kingdom" -> UiR.string.cover_preset_kingdom
        "memoir" -> UiR.string.cover_preset_memoir
        "modern" -> UiR.string.cover_preset_modern
        "ornate" -> UiR.string.cover_preset_ornate
        "ancient" -> UiR.string.cover_preset_ancient
        "linen" -> UiR.string.cover_preset_linen
        "leather" -> UiR.string.cover_preset_leather
        "triband" -> UiR.string.cover_preset_triband
        "bauhaus" -> UiR.string.cover_preset_bauhaus
        "obi" -> UiR.string.cover_preset_obi
        "editorial" -> UiR.string.cover_preset_editorial
        else -> UiR.string.cover_preset_glass
    }

private fun bindingLabelRes(binding: BookCoverBinding): Int =
    when (binding) {
        BookCoverBinding.FLAT -> UiR.string.cover_binding_flat
        BookCoverBinding.HARDCOVER -> UiR.string.cover_binding_hardcover
        BookCoverBinding.STITCHED -> UiR.string.cover_binding_stitched
    }

private fun frameLabelRes(frame: BookCoverFrame): Int =
    when (frame) {
        BookCoverFrame.CLEAN -> UiR.string.cover_frame_clean
        BookCoverFrame.ACCENT_BAR -> UiR.string.cover_frame_accent_bar
        BookCoverFrame.ORNATE -> UiR.string.cover_frame_ornate
        BookCoverFrame.LINEN -> UiR.string.cover_frame_linen
        BookCoverFrame.LEATHER -> UiR.string.cover_frame_leather
        BookCoverFrame.TRIBAND -> UiR.string.cover_frame_triband
        BookCoverFrame.BAUHAUS -> UiR.string.cover_frame_bauhaus
        BookCoverFrame.GLASS -> UiR.string.cover_frame_glass
        BookCoverFrame.HAIRLINE -> UiR.string.cover_frame_hairline
        BookCoverFrame.RULE_ACCENT -> UiR.string.cover_frame_rule_accent
        BookCoverFrame.RISING_SUN -> UiR.string.cover_frame_rising_sun
    }

private fun patternLabelRes(pattern: BookCoverPattern): Int =
    when (pattern) {
        BookCoverPattern.NONE -> UiR.string.cover_none
        BookCoverPattern.SEIGAIHA -> UiR.string.cover_pattern_seigaiha
        BookCoverPattern.ART_DECO -> UiR.string.cover_pattern_art_deco
        BookCoverPattern.CLOUD -> UiR.string.cover_pattern_cloud
        BookCoverPattern.BOTANICAL -> UiR.string.cover_pattern_botanical
        BookCoverPattern.FRETWORK -> UiR.string.cover_pattern_fretwork
        BookCoverPattern.CELESTIAL -> UiR.string.cover_pattern_celestial
        BookCoverPattern.HERRINGBONE -> UiR.string.cover_pattern_herringbone
    }

private fun intensityLabelRes(intensity: BookCoverPatternIntensity): Int =
    when (intensity) {
        BookCoverPatternIntensity.SUBTLE -> UiR.string.cover_intensity_subtle
        BookCoverPatternIntensity.BALANCED -> UiR.string.cover_intensity_balanced
        BookCoverPatternIntensity.BOLD -> UiR.string.cover_intensity_bold
    }

private fun placementLabelRes(placement: BookCoverPatternPlacement): Int =
    when (placement) {
        BookCoverPatternPlacement.FULL -> UiR.string.cover_placement_full
        BookCoverPatternPlacement.BORDER -> UiR.string.cover_placement_border
        BookCoverPatternPlacement.BAND -> UiR.string.cover_placement_band
    }

private fun motifLabelRes(motif: BookCoverMotif): Int =
    when (motif) {
        BookCoverMotif.NONE -> UiR.string.cover_none
        BookCoverMotif.FLORAL -> UiR.string.cover_motif_floral
        BookCoverMotif.PENCIL_PEAK -> UiR.string.cover_motif_pencil_peak
        BookCoverMotif.CRIMSON_SUN -> UiR.string.cover_motif_crimson_sun
        BookCoverMotif.QUILL -> UiR.string.cover_motif_quill
        BookCoverMotif.MOON_STARS -> UiR.string.cover_motif_moon_stars
        BookCoverMotif.BAMBOO -> UiR.string.cover_motif_bamboo
        BookCoverMotif.SHANSHUI -> UiR.string.cover_motif_shanshui
        BookCoverMotif.COMPASS -> UiR.string.cover_motif_compass
        BookCoverMotif.OPEN_BOOK -> UiR.string.cover_motif_open_book
        BookCoverMotif.ARCH_LAMP -> UiR.string.cover_motif_arch_lamp
        BookCoverMotif.CRANE -> UiR.string.cover_motif_crane
        BookCoverMotif.EIGHT_POINT_STAR -> UiR.string.cover_motif_eight_point_star
    }

private fun motifPosLabelRes(pos: BookCoverMotifPosition): Int =
    when (pos) {
        BookCoverMotifPosition.TOP -> UiR.string.cover_pos_top
        BookCoverMotifPosition.CENTER -> UiR.string.cover_pos_center
        BookCoverMotifPosition.BOTTOM -> UiR.string.cover_pos_bottom
    }

private fun motifSizeLabelRes(size: BookCoverMotifSize): Int =
    when (size) {
        BookCoverMotifSize.SMALL -> UiR.string.cover_size_small
        BookCoverMotifSize.MEDIUM -> UiR.string.cover_size_medium
        BookCoverMotifSize.LARGE -> UiR.string.cover_size_large
    }

private fun motifTintLabelRes(tint: BookCoverMotifTint): Int =
    when (tint) {
        BookCoverMotifTint.AUTO -> UiR.string.cover_tint_auto
        BookCoverMotifTint.GOLD -> UiR.string.cover_tint_gold
        BookCoverMotifTint.DUOTONE -> UiR.string.cover_tint_duotone
    }

private fun textLayoutLabelRes(layout: BookCoverTextLayout): Int =
    when (layout) {
        BookCoverTextLayout.CLASSIC -> UiR.string.cover_layout_classic
        BookCoverTextLayout.CENTERED -> UiR.string.cover_layout_centered
        BookCoverTextLayout.TOP_SPLIT -> UiR.string.cover_layout_top_split
        BookCoverTextLayout.VERTICAL_SLIP -> UiR.string.cover_layout_vertical_slip
        BookCoverTextLayout.PLAQUE -> UiR.string.cover_layout_plaque
        BookCoverTextLayout.EDITORIAL -> UiR.string.cover_layout_editorial
        BookCoverTextLayout.OBI -> UiR.string.cover_layout_obi
    }

private fun materialLabelRes(material: BookCoverMaterial): Int =
    when (material) {
        BookCoverMaterial.BOOK_CLOTH -> UiR.string.book_detail_material_cloth
        BookCoverMaterial.BINDERY_WEAVE -> UiR.string.book_detail_material_weave
        BookCoverMaterial.MATTE_BOARD -> UiR.string.book_detail_material_board
        BookCoverMaterial.GLOSSY_JACKET -> UiR.string.cover_material_glossy
        BookCoverMaterial.BURNISHED_LEATHER -> UiR.string.cover_material_leather
        BookCoverMaterial.MULBERRY_PAPER -> UiR.string.cover_material_mulberry
    }

private fun fontStyleLabelRes(font: BookCoverFontStyle): Int =
    when (font) {
        BookCoverFontStyle.AUTO -> UiR.string.cover_font_auto
        BookCoverFontStyle.SERIF -> UiR.string.cover_font_serif
        BookCoverFontStyle.SANS -> UiR.string.cover_font_sans
    }
