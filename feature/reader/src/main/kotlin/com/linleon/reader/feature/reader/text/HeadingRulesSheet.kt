package com.linleon.reader.feature.reader.text

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.ApplyGlassWindowBlur
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.quietGlassBorderColor
import com.linleon.reader.core.ui.components.quietGlassContainerColor
import com.linleon.reader.core.ui.components.rememberMaterialQuietChrome
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.localizedSubtitle
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.HeadingDetectionMode
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.HeadingPreviewResult
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.LlmSuggestionResult
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiCatalog
import com.linleon.reader.model.TextBookAnalyzer
import com.linleon.reader.core.ui.R as UiR

/**
 * Centered modal window for configuring automatic library title suggestions and 4-mode
 * chapter heading detection (Find patterns with AI, Heuristics, Full AI analysis, Off).
 */
@Composable
fun HeadingRulesSheet(
    rawText: String,
    format: BookFormat,
    fallbackFileName: String,
    initialConfig: HeadingRuleConfig,
    hasManualTitleOverride: Boolean,
    llmResult: LlmSuggestionResult?,
    onApplyConfig: (HeadingRuleConfig) -> Unit,
    onApplySuggestedTitle: (String) -> Unit,
    onUndo: () -> Unit,
    onRunLocalLlm: (HeadingRuleConfig) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    chrome: QuietChromeTokens? = null,
    aiAvailability: LocalAiAvailability? = null,
    aiPatternStatus: String? = null,
    onRunAiPattern: ((HeadingRuleConfig, (String?) -> Unit) -> Unit)? = null,
    onOpenLocalAiSettings: (() -> Unit)? = null,
) {
    var draft by remember(initialConfig) { mutableStateOf(initialConfig) }
    val preview =
        remember(rawText, format, fallbackFileName, draft) {
            TextBookAnalyzer.preview(rawText, format, fallbackFileName, draft)
        }
    val glassEnabled = LocalQuietGlassEnabled.current
    val isDark = chrome?.isDark ?: LocalReaderIsDark.current
    val surfaceColor = chrome?.surface ?: MaterialTheme.colorScheme.surface
    val inkColor = chrome?.ink ?: MaterialTheme.colorScheme.onSurface
    val mutedColor = chrome?.inkMuted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val borderColor = chrome?.border ?: MaterialTheme.colorScheme.outlineVariant
    val dividerColor = chrome?.borderSubtle ?: MaterialTheme.colorScheme.outlineVariant
    val previewCardColor = chrome?.groupBg ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val accentColor = chrome?.accent ?: MaterialTheme.colorScheme.primary
    val aiReady = aiAvailability?.isAvailable == true

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ApplyGlassWindowBlur(enabled = glassEnabled)
        Surface(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .heightIn(max = MAX_MODAL_HEIGHT_DP.dp),
            shape = RoundedCornerShape(24.dp),
            color = quietGlassContainerColor(surfaceColor, isDark = isDark, enabled = glassEnabled),
            contentColor = inkColor,
            border = BorderStroke(1.dp, quietGlassBorderColor(isDark = isDark, fallback = borderColor, enabled = glassEnabled)),
            tonalElevation = 0.dp,
            shadowElevation = 18.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(UiR.string.headings_sheet_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = inkColor,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Lucide.X,
                            contentDescription = stringResource(UiR.string.action_close),
                            tint = mutedColor,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = dividerColor)

                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "controls") {
                        HeadingRulesControls(
                            draft = draft,
                            preview = preview,
                            hasManualTitleOverride = hasManualTitleOverride,
                            llmResult = llmResult,
                            aiReady = aiReady,
                            aiLabel = aiAvailability?.activeLabel,
                            aiPatternStatus = aiPatternStatus,
                            chrome = chrome ?: rememberMaterialQuietChrome(),
                            inkColor = inkColor,
                            mutedColor = mutedColor,
                            accentColor = accentColor,
                            cardColor = previewCardColor,
                            borderColor = borderColor,
                            dividerColor = dividerColor,
                            onDraftChange = { draft = it },
                            onApplySuggestedTitle = onApplySuggestedTitle,
                            onRunLocalLlm = onRunLocalLlm,
                            onRunAiPattern = {
                                onRunAiPattern?.invoke(draft) { suggestedRegex ->
                                    if (!suggestedRegex.isNullOrBlank()) {
                                        draft =
                                            draft.copy(
                                                detectionMode = HeadingDetectionMode.AI_PATTERN,
                                                detectChaptersEnabled = true,
                                                preset = HeadingPreset.CUSTOM,
                                                customRegex = suggestedRegex,
                                            )
                                    }
                                }
                            },
                            onOpenLocalAiSettings = onOpenLocalAiSettings,
                        )
                    }
                    if (draft.detectionMode != HeadingDetectionMode.OFF) {
                        if (preview.headings.isEmpty()) {
                            item(key = "empty_preview") {
                                Text(
                                    text = stringResource(UiR.string.headings_no_match),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = mutedColor,
                                    modifier = Modifier.padding(bottom = 12.dp),
                                )
                            }
                        } else {
                            items(preview.headings, key = { "${it.source.name}_${it.lineIndex}" }) { heading ->
                                HeadingPreviewRow(
                                    heading = heading,
                                    cardColor = previewCardColor,
                                    inkColor = inkColor,
                                    mutedColor = mutedColor,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = dividerColor)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onUndo, enabled = initialConfig.previousConfigJson != null) {
                            Text(stringResource(UiR.string.action_undo))
                        }
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(UiR.string.action_close), color = mutedColor)
                        }
                    }
                    Button(
                        onClick = { onApplyConfig(draft.copy(updatedAtEpochMs = System.currentTimeMillis())) },
                        enabled = preview.isValid,
                        colors =
                            if (chrome != null) {
                                ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = surfaceColor)
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                    ) {
                        Text(stringResource(UiR.string.headings_apply_rescan))
                    }
                }
            }
        }
    }
}

@Composable
private fun HeadingRulesControls(
    draft: HeadingRuleConfig,
    preview: HeadingPreviewResult,
    hasManualTitleOverride: Boolean,
    llmResult: LlmSuggestionResult?,
    aiReady: Boolean,
    aiLabel: String?,
    aiPatternStatus: String?,
    chrome: QuietChromeTokens,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    cardColor: Color,
    borderColor: Color,
    dividerColor: Color,
    onDraftChange: (HeadingRuleConfig) -> Unit,
    onApplySuggestedTitle: (String) -> Unit,
    onRunLocalLlm: (HeadingRuleConfig) -> Unit,
    onRunAiPattern: () -> Unit,
    onOpenLocalAiSettings: (() -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(UiR.string.headings_suggest_title), style = MaterialTheme.typography.bodyMedium, color = inkColor)
            QuietSoftSwitch(
                checked = draft.suggestTitleEnabled,
                onCheckedChange = { onDraftChange(draft.copy(suggestTitleEnabled = it)) },
                chrome = chrome,
            )
        }
        val suggestedTitle = preview.suggestedTitle
        if (draft.suggestTitleEnabled && !suggestedTitle.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text =
                        if (hasManualTitleOverride) {
                            stringResource(UiR.string.headings_manual_title_kept, suggestedTitle)
                        } else {
                            stringResource(UiR.string.headings_suggested_title, suggestedTitle)
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!hasManualTitleOverride) {
                    TextButton(onClick = { onApplySuggestedTitle(suggestedTitle) }) {
                        Text(stringResource(UiR.string.headings_use_title), color = accentColor)
                    }
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = dividerColor)
        Text(
            text = stringResource(UiR.string.headings_detection_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = inkColor,
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (mode in HeadingDetectionMode.entries) {
                val selected = draft.detectionMode == mode
                val requiresAi = mode == HeadingDetectionMode.AI_PATTERN || mode == HeadingDetectionMode.AI_FULL
                val shape = RoundedCornerShape(14.dp)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (selected) cardColor else Color.Transparent)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) accentColor else borderColor.copy(alpha = 0.55f),
                                shape = shape,
                            ).clickable {
                                val nextPreset =
                                    when {
                                        mode == HeadingDetectionMode.OFF -> HeadingPreset.OFF
                                        mode == HeadingDetectionMode.HEURISTICS && draft.preset == HeadingPreset.OFF ->
                                            HeadingPreset.AUTO
                                        else -> draft.preset
                                    }
                                onDraftChange(
                                    draft.copy(
                                        detectionMode = mode,
                                        detectChaptersEnabled = mode != HeadingDetectionMode.OFF,
                                        enableLocalLlmSuggestions = requiresAi,
                                        preset = nextPreset,
                                    ),
                                )
                            }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mode.localizedLabel(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = inkColor,
                        )
                        Text(
                            text =
                                if (requiresAi && !aiReady) {
                                    stringResource(UiR.string.headings_no_ai_installed)
                                } else {
                                    mode.localizedSubtitle()
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = mutedColor,
                        )
                    }
                    if (requiresAi && aiReady) {
                        Icon(
                            Lucide.Sparkles,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (!aiReady && onOpenLocalAiSettings != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = aiLabel ?: stringResource(UiR.string.headings_heuristics_until_ready),
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenLocalAiSettings) {
                    Text(stringResource(UiR.string.headings_local_ai_settings), color = accentColor)
                }
            }
        }

        when (draft.detectionMode) {
            HeadingDetectionMode.AI_PATTERN -> {
                Text(
                    text = stringResource(UiR.string.headings_sample_size),
                    style = MaterialTheme.typography.labelMedium,
                    color = mutedColor,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (chars in LocalAiCatalog.SAMPLE_CHAR_OPTIONS) {
                        val label = stringResource(UiR.string.headings_chars_k, chars / 1_000)
                        QuietChoicePill(
                            label = label,
                            selected = draft.aiSampleChars == chars,
                            chrome = chrome,
                            onClick = { onDraftChange(draft.copy(aiSampleChars = chars)) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onRunAiPattern, enabled = aiReady) {
                        Text(stringResource(UiR.string.headings_find_pattern))
                    }
                    if (!aiPatternStatus.isNullOrBlank()) {
                        Text(
                            text = aiPatternStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = mutedColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                QuietTextInput(
                    value = draft.customRegex,
                    onValueChange = { onDraftChange(draft.copy(customRegex = it, preset = HeadingPreset.CUSTOM)) },
                    label = stringResource(UiR.string.headings_regex_label),
                    isError = !preview.isValid,
                    supportingText = preview.errorMessage,
                    singleLine = true,
                    chrome = chrome,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HeadingDetectionMode.HEURISTICS -> {
                val heuristicPresets = remember { HeadingPreset.entries.filter { it != HeadingPreset.OFF } }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (preset in heuristicPresets) {
                        QuietChoicePill(
                            label = preset.localizedLabel(),
                            selected = draft.preset == preset,
                            chrome = chrome,
                            onClick = {
                                onDraftChange(
                                    draft.copy(
                                        detectChaptersEnabled = true,
                                        preset = preset,
                                    ),
                                )
                            },
                        )
                    }
                }
                if (draft.preset == HeadingPreset.AUTO) {
                    val inferredPreset = preview.inferredPreset
                    Text(
                        text =
                            if (inferredPreset != null) {
                                stringResource(UiR.string.headings_auto_inferred, inferredPreset.localizedLabel())
                            } else {
                                stringResource(UiR.string.headings_auto_none)
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor,
                    )
                }
                if (draft.preset == HeadingPreset.CUSTOM) {
                    QuietTextInput(
                        value = draft.customRegex,
                        onValueChange = { onDraftChange(draft.copy(customRegex = it)) },
                        label = stringResource(UiR.string.headings_custom_regex),
                        isError = !preview.isValid,
                        supportingText = preview.errorMessage,
                        singleLine = true,
                        chrome = chrome,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            HeadingDetectionMode.AI_FULL -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = { onRunLocalLlm(draft) }, enabled = aiReady) {
                        Text(stringResource(UiR.string.headings_run_ai_scan))
                    }
                    Text(
                        text = llmResult?.statusMessage ?: stringResource(UiR.string.headings_runs_offline_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = mutedColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                }
                val llmHeadings = llmResult?.suggestedHeadings.orEmpty()
                for (candidate in llmHeadings) {
                    val accepted = candidate.lineIndex in draft.acceptedLlmHeadingLines
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(UiR.string.headings_ai_prefix, candidate.text),
                            style = MaterialTheme.typography.labelMedium,
                            color = inkColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                onDraftChange(
                                    if (accepted) {
                                        draft.copy(
                                            acceptedLlmHeadingLines = draft.acceptedLlmHeadingLines - candidate.lineIndex,
                                            rejectedLlmHeadingLines = draft.rejectedLlmHeadingLines + candidate.lineIndex,
                                        )
                                    } else {
                                        draft.copy(
                                            acceptedLlmHeadingLines = draft.acceptedLlmHeadingLines + candidate.lineIndex,
                                            rejectedLlmHeadingLines = draft.rejectedLlmHeadingLines - candidate.lineIndex,
                                        )
                                    },
                                )
                            },
                        ) {
                            Text(
                                stringResource(if (accepted) UiR.string.headings_reject else UiR.string.headings_accept),
                                color = accentColor,
                            )
                        }
                    }
                }
            }

            HeadingDetectionMode.OFF -> {
                Text(
                    text = stringResource(UiR.string.headings_turned_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor,
                )
            }
        }

        if (draft.detectionMode != HeadingDetectionMode.OFF) {
            HorizontalDivider(thickness = 1.dp, color = dividerColor, modifier = Modifier.padding(top = 4.dp))
            Text(
                text = stringResource(UiR.string.headings_preview_count, preview.headings.size),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = inkColor,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun HeadingPreviewRow(
    heading: DetectedHeading,
    cardColor: Color,
    inkColor: Color,
    mutedColor: Color,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(cardColor)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (heading.beforeContext.isNotBlank()) {
            Text(
                text = heading.beforeContext,
                style = MaterialTheme.typography.bodySmall,
                color = mutedColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "${heading.text}  [${heading.source.name.lowercase()}]",
            style = MaterialTheme.typography.labelLarge,
            color = inkColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (heading.afterContext.isNotBlank()) {
            Text(
                text = heading.afterContext,
                style = MaterialTheme.typography.bodySmall,
                color = mutedColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val MAX_MODAL_HEIGHT_DP = 700
