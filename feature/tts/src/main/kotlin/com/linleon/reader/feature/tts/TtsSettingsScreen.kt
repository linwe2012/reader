package com.linleon.reader.feature.tts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsUiState
import java.util.Locale
import kotlin.math.abs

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

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = "Text-to-speech (TTS)",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Lucide.ArrowLeft, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onRefreshVoices) {
                        Icon(Lucide.RefreshCw, contentDescription = "Refresh voices")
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
            TtsSectionLabel("Voice preview")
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
                            onClick = { if (isPlaying) onStopPreview() else onPreviewVoice(sampleText) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Lucide.Square else Lucide.Play,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isPlaying) "Stop preview" else "Test voice")
                        }
                    }
                }
            }

            TtsSectionLabel("Speed & pitch")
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
                                text = "Speech rate",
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
                            text = "Pitch: ${"%.2f".format(state.pitch)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (abs(state.pitch - TtsUiState.DEFAULT_PITCH) > 0.02f) {
                            TextButton(onClick = { onSetPitch(TtsUiState.DEFAULT_PITCH) }) {
                                Text("Reset")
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

            TtsSectionLabel("Sleep timer")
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
                            Text("Auto-pause timer", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text =
                                    state.sleepTimerRemainingMinutes?.let { "Stops in $it min" }
                                        ?: "Play until paused or chapter ends",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val timerOptions = listOf(null to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m")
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

            TtsSectionLabel("Language & voice")
            TtsSettingsCard {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSetMultilingualMode(!state.multilingualMode) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TtsIconBadge(Lucide.Globe)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("Multilingual mode", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "Auto-detect Chinese, English, Japanese, and Korean per sentence",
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
                        text = "Preferred language",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (availableLanguages.isEmpty()) {
                        Text(
                            text = "No voices loaded yet. Tap refresh or open system TTS settings below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = onRefreshVoices) {
                            Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Refresh voices")
                        }
                    } else {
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
                }
                if (filteredVoices.isNotEmpty()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        VoiceOptionRow(
                            title = "System default voice",
                            subtitle = "Use Android TTS engine default",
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

            TtsSectionLabel("Speech engine")
            TtsSettingsCard {
                if (state.availableAndroidEngines.isNotEmpty()) {
                    VoiceOptionRow(
                        title = "System default",
                        subtitle = "Use your device's preferred speech engine",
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
                            .clickable(onClick = onOpenSystemTtsSettings)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TtsIconBadge(Lucide.Settings)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("System TTS settings", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "${state.availableVoices.size} installed voices · Download offline voice data",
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
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                contentDescription = "Selected",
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
