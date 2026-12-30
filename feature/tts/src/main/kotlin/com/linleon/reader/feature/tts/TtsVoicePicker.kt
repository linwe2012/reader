package com.linleon.reader.feature.tts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoiceGender
import java.util.Locale
import com.linleon.reader.core.ui.R as UiR

internal enum class TtsVoiceKind(
    val sortOrder: Int,
) {
    DEFAULT(0),
    OFFLINE(1),
    NETWORK(2),
}

internal data class FormattedTtsVoice(
    val voice: TtsVoice,
    val displayTitle: String,
    val localeLabel: String,
    val languageGroupTag: String,
    val languageGroupLabel: String,
    val kind: TtsVoiceKind,
    val variantCode: String,
    val searchKey: String,
)

internal data class TtsLanguageGroup(
    val tag: String,
    val label: String,
    val count: Int,
)

internal fun normalizeLanguageGroupTag(rawLocale: String): String {
    val primary = rawLocale.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
    return when (primary) {
        "cmn", "yue", "wuu", "nan" -> "zh"
        else -> primary.ifBlank { rawLocale.lowercase(Locale.ROOT) }
    }
}

internal fun displayLanguageName(
    tag: String,
    displayLocale: Locale = Locale.getDefault(),
): String =
    Locale
        .forLanguageTag(tag)
        .getDisplayLanguage(displayLocale)
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(displayLocale) else it.toString() }
        .ifBlank { tag }

internal fun displayLocaleLabel(
    rawLocale: String,
    displayLocale: Locale = Locale.getDefault(),
): String {
    val normalizedTag =
        rawLocale
            .replace('_', '-')
            .let { tag ->
                when {
                    tag.startsWith("cmn-", ignoreCase = true) -> "zh-" + tag.substringAfter('-')
                    tag.equals("cmn", ignoreCase = true) -> "zh"
                    else -> tag
                }
            }
    val loc = Locale.forLanguageTag(normalizedTag)
    val lang =
        loc
            .getDisplayLanguage(displayLocale)
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(displayLocale) else it.toString() }
            .ifBlank { rawLocale }
    val country = loc.getDisplayCountry(displayLocale).takeIf { it.isNotBlank() }
    return if (country != null) "$lang ($country)" else lang
}

private fun detectVoiceKind(voiceName: String): TtsVoiceKind {
    val lower = voiceName.lowercase(Locale.ROOT)
    return when {
        lower.endsWith("-network") || lower.endsWith("_network") || "-network-" in lower -> TtsVoiceKind.NETWORK
        lower.endsWith("-local") || lower.endsWith("_local") || "-local-" in lower -> TtsVoiceKind.OFFLINE
        lower.endsWith("-language") || lower.endsWith("_language") -> TtsVoiceKind.DEFAULT
        else -> TtsVoiceKind.OFFLINE
    }
}

private fun extractVariantCode(voiceName: String): String {
    val tokens = voiceName.split('-', '_').filter { it.isNotBlank() }
    val xIdx = tokens.indexOfFirst { it.equals("x", ignoreCase = true) }
    if (xIdx >= 0 && xIdx + 1 < tokens.size) {
        return tokens[xIdx + 1].lowercase(Locale.ROOT)
    }
    val cleaned =
        tokens.dropLastWhile {
            it.equals("local", ignoreCase = true) ||
                it.equals("network", ignoreCase = true) ||
                it.equals("language", ignoreCase = true)
        }
    return cleaned.lastOrNull()?.lowercase(Locale.ROOT).orEmpty()
}

internal fun formatTtsVoices(
    voices: List<TtsVoice>,
    defaultLabel: String,
    numberedLabel: (Int) -> String,
    displayLocale: Locale = Locale.getDefault(),
): List<FormattedTtsVoice> {
    if (voices.isEmpty()) return emptyList()
    val sortedRaw =
        voices.sortedWith(
            compareBy<TtsVoice>(
                { normalizeLanguageGroupTag(it.locale) },
                { it.locale.lowercase(Locale.ROOT) },
                { detectVoiceKind(it.name).sortOrder },
                { it.name.lowercase(Locale.ROOT) },
            ),
        )
    val counters = mutableMapOf<Pair<String, TtsVoiceKind>, Int>()
    return sortedRaw.map { voice ->
        val groupTag = normalizeLanguageGroupTag(voice.locale)
        val groupLabel = displayLanguageName(groupTag, displayLocale)
        val localeLabel = displayLocaleLabel(voice.locale, displayLocale)
        val isSherpa = voice.engine == TtsEngineType.SHERPA_ONNX
        val kind = if (isSherpa) TtsVoiceKind.OFFLINE else detectVoiceKind(voice.name)
        val variantCode =
            if (isSherpa) {
                voice.id.substringAfter('#', missingDelimiterValue = "").let { sid ->
                    if (sid.isNotEmpty()) "#$sid" else ""
                }
            } else {
                extractVariantCode(voice.name)
            }
        val key = localeLabel to kind
        val index = (counters[key] ?: 0) + 1
        counters[key] = index
        val suffix =
            if (kind == TtsVoiceKind.DEFAULT && index == 1) {
                defaultLabel
            } else {
                numberedLabel(index)
            }
        val title = if (isSherpa) voice.name else "$localeLabel · $suffix"
        val searchKey =
            buildString {
                append(title).append(' ')
                append(groupTag).append(' ')
                append(groupLabel).append(' ')
                append(voice.locale).append(' ')
                append(voice.name).append(' ')
                append(kind.name).append(' ')
                if (voice.gender != TtsVoiceGender.UNKNOWN) {
                    append(voice.gender.name).append(' ')
                }
                voice.description?.let { append(it).append(' ') }
                if (voice.traits.isNotEmpty()) {
                    append(voice.traits.joinToString(" "))
                }
            }.lowercase(Locale.ROOT)
        FormattedTtsVoice(
            voice = voice,
            displayTitle = title,
            localeLabel = localeLabel,
            languageGroupTag = groupTag,
            languageGroupLabel = groupLabel,
            kind = kind,
            variantCode = variantCode,
            searchKey = searchKey,
        )
    }
}

internal fun buildPrioritizedLanguages(
    formattedVoices: List<FormattedTtsVoice>,
    selectedLanguageTag: String,
    displayLocale: Locale = Locale.getDefault(),
): List<TtsLanguageGroup> {
    val grouped = formattedVoices.groupBy { it.languageGroupTag }
    if (grouped.isEmpty()) return emptyList()

    val pinnedOrder =
        buildList {
            selectedLanguageTag.takeIf { it.isNotBlank() }?.let { add(normalizeLanguageGroupTag(it)) }
            add(normalizeLanguageGroupTag(displayLocale.language))
            addAll(listOf("zh", "en", "ja", "ko"))
        }.distinct()

    val groups =
        grouped.map { (tag, list) ->
            TtsLanguageGroup(
                tag = tag,
                label = list.first().languageGroupLabel,
                count = list.size,
            )
        }
    return groups.sortedWith(
        compareBy<TtsLanguageGroup> { group ->
            val pinIdx = pinnedOrder.indexOf(group.tag)
            if (pinIdx >= 0) pinIdx else Int.MAX_VALUE
        }.thenBy { it.label.lowercase(displayLocale) },
    )
}

internal fun resolveActiveVoiceSummary(
    state: TtsUiState,
    formattedVoices: List<FormattedTtsVoice>,
    systemDefaultLabel: String,
    autoLabel: String,
): String {
    val selectedVoice =
        state.selectedVoiceId?.let { id ->
            formattedVoices.firstOrNull { it.voice.id == id }
        }
    if (selectedVoice != null) return selectedVoice.displayTitle
    if (state.selectedLanguageTag.isNotBlank()) {
        val langLabel = displayLanguageName(normalizeLanguageGroupTag(state.selectedLanguageTag))
        return "$langLabel · $systemDefaultLabel"
    }
    return if (state.multilingualMode) {
        "$autoLabel · $systemDefaultLabel"
    } else {
        systemDefaultLabel
    }
}

internal fun sampleSentenceForLanguage(tag: String): String {
    val normalized = normalizeLanguageGroupTag(tag)
    return when {
        normalized == "zh" -> "你好，这是系统语音朗读的试听效果。"
        normalized == "ja" -> "こんにちは、これは音声読み上げのテストです。"
        normalized == "ko" -> "안녕하세요, 이것은 음성 읽기 테스트입니다."
        normalized == "es" -> "Hola, esta es una prueba de lectura en voz alta."
        normalized == "fr" -> "Bonjour, ceci est un aperçu de la lecture vocale."
        tag.isBlank() && Locale.getDefault().language.equals("zh", ignoreCase = true) ->
            "你好，这是系统语音朗读的试听效果。"
        else -> "Hello, this is a preview of your selected text-to-speech voice and speed."
    }
}

/**
 * Searchable, language-prioritized voice picker modal shared by both TTS Settings
 * and the Reader Voice drawer.
 */
@Composable
internal fun TtsVoicePickerDialog(
    state: TtsUiState,
    formattedVoices: List<FormattedTtsVoice>,
    prioritizedLanguages: List<TtsLanguageGroup>,
    chrome: QuietChromeTokens,
    initialGenderFilter: TtsVoiceGender? = null,
    onSelectLanguage: (String) -> Unit,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: ((String) -> Unit)? = null,
    onStopPreview: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableIntStateOf(0) } // 0 = All, 1 = Offline only
    val hasGenderMetadata =
        remember(formattedVoices) {
            formattedVoices.any { it.voice.gender != TtsVoiceGender.UNKNOWN }
        }
    var genderFilter by remember(initialGenderFilter, hasGenderMetadata) {
        val initial =
            if (!hasGenderMetadata) {
                0
            } else {
                when (initialGenderFilter) {
                    TtsVoiceGender.FEMALE -> 1
                    TtsVoiceGender.MALE -> 2
                    else -> 0
                }
            }
        mutableIntStateOf(initial)
    }
    var activeLangTag by remember(state.selectedLanguageTag, prioritizedLanguages) {
        val initial =
            state.selectedLanguageTag
                .takeIf { it.isNotBlank() }
                ?.let(::normalizeLanguageGroupTag)
                ?: prioritizedLanguages.firstOrNull()?.tag.orEmpty()
        mutableStateOf(initial)
    }
    var previewingVoiceId by remember { mutableStateOf<String?>(null) }
    val isPlaying = state.playbackState == TtsPlaybackState.PLAYING

    val offlineBadge = stringResource(UiR.string.tts_badge_offline)
    val networkBadge = stringResource(UiR.string.tts_badge_network)
    val defaultBadge = stringResource(UiR.string.tts_badge_default)
    val femaleBadge = stringResource(UiR.string.tts_gender_female)
    val maleBadge = stringResource(UiR.string.tts_gender_male)

    val visibleVoices =
        remember(formattedVoices, activeLangTag, searchQuery, filterMode, genderFilter) {
            val needle = searchQuery.trim().lowercase(Locale.ROOT)
            formattedVoices
                .asSequence()
                .filter { item ->
                    if (filterMode == 1 && item.kind == TtsVoiceKind.NETWORK) return@filter false
                    when (genderFilter) {
                        1 -> if (item.voice.gender != TtsVoiceGender.FEMALE) return@filter false
                        2 -> if (item.voice.gender != TtsVoiceGender.MALE) return@filter false
                    }
                    if (needle.isNotBlank()) {
                        needle in item.searchKey
                    } else if (activeLangTag.isNotBlank()) {
                        item.languageGroupTag == activeLangTag
                    } else {
                        true
                    }
                }.toList()
        }

    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(22.dp),
    ) {
        val chrome = chrome.adaptedForQuietGlass()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(UiR.string.tts_choose_voice),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                    )
                    Text(
                        text = stringResource(UiR.string.tts_voices_count, visibleVoices.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Lucide.X,
                        contentDescription = stringResource(UiR.string.action_close),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            QuietSearchBox(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = stringResource(UiR.string.tts_search_voices_placeholder),
                chrome = chrome,
            )

            QuietSegmentedControl(
                items =
                    listOf(
                        stringResource(UiR.string.tts_filter_all),
                        stringResource(UiR.string.tts_filter_offline),
                    ),
                selectedIndex = filterMode,
                onSelect = { filterMode = it },
                chrome = chrome,
            )

            if (hasGenderMetadata) {
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.tts_gender_all),
                            femaleBadge,
                            maleBadge,
                        ),
                    selectedIndex = genderFilter,
                    onSelect = { genderFilter = it },
                    chrome = chrome,
                )
            }

            if (prioritizedLanguages.isNotEmpty() && searchQuery.isBlank()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item(key = "lang_auto") {
                        PickerLanguagePill(
                            label = stringResource(UiR.string.label_auto),
                            selected = activeLangTag.isBlank(),
                            chrome = chrome,
                            onClick = {
                                activeLangTag = ""
                                onSelectLanguage("")
                            },
                        )
                    }
                    items(prioritizedLanguages, key = { it.tag }) { group ->
                        PickerLanguagePill(
                            label = "${group.label} (${group.count})",
                            selected = activeLangTag == group.tag,
                            chrome = chrome,
                            onClick = {
                                activeLangTag = group.tag
                                onSelectLanguage(group.tag)
                            },
                        )
                    }
                }
            }

            QuietHairlineDivider(chrome)

            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (searchQuery.isBlank()) {
                    item(key = "voice_system_default") {
                        val selected = state.selectedVoiceId == null
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) chrome.card else Color.Transparent)
                                    .quietPressHighlight(
                                        chrome = chrome,
                                        onClick = {
                                            onSelectVoice("")
                                            onDismiss()
                                        },
                                        cornerRadius = 12.dp,
                                    ).padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(chrome.groupBg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Lucide.Volume2,
                                    contentDescription = null,
                                    tint = if (selected) chrome.accent else chrome.inkMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(UiR.string.tts_system_default_voice),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) chrome.accent else chrome.ink,
                                )
                                Text(
                                    text = stringResource(UiR.string.tts_system_default_voice_sub),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chrome.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (selected) {
                                Icon(
                                    Lucide.Check,
                                    contentDescription = stringResource(UiR.string.action_selected),
                                    tint = chrome.accent,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }

                if (visibleVoices.isEmpty()) {
                    item(key = "voice_empty") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(UiR.string.tts_no_matching_voices),
                                style = MaterialTheme.typography.bodyMedium,
                                color = chrome.inkMuted,
                            )
                        }
                    }
                } else {
                    items(visibleVoices, key = { it.voice.id }) { item ->
                        val selected = state.selectedVoiceId == item.voice.id
                        val isRowPlaying = isPlaying && previewingVoiceId == item.voice.id
                        val badgeLabel =
                            when (item.kind) {
                                TtsVoiceKind.DEFAULT -> defaultBadge
                                TtsVoiceKind.OFFLINE -> offlineBadge
                                TtsVoiceKind.NETWORK -> networkBadge
                            }
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) chrome.card else Color.Transparent)
                                    .quietPressHighlight(
                                        chrome = chrome,
                                        onClick = {
                                            onSelectLanguage(item.languageGroupTag)
                                            onSelectVoice(item.voice.id)
                                            onDismiss()
                                        },
                                        cornerRadius = 12.dp,
                                    ).padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = item.displayTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) chrome.accent else chrome.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    if (item.kind == TtsVoiceKind.NETWORK) {
                                                        chrome.groupBg
                                                    } else {
                                                        chrome.accent.copy(alpha = 0.14f)
                                                    },
                                                ).padding(horizontal = 6.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = badgeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (item.kind == TtsVoiceKind.NETWORK) chrome.inkMuted else chrome.accent,
                                        )
                                    }
                                    if (item.voice.gender != TtsVoiceGender.UNKNOWN) {
                                        val genderLabel =
                                            when (item.voice.gender) {
                                                TtsVoiceGender.FEMALE -> femaleBadge
                                                TtsVoiceGender.MALE -> maleBadge
                                                TtsVoiceGender.UNKNOWN -> ""
                                            }
                                        Box(
                                            modifier =
                                                Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(chrome.groupBg)
                                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = genderLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = chrome.inkMuted,
                                            )
                                        }
                                    }
                                    val meta =
                                        listOfNotNull(
                                            item.voice.locale.takeIf { it.isNotBlank() },
                                            item.variantCode.takeIf { code ->
                                                code.isNotBlank() &&
                                                    code != item.voice.locale.lowercase(Locale.ROOT)
                                            },
                                        ).joinToString(" · ")
                                    if (meta.isNotBlank()) {
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = chrome.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                item.voice.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chrome.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (onPreviewVoice != null) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(if (isRowPlaying) chrome.accent else chrome.groupBg)
                                            .clickable {
                                                if (isRowPlaying) {
                                                    previewingVoiceId = null
                                                    onStopPreview?.invoke()
                                                } else {
                                                    onSelectLanguage(item.languageGroupTag)
                                                    onSelectVoice(item.voice.id)
                                                    previewingVoiceId = item.voice.id
                                                    onPreviewVoice(sampleSentenceForLanguage(item.languageGroupTag))
                                                }
                                            },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isRowPlaying) Lucide.Square else Lucide.Play,
                                        contentDescription = stringResource(UiR.string.tts_test_voice),
                                        tint =
                                            if (isRowPlaying) {
                                                if (chrome.accent.luminance() > 0.45f) Color(0xFF1F1C18) else Color.White
                                            } else {
                                                chrome.ink
                                            },
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                            if (selected) {
                                Icon(
                                    Lucide.Check,
                                    contentDescription = stringResource(UiR.string.action_selected),
                                    tint = chrome.accent,
                                    modifier = Modifier.size(17.dp),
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
internal fun PickerLanguagePill(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    QuietChoicePill(
        label = label,
        selected = selected,
        onClick = onClick,
        chrome = chrome,
    )
}
