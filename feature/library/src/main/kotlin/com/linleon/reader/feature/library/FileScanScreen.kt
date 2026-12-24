package com.linleon.reader.feature.library

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.ReaderSettings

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
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ReaderTopBar(
                title = "File scan",
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = callbacks.onBack) {
                            Icon(Lucide.ArrowLeft, contentDescription = "Back")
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

            SectionHeader("Scan starting")
            SwitchSettingRow(
                title = "Autostart",
                subtitle = "Run a fast delta scan automatically on app launch",
                checked = state.settings.scanAutostart,
                onCheckedChange = { enabled ->
                    callbacks.onUpdateSettings { it.copy(scanAutostart = enabled) }
                },
            )
            StatRow("Total documents:", state.totalDocuments.toString())
            StatRow("Total authors:", state.totalAuthors.toString())
            StatRow("Added folders:", state.folders.size.toString())
            StatRow("Background tasks:", state.activeScanTasks.toString())

            Button(
                onClick = callbacks.onStartScan,
                enabled = state.activeScanTasks == 0,
                modifier = Modifier.fillMaxWidth().padding(top = spacing.xs),
            ) {
                Text(if (state.activeScanTasks > 0) "SCANNING…" else "START SCAN")
            }

            Spacer(Modifier.height(spacing.xs))
            HorizontalDivider()

            SectionHeader("Folders")
            // 1. Default Downloads folder
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            val next = !state.settings.scanInDownloads
                            callbacks.onUpdateSettings { it.copy(scanInDownloads = next) }
                        }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Lucide.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text("Downloads", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text =
                            if (state.hasAllFilesAccess) {
                                "Default · fast system scan"
                            } else {
                                "Default · needs All Files Access for full discovery"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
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
                            text = if (folder.lastScannedAtEpochMs != null) "Delta scan enabled" else "Ready to scan",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { callbacks.onRescanFolder(folder) }) {
                        Icon(Lucide.RefreshCw, contentDescription = "Rescan folder")
                    }
                    IconButton(onClick = { callbacks.onRemoveFolder(folder.treeUri) }) {
                        Icon(Lucide.Trash2, contentDescription = "Remove folder")
                    }
                }
            }

            OutlinedButton(
                onClick = callbacks.onAddFolder,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Text("+ Add folder")
            }

            Spacer(Modifier.height(4.dp))
            // 3. Optional full-device scan (prompts for permission only when toggled ON)
            SwitchSettingRow(
                title = "Full-device scan",
                subtitle =
                    if (state.hasAllFilesAccess) {
                        "Fast system index across all device storage"
                    } else {
                        "Scan everywhere on device (prompts for All Files Access)"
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

            SectionHeader("Other settings")
            val exclCount = state.settings.scanExcludedPaths.size + state.settings.scanExcludedPatterns.size
            ClickableSettingRow(
                title = "Scan exclusions",
                subtitle = "Excluded ($exclCount)",
                onClick = { showExclusionsDialog = true },
            )
            val txtMinKb = state.settings.scanMinTxtSizeBytes / BYTES_PER_KB
            val txtStatus =
                when {
                    !state.settings.scanDiscoverTxt -> "Disabled"
                    txtMinKb > 0L -> "Enabled (min $txtMinKb KB)"
                    else -> "Enabled"
                }
            ClickableSettingRow(
                title = "TXT files discovery",
                subtitle = txtStatus,
                onClick = { showTxtDialog = true },
            )
            ClickableSettingRow(
                title = "Formats",
                subtitle =
                    state.settings.scanEnabledFormats.joinToString(", ") {
                        if (it == BookFormat.MARKDOWN) "MD" else it.name
                    },
                onClick = { showFormatsDialog = true },
            )
            SwitchSettingRow(
                title = "Hidden files",
                subtitle = "Show files and folders with names which start with a dot",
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
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 6.dp),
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
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ClickableSettingRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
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
        title = { Text("Scan exclusions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pathInput,
                    onValueChange = { pathInput = it },
                    label = { Text("Exclude folder or file path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = {
                    val clean = pathInput.trim().trimStart('/')
                    if (clean.isNotEmpty()) {
                        draftPaths = draftPaths + clean
                        pathInput = ""
                    }
                }) { Text("Add path") }
                if (draftPaths.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (p in draftPaths) {
                            FilterChip(selected = true, onClick = { draftPaths = draftPaths - p }, label = { Text("× $p") })
                        }
                    }
                }
                OutlinedTextField(
                    value = patternInput,
                    onValueChange = { patternInput = it },
                    label = { Text("Exclude pattern (e.g. *.draft.txt)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = {
                    val clean = patternInput.trim()
                    if (clean.isNotEmpty()) {
                        draftPatterns = draftPatterns + clean
                        patternInput = ""
                    }
                }) { Text("Add pattern") }
                if (draftPatterns.isNotEmpty()) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (pat in draftPatterns) {
                            FilterChip(selected = true, onClick = { draftPatterns = draftPatterns - pat }, label = { Text("× $pat") })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draftPaths, draftPatterns) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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
        title = { Text("TXT files discovery") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwitchSettingRow(
                    title = "Discover .txt files",
                    subtitle = "Manual file import still works when disabled",
                    checked = draftEnabled,
                    onCheckedChange = { draftEnabled = it },
                )
                if (draftEnabled) {
                    OutlinedTextField(
                        value = kbInput,
                        onValueChange = { kbInput = it.filter(Char::isDigit) },
                        label = { Text("Minimum TXT size (KB, optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draftEnabled, (kbInput.toLongOrNull() ?: 0L) * BYTES_PER_KB) }) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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
        title = { Text("Formats") },
        text = {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (fmt in BookFormat.entries) {
                    val active = fmt in draft
                    FilterChip(
                        selected = active,
                        onClick = { draft = if (active) draft - fmt else draft + fmt },
                        label = { Text(if (fmt == BookFormat.MARKDOWN) "MD" else fmt.name) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draft) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val BYTES_PER_KB = 1024L
