package com.linleon.reader.feature.reader.lookup.custom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryHit
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryStore
import com.linleon.reader.feature.reader.lookup.mdict.ExternalEntryPreview
import com.linleon.reader.feature.reader.lookup.mdict.InstalledExternalDictionary
import com.linleon.reader.model.CustomDictionaryRegistry
import com.linleon.reader.model.DictionaryMatch
import com.linleon.reader.model.DictionaryPackSummary
import com.linleon.reader.model.resolveDictionaryPackLanguage
import kotlinx.coroutines.delay
import com.linleon.reader.core.ui.R as UiR

internal const val DICT_BROWSE_LIMIT = CustomDictionaryRegistry.DEFAULT_BROWSE_LIMIT
internal const val DICT_GLOBAL_SEARCH_LIMIT = 40
private const val SEARCH_DEBOUNCE_MS = 150L

internal sealed interface DictionaryBrowseTarget {
    val title: String

    data class CustomPack(
        val pack: DictionaryPackSummary,
        val displayTitle: String,
    ) : DictionaryBrowseTarget {
        override val title: String get() = displayTitle
    }

    data class ExternalDict(
        val dict: InstalledExternalDictionary,
    ) : DictionaryBrowseTarget {
        override val title: String get() = dict.title
    }
}

internal sealed interface DictionarySelectedEntry {
    data class CustomMatch(
        val match: DictionaryMatch,
    ) : DictionarySelectedEntry

    data class ExternalPreview(
        val preview: ExternalEntryPreview,
    ) : DictionarySelectedEntry
}

@Composable
internal fun DictionaryEntryBrowserContent(
    target: DictionaryBrowseTarget,
    languageTag: String,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    dictionaryPackLanguages: Map<String, String> = emptyMap(),
    preferredDefinitionLanguage: String = "",
    onSetDictionaryPackLanguage: ((packId: String, langCode: String) -> Unit)? = null,
    onSelectEntry: (DictionarySelectedEntry) -> Unit,
) {
    val context = LocalContext.current
    var query by remember(target) { mutableStateOf("") }
    var browseLimit by remember(target, query) { mutableStateOf(DICT_BROWSE_LIMIT) }
    var customResults by remember(target) { mutableStateOf<List<DictionaryMatch>>(emptyList()) }
    var externalResults by remember(target) { mutableStateOf<List<ExternalEntryPreview>>(emptyList()) }
    var hasMore by remember(target, query) { mutableStateOf(false) }
    var isLoading by remember(target) { mutableStateOf(false) }
    val effectiveLanguageTag =
        when (target) {
            is DictionaryBrowseTarget.CustomPack ->
                resolveDictionaryPackLanguage(
                    packId = target.pack.packId,
                    supportedLanguages = target.pack.supportedLanguages,
                    packLanguages = dictionaryPackLanguages,
                    preferredDefinitionLanguage = preferredDefinitionLanguage,
                    interfaceLanguageTag = languageTag,
                )
            is DictionaryBrowseTarget.ExternalDict -> languageTag
        }

    LaunchedEffect(target, query, effectiveLanguageTag, browseLimit) {
        if (query.isNotBlank() && browseLimit == DICT_BROWSE_LIMIT) delay(SEARCH_DEBOUNCE_MS)
        val fetchLimit = browseLimit + 1
        when (target) {
            is DictionaryBrowseTarget.CustomPack -> {
                val fetched =
                    CustomDictionaryStore.browseEntries(
                        packId = target.pack.packId,
                        query = query,
                        languageTag = effectiveLanguageTag,
                        limit = fetchLimit,
                    )
                hasMore = fetched.size > browseLimit
                customResults = if (hasMore) fetched.take(browseLimit) else fetched
                externalResults = emptyList()
                isLoading = false
            }
            is DictionaryBrowseTarget.ExternalDict -> {
                isLoading = true
                val fetched =
                    ExternalDictionaryStore.browseEntries(
                        context = context,
                        dictionaryId = target.dict.id,
                        query = query,
                        limit = fetchLimit,
                    )
                hasMore = fetched.size > browseLimit
                externalResults = if (hasMore) fetched.take(browseLimit) else fetched
                customResults = emptyList()
                isLoading = false
            }
        }
    }

    val totalCount = customResults.size + externalResults.size

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuietSearchBox(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(UiR.string.dict_browse_search_placeholder),
            chrome = chrome,
        )

        if (target is DictionaryBrowseTarget.CustomPack &&
            target.pack.supportedLanguages.size > 1 &&
            onSetDictionaryPackLanguage != null
        ) {
            val currentOverride =
                dictionaryPackLanguages[target.pack.packId]
                    .orEmpty()
                    .trim()
                    .lowercase()
                    .substringBefore('-')
            val normalizedSupported =
                target.pack.supportedLanguages
                    .map { it.trim().lowercase().substringBefore('-') }
                    .distinct()
            val optionCodes = listOf("") + normalizedSupported
            val optionLabels =
                listOf(stringResource(UiR.string.label_auto)) +
                    normalizedSupported.map { formatDictionaryLanguageShortLabel(it) }
            val selectedIndex = optionCodes.indexOf(currentOverride).coerceAtLeast(0)
            QuietGroupCard(chrome = chrome) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(UiR.string.dict_pack_preferred_language),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.inkMuted,
                    )
                    QuietSegmentedControl(
                        items = optionLabels,
                        selectedIndex = selectedIndex,
                        onSelect = { idx -> onSetDictionaryPackLanguage(target.pack.packId, optionCodes[idx]) },
                        chrome = chrome,
                        fillWidth = true,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val countText =
                if (hasMore) {
                    stringResource(UiR.string.dict_browse_count_capped, totalCount)
                } else {
                    stringResource(UiR.string.dict_browse_count, totalCount)
                }
            Text(
                text = countText,
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
            )
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.8.dp,
                    color = chrome.accent,
                )
            }
        }

        if (!isLoading && totalCount == 0) {
            QuietGroupCard(chrome = chrome) {
                Text(
                    text =
                        stringResource(
                            if (query.isBlank()) {
                                UiR.string.dict_browse_empty
                            } else {
                                UiR.string.dict_search_no_results
                            },
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = chrome.inkMuted,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                if (customResults.isNotEmpty()) {
                    itemsIndexed(
                        items = customResults,
                        key = { idx, match -> "${match.pack.packId}:${match.entry.id}:$idx" },
                    ) { index, match ->
                        if (index > 0) QuietHairlineDivider(chrome)
                        CustomEntryPreviewRow(
                            match = match,
                            languageTag = effectiveLanguageTag,
                            badgeText = match.pack.resolveCategory(match.entry.category, effectiveLanguageTag),
                            chrome = chrome,
                            onClick = { onSelectEntry(DictionarySelectedEntry.CustomMatch(match)) },
                        )
                    }
                } else {
                    itemsIndexed(
                        items = externalResults,
                        key = { idx, item -> "${item.dictionaryId}:${item.headword}:$idx" },
                    ) { index, item ->
                        if (index > 0) QuietHairlineDivider(chrome)
                        ExternalEntryPreviewRow(
                            item = item,
                            badgeText = item.partOfSpeech,
                            chrome = chrome,
                            onClick = { onSelectEntry(DictionarySelectedEntry.ExternalPreview(item)) },
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp)),
                        )
                    }
                }
                if (hasMore) {
                    item(key = "load-more-footer") {
                        QuietHairlineDivider(chrome)
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .quietCardRowHighlight(
                                        chrome = chrome,
                                        onClick = { browseLimit += DICT_BROWSE_LIMIT },
                                    ).padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(UiR.string.dict_browse_load_more),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = chrome.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DictionarySearchResultsCard(
    query: String,
    customResults: List<DictionaryMatch>,
    externalResults: List<ExternalEntryPreview>,
    isLoading: Boolean,
    languageTag: String,
    chrome: QuietChromeTokens,
    dictionaryPackLanguages: Map<String, String> = emptyMap(),
    preferredDefinitionLanguage: String = "",
    onSelectEntry: (DictionarySelectedEntry) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(UiR.string.dict_search_results_section),
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
            fontWeight = FontWeight.SemiBold,
        )
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 1.8.dp,
                color = chrome.accent,
            )
        }
    }

    QuietGroupCard(chrome = chrome) {
        val total = customResults.size + externalResults.size
        if (!isLoading && total == 0) {
            Text(
                text = stringResource(UiR.string.dict_search_no_results),
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.inkMuted,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            var rendered = 0
            customResults.forEach { match ->
                if (rendered > 0) QuietHairlineDivider(chrome)
                rendered += 1
                val effectiveMatchLang =
                    resolveDictionaryPackLanguage(
                        packId = match.pack.packId,
                        supportedLanguages = match.pack.supportedLanguages(),
                        packLanguages = dictionaryPackLanguages,
                        preferredDefinitionLanguage = preferredDefinitionLanguage,
                        interfaceLanguageTag = languageTag,
                    )
                CustomEntryPreviewRow(
                    match = match,
                    languageTag = effectiveMatchLang,
                    badgeText = match.pack.name.resolve(effectiveMatchLang),
                    chrome = chrome,
                    onClick = { onSelectEntry(DictionarySelectedEntry.CustomMatch(match)) },
                )
            }
            externalResults.forEach { item ->
                if (rendered > 0) QuietHairlineDivider(chrome)
                rendered += 1
                ExternalEntryPreviewRow(
                    item = item,
                    badgeText = item.dictionaryTitle,
                    chrome = chrome,
                    onClick = { onSelectEntry(DictionarySelectedEntry.ExternalPreview(item)) },
                )
            }
        }
    }
    if (query.isNotBlank() && customResults.size + externalResults.size >= DICT_GLOBAL_SEARCH_LIMIT) {
        Text(
            text = stringResource(UiR.string.dict_browse_count_capped, DICT_GLOBAL_SEARCH_LIMIT),
            style = MaterialTheme.typography.labelSmall,
            color = chrome.inkMuted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun CustomEntryPreviewRow(
    match: DictionaryMatch,
    languageTag: String,
    badgeText: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val entry = match.entry
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietCardRowHighlight(chrome = chrome, onClick = onClick)
                .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = entry.displayTitle(languageTag),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badgeText.isNotBlank()) {
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(chrome.accentSoft)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (entry.reading.isNotBlank()) {
            Text(
                text = entry.reading,
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = entry.summary.resolve(languageTag),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExternalEntryPreviewRow(
    item: ExternalEntryPreview,
    badgeText: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .quietCardRowHighlight(chrome = chrome, onClick = onClick)
                .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = item.headword,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badgeText.isNotBlank()) {
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(chrome.card)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (item.reading.isNotBlank()) {
            Text(
                text = item.reading,
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.preview.isNotBlank()) {
            Text(
                text = item.preview,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun DictionaryEntryDetailDialog(
    selected: DictionarySelectedEntry,
    languageTag: String,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    dictionaryPackLanguages: Map<String, String> = emptyMap(),
    preferredDefinitionLanguage: String = "",
    onSetDictionaryPackLanguage: ((packId: String, langCode: String) -> Unit)? = null,
) {
    val context = LocalContext.current
    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(20.dp),
        maxHeight = 600.dp,
    ) {
        val chrome = chrome.adaptedForQuietGlass()
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (selected) {
                is DictionarySelectedEntry.CustomMatch -> {
                    val effectiveLanguageTag =
                        resolveDictionaryPackLanguage(
                            packId = selected.match.pack.packId,
                            supportedLanguages = selected.match.pack.supportedLanguages(),
                            packLanguages = dictionaryPackLanguages,
                            preferredDefinitionLanguage = preferredDefinitionLanguage,
                            interfaceLanguageTag = languageTag,
                        )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text =
                                selected.match.pack.name
                                    .resolve(effectiveLanguageTag),
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Lucide.X,
                                contentDescription = stringResource(UiR.string.action_cancel),
                                tint = chrome.inkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        DictionaryEntryCard(
                            match = selected.match,
                            languageTag = effectiveLanguageTag,
                            autoPlay = true,
                            onSelectLanguage =
                                onSetDictionaryPackLanguage?.let { setter ->
                                    { code -> setter(selected.match.pack.packId, code) }
                                },
                        )
                    }
                }
                is DictionarySelectedEntry.ExternalPreview -> {
                    var hits by remember(selected) { mutableStateOf<List<ExternalDictionaryHit>?>(null) }
                    LaunchedEffect(selected) {
                        hits =
                            ExternalDictionaryStore.lookupInDictionary(
                                context = context,
                                dictionaryId = selected.preview.dictionaryId,
                                headword = selected.preview.headword,
                            )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selected.preview.headword,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.ink,
                            )
                            Text(
                                text = selected.preview.dictionaryTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.inkMuted,
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Lucide.X,
                                contentDescription = stringResource(UiR.string.action_cancel),
                                tint = chrome.inkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    QuietHairlineDivider(chrome)
                    val loadedHits = hits
                    when {
                        loadedHits == null -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = chrome.accent,
                                )
                                Text(
                                    text = stringResource(UiR.string.dict_entry_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = chrome.inkMuted,
                                )
                            }
                        }
                        loadedHits.isEmpty() -> {
                            Text(
                                text = stringResource(UiR.string.dict_entry_not_found),
                                style = MaterialTheme.typography.bodyMedium,
                                color = chrome.inkMuted,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                        else -> {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                loadedHits.forEachIndexed { index, hit ->
                                    if (index > 0) QuietHairlineDivider(chrome)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (hit.reading.isNotBlank() || hit.partOfSpeech.isNotBlank()) {
                                            Text(
                                                text =
                                                    listOf(hit.reading, hit.partOfSpeech)
                                                        .filter { it.isNotBlank() }
                                                        .joinToString(" · "),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = chrome.accent,
                                            )
                                        }
                                        Text(
                                            text = hit.definitionText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = chrome.ink,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
