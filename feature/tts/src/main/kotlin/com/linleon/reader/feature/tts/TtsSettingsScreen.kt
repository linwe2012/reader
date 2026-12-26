package com.linleon.reader.feature.tts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsUiState
import kotlin.math.abs
import com.linleon.reader.core.ui.R as UiR

/**
 * Dedicated Text-to-Speech settings screen styled with Quiet Reader components
 * and a searchable, language-prioritized voice picker.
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
    onSetStripQuotesAndSymbols: (Boolean) -> Unit = {},
    doubleTapToJumpSentence: Boolean = true,
    onSetDoubleTapToJumpSentence: (Boolean) -> Unit = {},
    onSetAndroidEngine: (String?) -> Unit = {},
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    val defaultVoiceSuffix = stringResource(UiR.string.tts_badge_default)
    val numberedTemplate = stringResource(UiR.string.tts_voice_numbered, 1)
    val formattedVoices =
        remember(state.availableVoices, defaultVoiceSuffix, numberedTemplate) {
            formatTtsVoices(
                voices = state.availableVoices,
                defaultLabel = defaultVoiceSuffix,
                numberedLabel = { idx -> numberedTemplate.replace("1", idx.toString()) },
            )
        }
    val prioritizedLanguages =
        remember(formattedVoices, state.selectedLanguageTag) {
            buildPrioritizedLanguages(formattedVoices, state.selectedLanguageTag)
        }
    val systemDefaultLabel = stringResource(UiR.string.tts_system_default)
    val autoLabel = stringResource(UiR.string.label_auto)
    val activeVoiceSummary =
        remember(state.selectedVoiceId, state.selectedLanguageTag, state.multilingualMode, formattedVoices, systemDefaultLabel, autoLabel) {
            resolveActiveVoiceSummary(
                state = state,
                formattedVoices = formattedVoices,
                systemDefaultLabel = systemDefaultLabel,
                autoLabel = autoLabel,
            )
        }

    val sampleText = remember(state.selectedLanguageTag) { sampleSentenceForLanguage(state.selectedLanguageTag) }
    val isPlaying = state.playbackState == TtsPlaybackState.PLAYING
    val isBuffering = state.playbackState == TtsPlaybackState.BUFFERING
    var showVoicePicker by remember { mutableStateOf(false) }

    if (showVoicePicker) {
        TtsVoicePickerDialog(
            state = state,
            formattedVoices = formattedVoices,
            prioritizedLanguages = prioritizedLanguages,
            chrome = chrome,
            onSelectLanguage = onSetLanguage,
            onSelectVoice = onSetVoice,
            onPreviewVoice = onPreviewVoice,
            onStopPreview = onStopPreview,
            onDismiss = { showVoicePicker = false },
        )
    }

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
            // 1. Language, Voice & Quick Preview
            TtsSectionLabel(stringResource(UiR.string.tts_language_and_voice), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.tts_multilingual_mode),
                    subtitle = stringResource(UiR.string.tts_multilingual_mode_sub),
                    checked = state.multilingualMode,
                    onCheckedChange = onSetMultilingualMode,
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.tts_strip_quotes),
                    subtitle = stringResource(UiR.string.tts_strip_quotes_sub),
                    checked = state.stripQuotesAndSymbols,
                    onCheckedChange = onSetStripQuotesAndSymbols,
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.tts_double_tap_jump),
                    subtitle = stringResource(UiR.string.tts_double_tap_jump_sub),
                    checked = doubleTapToJumpSentence,
                    onCheckedChange = onSetDoubleTapToJumpSentence,
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)

                if (formattedVoices.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(UiR.string.tts_no_voices_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                        OutlinedButton(onClick = onRefreshVoices) {
                            Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(UiR.string.tts_refresh_voices))
                        }
                    }
                } else {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .quietPressHighlight(
                                    chrome = chrome,
                                    onClick = { showVoicePicker = true },
                                    cornerRadius = 12.dp,
                                    bleedHorizontal = 6.dp,
                                    bleedVertical = 4.dp,
                                ).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TtsQuietIconBadge(Lucide.Volume2, chrome)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(UiR.string.tts_voice_label),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = chrome.ink,
                            )
                            Text(
                                text =
                                    if (state.multilingualMode) {
                                        "$activeVoiceSummary · ${stringResource(UiR.string.tts_multilingual_voice_hint)}"
                                    } else {
                                        activeVoiceSummary
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            Lucide.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = chrome.inkMuted,
                        )
                    }
                }

                QuietHairlineDivider(chrome)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(chrome.accent)
                                .clickable { if (isPlaying || isBuffering) onStopPreview() else onPreviewVoice(sampleText) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isBuffering) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Lucide.Square else Lucide.Play,
                                contentDescription =
                                    stringResource(
                                        when {
                                            isBuffering -> UiR.string.tts_state_starting
                                            isPlaying -> UiR.string.tts_stop_preview
                                            else -> UiR.string.tts_test_voice
                                        },
                                    ),
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text =
                                stringResource(
                                    when {
                                        isBuffering -> UiR.string.tts_state_starting
                                        isPlaying -> UiR.string.tts_stop_preview
                                        else -> UiR.string.tts_test_voice
                                    },
                                ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text = sampleText,
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                state.errorMessage?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // 2. Speed & Pitch
            TtsSectionLabel(stringResource(UiR.string.tts_speed_and_pitch), chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TtsQuietIconBadge(Lucide.Gauge, chrome)
                        Text(
                            text = stringResource(UiR.string.tts_speech_rate),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                    }
                    Text(
                        text = "${"%.2f".format(state.speechRate)}×",
                        style = MaterialTheme.typography.labelLarge,
                        color = chrome.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                val speeds = listOf(0.8f, 1.0f, 1.25f, 1.5f, 2.0f)
                val speedLabels = listOf("0.8×", "1.0×", "1.25×", "1.5×", "2.0×")
                val selectedSpeedIdx = speeds.indices.minByOrNull { abs(speeds[it] - state.speechRate) } ?: 1
                QuietSegmentedControl(
                    items = speedLabels,
                    selectedIndex = selectedSpeedIdx,
                    onSelect = { idx -> onSetRate(speeds[idx]) },
                    chrome = chrome,
                )
                QuietThinSlider(
                    value = state.speechRate,
                    onValueChange = onSetRate,
                    chrome = chrome,
                    valueRange = TtsUiState.MIN_RATE..TtsUiState.MAX_RATE,
                    defaultValue = 1.0f,
                )
                QuietHairlineDivider(chrome)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(UiR.string.tts_pitch_value, "%.2f".format(state.pitch)),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = chrome.ink,
                    )
                    if (abs(state.pitch - TtsUiState.DEFAULT_PITCH) > 0.02f) {
                        TextButton(onClick = { onSetPitch(TtsUiState.DEFAULT_PITCH) }) {
                            Text(stringResource(UiR.string.action_reset), color = chrome.accent)
                        }
                    }
                }
                QuietThinSlider(
                    value = state.pitch,
                    onValueChange = onSetPitch,
                    chrome = chrome,
                    valueRange = TtsUiState.MIN_PITCH..TtsUiState.MAX_PITCH,
                    defaultValue = TtsUiState.DEFAULT_PITCH,
                )
            }

            // 3. Sleep Timer
            TtsSectionLabel(stringResource(UiR.string.tts_sleep_timer), chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TtsQuietIconBadge(Lucide.Clock, chrome)
                    Column {
                        Text(
                            text = stringResource(UiR.string.tts_auto_pause_timer),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                state.sleepTimerRemainingMinutes?.let {
                                    stringResource(UiR.string.tts_stops_in_min, it)
                                } ?: stringResource(UiR.string.tts_play_until_paused),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                }
                val timerValues = listOf(null, 15, 30, 45, 60)
                val timerLabels = listOf(stringResource(UiR.string.label_off), "15m", "30m", "45m", "60m")
                val selectedTimerIdx = timerValues.indexOf(state.sleepTimerRemainingMinutes).coerceAtLeast(0)
                QuietSegmentedControl(
                    items = timerLabels,
                    selectedIndex = selectedTimerIdx,
                    onSelect = { idx -> onSetSleepTimer(timerValues[idx]) },
                    chrome = chrome,
                )
            }

            // 4. Speech Engine
            TtsSectionLabel(stringResource(UiR.string.tts_speech_engine), chrome)
            QuietGroupCard(chrome = chrome) {
                if (state.availableAndroidEngines.isNotEmpty()) {
                    EngineOptionRow(
                        title = stringResource(UiR.string.tts_system_default),
                        subtitle = stringResource(UiR.string.tts_system_engine_sub),
                        selected = state.selectedAndroidEnginePackage == null,
                        chrome = chrome,
                        onClick = { onSetAndroidEngine(null) },
                    )
                    for (engine in state.availableAndroidEngines) {
                        EngineOptionRow(
                            title = engine.label,
                            subtitle = engine.packageName,
                            selected = state.selectedAndroidEnginePackage == engine.packageName,
                            chrome = chrome,
                            onClick = { onSetAndroidEngine(engine.packageName) },
                        )
                    }
                    QuietHairlineDivider(chrome)
                }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .quietPressHighlight(
                                chrome = chrome,
                                onClick = onOpenSystemTtsSettings,
                                cornerRadius = 12.dp,
                                bleedHorizontal = 6.dp,
                                bleedVertical = 4.dp,
                            ).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TtsQuietIconBadge(Lucide.Settings, chrome)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(UiR.string.tts_system_tts_settings),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text = stringResource(UiR.string.tts_installed_voices_sub, state.availableVoices.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                    Icon(
                        Lucide.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = chrome.inkMuted,
                    )
                }
            }
            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun EngineOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietPressHighlight(
                    chrome = chrome,
                    onClick = onClick,
                    cornerRadius = 12.dp,
                    bleedHorizontal = 6.dp,
                    bleedVertical = 4.dp,
                ).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TtsQuietIconBadge(Lucide.Volume2, chrome)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) chrome.accent else chrome.ink,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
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
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun TtsSectionLabel(
    title: String,
    chrome: QuietChromeTokens,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = chrome.inkMuted,
        modifier = Modifier.padding(start = 6.dp, top = 6.dp),
    )
}

@Composable
private fun TtsQuietIconBadge(
    icon: ImageVector,
    chrome: QuietChromeTokens,
) {
    Box(
        modifier =
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(chrome.card),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            tint = chrome.accent,
        )
    }
}
