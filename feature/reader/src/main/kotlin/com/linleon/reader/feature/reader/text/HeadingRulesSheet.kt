package com.linleon.reader.feature.reader.text

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.LlmSuggestionResult
import com.linleon.reader.model.TextBookAnalyzer

/**
 * Modal window for configuring automatic library title suggestions, chapter heading detection
 * presets / custom regex with live context preview, Undo/Rescan, and opt-in local model review.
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
) {
    var draft by remember(initialConfig) { mutableStateOf(initialConfig) }
    val preview =
        remember(rawText, format, fallbackFileName, draft) {
            TextBookAnalyzer.preview(rawText, format, fallbackFileName, draft)
        }
    val surfaceColor = chrome?.surface ?: MaterialTheme.colorScheme.surface
    val inkColor = chrome?.ink ?: MaterialTheme.colorScheme.onSurface
    val mutedColor = chrome?.inkMuted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val borderColor = chrome?.border ?: MaterialTheme.colorScheme.outlineVariant
    val dividerColor = chrome?.borderSubtle ?: MaterialTheme.colorScheme.outlineVariant
    val previewCardColor = chrome?.groupBg ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val accentColor = chrome?.accent ?: MaterialTheme.colorScheme.primary

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .heightIn(max = MAX_MODAL_HEIGHT_DP.dp),
            shape = RoundedCornerShape(24.dp),
            color = surfaceColor,
            contentColor = inkColor,
            border = BorderStroke(1.dp, borderColor),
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
                        text = "Titles & chapter headings",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = inkColor,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Lucide.X, contentDescription = "Close", tint = mutedColor, modifier = Modifier.size(19.dp))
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
                            inkColor = inkColor,
                            mutedColor = mutedColor,
                            accentColor = accentColor,
                            dividerColor = dividerColor,
                            onDraftChange = { draft = it },
                            onApplySuggestedTitle = onApplySuggestedTitle,
                            onRunLocalLlm = onRunLocalLlm,
                        )
                    }
                    if (preview.headings.isEmpty()) {
                        item(key = "empty_preview") {
                            Text(
                                text = "No headings matched with the current rule.",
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
                            Text("Undo")
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Close", color = mutedColor)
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
                        Text("Apply & rescan")
                    }
                }
            }
        }
    }
}

@Composable
private fun HeadingRulesControls(
    draft: HeadingRuleConfig,
    preview: com.linleon.reader.model.HeadingPreviewResult,
    hasManualTitleOverride: Boolean,
    llmResult: LlmSuggestionResult?,
    inkColor: Color,
    mutedColor: Color,
    accentColor: Color,
    dividerColor: Color,
    onDraftChange: (HeadingRuleConfig) -> Unit,
    onApplySuggestedTitle: (String) -> Unit,
    onRunLocalLlm: (HeadingRuleConfig) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Suggest library title", style = MaterialTheme.typography.bodyMedium, color = inkColor)
            Switch(
                checked = draft.suggestTitleEnabled,
                onCheckedChange = { onDraftChange(draft.copy(suggestTitleEnabled = it)) },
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
                            "Manual title kept ($suggestedTitle)"
                        } else {
                            "Suggested: $suggestedTitle"
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!hasManualTitleOverride) {
                    TextButton(onClick = { onApplySuggestedTitle(suggestedTitle) }) {
                        Text("Use title", color = accentColor)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Detect chapter headings", style = MaterialTheme.typography.bodyMedium, color = inkColor)
            Switch(
                checked = draft.detectChaptersEnabled,
                onCheckedChange = { onDraftChange(draft.copy(detectChaptersEnabled = it)) },
            )
        }

        if (draft.detectChaptersEnabled) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (preset in HeadingPreset.entries) {
                    FilterChip(
                        selected = draft.preset == preset,
                        onClick = { onDraftChange(draft.copy(preset = preset)) },
                        label = { Text(preset.label) },
                    )
                }
            }
            if (draft.preset == HeadingPreset.CUSTOM) {
                OutlinedTextField(
                    value = draft.customRegex,
                    onValueChange = { onDraftChange(draft.copy(customRegex = it)) },
                    label = { Text("Custom regular expression") },
                    isError = !preview.isValid,
                    supportingText = {
                        val err = preview.errorMessage
                        if (!err.isNullOrBlank()) {
                            Text(err, color = MaterialTheme.colorScheme.error)
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Local AI model review (on-device)",
                style = MaterialTheme.typography.bodyMedium,
                color = inkColor,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Switch(
                checked = draft.enableLocalLlmSuggestions,
                onCheckedChange = { onDraftChange(draft.copy(enableLocalLlmSuggestions = it)) },
            )
        }
        if (draft.enableLocalLlmSuggestions) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { onRunLocalLlm(draft) }) {
                    Text("Check local AI model")
                }
                Text(
                    text = llmResult?.statusMessage ?: "Runs offline only",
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
                        text = "AI: ${candidate.text}",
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
                        Text(if (accepted) "Reject" else "Accept", color = accentColor)
                    }
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = dividerColor, modifier = Modifier.padding(top = 4.dp))
        Text(
            text = "Preview (${preview.headings.size} heading${if (preview.headings.size == 1) "" else "s"})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = inkColor,
            modifier = Modifier.padding(top = 2.dp),
        )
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

private const val MAX_MODAL_HEIGHT_DP = 680
