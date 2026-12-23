package com.linleon.reader.feature.tts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsUiState

/** Compact read-aloud control panel supporting Android TTS and offline Sherpa-ONNX packs. */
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
) {
    val spacing = LocalReaderSpacing.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            state.errorMessage?.let { error ->
                Text(text = error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onSkipPrevious) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous sentence")
                }
                if (state.playbackState == TtsPlaybackState.PLAYING) {
                    IconButton(onClick = onPause) {
                        Icon(Icons.Default.Pause, contentDescription = "Pause speech")
                    }
                } else {
                    IconButton(onClick = onPlay) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play speech")
                    }
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop speech")
                }
                IconButton(onClick = onSkipNext) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next sentence")
                }
            }

            Text("Speed: ${"%.2f".format(state.speechRate)}x", style = MaterialTheme.typography.labelMedium)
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

            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                FilterChip(
                    selected = state.engineType == TtsEngineType.ANDROID_TTS,
                    onClick = { onSetEngine(TtsEngineType.ANDROID_TTS) },
                    label = { Text("System TTS") },
                )
                FilterChip(
                    selected = state.engineType == TtsEngineType.SHERPA_ONNX,
                    onClick = { onSetEngine(TtsEngineType.SHERPA_ONNX) },
                    label = { Text("Offline Sherpa-ONNX") },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                val timerOptions = listOf(null to "Off", 15 to "15m", 30 to "30m", 60 to "60m")
                for ((minutes, label) in timerOptions) {
                    FilterChip(
                        selected = state.sleepTimerRemainingMinutes == minutes,
                        onClick = { onSetSleepTimer(minutes) },
                        label = { Text(label) },
                    )
                }
            }

            if (state.engineType == TtsEngineType.SHERPA_ONNX && state.voicePacks.isNotEmpty()) {
                for (pack in state.voicePacks) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(pack.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        if (pack.isInstalled) {
                            Text("Installed", style = MaterialTheme.typography.labelMedium)
                        } else {
                            Button(onClick = { onInstallPack(pack.id) }) {
                                Text("Install")
                            }
                        }
                    }
                }
            }
        }
    }
}
