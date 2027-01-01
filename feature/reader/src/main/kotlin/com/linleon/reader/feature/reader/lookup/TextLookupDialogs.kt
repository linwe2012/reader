package com.linleon.reader.feature.reader.lookup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietDownloadButton
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.feature.reader.lookup.custom.CustomDictionaryStore
import com.linleon.reader.feature.reader.lookup.custom.DictionaryEntryCard
import com.linleon.reader.feature.reader.lookup.mdict.CatalogDownloadPhase
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryHit
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryStore
import androidx.compose.ui.graphics.ImageBitmap
import com.linleon.reader.model.CustomDictionaryRegistry
import com.linleon.reader.model.DictionaryMatch
import com.linleon.reader.model.ExternalDictionaryPlacement
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiTranslationResult
import kotlinx.coroutines.launch
import java.util.Locale
import com.linleon.reader.core.ui.R as UiR

/** Target languages supported by the Phase 11 lookup & translation dialog. */
enum class LookupTargetLanguage(
    val code: String,
    val label: String,
    val englishName: String,
) {
    ENGLISH("en", "English", "English"),
    CHINESE("zh", "中文", "Simplified Chinese"),
    SPANISH("es", "Español", "Spanish"),
    JAPANESE("ja", "日本語", "Japanese"),
    FRENCH("fr", "Français", "French"),
}

internal fun resolveInterfaceLookupLanguage(locale: Locale?): LookupTargetLanguage =
    when (locale?.language?.lowercase(Locale.ROOT)) {
        "zh" -> LookupTargetLanguage.CHINESE
        "ja" -> LookupTargetLanguage.JAPANESE
        "es" -> LookupTargetLanguage.SPANISH
        "fr" -> LookupTargetLanguage.FRENCH
        else -> LookupTargetLanguage.ENGLISH
    }

/**
 * Quiet Reader dictionary & translation dialog.
 * Supports on-device Local AI translation, offline dictionaries, and explicit-consent online fallback.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextLookupDialog(
    initialText: String,
    onDismiss: () -> Unit,
    aiAvailability: LocalAiAvailability? = null,
    onTranslateWithLocalAi: (
        suspend (
            text: String,
            targetLanguageName: String,
            targetLanguageCode: String,
        ) -> LocalAiTranslationResult
    )? = null,
    onOpenLocalAiSettings: (() -> Unit)? = null,
    pinnedExternalAppIds: Set<String> = emptySet(),
    externalAppsConfigured: Boolean = false,
    externalAppPlacements: Map<String, ExternalDictionaryPlacement> = emptyMap(),
    onOpenDictionarySettings: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val registryState by CustomDictionaryStore.state.collectAsStateWithLifecycle()
    val externalState by ExternalDictionaryStore.state.collectAsStateWithLifecycle()
    LaunchedEffect(context) {
        CustomDictionaryStore.preload(context)
        ExternalDictionaryStore.preload(context)
    }

    val openedDictionaryMsg = stringResource(UiR.string.lookup_opened_dictionary)
    val noDictionaryAppMsg = stringResource(UiR.string.lookup_no_dictionary_app)
    val openedTranslatorMsg = stringResource(UiR.string.lookup_opened_translator)
    val noTranslatorAppMsg = stringResource(UiR.string.lookup_no_translator_app)
    val openedOnlineMsg = stringResource(UiR.string.lookup_opened_online_translation)
    val noBrowserMsg = stringResource(UiR.string.lookup_no_browser)
    val copiedTranslationMsg = stringResource(UiR.string.lookup_local_ai_copied)
    val downloadSuccessTemplate = stringResource(UiR.string.dict_catalog_download_success)
    val downloadErrorTemplate = stringResource(UiR.string.dict_catalog_download_failed)

    val installedExternalApps =
        remember(context) {
            ExternalDictionaryApps.queryInstalled(context)
        }
    val visibleExternalApps =
        remember(installedExternalApps, pinnedExternalAppIds, externalAppsConfigured, externalAppPlacements) {
            ExternalDictionaryApps.resolveVisibleApps(
                installed = installedExternalApps,
                pinnedIds = pinnedExternalAppIds,
                hasConfiguredPinned = externalAppsConfigured,
                placements = externalAppPlacements,
                surface = ExternalDictionarySurface.DEFINE,
            )
        }
    val installedExternalDictIds =
        remember(externalState.installed) {
            externalState.installed.map { it.id }.toSet()
        }

    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    var query by remember(initialText) { mutableStateOf(initialText.trim()) }
    val trimmedQuery = query.trim()
    val interfaceLocale =
        remember(configuration) {
            val locales = configuration.locales
            if (locales.isEmpty) Locale.getDefault() else locales[0]
        }
    val interfaceLanguage = remember(interfaceLocale) { resolveInterfaceLookupLanguage(interfaceLocale) }
    var selectedLanguage by remember { mutableStateOf<LookupTargetLanguage?>(null) }
    val targetLanguage = selectedLanguage ?: interfaceLanguage
    var onlineConsent by remember(trimmedQuery) { mutableStateOf(false) }
    var resultMessage by remember(trimmedQuery) { mutableStateOf<String?>(null) }
    var isAiTranslating by remember(trimmedQuery, targetLanguage) { mutableStateOf(false) }
    var aiTranslationResult by remember(trimmedQuery, targetLanguage) { mutableStateOf<LocalAiTranslationResult?>(null) }

    var externalHits by remember(trimmedQuery) { mutableStateOf<List<ExternalDictionaryHit>>(emptyList()) }
    var isExternalSearching by remember(trimmedQuery) { mutableStateOf(false) }

    LaunchedEffect(trimmedQuery, externalState.installed, externalState.disabledIds) {
        if (trimmedQuery.isEmpty() || externalState.installed.isEmpty()) {
            externalHits = emptyList()
            isExternalSearching = false
        } else {
            isExternalSearching = true
            externalHits = ExternalDictionaryStore.lookupAll(context, trimmedQuery)
            isExternalSearching = false
        }
    }

    val dictionaryMatch =
        remember(trimmedQuery, registryState.isLoaded, registryState.entryCount, registryState.aliasCount) {
            if (registryState.isLoaded && trimmedQuery.isNotEmpty()) {
                lookupBundledDictionary(trimmedQuery)
            } else {
                null
            }
        }
    val hasAnyDirectMatch = dictionaryMatch != null || externalHits.isNotEmpty()
    val suggestedMatches =
        remember(
            hasAnyDirectMatch,
            trimmedQuery,
            registryState.isLoaded,
            registryState.entryCount,
            registryState.aliasCount,
        ) {
            if (!hasAnyDirectMatch && registryState.isLoaded && trimmedQuery.isNotEmpty()) {
                findBundledGoTerms(trimmedQuery)
            } else {
                emptyList()
            }
        }
    val wordChips =
        remember(hasAnyDirectMatch, trimmedQuery) {
            if (!hasAnyDirectMatch && trimmedQuery.isNotEmpty()) {
                WordSegmentation.extractWordChips(trimmedQuery)
            } else {
                emptyList()
            }
        }
    val isDictionaryLoading =
        trimmedQuery.isNotEmpty() &&
            ((!registryState.isLoaded && registryState.lastError == null) || isExternalSearching)

    val dialogShape = RoundedCornerShape(24.dp)
    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = dialogShape,
        maxHeight = 640.dp,
    ) {
        val chrome = chrome.adaptedForQuietGlass()
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(UiR.string.dictionary_and_translate),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                    modifier = Modifier.weight(1f),
                )
                if (onOpenDictionarySettings != null) {
                    IconButton(onClick = onOpenDictionarySettings, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Lucide.Settings,
                            contentDescription = stringResource(UiR.string.dict_manage_title),
                            tint = chrome.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Lucide.X,
                        contentDescription = stringResource(UiR.string.action_done),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            QuietSearchBox(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(UiR.string.lookup_search_placeholder),
                chrome = chrome,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
            ) {
                // Bundled custom dictionary card
                if (dictionaryMatch != null) {
                    DictionaryEntryCard(
                        match = dictionaryMatch,
                        languageTag = targetLanguage.code,
                    )
                }

                // Installed MDict & Free Catalog offline dictionary hits
                if (externalHits.isNotEmpty()) {
                    externalHits.forEach { hit ->
                        ExternalDictionaryHitCard(
                            hit = hit,
                            chrome = chrome,
                            onSelectCrossRef = { target -> query = target },
                        )
                    }
                }

                // Suggestions, segmentation chips, loading, or quiet miss hint when no direct hit
                if (!hasAnyDirectMatch) {
                    when {
                        suggestedMatches.isNotEmpty() || wordChips.isNotEmpty() -> {
                            if (suggestedMatches.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    for (suggested in suggestedMatches) {
                                        val suggestedLabel = suggested.entry.title.resolve(targetLanguage.code)
                                        Surface(
                                            onClick = { query = suggested.matchedAlias },
                                            shape = RoundedCornerShape(999.dp),
                                            color = chrome.accentSoft,
                                        ) {
                                            Text(
                                                text = stringResource(UiR.string.lookup_go_term_suggestion, suggestedLabel),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = chrome.accent,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            if (wordChips.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = stringResource(UiR.string.lookup_words),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = chrome.inkMuted,
                                        modifier = Modifier.padding(start = 2.dp),
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        for (word in wordChips) {
                                            Surface(
                                                onClick = { query = word },
                                                shape = CircleShape,
                                                color = chrome.groupBg,
                                            ) {
                                                Text(
                                                    text = word,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = chrome.ink,
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        isDictionaryLoading -> {
                            Text(
                                text = stringResource(UiR.string.lookup_loading_dictionary),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                        trimmedQuery.isNotEmpty() -> {
                            Text(
                                text = stringResource(UiR.string.lookup_no_match),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                    }
                }

                // On-device Local AI translation button & inline result card
                if (onTranslateWithLocalAi != null) {
                    val aiReady = aiAvailability?.isAvailable == true
                    LookupActionTile(
                        label =
                            if (isAiTranslating) {
                                stringResource(UiR.string.lookup_translating_local_ai)
                            } else {
                                stringResource(UiR.string.lookup_translate_local_ai, targetLanguage.label)
                            },
                        icon = Lucide.Sparkles,
                        enabled = trimmedQuery.isNotEmpty() && !isAiTranslating,
                        bgColor = if (aiReady) chrome.accentSoft else chrome.groupBg,
                        fgColor = if (aiReady) chrome.accent else chrome.ink,
                        onClick = {
                            val textToTranslate = trimmedQuery
                            val lang = targetLanguage
                            isAiTranslating = true
                            aiTranslationResult = null
                            resultMessage = null
                            scope.launch {
                                val result =
                                    onTranslateWithLocalAi(
                                        textToTranslate,
                                        lang.englishName,
                                        lang.code,
                                    )
                                isAiTranslating = false
                                aiTranslationResult = result
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (isAiTranslating) {
                        LinearProgressIndicator(
                            color = chrome.accent,
                            trackColor = chrome.groupBg,
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        )
                    }

                    aiTranslationResult?.let { aiRes ->
                        LocalAiTranslationResultCard(
                            result = aiRes,
                            chrome = chrome,
                            onCopy = { translated ->
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("translation", translated))
                                resultMessage = copiedTranslationMsg
                            },
                            onOpenLocalAiSettings = onOpenLocalAiSettings,
                        )
                    }
                }

                // Direct-launch pinned external dictionary apps (e.g. Eudic enabled by default when installed)
                if (visibleExternalApps.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        visibleExternalApps.forEach { app ->
                            val appIcon =
                                remember(app.id) {
                                    ExternalDictionaryApps.loadAppIcon(context, app, sizePx = 64)
                                }
                            LookupActionTile(
                                label = app.label,
                                icon = Lucide.BookOpen,
                                appIcon = appIcon,
                                enabled = trimmedQuery.isNotEmpty(),
                                bgColor = chrome.accentSoft,
                                fgColor = chrome.accent,
                                onClick = {
                                    val opened = ExternalDictionaryApps.launchApp(context, app, trimmedQuery)
                                    resultMessage =
                                        if (opened) {
                                            openedDictionaryMsg
                                        } else {
                                            noDictionaryAppMsg
                                        }
                                },
                            )
                        }
                    }
                }

                // Suggest downloading an internal open-license dictionary when no direct match is found
                val suggestedCatalogDownloads =
                    remember(hasAnyDirectMatch, trimmedQuery, installedExternalDictIds, externalState.isLoaded) {
                        if (!hasAnyDirectMatch && externalState.isLoaded) {
                            ExternalDictionaryApps.suggestCatalogDownloads(
                                query = trimmedQuery,
                                installedIds = installedExternalDictIds,
                            )
                        } else {
                            emptyList()
                        }
                    }
                if (suggestedCatalogDownloads.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = chrome.groupBg,
                        border = BorderStroke(1.dp, chrome.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.lookup_download_internal_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.ink,
                            )
                            Text(
                                text = stringResource(UiR.string.lookup_download_internal_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                            )
                            suggestedCatalogDownloads.forEach { item ->
                                val progress = externalState.activeDownloads[item.id]
                                val isIndexing = progress?.phase == CatalogDownloadPhase.INDEXING
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = chrome.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${item.languagePair} · ${item.approximateSizeLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = chrome.inkMuted,
                                            maxLines = 1,
                                        )
                                    }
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
                                                                resultMessage =
                                                                    downloadSuccessTemplate.format(
                                                                        dict.title,
                                                                        dict.entryCount,
                                                                    )
                                                            }.onFailure { err ->
                                                                resultMessage =
                                                                    downloadErrorTemplate.format(
                                                                        err.message ?: err::class.simpleName.orEmpty(),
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
                            if (onOpenDictionarySettings != null) {
                                TextButton(
                                    onClick = onOpenDictionarySettings,
                                    modifier = Modifier.align(Alignment.End),
                                ) {
                                    Text(
                                        text = stringResource(UiR.string.lookup_manage_dictionaries),
                                        color = chrome.accent,
                                    )
                                }
                            }
                        }
                    }
                }

                // Clean tonal action buttons
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LookupActionTile(
                        label =
                            if (hasAnyDirectMatch) {
                                stringResource(UiR.string.lookup_external_dictionary)
                            } else {
                                stringResource(UiR.string.lookup_define_offline)
                            },
                        icon = Lucide.BookOpen,
                        enabled = trimmedQuery.isNotEmpty(),
                        bgColor = chrome.groupBg,
                        fgColor = chrome.ink,
                        onClick = {
                            val opened = openOfflineDictionary(context, trimmedQuery)
                            resultMessage =
                                if (opened) {
                                    openedDictionaryMsg
                                } else {
                                    noDictionaryAppMsg
                                }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    LookupActionTile(
                        label = stringResource(UiR.string.lookup_translate_offline),
                        icon = Lucide.Languages,
                        enabled = trimmedQuery.isNotEmpty(),
                        bgColor = chrome.groupBg,
                        fgColor = chrome.ink,
                        onClick = {
                            val opened = openProcessTextTranslator(context, trimmedQuery)
                            resultMessage =
                                if (opened) {
                                    openedTranslatorMsg
                                } else {
                                    noTranslatorAppMsg
                                }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Compact language selector with "Match interface" default
                Text(
                    text = stringResource(UiR.string.lookup_target_language),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = chrome.inkMuted,
                    modifier = Modifier.padding(start = 2.dp, top = 2.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val matchInterfaceSelected = selectedLanguage == null
                    Surface(
                        onClick = { selectedLanguage = null },
                        shape = CircleShape,
                        color = if (matchInterfaceSelected) chrome.accentSoft else chrome.groupBg,
                    ) {
                        Text(
                            text = stringResource(UiR.string.lookup_match_interface_language),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (matchInterfaceSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (matchInterfaceSelected) chrome.accent else chrome.inkMuted,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    for (lang in LookupTargetLanguage.entries) {
                        val selected = selectedLanguage == lang
                        Surface(
                            onClick = { selectedLanguage = lang },
                            shape = CircleShape,
                            color = if (selected) chrome.accentSoft else chrome.groupBg,
                        ) {
                            Text(
                                text = lang.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) chrome.accent else chrome.inkMuted,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = chrome.borderSubtle)

                // Online consent fallback
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .toggleable(
                                value = onlineConsent,
                                role = Role.Checkbox,
                                onValueChange = { onlineConsent = it },
                            ).padding(vertical = 2.dp),
                ) {
                    Checkbox(
                        checked = onlineConsent,
                        onCheckedChange = null,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(UiR.string.lookup_online_consent),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                if (onlineConsent) {
                    TextButton(
                        onClick = {
                            val opened = openOnlineTranslationConsent(context, trimmedQuery, targetLanguage)
                            resultMessage =
                                if (opened) {
                                    openedOnlineMsg
                                } else {
                                    noBrowserMsg
                                }
                        },
                        enabled = trimmedQuery.isNotEmpty(),
                    ) {
                        Text(
                            text = stringResource(UiR.string.lookup_translate_online, targetLanguage.label),
                            color = chrome.accent,
                        )
                    }
                }
                resultMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalAiTranslationResultCard(
    result: LocalAiTranslationResult,
    chrome: QuietChromeTokens,
    onCopy: (String) -> Unit,
    onOpenLocalAiSettings: (() -> Unit)?,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (result.success) chrome.groupBg else MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
        border =
            if (result.success) {
                BorderStroke(1.dp, chrome.borderSubtle)
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.30f))
            },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Lucide.Sparkles,
                    contentDescription = null,
                    tint = if (result.success) chrome.accent else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(UiR.string.lookup_local_ai_result_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (result.success) chrome.ink else MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (result.backendUsed.isNotBlank()) {
                    Box(
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(chrome.card)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = result.backendUsed,
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (result.success && result.translatedText.isNotBlank()) {
                    IconButton(
                        onClick = { onCopy(result.translatedText) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.Copy,
                            contentDescription = stringResource(UiR.string.lookup_local_ai_copy),
                            tint = chrome.inkMuted,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }

            if (result.success) {
                SelectionContainer {
                    Text(
                        text = result.translatedText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = chrome.ink,
                    )
                }
            } else {
                Text(
                    text = result.errorMessage?.takeIf { it.isNotBlank() } ?: stringResource(UiR.string.lookup_local_ai_not_ready),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.ink,
                )
                if (result.needsSetup && onOpenLocalAiSettings != null) {
                    TextButton(
                        onClick = onOpenLocalAiSettings,
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Icon(
                            imageVector = Lucide.Settings,
                            contentDescription = null,
                            tint = chrome.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(UiR.string.lookup_local_ai_open_settings),
                            color = chrome.accent,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExternalDictionaryHitCard(
    hit: ExternalDictionaryHit,
    chrome: QuietChromeTokens,
    onSelectCrossRef: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = chrome.groupBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = hit.headword,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hit.partOfSpeech.isNotBlank()) {
                    Box(
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(chrome.accentSoft)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = hit.partOfSpeech,
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.accent,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .background(chrome.card)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = hit.dictionaryTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (hit.reading.isNotBlank()) {
                Text(
                    text = hit.reading,
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.accent,
                )
            }

            if (hit.definitionText.isNotBlank()) {
                Text(
                    text = hit.definitionText,
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.ink,
                )
            }

            if (hit.inlineImages.isNotEmpty()) {
                hit.inlineImages.forEach { bytes ->
                    val bitmap =
                        remember(bytes) {
                            runCatching {
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }.getOrNull()
                        }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                        )
                    }
                }
            }

            if (hit.crossReferences.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(UiR.string.lookup_cross_refs),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        hit.crossReferences.forEach { target ->
                            Surface(
                                onClick = { onSelectCrossRef(target) },
                                shape = CircleShape,
                                color = chrome.accentSoft,
                            ) {
                                Text(
                                    text = target,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chrome.accent,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LookupActionTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    bgColor: Color,
    fgColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    appIcon: ImageBitmap? = null,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (appIcon != null) {
                Image(
                    bitmap = appIcon,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = if (enabled) 1f else 0.4f,
                    modifier = Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)),
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) fgColor else fgColor.copy(alpha = 0.4f),
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) fgColor else fgColor.copy(alpha = 0.4f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val MAX_SUGGESTION_QUERY_LENGTH = 64
private const val MAX_SUGGESTION_TOKENS = 12
private val AMBIGUOUS_SUGGESTION_ALIASES =
    setOf("ko", "liberty", "liberties", "capture", "captures", "ladder")
private val GO_SINGLE_CHAR_SUGGESTIONS =
    setOf("夹", "扑", "尖", "跳", "飞", "冲", "断", "挤", "刺", "扳", "挖", "立", "拐", "曲", "虎", "劫", "粘", "挡", "托", "枷", "征", "渡")

internal fun lookupBundledDictionary(query: String): DictionaryMatch? = CustomDictionaryStore.lookup(query)?.takeIf { it.isExactMatch }

internal fun suggestBundledGoTerm(query: String): DictionaryMatch? = findBundledGoTerms(query).firstOrNull()

internal fun findBundledGoTerms(query: String): List<DictionaryMatch> {
    val normalized = CustomDictionaryRegistry.normalizeQuery(query)
    if (normalized.isEmpty() || normalized.length > MAX_SUGGESTION_QUERY_LENGTH) return emptyList()
    val tokens = normalized.split(' ').filter { it.isNotEmpty() }.take(MAX_SUGGESTION_TOKENS)
    if (tokens.size <= 1) {
        val isSingleNonAscii = tokens.size == 1 && tokens[0].any { it.code > 127 }
        if (isSingleNonAscii && tokens[0].length > 1) {
            return CustomDictionaryStore
                .findAllMatches(normalized, allowAlias = ::isUnambiguousSuggestionAlias)
                .filterNot { it.isExactMatch }
        }
        return emptyList()
    }

    // For spaced sentences, require at least one unambiguous Go alias before surfacing ambiguous words (like "capture").
    val matches = CustomDictionaryStore.findAllMatches(normalized, allowAlias = { true })
    if (matches.isEmpty()) return emptyList()
    val hasUnambiguous = matches.any { isUnambiguousSuggestionAlias(it.matchedAlias) }
    return if (hasUnambiguous) matches else emptyList()
}

private fun isUnambiguousSuggestionAlias(alias: String): Boolean {
    val isAscii = alias.all { it in 'a'..'z' || it in '0'..'9' || it == ' ' }
    return if (isAscii) {
        alias !in AMBIGUOUS_SUGGESTION_ALIASES
    } else {
        alias.length >= 2 || alias in GO_SINGLE_CHAR_SUGGESTIONS
    }
}

private fun openOfflineDictionary(
    context: Context,
    word: String,
): Boolean {
    if (word.isEmpty()) return false
    val processText =
        Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, word)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
    return runCatching {
        val handlers = context.packageManager.queryIntentActivities(processText, 0)
        if (handlers.isEmpty()) return false
        context.startActivity(Intent.createChooser(processText, context.getString(UiR.string.lookup_define_chooser)))
        true
    }.getOrDefault(false)
}

private fun openProcessTextTranslator(
    context: Context,
    text: String,
): Boolean {
    if (text.isEmpty()) return false
    val send =
        Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
    return runCatching {
        val handlers = context.packageManager.queryIntentActivities(send, 0)
        val translator =
            handlers.firstOrNull { info ->
                info.activityInfo.packageName.contains("translate", ignoreCase = true)
            } ?: return false
        send.setClassName(translator.activityInfo.packageName, translator.activityInfo.name)
        context.startActivity(send)
        true
    }.getOrDefault(false)
}

private fun openOnlineTranslationConsent(
    context: Context,
    selectedText: String,
    target: LookupTargetLanguage,
): Boolean {
    if (selectedText.isEmpty()) return false
    val encoded = java.net.URLEncoder.encode(selectedText, Charsets.UTF_8.name())
    val uri = android.net.Uri.parse("https://translate.google.com/?sl=auto&tl=${target.code}&text=$encoded&op=translate")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
