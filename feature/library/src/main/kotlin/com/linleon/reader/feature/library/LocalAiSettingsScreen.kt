package com.linleon.reader.feature.library

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiCatalog
import com.linleon.reader.model.LocalAiModelSpec
import com.linleon.reader.model.LocalAiModelState

/**
 * Quiet Reader settings screen for managing on-device AI backends (System AI / AICore
 * and downloadable or imported LiteRT-LM models stored in app storage).
 */
@Composable
fun LocalAiSettingsScreen(
    selectedBackend: LocalAiBackend,
    selectedModelId: String?,
    availability: LocalAiAvailability,
    modelStates: Map<String, LocalAiModelState>,
    importedModels: List<LocalAiModelSpec>,
    onBack: () -> Unit,
    onSelectBackend: (LocalAiBackend) -> Unit,
    onSelectModel: (String) -> Unit,
    onDownloadModel: (LocalAiModelSpec) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onImportModelFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val backends = listOf(LocalAiBackend.AUTO, LocalAiBackend.AICORE, LocalAiBackend.LITERT_LM, LocalAiBackend.OFF)
    val systemAiAvailable = availability.aicoreStatus == "Available"
    var showSystemAiWarningDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = "Local AI model",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Lucide.ArrowLeft, contentDescription = "Back", tint = chrome.ink)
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
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader("Status", chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(chrome.card),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Lucide.Sparkles,
                            contentDescription = null,
                            tint = if (availability.isAvailable) chrome.accent else chrome.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = availability.activeLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.ink,
                        )
                        if (availability.detail.isNotBlank()) {
                            Text(
                                text = availability.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                            )
                        }
                    }
                }
                QuietHairlineDivider(chrome)
                Text("Preferred backend", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
                QuietSegmentedControl(
                    items = backends.map { it.label },
                    selectedIndex = backends.indexOf(selectedBackend).coerceAtLeast(0),
                    onSelect = { idx ->
                        val picked = backends[idx]
                        if (picked == LocalAiBackend.AICORE && !systemAiAvailable) {
                            showSystemAiWarningDialog = true
                        } else {
                            onSelectBackend(picked)
                        }
                    },
                    chrome = chrome,
                )
                if (selectedBackend == LocalAiBackend.AUTO) {
                    val autoChoice =
                        when (availability.activeBackend) {
                            LocalAiBackend.AICORE -> "System AI (AICore)"
                            LocalAiBackend.LITERT_LM -> "LiteRT-LM (${availability.activeLabel.removePrefix(
                                "Auto → LiteRT-LM (",
                            ).removeSuffix(")")})"
                            else -> "Built-in heuristics (no AI engine ready)"
                        }
                    Text(
                        text = "Selected by Auto: $autoChoice",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (availability.isAvailable) chrome.accent else chrome.inkMuted,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!systemAiAvailable) {
                        Icon(
                            Lucide.CircleAlert,
                            contentDescription = "System AI unavailable",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Text(
                        text = "System AI status: ${availability.aicoreStatus}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (systemAiAvailable) chrome.inkMuted else MaterialTheme.colorScheme.error,
                    )
                }
                if (selectedBackend == LocalAiBackend.AICORE && !systemAiAvailable) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Lucide.CircleAlert,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp).padding(top = 1.dp),
                            )
                            Text(
                                text =
                                    "System AI is disabled or unsupported on this device (${availability.aicoreStatus}). " +
                                        "Selecting it won't work — switch to Auto or LiteRT-LM instead.",
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.ink,
                            )
                        }
                    }
                }
            }

            SectionHeader("How engines work", chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Lucide.Info,
                        contentDescription = null,
                        tint = chrome.accent,
                        modifier = Modifier.size(16.dp).padding(top = 2.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "System AI (AICore)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                "Built-in AI service provided by Android on supported devices (no model download in this app). " +
                                    "It is unavailable when disabled or unsupported by the OS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                        Text(
                            text = "LiteRT-LM",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                "Not a system-provided AI service. LiteRT-LM is Google's open-source on-device LLM runtime " +
                                    "bundled inside Reader. It runs .litertlm model files that you download or import locally " +
                                    "into app storage, so it works offline even when System AI is disabled.",
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                }
            }

            SectionHeader("Downloadable models", chrome)
            val context = LocalContext.current
            val totalRamGb =
                remember(context) {
                    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                    val info = ActivityManager.MemoryInfo()
                    am?.getMemoryInfo(info)
                    ((info.totalMem + 512L * 1024L * 1024L) / (1024L * 1024L * 1024L)).toInt().coerceAtLeast(1)
                }
            val recommendedId = remember(totalRamGb) { LocalAiCatalog.recommendedModelId(totalRamGb) }
            val recommendedName =
                remember(recommendedId) {
                    LocalAiCatalog.models
                        .firstOrNull { it.id == recommendedId }
                        ?.displayName
                        .orEmpty()
                }
            Text(
                text = "Device RAM: ~$totalRamGb GB · Recommended: $recommendedName",
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            QuietGroupCard(chrome = chrome) {
                LocalAiCatalog.models.forEachIndexed { index, spec ->
                    if (index > 0) QuietHairlineDivider(chrome)
                    ModelRow(
                        spec = spec,
                        state = modelStates[spec.id] ?: LocalAiModelState(modelId = spec.id, totalBytes = spec.approxSizeBytes),
                        isSelected = selectedModelId == spec.id || (selectedModelId == null && spec.id == recommendedId),
                        isRecommended = spec.id == recommendedId,
                        exceedsDeviceRam = spec.minRamGb > totalRamGb,
                        chrome = chrome,
                        onSelect = { onSelectModel(spec.id) },
                        onDownload = { onDownloadModel(spec) },
                        onCancel = { onCancelDownload(spec.id) },
                        onDelete = { onDeleteModel(spec.id) },
                    )
                }
            }

            SectionHeader("Imported models", chrome)
            QuietGroupCard(chrome = chrome) {
                if (importedModels.isEmpty()) {
                    Text(
                        text = "Import a .litertlm model file stored on your device to use it offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                } else {
                    importedModels.forEachIndexed { index, spec ->
                        if (index > 0) QuietHairlineDivider(chrome)
                        ModelRow(
                            spec = spec,
                            state =
                                modelStates[spec.id]
                                    ?: LocalAiModelState(
                                        modelId = spec.id,
                                        isInstalled = true,
                                        totalBytes = spec.approxSizeBytes,
                                    ),
                            isSelected = selectedModelId == spec.id,
                            chrome = chrome,
                            onSelect = { onSelectModel(spec.id) },
                            onDownload = {},
                            onCancel = {},
                            onDelete = { onDeleteModel(spec.id) },
                        )
                    }
                    QuietHairlineDivider(chrome)
                }
                OutlinedButton(
                    onClick = onImportModelFile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Lucide.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Import .litertlm file")
                }
            }

            Text(
                text = "Models stay locally on your device and are only used when you choose AI heading detection.",
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(spacing.lg))
        }
    }

    if (showSystemAiWarningDialog) {
        AlertDialog(
            onDismissRequest = { showSystemAiWarningDialog = false },
            containerColor = chrome.surface,
            icon = {
                Icon(
                    Lucide.CircleAlert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("System AI isn't usable here", color = chrome.ink) },
            text = {
                Text(
                    text =
                        "This device reported: ${availability.aicoreStatus}.\n\n" +
                            "System AI (AICore) is disabled or unsupported by the OS, so AI heading detection " +
                            "will not run with it. Choose Auto or LiteRT-LM with a downloaded .litertlm model instead.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = chrome.inkMuted,
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSystemAiWarningDialog = false
                        onSelectBackend(LocalAiBackend.AICORE)
                    },
                ) {
                    Text("Select anyway", color = chrome.inkMuted)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSystemAiWarningDialog = false
                        onSelectBackend(LocalAiBackend.AUTO)
                    },
                ) {
                    Text("Use Auto", color = chrome.accent)
                }
            },
        )
    }
}

@Composable
private fun ModelRow(
    spec: LocalAiModelSpec,
    state: LocalAiModelState,
    isSelected: Boolean,
    chrome: QuietChromeTokens,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    isRecommended: Boolean = false,
    exceedsDeviceRam: Boolean = false,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(
                    if (state.isInstalled) {
                        Modifier.clickable(onClick = onSelect)
                    } else {
                        Modifier
                    },
                ).padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                    )
                    Text(
                        text = spec.recommendedFor,
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                }
                if (isRecommended) {
                    Text(
                        text = "Recommended for your device",
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.accent,
                        fontWeight = FontWeight.Medium,
                    )
                } else if (exceedsDeviceRam) {
                    Text(
                        text = "Best on ${spec.minRamGb} GB+ RAM devices",
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                }
                Text(
                    text = spec.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
            when {
                state.isDownloading -> {
                    TextButton(onClick = onCancel) {
                        Text("Cancel", color = chrome.inkMuted)
                    }
                }
                state.isInstalled -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val badgeShape = RoundedCornerShape(999.dp)
                        Box(
                            modifier =
                                Modifier
                                    .clip(badgeShape)
                                    .background(if (isSelected) chrome.accent else Color.Transparent)
                                    .border(1.dp, if (isSelected) chrome.accent else chrome.borderSubtle, badgeShape)
                                    .clickable(onClick = onSelect)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (isSelected) {
                                    Icon(
                                        Lucide.Check,
                                        contentDescription = null,
                                        tint = chrome.surface,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                                Text(
                                    text = if (isSelected) "Active" else "Use",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) chrome.surface else chrome.inkMuted,
                                )
                            }
                        }
                        IconButton(onClick = onDelete) {
                            Icon(
                                Lucide.Trash2,
                                contentDescription = "Delete model",
                                tint = chrome.inkMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
                else -> {
                    Button(
                        onClick = onDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = chrome.accent, contentColor = chrome.surface),
                    ) {
                        Icon(Lucide.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Get")
                    }
                }
            }
        }
        if (state.isDownloading) {
            LinearProgressIndicator(
                progress = { state.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = chrome.accent,
                trackColor = chrome.borderSubtle,
            )
            val pct = (state.progress * 100f).toInt().coerceIn(0, 100)
            Text(
                text = "Downloading… $pct% (${formatBytes(state.downloadedBytes)} / ${formatBytes(state.totalBytes)})",
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
            )
        } else if (!state.errorMessage.isNullOrBlank()) {
            val errorText = state.errorMessage.orEmpty()
            Text(
                text = errorText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (state.isInstalled) {
            Text(
                text = "Installed · ${formatBytes(state.downloadedBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
            )
        }
    }
}

@Composable
private fun SectionHeader(
    text: String,
    chrome: QuietChromeTokens,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = chrome.inkMuted,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1000.0) {
        "%.1f GB".format(mb / 1024.0)
    } else {
        "%.0f MB".format(mb)
    }
}
