package com.linleon.reader.feature.reader.lookup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietDownloadButton
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietPopupMenu
import com.linleon.reader.core.ui.components.QuietPopupMenuDivider
import com.linleon.reader.core.ui.components.QuietPopupMenuItem
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.feature.reader.lookup.custom.CustomDictionaryStore
import com.linleon.reader.feature.reader.lookup.custom.DictionaryEntryCard
import com.linleon.reader.feature.reader.lookup.mdict.CatalogDictionaryItem
import com.linleon.reader.feature.reader.lookup.mdict.CatalogDownloadPhase
import com.linleon.reader.feature.reader.lookup.mdict.CatalogDownloadProgress
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryHit
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryStore
import com.linleon.reader.model.CustomDictionaryRegistry
import com.linleon.reader.model.DictionaryMatch
import com.linleon.reader.model.DictionaryVisual
import com.linleon.reader.model.ExternalDictionaryPlacement
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiTranslationResult
import kotlinx.coroutines.launch
import java.util.Locale
import com.linleon.reader.core.ui.R as UiR

/** Target languages supported by the lookup & translation popup. */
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

internal fun resolveDefinitionLanguageCode(
    preferredDefinitionLanguage: String,
    interfaceLanguage: LookupTargetLanguage,
): String {
    val normalized = preferredDefinitionLanguage.trim().lowercase(Locale.ROOT)
    return if (normalized.isNotEmpty()) normalized else interfaceLanguage.code
}

/**
 * Extracts up to [maxSenses] concise, deduplicated sense lines from a raw dictionary definition
 * for the compact first-view popup.
 */
internal fun extractCompactSenses(
    definitionText: String,
    maxSenses: Int = 2,
): List<String> {
    if (definitionText.isBlank() || maxSenses <= 0) return emptyList()
    val rawLines =
        definitionText
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
    val candidates =
        if (rawLines.size > 1) {
            rawLines
        } else {
            definitionText
                .split(Regex("\\s*[;；]\\s*"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }
    val seen = HashSet<String>()
    val result = ArrayList<String>(maxSenses)
    for (line in candidates) {
        val norm = line.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        if (seen.add(norm)) {
            result.add(line)
            if (result.size >= maxSenses) break
        }
    }
    return result
}

/**
 * Quiet Reader compact dictionary popup with expandable detail & AI translation sheet.
 *
 * - On a direct dictionary hit, opens in a compact, read-only definition view (headword,
 *   pronunciation if available, up to two short senses, source badge, and More).
 * - Expanding via More reveals:
 *   1. Local dictionary entries (or a Download dictionary prompt when none are installed).
 *   2. AI Translate (on-device model or configured Cloud API), or an inline setup prompt
 *      directing the user to install a capable model or add an API key.
 *   3. Bottom action bar with pinned external dictionary apps (or an External dictionaries
 *      button) plus a three-dots overflow menu for extra lookup and translation options.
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
    preferredDefinitionLanguage: String = "",
    sourceLanguage: String? = null,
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
    val catalogDownloadSuccessTemplate = stringResource(UiR.string.dict_catalog_download_success)
    val catalogDownloadFailedTemplate = stringResource(UiR.string.dict_catalog_download_failed)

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

    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    var query by remember(initialText) { mutableStateOf(initialText.trim()) }
    val trimmedQuery = query.trim()
    val queryHistory = remember(initialText) { mutableStateListOf<String>() }
    var isExpanded by remember(initialText) { mutableStateOf(false) }

    val interfaceLocale =
        remember(configuration) {
            val locales = configuration.locales
            if (locales.isEmpty) Locale.getDefault() else locales[0]
        }
    val interfaceLanguage = remember(interfaceLocale) { resolveInterfaceLookupLanguage(interfaceLocale) }
    val definitionLangCode =
        remember(preferredDefinitionLanguage, interfaceLanguage) {
            resolveDefinitionLanguageCode(preferredDefinitionLanguage, interfaceLanguage)
        }
    var selectedLanguage by remember { mutableStateOf<LookupTargetLanguage?>(null) }
    val targetLanguage = selectedLanguage ?: interfaceLanguage
    val activeCardLangCode = selectedLanguage?.code ?: definitionLangCode
    var onlineConsent by remember(trimmedQuery) { mutableStateOf(false) }
    var resultMessage by remember(trimmedQuery) { mutableStateOf<String?>(null) }
    var isAiTranslating by remember(trimmedQuery, targetLanguage) { mutableStateOf(false) }
    var aiTranslationResult by remember(trimmedQuery, targetLanguage) { mutableStateOf<LocalAiTranslationResult?>(null) }

    var externalHits by remember(trimmedQuery) { mutableStateOf<List<ExternalDictionaryHit>>(emptyList()) }
    var isExternalSearching by remember(trimmedQuery) { mutableStateOf(false) }
    var lookupSeq by remember(initialText) { mutableIntStateOf(0) }

    LaunchedEffect(trimmedQuery, definitionLangCode, externalState.installed, externalState.disabledIds) {
        val requestId = ++lookupSeq
        if (trimmedQuery.isEmpty() || externalState.installed.isEmpty()) {
            externalHits = emptyList()
            isExternalSearching = false
        } else {
            isExternalSearching = true
            val hits =
                ExternalDictionaryStore.lookupAll(
                    context = context,
                    query = trimmedQuery,
                    preferredDefinitionLanguage = definitionLangCode,
                )
            if (requestId == lookupSeq) {
                externalHits = hits
                isExternalSearching = false
            }
        }
    }

    val dictionaryMatches =
        remember(trimmedQuery, registryState.isLoaded, registryState.entryCount, registryState.aliasCount) {
            if (registryState.isLoaded && trimmedQuery.isNotEmpty()) {
                lookupAllBundledDictionary(trimmedQuery)
            } else {
                emptyList()
            }
        }
    val primaryBundledMatch = dictionaryMatches.firstOrNull()
    val hasAnyDirectMatch = primaryBundledMatch != null || externalHits.isNotEmpty()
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
    val installedCatalogIds =
        remember(externalState.installed) {
            externalState.installed.map { it.id }.toSet()
        }
    val suggestedCatalogDownloads =
        remember(trimmedQuery, installedCatalogIds, sourceLanguage, activeCardLangCode) {
            ExternalDictionaryApps.suggestCatalogDownloads(
                query = trimmedQuery,
                installedIds = installedCatalogIds,
                maxSuggestions = 2,
                sourceLanguage = sourceLanguage,
                targetLanguage = activeCardLangCode,
            )
        }
    val hasExternalHitInTargetLanguage =
        externalHits.any { it.definitionLanguage.equals(activeCardLangCode, ignoreCase = true) }
    val isDictionaryLoading =
        trimmedQuery.isNotEmpty() &&
            ((!registryState.isLoaded && registryState.lastError == null) || isExternalSearching)

    val showCompactView = hasAnyDirectMatch && !isExpanded

    fun navigateToCrossRef(target: String) {
        val cleaned = target.trim()
        if (cleaned.isEmpty() || cleaned.equals(trimmedQuery, ignoreCase = true)) return
        if (trimmedQuery.isNotEmpty()) {
            queryHistory.add(trimmedQuery)
        }
        query = cleaned
    }

    fun handleBackStep() {
        when {
            queryHistory.isNotEmpty() -> {
                query = queryHistory.removeAt(queryHistory.lastIndex)
            }
            isExpanded && hasAnyDirectMatch -> {
                isExpanded = false
            }
            else -> onDismiss()
        }
    }

    BackHandler(onBack = ::handleBackStep)

    val dialogShape = RoundedCornerShape(22.dp)
    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = if (showCompactView) QuietMaterialRole.FLOATING_MENU else QuietMaterialRole.MODAL_DIALOG,
        shape = dialogShape,
        maxHeight = if (showCompactView) 320.dp else 640.dp,
    ) {
        val chrome = chrome.adaptedForQuietGlass()
        if (showCompactView) {
            CompactDefinitionPopupContent(
                primaryBundledMatch = primaryBundledMatch,
                primaryExternalHit = externalHits.firstOrNull(),
                definitionLangCode = definitionLangCode,
                chrome = chrome,
                onExpand = { isExpanded = true },
                onDismiss = onDismiss,
            )
        } else {
            ExpandedLookupSheetContent(
                query = query,
                onQueryChange = {
                    isExpanded = true
                    query = it
                },
                trimmedQuery = trimmedQuery,
                canGoBack = queryHistory.isNotEmpty() || (isExpanded && hasAnyDirectMatch),
                onBack = ::handleBackStep,
                onDismiss = onDismiss,
                onOpenDictionarySettings = onOpenDictionarySettings,
                dictionaryMatches = dictionaryMatches,
                externalHits = externalHits,
                hasAnyDirectMatch = hasAnyDirectMatch,
                hasInstalledExternalDicts = externalState.installed.isNotEmpty(),
                externalLoaded = externalState.isLoaded,
                suggestedCatalogDownloads = suggestedCatalogDownloads,
                hasExternalHitInTargetLanguage = hasExternalHitInTargetLanguage,
                activeCatalogDownloads = externalState.activeDownloads,
                onDownloadCatalogItem = { item ->
                    ExternalDictionaryStore.downloadCatalogDictionary(
                        context = context,
                        item = item,
                        onComplete = { result ->
                            scope.launch {
                                result
                                    .onSuccess { dict ->
                                        resultMessage = catalogDownloadSuccessTemplate.format(dict.title, dict.entryCount)
                                    }.onFailure { err ->
                                        resultMessage =
                                            catalogDownloadFailedTemplate.format(
                                                err.message ?: err::class.simpleName.orEmpty(),
                                            )
                                    }
                            }
                        },
                    )
                },
                onCancelCatalogDownload = { dictId -> ExternalDictionaryStore.cancelDownload(dictId) },
                suggestedMatches = suggestedMatches,
                wordChips = wordChips,
                isDictionaryLoading = isDictionaryLoading,
                definitionLangCode = activeCardLangCode,
                selectedLanguage = selectedLanguage,
                onSelectLanguage = { selectedLanguage = it },
                targetLanguage = targetLanguage,
                aiAvailability = aiAvailability,
                isAiTranslating = isAiTranslating,
                aiTranslationResult = aiTranslationResult,
                onTranslateWithLocalAi =
                    onTranslateWithLocalAi?.let { translateFn ->
                        {
                            val textToTranslate = trimmedQuery
                            val lang = targetLanguage
                            isAiTranslating = true
                            aiTranslationResult = null
                            resultMessage = null
                            scope.launch {
                                val result =
                                    translateFn(
                                        textToTranslate,
                                        lang.englishName,
                                        lang.code,
                                    )
                                isAiTranslating = false
                                aiTranslationResult = result
                            }
                        }
                    },
                onCopyTranslation = { translated ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("translation", translated))
                    resultMessage = copiedTranslationMsg
                },
                onOpenLocalAiSettings = onOpenLocalAiSettings,
                visibleExternalApps = visibleExternalApps,
                onLaunchExternalApp = { app ->
                    val opened = ExternalDictionaryApps.launchApp(context, app, trimmedQuery)
                    resultMessage = if (opened) openedDictionaryMsg else noDictionaryAppMsg
                },
                onOpenOfflineDictionary = {
                    val opened = openOfflineDictionary(context, trimmedQuery)
                    resultMessage = if (opened) openedDictionaryMsg else noDictionaryAppMsg
                },
                onOpenOfflineTranslator = {
                    val opened = openProcessTextTranslator(context, trimmedQuery)
                    resultMessage = if (opened) openedTranslatorMsg else noTranslatorAppMsg
                },
                onlineConsent = onlineConsent,
                onOnlineConsentChange = { onlineConsent = it },
                onOpenOnlineTranslation = {
                    val opened = openOnlineTranslationConsent(context, trimmedQuery, targetLanguage)
                    resultMessage = if (opened) openedOnlineMsg else noBrowserMsg
                },
                onSelectCrossRef = ::navigateToCrossRef,
                resultMessage = resultMessage,
                chrome = chrome,
            )
        }
    }
}

@Composable
private fun CompactDefinitionPopupContent(
    primaryBundledMatch: DictionaryMatch?,
    primaryExternalHit: ExternalDictionaryHit?,
    definitionLangCode: String,
    chrome: QuietChromeTokens,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
) {
    val headword: String
    val reading: String
    val partOfSpeech: String
    val senses: List<String>
    val sourceLabel: String
    val hasVisualBoard: Boolean

    if (primaryExternalHit != null) {
        headword = primaryExternalHit.headword
        reading = primaryExternalHit.reading
        partOfSpeech = primaryExternalHit.partOfSpeech
        senses = extractCompactSenses(primaryExternalHit.definitionText, maxSenses = 2)
        sourceLabel = primaryExternalHit.dictionaryTitle
        hasVisualBoard = false
    } else if (primaryBundledMatch != null) {
        headword = primaryBundledMatch.entry.displayTitle(definitionLangCode)
        reading = primaryBundledMatch.entry.reading
        partOfSpeech = primaryBundledMatch.pack.resolveCategory(primaryBundledMatch.entry.category, definitionLangCode)
        senses = extractCompactSenses(primaryBundledMatch.entry.summary.resolve(definitionLangCode), maxSenses = 2)
        sourceLabel = primaryBundledMatch.pack.name.resolve(definitionLangCode)
        hasVisualBoard = primaryBundledMatch.entry.visual !is DictionaryVisual.None
    } else {
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = headword,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (reading.isNotBlank()) {
                        Text(
                            text = reading,
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = stringResource(UiR.string.action_done),
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (senses.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                senses.forEachIndexed { idx, sense ->
                    val lineText =
                        if (idx == 0 && partOfSpeech.isNotBlank() && !sense.startsWith(partOfSpeech, ignoreCase = true)) {
                            "$partOfSpeech · $sense"
                        } else {
                            sense
                        }
                    Text(
                        text = lineText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = chrome.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = sourceLabel,
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (hasVisualBoard) {
                    TextButton(
                        onClick = onExpand,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.lookup_view_board),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.accent,
                        )
                    }
                }
                TextButton(
                    onClick = onExpand,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(
                        text = stringResource(UiR.string.lookup_more),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.accent,
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Lucide.ChevronRight,
                        contentDescription = null,
                        tint = chrome.accent,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpandedLookupSheetContent(
    query: String,
    onQueryChange: (String) -> Unit,
    trimmedQuery: String,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onOpenDictionarySettings: (() -> Unit)?,
    dictionaryMatches: List<DictionaryMatch>,
    externalHits: List<ExternalDictionaryHit>,
    hasAnyDirectMatch: Boolean,
    hasInstalledExternalDicts: Boolean,
    externalLoaded: Boolean,
    suggestedCatalogDownloads: List<CatalogDictionaryItem>,
    hasExternalHitInTargetLanguage: Boolean,
    activeCatalogDownloads: Map<String, CatalogDownloadProgress>,
    onDownloadCatalogItem: (CatalogDictionaryItem) -> Unit,
    onCancelCatalogDownload: (String) -> Unit,
    suggestedMatches: List<DictionaryMatch>,
    wordChips: List<String>,
    isDictionaryLoading: Boolean,
    definitionLangCode: String,
    selectedLanguage: LookupTargetLanguage?,
    onSelectLanguage: (LookupTargetLanguage?) -> Unit,
    targetLanguage: LookupTargetLanguage,
    aiAvailability: LocalAiAvailability?,
    isAiTranslating: Boolean,
    aiTranslationResult: LocalAiTranslationResult?,
    onTranslateWithLocalAi: (() -> Unit)?,
    onCopyTranslation: (String) -> Unit,
    onOpenLocalAiSettings: (() -> Unit)?,
    visibleExternalApps: List<ExternalDictionaryApp>,
    onLaunchExternalApp: (ExternalDictionaryApp) -> Unit,
    onOpenOfflineDictionary: () -> Unit,
    onOpenOfflineTranslator: () -> Unit,
    onlineConsent: Boolean,
    onOnlineConsentChange: (Boolean) -> Unit,
    onOpenOnlineTranslation: () -> Unit,
    onSelectCrossRef: (String) -> Unit,
    resultMessage: String?,
    chrome: QuietChromeTokens,
) {
    val context = LocalContext.current
    var overflowExpanded by remember { mutableStateOf(false) }
    var showOnlineConsentRow by remember(trimmedQuery) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = if (canGoBack) 6.dp else 18.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (canGoBack) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Lucide.ArrowLeft,
                        contentDescription = stringResource(UiR.string.lookup_back),
                        tint = chrome.ink,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = stringResource(UiR.string.dictionary_and_translate),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
                modifier = Modifier.weight(1f),
            )
            if (onOpenDictionarySettings != null) {
                IconButton(
                    onClick = onOpenDictionarySettings,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        Lucide.Settings,
                        contentDescription = stringResource(UiR.string.dict_manage_title),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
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
            onValueChange = onQueryChange,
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
            // 1. Local dictionary hits (bundled + offline MDict / Free Catalog)
            dictionaryMatches.forEach { match ->
                DictionaryEntryCard(
                    match = match,
                    languageTag = definitionLangCode,
                )
            }

            if (externalHits.isNotEmpty()) {
                ExternalDictionaryHitCard(
                    hit = externalHits.first(),
                    chrome = chrome,
                    onSelectCrossRef = onSelectCrossRef,
                )
                if (externalHits.size > 1) {
                    Text(
                        text = stringResource(UiR.string.lookup_alt_sources),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = chrome.inkMuted,
                        modifier = Modifier.padding(start = 2.dp, top = 2.dp),
                    )
                    externalHits.drop(1).forEach { hit ->
                        ExternalDictionaryHitCard(
                            hit = hit,
                            chrome = chrome,
                            onSelectCrossRef = onSelectCrossRef,
                        )
                    }
                }
            }

            // Otherwise: suggestions, word chips, loading, or download-dictionary prompt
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
                                    val suggestedLabel = suggested.entry.title.resolve(definitionLangCode)
                                    Surface(
                                        onClick = { onQueryChange(suggested.matchedAlias) },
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
                                            onClick = { onQueryChange(word) },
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

            val showCatalogSuggestions =
                externalLoaded &&
                    suggestedCatalogDownloads.isNotEmpty() &&
                    (!hasAnyDirectMatch || (externalHits.isNotEmpty() && !hasExternalHitInTargetLanguage))
            if (showCatalogSuggestions) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = chrome.groupBg,
                    border = BorderStroke(1.dp, chrome.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.Download,
                                contentDescription = null,
                                tint = chrome.accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(UiR.string.lookup_download_dictionary),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.ink,
                                modifier = Modifier.weight(1f),
                            )
                            if (onOpenDictionarySettings != null) {
                                TextButton(onClick = onOpenDictionarySettings) {
                                    Text(
                                        text = stringResource(UiR.string.lookup_manage_dictionaries),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = chrome.accent,
                                    )
                                }
                            }
                        }
                        suggestedCatalogDownloads.forEachIndexed { idx, item ->
                            if (idx > 0) {
                                HorizontalDivider(thickness = 0.5.dp, color = chrome.borderSubtle)
                            }
                            val progress = activeCatalogDownloads[item.id]
                            val isIndexing = progress?.phase == CatalogDownloadPhase.INDEXING
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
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
                                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = item.languagePair,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = chrome.accent,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${item.approximateEntriesLabel} · ${item.approximateSizeLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chrome.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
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
                                    onClick = { onDownloadCatalogItem(item) },
                                    onCancel = { onCancelCatalogDownload(item.id) },
                                )
                            }
                        }
                    }
                }
            } else if (!hasAnyDirectMatch && !hasInstalledExternalDicts && externalLoaded && onOpenDictionarySettings != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = chrome.groupBg,
                    border = BorderStroke(1.dp, chrome.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.Download,
                            contentDescription = null,
                            tint = chrome.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.lookup_download_dictionary),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.ink,
                            )
                            Text(
                                text = stringResource(UiR.string.lookup_no_dict_for_pair),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                            )
                        }
                        TextButton(onClick = onOpenDictionarySettings) {
                            Text(
                                text = stringResource(UiR.string.lookup_manage_dictionaries),
                                color = chrome.accent,
                            )
                        }
                    }
                }
            }

            // 2. AI Translate section (local AI model or OpenAI-compatible Cloud API)
            if (onTranslateWithLocalAi != null || onOpenLocalAiSettings != null) {
                val aiReady = aiAvailability?.isAvailable == true
                if (aiReady && onTranslateWithLocalAi != null) {
                    LookupActionTile(
                        label =
                            if (isAiTranslating) {
                                stringResource(UiR.string.lookup_translating_local_ai)
                            } else {
                                stringResource(UiR.string.lookup_translate_local_ai, targetLanguage.label)
                            },
                        icon = Lucide.Sparkles,
                        enabled = trimmedQuery.isNotEmpty() && !isAiTranslating,
                        bgColor = chrome.accentSoft,
                        fgColor = chrome.accent,
                        onClick = onTranslateWithLocalAi,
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
                            onCopy = onCopyTranslation,
                            onOpenLocalAiSettings = onOpenLocalAiSettings,
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = chrome.groupBg,
                        border = BorderStroke(1.dp, chrome.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.Sparkles,
                                contentDescription = null,
                                tint = chrome.accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.lookup_ai_setup_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = chrome.ink,
                                )
                                Text(
                                    text = stringResource(UiR.string.lookup_ai_setup_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chrome.inkMuted,
                                )
                            }
                            val setupAction = onOpenLocalAiSettings ?: onTranslateWithLocalAi
                            if (setupAction != null) {
                                TextButton(onClick = setupAction) {
                                    Text(
                                        text = stringResource(UiR.string.lookup_ai_setup_action),
                                        color = chrome.accent,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Target language selector for AI translation & definition language override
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
                    onClick = { onSelectLanguage(null) },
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
                        onClick = { onSelectLanguage(lang) },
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

            // 3. Bottom bar: pinned external dictionary apps (or External dictionaries button) + ... overflow
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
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
                                    onClick = { onLaunchExternalApp(app) },
                                )
                            }
                        }
                    } else {
                        LookupActionTile(
                            label = stringResource(UiR.string.lookup_external_dictionaries),
                            icon = Lucide.BookOpen,
                            enabled = trimmedQuery.isNotEmpty(),
                            bgColor = chrome.groupBg,
                            fgColor = chrome.ink,
                            onClick = onOpenOfflineDictionary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Box {
                    Surface(
                        onClick = { overflowExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        color = chrome.groupBg,
                        modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 40.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.Ellipsis,
                                contentDescription = stringResource(UiR.string.lookup_more_options),
                                tint = chrome.ink,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    QuietPopupMenu(
                        expanded = overflowExpanded,
                        onDismissRequest = { overflowExpanded = false },
                        chrome = chrome,
                    ) {
                        if (visibleExternalApps.isNotEmpty()) {
                            QuietPopupMenuItem(
                                text = stringResource(UiR.string.lookup_external_dictionaries),
                                icon = Lucide.BookOpen,
                                chrome = chrome,
                                onClick = {
                                    overflowExpanded = false
                                    onOpenOfflineDictionary()
                                },
                            )
                        }
                        QuietPopupMenuItem(
                            text = stringResource(UiR.string.lookup_external_translator_app),
                            icon = Lucide.Languages,
                            chrome = chrome,
                            onClick = {
                                overflowExpanded = false
                                onOpenOfflineTranslator()
                            },
                        )
                        QuietPopupMenuItem(
                            text = stringResource(UiR.string.lookup_translate_online, targetLanguage.label),
                            icon = Lucide.Globe,
                            chrome = chrome,
                            onClick = {
                                overflowExpanded = false
                                if (onlineConsent) {
                                    onOpenOnlineTranslation()
                                } else {
                                    showOnlineConsentRow = true
                                }
                            },
                        )
                        if (onOpenDictionarySettings != null || onOpenLocalAiSettings != null) {
                            QuietPopupMenuDivider(chrome)
                        }
                        if (onOpenDictionarySettings != null) {
                            QuietPopupMenuItem(
                                text = stringResource(UiR.string.dict_manage_title),
                                icon = Lucide.Settings,
                                chrome = chrome,
                                onClick = {
                                    overflowExpanded = false
                                    onOpenDictionarySettings()
                                },
                            )
                        }
                        if (onOpenLocalAiSettings != null) {
                            QuietPopupMenuItem(
                                text = stringResource(UiR.string.settings_local_ai),
                                icon = Lucide.Sparkles,
                                chrome = chrome,
                                onClick = {
                                    overflowExpanded = false
                                    onOpenLocalAiSettings()
                                },
                            )
                        }
                    }
                }
            }

            // Explicit online consent row shown when requested from overflow menu
            if (showOnlineConsentRow || onlineConsent) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .toggleable(
                                value = onlineConsent,
                                role = Role.Checkbox,
                                onValueChange = onOnlineConsentChange,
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
                        onClick = onOpenOnlineTranslation,
                        enabled = trimmedQuery.isNotEmpty(),
                    ) {
                        Text(
                            text = stringResource(UiR.string.lookup_translate_online, targetLanguage.label),
                            color = chrome.accent,
                        )
                    }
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

internal fun lookupAllBundledDictionary(query: String): List<DictionaryMatch> = CustomDictionaryStore.lookupAllExact(query)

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
