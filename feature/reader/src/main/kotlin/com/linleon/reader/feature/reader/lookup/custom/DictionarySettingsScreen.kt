package com.linleon.reader.feature.reader.lookup.custom

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Upload
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietDownloadButton
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietPopupMenu
import com.linleon.reader.core.ui.components.QuietPopupMenuItem
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.feature.reader.lookup.ExternalDictionaryApps
import com.linleon.reader.feature.reader.lookup.LookupTargetLanguage
import com.linleon.reader.feature.reader.lookup.mdict.CatalogDownloadPhase
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryFormat
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryStore
import com.linleon.reader.feature.reader.lookup.mdict.ExternalEntryPreview
import com.linleon.reader.feature.reader.lookup.mdict.FreeDictionaryCatalog
import com.linleon.reader.feature.reader.lookup.mdict.InstalledExternalDictionary
import com.linleon.reader.model.DictionaryMatch
import com.linleon.reader.model.DictionaryPackSummary
import com.linleon.reader.model.ExternalDictionaryPlacement
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import com.linleon.reader.core.ui.R as UiR

private sealed interface PendingDictionaryDelete {
    data class CustomPack(
        val pack: DictionaryPackSummary,
    ) : PendingDictionaryDelete

    data class ExternalDict(
        val dict: InstalledExternalDictionary,
    ) : PendingDictionaryDelete
}

/**
 * Dictionary Management settings screen for inspecting built-in, user-imported custom packs
 * (`.json` / `.json.gz`), clean-room MDict v2.0 dictionaries (`.mdx` / `.mdd`), and the in-app
 * Free Dictionary Catalog (CC-CEDICT, Open English WordNet).
 */
@Composable
fun DictionarySettingsScreen(
    languageTag: String,
    disabledPackIds: Set<String>,
    onTogglePackEnabled: (packId: String, enabled: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    pinnedExternalAppIds: Set<String> = emptySet(),
    externalAppsConfigured: Boolean = false,
    externalAppPlacements: Map<String, ExternalDictionaryPlacement> = emptyMap(),
    onToggleExternalAppPinned: ((appId: String, enabled: Boolean, currentInstalledIds: Set<String>) -> Unit)? = null,
    onSetExternalAppPlacement: ((appId: String, placement: ExternalDictionaryPlacement) -> Unit)? = null,
    preferredDefinitionLanguage: String = "",
    onSetPreferredDefinitionLanguage: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val spacing = LocalReaderSpacing.current
    val snackbarHostState = remember { SnackbarHostState() }
    val registryState by CustomDictionaryStore.state.collectAsStateWithLifecycle()
    val externalState by ExternalDictionaryStore.state.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<PendingDictionaryDelete?>(null) }
    var selectedCatalogLanguage by remember { mutableStateOf<String?>(null) }
    var browsingTarget by remember { mutableStateOf<DictionaryBrowseTarget?>(null) }
    var selectedEntry by remember { mutableStateOf<DictionarySelectedEntry?>(null) }
    var globalSearchQuery by remember { mutableStateOf("") }
    var globalCustomResults by remember { mutableStateOf<List<DictionaryMatch>>(emptyList()) }
    var globalExternalResults by remember { mutableStateOf<List<ExternalEntryPreview>>(emptyList()) }
    var isGlobalSearching by remember { mutableStateOf(false) }
    val filteredCatalogItems =
        remember(selectedCatalogLanguage) {
            FreeDictionaryCatalog.filterByLanguage(selectedCatalogLanguage)
        }
    val displayLocale =
        remember(languageTag) {
            if (languageTag.isNotBlank()) Locale.forLanguageTag(languageTag) else Locale.getDefault()
        }

    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    LaunchedEffect(context) {
        CustomDictionaryStore.preload(context)
        ExternalDictionaryStore.preload(context)
    }
    LaunchedEffect(disabledPackIds) {
        CustomDictionaryStore.setDisabledPackIds(disabledPackIds)
        ExternalDictionaryStore.setDisabledIds(disabledPackIds)
    }
    LaunchedEffect(globalSearchQuery, languageTag, disabledPackIds) {
        val trimmed = globalSearchQuery.trim()
        if (trimmed.isEmpty()) {
            globalCustomResults = emptyList()
            globalExternalResults = emptyList()
            isGlobalSearching = false
            return@LaunchedEffect
        }
        delay(150L)
        isGlobalSearching = true
        val customHits =
            CustomDictionaryStore.browseEntries(
                packId = null,
                query = trimmed,
                languageTag = languageTag,
                limit = DICT_GLOBAL_SEARCH_LIMIT,
            )
        val remaining = (DICT_GLOBAL_SEARCH_LIMIT - customHits.size).coerceAtLeast(0)
        val externalHits =
            if (remaining > 0) {
                ExternalDictionaryStore.browseEntries(
                    context = context,
                    dictionaryId = null,
                    query = trimmed,
                    limit = remaining,
                )
            } else {
                emptyList()
            }
        globalCustomResults = customHits
        globalExternalResults = externalHits
        isGlobalSearching = false
    }
    BackHandler(enabled = browsingTarget != null) { browsingTarget = null }

    val importSuccessTemplate = stringResource(UiR.string.dict_import_success)
    val importErrorTemplate = stringResource(UiR.string.dict_import_failed)
    val mddAttachedTemplate = stringResource(UiR.string.dict_mdd_attached)
    val downloadSuccessTemplate = stringResource(UiR.string.dict_catalog_download_success)
    val downloadErrorTemplate = stringResource(UiR.string.dict_catalog_download_failed)
    val removedMessage = stringResource(UiR.string.dict_removed)

    val importLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val displayName = resolveDocumentDisplayName(context, uri)
                    val lower = displayName.lowercase()
                    if (lower.endsWith(".mdx") || lower.endsWith(".mdd")) {
                        val result =
                            runCatching {
                                context.contentResolver.openInputStream(uri)?.use { stream ->
                                    ExternalDictionaryStore
                                        .importMdictFromStream(context, displayName, stream)
                                        .getOrThrow()
                                } ?: error("Unable to open selected file")
                            }
                        result
                            .onSuccess { dict ->
                                val msg =
                                    if (lower.endsWith(".mdd")) {
                                        mddAttachedTemplate.format(dict.title)
                                    } else {
                                        importSuccessTemplate.format(dict.title, dict.entryCount)
                                    }
                                snackbarHostState.showSnackbar(msg)
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar(
                                    importErrorTemplate.format(err.message ?: err::class.simpleName.orEmpty()),
                                )
                            }
                    } else {
                        val result =
                            runCatching {
                                context.contentResolver.openInputStream(uri)?.use { stream ->
                                    CustomDictionaryStore.importPackFromStream(context, stream).getOrThrow()
                                } ?: error("Unable to open selected file")
                            }
                        result
                            .onSuccess { pack ->
                                snackbarHostState.showSnackbar(
                                    importSuccessTemplate.format(pack.name.resolve(languageTag), pack.entries.size),
                                )
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar(
                                    importErrorTemplate.format(err.message ?: err::class.simpleName.orEmpty()),
                                )
                            }
                    }
                }
            }
        }

    val installedExternalIds =
        remember(externalState.installed) {
            externalState.installed.map { it.id }.toSet()
        }
    val installedProcessTextApps =
        remember(context) {
            ExternalDictionaryApps.queryInstalled(context)
        }
    val effectivePinnedAppIds =
        remember(installedProcessTextApps, pinnedExternalAppIds, externalAppsConfigured) {
            ExternalDictionaryApps
                .resolveVisibleApps(
                    installed = installedProcessTextApps,
                    pinnedIds = pinnedExternalAppIds,
                    hasConfiguredPinned = externalAppsConfigured,
                ).map { it.id }
                .toSet()
        }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { QuietSnackbarHost(snackbarHostState) },
        topBar = {
            val currentTarget = browsingTarget
            val handleBack: () -> Unit = {
                if (currentTarget != null) browsingTarget = null else onBack()
            }
            ReaderTopBar(
                title = currentTarget?.title ?: stringResource(UiR.string.dict_manage_title),
                onTitleClick = handleBack,
                navigationIcon = {
                    ReaderBackButton(onClick = handleBack) {
                        Icon(
                            Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.action_back),
                            tint = chrome.ink,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        val activeBrowseTarget = browsingTarget
        if (activeBrowseTarget != null) {
            DictionaryEntryBrowserContent(
                target = activeBrowseTarget,
                languageTag = languageTag,
                chrome = chrome,
                onSelectEntry = { selectedEntry = it },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
            )
        } else {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                QuietSearchBox(
                    value = globalSearchQuery,
                    onValueChange = { globalSearchQuery = it },
                    placeholder = stringResource(UiR.string.dict_search_placeholder),
                    chrome = chrome,
                )
                if (globalSearchQuery.isNotBlank()) {
                    DictionarySearchResultsCard(
                        query = globalSearchQuery,
                        customResults = globalCustomResults,
                        externalResults = globalExternalResults,
                        isLoading = isGlobalSearching,
                        languageTag = languageTag,
                        chrome = chrome,
                        onSelectEntry = { selectedEntry = it },
                    )
                }
                if (onSetPreferredDefinitionLanguage != null) {
                    QuietGroupCard(chrome = chrome) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(UiR.string.dict_preferred_definition_language),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.ink,
                            )
                            Text(
                                text = stringResource(UiR.string.dict_preferred_definition_language_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val normPref = preferredDefinitionLanguage.trim().lowercase()
                                QuietChoicePill(
                                    label = stringResource(UiR.string.lookup_match_interface_language),
                                    selected = normPref.isEmpty(),
                                    chrome = chrome,
                                    onClick = { onSetPreferredDefinitionLanguage("") },
                                )
                                for (lang in LookupTargetLanguage.entries) {
                                    QuietChoicePill(
                                        label = lang.label,
                                        selected = normPref == lang.code,
                                        chrome = chrome,
                                        onClick = { onSetPreferredDefinitionLanguage(lang.code) },
                                    )
                                }
                            }
                        }
                    }
                }
                // Summary + Import action
                QuietGroupCard(chrome = chrome) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(chrome.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Lucide.Languages,
                                contentDescription = null,
                                tint = chrome.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            val total = registryState.packs.size + externalState.installed.size
                            val active =
                                registryState.packs.count { it.packId !in disabledPackIds } +
                                    externalState.installed.count { it.id !in disabledPackIds }
                            val totalEntries =
                                registryState.entryCount +
                                    externalState.installed
                                        .filterNot { it.id in disabledPackIds }
                                        .sumOf { it.entryCount }
                            Text(
                                text = stringResource(UiR.string.dict_active_summary, active, total),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.ink,
                            )
                            Text(
                                text =
                                    stringResource(
                                        UiR.string.dict_entries_aliases_summary,
                                        totalEntries,
                                        registryState.aliasCount,
                                    ),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            importLauncher.launch(
                                arrayOf("application/json", "application/gzip", "application/octet-stream", "*/*"),
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = chrome.accent,
                                contentColor = Color.White,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Lucide.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(UiR.string.dict_import_action))
                    }
                }

                // External dictionary apps (PROCESS_TEXT direct-launch toggles)
                if (onToggleExternalAppPinned != null) {
                    Text(
                        text = stringResource(UiR.string.dict_external_apps_section),
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    QuietGroupCard(chrome = chrome) {
                        Text(
                            text = stringResource(UiR.string.dict_external_apps_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        if (installedProcessTextApps.isEmpty()) {
                            Text(
                                text = stringResource(UiR.string.dict_external_apps_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = chrome.inkMuted,
                                modifier = Modifier.padding(vertical = 6.dp),
                            )
                        } else {
                            val placementBothLabel = stringResource(UiR.string.dict_external_placement_both)
                            val placementPopupLabel = stringResource(UiR.string.dict_external_placement_popup)
                            val placementDefineLabel = stringResource(UiR.string.dict_external_placement_define)
                            installedProcessTextApps.forEachIndexed { index, app ->
                                if (index > 0) QuietHairlineDivider(chrome)
                                val isPinned = app.id in effectivePinnedAppIds
                                val currentPlacement =
                                    ExternalDictionaryApps.resolvePlacement(app, externalAppPlacements)
                                val appIcon =
                                    remember(app.id) {
                                        ExternalDictionaryApps.loadAppIcon(context, app, sizePx = 96)
                                    }
                                var placementMenuExpanded by remember(app.id) { mutableStateOf(false) }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (appIcon != null) {
                                        Image(
                                            bitmap = appIcon,
                                            contentDescription = app.label,
                                            contentScale = ContentScale.Crop,
                                            modifier =
                                                Modifier
                                                    .size(30.dp)
                                                    .clip(RoundedCornerShape(8.dp)),
                                        )
                                    } else {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .size(30.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (isPinned) chrome.accentSoft else chrome.groupBg),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Lucide.BookOpen,
                                                contentDescription = null,
                                                tint = if (isPinned) chrome.accent else chrome.inkMuted,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = app.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = if (isPinned) chrome.ink else chrome.inkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (app.isEudic) {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(chrome.accentSoft)
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = stringResource(UiR.string.dict_external_app_recommended),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = chrome.accent,
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = app.packageName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = chrome.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (isPinned && onSetExternalAppPlacement != null) {
                                        val placementLabel =
                                            when (currentPlacement) {
                                                ExternalDictionaryPlacement.BOTH -> placementBothLabel
                                                ExternalDictionaryPlacement.POPUP_ONLY -> placementPopupLabel
                                                ExternalDictionaryPlacement.DEFINE_ONLY -> placementDefineLabel
                                            }
                                        Box {
                                            Row(
                                                modifier =
                                                    Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(chrome.accentSoft.copy(alpha = 0.7f))
                                                        .border(
                                                            width = 1.dp,
                                                            color = chrome.accent.copy(alpha = 0.28f),
                                                            shape = RoundedCornerShape(8.dp),
                                                        ).clickable { placementMenuExpanded = true }
                                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Text(
                                                    text = placementLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = chrome.accent,
                                                    maxLines = 1,
                                                )
                                                Icon(
                                                    imageVector = Lucide.ChevronDown,
                                                    contentDescription = null,
                                                    tint = chrome.accent,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                            }
                                            QuietPopupMenu(
                                                expanded = placementMenuExpanded,
                                                onDismissRequest = { placementMenuExpanded = false },
                                                chrome = chrome,
                                                minWidth = 148.dp,
                                            ) {
                                                listOf(
                                                    ExternalDictionaryPlacement.BOTH to placementBothLabel,
                                                    ExternalDictionaryPlacement.POPUP_ONLY to placementPopupLabel,
                                                    ExternalDictionaryPlacement.DEFINE_ONLY to placementDefineLabel,
                                                ).forEach { (option, label) ->
                                                    val selected = option == currentPlacement
                                                    QuietPopupMenuItem(
                                                        text = label,
                                                        icon = if (selected) Lucide.Check else Lucide.LayoutGrid,
                                                        iconTint = if (selected) chrome.accent else chrome.inkMuted,
                                                        chrome = chrome,
                                                        onClick = {
                                                            placementMenuExpanded = false
                                                            onSetExternalAppPlacement(app.id, option)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    QuietSoftSwitch(
                                        checked = isPinned,
                                        onCheckedChange = { checked ->
                                            onToggleExternalAppPinned(
                                                app.id,
                                                checked,
                                                effectivePinnedAppIds,
                                            )
                                        },
                                        chrome = chrome,
                                    )
                                }
                            }
                        }
                    }
                }

                // Installed dictionaries (bundled/imported JSON + MDict + downloaded catalog)
                Text(
                    text = stringResource(UiR.string.dict_installed_section),
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                QuietGroupCard(chrome = chrome) {
                    val hasAny = registryState.packs.isNotEmpty() || externalState.installed.isNotEmpty()
                    if (!hasAny) {
                        Text(
                            text = stringResource(UiR.string.dict_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.inkMuted,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        var renderedRows = 0
                        registryState.packs.forEach { pack ->
                            if (renderedRows > 0) QuietHairlineDivider(chrome)
                            renderedRows += 1
                            val isEnabled = pack.packId !in disabledPackIds
                            val displayTitle = pack.name.resolve(languageTag)
                            InstalledDictionaryRow(
                                title = displayTitle,
                                badgeLabel =
                                    stringResource(
                                        if (pack.isBundled) {
                                            UiR.string.dict_badge_bundled
                                        } else {
                                            UiR.string.dict_badge_imported
                                        },
                                    ),
                                badgeAccent = pack.isBundled,
                                metaLine = stringResource(UiR.string.dict_pack_meta, pack.domain, pack.entryCount),
                                isEnabled = isEnabled,
                                canDelete = !pack.isBundled,
                                chrome = chrome,
                                onOpenEntries = {
                                    browsingTarget = DictionaryBrowseTarget.CustomPack(pack, displayTitle)
                                },
                                onDelete = { pendingDelete = PendingDictionaryDelete.CustomPack(pack) },
                                onToggle = { checked -> onTogglePackEnabled(pack.packId, checked) },
                            )
                        }
                        externalState.installed.forEach { dict ->
                            if (renderedRows > 0) QuietHairlineDivider(chrome)
                            renderedRows += 1
                            val isEnabled = dict.id !in disabledPackIds
                            val badgeLabel =
                                when (dict.format) {
                                    ExternalDictionaryFormat.MDICT ->
                                        stringResource(
                                            if (dict.hasMdd) {
                                                UiR.string.dict_badge_mdict_mdd
                                            } else {
                                                UiR.string.dict_badge_mdict
                                            },
                                        )
                                    ExternalDictionaryFormat.CATALOG_SQLITE ->
                                        stringResource(UiR.string.dict_badge_catalog)
                                }
                            val metaPrefix =
                                if (dict.languagePair.isNotBlank()) {
                                    "${dict.languagePair} · ${formatSizeMb(dict.fileSizeBytes)}"
                                } else {
                                    formatSizeMb(dict.fileSizeBytes)
                                }
                            InstalledDictionaryRow(
                                title = dict.title,
                                badgeLabel = badgeLabel,
                                badgeAccent = dict.format == ExternalDictionaryFormat.MDICT,
                                metaLine = stringResource(UiR.string.dict_pack_meta, metaPrefix, dict.entryCount),
                                isEnabled = isEnabled,
                                canDelete = true,
                                chrome = chrome,
                                onOpenEntries = {
                                    browsingTarget = DictionaryBrowseTarget.ExternalDict(dict)
                                },
                                onDelete = { pendingDelete = PendingDictionaryDelete.ExternalDict(dict) },
                                onToggle = { checked -> onTogglePackEnabled(dict.id, checked) },
                            )
                        }
                    }
                }

                // Free Dictionary Catalog
                Text(
                    text = stringResource(UiR.string.dict_catalog_section),
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                QuietGroupCard(chrome = chrome) {
                    Text(
                        text = stringResource(UiR.string.dict_catalog_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val allLabel = stringResource(UiR.string.label_all)
                        QuietChoicePill(
                            label = "$allLabel (${FreeDictionaryCatalog.items.size})",
                            selected = selectedCatalogLanguage == null,
                            onClick = { selectedCatalogLanguage = null },
                            chrome = chrome,
                        )
                        FreeDictionaryCatalog.availableLanguages.forEach { code ->
                            val count =
                                remember(code) {
                                    FreeDictionaryCatalog.filterByLanguage(code).size
                                }
                            val langName =
                                remember(code, displayLocale) {
                                    Locale
                                        .forLanguageTag(code)
                                        .getDisplayLanguage(displayLocale)
                                        .replaceFirstChar {
                                            if (it.isLowerCase()) it.titlecase(displayLocale) else it.toString()
                                        }.ifBlank { code.uppercase(Locale.ROOT) }
                                }
                            QuietChoicePill(
                                label = "$langName ($count)",
                                selected = selectedCatalogLanguage == code,
                                onClick = {
                                    selectedCatalogLanguage = if (selectedCatalogLanguage == code) null else code
                                },
                                chrome = chrome,
                            )
                        }
                    }
                    filteredCatalogItems.forEachIndexed { index, item ->
                        if (index > 0) QuietHairlineDivider(chrome)
                        val isInstalled = item.id in installedExternalIds
                        val progress = externalState.activeDownloads[item.id]
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = chrome.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Box(
                                            modifier =
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(chrome.accentSoft)
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = item.languagePair,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = chrome.accent,
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = chrome.inkMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${item.approximateEntriesLabel} · ${item.approximateSizeLabel} · ${item.license}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chrome.inkMuted.copy(alpha = 0.85f),
                                    )
                                }

                                if (isInstalled) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .clip(CircleShape)
                                                .background(chrome.accentSoft)
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                Lucide.Check,
                                                contentDescription = null,
                                                tint = chrome.accent,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Text(
                                                text = stringResource(UiR.string.dict_catalog_installed),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Medium,
                                                color = chrome.accent,
                                            )
                                        }
                                    }
                                } else {
                                    val isIndexing = progress?.phase == CatalogDownloadPhase.INDEXING
                                    QuietDownloadButton(
                                        isDownloading = progress != null,
                                        progress =
                                            if (progress == null || isIndexing) {
                                                null
                                            } else {
                                                progress.fraction.coerceIn(0f, 1f)
                                            },
                                        indeterminate = isIndexing || (progress?.fraction ?: 0f) <= 0f,
                                        statusLabel =
                                            if (isIndexing) {
                                                stringResource(UiR.string.dict_catalog_indexing, "").trim()
                                            } else {
                                                null
                                            },
                                        chrome = chrome,
                                        onClick = {
                                            ExternalDictionaryStore.downloadCatalogDictionary(
                                                context = context,
                                                item = item,
                                                onComplete = { result ->
                                                    scope.launch {
                                                        result
                                                            .onSuccess { dict ->
                                                                snackbarHostState.showSnackbar(
                                                                    downloadSuccessTemplate.format(
                                                                        dict.title,
                                                                        dict.entryCount,
                                                                    ),
                                                                )
                                                            }.onFailure { err ->
                                                                snackbarHostState.showSnackbar(
                                                                    downloadErrorTemplate.format(
                                                                        err.message ?: err::class.simpleName.orEmpty(),
                                                                    ),
                                                                )
                                                            }
                                                    }
                                                },
                                            )
                                        },
                                        onCancel = { ExternalDictionaryStore.cancelDownload(item.id) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Format hint
                QuietGroupCard(chrome = chrome) {
                    Text(
                        text = stringResource(UiR.string.dict_format_hint_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = chrome.ink,
                    )
                    Text(
                        text = stringResource(UiR.string.dict_format_hint_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                Spacer(Modifier.height(spacing.md))
            }
        }
    }

    val activeSelectedEntry = selectedEntry
    if (activeSelectedEntry != null) {
        DictionaryEntryDetailDialog(
            selected = activeSelectedEntry,
            languageTag = languageTag,
            chrome = chrome,
            onDismiss = { selectedEntry = null },
        )
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        val displayTitle =
            when (toDelete) {
                is PendingDictionaryDelete.CustomPack -> toDelete.pack.name.resolve(languageTag)
                is PendingDictionaryDelete.ExternalDict -> toDelete.dict.title
            }
        val bodyText =
            when (toDelete) {
                is PendingDictionaryDelete.CustomPack ->
                    stringResource(UiR.string.dict_remove_body, displayTitle)
                is PendingDictionaryDelete.ExternalDict ->
                    stringResource(UiR.string.dict_remove_external_body, displayTitle)
            }
        QuietAlertDialog(
            onDismissRequest = { pendingDelete = null },
            chrome = chrome,
            title = { Text(stringResource(UiR.string.dict_remove_title), color = chrome.ink) },
            text = { Text(text = bodyText, color = chrome.inkMuted) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        scope.launch {
                            when (toDelete) {
                                is PendingDictionaryDelete.CustomPack -> {
                                    CustomDictionaryStore.deleteImportedPack(context, toDelete.pack.packId)
                                    onTogglePackEnabled(toDelete.pack.packId, true)
                                }
                                is PendingDictionaryDelete.ExternalDict -> {
                                    ExternalDictionaryStore.deleteDictionary(context, toDelete.dict.id)
                                    onTogglePackEnabled(toDelete.dict.id, true)
                                }
                            }
                            snackbarHostState.showSnackbar(removedMessage)
                        }
                    },
                ) {
                    Text(stringResource(UiR.string.action_remove), color = chrome.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
                }
            },
        )
    }
}

@Composable
private fun InstalledDictionaryRow(
    title: String,
    badgeLabel: String,
    badgeAccent: Boolean,
    metaLine: String,
    isEnabled: Boolean,
    canDelete: Boolean,
    chrome: com.linleon.reader.core.ui.theme.QuietChromeTokens,
    onOpenEntries: () -> Unit,
    onDelete: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietCardRowHighlight(
                    chrome = chrome,
                    onClick = onOpenEntries,
                ).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (isEnabled) chrome.ink else chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (badgeAccent) chrome.accentSoft else chrome.card)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (badgeAccent) chrome.accent else chrome.inkMuted,
                    )
                }
            }
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        if (canDelete) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    Lucide.Trash2,
                    contentDescription = stringResource(UiR.string.action_remove),
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        QuietSoftSwitch(
            checked = isEnabled,
            onCheckedChange = onToggle,
            chrome = chrome,
        )
        Icon(
            Lucide.ChevronRight,
            contentDescription = null,
            tint = chrome.inkMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

private fun resolveDocumentDisplayName(
    context: Context,
    uri: Uri,
): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = c.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "dictionary"
}

private fun formatSizeMb(bytes: Long): String =
    if (bytes < 1024L * 1024L) {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    } else {
        "%.1f MB".format(bytes / (1024f * 1024f))
    }
