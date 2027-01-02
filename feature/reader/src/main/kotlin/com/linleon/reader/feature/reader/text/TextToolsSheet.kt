package com.linleon.reader.feature.reader.text

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Heading
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.CharsetCandidate
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TextReplacementEngine
import com.linleon.reader.model.TextReplacementPresets
import com.linleon.reader.model.TextReplacementRule
import java.util.UUID
import com.linleon.reader.core.ui.R as UiR

@Composable
internal fun TextToolsSheet(
    settings: ReaderSettings,
    bookId: String?,
    isTextBook: Boolean,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenHeadingRules: () -> Unit,
    onDismiss: () -> Unit,
    onOpenTxtSettings: () -> Unit = {},
    detectedCharsetName: String? = null,
    encodingCandidates: List<CharsetCandidate> = emptyList(),
    onLoadEncodingCandidates: () -> Unit = {},
    onSelectCharsetOverride: (String?) -> Unit = {},
    initialNewRulePattern: String? = null,
    onConsumeInitialNewRulePattern: () -> Unit = {},
) {
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val dialogMaxHeight =
        with(LocalDensity.current) {
            (windowHeightPx.toDp() * 0.86f).coerceIn(420.dp, 760.dp)
        }
    var editingRule by remember { mutableStateOf<TextReplacementRule?>(null) }
    var isCreatingNewRule by remember { mutableStateOf(false) }
    var showEncodingPicker by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(initialNewRulePattern) {
        val pattern = initialNewRulePattern?.trim().orEmpty()
        if (pattern.isNotEmpty()) {
            isCreatingNewRule = true
            editingRule =
                TextReplacementRule(
                    id = "custom_${UUID.randomUUID().toString().take(8)}",
                    name = "",
                    pattern = pattern,
                    replacement = "",
                    isRegex = false,
                    ignoreCase = false,
                    enabled = true,
                    bookId = bookId,
                )
            onConsumeInitialNewRulePattern()
        }
    }

    val presetIds = remember { TextReplacementPresets.all.map { it.id }.toSet() }
    val existingRulesById = remember(settings.textReplacementRules) { settings.textReplacementRules.associateBy { it.id } }
    val customRules =
        remember(settings.textReplacementRules, bookId) {
            settings.textReplacementRules.filter { rule ->
                rule.id !in presetIds && (rule.bookId == null || rule.bookId == bookId)
            }
        }

    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(24.dp),
        maxHeight = dialogMaxHeight,
    ) {
        val adaptedChrome = chrome.adaptedForQuietGlass()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = dialogMaxHeight)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.reader_text_tools_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = adaptedChrome.ink,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        Lucide.X,
                        contentDescription = stringResource(UiR.string.action_close),
                        tint = adaptedChrome.inkMuted,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. Chinese Script conversion
                QuietGroupCard(
                    chrome = adaptedChrome,
                    horizontalPadding = 12.dp,
                    verticalPadding = 12.dp,
                    itemSpacing = 8.dp,
                ) {
                    Text(
                        text = stringResource(UiR.string.reader_text_tools_script_section),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = adaptedChrome.ink,
                    )
                    Text(
                        text = stringResource(UiR.string.reader_text_tools_script_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = adaptedChrome.inkMuted,
                    )
                    val scriptModes = ChineseScriptMode.entries
                    QuietSegmentedControl(
                        items = scriptModes.map { it.shortLabel },
                        selectedIndex = scriptModes.indexOf(settings.chineseScriptMode).coerceAtLeast(0),
                        onSelect = { idx ->
                            onUpdateSettings { it.copy(chineseScriptMode = scriptModes[idx]) }
                        },
                        chrome = adaptedChrome,
                        fillWidth = true,
                        verticalPadding = 7.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // 2. Text purification & replacement rules
                QuietGroupCard(
                    chrome = adaptedChrome,
                    horizontalPadding = 12.dp,
                    verticalPadding = 12.dp,
                    itemSpacing = 8.dp,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(UiR.string.reader_text_tools_replace_section),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = adaptedChrome.ink,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                isCreatingNewRule = true
                                editingRule =
                                    TextReplacementRule(
                                        id = "custom_${UUID.randomUUID().toString().take(8)}",
                                        name = "",
                                        pattern = "",
                                        replacement = "",
                                        isRegex = false,
                                        ignoreCase = false,
                                        enabled = true,
                                        bookId = bookId,
                                    )
                            },
                        ) {
                            Icon(
                                Lucide.Plus,
                                contentDescription = null,
                                tint = adaptedChrome.accent,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.size(4.dp))
                            Text(
                                text = stringResource(UiR.string.reader_text_tools_add_rule),
                                color = adaptedChrome.accent,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Text(
                        text = stringResource(UiR.string.reader_text_tools_replace_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = adaptedChrome.inkMuted,
                    )

                    Text(
                        text = stringResource(UiR.string.reader_text_tools_presets_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = adaptedChrome.inkMuted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    TextReplacementPresets.all.forEach { preset ->
                        val active = existingRulesById[preset.id]?.enabled == true
                        QuietSwitchRow(
                            title = presetLocalizedTitle(preset.id),
                            checked = active,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { current ->
                                    val filtered = current.textReplacementRules.filterNot { it.id == preset.id }
                                    val updated =
                                        if (enabled) {
                                            listOf(preset.copy(enabled = true)) + filtered
                                        } else {
                                            filtered
                                        }
                                    current.copy(textReplacementRules = updated)
                                }
                            },
                            chrome = adaptedChrome,
                            fullBleedInCard = false,
                        )
                    }

                    QuietHairlineDivider(adaptedChrome)

                    Text(
                        text = stringResource(UiR.string.reader_text_tools_custom_rules_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = adaptedChrome.inkMuted,
                    )
                    if (customRules.isEmpty()) {
                        Text(
                            text = stringResource(UiR.string.reader_text_tools_custom_rules_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = adaptedChrome.inkMuted,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else {
                        customRules.forEach { rule ->
                            CustomReplacementRuleRow(
                                rule = rule,
                                chrome = adaptedChrome,
                                onToggle = { enabled ->
                                    onUpdateSettings { current ->
                                        current.copy(
                                            textReplacementRules =
                                                current.textReplacementRules.map { existing ->
                                                    if (existing.id == rule.id) existing.copy(enabled = enabled) else existing
                                                },
                                        )
                                    }
                                },
                                onEdit = {
                                    isCreatingNewRule = false
                                    editingRule = rule
                                },
                                onDelete = {
                                    onUpdateSettings { current ->
                                        current.copy(
                                            textReplacementRules =
                                                current.textReplacementRules.filterNot { it.id == rule.id },
                                        )
                                    }
                                },
                            )
                        }
                    }
                }

                // 3. Chapter headings & TXT formatting / encoding (TXT / Markdown books)
                if (isTextBook) {
                    val activeOverride = bookId?.let { settings.txtCharsetOverrideFor(it) }
                    QuietGroupCard(
                        chrome = adaptedChrome,
                        horizontalPadding = 12.dp,
                        verticalPadding = 10.dp,
                        itemSpacing = 8.dp,
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onDismiss()
                                        onOpenHeadingRules()
                                    }.padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Lucide.Heading,
                                contentDescription = null,
                                tint = adaptedChrome.accent,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.reader_text_tools_headings_section),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = adaptedChrome.ink,
                                )
                                Text(
                                    text = stringResource(UiR.string.reader_text_tools_headings_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = adaptedChrome.inkMuted,
                                )
                            }
                            Icon(
                                Lucide.ChevronRight,
                                contentDescription = null,
                                tint = adaptedChrome.inkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        QuietHairlineDivider(adaptedChrome)

                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onDismiss()
                                        onOpenTxtSettings()
                                    }.padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Lucide.FileText,
                                contentDescription = null,
                                tint = adaptedChrome.accent,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.txt_settings_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = adaptedChrome.ink,
                                )
                                Text(
                                    text = stringResource(UiR.string.txt_settings_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = adaptedChrome.inkMuted,
                                )
                            }
                            Icon(
                                Lucide.ChevronRight,
                                contentDescription = null,
                                tint = adaptedChrome.inkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        QuietHairlineDivider(adaptedChrome)

                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        val next = !showEncodingPicker
                                        showEncodingPicker = next
                                        if (next && encodingCandidates.isEmpty()) {
                                            onLoadEncodingCandidates()
                                        }
                                    }.padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Lucide.Languages,
                                contentDescription = null,
                                tint = adaptedChrome.accent,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.txt_encoding_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = adaptedChrome.ink,
                                )
                                val encodingLabel =
                                    activeOverride
                                        ?: detectedCharsetName?.let { "$it · ${stringResource(UiR.string.txt_encoding_auto_detected)}" }
                                        ?: stringResource(UiR.string.txt_encoding_auto_detected)
                                Text(
                                    text = encodingLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = adaptedChrome.inkMuted,
                                )
                            }
                            Icon(
                                if (showEncodingPicker) Lucide.ChevronDown else Lucide.ChevronRight,
                                contentDescription = null,
                                tint = adaptedChrome.inkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        if (showEncodingPicker) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (activeOverride != null) {
                                    TextButton(
                                        onClick = { onSelectCharsetOverride(null) },
                                        modifier = Modifier.align(Alignment.End),
                                    ) {
                                        Text(
                                            text = stringResource(UiR.string.txt_encoding_use_auto),
                                            color = adaptedChrome.accent,
                                        )
                                    }
                                }
                                encodingCandidates.forEachIndexed { idx, candidate ->
                                    val selected =
                                        if (activeOverride != null) {
                                            activeOverride.equals(candidate.charsetName, ignoreCase = true)
                                        } else {
                                            detectedCharsetName?.equals(candidate.charsetName, ignoreCase = true) == true
                                        }
                                    Column(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (selected) {
                                                        adaptedChrome.accent.copy(alpha = 0.14f)
                                                    } else {
                                                        adaptedChrome.ink.copy(alpha = 0.04f)
                                                    },
                                                ).clickable { onSelectCharsetOverride(candidate.charsetName) }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = candidate.charsetName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) adaptedChrome.accent else adaptedChrome.ink,
                                            )
                                            if (idx == 0) {
                                                Text(
                                                    text = stringResource(UiR.string.txt_encoding_recommended),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = adaptedChrome.accent,
                                                )
                                            }
                                            if (detectedCharsetName?.equals(candidate.charsetName, ignoreCase = true) == true) {
                                                Text(
                                                    text = stringResource(UiR.string.txt_encoding_auto_detected),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = adaptedChrome.inkMuted,
                                                )
                                            }
                                        }
                                        if (candidate.preview.isNotBlank()) {
                                            Text(
                                                text = candidate.preview,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = adaptedChrome.inkMuted,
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
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(UiR.string.action_done),
                        color = adaptedChrome.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    editingRule?.let { draft ->
        TextReplacementRuleEditorDialog(
            initialRule = draft,
            isNew = isCreatingNewRule,
            currentBookId = bookId,
            chrome = chrome,
            onDismiss = { editingRule = null },
            onSave = { savedRule ->
                onUpdateSettings { current ->
                    val exists = current.textReplacementRules.any { it.id == savedRule.id }
                    val updated =
                        if (exists) {
                            current.textReplacementRules.map { if (it.id == savedRule.id) savedRule else it }
                        } else {
                            current.textReplacementRules + savedRule
                        }
                    current.copy(textReplacementRules = updated)
                }
                editingRule = null
            },
        )
    }
}

@Composable
private fun presetLocalizedTitle(presetId: String): String =
    when (presetId) {
        TextReplacementPresets.ID_PS_NOTES -> stringResource(UiR.string.reader_text_tools_preset_ps_notes)
        TextReplacementPresets.ID_VOTE_BEGGING -> stringResource(UiR.string.reader_text_tools_preset_vote_begging)
        TextReplacementPresets.ID_SITE_WATERMARKS -> stringResource(UiR.string.reader_text_tools_preset_site_watermarks)
        TextReplacementPresets.ID_EXTRA_BLANK_LINES -> stringResource(UiR.string.reader_text_tools_preset_extra_blank_lines)
        else -> presetId
    }

@Composable
private fun CustomReplacementRuleRow(
    rule: TextReplacementRule,
    chrome: QuietChromeTokens,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onEdit)
                .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = rule.name.ifBlank { rule.pattern },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (rule.enabled) chrome.ink else chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val preview =
                if (rule.replacement.isEmpty()) {
                    rule.pattern
                } else {
                    "${rule.pattern} → ${rule.replacement}"
                }
            Text(
                text = preview,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RuleMetaChip(
                    label =
                        stringResource(
                            if (rule.bookId == null) {
                                UiR.string.reader_text_tools_scope_global
                            } else {
                                UiR.string.reader_text_tools_scope_book
                            },
                        ),
                    chrome = chrome,
                )
                RuleMetaChip(
                    label =
                        stringResource(
                            if (rule.isRegex) {
                                UiR.string.reader_text_tools_badge_regex
                            } else {
                                UiR.string.reader_text_tools_badge_literal
                            },
                        ),
                    chrome = chrome,
                )
            }
        }
        IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
            Icon(
                Lucide.Pencil,
                contentDescription = stringResource(UiR.string.reader_text_tools_edit_rule),
                tint = chrome.inkMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(
                Lucide.Trash2,
                contentDescription = stringResource(UiR.string.action_remove),
                tint = chrome.inkMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        QuietSoftSwitch(
            checked = rule.enabled,
            onCheckedChange = onToggle,
            chrome = chrome,
        )
    }
}

@Composable
private fun RuleMetaChip(
    label: String,
    chrome: QuietChromeTokens,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(chrome.groupBg.copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = chrome.inkMuted,
        )
    }
}

@Composable
private fun TextReplacementRuleEditorDialog(
    initialRule: TextReplacementRule,
    isNew: Boolean,
    currentBookId: String?,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onSave: (TextReplacementRule) -> Unit,
) {
    var name by remember(initialRule.id) { mutableStateOf(initialRule.name) }
    var pattern by remember(initialRule.id) { mutableStateOf(initialRule.pattern) }
    var replacement by remember(initialRule.id) { mutableStateOf(initialRule.replacement) }
    var isRegex by remember(initialRule.id) { mutableStateOf(initialRule.isRegex) }
    var ignoreCase by remember(initialRule.id) { mutableStateOf(initialRule.ignoreCase) }
    var scopeToThisBook by remember(initialRule.id) { mutableStateOf(initialRule.bookId != null && currentBookId != null) }

    val regexError =
        remember(pattern, isRegex) {
            if (isRegex && pattern.isNotEmpty()) TextReplacementEngine.validateRegex(pattern) else null
        }
    val canSave = pattern.isNotEmpty() && regexError == null

    QuietAlertDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        title = {
            Text(
                text =
                    stringResource(
                        if (isNew) UiR.string.reader_text_tools_add_rule else UiR.string.reader_text_tools_edit_rule,
                    ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
            )
        },
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuietTextInput(
                    value = name,
                    onValueChange = { name = it },
                    label = stringResource(UiR.string.reader_text_tools_rule_name_label),
                    placeholder = stringResource(UiR.string.reader_text_tools_rule_name_hint),
                    chrome = chrome,
                )
                QuietTextInput(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = stringResource(UiR.string.reader_text_tools_rule_pattern_label),
                    placeholder = stringResource(UiR.string.reader_text_tools_rule_pattern_hint),
                    supportingText = regexError,
                    isError = regexError != null,
                    chrome = chrome,
                )
                QuietTextInput(
                    value = replacement,
                    onValueChange = { replacement = it },
                    label = stringResource(UiR.string.reader_text_tools_rule_replacement_label),
                    placeholder = stringResource(UiR.string.reader_text_tools_rule_replacement_hint),
                    chrome = chrome,
                )
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_text_tools_rule_regex),
                    checked = isRegex,
                    onCheckedChange = { isRegex = it },
                    chrome = chrome,
                    fullBleedInCard = false,
                )
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_text_tools_rule_ignore_case),
                    checked = ignoreCase,
                    onCheckedChange = { ignoreCase = it },
                    chrome = chrome,
                    fullBleedInCard = false,
                )
                if (currentBookId != null) {
                    Text(
                        text = stringResource(UiR.string.reader_text_tools_rule_scope_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                    QuietSegmentedControl(
                        items =
                            listOf(
                                stringResource(UiR.string.reader_text_tools_scope_global),
                                stringResource(UiR.string.reader_text_tools_scope_book),
                            ),
                        selectedIndex = if (scopeToThisBook) 1 else 0,
                        onSelect = { idx -> scopeToThisBook = idx == 1 },
                        chrome = chrome,
                        fillWidth = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    val trimmedName = name.trim().ifEmpty { pattern.take(24) }
                    onSave(
                        initialRule.copy(
                            name = trimmedName,
                            pattern = pattern,
                            replacement = replacement,
                            isRegex = isRegex,
                            ignoreCase = ignoreCase,
                            bookId = if (scopeToThisBook) currentBookId else null,
                        ),
                    )
                },
            ) {
                Text(
                    text = stringResource(UiR.string.action_save),
                    color = if (canSave) chrome.accent else chrome.inkMuted,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
    )
}
