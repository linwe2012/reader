package com.linleon.reader.feature.reader.text

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.LlmSuggestionResult
import com.linleon.reader.model.TextBookAnalyzer

/**
 * Sheet for configuring Phase 9 automatic library title suggestions, chapter heading detection
 * presets / custom regex with live context preview, Undo/Rescan, and opt-in local LLM review.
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
) {
    val spacing = LocalReaderSpacing.current
    var draft by remember(initialConfig) { mutableStateOf(initialConfig) }
    val preview =
        remember(rawText, format, fallbackFileName, draft) {
            TextBookAnalyzer.preview(rawText, format, fallbackFileName, draft)
        }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = MAX_SHEET_HEIGHT_DP.dp)
                    .padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text("Titles & chapter headings", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Suggest library title", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = draft.suggestTitleEnabled,
                    onCheckedChange = { draft = draft.copy(suggestTitleEnabled = it) },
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!hasManualTitleOverride) {
                        TextButton(onClick = { onApplySuggestedTitle(suggestedTitle) }) {
                            Text("Use title")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Detect chapter headings", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = draft.detectChaptersEnabled,
                    onCheckedChange = { draft = draft.copy(detectChaptersEnabled = it) },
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
                            onClick = { draft = draft.copy(preset = preset) },
                            label = { Text(preset.label) },
                        )
                    }
                }
                if (draft.preset == HeadingPreset.CUSTOM) {
                    OutlinedTextField(
                        value = draft.customRegex,
                        onValueChange = { draft = draft.copy(customRegex = it) },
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
                Text("Optional local model review (on-device)", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = draft.enableLocalLlmSuggestions,
                    onCheckedChange = { draft = draft.copy(enableLocalLlmSuggestions = it) },
                )
            }
            if (draft.enableLocalLlmSuggestions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = { onRunLocalLlm(draft) }) {
                        Text("Check local model")
                    }
                    Text(
                        text = llmResult?.statusMessage ?: "Runs offline only",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                }
                val llmHeadings = llmResult?.suggestedHeadings.orEmpty()
                if (llmHeadings.isNotEmpty()) {
                    for (candidate in llmHeadings) {
                        val accepted = candidate.lineIndex in draft.acceptedLlmHeadingLines
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "LLM: ${candidate.text}",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    draft =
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
                                        }
                                },
                            ) {
                                Text(if (accepted) "Reject" else "Accept")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()
            Text(
                text = "Preview (${preview.headings.size} heading${if (preview.headings.size == 1) "" else "s"})",
                style = MaterialTheme.typography.labelLarge,
            )
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = PREVIEW_HEIGHT_DP.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(preview.headings, key = { "${it.source.name}_${it.lineIndex}" }) { heading ->
                    HeadingPreviewRow(heading)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onUndo, enabled = initialConfig.previousConfigJson != null) {
                        Text("Undo")
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                Button(
                    onClick = { onApplyConfig(draft.copy(updatedAtEpochMs = System.currentTimeMillis())) },
                    enabled = preview.isValid,
                ) {
                    Text("Apply & rescan")
                }
            }
        }
    }
}

@Composable
private fun HeadingPreviewRow(heading: DetectedHeading) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (heading.beforeContext.isNotBlank()) {
            Text(
                text = heading.beforeContext,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "${heading.text}  [${heading.source.name.lowercase()}]",
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (heading.afterContext.isNotBlank()) {
            Text(
                text = heading.afterContext,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val MAX_SHEET_HEIGHT_DP = 560
private const val PREVIEW_HEIGHT_DP = 170
