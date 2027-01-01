package com.linleon.reader.feature.tts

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.BookCharacterVoice
import com.linleon.reader.model.BookId
import com.linleon.reader.model.DialogueAgeGroup
import com.linleon.reader.model.DialogueGender
import com.linleon.reader.model.DialogueVoiceTimbre
import com.linleon.reader.model.TtsDialogueConfig
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoiceGender
import com.linleon.reader.model.TtsVoiceSlot
import kotlin.math.abs
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/** Summary of an AI-generated character cast saved for a specific book. */
data class TtsBookCastSummary(
    val bookId: BookId,
    val bookTitle: String,
    val cast: List<BookCharacterVoice>,
)

/**
 * Modal dialog for viewing and adjusting a book's AI-detected character cast
 * (assigned voice, voice slot, gender, pitch offset, remove, rescan, or clear).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TtsBookCastDialog(
    title: String,
    cast: List<BookCharacterVoice>,
    availableVoices: List<TtsVoice>,
    selectedLanguageTag: String,
    chrome: QuietChromeTokens,
    dialogueConfig: TtsDialogueConfig? = null,
    isScanning: Boolean = false,
    canRescan: Boolean = false,
    onUpdateCharacter: (BookCharacterVoice) -> Unit,
    onRemoveCharacter: (String) -> Unit,
    onRescan: (() -> Unit)? = null,
    onClearCast: (() -> Unit)? = null,
    onPreviewVoice: ((String) -> Unit)? = null,
    onStopPreview: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val defaultLabel = stringResource(UiR.string.tts_badge_default)
    val numberedFmt = stringResource(UiR.string.tts_voice_numbered)
    val formattedVoices =
        remember(availableVoices, defaultLabel, numberedFmt) {
            formatTtsVoices(
                voices = availableVoices,
                defaultLabel = defaultLabel,
                numberedLabel = { idx -> String.format(numberedFmt, idx) },
            )
        }
    val prioritizedLanguages =
        remember(formattedVoices, selectedLanguageTag) {
            buildPrioritizedLanguages(formattedVoices, selectedLanguageTag)
        }
    var editingCharacter by remember { mutableStateOf<BookCharacterVoice?>(null) }

    editingCharacter?.let { target ->
        TtsCharacterEditDialog(
            character = target,
            formattedVoices = formattedVoices,
            prioritizedLanguages = prioritizedLanguages,
            selectedLanguageTag = selectedLanguageTag,
            dialogueConfig = dialogueConfig,
            chrome = chrome,
            onSave = { updated ->
                onUpdateCharacter(updated)
                editingCharacter = null
            },
            onRemove = {
                onRemoveCharacter(target.canonicalName)
                editingCharacter = null
            },
            onPreviewVoice = onPreviewVoice,
            onStopPreview = onStopPreview,
            onDismiss = { editingCharacter = null },
        )
    }

    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(22.dp),
    ) {
        val dialogChrome = chrome.adaptedForQuietGlass()
        val accentIconTint = if (dialogChrome.accent.luminance() > 0.45f) Color(0xFF1F1C18) else Color.White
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
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = dialogChrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text =
                            when {
                                isScanning -> stringResource(UiR.string.tts_ai_cast_scanning)
                                cast.isEmpty() -> stringResource(UiR.string.tts_ai_cast_empty_row)
                                else -> stringResource(UiR.string.tts_ai_cast_count, cast.size)
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isScanning) dialogChrome.accent else dialogChrome.inkMuted,
                    )
                }
                if (canRescan && onRescan != null) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = dialogChrome.accent,
                        )
                    } else {
                        IconButton(onClick = onRescan, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Lucide.RefreshCw,
                                contentDescription = stringResource(UiR.string.tts_ai_cast_rescan),
                                tint = dialogChrome.inkMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Lucide.X,
                        contentDescription = stringResource(UiR.string.action_close),
                        tint = dialogChrome.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            QuietHairlineDivider(dialogChrome)

            if (cast.isEmpty()) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(dialogChrome.groupBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Lucide.Users,
                            contentDescription = null,
                            tint = dialogChrome.inkMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = stringResource(UiR.string.tts_ai_cast_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = dialogChrome.inkMuted,
                    )
                    if (canRescan && onRescan != null) {
                        Button(
                            onClick = onRescan,
                            enabled = !isScanning,
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = dialogChrome.accent,
                                    contentColor = accentIconTint,
                                ),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text =
                                    if (isScanning) {
                                        stringResource(UiR.string.tts_ai_cast_scanning)
                                    } else {
                                        stringResource(UiR.string.tts_ai_cast_scan_now)
                                    },
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(cast, key = { it.canonicalName.lowercase() }) { character ->
                        CastCharacterRow(
                            character = character,
                            formattedVoices = formattedVoices,
                            dialogueConfig = dialogueConfig,
                            chrome = dialogChrome,
                            onClick = { editingCharacter = character },
                        )
                    }
                }
            }

            if (cast.isNotEmpty() && onClearCast != null) {
                QuietHairlineDivider(dialogChrome)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onClearCast) {
                        Icon(
                            imageVector = Lucide.Trash2,
                            contentDescription = null,
                            tint = dialogChrome.inkMuted,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(UiR.string.tts_ai_cast_clear_book),
                            style = MaterialTheme.typography.labelMedium,
                            color = dialogChrome.inkMuted,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CastCharacterRow(
    character: BookCharacterVoice,
    formattedVoices: List<FormattedTtsVoice>,
    dialogueConfig: TtsDialogueConfig?,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val slotLabel = voiceSlotDisplayLabel(character.slot)
    val assignedVoiceTitle =
        character.assignedVoiceId?.let { id ->
            formattedVoices.firstOrNull { it.voice.id == id }?.displayTitle ?: id
        }
    val slotVoiceTitle =
        if (assignedVoiceTitle == null) {
            dialogueConfig?.voiceIdFor(character.slot)?.let { id ->
                formattedVoices.firstOrNull { it.voice.id == id }?.displayTitle ?: id
            }
        } else {
            null
        }
    val voiceSummary =
        when {
            assignedVoiceTitle != null -> assignedVoiceTitle
            slotVoiceTitle != null -> "$slotLabel · $slotVoiceTitle"
            else -> stringResource(UiR.string.tts_ai_cast_voice_slot_default, slotLabel)
        }
    val genderLabel = genderDisplayLabel(character.gender)
    val ageLabel = ageGroupDisplayLabel(character.ageGroup)
    val pitchPercent = (character.pitchBias * 100f).roundToInt()

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(chrome.groupBg.copy(alpha = 0.55f))
                .quietPressHighlight(
                    chrome = chrome,
                    onClick = onClick,
                    cornerRadius = 12.dp,
                ).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (character.assignedVoiceId != null) {
                            chrome.accent.copy(alpha = 0.16f)
                        } else {
                            chrome.card
                        },
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = character.canonicalName.take(1).uppercase(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (character.assignedVoiceId != null) chrome.accent else chrome.ink,
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = character.canonicalName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (character.aliases.isNotEmpty()) {
                Text(
                    text = stringResource(UiR.string.tts_ai_cast_aliases, character.aliases.take(3).joinToString(", ")),
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CastMetaPill(label = genderLabel, chrome = chrome)
                if (ageLabel != null) {
                    CastMetaPill(label = ageLabel, chrome = chrome)
                }
                if (character.timbre != DialogueVoiceTimbre.NEUTRAL) {
                    CastMetaPill(
                        label =
                            character.timbre.name
                                .lowercase()
                                .replaceFirstChar { it.uppercase() },
                        chrome = chrome,
                    )
                }
                if (abs(pitchPercent) >= 1) {
                    val sign = if (pitchPercent > 0) "+" else ""
                    CastMetaPill(label = "${sign}$pitchPercent%", chrome = chrome, highlight = true)
                }
            }
            Text(
                text = voiceSummary,
                style = MaterialTheme.typography.labelSmall,
                color = if (assignedVoiceTitle != null) chrome.accent else chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Icon(
            imageVector = Lucide.ChevronRight,
            contentDescription = null,
            tint = chrome.inkMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun CastMetaPill(
    label: String,
    chrome: QuietChromeTokens,
    highlight: Boolean = false,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (highlight) chrome.accent.copy(alpha = 0.14f) else chrome.card)
                .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight) chrome.accent else chrome.inkMuted,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TtsCharacterEditDialog(
    character: BookCharacterVoice,
    formattedVoices: List<FormattedTtsVoice>,
    prioritizedLanguages: List<TtsLanguageGroup>,
    selectedLanguageTag: String,
    dialogueConfig: TtsDialogueConfig?,
    chrome: QuietChromeTokens,
    onSave: (BookCharacterVoice) -> Unit,
    onRemove: () -> Unit,
    onPreviewVoice: ((String) -> Unit)? = null,
    onStopPreview: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var selectedGender by remember(character) { mutableStateOf(character.gender) }
    var selectedSlot by remember(character) { mutableStateOf(character.slot) }
    var assignedVoiceId by remember(character) { mutableStateOf(character.assignedVoiceId) }
    var pitchBias by remember(character) { mutableFloatStateOf(character.pitchBias.coerceIn(-0.2f, 0.2f)) }
    var showVoicePicker by remember { mutableStateOf(false) }

    if (showVoicePicker) {
        val initialGenderFilter =
            when (selectedGender) {
                DialogueGender.FEMALE -> TtsVoiceGender.FEMALE
                DialogueGender.MALE -> TtsVoiceGender.MALE
                DialogueGender.UNKNOWN -> null
            }
        TtsVoicePickerDialog(
            state =
                TtsUiState(
                    selectedVoiceId = assignedVoiceId,
                    selectedLanguageTag = selectedLanguageTag,
                    availableVoices = formattedVoices.map { it.voice },
                ),
            formattedVoices = formattedVoices,
            prioritizedLanguages = prioritizedLanguages,
            chrome = chrome,
            initialGenderFilter = initialGenderFilter,
            onSelectLanguage = {},
            onSelectVoice = { id ->
                assignedVoiceId = id.ifBlank { null }
            },
            onPreviewVoice = onPreviewVoice,
            onStopPreview = onStopPreview,
            onDismiss = { showVoicePicker = false },
        )
    }

    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(22.dp),
    ) {
        val dialogChrome = chrome.adaptedForQuietGlass()
        val accentIconTint = if (dialogChrome.accent.luminance() > 0.45f) Color(0xFF1F1C18) else Color.White
        val slotLabel = voiceSlotDisplayLabel(selectedSlot)
        val assignedVoiceTitle =
            assignedVoiceId?.let { id ->
                formattedVoices.firstOrNull { it.voice.id == id }?.displayTitle ?: id
            } ?: stringResource(UiR.string.tts_ai_cast_voice_slot_default, slotLabel)

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = character.canonicalName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = dialogChrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(UiR.string.tts_ai_cast_edit_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = dialogChrome.inkMuted,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Lucide.X,
                        contentDescription = stringResource(UiR.string.action_close),
                        tint = dialogChrome.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            QuietHairlineDivider(dialogChrome)

            // Direct voice assignment row
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(dialogChrome.groupBg.copy(alpha = 0.6f))
                        .quietPressHighlight(
                            chrome = dialogChrome,
                            onClick = { showVoicePicker = true },
                            cornerRadius = 12.dp,
                        ).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Lucide.Volume2,
                    contentDescription = null,
                    tint = if (assignedVoiceId != null) dialogChrome.accent else dialogChrome.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(UiR.string.tts_ai_cast_voice_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = dialogChrome.ink,
                    )
                    Text(
                        text = assignedVoiceTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (assignedVoiceId != null) dialogChrome.accent else dialogChrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Lucide.ChevronRight,
                    contentDescription = null,
                    tint = dialogChrome.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }

            // Voice slot selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(UiR.string.tts_ai_cast_slot_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = dialogChrome.inkMuted,
                )
                val allSlots =
                    listOf(
                        TtsVoiceSlot.MALE_1,
                        TtsVoiceSlot.MALE_2,
                        TtsVoiceSlot.FEMALE_1,
                        TtsVoiceSlot.FEMALE_2,
                        TtsVoiceSlot.NARRATOR,
                    )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (slot in allSlots) {
                        QuietChoicePill(
                            label = voiceSlotDisplayLabel(slot),
                            selected = selectedSlot == slot,
                            onClick = { selectedSlot = slot },
                            chrome = dialogChrome,
                        )
                    }
                }
            }

            // Gender selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(UiR.string.tts_ai_cast_gender_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = dialogChrome.inkMuted,
                )
                val genders = listOf(DialogueGender.MALE, DialogueGender.FEMALE, DialogueGender.UNKNOWN)
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.tts_gender_male),
                            stringResource(UiR.string.tts_gender_female),
                            stringResource(UiR.string.tts_ai_cast_gender_unknown),
                        ),
                    selectedIndex = genders.indexOf(selectedGender).coerceAtLeast(0),
                    onSelect = { idx -> selectedGender = genders[idx] },
                    chrome = dialogChrome,
                )
            }

            // Pitch offset slider (-20% to +20%)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val pct = (pitchBias * 100f).roundToInt()
                val sign = if (pct > 0) "+" else ""
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(UiR.string.tts_ai_cast_pitch_bias),
                        style = MaterialTheme.typography.labelMedium,
                        color = dialogChrome.inkMuted,
                    )
                    Text(
                        text = "${sign}$pct%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (pct != 0) dialogChrome.accent else dialogChrome.ink,
                    )
                }
                Slider(
                    value = pitchBias,
                    onValueChange = { raw ->
                        val snapped = (raw * 20f).roundToInt() / 20f
                        pitchBias = snapped.coerceIn(-0.2f, 0.2f)
                    },
                    valueRange = -0.2f..0.2f,
                    colors =
                        SliderDefaults.colors(
                            thumbColor = dialogChrome.accent,
                            activeTrackColor = dialogChrome.accent,
                            inactiveTrackColor = dialogChrome.groupBg,
                        ),
                )
            }

            QuietHairlineDivider(dialogChrome)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onRemove) {
                    Icon(
                        imageVector = Lucide.Trash2,
                        contentDescription = null,
                        tint = dialogChrome.inkMuted,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(UiR.string.tts_ai_cast_remove_character),
                        style = MaterialTheme.typography.labelMedium,
                        color = dialogChrome.inkMuted,
                    )
                }
                Button(
                    onClick = {
                        onSave(
                            character.copy(
                                gender = selectedGender,
                                slot = selectedSlot,
                                assignedVoiceId = assignedVoiceId,
                                pitchBias = pitchBias,
                            ),
                        )
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = dialogChrome.accent,
                            contentColor = accentIconTint,
                        ),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = stringResource(UiR.string.action_save),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun voiceSlotDisplayLabel(slot: TtsVoiceSlot): String =
    when (slot) {
        TtsVoiceSlot.MALE_1 -> stringResource(UiR.string.tts_ai_voice_slot_male_1)
        TtsVoiceSlot.MALE_2 -> stringResource(UiR.string.tts_ai_voice_slot_male_2)
        TtsVoiceSlot.FEMALE_1 -> stringResource(UiR.string.tts_ai_voice_slot_female_1)
        TtsVoiceSlot.FEMALE_2 -> stringResource(UiR.string.tts_ai_voice_slot_female_2)
        TtsVoiceSlot.NARRATOR -> stringResource(UiR.string.tts_ai_cast_slot_narrator)
    }

@Composable
private fun genderDisplayLabel(gender: DialogueGender): String =
    when (gender) {
        DialogueGender.MALE -> stringResource(UiR.string.tts_gender_male)
        DialogueGender.FEMALE -> stringResource(UiR.string.tts_gender_female)
        DialogueGender.UNKNOWN -> stringResource(UiR.string.tts_ai_cast_gender_unknown)
    }

@Composable
private fun ageGroupDisplayLabel(ageGroup: DialogueAgeGroup): String? =
    when (ageGroup) {
        DialogueAgeGroup.CHILD -> stringResource(UiR.string.tts_ai_cast_age_child)
        DialogueAgeGroup.YOUNG -> stringResource(UiR.string.tts_ai_cast_age_young)
        DialogueAgeGroup.ADULT -> stringResource(UiR.string.tts_ai_cast_age_adult)
        DialogueAgeGroup.ELDER -> stringResource(UiR.string.tts_ai_cast_age_elder)
        DialogueAgeGroup.UNKNOWN -> null
    }
