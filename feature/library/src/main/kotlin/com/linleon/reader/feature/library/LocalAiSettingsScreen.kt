package com.linleon.reader.feature.library

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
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
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.localizedDescription
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiCatalog
import com.linleon.reader.model.LocalAiModelSpec
import com.linleon.reader.model.LocalAiModelState
import com.linleon.reader.core.ui.R as UiR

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
    val showSystemAiError =
        selectedBackend == LocalAiBackend.AICORE &&
            !availability.isChecking &&
            !availability.isSystemAiSupported
    val showNoModelWarning =
        !availability.isChecking &&
            !availability.isAvailable &&
            availability.installedModelCount == 0 &&
            !showSystemAiError &&
            selectedBackend != LocalAiBackend.OFF
    val localizedAicoreStatus = localizeAicoreStatus(availability.aicoreStatus)
    val selectedInstalledName =
        remember(selectedModelId, modelStates, importedModels) {
            val allSpecs = LocalAiCatalog.models + importedModels
            val preferred =
                allSpecs.firstOrNull { spec ->
                    spec.id == selectedModelId && modelStates[spec.id]?.isInstalled == true
                }
            (preferred ?: allSpecs.firstOrNull { modelStates[it.id]?.isInstalled == true })?.displayName
        }
    val (statusTitle, statusDetail) =
        localizeAiStatus(
            selectedBackend = selectedBackend,
            availability = availability,
            localizedAicoreStatus = localizedAicoreStatus,
            selectedInstalledName = selectedInstalledName,
        )
    var showEngineInfo by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_local_ai),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Lucide.ArrowLeft, contentDescription = stringResource(UiR.string.action_back), tint = chrome.ink)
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
            SectionHeader(stringResource(UiR.string.label_status), chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(58.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (showSystemAiError) {
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                    } else {
                                        chrome.card
                                    },
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (showSystemAiError) Lucide.CircleAlert else Lucide.Sparkles,
                            contentDescription = null,
                            tint =
                                when {
                                    showSystemAiError -> MaterialTheme.colorScheme.error
                                    availability.isAvailable -> chrome.accent
                                    else -> chrome.inkMuted
                                },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text =
                                if (showSystemAiError) {
                                    stringResource(UiR.string.ai_system_not_supported_title)
                                } else {
                                    statusTitle
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (showSystemAiError) MaterialTheme.colorScheme.error else chrome.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text =
                                if (showSystemAiError) {
                                    stringResource(UiR.string.ai_system_unavailable_warn, localizedAicoreStatus)
                                } else {
                                    statusDetail
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (showSystemAiError) MaterialTheme.colorScheme.error.copy(alpha = 0.85f) else chrome.inkMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                QuietHairlineDivider(chrome)
                Text(stringResource(UiR.string.ai_preferred_backend), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
                QuietSegmentedControl(
                    items = backends.map { it.localizedLabel() },
                    selectedIndex = backends.indexOf(selectedBackend).coerceAtLeast(0),
                    onSelect = { idx ->
                        onSelectBackend(backends[idx])
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                EngineInfoAccordion(
                    expanded = showEngineInfo,
                    onToggle = { showEngineInfo = !showEngineInfo },
                    chrome = chrome,
                )
            }

            if (showNoModelWarning) {
                NoModelWarningBanner()
            }

            SectionHeader(stringResource(UiR.string.ai_downloadable_models), chrome)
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
                text = stringResource(UiR.string.ai_device_ram_recommended, totalRamGb, recommendedName),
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

            SectionHeader(stringResource(UiR.string.ai_imported_models), chrome)
            QuietGroupCard(chrome = chrome) {
                if (importedModels.isEmpty()) {
                    Text(
                        text = stringResource(UiR.string.ai_imported_models_desc),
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
                    Text(stringResource(UiR.string.ai_import_file))
                }
            }

            Text(
                text = stringResource(UiR.string.ai_privacy_footer),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun EngineInfoAccordion(
    expanded: Boolean,
    onToggle: () -> Unit,
    chrome: QuietChromeTokens,
) {
    Column {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .quietCardRowHighlight(
                        chrome = chrome,
                        onClick = onToggle,
                    ).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Lucide.Info,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(UiR.string.ai_how_engines_work),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Lucide.ChevronUp else Lucide.ChevronDown,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(start = 24.dp, top = 2.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.ai_system_ai),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                )
                Text(
                    text = stringResource(UiR.string.ai_system_ai_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(UiR.string.ai_backend_litert),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                )
                Text(
                    text = stringResource(UiR.string.ai_litert_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
        }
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
                        Modifier.quietCardRowHighlight(chrome = chrome, onClick = onSelect)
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
                        text = stringResource(UiR.string.ai_recommended_device),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.accent,
                        fontWeight = FontWeight.Medium,
                    )
                } else if (exceedsDeviceRam) {
                    Text(
                        text = stringResource(UiR.string.ai_best_on_ram, spec.minRamGb),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                }
                Text(
                    text = spec.localizedDescription(),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
            when {
                state.isDownloading -> {
                    TextButton(onClick = onCancel) {
                        Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
                    }
                }
                state.isInstalled -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val badgeShape = RoundedCornerShape(999.dp)
                        Box(
                            modifier =
                                Modifier
                                    .clip(badgeShape)
                                    .background(if (isSelected) chrome.accent else chrome.card)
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
                                    text =
                                        if (isSelected) {
                                            stringResource(UiR.string.label_active)
                                        } else {
                                            stringResource(UiR.string.action_use)
                                        },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) chrome.surface else chrome.inkMuted,
                                )
                            }
                        }
                        IconButton(onClick = onDelete) {
                            Icon(
                                Lucide.Trash2,
                                contentDescription = stringResource(UiR.string.ai_delete_model),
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
                        Text(stringResource(UiR.string.action_get))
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
                text =
                    stringResource(
                        UiR.string.ai_downloading_progress,
                        pct,
                        formatBytes(state.downloadedBytes),
                        formatBytes(state.totalBytes),
                    ),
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
                text = stringResource(UiR.string.ai_installed_size, formatBytes(state.downloadedBytes)),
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

@Composable
private fun NoModelWarningBanner() {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val warningColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(warningColor.copy(alpha = 0.14f))
                .border(1.dp, warningColor.copy(alpha = 0.38f), shape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Lucide.CircleAlert,
            contentDescription = null,
            tint = warningColor,
            modifier = Modifier.padding(top = 1.dp).size(18.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(UiR.string.ai_no_model_warning_title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = warningColor,
            )
            Text(
                text = stringResource(UiR.string.ai_no_model_warning_body),
                style = MaterialTheme.typography.bodySmall,
                color = warningColor.copy(alpha = 0.9f),
            )
        }
    }
}

@Composable
private fun localizeAicoreStatus(rawStatus: String): String =
    when (rawStatus) {
        "Available" -> stringResource(UiR.string.ai_core_status_available)
        "Downloadable via system" -> stringResource(UiR.string.ai_core_status_downloadable)
        "Downloading via system" -> stringResource(UiR.string.ai_core_status_downloading)
        "Unavailable on this device" -> stringResource(UiR.string.ai_core_status_unavailable_device)
        "Blocked by system" -> stringResource(UiR.string.ai_core_status_blocked)
        "Not included in this build" -> stringResource(UiR.string.ai_core_status_not_included)
        "Unavailable" -> stringResource(UiR.string.ai_core_status_unavailable)
        else -> rawStatus
    }

@Composable
private fun localizeAiStatus(
    selectedBackend: LocalAiBackend,
    availability: LocalAiAvailability,
    localizedAicoreStatus: String,
    selectedInstalledName: String?,
): Pair<String, String> =
    when (selectedBackend) {
        LocalAiBackend.OFF -> {
            stringResource(UiR.string.ai_status_turned_off) to
                stringResource(UiR.string.ai_status_turned_off_detail)
        }
        LocalAiBackend.AICORE -> {
            when {
                availability.isSystemAiSupported -> {
                    stringResource(UiR.string.ai_system_ai) to
                        stringResource(UiR.string.ai_status_system_available_detail)
                }
                availability.aicoreStatus == "Not included in this build" -> {
                    stringResource(UiR.string.ai_status_system_not_included) to
                        stringResource(UiR.string.ai_status_system_not_included_detail)
                }
                availability.activeLabel == "System AI unavailable" -> {
                    stringResource(UiR.string.ai_system_unavailable) to
                        stringResource(UiR.string.ai_status_system_restricted_detail, localizedAicoreStatus)
                }
                else -> {
                    localizedAicoreStatus to
                        stringResource(UiR.string.ai_status_system_switch_detail)
                }
            }
        }
        LocalAiBackend.LITERT_LM -> {
            if (selectedInstalledName != null) {
                selectedInstalledName to
                    stringResource(UiR.string.ai_status_litert_active_detail)
            } else {
                stringResource(UiR.string.ai_status_no_model_installed) to
                    stringResource(UiR.string.ai_status_no_model_installed_detail)
            }
        }
        LocalAiBackend.AUTO -> {
            when {
                availability.isSystemAiSupported -> {
                    stringResource(UiR.string.ai_status_auto_system) to
                        stringResource(UiR.string.ai_status_system_available_detail)
                }
                selectedInstalledName != null -> {
                    stringResource(UiR.string.ai_status_auto_litert_model, selectedInstalledName) to
                        stringResource(UiR.string.ai_status_litert_active_detail)
                }
                else -> {
                    stringResource(UiR.string.ai_status_auto_heuristics) to
                        stringResource(UiR.string.ai_status_auto_heuristics_detail)
                }
            }
        }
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
