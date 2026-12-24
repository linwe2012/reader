package com.linleon.reader.feature.tts

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.Square
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsUiState
import java.util.Locale

/** ReadEra-inspired Read Aloud panel with Language, Voice, Multilingual mode, Rate, Pitch, and Timer. */
@Composable
fun TtsControlsSheet(
    state: TtsUiState,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSetRate: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onSetEngine: (TtsEngineType) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onInstallPack: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSetLanguage: (String) -> Unit = {},
    onSetVoice: (String) -> Unit = {},
    onSetMultilingualMode: (Boolean) -> Unit = {},
) {
    val spacing = LocalReaderSpacing.current
    val context = LocalContext.current

    val availableLanguages =
        remember(state.availableVoices) {
            state.availableVoices
                .map { it.locale.substringBefore('-').ifBlank { it.locale } }
                .distinct()
                .sorted()
                .map { tag ->
                    val label =
                        Locale
                            .forLanguageTag(tag)
                            .getDisplayLanguage(Locale.getDefault())
                            .replaceFirstChar(Char::uppercase)
                            .ifBlank { tag }
                    tag to label
                }
        }
    val filteredVoices =
        remember(state.availableVoices, state.selectedLanguageTag) {
            if (state.selectedLanguageTag.isBlank()) {
                state.availableVoices
            } else {
                state.availableVoices.filter {
                    it.locale.equals(state.selectedLanguageTag, ignoreCase = true) ||
                        it.locale.startsWith("${state.selectedLanguageTag}-", ignoreCase = true)
                }
            }
        }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 10.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Read Aloud", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onDismiss) { Text("Close") }
            }

            state.currentSentence?.let { sentence ->
                Text(
                    text = sentence.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            state.errorMessage?.let { error ->
                Text(text = error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onSkipPrevious) {
                    Icon(Lucide.SkipBack, contentDescription = "Previous sentence")
                }
                if (state.playbackState == TtsPlaybackState.PLAYING) {
                    IconButton(onClick = onPause) {
                        Icon(Lucide.Pause, contentDescription = "Pause speech")
                    }
                } else {
                    IconButton(onClick = onPlay) {
                        Icon(Lucide.Play, contentDescription = "Play speech")
                    }
                }
                IconButton(onClick = onStop) {
                    Icon(Lucide.Square, contentDescription = "Stop speech")
                }
                IconButton(onClick = onSkipNext) {
                    Icon(Lucide.SkipForward, contentDescription = "Next sentence")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Multilingual mode (auto-switch voice between Chinese / English / Japanese / Korean)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Multilingual mode", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Auto-detect language per sentence",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.multilingualMode,
                    onCheckedChange = onSetMultilingualMode,
                )
            }

            // Language picker
            if (availableLanguages.isNotEmpty()) {
                Text("Language", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = state.selectedLanguageTag.isBlank(),
                            onClick = { onSetLanguage("") },
                            label = { Text("Auto") },
                        )
                    }
                    items(availableLanguages, key = { it.first }) { (tag, label) ->
                        FilterChip(
                            selected = state.selectedLanguageTag.equals(tag, ignoreCase = true),
                            onClick = { onSetLanguage(tag) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            // Voice picker
            if (filteredVoices.isNotEmpty()) {
                Text("Voice", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = state.selectedVoiceId == null,
                            onClick = { onSetVoice("") },
                            label = { Text("System default") },
                        )
                    }
                    items(filteredVoices.take(24), key = { it.id }) { voice ->
                        val shortName =
                            voice.name
                                .substringAfterLast('-')
                                .substringAfterLast('_')
                                .ifBlank { voice.name }
                        FilterChip(
                            selected = state.selectedVoiceId == voice.id,
                            onClick = { onSetVoice(voice.id) },
                            label = { Text("$shortName (${voice.locale})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Speech rate slider + quick chips
            Text("Speech rate: ${"%.2f".format(state.speechRate)}x", style = MaterialTheme.typography.labelMedium)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                for (speed in listOf(0.8f, 1.0f, 1.25f, 1.5f, 2.0f)) {
                    FilterChip(
                        selected = kotlin.math.abs(state.speechRate - speed) < 0.05f,
                        onClick = { onSetRate(speed) },
                        label = { Text("${speed}x") },
                    )
                }
            }
            Slider(
                value = state.speechRate,
                onValueChange = onSetRate,
                valueRange = TtsUiState.MIN_RATE..TtsUiState.MAX_RATE,
            )

            Text("Pitch: ${"%.2f".format(state.pitch)}", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = state.pitch,
                onValueChange = onSetPitch,
                valueRange = TtsUiState.MIN_PITCH..TtsUiState.MAX_PITCH,
            )

            Text("Sleep timer", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val timerOptions = listOf(null to "Off", 15 to "15m", 30 to "30m", 60 to "60m")
                for ((minutes, label) in timerOptions) {
                    FilterChip(
                        selected = state.sleepTimerRemainingMinutes == minutes,
                        onClick = { onSetSleepTimer(minutes) },
                        label = { Text(label) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Engine: System TTS", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                ) {
                    Icon(Lucide.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Engine settings")
                }
            }
        }
    }
}
