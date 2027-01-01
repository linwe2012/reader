package com.linleon.reader.feature.tts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.LocalQuietGlassBackdrop
import com.linleon.reader.core.ui.components.LocalQuietGlassContentColor
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.QuietDownloadButton
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.captureQuietGlassBackdrop
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.components.rememberQuietGlassBackdropState
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.BookCharacterVoice
import com.linleon.reader.model.BookId
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiModelSpec
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TtsCloudConfig
import com.linleon.reader.model.TtsDialogueConfig
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsPlayerGlassStyle
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.TtsVoiceSlot
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private fun voicePackProsCons(packId: String): Pair<Int, Int>? =
    when (packId) {
        "piper-en-us-lessac-medium" -> UiR.string.tts_pack_piper_pros to UiR.string.tts_pack_piper_cons
        "kokoro-82m-v1" -> UiR.string.tts_pack_kokoro_pros to UiR.string.tts_pack_kokoro_cons
        "matcha-zh-en" -> UiR.string.tts_pack_matcha_pros to UiR.string.tts_pack_matcha_cons
        else -> null
    }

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
    ttsOverlayBlurEnabled: Boolean = true,
    onSetTtsOverlayBlurEnabled: (Boolean) -> Unit = {},
    ttsPlayerGlassStyle: TtsPlayerGlassStyle =
        if (ttsOverlayBlurEnabled) TtsPlayerGlassStyle.FROSTED else TtsPlayerGlassStyle.SOLID,
    onSetTtsPlayerGlassStyle: (TtsPlayerGlassStyle) -> Unit = { style ->
        onSetTtsOverlayBlurEnabled(style != TtsPlayerGlassStyle.SOLID)
    },
    developerOptionsEnabled: Boolean = false,
    ttsPlayerDimLevel: Float = ReaderSettings.DEFAULT_TTS_PLAYER_DIM_LEVEL,
    onSetTtsPlayerDimLevel: (Float) -> Unit = {},
    ttsLiquidGlassDimLevel: Float = ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_DIM_LEVEL,
    onSetTtsLiquidGlassDimLevel: (Float) -> Unit = {},
    ttsLiquidGlassCornerRadiusDp: Float = ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
    onSetTtsLiquidGlassCornerRadiusDp: (Float) -> Unit = {},
    ttsPlayerTransparency: Float = ReaderSettings.DEFAULT_TTS_PLAYER_TRANSPARENCY,
    onSetTtsPlayerTransparency: (Float) -> Unit = {},
    ttsPlayerBlurRadiusDp: Float = ReaderSettings.DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP,
    onSetTtsPlayerBlurRadiusDp: (Float) -> Unit = {},
    ttsPlayerDepth: Float = ReaderSettings.DEFAULT_TTS_PLAYER_DEPTH,
    onSetTtsPlayerDepth: (Float) -> Unit = {},
    ttsPlayerShadow: Float = ReaderSettings.DEFAULT_TTS_PLAYER_SHADOW,
    onSetTtsPlayerShadow: (Float) -> Unit = {},
    onSetAndroidEngine: (String?) -> Unit = {},
    onSetEngine: (TtsEngineType) -> Unit = {},
    onInstallVoicePack: (String) -> Unit = {},
    onRemoveVoicePack: (String) -> Unit = {},
    cloudConfig: TtsCloudConfig = TtsCloudConfig(),
    onSaveGeminiApiKey: (String) -> Unit = {},
    onSelectGeminiModel: (String) -> Unit = {},
    onChangeGeminiStylePrompt: (String) -> Unit = {},
    onToggleGeminiAutoFallbackModel: (Boolean) -> Unit = {},
    onToggleGeminiAutoFallbackOffline: (Boolean) -> Unit = {},
    onSaveOpenAiApiKey: (String) -> Unit = {},
    onChangeOpenAiBaseUrl: (String) -> Unit = {},
    onChangeOpenAiModel: (String) -> Unit = {},
    onChangeOpenAiCustomVoice: (String) -> Unit = {},
    onClearCloudAudioCache: () -> Unit = {},
    dialogueConfig: TtsDialogueConfig = TtsDialogueConfig(),
    installedAiModels: List<LocalAiModelSpec> = emptyList(),
    onUpdateDialogueConfig: (TtsDialogueConfig) -> Unit = {},
    onClearDialogueCache: () -> Unit = {},
    onOpenLocalAiSettings: () -> Unit = {},
    bookCasts: List<TtsBookCastSummary> = emptyList(),
    onUpdateBookCharacter: (BookId, BookCharacterVoice) -> Unit = { _, _ -> },
    onRemoveBookCharacter: (BookId, String) -> Unit = { _, _ -> },
    onClearBookCast: (BookId) -> Unit = {},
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
    var editingVoiceSlot by remember { mutableStateOf<TtsVoiceSlot?>(null) }
    var inspectingBookCastId by remember { mutableStateOf<BookId?>(null) }
    var dialogueCacheCleared by remember { mutableStateOf(false) }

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
    editingVoiceSlot?.let { slot ->
        val slotGenderFilter =
            when (slot) {
                TtsVoiceSlot.MALE_1, TtsVoiceSlot.MALE_2 -> com.linleon.reader.model.TtsVoiceGender.MALE
                TtsVoiceSlot.FEMALE_1, TtsVoiceSlot.FEMALE_2 -> com.linleon.reader.model.TtsVoiceGender.FEMALE
                TtsVoiceSlot.NARRATOR -> null
            }
        TtsVoicePickerDialog(
            state = state.copy(selectedVoiceId = dialogueConfig.voiceIdFor(slot)),
            formattedVoices = formattedVoices,
            prioritizedLanguages = prioritizedLanguages,
            chrome = chrome,
            initialGenderFilter = slotGenderFilter,
            onSelectLanguage = {},
            onSelectVoice = { id ->
                val voiceId = id.ifBlank { null }
                val updated =
                    when (slot) {
                        TtsVoiceSlot.MALE_1 -> dialogueConfig.copy(male1VoiceId = voiceId)
                        TtsVoiceSlot.MALE_2 -> dialogueConfig.copy(male2VoiceId = voiceId)
                        TtsVoiceSlot.FEMALE_1 -> dialogueConfig.copy(female1VoiceId = voiceId)
                        TtsVoiceSlot.FEMALE_2 -> dialogueConfig.copy(female2VoiceId = voiceId)
                        TtsVoiceSlot.NARRATOR -> dialogueConfig
                    }
                onUpdateDialogueConfig(updated)
            },
            onPreviewVoice = null,
            onStopPreview = null,
            onDismiss = { editingVoiceSlot = null },
        )
    }
    inspectingBookCastId?.let { targetBookId ->
        val targetSummary = bookCasts.firstOrNull { it.bookId == targetBookId }
        if (targetSummary != null) {
            TtsBookCastDialog(
                title = targetSummary.bookTitle,
                cast = targetSummary.cast,
                availableVoices = state.availableVoices,
                selectedLanguageTag = state.selectedLanguageTag,
                chrome = chrome,
                dialogueConfig = dialogueConfig,
                onUpdateCharacter = { updated -> onUpdateBookCharacter(targetBookId, updated) },
                onRemoveCharacter = { name -> onRemoveBookCharacter(targetBookId, name) },
                onClearCast = {
                    onClearBookCast(targetBookId)
                    inspectingBookCastId = null
                },
                onPreviewVoice = onPreviewVoice,
                onStopPreview = onStopPreview,
                onDismiss = { inspectingBookCastId = null },
            )
        } else {
            inspectingBookCastId = null
        }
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
                state.statusNotice?.let { notice ->
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.accent,
                    )
                }
            }

            // 2. Reading & Text
            TtsSectionLabel(stringResource(UiR.string.tts_reading_and_text), chrome)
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
            }

            // 2. AI Multi-Voice Dialogue
            TtsSectionLabel(stringResource(UiR.string.tts_ai_dialogue_section), chrome)
            TtsAiDialogueCard(
                config = dialogueConfig,
                installedAiModels = installedAiModels,
                formattedVoices = formattedVoices,
                bookCasts = bookCasts,
                cacheCleared = dialogueCacheCleared,
                chrome = chrome,
                onUpdateConfig = onUpdateDialogueConfig,
                onPickVoiceSlot = { slot -> editingVoiceSlot = slot },
                onOpenBookCast = { bookId -> inspectingBookCastId = bookId },
                onClearCache = {
                    onClearDialogueCache()
                    dialogueCacheCleared = true
                },
                onOpenLocalAiSettings = onOpenLocalAiSettings,
            )

            // 3. Player Style
            TtsSectionLabel(stringResource(UiR.string.tts_player_style), chrome)
            TtsPlayerStyleCard(
                glassStyle = ttsPlayerGlassStyle,
                onSetGlassStyle = onSetTtsPlayerGlassStyle,
                developerOptionsEnabled = developerOptionsEnabled,
                dimLevel = ttsPlayerDimLevel,
                onSetDimLevel = onSetTtsPlayerDimLevel,
                liquidGlassDimLevel = ttsLiquidGlassDimLevel,
                onSetLiquidGlassDimLevel = onSetTtsLiquidGlassDimLevel,
                liquidGlassCornerRadiusDp = ttsLiquidGlassCornerRadiusDp,
                onSetLiquidGlassCornerRadiusDp = onSetTtsLiquidGlassCornerRadiusDp,
                transparency = ttsPlayerTransparency,
                onSetTransparency = onSetTtsPlayerTransparency,
                blurRadiusDp = ttsPlayerBlurRadiusDp,
                onSetBlurRadiusDp = onSetTtsPlayerBlurRadiusDp,
                depth = ttsPlayerDepth,
                onSetDepth = onSetTtsPlayerDepth,
                shadow = ttsPlayerShadow,
                onSetShadow = onSetTtsPlayerShadow,
                chrome = chrome,
            )

            // 3. Speed & Pitch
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
                val engineTypes =
                    listOf(
                        TtsEngineType.ANDROID_TTS,
                        TtsEngineType.SHERPA_ONNX,
                        TtsEngineType.GEMINI_TTS,
                        TtsEngineType.OPENAI_COMPATIBLE,
                    )
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.tts_engine_system),
                            stringResource(UiR.string.tts_engine_offline_neural),
                            stringResource(UiR.string.tts_engine_gemini),
                            stringResource(UiR.string.tts_engine_openai),
                        ),
                    selectedIndex = engineTypes.indexOf(state.engineType).coerceAtLeast(0),
                    onSelect = { idx -> onSetEngine(engineTypes[idx]) },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                when (state.engineType) {
                    TtsEngineType.SHERPA_ONNX -> {
                        Text(
                            text = stringResource(UiR.string.tts_offline_packs_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                        for (pack in state.voicePacks) {
                            val isDownloading = state.downloadingPackId == pack.id
                            val isSelected =
                                pack.isInstalled &&
                                    (state.selectedVoiceId == pack.id || state.selectedVoiceId?.startsWith("${pack.id}#") == true)
                            val hasMultiSpeakers =
                                com.linleon.reader.feature.tts.engine.OfflineVoicePackManager
                                    .speakersForPack(pack.id)
                                    .size > 1
                            val sizeMb = pack.sizeBytes / (1024L * 1024L)
                            QuietHairlineDivider(chrome)
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = pack.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = chrome.ink,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${pack.locale} · $sizeMb MB", // i18n-ignore
                                            style = MaterialTheme.typography.bodySmall,
                                            color = chrome.inkMuted,
                                        )
                                    }
                                    if (pack.isInstalled) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            if (hasMultiSpeakers) {
                                                OutlinedButton(
                                                    onClick = {
                                                        onSetEngine(com.linleon.reader.model.TtsEngineType.SHERPA_ONNX)
                                                        if (!isSelected) {
                                                            onSetVoice("${pack.id}#0")
                                                        }
                                                        showVoicePicker = true
                                                    },
                                                ) {
                                                    Text(stringResource(UiR.string.tts_voice_label))
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    onSetEngine(com.linleon.reader.model.TtsEngineType.SHERPA_ONNX)
                                                    if (!isSelected) {
                                                        onSetVoice(if (hasMultiSpeakers) "${pack.id}#0" else pack.id)
                                                    }
                                                },
                                            ) {
                                                Text(
                                                    text =
                                                        stringResource(
                                                            if (isSelected) UiR.string.tts_pack_active else UiR.string.tts_pack_use,
                                                        ),
                                                )
                                            }
                                            IconButton(onClick = { onRemoveVoicePack(pack.id) }) {
                                                Icon(
                                                    Lucide.Trash2,
                                                    contentDescription = stringResource(UiR.string.ai_delete_model),
                                                    tint = chrome.inkMuted,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    } else {
                                        val prog = state.downloadingPackProgress ?: 0f
                                        val isExtracting = isDownloading && prog >= 0.99f
                                        QuietDownloadButton(
                                            isDownloading = isDownloading,
                                            progress = if (isExtracting) null else prog.coerceIn(0f, 1f),
                                            indeterminate = isExtracting || prog <= 0f,
                                            statusLabel =
                                                if (isExtracting) {
                                                    stringResource(UiR.string.tts_pack_extracting)
                                                } else {
                                                    null
                                                },
                                            enabled = state.downloadingPackId == null,
                                            chrome = chrome,
                                            onClick = { onInstallVoicePack(pack.id) },
                                        )
                                    }
                                }
                                val prosCons = voicePackProsCons(pack.id)
                                if (prosCons != null) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = stringResource(prosCons.first),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = chrome.accent,
                                        )
                                        Text(
                                            text = stringResource(prosCons.second),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = chrome.inkMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    TtsEngineType.GEMINI_TTS -> {
                        GeminiTtsConfigPanel(
                            cloudConfig = cloudConfig,
                            cacheBytes = state.cloudAudioCacheBytes,
                            chrome = chrome,
                            onSaveApiKey = onSaveGeminiApiKey,
                            onSelectModel = onSelectGeminiModel,
                            onChangeStylePrompt = onChangeGeminiStylePrompt,
                            onToggleAutoFallbackModel = onToggleGeminiAutoFallbackModel,
                            onToggleAutoFallbackOffline = onToggleGeminiAutoFallbackOffline,
                            onClearCache = onClearCloudAudioCache,
                        )
                    }

                    TtsEngineType.OPENAI_COMPATIBLE -> {
                        OpenAiTtsConfigPanel(
                            cloudConfig = cloudConfig,
                            cacheBytes = state.cloudAudioCacheBytes,
                            chrome = chrome,
                            onSaveApiKey = onSaveOpenAiApiKey,
                            onChangeBaseUrl = onChangeOpenAiBaseUrl,
                            onChangeModel = onChangeOpenAiModel,
                            onChangeCustomVoice = onChangeOpenAiCustomVoice,
                            onClearCache = onClearCloudAudioCache,
                        )
                    }

                    TtsEngineType.ANDROID_TTS -> {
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
                }
            }
            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun TtsAiDialogueCard(
    config: TtsDialogueConfig,
    installedAiModels: List<LocalAiModelSpec>,
    formattedVoices: List<FormattedTtsVoice>,
    bookCasts: List<TtsBookCastSummary>,
    cacheCleared: Boolean,
    chrome: QuietChromeTokens,
    onUpdateConfig: (TtsDialogueConfig) -> Unit,
    onPickVoiceSlot: (TtsVoiceSlot) -> Unit,
    onOpenBookCast: (BookId) -> Unit,
    onClearCache: () -> Unit,
    onOpenLocalAiSettings: () -> Unit,
) {
    val narratorFallback = stringResource(UiR.string.tts_ai_slot_use_narrator)
    QuietGroupCard(chrome = chrome) {
        QuietSwitchRow(
            title = stringResource(UiR.string.tts_ai_dialogue_enable),
            subtitle = stringResource(UiR.string.tts_ai_dialogue_enable_sub),
            checked = config.enabled,
            onCheckedChange = { onUpdateConfig(config.copy(enabled = it)) },
            chrome = chrome,
        )
        AnimatedVisibility(visible = config.enabled) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.tts_ai_tone_modulation),
                    subtitle = stringResource(UiR.string.tts_ai_tone_modulation_sub),
                    checked = config.toneModulationEnabled,
                    onCheckedChange = { onUpdateConfig(config.copy(toneModulationEnabled = it)) },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                Text(
                    text = stringResource(UiR.string.tts_ai_backend_label),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                )
                val backends =
                    listOf(
                        LocalAiBackend.AUTO,
                        LocalAiBackend.AICORE,
                        LocalAiBackend.LITERT_LM,
                        LocalAiBackend.OFF,
                    )
                val backendLabels =
                    listOf(
                        stringResource(UiR.string.ai_backend_auto),
                        stringResource(UiR.string.ai_backend_aicore),
                        stringResource(UiR.string.ai_backend_litert),
                        stringResource(UiR.string.ai_backend_off),
                    )
                val selectedBackendIdx = backends.indexOf(config.backend).coerceAtLeast(0)
                QuietSegmentedControl(
                    items = backendLabels,
                    selectedIndex = selectedBackendIdx,
                    onSelect = { idx -> onUpdateConfig(config.copy(backend = backends[idx])) },
                    chrome = chrome,
                )

                if (config.backend == LocalAiBackend.AUTO || config.backend == LocalAiBackend.LITERT_LM) {
                    QuietHairlineDivider(chrome)
                    Text(
                        text = stringResource(UiR.string.tts_ai_model_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = chrome.ink,
                    )
                    EngineOptionRow(
                        title = stringResource(UiR.string.label_auto),
                        subtitle = stringResource(UiR.string.tts_ai_model_default),
                        selected = config.modelId == null,
                        chrome = chrome,
                        onClick = { onUpdateConfig(config.copy(modelId = null)) },
                    )
                    for (model in installedAiModels) {
                        EngineOptionRow(
                            title = model.displayName,
                            subtitle = model.recommendedFor,
                            selected = config.modelId == model.id,
                            chrome = chrome,
                            onClick = { onUpdateConfig(config.copy(modelId = model.id)) },
                        )
                    }
                    if (installedAiModels.isEmpty()) {
                        Text(
                            text = stringResource(UiR.string.tts_ai_no_models_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .quietPressHighlight(
                                    chrome = chrome,
                                    onClick = onOpenLocalAiSettings,
                                    cornerRadius = 12.dp,
                                    bleedHorizontal = 6.dp,
                                    bleedVertical = 4.dp,
                                ).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TtsQuietIconBadge(Lucide.Settings, chrome)
                        Text(
                            text = stringResource(UiR.string.tts_ai_open_local_ai),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            Lucide.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = chrome.inkMuted,
                        )
                    }
                }

                QuietHairlineDivider(chrome)
                Text(
                    text = stringResource(UiR.string.tts_ai_voice_slots_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                )
                val slotRows =
                    listOf(
                        TtsVoiceSlot.MALE_1 to stringResource(UiR.string.tts_ai_voice_slot_male_1),
                        TtsVoiceSlot.MALE_2 to stringResource(UiR.string.tts_ai_voice_slot_male_2),
                        TtsVoiceSlot.FEMALE_1 to stringResource(UiR.string.tts_ai_voice_slot_female_1),
                        TtsVoiceSlot.FEMALE_2 to stringResource(UiR.string.tts_ai_voice_slot_female_2),
                    )
                for ((slot, label) in slotRows) {
                    val assignedId = config.voiceIdFor(slot)
                    val assignedTitle =
                        assignedId?.let { id ->
                            formattedVoices.firstOrNull { it.voice.id == id }?.displayTitle ?: id
                        } ?: narratorFallback
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .quietPressHighlight(
                                    chrome = chrome,
                                    onClick = { onPickVoiceSlot(slot) },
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
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = chrome.ink,
                            )
                            Text(
                                text = assignedTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (assignedId != null) chrome.accent else chrome.inkMuted,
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
                Text(
                    text = stringResource(UiR.string.tts_ai_cast_saved_books_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                )
                if (bookCasts.isEmpty()) {
                    Text(
                        text = stringResource(UiR.string.tts_ai_cast_saved_books_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                } else {
                    for (summary in bookCasts) {
                        val namesPreview = summary.cast.take(3).joinToString(", ") { it.canonicalName }
                        val countLabel = stringResource(UiR.string.tts_ai_cast_count, summary.cast.size)
                        val subtitleText =
                            if (namesPreview.isNotBlank()) {
                                "$countLabel · $namesPreview"
                            } else {
                                countLabel
                            }
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .quietPressHighlight(
                                        chrome = chrome,
                                        onClick = { onOpenBookCast(summary.bookId) },
                                        cornerRadius = 12.dp,
                                        bleedHorizontal = 6.dp,
                                        bleedVertical = 4.dp,
                                    ).padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            TtsQuietIconBadge(Lucide.Users, chrome)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = summary.bookTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = chrome.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = subtitleText,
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
                }

                QuietHairlineDivider(chrome)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .quietPressHighlight(
                                chrome = chrome,
                                onClick = onClearCache,
                                cornerRadius = 12.dp,
                                bleedHorizontal = 6.dp,
                                bleedVertical = 4.dp,
                            ).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TtsQuietIconBadge(Lucide.RefreshCw, chrome)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(UiR.string.tts_ai_clear_cache),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                if (cacheCleared) {
                                    stringResource(UiR.string.tts_ai_cache_cleared)
                                } else {
                                    stringResource(UiR.string.tts_ai_clear_cache_sub)
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (cacheCleared) chrome.accent else chrome.inkMuted,
                        )
                    }
                }
            }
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
private fun TtsPlayerStyleCard(
    glassStyle: TtsPlayerGlassStyle,
    onSetGlassStyle: (TtsPlayerGlassStyle) -> Unit,
    developerOptionsEnabled: Boolean = false,
    dimLevel: Float,
    onSetDimLevel: (Float) -> Unit,
    liquidGlassDimLevel: Float,
    onSetLiquidGlassDimLevel: (Float) -> Unit,
    liquidGlassCornerRadiusDp: Float,
    onSetLiquidGlassCornerRadiusDp: (Float) -> Unit,
    transparency: Float,
    onSetTransparency: (Float) -> Unit,
    blurRadiusDp: Float,
    onSetBlurRadiusDp: (Float) -> Unit,
    depth: Float,
    onSetDepth: (Float) -> Unit,
    shadow: Float,
    onSetShadow: (Float) -> Unit,
    chrome: QuietChromeTokens,
) {
    val effectiveGlassStyle = glassStyle
    val isGlass = effectiveGlassStyle != TtsPlayerGlassStyle.SOLID
    val isLiquid = effectiveGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS
    val activeDim =
        if (isLiquid) {
            liquidGlassDimLevel.coerceIn(
                ReaderSettings.MIN_TTS_LIQUID_GLASS_DIM_LEVEL,
                ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL,
            )
        } else {
            dimLevel.coerceIn(ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL, ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL)
        }
    val clampedCornerRadius =
        liquidGlassCornerRadiusDp.coerceIn(
            ReaderSettings.MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
            ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
        )
    val clampedTransparency =
        transparency.coerceIn(ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY, ReaderSettings.MAX_TTS_PLAYER_TRANSPARENCY)
    val clampedBlur =
        blurRadiusDp.coerceIn(ReaderSettings.MIN_TTS_PLAYER_BLUR_RADIUS_DP, ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP)
    val clampedDepth =
        depth.coerceIn(ReaderSettings.MIN_TTS_PLAYER_DEPTH, ReaderSettings.MAX_TTS_PLAYER_DEPTH)
    val clampedShadow =
        shadow.coerceIn(ReaderSettings.MIN_TTS_PLAYER_SHADOW, ReaderSettings.MAX_TTS_PLAYER_SHADOW)
    val dimPercent = (activeDim * PERCENT_SCALE).roundToInt()
    val transparencyPercent = (clampedTransparency * PERCENT_SCALE).roundToInt()
    val depthPercent = (clampedDepth * PERCENT_SCALE).roundToInt()
    val shadowPercent = (clampedShadow * PERCENT_SCALE).roundToInt()
    val blurLabel = stringResource(UiR.string.tts_player_blur_radius)
    val cornerRadiusLabel = stringResource(UiR.string.tts_player_corner_radius)
    val dimLabel = stringResource(UiR.string.tts_player_dimness)
    val transparencyLabel = stringResource(UiR.string.tts_player_transparency)
    val depthLabel = stringResource(UiR.string.tts_player_depth)
    val shadowLabel = stringResource(UiR.string.tts_player_shadow)
    val compactLabelStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
    val compactValueStyle = MaterialTheme.typography.labelMedium
    val labelWidth =
        rememberTtsMaxTextWidthDp(
            listOf(blurLabel, cornerRadiusLabel, dimLabel, transparencyLabel, depthLabel, shadowLabel),
            compactLabelStyle,
        )
    val valueWidth =
        rememberTtsMaxTextWidthDp(
            listOf(
                "100%",
                "${ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP.roundToInt()}dp",
                "${ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP.roundToInt()}dp",
            ),
            compactValueStyle,
        )
    val glassStyles =
        listOf(
            TtsPlayerGlassStyle.SOLID,
            TtsPlayerGlassStyle.FROSTED,
            TtsPlayerGlassStyle.LIQUID_GLASS,
        )
    val glassStyleLabels =
        listOf(
            stringResource(UiR.string.tts_player_style_solid_short),
            stringResource(UiR.string.tts_player_style_frosted_short),
            stringResource(UiR.string.tts_player_style_liquid_short),
        )
    QuietGroupCard(chrome = chrome) {
        TtsPlayerStylePreview(
            glassStyle = effectiveGlassStyle,
            dimLevel = activeDim,
            cornerRadiusDp = if (isLiquid) clampedCornerRadius else 18f,
            transparency = clampedTransparency,
            blurRadiusDp = clampedBlur,
            depth = clampedDepth,
            shadow = clampedShadow,
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(UiR.string.tts_player_glass_style),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
            )
            QuietSegmentedControl(
                items = glassStyleLabels,
                selectedIndex = glassStyles.indexOf(effectiveGlassStyle).coerceAtLeast(0),
                onSelect = { idx -> onSetGlassStyle(glassStyles[idx]) },
                chrome = chrome,
            )
        }
        AnimatedVisibility(visible = isGlass) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuietHairlineDivider(chrome)
                TtsCompactStepperSliderRow(
                    label = blurLabel,
                    valueText = "${clampedBlur.roundToInt()}dp",
                    value = clampedBlur,
                    valueRange =
                        ReaderSettings.MIN_TTS_PLAYER_BLUR_RADIUS_DP..ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP,
                    defaultValue = ReaderSettings.DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP,
                    step = STYLE_BLUR_STEP_DP,
                    onValueChange = onSetBlurRadiusDp,
                    chrome = chrome,
                    labelWidth = labelWidth,
                    valueWidth = valueWidth,
                )
            }
        }
        AnimatedVisibility(visible = isLiquid) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuietHairlineDivider(chrome)
                TtsCompactStepperSliderRow(
                    label = cornerRadiusLabel,
                    valueText = "${clampedCornerRadius.roundToInt()}dp",
                    value = clampedCornerRadius,
                    valueRange =
                        ReaderSettings.MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP..ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
                    defaultValue = ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
                    step = STYLE_CORNER_RADIUS_STEP_DP,
                    onValueChange = onSetLiquidGlassCornerRadiusDp,
                    chrome = chrome,
                    labelWidth = labelWidth,
                    valueWidth = valueWidth,
                )
            }
        }
        QuietHairlineDivider(chrome)
        TtsCompactStepperSliderRow(
            label = dimLabel,
            valueText = "$dimPercent%",
            value = activeDim,
            valueRange =
                if (isLiquid) {
                    ReaderSettings.MIN_TTS_LIQUID_GLASS_DIM_LEVEL..ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL
                } else {
                    ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL..ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL
                },
            defaultValue =
                if (isLiquid) {
                    ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_DIM_LEVEL
                } else {
                    ReaderSettings.DEFAULT_TTS_PLAYER_DIM_LEVEL
                },
            step = STYLE_PERCENT_STEP,
            onValueChange = if (isLiquid) onSetLiquidGlassDimLevel else onSetDimLevel,
            chrome = chrome,
            labelWidth = labelWidth,
            valueWidth = valueWidth,
        )
        QuietHairlineDivider(chrome)
        TtsCompactStepperSliderRow(
            label = transparencyLabel,
            valueText = "$transparencyPercent%",
            value = clampedTransparency,
            valueRange = ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY..ReaderSettings.MAX_TTS_PLAYER_TRANSPARENCY,
            defaultValue = ReaderSettings.DEFAULT_TTS_PLAYER_TRANSPARENCY,
            step = STYLE_PERCENT_STEP,
            onValueChange = onSetTransparency,
            chrome = chrome,
            labelWidth = labelWidth,
            valueWidth = valueWidth,
        )
        QuietHairlineDivider(chrome)
        TtsCompactStepperSliderRow(
            label = depthLabel,
            valueText = "$depthPercent%",
            value = clampedDepth,
            valueRange = ReaderSettings.MIN_TTS_PLAYER_DEPTH..ReaderSettings.MAX_TTS_PLAYER_DEPTH,
            defaultValue = ReaderSettings.DEFAULT_TTS_PLAYER_DEPTH,
            step = STYLE_PERCENT_STEP,
            onValueChange = onSetDepth,
            chrome = chrome,
            labelWidth = labelWidth,
            valueWidth = valueWidth,
        )
        QuietHairlineDivider(chrome)
        TtsCompactStepperSliderRow(
            label = shadowLabel,
            valueText = "$shadowPercent%",
            value = clampedShadow,
            valueRange = ReaderSettings.MIN_TTS_PLAYER_SHADOW..ReaderSettings.MAX_TTS_PLAYER_SHADOW,
            defaultValue = ReaderSettings.DEFAULT_TTS_PLAYER_SHADOW,
            step = STYLE_PERCENT_STEP,
            onValueChange = onSetShadow,
            chrome = chrome,
            labelWidth = labelWidth,
            valueWidth = valueWidth,
        )
    }
}

@Composable
private fun rememberTtsMaxTextWidthDp(
    texts: List<String>,
    style: TextStyle,
): Dp {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(texts, style, density) {
        val maxPx = texts.maxOfOrNull { textMeasurer.measure(text = it, style = style, maxLines = 1).size.width } ?: 0
        with(density) { maxPx.toDp() + 2.dp }
    }
}

@Composable
private fun TtsCompactStepperSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    step: Float,
    onValueChange: (Float) -> Unit,
    chrome: QuietChromeTokens,
    labelWidth: Dp,
    valueWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val canDecrease = value > valueRange.start + STYLE_STEP_EPSILON
    val canIncrease = value < valueRange.endInclusive - STYLE_STEP_EPSILON
    val buttonBg = chrome.ink.copy(alpha = if (chrome.isDark) 0.10f else 0.06f)
    val buttonSize = STYLE_STEPPER_BUTTON_SIZE_DP.dp
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val singleLineOverhead = labelWidth + valueWidth + (buttonSize * 2) + (STYLE_ROW_GAP_DP.dp * 4)
        val fitsSingleLine = maxWidth - singleLineOverhead >= STYLE_MIN_SLIDER_WIDTH_DP.dp
        if (fitsSingleLine) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(STYLE_ROW_GAP_DP.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(labelWidth),
                )
                TtsCompactStepperButton(
                    icon = Lucide.Minus,
                    contentDescription = stringResource(UiR.string.tts_decrease_cd, label),
                    enabled = canDecrease,
                    buttonBg = buttonBg,
                    chrome = chrome,
                    buttonSize = buttonSize,
                    onClick = { onValueChange((value - step).coerceIn(valueRange.start, valueRange.endInclusive)) },
                )
                QuietThinSlider(
                    value = value,
                    onValueChange = onValueChange,
                    chrome = chrome,
                    valueRange = valueRange,
                    defaultValue = defaultValue,
                    height = STYLE_SLIDER_HEIGHT_DP.dp,
                    modifier = Modifier.weight(1f),
                )
                TtsCompactStepperButton(
                    icon = Lucide.Plus,
                    contentDescription = stringResource(UiR.string.tts_increase_cd, label),
                    enabled = canIncrease,
                    buttonBg = buttonBg,
                    chrome = chrome,
                    buttonSize = buttonSize,
                    onClick = { onValueChange((value + step).coerceIn(valueRange.start, valueRange.endInclusive)) },
                )
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(valueWidth),
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = chrome.ink,
                    )
                    Text(
                        text = valueText,
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.inkMuted,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(STYLE_ROW_GAP_DP.dp),
                ) {
                    TtsCompactStepperButton(
                        icon = Lucide.Minus,
                        contentDescription = stringResource(UiR.string.tts_decrease_cd, label),
                        enabled = canDecrease,
                        buttonBg = buttonBg,
                        chrome = chrome,
                        buttonSize = buttonSize,
                        onClick = { onValueChange((value - step).coerceIn(valueRange.start, valueRange.endInclusive)) },
                    )
                    QuietThinSlider(
                        value = value,
                        onValueChange = onValueChange,
                        chrome = chrome,
                        valueRange = valueRange,
                        defaultValue = defaultValue,
                        height = STYLE_SLIDER_HEIGHT_DP.dp,
                        modifier = Modifier.weight(1f),
                    )
                    TtsCompactStepperButton(
                        icon = Lucide.Plus,
                        contentDescription = stringResource(UiR.string.tts_increase_cd, label),
                        enabled = canIncrease,
                        buttonBg = buttonBg,
                        chrome = chrome,
                        buttonSize = buttonSize,
                        onClick = { onValueChange((value + step).coerceIn(valueRange.start, valueRange.endInclusive)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TtsCompactStepperButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    buttonBg: Color,
    chrome: QuietChromeTokens,
    buttonSize: Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(buttonSize)
                .clip(RoundedCornerShape(10.dp))
                .background(buttonBg)
                .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = chrome.ink.copy(alpha = if (enabled) 1f else STYLE_DISABLED_ICON_ALPHA),
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun TtsPlayerStylePreview(
    glassStyle: TtsPlayerGlassStyle,
    dimLevel: Float,
    cornerRadiusDp: Float = 18f,
    transparency: Float,
    blurRadiusDp: Float,
    depth: Float,
    shadow: Float,
    chrome: QuietChromeTokens,
) {
    val backdropState = rememberQuietGlassBackdropState()
    val isGlass = glassStyle != TtsPlayerGlassStyle.SOLID
    val isLiquid = glassStyle == TtsPlayerGlassStyle.LIQUID_GLASS
    val dimmedSurface = lerp(chrome.surface, Color.Black, dimLevel * 0.65f)
    val backdropDimAlpha = if (isGlass) dimLevel * 0.78f else 0f
    val useLightInk = !chrome.isDark && dimmedSurface.luminance() < 0.30f
    val playerChrome =
        chrome.copy(
            surface = dimmedSurface,
            ink = if (useLightInk) Color(0xFFF3EFE9) else chrome.ink,
            inkMuted = if (useLightInk) Color(0xFFC8C0B4) else chrome.inkMuted,
            border = lerp(chrome.border, dimmedSurface, dimLevel * 0.40f),
        )
    val surfaceAlpha = (1f - transparency).coerceIn(0.18f, 1f)
    val accentIconTint = if (playerChrome.accent.luminance() > 0.45f) Color(0xFF1F1C18) else Color.White
    val previewShape = RoundedCornerShape(14.dp)

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(136.dp)
                .clip(previewShape)
                .border(1.dp, chrome.border, previewShape),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .captureQuietGlassBackdrop(
                        state = backdropState,
                        enabled = isGlass,
                        captureVitro = isLiquid,
                        captureFrosted = isGlass && !isLiquid,
                    ).background(chrome.bg)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(3.dp)
                                .height(14.dp)
                                .clip(CircleShape)
                                .background(chrome.accent),
                    )
                    Text(
                        text = "Chapter IV · The Quiet Lantern", // i18n-ignore
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text =
                        "Light filtered through the frosted glass pane, softening the ink along the margin " +
                            "as the page turned slowly in the stillness. Outside the harbor bells chimed " +
                            "across the dark water while the lantern cast a warm amber glow over every " +
                            "line of the open chapter beneath the reader's hand.", // i18n-ignore
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.ink.copy(alpha = 0.88f),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        CompositionLocalProvider(
            LocalQuietGlassBackdrop provides backdropState,
            LocalQuietGlassEnabled provides isGlass,
            LocalQuietGlassLiquid provides isLiquid,
        ) {
            QuietGlassSurface(
                chrome = playerChrome,
                isTextOverlay = true,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                shape = RoundedCornerShape(cornerRadiusDp.dp),
                color = playerChrome.surface.copy(alpha = surfaceAlpha),
                contentColor = playerChrome.ink,
                border =
                    if (depth > 0.01f) {
                        BorderStroke((0.5f + depth * 0.7f).dp, playerChrome.border.copy(alpha = (0.25f + depth * 0.75f).coerceIn(0f, 1f)))
                    } else {
                        null
                    },
                tonalElevation = 0.dp,
                shadowElevation = (shadow * 22f).dp,
                lightAlpha = surfaceAlpha,
                darkAlpha = surfaceAlpha,
                blurRadius = blurRadiusDp.dp,
                sheenStrength = depth * 1.4f,
                liquidGlass = isLiquid,
                backdropDimAlpha = backdropDimAlpha,
            ) {
                val adaptiveInk = LocalQuietGlassContentColor.current
                val contentInk = adaptiveInk ?: playerChrome.ink
                val contentInkMuted = adaptiveInk?.copy(alpha = 0.72f) ?: playerChrome.inkMuted
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.X,
                            contentDescription = null,
                            tint = contentInkMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(UiR.string.tts_voice_read_aloud),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = contentInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "1.00× · 42%",
                                style = MaterialTheme.typography.labelSmall,
                                color = contentInkMuted,
                                maxLines = 1,
                            )
                        }
                        Icon(
                            imageVector = Lucide.SkipBack,
                            contentDescription = null,
                            tint = contentInk.copy(alpha = 0.85f),
                            modifier = Modifier.size(15.dp),
                        )
                        Surface(
                            shape = CircleShape,
                            color = playerChrome.accent,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Lucide.Play,
                                    contentDescription = null,
                                    tint = accentIconTint,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                        Icon(
                            imageVector = Lucide.SkipForward,
                            contentDescription = null,
                            tint = contentInk.copy(alpha = 0.85f),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(contentInkMuted.copy(alpha = 0.22f)),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth(0.42f)
                                    .height(3.dp)
                                    .clip(CircleShape)
                                    .background(playerChrome.accent),
                        )
                    }
                }
            }
        }
    }
}

private const val PERCENT_SCALE = 100f
private const val STYLE_BLUR_STEP_DP = 2f
private const val STYLE_CORNER_RADIUS_STEP_DP = 2f
private const val STYLE_PERCENT_STEP = 0.05f
private const val STYLE_STEP_EPSILON = 0.0001f
private const val STYLE_DISABLED_ICON_ALPHA = 0.35f
private const val STYLE_STEPPER_BUTTON_SIZE_DP = 28
private const val STYLE_SLIDER_HEIGHT_DP = 30
private const val STYLE_ROW_GAP_DP = 8
private const val STYLE_MIN_SLIDER_WIDTH_DP = 96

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeminiTtsConfigPanel(
    cloudConfig: TtsCloudConfig,
    cacheBytes: Long,
    chrome: QuietChromeTokens,
    onSaveApiKey: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onChangeStylePrompt: (String) -> Unit,
    onToggleAutoFallbackModel: (Boolean) -> Unit,
    onToggleAutoFallbackOffline: (Boolean) -> Unit,
    onClearCache: () -> Unit,
) {
    var modelDraft by remember(cloudConfig.geminiModel) { mutableStateOf(cloudConfig.geminiModel) }
    var styleDraft by remember(cloudConfig.geminiStylePrompt) { mutableStateOf(cloudConfig.geminiStylePrompt) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(UiR.string.tts_gemini_hint),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        CloudApiKeyEditor(
            label = stringResource(UiR.string.tts_gemini_api_key_label),
            placeholder = stringResource(UiR.string.tts_gemini_api_key_placeholder),
            savedKey = cloudConfig.geminiApiKey,
            chrome = chrome,
            onSave = onSaveApiKey,
        )
        QuietHairlineDivider(chrome)
        Text(
            text = stringResource(UiR.string.tts_gemini_model_label),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = chrome.ink,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (preset in TtsCloudConfig.GEMINI_MODEL_PRESETS) {
                FilterChip(
                    selected = cloudConfig.geminiModel == preset,
                    onClick = {
                        modelDraft = preset
                        onSelectModel(preset)
                    },
                    label = { Text(preset, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
        OutlinedTextField(
            value = modelDraft,
            onValueChange = {
                modelDraft = it
                onSelectModel(it)
            },
            label = { Text(stringResource(UiR.string.tts_gemini_custom_model_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = styleDraft,
            onValueChange = {
                styleDraft = it
                onChangeStylePrompt(it)
            },
            label = { Text(stringResource(UiR.string.tts_gemini_style_prompt_label)) },
            placeholder = { Text(stringResource(UiR.string.tts_gemini_style_prompt_placeholder)) },
            maxLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.tts_gemini_fallback_model_title),
            subtitle = stringResource(UiR.string.tts_gemini_fallback_model_sub),
            checked = cloudConfig.geminiAutoFallbackModel,
            onCheckedChange = onToggleAutoFallbackModel,
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.tts_gemini_fallback_offline_title),
            subtitle = stringResource(UiR.string.tts_gemini_fallback_offline_sub),
            checked = cloudConfig.geminiAutoFallbackOffline,
            onCheckedChange = onToggleAutoFallbackOffline,
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        CloudCacheRow(
            cacheBytes = cacheBytes,
            chrome = chrome,
            onClearCache = onClearCache,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenAiTtsConfigPanel(
    cloudConfig: TtsCloudConfig,
    cacheBytes: Long,
    chrome: QuietChromeTokens,
    onSaveApiKey: (String) -> Unit,
    onChangeBaseUrl: (String) -> Unit,
    onChangeModel: (String) -> Unit,
    onChangeCustomVoice: (String) -> Unit,
    onClearCache: () -> Unit,
) {
    var baseUrlDraft by remember(cloudConfig.openAiBaseUrl) { mutableStateOf(cloudConfig.openAiBaseUrl) }
    var modelDraft by remember(cloudConfig.openAiModel) { mutableStateOf(cloudConfig.openAiModel) }
    var voiceDraft by remember(cloudConfig.openAiCustomVoice) { mutableStateOf(cloudConfig.openAiCustomVoice) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(UiR.string.tts_openai_hint),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = cloudConfig.openAiBaseUrl == TtsCloudConfig.DEFAULT_OPENAI_BASE_URL,
                onClick = {
                    baseUrlDraft = TtsCloudConfig.DEFAULT_OPENAI_BASE_URL
                    onChangeBaseUrl(TtsCloudConfig.DEFAULT_OPENAI_BASE_URL)
                },
                label = { Text(stringResource(UiR.string.tts_openai_preset_openai)) },
            )
        }
        OutlinedTextField(
            value = baseUrlDraft,
            onValueChange = {
                baseUrlDraft = it
                onChangeBaseUrl(it)
            },
            label = { Text(stringResource(UiR.string.tts_openai_base_url_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        CloudApiKeyEditor(
            label = stringResource(UiR.string.tts_openai_api_key_label),
            placeholder = stringResource(UiR.string.tts_openai_api_key_placeholder),
            savedKey = cloudConfig.openAiApiKey,
            chrome = chrome,
            onSave = onSaveApiKey,
        )
        QuietHairlineDivider(chrome)
        Text(
            text = stringResource(UiR.string.tts_openai_model_label),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = chrome.ink,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (preset in TtsCloudConfig.OPENAI_MODEL_PRESETS) {
                FilterChip(
                    selected = cloudConfig.openAiModel == preset,
                    onClick = {
                        modelDraft = preset
                        onChangeModel(preset)
                    },
                    label = { Text(preset, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
        OutlinedTextField(
            value = modelDraft,
            onValueChange = {
                modelDraft = it
                onChangeModel(it)
            },
            label = { Text(stringResource(UiR.string.tts_openai_model_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = voiceDraft,
            onValueChange = {
                voiceDraft = it
                onChangeCustomVoice(it)
            },
            label = { Text(stringResource(UiR.string.tts_openai_custom_voice_label)) },
            placeholder = { Text(stringResource(UiR.string.tts_openai_custom_voice_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        QuietHairlineDivider(chrome)
        CloudCacheRow(
            cacheBytes = cacheBytes,
            chrome = chrome,
            onClearCache = onClearCache,
        )
    }
}

@Composable
private fun CloudApiKeyEditor(
    label: String,
    placeholder: String,
    savedKey: String,
    chrome: QuietChromeTokens,
    onSave: (String) -> Unit,
) {
    var draft by remember(savedKey) { mutableStateOf(savedKey) }
    var reveal by remember { mutableStateOf(false) }
    val isDirty = draft.trim() != savedKey.trim()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            singleLine = true,
            visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { reveal = !reveal }) {
                    Text(
                        text =
                            stringResource(
                                if (reveal) UiR.string.tts_cloud_hide_key else UiR.string.tts_cloud_show_key,
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.accent,
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text =
                    stringResource(
                        if (savedKey.isNotBlank()) UiR.string.tts_cloud_key_saved else UiR.string.tts_cloud_key_missing,
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = if (savedKey.isNotBlank()) chrome.accent else chrome.inkMuted,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (savedKey.isNotBlank()) {
                    TextButton(
                        onClick = {
                            draft = ""
                            onSave("")
                        },
                    ) {
                        Text(stringResource(UiR.string.tts_cloud_clear_key), color = chrome.inkMuted)
                    }
                }
                OutlinedButton(
                    onClick = { onSave(draft.trim()) },
                    enabled = isDirty,
                ) {
                    Text(stringResource(UiR.string.action_save))
                }
            }
        }
    }
}

@Composable
private fun CloudCacheRow(
    cacheBytes: Long,
    chrome: QuietChromeTokens,
    onClearCache: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(UiR.string.tts_cloud_cache_title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
            )
            Text(
                text = stringResource(UiR.string.tts_cloud_cache_sub, formatCloudCacheBytes(cacheBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        OutlinedButton(
            onClick = onClearCache,
            enabled = cacheBytes > 0L,
        ) {
            Text(stringResource(UiR.string.tts_cloud_cache_clear))
        }
    }
}

private fun formatCloudCacheBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(Locale.US, "%.0f KB", kb)
    } else {
        String.format(Locale.US, "%.1f MB", kb / 1024.0)
    }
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
