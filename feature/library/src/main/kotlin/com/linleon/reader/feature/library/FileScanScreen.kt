package com.linleon.reader.feature.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.core.ui.R as UiR

/** UI state rendered by the full-screen File Scan management screen. */
data class FileScanUiState(
    val settings: ReaderSettings = ReaderSettings(),
    val folders: List<FolderScanConfig> = emptyList(),
    val totalDocuments: Int = 0,
    val totalAuthors: Int = 0,
    val activeScanTasks: Int = 0,
    val hasAllFilesAccess: Boolean = false,
    val statusMessage: String? = null,
)

/** Callbacks from FileScanScreen to the host navigation / ViewModel layer. */
data class FileScanScreenCallbacks(
    val onBack: () -> Unit,
    val onStartScan: () -> Unit,
    val onAddFolder: () -> Unit,
    val onRescanFolder: (FolderScanConfig) -> Unit,
    val onRemoveFolder: (String) -> Unit,
    val onRequestAllFilesAccess: () -> Unit,
    val onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    val onDismissStatus: () -> Unit,
)

/**
 * Clean full-screen File Scan page:
 * - Downloads is enabled by default.
 * - Users can add any number of extra folders for fast delta scanning.
 * - Optional full-device scan uses fast system MediaStore index (prompts for permission only when toggled ON).
 */
@Composable
fun FileScanScreen(
    state: FileScanUiState,
    callbacks: FileScanScreenCallbacks,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showExclusionsDialog by remember { mutableStateOf(false) }
    var showTxtDialog by remember { mutableStateOf(false) }
    var showFormatsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        callbacks.onDismissStatus()
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { QuietSnackbarHost(snackbarHostState) },
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.library_file_scan),
                onTitleClick = if (showBackButton) callbacks.onBack else null,
                navigationIcon = {
                    if (showBackButton) {
                        ReaderBackButton(onClick = callbacks.onBack) {
                            Icon(Lucide.ArrowLeft, contentDescription = stringResource(UiR.string.action_back))
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            if (state.activeScanTasks > 0) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            SectionHeader(stringResource(UiR.string.scan_starting))
            SwitchSettingRow(
                title = stringResource(UiR.string.scan_autostart),
                subtitle = stringResource(UiR.string.scan_autostart_sub),
                checked = state.settings.scanAutostart,
                onCheckedChange = { enabled ->
                    callbacks.onUpdateSettings { it.copy(scanAutostart = enabled) }
                },
            )
            StatRow(stringResource(UiR.string.scan_total_documents), state.totalDocuments.toString())
            StatRow(stringResource(UiR.string.scan_total_authors), state.totalAuthors.toString())
            StatRow(stringResource(UiR.string.scan_added_folders), state.folders.size.toString())
            StatRow(stringResource(UiR.string.scan_background_tasks), state.activeScanTasks.toString())

            Button(
                onClick = callbacks.onStartScan,
                enabled = state.activeScanTasks == 0,
                modifier = Modifier.fillMaxWidth().padding(top = spacing.xs),
            ) {
                Text(
                    if (state.activeScanTasks > 0) {
                        stringResource(UiR.string.scan_scanning_cta)
                    } else {
                        stringResource(UiR.string.scan_start_cta)
                    },
                )
            }

            Spacer(Modifier.height(spacing.xs))
            HorizontalDivider()

            SectionHeader(stringResource(UiR.string.scan_folders))
            // 1. Default Downloads folder
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .quietPressHighlight(
                            pressedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                            onClick = {
                                val next = !state.settings.scanInDownloads
                                callbacks.onUpdateSettings { it.copy(scanInDownloads = next) }
                            },
                            bleedHorizontal = 8.dp,
                        ).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Lucide.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(stringResource(UiR.string.scan_downloads), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text =
                            if (state.hasAllFilesAccess) {
                                stringResource(UiR.string.scan_default_fast)
                            } else {
                                stringResource(UiR.string.scan_default_needs_access)
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                QuietSoftSwitch(
                    checked = state.settings.scanInDownloads,
                    onCheckedChange = { enabled ->
                        callbacks.onUpdateSettings { it.copy(scanInDownloads = enabled) }
                        if (enabled && !state.hasAllFilesAccess) {
                            callbacks.onRequestAllFilesAccess()
                        }
                    },
                )
            }

            // 2. User-added custom folders
            for (folder in state.folders) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Lucide.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    ) {
                        Text(
                            text = folder.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text =
                                if (folder.lastScannedAtEpochMs != null) {
                                    stringResource(UiR.string.scan_delta_enabled)
                                } else {
                                    stringResource(UiR.string.scan_ready)
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { callbacks.onRescanFolder(folder) }) {
                        Icon(Lucide.RefreshCw, contentDescription = stringResource(UiR.string.scan_rescan_folder))
                    }
                    IconButton(onClick = { callbacks.onRemoveFolder(folder.treeUri) }) {
                        Icon(Lucide.Trash2, contentDescription = stringResource(UiR.string.scan_remove_folder))
                    }
                }
            }

            OutlinedButton(
                onClick = callbacks.onAddFolder,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Text(stringResource(UiR.string.scan_add_folder))
            }

            Spacer(Modifier.height(4.dp))
            // 3. Optional full-device scan (prompts for permission only when toggled ON)
            SwitchSettingRow(
                title = stringResource(UiR.string.scan_full_device),
                subtitle =
                    if (state.hasAllFilesAccess) {
                        stringResource(UiR.string.scan_full_device_fast_sub)
                    } else {
                        stringResource(UiR.string.scan_full_device_prompt_sub)
                    },
                checked = state.settings.scanEverywhereOnDevice,
                onCheckedChange = { enabled ->
                    callbacks.onUpdateSettings { it.copy(scanEverywhereOnDevice = enabled) }
                    if (enabled && !state.hasAllFilesAccess) {
                        callbacks.onRequestAllFilesAccess()
                    }
                },
            )

            Spacer(Modifier.height(spacing.xs))
            HorizontalDivider()

            SectionHeader(stringResource(UiR.string.scan_other_settings))
            val exclCount = state.settings.scanExcludedPaths.size + state.settings.scanExcludedPatterns.size
            ClickableSettingRow(
                title = stringResource(UiR.string.scan_exclusions),
                subtitle = stringResource(UiR.string.scan_excluded_count, exclCount),
                onClick = { showExclusionsDialog = true },
            )
            val txtMinKb = state.settings.scanMinTxtSizeBytes / BYTES_PER_KB
            val txtStatus =
                when {
                    !state.settings.scanDiscoverTxt -> stringResource(UiR.string.label_disabled)
                    txtMinKb > 0L -> stringResource(UiR.string.scan_txt_enabled_min, txtMinKb)
                    else -> stringResource(UiR.string.label_enabled)
                }
            ClickableSettingRow(
                title = stringResource(UiR.string.scan_txt_discovery),
                subtitle = txtStatus,
                onClick = { showTxtDialog = true },
            )
            ClickableSettingRow(
                title = stringResource(UiR.string.label_formats),
                subtitle =
                    state.settings.scanEnabledFormats.joinToString(", ") {
                        if (it == BookFormat.MARKDOWN) "MD" else it.name
                    },
                onClick = { showFormatsDialog = true },
            )
            SwitchSettingRow(
                title = stringResource(UiR.string.scan_hidden_files),
                subtitle = stringResource(UiR.string.scan_hidden_files_sub),
                checked = state.settings.scanIncludeHidden,
                onCheckedChange = { enabled ->
                    callbacks.onUpdateSettings { it.copy(scanIncludeHidden = enabled) }
                },
            )
            Spacer(Modifier.height(spacing.lg))
        }
    }

    if (showExclusionsDialog) {
        ExclusionsEditorDialog(
            paths = state.settings.scanExcludedPaths,
            patterns = state.settings.scanExcludedPatterns,
            onSave = { nextPaths, nextPatterns ->
                callbacks.onUpdateSettings {
                    it.copy(scanExcludedPaths = nextPaths, scanExcludedPatterns = nextPatterns)
                }
                showExclusionsDialog = false
            },
            onDismiss = { showExclusionsDialog = false },
        )
    }

    if (showTxtDialog) {
        TxtDiscoveryDialog(
            enabled = state.settings.scanDiscoverTxt,
            minBytes = state.settings.scanMinTxtSizeBytes,
            onSave = { enabled, minBytes ->
                callbacks.onUpdateSettings { it.copy(scanDiscoverTxt = enabled, scanMinTxtSizeBytes = minBytes) }
                showTxtDialog = false
            },
            onDismiss = { showTxtDialog = false },
        )
    }

    if (showFormatsDialog) {
        FormatsDialog(
            selected = state.settings.scanEnabledFormats,
            onSave = { nextFormats ->
                callbacks.onUpdateSettings { it.copy(scanEnabledFormats = nextFormats.ifEmpty { BookFormat.entries.toSet() }) }
                showFormatsDialog = false
            },
            onDismiss = { showFormatsDialog = false },
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun StatRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
        Text(text = value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietPressHighlight(
                    pressedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    onClick = { onCheckedChange(!checked) },
                    bleedHorizontal = 8.dp,
                ).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        QuietSoftSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ClickableSettingRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietPressHighlight(
                    pressedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    onClick = onClick,
                    bleedHorizontal = 8.dp,
                ).padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExclusionsEditorDialog(
    paths: Set<String>,
    patterns: List<String>,
    onSave: (Set<String>, List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var draftPaths by remember(paths) { mutableStateOf(paths) }
    var draftPatterns by remember(patterns) { mutableStateOf(patterns) }
    var pathInput by remember { mutableStateOf("") }
    var patternInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.scan_exclusions)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietTextInput(
                    value = pathInput,
                    onValueChange = { pathInput = it },
                    label = stringResource(UiR.string.scan_exclude_path_label),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = {
                    val clean = pathInput.trim().trimStart('/')
                    if (clean.isNotEmpty()) {
                        draftPaths = draftPaths + clean
                        pathInput = ""
                    }
                }) { Text(stringResource(UiR.string.scan_add_path)) }
                if (draftPaths.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (p in draftPaths) {
                            QuietChoicePill(label = "× $p", selected = true, onClick = { draftPaths = draftPaths - p })
                        }
                    }
                }
                QuietTextInput(
                    value = patternInput,
                    onValueChange = { patternInput = it },
                    label = stringResource(UiR.string.scan_exclude_pattern_label),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = {
                    val clean = patternInput.trim()
                    if (clean.isNotEmpty()) {
                        draftPatterns = draftPatterns + clean
                        patternInput = ""
                    }
                }) { Text(stringResource(UiR.string.scan_add_pattern)) }
                if (draftPatterns.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (pat in draftPatterns) {
                            QuietChoicePill(label = "× $pat", selected = true, onClick = { draftPatterns = draftPatterns - pat })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draftPaths, draftPatterns) }) { Text(stringResource(UiR.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) } },
    )
}

@Composable
private fun TxtDiscoveryDialog(
    enabled: Boolean,
    minBytes: Long,
    onSave: (Boolean, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var draftEnabled by remember(enabled) { mutableStateOf(enabled) }
    var kbInput by remember(minBytes) { mutableStateOf((minBytes / BYTES_PER_KB).takeIf { it > 0L }?.toString().orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.scan_txt_discovery)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwitchSettingRow(
                    title = stringResource(UiR.string.scan_discover_txt),
                    subtitle = stringResource(UiR.string.scan_discover_txt_sub),
                    checked = draftEnabled,
                    onCheckedChange = { draftEnabled = it },
                )
                if (draftEnabled) {
                    QuietTextInput(
                        value = kbInput,
                        onValueChange = { kbInput = it.filter(Char::isDigit) },
                        label = stringResource(UiR.string.scan_min_txt_kb),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draftEnabled, (kbInput.toLongOrNull() ?: 0L) * BYTES_PER_KB) }) {
                Text(stringResource(UiR.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) } },
    )
}

@Composable
private fun FormatsDialog(
    selected: Set<BookFormat>,
    onSave: (Set<BookFormat>) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(selected) { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.label_formats)) },
        text = {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (fmt in BookFormat.entries) {
                    val active = fmt in draft
                    QuietChoicePill(
                        label = if (fmt == BookFormat.MARKDOWN) "MD" else fmt.name,
                        selected = active,
                        onClick = { draft = if (active) draft - fmt else draft + fmt },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draft) }) { Text(stringResource(UiR.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) } },
    )
}

private const val BYTES_PER_KB = 1024L
