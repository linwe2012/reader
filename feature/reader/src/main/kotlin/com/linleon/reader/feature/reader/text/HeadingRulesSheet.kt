package com.linleon.reader.feature.reader.text

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.rememberMaterialQuietChrome
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.localizedSubtitle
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
    currentTitle: String = fallbackFileName,
    aiTitleSuggestion: String? = null,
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
            TextBookAnalyzer.preview(rawText, format, fallbackFileName, draft.copy(suggestTitleEnabled = true))
        }
    val baseChrome = chrome ?: rememberMaterialQuietChrome()
    val aiReady = aiAvailability?.isAvailable == true

    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = baseChrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(24.dp),
        maxHeight = MAX_MODAL_HEIGHT_DP.dp,
        modifier = modifier,
    ) {
        val effectiveChrome = baseChrome.adaptedForQuietGlass()
        val surfaceColor = effectiveChrome.surface
        val inkColor = effectiveChrome.ink
        val mutedColor = effectiveChrome.inkMuted
        val borderColor = effectiveChrome.border
        val dividerColor = effectiveChrome.borderSubtle
        val previewCardColor = effectiveChrome.groupBg
        val accentColor = effectiveChrome.accent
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
                        currentTitle = currentTitle,
                        aiTitleSuggestion = aiTitleSuggestion,
                        hasManualTitleOverride = hasManualTitleOverride,
                        llmResult = llmResult,
                        aiReady = aiReady,
                        aiLabel = aiAvailability?.activeLabel,
                        aiPatternStatus = aiPatternStatus,
                        chrome = effectiveChrome,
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

@Composable
private fun HeadingRulesControls(
    draft: HeadingRuleConfig,
    preview: HeadingPreviewResult,
    currentTitle: String,
    aiTitleSuggestion: String?,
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
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(UiR.string.headings_current_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = inkColor,
            )
            Text(
                text = currentTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = inkColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!aiTitleSuggestion.isNullOrBlank() && aiTitleSuggestion != currentTitle) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = aiTitleSuggestion,
                        style = MaterialTheme.typography.labelMedium,
                        color = mutedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onApplySuggestedTitle(aiTitleSuggestion) }) {
                        Text(stringResource(UiR.string.headings_replace_title), color = accentColor)
                    }
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = dividerColor)
        val extractionEnabled = draft.detectChaptersEnabled && draft.detectionMode != HeadingDetectionMode.OFF
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(UiR.string.headings_detection_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = inkColor,
            )
            QuietSoftSwitch(
                checked = extractionEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        val restoredMode =
                            if (draft.detectionMode == HeadingDetectionMode.OFF) {
                                HeadingDetectionMode.AUTO
                            } else {
                                draft.detectionMode
                            }
                        val nextPreset =
                            if (draft.preset == HeadingPreset.OFF) HeadingPreset.AUTO else draft.preset
                        onDraftChange(
                            draft.copy(
                                detectChaptersEnabled = true,
                                detectionMode = restoredMode,
                                preset = nextPreset,
                            ),
                        )
                    } else {
                        onDraftChange(
                            draft.copy(
                                detectChaptersEnabled = false,
                                detectionMode = HeadingDetectionMode.OFF,
                                preset = HeadingPreset.OFF,
                            ),
                        )
                    }
                },
                chrome = chrome,
            )
        }

        if (extractionEnabled) {
            val primaryModes =
                remember {
                    listOf(
                        HeadingDetectionMode.AUTO,
                        HeadingDetectionMode.HEURISTICS,
                        HeadingDetectionMode.AI_PATTERN,
                    )
                }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (mode in primaryModes) {
                    val selected =
                        draft.detectionMode == mode ||
                            (mode == HeadingDetectionMode.AI_PATTERN && draft.detectionMode == HeadingDetectionMode.AI_FULL)
                    val requiresAi = mode == HeadingDetectionMode.AI_PATTERN
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        modifier =
                            Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(if (selected) cardColor else Color.Transparent)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) accentColor else borderColor.copy(alpha = 0.55f),
                                    shape = shape,
                                ).clickable {
                                    val nextPreset =
                                        if (draft.preset == HeadingPreset.OFF) HeadingPreset.AUTO else draft.preset
                                    onDraftChange(
                                        draft.copy(
                                            detectionMode = mode,
                                            detectChaptersEnabled = true,
                                            enableLocalLlmSuggestions = requiresAi || mode == HeadingDetectionMode.AUTO,
                                            preset = nextPreset,
                                        ),
                                    )
                                }.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    ) {
                        if (requiresAi && aiReady) {
                            Icon(
                                Lucide.Sparkles,
                                contentDescription = null,
                                tint = if (selected) accentColor else mutedColor,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = mode.localizedLabel(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) inkColor else mutedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
            HeadingDetectionMode.AUTO -> {
                val inferredPreset = preview.inferredPreset
                val summary =
                    when {
                        draft.customRegex.isNotBlank() ->
                            aiPatternStatus ?: stringResource(UiR.string.headings_mode_auto_ai_active)
                        aiReady ->
                            stringResource(UiR.string.headings_mode_auto_sub)
                        inferredPreset != null ->
                            stringResource(UiR.string.headings_auto_inferred, inferredPreset.localizedLabel())
                        else ->
                            stringResource(UiR.string.headings_auto_none)
                    }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedColor,
                        modifier = Modifier.weight(1f),
                    )
                    if (aiReady) {
                        OutlinedButton(onClick = onRunAiPattern) {
                            Text(stringResource(UiR.string.headings_find_pattern))
                        }
                    }
                }
            }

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
