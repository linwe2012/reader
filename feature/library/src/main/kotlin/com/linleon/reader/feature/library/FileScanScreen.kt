package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.LocalFloatingBottomBarClearance
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ScanPhase
import com.linleon.reader.model.ScanProgress
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/** UI state rendered by the full-screen File Scan management screen. */
data class FileScanUiState(
    val settings: ReaderSettings = ReaderSettings(),
    val folders: List<FolderScanConfig> = emptyList(),
    val totalDocuments: Int = 0,
    val totalAuthors: Int = 0,
    val activeScanTasks: Int = 0,
    val scanProgress: ScanProgress? = null,
    val hasAllFilesAccess: Boolean = false,
    val statusMessage: String? = null,
    val scanFeedback: ScanFeedback? = null,
)

/** Callbacks from FileScanScreen to the host navigation / ViewModel layer. */
data class FileScanScreenCallbacks(
    val onBack: () -> Unit,
    val onStartScan: () -> Unit,
    val onCancelScan: () -> Unit = {},
    val onAddFolder: () -> Unit,
    val onRescanFolder: (FolderScanConfig) -> Unit,
    val onToggleFolderEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val onRemoveFolder: (String) -> Unit,
    val onRequestAllFilesAccess: () -> Unit,
    val onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    val onDismissStatus: () -> Unit,
)

/**
 * Quiet Reader File Scan screen:
 * - Library scan overview with compact stats, primary scan action, and autostart toggle.
 * - Explicit All Files Access provisioning card & approval dialog when permission is missing,
 *   greying out system-wide sources (Downloads, Full-device scan) while keeping custom SAF folders active.
 * - Clean grouped filter and discovery rules.
 */
@Composable
fun FileScanScreen(
    state: FileScanUiState,
    callbacks: FileScanScreenCallbacks,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
    showTopBar: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
    val snackbarHostState = remember { SnackbarHostState() }
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    var showExclusionsDialog by remember { mutableStateOf(false) }
    var showTxtDialog by remember { mutableStateOf(false) }
    var showFormatsDialog by remember { mutableStateOf(false) }
    var showPermissionDialog by remember { mutableStateOf(false) }

    val scanMessage = scanFeedbackText(state.scanFeedback)
    LaunchedEffect(state.statusMessage, scanMessage) {
        val msg = scanMessage ?: state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        callbacks.onDismissStatus()
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (showTopBar) ScaffoldDefaults.contentWindowInsets else WindowInsets(0),
        snackbarHost = { QuietSnackbarHost(snackbarHostState) },
        topBar = {
            if (showTopBar) {
                ReaderTopBar(
                    title = stringResource(UiR.string.library_file_scan),
                    onTitleClick = if (showBackButton) callbacks.onBack else null,
                    navigationIcon = {
                        if (showBackButton) {
                            ReaderBackButton(onClick = callbacks.onBack) {
                                Icon(
                                    Lucide.ArrowLeft,
                                    contentDescription = stringResource(UiR.string.action_back),
                                    tint = chrome.ink,
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        val floatingBarClearance = LocalFloatingBottomBarClearance.current
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = spacing.md,
                        top = spacing.xs,
                        end = spacing.md,
                        bottom = spacing.xs + floatingBarClearance,
                    ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FileScanOverviewCard(
                state = state,
                chrome = chrome,
                onScanNow = {
                    if (!state.hasAllFilesAccess && state.folders.isEmpty()) {
                        showPermissionDialog = true
                    } else {
                        callbacks.onStartScan()
                    }
                },
                onCancelScan = callbacks.onCancelScan,
                onToggleAutostart = { enabled ->
                    callbacks.onUpdateSettings { it.copy(scanAutostart = enabled) }
                },
            )

            if (!state.hasAllFilesAccess) {
                AllFilesPermissionCard(
                    chrome = chrome,
                    onRequestAccess = { showPermissionDialog = true },
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.scan_section_sources), chrome)
            ScanSourcesCard(
                state = state,
                chrome = chrome,
                onToggleDownloads = { enabled ->
                    callbacks.onUpdateSettings { it.copy(scanInDownloads = enabled) }
                },
                onToggleFullDevice = { enabled ->
                    callbacks.onUpdateSettings { it.copy(scanEverywhereOnDevice = enabled) }
                },
                onPromptPermission = { showPermissionDialog = true },
            )

            SettingsSectionLabel(stringResource(UiR.string.scan_section_custom_folders), chrome)
            CustomFoldersCard(
                folders = state.folders,
                chrome = chrome,
                onAddFolder = callbacks.onAddFolder,
                onRescanFolder = callbacks.onRescanFolder,
                onToggleFolderEnabled = callbacks.onToggleFolderEnabled,
                onRemoveFolder = callbacks.onRemoveFolder,
            )

            SettingsSectionLabel(stringResource(UiR.string.scan_section_filters), chrome)
            ScanFiltersCard(
                settings = state.settings,
                chrome = chrome,
                onOpenFormats = { showFormatsDialog = true },
                onOpenTxt = { showTxtDialog = true },
                onOpenExclusions = { showExclusionsDialog = true },
                onToggleHidden = { enabled ->
                    callbacks.onUpdateSettings { it.copy(scanIncludeHidden = enabled) }
                },
            )

            Spacer(Modifier.height(spacing.lg))
        }
    }

    if (showPermissionDialog) {
        AllFilesPermissionDialog(
            chrome = chrome,
            onConfirm = {
                showPermissionDialog = false
                callbacks.onRequestAllFilesAccess()
            },
            onDismiss = { showPermissionDialog = false },
        )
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
            chrome = chrome,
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
                callbacks.onUpdateSettings {
                    it.copy(scanEnabledFormats = nextFormats.ifEmpty { BookFormat.entries.toSet() })
                }
                showFormatsDialog = false
            },
            onDismiss = { showFormatsDialog = false },
        )
    }
}

@Composable
private fun FileScanOverviewCard(
    state: FileScanUiState,
    chrome: QuietChromeTokens,
    onScanNow: () -> Unit,
    onCancelScan: () -> Unit,
    onToggleAutostart: (Boolean) -> Unit,
) {
    val isScanning = state.activeScanTasks > 0
    val badgeBg =
        when {
            isScanning || state.hasAllFilesAccess -> chrome.accentSoft
            else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        }
    val badgeInk =
        when {
            isScanning || state.hasAllFilesAccess -> chrome.accent
            else -> MaterialTheme.colorScheme.error
        }
    val badgeText =
        when {
            isScanning -> stringResource(UiR.string.scan_scanning_label)
            state.hasAllFilesAccess -> stringResource(UiR.string.scan_access_granted_badge)
            else -> stringResource(UiR.string.scan_access_limited_badge)
        }

    QuietGroupCard(chrome = chrome) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(UiR.string.scan_overview_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
            )
            Box(
                modifier =
                    Modifier
                        .clip(CircleShape)
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = badgeText,
                    color = badgeInk,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FileScanStatTile(
                value = state.totalDocuments.toString(),
                label = stringResource(UiR.string.scan_stat_books),
                chrome = chrome,
                modifier = Modifier.weight(1f),
            )
            FileScanStatTile(
                value = state.totalAuthors.toString(),
                label = stringResource(UiR.string.scan_stat_authors),
                chrome = chrome,
                modifier = Modifier.weight(1f),
            )
            FileScanStatTile(
                value = state.folders.size.toString(),
                label = stringResource(UiR.string.scan_stat_folders),
                chrome = chrome,
                modifier = Modifier.weight(1f),
            )
        }

        if (isScanning) {
            ScanProgressPanel(progress = state.scanProgress, chrome = chrome)
        }

        Button(
            onClick = if (isScanning) onCancelScan else onScanNow,
            shape = RoundedCornerShape(12.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = if (isScanning) chrome.card else chrome.accent,
                    contentColor = if (isScanning) chrome.ink else Color.White,
                ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
        ) {
            if (!isScanning) {
                Icon(
                    Lucide.RefreshCw,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text =
                    if (isScanning) {
                        stringResource(UiR.string.scan_cancel_cta)
                    } else {
                        stringResource(UiR.string.scan_now_cta)
                    },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }

        QuietHairlineDivider(chrome)

        QuietSwitchRow(
            title = stringResource(UiR.string.scan_autostart),
            subtitle = stringResource(UiR.string.scan_autostart_sub),
            checked = state.settings.scanAutostart,
            onCheckedChange = onToggleAutostart,
            chrome = chrome,
        )
    }
}

@Composable
private fun ScanProgressPanel(
    progress: ScanProgress?,
    chrome: QuietChromeTokens,
) {
    val phaseLabel =
        when (progress?.phase) {
            ScanPhase.IMPORTING -> stringResource(UiR.string.scan_phase_importing)
            ScanPhase.HYDRATING -> stringResource(UiR.string.scan_phase_hydrating)
            else -> stringResource(UiR.string.scan_phase_discovering)
        }
    val headerLeft =
        if (!progress?.sourceName.isNullOrBlank()) {
            "$phaseLabel · ${progress.sourceName}"
        } else {
            phaseLabel
        }
    val fraction = progress?.fraction
    val headerRight =
        when {
            fraction != null -> "${progress.processedCount}/${progress.totalCount} (${(fraction * PERCENT_SCALE).roundToInt()}%)"
            progress != null && progress.discoveredCount > 0 ->
                stringResource(UiR.string.scan_discovered_count, progress.discoveredCount)
            else -> ""
        }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = headerLeft,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            if (headerRight.isNotEmpty()) {
                Text(
                    text = headerRight,
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.accent,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = chrome.accent,
                trackColor = chrome.borderSubtle,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = chrome.accent,
                trackColor = chrome.borderSubtle,
            )
        }
        val detailParts =
            buildList {
                if (progress != null && (progress.importedCount > 0 || progress.updatedCount > 0 || progress.skippedCount > 0)) {
                    add(
                        stringResource(
                            UiR.string.scan_progress_counts,
                            progress.importedCount,
                            progress.updatedCount,
                            progress.skippedCount,
                        ),
                    )
                }
                if (!progress?.currentFileName.isNullOrBlank()) {
                    add(progress.currentFileName)
                }
            }
        if (detailParts.isNotEmpty()) {
            Text(
                text = detailParts.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AllFilesPermissionCard(
    chrome: QuietChromeTokens,
    onRequestAccess: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val errorColor = MaterialTheme.colorScheme.error
    val containerTint = MaterialTheme.colorScheme.errorContainer.copy(alpha = if (chrome.isDark) 0.24f else 0.32f)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(containerTint)
                .border(1.dp, errorColor.copy(alpha = 0.22f), shape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(errorColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Lucide.CircleAlert,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = errorColor,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.scan_permission_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                )
                Text(
                    text = stringResource(UiR.string.scan_permission_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
        }
        Button(
            onClick = onRequestAccess,
            shape = RoundedCornerShape(10.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = chrome.accent,
                    contentColor = Color.White,
                ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp),
        ) {
            Text(
                text = stringResource(UiR.string.scan_permission_grant_cta),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ScanSourcesCard(
    state: FileScanUiState,
    chrome: QuietChromeTokens,
    onToggleDownloads: (Boolean) -> Unit,
    onToggleFullDevice: (Boolean) -> Unit,
    onPromptPermission: () -> Unit,
) {
    val granted = state.hasAllFilesAccess
    QuietGroupCard(chrome = chrome) {
        ScanSourceSwitchRow(
            icon = Lucide.Download,
            title = stringResource(UiR.string.scan_downloads),
            subtitle =
                if (granted) {
                    stringResource(UiR.string.scan_default_fast)
                } else {
                    stringResource(UiR.string.scan_requires_all_files_sub)
                },
            checked = granted && state.settings.scanInDownloads,
            enabled = granted,
            chrome = chrome,
            onCheckedChange = onToggleDownloads,
            onDisabledClick = onPromptPermission,
        )
        QuietHairlineDivider(chrome)
        ScanSourceSwitchRow(
            icon = Lucide.FolderOpen,
            title = stringResource(UiR.string.scan_full_device),
            subtitle =
                if (granted) {
                    stringResource(UiR.string.scan_full_device_fast_sub)
                } else {
                    stringResource(UiR.string.scan_requires_all_files_sub)
                },
            checked = granted && state.settings.scanEverywhereOnDevice,
            enabled = granted,
            chrome = chrome,
            onCheckedChange = onToggleFullDevice,
            onDisabledClick = onPromptPermission,
        )
    }
}

@Composable
private fun ScanSourceSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    chrome: QuietChromeTokens,
    onCheckedChange: (Boolean) -> Unit,
    onDisabledClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietCardRowHighlight(
                    chrome = chrome,
                    onClick = {
                        if (enabled) {
                            onCheckedChange(!checked)
                        } else {
                            onDisabledClick()
                        }
                    },
                ).padding(vertical = 2.dp)
                .alpha(if (enabled) 1f else DISABLED_OPTION_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconBadge(icon, chrome)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        QuietSoftSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            chrome = chrome,
            enabled = enabled,
        )
    }
}

@Composable
private fun CustomFoldersCard(
    folders: List<FolderScanConfig>,
    chrome: QuietChromeTokens,
    onAddFolder: () -> Unit,
    onRescanFolder: (FolderScanConfig) -> Unit,
    onToggleFolderEnabled: (String, Boolean) -> Unit,
    onRemoveFolder: (String) -> Unit,
) {
    QuietGroupCard(chrome = chrome) {
        if (folders.isEmpty()) {
            Text(
                text = stringResource(UiR.string.scan_custom_folders_empty),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        } else {
            folders.forEachIndexed { index, folder ->
                if (index > 0) {
                    QuietHairlineDivider(chrome)
                }
                CustomFolderRow(
                    folder = folder,
                    chrome = chrome,
                    onToggleEnabled = { enabled -> onToggleFolderEnabled(folder.treeUri, enabled) },
                    onRescan = { onRescanFolder(folder) },
                    onRemove = { onRemoveFolder(folder.treeUri) },
                )
            }
        }
        QuietHairlineDivider(chrome)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .quietCardRowHighlight(
                        chrome = chrome,
                        onClick = onAddFolder,
                    ).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(chrome.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Lucide.FolderPlus,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = chrome.accent,
                )
            }
            Text(
                text = stringResource(UiR.string.scan_add_folder),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.accent,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

@Composable
private fun CustomFolderRow(
    folder: FolderScanConfig,
    chrome: QuietChromeTokens,
    onToggleEnabled: (Boolean) -> Unit,
    onRescan: () -> Unit,
    onRemove: () -> Unit,
) {
    val enabled = folder.isEnabled
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietCardRowHighlight(
                    chrome = chrome,
                    onClick = { onToggleEnabled(!enabled) },
                ).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).alpha(if (enabled) 1f else DISABLED_OPTION_ALPHA),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIconBadge(Lucide.Folder, chrome)
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = folder.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        when {
                            !enabled -> stringResource(UiR.string.label_disabled)
                            folder.lastScannedAtEpochMs != null -> stringResource(UiR.string.scan_delta_enabled)
                            else -> stringResource(UiR.string.scan_ready)
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            IconButton(
                onClick = onRescan,
                enabled = enabled,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    Lucide.RefreshCw,
                    contentDescription = stringResource(UiR.string.scan_rescan_folder),
                    modifier = Modifier.size(16.dp),
                    tint = chrome.inkMuted.copy(alpha = if (enabled) 1f else DISABLED_OPTION_ALPHA),
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    Lucide.Trash2,
                    contentDescription = stringResource(UiR.string.scan_remove_folder),
                    modifier = Modifier.size(16.dp),
                    tint = chrome.inkMuted,
                )
            }
            Spacer(Modifier.width(4.dp))
            QuietSoftSwitch(
                checked = enabled,
                onCheckedChange = onToggleEnabled,
                chrome = chrome,
            )
        }
    }
}

@Composable
private fun ScanFiltersCard(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onOpenFormats: () -> Unit,
    onOpenTxt: () -> Unit,
    onOpenExclusions: () -> Unit,
    onToggleHidden: (Boolean) -> Unit,
) {
    val exclCount = settings.scanExcludedPaths.size + settings.scanExcludedPatterns.size
    val txtMinKb = settings.scanMinTxtSizeBytes / BYTES_PER_KB
    val txtStatus =
        when {
            !settings.scanDiscoverTxt -> stringResource(UiR.string.label_disabled)
            txtMinKb > 0L -> stringResource(UiR.string.scan_txt_enabled_min, txtMinKb)
            else -> stringResource(UiR.string.label_enabled)
        }
    val formatsSummary =
        settings.scanEnabledFormats.joinToString(", ") {
            if (it == BookFormat.MARKDOWN) "MD" else it.name
        }

    QuietGroupCard(chrome = chrome) {
        QuietSettingsNavRow(
            icon = Lucide.List,
            title = stringResource(UiR.string.label_formats),
            subtitle = formatsSummary,
            chrome = chrome,
            onClick = onOpenFormats,
        )
        QuietHairlineDivider(chrome)
        QuietSettingsNavRow(
            icon = Lucide.FilePlus,
            title = stringResource(UiR.string.scan_txt_discovery),
            subtitle = txtStatus,
            chrome = chrome,
            onClick = onOpenTxt,
        )
        QuietHairlineDivider(chrome)
        QuietSettingsNavRow(
            icon = Lucide.SlidersHorizontal,
            title = stringResource(UiR.string.scan_exclusions),
            subtitle = stringResource(UiR.string.scan_excluded_count, exclCount),
            chrome = chrome,
            onClick = onOpenExclusions,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.scan_hidden_files),
            subtitle = stringResource(UiR.string.scan_hidden_files_sub),
            checked = settings.scanIncludeHidden,
            onCheckedChange = onToggleHidden,
            chrome = chrome,
        )
    }
}

@Composable
private fun FileScanStatTile(
    value: String,
    label: String,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(chrome.card)
                .border(1.dp, chrome.borderSubtle, shape)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = chrome.ink,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = chrome.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AllFilesPermissionDialog(
    chrome: QuietChromeTokens,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    QuietAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Lucide.CircleAlert,
                contentDescription = null,
                tint = chrome.accent,
            )
        },
        title = { Text(stringResource(UiR.string.scan_permission_dialog_title)) },
        text = {
            Text(
                text = stringResource(UiR.string.scan_permission_dialog_body),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(UiR.string.scan_permission_open_settings),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.utf8_not_now))
            }
        },
    )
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

    QuietAlertDialog(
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
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (p in draftPaths) {
                            QuietChoicePill(
                                label = "× $p",
                                selected = true,
                                onClick = { draftPaths = draftPaths - p },
                            )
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
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (pat in draftPatterns) {
                            QuietChoicePill(
                                label = "× $pat",
                                selected = true,
                                onClick = { draftPatterns = draftPatterns - pat },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draftPaths, draftPatterns) }) {
                Text(stringResource(UiR.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.action_cancel))
            }
        },
    )
}

@Composable
private fun TxtDiscoveryDialog(
    enabled: Boolean,
    minBytes: Long,
    chrome: QuietChromeTokens,
    onSave: (Boolean, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var draftEnabled by remember(enabled) { mutableStateOf(enabled) }
    var kbInput by remember(minBytes) {
        mutableStateOf((minBytes / BYTES_PER_KB).takeIf { it > 0L }?.toString().orEmpty())
    }

    QuietAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.scan_txt_discovery)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.scan_discover_txt),
                    subtitle = stringResource(UiR.string.scan_discover_txt_sub),
                    checked = draftEnabled,
                    onCheckedChange = { draftEnabled = it },
                    chrome = chrome,
                    fullBleedInCard = false,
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
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.action_cancel))
            }
        },
    )
}

@Composable
private fun FormatsDialog(
    selected: Set<BookFormat>,
    onSave: (Set<BookFormat>) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(selected) { mutableStateOf(selected) }
    QuietAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.label_formats)) },
        text = {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) {
                Text(stringResource(UiR.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.action_cancel))
            }
        },
    )
}

private const val BYTES_PER_KB = 1024L
private const val DISABLED_OPTION_ALPHA = 0.48f
private const val PERCENT_SCALE = 100f
