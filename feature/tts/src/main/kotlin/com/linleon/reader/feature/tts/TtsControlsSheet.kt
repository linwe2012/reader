package com.linleon.reader.feature.tts

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.Square
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsUiState
import java.util.Locale
import kotlin.math.abs
import com.linleon.reader.core.ui.R as UiR

/**
 * Embeddable Voice (`🔊`) panel for the unified 3-tab bottom drawer in the Reader.
 * Styled to match the Quiet Reader restrained paper-and-mineral voice drawer.
 */
@Composable
fun TtsDrawerContent(
    state: TtsUiState,
    chrome: QuietChromeTokens,
    chapterTitle: String,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSetRate: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onSetLanguage: (String) -> Unit,
    onSetVoice: (String) -> Unit,
    onSetMultilingualMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onSetAndroidEngine: (String?) -> Unit = {},
) {
    val context = LocalContext.current
    val isPlaying = state.playbackState == TtsPlaybackState.PLAYING
    val isBuffering = state.playbackState == TtsPlaybackState.BUFFERING
    val isError = state.playbackState == TtsPlaybackState.ERROR
    val isActive = state.playbackState != TtsPlaybackState.IDLE && !isError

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

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Playback status header card with circular mineral-accent Play/Pause button
        QuietGroupCard(chrome = chrome) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(chrome.accent)
                            .clickable {
                                when {
                                    isPlaying -> onPause()
                                    isBuffering -> onStop()
                                    else -> onPlay()
                                }
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Lucide.Pause else Lucide.Play,
                            contentDescription =
                                if (isPlaying) {
                                    stringResource(UiR.string.tts_pause_speech)
                                } else {
                                    stringResource(UiR.string.tts_play_speech)
                                },
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text =
                            if (isPlaying) {
                                stringResource(UiR.string.tts_reading_aloud)
                            } else {
                                stringResource(UiR.string.tts_voice_read_aloud)
                            },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text =
                            state.currentSentence
                                ?.text
                                ?.takeIf { it.isNotBlank() }
                                ?: chapterTitle.ifBlank { stringResource(UiR.string.tts_tap_play_hint) },
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .background(
                                if (isError) {
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                } else {
                                    chrome.card
                                },
                            ).padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text =
                            when (state.playbackState) {
                                TtsPlaybackState.PLAYING -> stringResource(UiR.string.tts_state_playing)
                                TtsPlaybackState.BUFFERING -> stringResource(UiR.string.tts_state_starting)
                                TtsPlaybackState.PAUSED -> stringResource(UiR.string.tts_state_paused)
                                TtsPlaybackState.ERROR -> stringResource(UiR.string.tts_state_error)
                                TtsPlaybackState.IDLE -> stringResource(UiR.string.tts_state_ready)
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isError) MaterialTheme.colorScheme.error else chrome.inkMuted,
                    )
                }
            }

            state.errorMessage?.let { error ->
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onSkipPrevious) {
                    Icon(Lucide.SkipBack, contentDescription = stringResource(UiR.string.tts_prev_sentence), tint = chrome.ink)
                }
                IconButton(onClick = onStop, enabled = isActive) {
                    Icon(
                        Lucide.Square,
                        contentDescription = stringResource(UiR.string.tts_stop_speech),
                        tint = if (isActive) chrome.ink else chrome.inkMuted.copy(alpha = 0.38f),
                    )
                }
                IconButton(onClick = onSkipNext) {
                    Icon(Lucide.SkipForward, contentDescription = stringResource(UiR.string.tts_next_sentence), tint = chrome.ink)
                }
            }
        }

        // Voice & Language selector card
        if (availableLanguages.isNotEmpty() || filteredVoices.isNotEmpty()) {
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(UiR.string.tts_voice_and_language), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
                    val activeVoiceLabel =
                        filteredVoices
                            .firstOrNull { it.id == state.selectedVoiceId }
                            ?.name
                            ?.substringAfterLast('-')
                            ?.substringAfterLast('_')
                            ?: stringResource(UiR.string.tts_system_default)
                    Text(
                        text = activeVoiceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (availableLanguages.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            VoiceSelectPill(
                                label = stringResource(UiR.string.label_auto),
                                selected = state.selectedLanguageTag.isBlank(),
                                chrome = chrome,
                                onClick = { onSetLanguage("") },
                            )
                        }
                        items(availableLanguages, key = { it.first }) { (tag, label) ->
                            VoiceSelectPill(
                                label = label,
                                selected = state.selectedLanguageTag.equals(tag, ignoreCase = true),
                                chrome = chrome,
                                onClick = { onSetLanguage(tag) },
                            )
                        }
                    }
                }
                if (filteredVoices.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            VoiceOptionCard(
                                title = stringResource(UiR.string.tts_system_default),
                                subtitle = stringResource(UiR.string.tts_active_device_voice),
                                selected = state.selectedVoiceId == null,
                                chrome = chrome,
                                onClick = { onSetVoice("") },
                            )
                        }
                        items(filteredVoices.take(24), key = { it.id }) { voice ->
                            val shortName =
                                voice.name
                                    .substringAfterLast('-')
                                    .substringAfterLast('_')
                                    .ifBlank { voice.name }
                            VoiceOptionCard(
                                title = shortName,
                                subtitle = voice.locale,
                                selected = state.selectedVoiceId == voice.id,
                                chrome = chrome,
                                onClick = { onSetVoice(voice.id) },
                            )
                        }
                    }
                }
            }
        }

        // Speech Speed segmented control (0.85x · 1.0x · 1.25x · 1.5x · 2.0x)
        QuietGroupCard(chrome = chrome) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(UiR.string.tts_reading_speed), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
                Text("${"%.2f".format(state.speechRate)}×", style = MaterialTheme.typography.labelMedium, color = chrome.inkMuted)
            }
            val speeds = listOf(0.85f, 1.0f, 1.25f, 1.5f, 2.0f)
            val speedLabels = listOf("0.85×", "1.0×", "1.25×", "1.5×", "2.0×")
            val selectedSpeedIdx =
                speeds.indices.minByOrNull { abs(speeds[it] - state.speechRate) } ?: 1
            QuietSegmentedControl(
                items = speedLabels,
                selectedIndex = selectedSpeedIdx,
                onSelect = { idx -> onSetRate(speeds[idx]) },
                chrome = chrome,
            )
            QuietHairlineDivider(chrome)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(UiR.string.tts_pitch), style = MaterialTheme.typography.bodyMedium, color = chrome.ink)
                Text("${"%.2f".format(state.pitch)}", style = MaterialTheme.typography.labelMedium, color = chrome.inkMuted)
            }
            QuietThinSlider(
                value = state.pitch,
                onValueChange = onSetPitch,
                chrome = chrome,
                valueRange = TtsUiState.MIN_PITCH..TtsUiState.MAX_PITCH,
            )
        }

        // Sleep Timer + Multilingual Auto-Detect + Engine Settings
        QuietGroupCard(chrome = chrome) {
            Text(stringResource(UiR.string.tts_sleep_timer), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
            val timerValues = listOf(null, 15, 30, 60)
            val timerLabels = listOf(stringResource(UiR.string.label_off), "15m", "30m", "60m")
            val selectedTimerIdx = timerValues.indexOf(state.sleepTimerRemainingMinutes).coerceAtLeast(0)
            QuietSegmentedControl(
                items = timerLabels,
                selectedIndex = selectedTimerIdx,
                onSelect = { idx -> onSetSleepTimer(timerValues[idx]) },
                chrome = chrome,
            )
            QuietHairlineDivider(chrome)
            QuietSwitchRow(
                title = stringResource(UiR.string.tts_multilingual_auto),
                subtitle = stringResource(UiR.string.tts_multilingual_auto_sub),
                checked = state.multilingualMode,
                onCheckedChange = onSetMultilingualMode,
                chrome = chrome,
            )
            QuietHairlineDivider(chrome)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(UiR.string.tts_speech_engine), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, chrome.border),
                ) {
                    Icon(Lucide.Settings, contentDescription = null, modifier = Modifier.size(15.dp), tint = chrome.ink)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(UiR.string.tts_system_settings), color = chrome.ink, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (state.availableAndroidEngines.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        VoiceSelectPill(
                            label = stringResource(UiR.string.tts_system_default),
                            selected = state.selectedAndroidEnginePackage == null,
                            chrome = chrome,
                            onClick = { onSetAndroidEngine(null) },
                        )
                    }
                    items(state.availableAndroidEngines, key = { it.packageName }) { engine ->
                        VoiceSelectPill(
                            label = engine.label,
                            selected = state.selectedAndroidEnginePackage == engine.packageName,
                            chrome = chrome,
                            onClick = { onSetAndroidEngine(engine.packageName) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceSelectPill(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(if (selected) chrome.card else Color.Transparent)
                .border(
                    width = if (selected) 1.25.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                    shape = shape,
                ).clickable(onClick = onClick)
                .padding(horizontal = 11.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) chrome.ink else chrome.inkMuted,
        )
    }
}

@Composable
private fun VoiceOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier =
            Modifier
                .width(138.dp)
                .clip(shape)
                .background(if (selected) chrome.card else Color.Transparent)
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                    shape = shape,
                ).clickable(onClick = onClick)
                .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = chrome.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = chrome.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Standalone sheet wrapper kept for backward compatibility. */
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
    onSetAndroidEngine: (String?) -> Unit = {},
) {
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        color = chrome.surface,
        contentColor = chrome.ink,
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .navigationBarsPadding(),
        ) {
            TtsDrawerContent(
                state = state,
                chrome = chrome,
                chapterTitle = "",
                onPlay = onPlay,
                onPause = onPause,
                onStop = onStop,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext,
                onSetRate = onSetRate,
                onSetPitch = onSetPitch,
                onSetSleepTimer = onSetSleepTimer,
                onSetLanguage = onSetLanguage,
                onSetVoice = onSetVoice,
                onSetMultilingualMode = onSetMultilingualMode,
                onSetAndroidEngine = onSetAndroidEngine,
            )
        }
    }
}
