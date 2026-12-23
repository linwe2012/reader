package com.linleon.reader.feature.library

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.FolderScanPreview

/** Dialog to configure Phase 10 saved folder scan rules, exclusions, hidden entries, and preview. */
@Composable
fun FolderScanDialog(
    initialConfig: FolderScanConfig,
    savedConfigs: List<FolderScanConfig>,
    preview: FolderScanPreview?,
    onSelectSaved: (FolderScanConfig) -> Unit,
    onPreview: (FolderScanConfig) -> Unit,
    onSaveAndScan: (FolderScanConfig) -> Unit,
    onDeleteConfig: (String) -> Unit,
    onAddFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initialConfig.treeUri, initialConfig.lastScannedAtEpochMs) {
        mutableStateOf(initialConfig)
    }
    var exclusionPathInput by remember { mutableStateOf("") }
    var exclusionPatternInput by remember { mutableStateOf("") }
    var minTxtKbInput by remember(initialConfig.treeUri) {
        mutableStateOf((initialConfig.minTxtSizeBytes / BYTES_PER_KB).takeIf { it > 0L }?.toString().orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Folder scan rules") },
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = DIALOG_MAX_HEIGHT_DP.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (savedConfigs.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (cfg in savedConfigs) {
                            FilterChip(
                                selected = cfg.treeUri == draft.treeUri,
                                onClick = {
                                    draft = cfg
                                    onSelectSaved(cfg)
                                },
                                label = { Text(cfg.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }

                Text(
                    text = draft.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                ToggleRow("Include subfolders", draft.includeSubfolders) {
                    draft = draft.copy(includeSubfolders = it)
                }
                ToggleRow("Discover TXT files", draft.discoverTxt) {
                    draft = draft.copy(discoverTxt = it)
                }
                if (draft.discoverTxt) {
                    OutlinedTextField(
                        value = minTxtKbInput,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit)
                            minTxtKbInput = digits
                            val kb = digits.toLongOrNull() ?: 0L
                            draft = draft.copy(minTxtSizeBytes = kb * BYTES_PER_KB)
                        },
                        label = { Text("Minimum TXT size (KB, optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("Formats", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (format in BookFormat.entries) {
                        val checked = format in draft.enabledFormats
                        FilterChip(
                            selected = checked,
                            onClick = {
                                val next =
                                    if (checked) {
                                        draft.enabledFormats - format
                                    } else {
                                        draft.enabledFormats + format
                                    }
                                draft = draft.copy(enabledFormats = next)
                            },
                            label = { Text(if (format == BookFormat.MARKDOWN) "MD" else format.name) },
                        )
                    }
                }

                ToggleRow("Include hidden files (dot-files)", draft.includeHiddenFiles) {
                    draft = draft.copy(includeHiddenFiles = it)
                }
                ToggleRow("Include hidden folders", draft.includeHiddenFolders) {
                    draft = draft.copy(includeHiddenFolders = it)
                }
                if (preview?.providerMayHideDotEntries != false) {
                    Text(
                        text = "Note: Some Android file providers hide dot-prefixed entries even when enabled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                OutlinedTextField(
                    value = exclusionPathInput,
                    onValueChange = { exclusionPathInput = it },
                    label = { Text("Exclude file or folder path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    onClick = {
                        val clean = exclusionPathInput.trim().trimStart('/')
                        if (clean.isNotEmpty()) {
                            draft = draft.copy(excludedPaths = draft.excludedPaths + clean)
                            exclusionPathInput = ""
                        }
                    },
                ) {
                    Text("Add path exclusion")
                }
                if (draft.excludedPaths.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (path in draft.excludedPaths) {
                            FilterChip(
                                selected = true,
                                onClick = { draft = draft.copy(excludedPaths = draft.excludedPaths - path) },
                                label = { Text("× $path") },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = exclusionPatternInput,
                    onValueChange = { exclusionPatternInput = it },
                    label = { Text("Exclude filename pattern (e.g. *.draft.txt)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    onClick = {
                        val clean = exclusionPatternInput.trim()
                        if (clean.isNotEmpty()) {
                            draft = draft.copy(excludedPatterns = draft.excludedPatterns + clean)
                            exclusionPatternInput = ""
                        }
                    },
                ) {
                    Text("Add pattern exclusion")
                }
                if (draft.excludedPatterns.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (pat in draft.excludedPatterns) {
                            FilterChip(
                                selected = true,
                                onClick = { draft = draft.copy(excludedPatterns = draft.excludedPatterns - pat) },
                                label = { Text("× $pat") },
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onPreview(draft) }) { Text("Preview") }
                    TextButton(onClick = onAddFolder) { Text("Pick folder") }
                    TextButton(onClick = { onDeleteConfig(draft.treeUri) }) { Text("Forget") }
                }

                if (preview != null) {
                    HorizontalDivider()
                    Text(
                        text = "Matched: ${preview.includedCount} · Skipped: ${preview.skippedCount}",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = PREVIEW_LIST_HEIGHT_DP.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(preview.candidates, key = { it.relativePath }) { candidate ->
                            Text(
                                text =
                                    if (candidate.included) {
                                        "✓ ${candidate.relativePath}"
                                    } else {
                                        "– ${candidate.relativePath} (${candidate.skipReason.orEmpty()})"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color =
                                    if (candidate.included) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSaveAndScan(draft) }) { Text("Save & scan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private const val BYTES_PER_KB = 1024L
private const val DIALOG_MAX_HEIGHT_DP = 460
private const val PREVIEW_LIST_HEIGHT_DP = 150
