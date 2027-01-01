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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietDownloadButton
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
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

private enum class AiConfigTab {
    LOCAL,
    REMOTE,
}

/**
 * Quiet Reader settings screen for managing local on-device AI backends (System AI / AICore,
 * downloadable or imported LiteRT-LM models) and remote OpenAI-compatible API endpoints.
 */
@OptIn(ExperimentalLayoutApi::class)
@OptIn(ExperimentalLayoutApi::class)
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
    aiApiBaseUrl: String = LocalAiCatalog.DEFAULT_AI_API_BASE_URL,
    aiApiModel: String = LocalAiCatalog.DEFAULT_AI_API_MODEL,
    aiCloudApiKey: String = "",
    onSaveAiApiKey: (String) -> Unit = {},
    onChangeAiApiBaseUrl: (String) -> Unit = {},
    onChangeAiApiModel: (String) -> Unit = {},
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val backends =
        listOf(
            LocalAiBackend.AUTO,
            LocalAiBackend.AICORE,
            LocalAiBackend.LITERT_LM,
            LocalAiBackend.CLOUD_API,
            LocalAiBackend.OFF,
        )
    val showSystemAiError =
        selectedBackend == LocalAiBackend.AICORE &&
            !availability.isChecking &&
            !availability.isSystemAiSupported
    val showNoModelWarning =
        !availability.isChecking &&
            !availability.isAvailable &&
            availability.installedModelCount == 0 &&
            !showSystemAiError &&
            selectedBackend != LocalAiBackend.OFF &&
            selectedBackend != LocalAiBackend.CLOUD_API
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
            hasCloudApiKey = aiCloudApiKey.isNotBlank(),
            cloudApiModel = aiApiModel.ifBlank { LocalAiCatalog.DEFAULT_AI_API_MODEL },
        )
    var showEngineInfo by remember { mutableStateOf(false) }
    var filterTranslationCapable by remember { mutableStateOf(true) }
    var activeTab by remember {
        mutableStateOf(
            if (selectedBackend == LocalAiBackend.CLOUD_API) AiConfigTab.REMOTE else AiConfigTab.LOCAL,
        )
    }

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
                        val picked = backends[idx]
                        onSelectBackend(picked)
                        when (picked) {
                            LocalAiBackend.CLOUD_API -> activeTab = AiConfigTab.REMOTE
                            LocalAiBackend.AICORE, LocalAiBackend.LITERT_LM -> activeTab = AiConfigTab.LOCAL
                            else -> Unit
                        }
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

            QuietUnderlineTabs(
                labels =
                    listOf(
                        stringResource(UiR.string.ai_tab_local),
                        stringResource(UiR.string.ai_tab_remote),
                    ),
                selectedIndex = if (activeTab == AiConfigTab.LOCAL) 0 else 1,
                onSelect = { idx -> activeTab = if (idx == 0) AiConfigTab.LOCAL else AiConfigTab.REMOTE },
                chrome = chrome,
            )

            if (activeTab == AiConfigTab.LOCAL) {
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
                val visibleCatalogModels =
                    remember(filterTranslationCapable) {
                        if (filterTranslationCapable) LocalAiCatalog.translationCapableModels else LocalAiCatalog.models
                    }
                val recommendedId =
                    remember(totalRamGb, filterTranslationCapable) {
                        LocalAiCatalog.recommendedModelId(totalRamGb, requireTranslation = filterTranslationCapable)
                    }
                val recommendedName =
                    remember(recommendedId) {
                        LocalAiCatalog.models
                            .firstOrNull { it.id == recommendedId }
                            ?.displayName
                            .orEmpty()
                    }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuietChoicePill(
                        label = stringResource(UiR.string.ai_filter_translation_all_tasks),
                        selected = filterTranslationCapable,
                        onClick = { filterTranslationCapable = true },
                        chrome = chrome,
                    )
                    QuietChoicePill(
                        label = stringResource(UiR.string.ai_filter_all_models),
                        selected = !filterTranslationCapable,
                        onClick = { filterTranslationCapable = false },
                        chrome = chrome,
                    )
                }
                Text(
                    text = stringResource(UiR.string.ai_device_ram_recommended, totalRamGb, recommendedName),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                QuietGroupCard(chrome = chrome) {
                    visibleCatalogModels.forEachIndexed { index, spec ->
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
            } else {
                SectionHeader(stringResource(UiR.string.ai_cloud_api_section), chrome)
                CloudApiConfigCard(
                    aiApiBaseUrl = aiApiBaseUrl,
                    aiApiModel = aiApiModel,
                    aiCloudApiKey = aiCloudApiKey,
                    chrome = chrome,
                    onSaveAiApiKey = onSaveAiApiKey,
                    onChangeAiApiBaseUrl = onChangeAiApiBaseUrl,
                    onChangeAiApiModel = onChangeAiApiModel,
                )
                Text(
                    text = stringResource(UiR.string.ai_remote_privacy_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudApiConfigCard(
    aiApiBaseUrl: String,
    aiApiModel: String,
    aiCloudApiKey: String,
    chrome: QuietChromeTokens,
    onSaveAiApiKey: (String) -> Unit,
    onChangeAiApiBaseUrl: (String) -> Unit,
    onChangeAiApiModel: (String) -> Unit,
) {
    var keyDraft by remember(aiCloudApiKey) { mutableStateOf(aiCloudApiKey) }
    var baseUrlDraft by remember(aiApiBaseUrl) { mutableStateOf(aiApiBaseUrl) }
    var modelDraft by remember(aiApiModel) { mutableStateOf(aiApiModel) }
    var revealKey by remember { mutableStateOf(false) }

    QuietGroupCard(chrome = chrome) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Lucide.KeyRound,
                    contentDescription = null,
                    tint = if (aiCloudApiKey.isNotBlank()) chrome.accent else chrome.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(UiR.string.ai_cloud_api_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                    modifier = Modifier.weight(1f),
                )
                if (aiCloudApiKey.isNotBlank()) {
                    Box(
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(chrome.accentSoft)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.ai_cloud_api_key_saved),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = chrome.accent,
                        )
                    }
                }
            }

            Text(
                text = stringResource(UiR.string.ai_cloud_api_desc),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                LocalAiCatalog.API_PRESETS.forEach { preset ->
                    val isSelected =
                        baseUrlDraft.trim().trimEnd('/').equals(preset.baseUrl.trimEnd('/'), ignoreCase = true)
                    Surface(
                        onClick = {
                            baseUrlDraft = preset.baseUrl
                            modelDraft = preset.defaultModel
                            onChangeAiApiBaseUrl(preset.baseUrl)
                            onChangeAiApiModel(preset.defaultModel)
                        },
                        shape = CircleShape,
                        color = if (isSelected) chrome.accentSoft else chrome.card,
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) chrome.accent else chrome.ink,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it },
                label = { Text(stringResource(UiR.string.ai_cloud_api_key_label)) },
                placeholder = { Text(stringResource(UiR.string.ai_cloud_api_key_placeholder)) },
                singleLine = true,
                visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { revealKey = !revealKey }) {
                        Icon(
                            imageVector = if (revealKey) Lucide.EyeOff else Lucide.Eye,
                            contentDescription = null,
                            tint = chrome.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (aiCloudApiKey.isNotBlank()) {
                    TextButton(
                        onClick = {
                            keyDraft = ""
                            onSaveAiApiKey("")
                        },
                    ) {
                        Text(stringResource(UiR.string.action_clear))
                    }
                }
                Button(
                    onClick = { onSaveAiApiKey(keyDraft.trim()) },
                    enabled = keyDraft.trim() != aiCloudApiKey.trim(),
                ) {
                    Text(stringResource(UiR.string.ai_cloud_api_save_key))
                }
            }

            OutlinedTextField(
                value = baseUrlDraft,
                onValueChange = {
                    baseUrlDraft = it
                    onChangeAiApiBaseUrl(it)
                },
                label = { Text(stringResource(UiR.string.ai_cloud_api_base_url_label)) },
                placeholder = { Text(LocalAiCatalog.DEFAULT_AI_API_BASE_URL) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = modelDraft,
                onValueChange = {
                    modelDraft = it
                    onChangeAiApiModel(it)
                },
                label = { Text(stringResource(UiR.string.ai_cloud_api_model_label)) },
                placeholder = { Text(LocalAiCatalog.DEFAULT_AI_API_MODEL) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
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
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(UiR.string.ai_cloud_api_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                )
                Text(
                    text = stringResource(UiR.string.ai_cloud_api_desc),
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
            Column(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(if (spec.supportsTranslation) chrome.accentSoft else chrome.card)
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text =
                                if (spec.supportsTranslation) {
                                    stringResource(UiR.string.ai_capability_all_tasks)
                                } else {
                                    stringResource(UiR.string.ai_capability_scans_only)
                                },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (spec.supportsTranslation) chrome.accent else chrome.inkMuted,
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
                }
                Text(
                    text = spec.localizedDescription(),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
            if (state.isInstalled) {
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
            } else {
                QuietDownloadButton(
                    isDownloading = state.isDownloading,
                    progress = state.progress.coerceIn(0f, 1f),
                    indeterminate = state.progress <= 0f,
                    chrome = chrome,
                    onClick = onDownload,
                    onCancel = onCancel,
                )
            }
        }
        if (!state.isDownloading && !state.errorMessage.isNullOrBlank()) {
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
    hasCloudApiKey: Boolean,
    cloudApiModel: String,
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
        LocalAiBackend.CLOUD_API -> {
            if (hasCloudApiKey) {
                stringResource(UiR.string.ai_status_cloud_api_ready, cloudApiModel) to
                    stringResource(UiR.string.ai_status_cloud_api_ready_detail)
            } else {
                stringResource(UiR.string.ai_status_cloud_api_missing) to
                    stringResource(UiR.string.ai_status_cloud_api_missing_detail)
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
                hasCloudApiKey -> {
                    stringResource(UiR.string.ai_status_auto_cloud_api, cloudApiModel) to
                        stringResource(UiR.string.ai_status_cloud_api_ready_detail)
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
