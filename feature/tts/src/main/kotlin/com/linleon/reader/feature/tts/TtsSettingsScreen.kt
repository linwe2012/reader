package com.linleon.reader.feature.tts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsUiState
import java.util.Locale
import kotlin.math.abs
import com.linleon.reader.core.ui.R as UiR

/**
 * Dedicated Text-to-Speech settings screen backed by Android's system TextToSpeech engines.
 */
@Composable
fun TtsSettingsScreen(
    state: TtsUiState,
    onBack: () -> Unit,
    onSetLanguage: (String) -> Unit,
    onSetVoice: (String) -> Unit,
    onSetMultilingualMode: (Boolean) -> Unit,
    onSetRate: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onStopPreview: () -> Unit,
    onRefreshVoices: () -> Unit,
    onOpenSystemTtsSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onSetAndroidEngine: (String?) -> Unit = {},
) {
    val spacing = LocalReaderSpacing.current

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
    val sampleText = remember(state.selectedLanguageTag) { sampleSentenceForLanguage(state.selectedLanguageTag) }
    val isPlaying = state.playbackState == TtsPlaybackState.PLAYING
    val isBuffering = state.playbackState == TtsPlaybackState.BUFFERING

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_tts),
                onTitleClick = onBack,
                navigationIcon = {
                    ReaderBackButton(onClick = onBack) {
                        Icon(Lucide.ArrowLeft, contentDescription = stringResource(UiR.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = onRefreshVoices) {
                        Icon(Lucide.RefreshCw, contentDescription = stringResource(UiR.string.tts_refresh_voices))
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
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            TtsSectionLabel(stringResource(UiR.string.tts_voice_preview))
            TtsSettingsCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = sampleText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.errorMessage?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { if (isPlaying || isBuffering) onStopPreview() else onPreviewVoice(sampleText) },
                            modifier = Modifier.weight(1f),
                        ) {
                            if (isBuffering) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = if (isPlaying) Lucide.Square else Lucide.Play,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    when {
                                        isBuffering -> UiR.string.tts_state_starting
                                        isPlaying -> UiR.string.tts_stop_preview
                                        else -> UiR.string.tts_test_voice
                                    },
                                ),
                            )
                        }
                    }
                }
            }

            TtsSectionLabel(stringResource(UiR.string.tts_speed_and_pitch))
            TtsSettingsCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TtsIconBadge(Lucide.Gauge)
                            Text(
                                text = stringResource(UiR.string.tts_speech_rate),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "${"%.2f".format(state.speechRate)}x",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (speed in listOf(0.8f, 1.0f, 1.25f, 1.5f, 2.0f)) {
                            FilterChip(
                                selected = abs(state.speechRate - speed) < 0.05f,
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
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(UiR.string.tts_pitch_value, "%.2f".format(state.pitch)),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (abs(state.pitch - TtsUiState.DEFAULT_PITCH) > 0.02f) {
                            TextButton(onClick = { onSetPitch(TtsUiState.DEFAULT_PITCH) }) {
                                Text(stringResource(UiR.string.action_reset))
                            }
                        }
                    }
                    Slider(
                        value = state.pitch,
                        onValueChange = onSetPitch,
                        valueRange = TtsUiState.MIN_PITCH..TtsUiState.MAX_PITCH,
                    )
                }
            }

            TtsSectionLabel(stringResource(UiR.string.tts_sleep_timer))
            TtsSettingsCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TtsIconBadge(Lucide.Clock)
                        Column {
                            Text(stringResource(UiR.string.tts_auto_pause_timer), style = MaterialTheme.typography.titleSmall)
                            Text(
                                text =
                                    state.sleepTimerRemainingMinutes?.let {
                                        stringResource(UiR.string.tts_stops_in_min, it)
                                    } ?: stringResource(UiR.string.tts_play_until_paused),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val timerOptions =
                            listOf(
                                null to stringResource(UiR.string.label_off),
                                15 to "15m",
                                30 to "30m",
                                45 to "45m",
                                60 to "60m",
                            )
                        for ((minutes, label) in timerOptions) {
                            FilterChip(
                                selected = state.sleepTimerRemainingMinutes == minutes,
                                onClick = { onSetSleepTimer(minutes) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }

            TtsSectionLabel(stringResource(UiR.string.tts_language_and_voice))
            TtsSettingsCard {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .quietPressHighlight(
                                pressedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                onClick = { onSetMultilingualMode(!state.multilingualMode) },
                                cornerRadius = 14.dp,
                            ).padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TtsIconBadge(Lucide.Globe)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(stringResource(UiR.string.tts_multilingual_mode), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = stringResource(UiR.string.tts_multilingual_mode_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.multilingualMode,
                        onCheckedChange = onSetMultilingualMode,
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(UiR.string.tts_preferred_language),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (availableLanguages.isEmpty()) {
                        Text(
                            text = stringResource(UiR.string.tts_no_voices_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = onRefreshVoices) {
                            Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(UiR.string.tts_refresh_voices))
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = state.selectedLanguageTag.isBlank(),
                                    onClick = { onSetLanguage("") },
                                    label = { Text(stringResource(UiR.string.label_auto)) },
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
                }
                if (filteredVoices.isNotEmpty()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        VoiceOptionRow(
                            title = stringResource(UiR.string.tts_system_default_voice),
                            subtitle = stringResource(UiR.string.tts_system_default_voice_sub),
                            selected = state.selectedVoiceId == null,
                            onClick = { onSetVoice("") },
                        )
                        for (voice in filteredVoices.take(40)) {
                            val shortName =
                                voice.name
                                    .substringAfterLast('-')
                                    .substringAfterLast('_')
                                    .ifBlank { voice.name }
                            VoiceOptionRow(
                                title = shortName,
                                subtitle = "${voice.locale} · ${voice.name}",
                                selected = state.selectedVoiceId == voice.id,
                                onClick = { onSetVoice(voice.id) },
                            )
                        }
                    }
                }
            }

            TtsSectionLabel(stringResource(UiR.string.tts_speech_engine))
            TtsSettingsCard {
                if (state.availableAndroidEngines.isNotEmpty()) {
                    VoiceOptionRow(
                        title = stringResource(UiR.string.tts_system_default),
                        subtitle = stringResource(UiR.string.tts_system_engine_sub),
                        selected = state.selectedAndroidEnginePackage == null,
                        onClick = { onSetAndroidEngine(null) },
                    )
                    for (engine in state.availableAndroidEngines) {
                        VoiceOptionRow(
                            title = engine.label,
                            subtitle = engine.packageName,
                            selected = state.selectedAndroidEnginePackage == engine.packageName,
                            onClick = { onSetAndroidEngine(engine.packageName) },
                        )
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .quietPressHighlight(
                                pressedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                onClick = onOpenSystemTtsSettings,
                                cornerRadius = 14.dp,
                            ).padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TtsIconBadge(Lucide.Settings)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(stringResource(UiR.string.tts_system_tts_settings), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = stringResource(UiR.string.tts_installed_voices_sub, state.availableVoices.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Lucide.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun VoiceOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .quietPressHighlight(
                    pressedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    onClick = onClick,
                    cornerRadius = 12.dp,
                ).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TtsIconBadge(Lucide.Volume2)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(
                Lucide.Check,
                contentDescription = stringResource(UiR.string.action_selected),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun TtsSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, top = 6.dp),
    )
}

@Composable
private fun TtsSettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun TtsIconBadge(icon: ImageVector) {
    Box(
        modifier =
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

private fun sampleSentenceForLanguage(tag: String): String =
    when {
        tag.startsWith("zh", ignoreCase = true) -> "你好，这是系统语音朗读的试听效果。"
        tag.startsWith("ja", ignoreCase = true) -> "こんにちは、これは音声読み上げのテストです。"
        tag.startsWith("ko", ignoreCase = true) -> "안녕하세요, 이것은 음성 읽기 테스트입니다."
        tag.startsWith("es", ignoreCase = true) -> "Hola, esta es una prueba de lectura en voz alta."
        else -> "Hello, this is a preview of your selected text-to-speech voice and speed."
    }
