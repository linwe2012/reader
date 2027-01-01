package com.linleon.reader.feature.reader.lookup

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Volume2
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
import com.linleon.reader.model.ExternalDictionaryPlacement
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiTranslationResult
import com.linleon.reader.model.resolveDictionaryPackLanguage
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.util.Locale
import com.linleon.reader.core.ui.R as UiR

/** Target languages supported by the lookup & translation popup. */
enum class LookupTargetLanguage(
    val code: String,
    val label: String,
    val englishName: String,
    val shortBadge: String,
) {
    ENGLISH("en", "English", "English", "EN"),
    CHINESE("zh", "中文", "Simplified Chinese", "ZH"),
    SPANISH("es", "Español", "Spanish", "ES"),
    JAPANESE("ja", "日本語", "Japanese", "JA"),
    FRENCH("fr", "Français", "French", "FR"),
    ;

    fun toLocale(): Locale =
        when (this) {
            ENGLISH -> Locale.US
            CHINESE -> Locale.SIMPLIFIED_CHINESE
            SPANISH -> Locale("es")
            JAPANESE -> Locale.JAPANESE
            FRENCH -> Locale.FRENCH
        }

    companion object {
        fun fromCode(code: String?): LookupTargetLanguage? {
            val norm =
                code
                    ?.trim()
                    ?.lowercase(Locale.ROOT)
                    ?.substringBefore('-')
                    ?.substringBefore('_')
                    .orEmpty()
            return entries.firstOrNull { it.code == norm }
        }
    }
}

private enum class LookupTab {
    LOCAL_DICT,
    AI_TRANSLATE,
    WEB_SEARCH,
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
 * Extracts up to [maxSenses] concise, deduplicated sense lines from a raw dictionary definition.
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

internal data class ParsedDefinitionCardContent(
    val senses: List<String>,
    val examples: List<String>,
)

internal fun parseDefinitionForCard(definitionText: String): ParsedDefinitionCardContent {
    if (definitionText.isBlank()) return ParsedDefinitionCardContent(emptyList(), emptyList())
    val rawLines =
        definitionText
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
    val senses = mutableListOf<String>()
    val examples = mutableListOf<String>()
    for (line in rawLines) {
        val isQuoted =
            (line.startsWith("\"") && line.endsWith("\"")) ||
                (line.startsWith("“") && line.endsWith("”")) ||
                line.startsWith("e.g.", ignoreCase = true) ||
                line.startsWith("Example:", ignoreCase = true) ||
                line.startsWith("例:") ||
                line.startsWith("例：")
        if (isQuoted && senses.isNotEmpty()) {
            examples.add(line)
        } else {
            senses.add(line)
        }
    }
    return ParsedDefinitionCardContent(senses = senses, examples = examples)
}

private fun detectSourceLanguageCode(
    query: String,
    bookSourceLanguage: String?,
): String {
    val fromBook = LookupTargetLanguage.fromCode(bookSourceLanguage)?.code
    if (fromBook != null) return fromBook
    val hasCjk = query.any { ch -> Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN }
    val hasKana =
        query.any { ch ->
            val script = Character.UnicodeScript.of(ch.code)
            script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA
        }
    return when {
        hasKana -> LookupTargetLanguage.JAPANESE.code
        hasCjk -> LookupTargetLanguage.CHINESE.code
        else -> LookupTargetLanguage.ENGLISH.code
    }
}

private fun languageBadgeLabel(langCode: String): String =
    when (langCode.trim().lowercase(Locale.ROOT).substringBefore('-')) {
        "zh" -> "中文"
        "ja" -> "日本語"
        "es" -> "ES"
        "fr" -> "FR"
        "en" -> "EN"
        else ->
            langCode
                .trim()
                .uppercase(Locale.ROOT)
                .take(4)
                .ifBlank { "DICT" }
    }

/**
 * Quiet Reader tabbed dictionary & translation modal dialog.
 *
 * Opens directly into the full tabbed view (no separate compact/board preview gate):
 * - Header: bold headword (tap to search/edit), pronunciation button, IPA reading, search, settings, close.
 * - Language bar: Source (`Auto`) -> active target language pills + `+ Lang` picker (controls both
 *   offline dictionary prioritization/suggestions and the display language of special/bundled cards).
 * - Segmented tabs: `Local Dict`, `AI Translate`, `Web Search`.
 * - Scrollable tab body with full inline definition & interactive Go board cards plus dashed
 *   Suggested Offline Dictionaries section.
 * - Sticky bottom footer with `EXTERNAL:` app/web shortcuts and Copy button.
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
    dictionaryPackLanguages: Map<String, String> = emptyMap(),
    onSetDictionaryPackLanguage: ((packId: String, langCode: String) -> Unit)? = null,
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
    val copiedMsg = stringResource(UiR.string.lookup_copied)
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
    var isEditingQuery by remember(initialText) { mutableStateOf(initialText.isBlank()) }
    var activeTab by remember(initialText) { mutableStateOf(LookupTab.LOCAL_DICT) }

    val interfaceLocale =
        remember(configuration) {
            val locales = configuration.locales
            if (locales.isEmpty) Locale.getDefault() else locales[0]
        }
    val interfaceLanguage = remember(interfaceLocale) { resolveInterfaceLookupLanguage(interfaceLocale) }
    val defaultDefLangCode =
        remember(preferredDefinitionLanguage, interfaceLanguage) {
            resolveDefinitionLanguageCode(preferredDefinitionLanguage, interfaceLanguage)
        }

    var selectedSourceLang by remember { mutableStateOf<LookupTargetLanguage?>(null) }
    val effectiveSourceLangCode =
        remember(selectedSourceLang, trimmedQuery, sourceLanguage) {
            selectedSourceLang?.code ?: detectSourceLanguageCode(trimmedQuery, sourceLanguage)
        }

    val initialTargetLangs =
        remember(defaultDefLangCode, interfaceLanguage) {
            val primary = LookupTargetLanguage.fromCode(defaultDefLangCode) ?: interfaceLanguage
            buildList {
                add(primary)
                if (primary != LookupTargetLanguage.ENGLISH) {
                    add(LookupTargetLanguage.ENGLISH)
                } else if (interfaceLanguage != primary) {
                    add(interfaceLanguage)
                }
            }
        }
    val activeTargetLanguages =
        remember(initialTargetLangs) {
            mutableStateListOf<LookupTargetLanguage>().apply { addAll(initialTargetLangs) }
        }
    var primaryTargetLanguage by remember(initialTargetLangs) {
        mutableStateOf(initialTargetLangs.first())
    }
    var userPickedSheetLanguage by remember(initialText) { mutableStateOf(false) }
    val localPackLangOverrides = remember(initialText) { mutableStateMapOf<String, String>() }
    val effectivePackLanguages = dictionaryPackLanguages + localPackLangOverrides
    val activeCardLangCode = primaryTargetLanguage.code
    val resolvePackLang: (DictionaryMatch) -> String = { match ->
        if (userPickedSheetLanguage) {
            activeCardLangCode
        } else {
            resolveDictionaryPackLanguage(
                packId = match.pack.packId,
                supportedLanguages = match.pack.supportedLanguages(),
                packLanguages = effectivePackLanguages,
                preferredDefinitionLanguage = preferredDefinitionLanguage,
                interfaceLanguageTag = interfaceLanguage.code,
            )
        }
    }
    val handleSelectPackLanguage: (String, String) -> Unit = { packId, langCode ->
        userPickedSheetLanguage = false
        localPackLangOverrides[packId] = langCode
        onSetDictionaryPackLanguage?.invoke(packId, langCode)
    }

    var onlineConsent by remember(trimmedQuery) { mutableStateOf(false) }
    var resultMessage by remember(trimmedQuery) { mutableStateOf<String?>(null) }
    var isAiTranslating by remember(trimmedQuery, primaryTargetLanguage) { mutableStateOf(false) }
    var aiTranslationResult by remember(trimmedQuery, primaryTargetLanguage) { mutableStateOf<LocalAiTranslationResult?>(null) }

    var externalHits by remember(trimmedQuery) { mutableStateOf<List<ExternalDictionaryHit>>(emptyList()) }
    var isExternalSearching by remember(trimmedQuery) { mutableStateOf(false) }
    var lookupSeq by remember(initialText) { mutableIntStateOf(0) }

    // Lazily initialized Android TextToSpeech for headword pronunciation.
    var ttsInstance by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        onDispose {
            runCatching {
                ttsInstance?.stop()
                ttsInstance?.shutdown()
            }
            ttsInstance = null
            ttsReady = false
        }
    }

    fun speakQuery(text: String) {
        val word = text.trim()
        if (word.isEmpty()) return
        val locale = LookupTargetLanguage.fromCode(effectiveSourceLangCode)?.toLocale() ?: Locale.US
        val existing = ttsInstance
        if (existing != null && ttsReady) {
            runCatching {
                existing.language = locale
                existing.speak(word, TextToSpeech.QUEUE_FLUSH, null, "lookup_pronounce")
            }
            return
        }
        runCatching {
            var engine: TextToSpeech? = null
            engine =
                TextToSpeech(context.applicationContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ttsReady = true
                        runCatching {
                            engine?.language = locale
                            engine?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "lookup_pronounce")
                        }
                    }
                }
            ttsInstance = engine
        }
    }

    LaunchedEffect(trimmedQuery, activeCardLangCode, externalState.installed, externalState.disabledIds) {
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
                    preferredDefinitionLanguage = activeCardLangCode,
                )
            if (requestId == lookupSeq) {
                externalHits = hits
                isExternalSearching = false
            }
        }
    }

    val activeTargetCodes = activeTargetLanguages.map { it.code }.toList()
    val orderedExternalHits =
        remember(externalHits, activeTargetCodes, primaryTargetLanguage) {
            if (externalHits.size <= 1) {
                externalHits
            } else {
                externalHits.sortedWith(
                    compareBy<ExternalDictionaryHit> { hit ->
                        val lang = hit.definitionLanguage.lowercase(Locale.ROOT)
                        when {
                            lang == primaryTargetLanguage.code -> 0
                            lang in activeTargetCodes -> 1 + activeTargetCodes.indexOf(lang)
                            else -> 100
                        }
                    },
                )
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
    val hasAnyDirectMatch = primaryBundledMatch != null || orderedExternalHits.isNotEmpty()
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
    val hitLangCodes =
        remember(orderedExternalHits) {
            orderedExternalHits.map { it.definitionLanguage.lowercase(Locale.ROOT) }.toSet()
        }
    val suggestedCatalogDownloads =
        remember(trimmedQuery, installedCatalogIds, effectiveSourceLangCode, activeTargetCodes, hitLangCodes) {
            val missingTargets = activeTargetCodes.filter { it !in hitLangCodes }
            val langsToQuery = if (missingTargets.isNotEmpty()) missingTargets else listOf(activeCardLangCode)
            val combined = LinkedHashMap<String, CatalogDictionaryItem>()
            for (targetCode in langsToQuery) {
                val items =
                    ExternalDictionaryApps.suggestCatalogDownloads(
                        query = trimmedQuery,
                        installedIds = installedCatalogIds,
                        maxSuggestions = 2,
                        sourceLanguage = effectiveSourceLangCode,
                        targetLanguage = targetCode,
                    )
                for (item in items) {
                    combined.putIfAbsent(item.id, item)
                }
            }
            combined.values.take(2).toList()
        }
    val hasMissingActiveLangHit =
        activeTargetCodes.any { it !in hitLangCodes }
    val isDictionaryLoading =
        trimmedQuery.isNotEmpty() &&
            ((!registryState.isLoaded && registryState.lastError == null) || isExternalSearching)

    fun navigateToCrossRef(target: String) {
        val cleaned = target.trim()
        if (cleaned.isEmpty() || cleaned.equals(trimmedQuery, ignoreCase = true)) return
        if (trimmedQuery.isNotEmpty()) {
            queryHistory.add(trimmedQuery)
        }
        query = cleaned
        isEditingQuery = false
    }

    fun handleBackStep() {
        when {
            queryHistory.isNotEmpty() -> {
                query = queryHistory.removeAt(queryHistory.lastIndex)
            }
            else -> onDismiss()
        }
    }

    fun copyToClipboard(
        label: String,
        value: String,
        message: String,
    ) {
        if (value.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        resultMessage = message
    }

    BackHandler(onBack = ::handleBackStep)

    val dialogShape = RoundedCornerShape(22.dp)
    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = dialogShape,
        maxHeight = 640.dp,
    ) {
        val dialogChrome = chrome.adaptedForQuietGlass()
        TabbedLookupSheetContent(
            query = query,
            onQueryChange = { query = it },
            trimmedQuery = trimmedQuery,
            isEditingQuery = isEditingQuery,
            onToggleEditQuery = { isEditingQuery = !isEditingQuery },
            canGoBack = queryHistory.isNotEmpty(),
            onBack = ::handleBackStep,
            onDismiss = onDismiss,
            onSpeak = { speakQuery(trimmedQuery) },
            onOpenDictionarySettings = onOpenDictionarySettings,
            selectedSourceLang = selectedSourceLang,
            effectiveSourceLangCode = effectiveSourceLangCode,
            onSelectSourceLang = { selectedSourceLang = it },
            activeTargetLanguages = activeTargetLanguages,
            primaryTargetLanguage = primaryTargetLanguage,
            onTapTargetLanguage = { lang ->
                userPickedSheetLanguage = true
                primaryTargetLanguage = lang
            },
            onToggleTargetLanguage = { lang ->
                if (lang in activeTargetLanguages) {
                    if (activeTargetLanguages.size > 1) {
                        activeTargetLanguages.remove(lang)
                        if (primaryTargetLanguage == lang) {
                            primaryTargetLanguage = activeTargetLanguages.first()
                        }
                    }
                } else {
                    activeTargetLanguages.add(lang)
                    userPickedSheetLanguage = true
                    primaryTargetLanguage = lang
                }
            },
            activeTab = activeTab,
            onSelectTab = { activeTab = it },
            dictionaryMatches = dictionaryMatches,
            externalHits = orderedExternalHits,
            hasAnyDirectMatch = hasAnyDirectMatch,
            hasInstalledExternalDicts = externalState.installed.isNotEmpty(),
            externalLoaded = externalState.isLoaded,
            suggestedCatalogDownloads = suggestedCatalogDownloads,
            hasMissingActiveLangHit = hasMissingActiveLangHit,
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
            resolvePackLang = resolvePackLang,
            onSelectPackLanguage = handleSelectPackLanguage,
            aiAvailability = aiAvailability,
            isAiTranslating = isAiTranslating,
            aiTranslationResult = aiTranslationResult,
            onTranslateWithLocalAi =
                onTranslateWithLocalAi?.let { translateFn ->
                    {
                        val textToTranslate = trimmedQuery
                        val lang = primaryTargetLanguage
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
                copyToClipboard("translation", translated, copiedTranslationMsg)
            },
            onCopyPrimaryContent = {
                val textToCopy =
                    when {
                        activeTab == LookupTab.AI_TRANSLATE &&
                            aiTranslationResult?.success == true &&
                            !aiTranslationResult?.translatedText.isNullOrBlank() ->
                            aiTranslationResult!!.translatedText
                        orderedExternalHits.isNotEmpty() ->
                            orderedExternalHits.first().let { "${it.headword}\n${it.definitionText}".trim() }
                        primaryBundledMatch != null ->
                            primaryBundledMatch.entry.summary.resolve(resolvePackLang(primaryBundledMatch))
                        else -> trimmedQuery
                    }
                copyToClipboard("lookup", textToCopy, copiedMsg)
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
                val opened = openOnlineTranslationConsent(context, trimmedQuery, primaryTargetLanguage)
                resultMessage = if (opened) openedOnlineMsg else noBrowserMsg
            },
            onOpenWebSearch = { searchQuery ->
                val opened = openSystemWebSearch(context, searchQuery)
                resultMessage = if (opened) openedOnlineMsg else noBrowserMsg
            },
            onSelectCrossRef = ::navigateToCrossRef,
            resultMessage = resultMessage,
            chrome = dialogChrome,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabbedLookupSheetContent(
    query: String,
    onQueryChange: (String) -> Unit,
    trimmedQuery: String,
    isEditingQuery: Boolean,
    onToggleEditQuery: () -> Unit,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onSpeak: () -> Unit,
    onOpenDictionarySettings: (() -> Unit)?,
    selectedSourceLang: LookupTargetLanguage?,
    effectiveSourceLangCode: String,
    onSelectSourceLang: (LookupTargetLanguage?) -> Unit,
    activeTargetLanguages: List<LookupTargetLanguage>,
    primaryTargetLanguage: LookupTargetLanguage,
    onTapTargetLanguage: (LookupTargetLanguage) -> Unit,
    onToggleTargetLanguage: (LookupTargetLanguage) -> Unit,
    activeTab: LookupTab,
    onSelectTab: (LookupTab) -> Unit,
    dictionaryMatches: List<DictionaryMatch>,
    externalHits: List<ExternalDictionaryHit>,
    hasAnyDirectMatch: Boolean,
    hasInstalledExternalDicts: Boolean,
    externalLoaded: Boolean,
    suggestedCatalogDownloads: List<CatalogDictionaryItem>,
    hasMissingActiveLangHit: Boolean,
    activeCatalogDownloads: Map<String, CatalogDownloadProgress>,
    onDownloadCatalogItem: (CatalogDictionaryItem) -> Unit,
    onCancelCatalogDownload: (String) -> Unit,
    suggestedMatches: List<DictionaryMatch>,
    wordChips: List<String>,
    isDictionaryLoading: Boolean,
    definitionLangCode: String,
    resolvePackLang: (DictionaryMatch) -> String,
    onSelectPackLanguage: (packId: String, langCode: String) -> Unit,
    aiAvailability: LocalAiAvailability?,
    isAiTranslating: Boolean,
    aiTranslationResult: LocalAiTranslationResult?,
    onTranslateWithLocalAi: (() -> Unit)?,
    onCopyTranslation: (String) -> Unit,
    onCopyPrimaryContent: () -> Unit,
    onOpenLocalAiSettings: (() -> Unit)?,
    visibleExternalApps: List<ExternalDictionaryApp>,
    onLaunchExternalApp: (ExternalDictionaryApp) -> Unit,
    onOpenOfflineDictionary: () -> Unit,
    onOpenOfflineTranslator: () -> Unit,
    onlineConsent: Boolean,
    onOnlineConsentChange: (Boolean) -> Unit,
    onOpenOnlineTranslation: () -> Unit,
    onOpenWebSearch: (String) -> Unit,
    onSelectCrossRef: (String) -> Unit,
    resultMessage: String?,
    chrome: QuietChromeTokens,
) {
    val context = LocalContext.current

    val primaryHit = externalHits.firstOrNull()
    val primaryBundled = dictionaryMatches.firstOrNull()
    val displayHeadword =
        when {
            primaryHit != null -> primaryHit.headword
            primaryBundled != null -> primaryBundled.entry.displayTitle(resolvePackLang(primaryBundled))
            trimmedQuery.isNotEmpty() -> trimmedQuery
            else -> stringResource(UiR.string.dictionary_and_translate)
        }
    val displayReading =
        when {
            primaryHit != null && primaryHit.reading.isNotBlank() -> primaryHit.reading
            primaryBundled != null && primaryBundled.entry.reading.isNotBlank() -> primaryBundled.entry.reading
            else -> ""
        }

    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        // 1. Header: headword + speaker + IPA + search/settings/close
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (canGoBack) 8.dp else 16.dp,
                        end = 8.dp,
                        top = 12.dp,
                        bottom = 4.dp,
                    ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (canGoBack) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Lucide.ArrowLeft,
                        contentDescription = stringResource(UiR.string.lookup_back),
                        tint = chrome.ink,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = displayHeadword,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onToggleEditQuery),
                )
                if (trimmedQuery.isNotEmpty()) {
                    Surface(
                        onClick = onSpeak,
                        shape = RoundedCornerShape(9.dp),
                        color = chrome.groupBg,
                        border = BorderStroke(1.dp, chrome.borderSubtle),
                        modifier = Modifier.size(30.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Lucide.Volume2,
                                contentDescription = stringResource(UiR.string.lookup_pronounce),
                                tint = chrome.inkMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
                if (displayReading.isNotBlank()) {
                    Text(
                        text = displayReading,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            IconButton(
                onClick = onToggleEditQuery,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Lucide.Search,
                    contentDescription = stringResource(UiR.string.lookup_search_placeholder),
                    tint = if (isEditingQuery) chrome.ink else chrome.inkMuted,
                    modifier = Modifier.size(17.dp),
                )
            }
            if (onOpenDictionarySettings != null) {
                IconButton(
                    onClick = onOpenDictionarySettings,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Lucide.Settings,
                        contentDescription = stringResource(UiR.string.dict_manage_title),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = stringResource(UiR.string.action_done),
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Optional inline search editor (toggled by tapping headword or search icon)
        if (isEditingQuery || trimmedQuery.isEmpty()) {
            QuietSearchBox(
                value = query,
                onValueChange = onQueryChange,
                placeholder = stringResource(UiR.string.lookup_search_placeholder),
                chrome = chrome,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        // 2. Segmented Tab Bar: Local Dict | AI Translate | Web Search
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = chrome.groupBg,
            border = BorderStroke(1.dp, chrome.borderSubtle),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LookupSegmentedTab(
                    label = stringResource(UiR.string.lookup_tab_local_dict),
                    icon = Lucide.BookOpen,
                    selected = activeTab == LookupTab.LOCAL_DICT,
                    chrome = chrome,
                    onClick = { onSelectTab(LookupTab.LOCAL_DICT) },
                    modifier = Modifier.weight(1f),
                )
                LookupSegmentedTab(
                    label = stringResource(UiR.string.lookup_tab_ai_translate),
                    icon = Lucide.Sparkles,
                    selected = activeTab == LookupTab.AI_TRANSLATE,
                    chrome = chrome,
                    onClick = { onSelectTab(LookupTab.AI_TRANSLATE) },
                    modifier = Modifier.weight(1f),
                )
                LookupSegmentedTab(
                    label = stringResource(UiR.string.lookup_tab_web_search),
                    icon = Lucide.Globe,
                    selected = activeTab == LookupTab.WEB_SEARCH,
                    chrome = chrome,
                    onClick = { onSelectTab(LookupTab.WEB_SEARCH) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 3. Scrollable Tab Body
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            when (activeTab) {
                LookupTab.LOCAL_DICT -> {
                    LocalDictTabContent(
                        trimmedQuery = trimmedQuery,
                        activeTargetLanguages = activeTargetLanguages,
                        primaryTargetLanguage = primaryTargetLanguage,
                        onTapTargetLanguage = onTapTargetLanguage,
                        onToggleTargetLanguage = onToggleTargetLanguage,
                        dictionaryMatches = dictionaryMatches,
                        externalHits = externalHits,
                        hasAnyDirectMatch = hasAnyDirectMatch,
                        hasInstalledExternalDicts = hasInstalledExternalDicts,
                        externalLoaded = externalLoaded,
                        suggestedCatalogDownloads = suggestedCatalogDownloads,
                        hasMissingActiveLangHit = hasMissingActiveLangHit,
                        activeCatalogDownloads = activeCatalogDownloads,
                        onDownloadCatalogItem = onDownloadCatalogItem,
                        onCancelCatalogDownload = onCancelCatalogDownload,
                        suggestedMatches = suggestedMatches,
                        wordChips = wordChips,
                        isDictionaryLoading = isDictionaryLoading,
                        definitionLangCode = definitionLangCode,
                        resolvePackLang = resolvePackLang,
                        onSelectPackLanguage = onSelectPackLanguage,
                        onQueryChange = onQueryChange,
                        onSelectCrossRef = onSelectCrossRef,
                        onOpenDictionarySettings = onOpenDictionarySettings,
                        chrome = chrome,
                    )
                }
                LookupTab.AI_TRANSLATE -> {
                    AiTranslateTabContent(
                        trimmedQuery = trimmedQuery,
                        selectedSourceLang = selectedSourceLang,
                        effectiveSourceLangCode = effectiveSourceLangCode,
                        onSelectSourceLang = onSelectSourceLang,
                        activeTargetLanguages = activeTargetLanguages,
                        targetLanguage = primaryTargetLanguage,
                        onTapTargetLanguage = onTapTargetLanguage,
                        onToggleTargetLanguage = onToggleTargetLanguage,
                        aiAvailability = aiAvailability,
                        isAiTranslating = isAiTranslating,
                        aiTranslationResult = aiTranslationResult,
                        onTranslateWithLocalAi = onTranslateWithLocalAi,
                        onCopyTranslation = onCopyTranslation,
                        onOpenLocalAiSettings = onOpenLocalAiSettings,
                        chrome = chrome,
                    )
                }
                LookupTab.WEB_SEARCH -> {
                    WebSearchTabContent(
                        trimmedQuery = trimmedQuery,
                        selectedSourceLang = selectedSourceLang,
                        effectiveSourceLangCode = effectiveSourceLangCode,
                        onSelectSourceLang = onSelectSourceLang,
                        activeTargetLanguages = activeTargetLanguages,
                        targetLanguage = primaryTargetLanguage,
                        onTapTargetLanguage = onTapTargetLanguage,
                        onToggleTargetLanguage = onToggleTargetLanguage,
                        onlineConsent = onlineConsent,
                        onOnlineConsentChange = onOnlineConsentChange,
                        onOpenOnlineTranslation = onOpenOnlineTranslation,
                        onOpenWebSearch = onOpenWebSearch,
                        onOpenOfflineTranslator = onOpenOfflineTranslator,
                        chrome = chrome,
                    )
                }
            }

            if (resultMessage != null) {
                Text(
                    text = resultMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                )
            }
        }

        // 5. Sticky Bottom Footer: EXTERNAL: [chips...] [Copy]
        HorizontalDivider(thickness = 1.dp, color = chrome.borderSubtle)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(UiR.string.lookup_external_label).uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.7.sp,
                color = chrome.inkMuted,
                maxLines = 1,
            )

            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                visibleExternalApps.forEach { app ->
                    val appIcon =
                        remember(app.id) {
                            ExternalDictionaryApps.loadAppIcon(context, app, sizePx = 48)
                        }
                    ExternalFooterChip(
                        label = app.label,
                        appIcon = appIcon,
                        showExternalGlyph = false,
                        enabled = trimmedQuery.isNotEmpty(),
                        chrome = chrome,
                        onClick = { onLaunchExternalApp(app) },
                    )
                }

                if (visibleExternalApps.isEmpty()) {
                    ExternalFooterChip(
                        label = stringResource(UiR.string.lookup_external_dictionaries),
                        appIcon = null,
                        showExternalGlyph = false,
                        enabled = trimmedQuery.isNotEmpty(),
                        chrome = chrome,
                        onClick = onOpenOfflineDictionary,
                    )
                }

                ExternalFooterChip(
                    label = stringResource(UiR.string.lookup_web_wiktionary),
                    appIcon = null,
                    showExternalGlyph = true,
                    enabled = trimmedQuery.isNotEmpty(),
                    chrome = chrome,
                    onClick = { onOpenWebSearch("Wiktionary $trimmedQuery") },
                )
                ExternalFooterChip(
                    label = stringResource(UiR.string.lookup_web_deepl),
                    appIcon = null,
                    showExternalGlyph = true,
                    enabled = trimmedQuery.isNotEmpty(),
                    chrome = chrome,
                    onClick = { onOpenWebSearch("DeepL translate $trimmedQuery") },
                )
                ExternalFooterChip(
                    label = stringResource(UiR.string.lookup_web_merriam_webster),
                    appIcon = null,
                    showExternalGlyph = true,
                    enabled = trimmedQuery.isNotEmpty(),
                    chrome = chrome,
                    onClick = { onOpenWebSearch("Merriam-Webster $trimmedQuery") },
                )
            }

            IconButton(
                onClick = onCopyPrimaryContent,
                enabled = trimmedQuery.isNotEmpty(),
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Lucide.Copy,
                    contentDescription = stringResource(UiR.string.lookup_copy_definition),
                    tint = if (trimmedQuery.isNotEmpty()) chrome.inkMuted else chrome.inkMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun LookupSegmentedTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) chrome.card else Color.Transparent,
        border = if (selected) BorderStroke(0.5.dp, chrome.borderSubtle) else null,
        modifier = modifier.height(34.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) chrome.ink else chrome.inkMuted,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) chrome.ink else chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LookupTargetLanguageRow(
    activeTargetLanguages: List<LookupTargetLanguage>,
    primaryTargetLanguage: LookupTargetLanguage,
    onTapTargetLanguage: (LookupTargetLanguage) -> Unit,
    onToggleTargetLanguage: (LookupTargetLanguage) -> Unit,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    var addLangMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (lang in activeTargetLanguages) {
            val isPrimary = lang == primaryTargetLanguage
            Surface(
                onClick = { onTapTargetLanguage(lang) },
                shape = RoundedCornerShape(8.dp),
                color = if (isPrimary) chrome.card else chrome.groupBg,
                border =
                    BorderStroke(
                        width = 1.dp,
                        color =
                            if (isPrimary) {
                                chrome.borderSubtle
                            } else {
                                chrome.borderSubtle.copy(alpha = 0.6f)
                            },
                    ),
            ) {
                Text(
                    text = lang.shortBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isPrimary) chrome.ink else chrome.inkMuted,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }

        Box {
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .dashedRoundedBorder(
                            color = chrome.borderSubtle,
                            cornerRadius = 8.dp,
                            strokeWidth = 1.dp,
                        ).clickable { addLangMenuExpanded = true }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.lookup_add_lang),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = chrome.inkMuted,
                    maxLines = 1,
                )
            }
            QuietPopupMenu(
                expanded = addLangMenuExpanded,
                onDismissRequest = { addLangMenuExpanded = false },
                chrome = chrome,
            ) {
                for (lang in LookupTargetLanguage.entries) {
                    val selected = lang in activeTargetLanguages
                    QuietPopupMenuItem(
                        text = "${lang.shortBadge} · ${lang.label}",
                        icon = Lucide.Languages,
                        chrome = chrome,
                        trailingContent =
                            if (selected) {
                                {
                                    Icon(
                                        imageVector = Lucide.Check,
                                        contentDescription = null,
                                        tint = chrome.ink,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                        onClick = {
                            addLangMenuExpanded = false
                            onToggleTargetLanguage(lang)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LookupTranslationLanguageRow(
    selectedSourceLang: LookupTargetLanguage?,
    effectiveSourceLangCode: String,
    onSelectSourceLang: (LookupTargetLanguage?) -> Unit,
    activeTargetLanguages: List<LookupTargetLanguage>,
    primaryTargetLanguage: LookupTargetLanguage,
    onTapTargetLanguage: (LookupTargetLanguage) -> Unit,
    onToggleTargetLanguage: (LookupTargetLanguage) -> Unit,
    chrome: QuietChromeTokens,
) {
    var sourceMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            val sourceLabel =
                if (selectedSourceLang == null) {
                    "${effectiveSourceLangCode.uppercase(Locale.ROOT)} (${stringResource(UiR.string.lookup_lang_auto)})"
                } else {
                    selectedSourceLang.shortBadge
                }
            Surface(
                onClick = { sourceMenuExpanded = true },
                shape = RoundedCornerShape(8.dp),
                color = chrome.groupBg,
                border = BorderStroke(1.dp, chrome.borderSubtle),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = chrome.ink,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Lucide.ChevronDown,
                        contentDescription = null,
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
            QuietPopupMenu(
                expanded = sourceMenuExpanded,
                onDismissRequest = { sourceMenuExpanded = false },
                chrome = chrome,
            ) {
                QuietPopupMenuItem(
                    text = "${effectiveSourceLangCode.uppercase(Locale.ROOT)} (${stringResource(UiR.string.lookup_lang_auto)})",
                    icon = Lucide.Languages,
                    chrome = chrome,
                    trailingContent =
                        if (selectedSourceLang == null) {
                            {
                                Icon(
                                    imageVector = Lucide.Check,
                                    contentDescription = null,
                                    tint = chrome.ink,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                    onClick = {
                        sourceMenuExpanded = false
                        onSelectSourceLang(null)
                    },
                )
                QuietPopupMenuDivider(chrome)
                for (lang in LookupTargetLanguage.entries) {
                    QuietPopupMenuItem(
                        text = "${lang.shortBadge} · ${lang.label}",
                        icon = Lucide.Languages,
                        chrome = chrome,
                        trailingContent =
                            if (selectedSourceLang == lang) {
                                {
                                    Icon(
                                        imageVector = Lucide.Check,
                                        contentDescription = null,
                                        tint = chrome.ink,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                        onClick = {
                            sourceMenuExpanded = false
                            onSelectSourceLang(lang)
                        },
                    )
                }
            }
        }

        Text(
            text = "→",
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )

        LookupTargetLanguageRow(
            activeTargetLanguages = activeTargetLanguages,
            primaryTargetLanguage = primaryTargetLanguage,
            onTapTargetLanguage = onTapTargetLanguage,
            onToggleTargetLanguage = onToggleTargetLanguage,
            chrome = chrome,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalDictTabContent(
    trimmedQuery: String,
    activeTargetLanguages: List<LookupTargetLanguage>,
    primaryTargetLanguage: LookupTargetLanguage,
    onTapTargetLanguage: (LookupTargetLanguage) -> Unit,
    onToggleTargetLanguage: (LookupTargetLanguage) -> Unit,
    dictionaryMatches: List<DictionaryMatch>,
    externalHits: List<ExternalDictionaryHit>,
    hasAnyDirectMatch: Boolean,
    hasInstalledExternalDicts: Boolean,
    externalLoaded: Boolean,
    suggestedCatalogDownloads: List<CatalogDictionaryItem>,
    hasMissingActiveLangHit: Boolean,
    activeCatalogDownloads: Map<String, CatalogDownloadProgress>,
    onDownloadCatalogItem: (CatalogDictionaryItem) -> Unit,
    onCancelCatalogDownload: (String) -> Unit,
    suggestedMatches: List<DictionaryMatch>,
    wordChips: List<String>,
    isDictionaryLoading: Boolean,
    definitionLangCode: String,
    resolvePackLang: (DictionaryMatch) -> String,
    onSelectPackLanguage: (packId: String, langCode: String) -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectCrossRef: (String) -> Unit,
    onOpenDictionarySettings: (() -> Unit)?,
    chrome: QuietChromeTokens,
) {
    // Quiet target-language pills placed directly alongside the local/internal dictionary cards.
    LookupTargetLanguageRow(
        activeTargetLanguages = activeTargetLanguages,
        primaryTargetLanguage = primaryTargetLanguage,
        onTapTargetLanguage = onTapTargetLanguage,
        onToggleTargetLanguage = onToggleTargetLanguage,
        chrome = chrome,
        modifier = Modifier.fillMaxWidth(),
    )

    // Full inline special/bundled dictionary cards (including animated Go board) in the chosen language.
    dictionaryMatches.forEach { match ->
        val cardLangCode = resolvePackLang(match)
        DictionaryEntryCard(
            match = match,
            languageTag = cardLangCode,
            onSelectLanguage = { langCode -> onSelectPackLanguage(match.pack.packId, langCode) },
        )
    }

    externalHits.forEach { hit ->
        ExternalDictionaryHitCard(
            hit = hit,
            chrome = chrome,
            onSelectCrossRef = onSelectCrossRef,
        )
    }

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
                            val suggestedLabel = suggested.entry.title.resolve(resolvePackLang(suggested))
                            Surface(
                                onClick = { onQueryChange(suggested.matchedAlias) },
                                shape = RoundedCornerShape(999.dp),
                                color = chrome.groupBg,
                                border = BorderStroke(1.dp, chrome.borderSubtle),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.lookup_go_term_suggestion, suggestedLabel),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = chrome.ink,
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
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                )
            }
            trimmedQuery.isNotEmpty() -> {
                Text(
                    text = stringResource(UiR.string.lookup_no_match),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                )
            }
        }
    }

    val showCatalogSuggestions =
        externalLoaded &&
            suggestedCatalogDownloads.isNotEmpty() &&
            (!hasAnyDirectMatch || hasMissingActiveLangHit)

    if (showCatalogSuggestions) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(chrome.groupBg.copy(alpha = 0.55f))
                    .dashedRoundedBorder(
                        color = chrome.borderSubtle,
                        cornerRadius = 14.dp,
                        strokeWidth = 1.dp,
                    ).padding(12.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Lucide.Download,
                        contentDescription = null,
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(UiR.string.lookup_suggested_offline_dicts).uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.7.sp,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onOpenDictionarySettings != null) {
                        Text(
                            text = stringResource(UiR.string.lookup_manage_all),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink.copy(alpha = 0.80f),
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(onClick = onOpenDictionarySettings)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }

                suggestedCatalogDownloads.forEach { item ->
                    val progress = activeCatalogDownloads[item.id]
                    val isIndexing = progress?.phase == CatalogDownloadPhase.INDEXING
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = chrome.card,
                        border = BorderStroke(1.dp, chrome.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = chrome.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = item.languagePair,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = chrome.inkMuted,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = "• ${item.approximateSizeLabel} • ${item.approximateEntriesLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chrome.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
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
                    tint = chrome.inkMuted,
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
                        color = chrome.ink,
                    )
                }
            }
        }
    }
}

@Composable
private fun AiTranslateTabContent(
    trimmedQuery: String,
    selectedSourceLang: LookupTargetLanguage?,
    effectiveSourceLangCode: String,
    onSelectSourceLang: (LookupTargetLanguage?) -> Unit,
    activeTargetLanguages: List<LookupTargetLanguage>,
    targetLanguage: LookupTargetLanguage,
    onTapTargetLanguage: (LookupTargetLanguage) -> Unit,
    onToggleTargetLanguage: (LookupTargetLanguage) -> Unit,
    aiAvailability: LocalAiAvailability?,
    isAiTranslating: Boolean,
    aiTranslationResult: LocalAiTranslationResult?,
    onTranslateWithLocalAi: (() -> Unit)?,
    onCopyTranslation: (String) -> Unit,
    onOpenLocalAiSettings: (() -> Unit)?,
    chrome: QuietChromeTokens,
) {
    LookupTranslationLanguageRow(
        selectedSourceLang = selectedSourceLang,
        effectiveSourceLangCode = effectiveSourceLangCode,
        onSelectSourceLang = onSelectSourceLang,
        activeTargetLanguages = activeTargetLanguages,
        primaryTargetLanguage = targetLanguage,
        onTapTargetLanguage = onTapTargetLanguage,
        onToggleTargetLanguage = onToggleTargetLanguage,
        chrome = chrome,
    )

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
            bgColor = chrome.card,
            fgColor = chrome.ink,
            borderColor = chrome.borderSubtle,
            onClick = onTranslateWithLocalAi,
            modifier = Modifier.fillMaxWidth(),
        )

        if (isAiTranslating) {
            LinearProgressIndicator(
                color = chrome.inkMuted,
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Lucide.Sparkles,
                    contentDescription = null,
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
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
                            color = chrome.ink,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSearchTabContent(
    trimmedQuery: String,
    selectedSourceLang: LookupTargetLanguage?,
    effectiveSourceLangCode: String,
    onSelectSourceLang: (LookupTargetLanguage?) -> Unit,
    activeTargetLanguages: List<LookupTargetLanguage>,
    targetLanguage: LookupTargetLanguage,
    onTapTargetLanguage: (LookupTargetLanguage) -> Unit,
    onToggleTargetLanguage: (LookupTargetLanguage) -> Unit,
    onlineConsent: Boolean,
    onOnlineConsentChange: (Boolean) -> Unit,
    onOpenOnlineTranslation: () -> Unit,
    onOpenWebSearch: (String) -> Unit,
    onOpenOfflineTranslator: () -> Unit,
    chrome: QuietChromeTokens,
) {
    LookupTranslationLanguageRow(
        selectedSourceLang = selectedSourceLang,
        effectiveSourceLangCode = effectiveSourceLangCode,
        onSelectSourceLang = onSelectSourceLang,
        activeTargetLanguages = activeTargetLanguages,
        primaryTargetLanguage = targetLanguage,
        onTapTargetLanguage = onTapTargetLanguage,
        onToggleTargetLanguage = onToggleTargetLanguage,
        chrome = chrome,
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = chrome.groupBg,
        border = BorderStroke(1.dp, chrome.borderSubtle),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(UiR.string.lookup_online_consent),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }

            LookupActionTile(
                label = stringResource(UiR.string.lookup_translate_online, targetLanguage.label),
                icon = Lucide.Globe,
                enabled = onlineConsent && trimmedQuery.isNotEmpty(),
                bgColor = chrome.card,
                fgColor = chrome.ink,
                borderColor = chrome.borderSubtle,
                onClick = onOpenOnlineTranslation,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LookupActionTile(
                    label = stringResource(UiR.string.lookup_web_wiktionary),
                    icon = Lucide.BookOpen,
                    enabled = onlineConsent && trimmedQuery.isNotEmpty(),
                    bgColor = chrome.card,
                    fgColor = chrome.ink,
                    borderColor = chrome.borderSubtle,
                    onClick = { onOpenWebSearch("Wiktionary $trimmedQuery") },
                    modifier = Modifier.weight(1f),
                )
                LookupActionTile(
                    label = stringResource(UiR.string.lookup_web_deepl),
                    icon = Lucide.Languages,
                    enabled = onlineConsent && trimmedQuery.isNotEmpty(),
                    bgColor = chrome.card,
                    fgColor = chrome.ink,
                    borderColor = chrome.borderSubtle,
                    onClick = { onOpenWebSearch("DeepL translate $trimmedQuery") },
                    modifier = Modifier.weight(1f),
                )
            }

            LookupActionTile(
                label = stringResource(UiR.string.lookup_external_translator_app),
                icon = Lucide.Languages,
                enabled = trimmedQuery.isNotEmpty(),
                bgColor = chrome.card,
                fgColor = chrome.ink,
                borderColor = chrome.borderSubtle,
                onClick = onOpenOfflineTranslator,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ExternalFooterChip(
    label: String,
    appIcon: ImageBitmap?,
    showExternalGlyph: Boolean,
    enabled: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        color = chrome.groupBg,
        border = BorderStroke(1.dp, chrome.borderSubtle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (appIcon != null) {
                Image(
                    bitmap = appIcon,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)),
                )
            }
            Text(
                text = if (showExternalGlyph) "$label ↗" else label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (enabled) chrome.ink else chrome.inkMuted.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
                    tint = if (result.success) chrome.inkMuted else MaterialTheme.colorScheme.error,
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
                            tint = chrome.inkMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(UiR.string.lookup_local_ai_open_settings),
                            color = chrome.ink,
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
    val parsed = remember(hit.definitionText) { parseDefinitionForCard(hit.definitionText) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = chrome.groupBg,
        border = BorderStroke(1.dp, chrome.borderSubtle),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Card header: [Lang badge] [pos]     • Source Title
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = chrome.card,
                    border = BorderStroke(1.dp, chrome.borderSubtle),
                ) {
                    Text(
                        text = languageBadgeLabel(hit.definitionLanguage),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                if (hit.partOfSpeech.isNotBlank()) {
                    Text(
                        text = hit.partOfSpeech,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(chrome.inkMuted.copy(alpha = 0.45f)),
                    )
                    Text(
                        text = hit.dictionaryTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (parsed.senses.isNotEmpty()) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val numberSenses = parsed.senses.size > 1 && !parsed.senses.first().matches(Regex("^\\d+[.)、]\\s*.*"))
                        parsed.senses.forEachIndexed { idx, sense ->
                            Text(
                                text = if (numberSenses) "${idx + 1}. $sense" else sense,
                                style = MaterialTheme.typography.bodyMedium,
                                lineHeight = 21.sp,
                                color = chrome.ink,
                            )
                        }
                    }
                }
            }

            if (parsed.examples.isNotEmpty()) {
                HorizontalDivider(thickness = 0.5.dp, color = chrome.borderSubtle)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    parsed.examples.forEach { example ->
                        Text(
                            text = example,
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            lineHeight = 19.sp,
                            color = chrome.inkMuted,
                        )
                    }
                }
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
                        hit.crossReferences.forEach { ref ->
                            Surface(
                                onClick = { onSelectCrossRef(ref) },
                                shape = CircleShape,
                                color = chrome.card,
                                border = BorderStroke(1.dp, chrome.borderSubtle),
                            ) {
                                Text(
                                    text = ref,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chrome.ink,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.dashedRoundedBorder(
    color: Color,
    cornerRadius: Dp,
    strokeWidth: Dp,
): Modifier =
    drawBehind {
        val strokePx = strokeWidth.toPx()
        val radiusPx = cornerRadius.toPx()
        drawRoundRect(
            color = color,
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style =
                Stroke(
                    width = strokePx,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
                ),
        )
    }

@Composable
private fun LookupActionTile(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    bgColor: Color,
    fgColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    appIcon: ImageBitmap? = null,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) bgColor else bgColor.copy(alpha = 0.45f),
        border = borderColor?.let { BorderStroke(1.dp, if (enabled) it else it.copy(alpha = 0.45f)) },
        modifier = modifier.defaultMinSize(minHeight = 40.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (appIcon != null) {
                Image(
                    bitmap = appIcon,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(4.dp)),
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

private fun openSystemWebSearch(
    context: Context,
    query: String,
): Boolean {
    if (query.isBlank()) return false
    val intent =
        Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, query.trim())
        }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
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
    val encoded = URLEncoder.encode(selectedText, Charsets.UTF_8.name())
    val uri = Uri.parse("https://translate.google.com/?sl=auto&tl=${target.code}&text=$encoded&op=translate")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
