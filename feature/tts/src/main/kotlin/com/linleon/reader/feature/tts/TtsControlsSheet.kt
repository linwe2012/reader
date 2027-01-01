package com.linleon.reader.feature.tts

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.LocalInsideLiquidGlass
import com.linleon.reader.core.ui.components.LocalInsideQuietGlassSurface
import com.linleon.reader.core.ui.components.LocalQuietGlassContentColor
import com.linleon.reader.core.ui.components.LocalQuietGlassEnvironment
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.LocalQuietOpaqueSurfaceColor
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSegmentedRow
import com.linleon.reader.core.ui.components.QuietSheetDragHandle
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.captureQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.quietLiquidGlassActiveLens
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.components.rememberQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.BookCharacterVoice
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TtsDialogueConfig
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsPlayerGlassStyle
import com.linleon.reader.model.TtsUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Compact, borderless Voice (`🔊`) panel for the unified bottom drawer in the Reader.
 * Header displays the active chapter title alongside a quick voice picker chip;
 * playback transport sits cleanly above inline Timer, Speed, and Pitch rows.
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
    onSetStripQuotesAndSymbols: (Boolean) -> Unit = {},
    ttsOverlayBlurEnabled: Boolean = true,
    onSetTtsOverlayBlurEnabled: ((Boolean) -> Unit)? = null,
    ttsPlayerGlassStyle: TtsPlayerGlassStyle =
        if (ttsOverlayBlurEnabled) TtsPlayerGlassStyle.FROSTED else TtsPlayerGlassStyle.SOLID,
    globalOverlayGlassStyle: TtsPlayerGlassStyle = TtsPlayerGlassStyle.SOLID,
    onSetTtsPlayerGlassStyle: ((TtsPlayerGlassStyle) -> Unit)? = null,
    developerOptionsEnabled: Boolean = false,
    ttsPlayerDimLevel: Float = ReaderSettings.DEFAULT_TTS_PLAYER_DIM_LEVEL,
    onSetTtsPlayerDimLevel: ((Float) -> Unit)? = null,
    ttsPlayerTransparency: Float = ReaderSettings.DEFAULT_TTS_PLAYER_TRANSPARENCY,
    onSetTtsPlayerTransparency: ((Float) -> Unit)? = null,
    ttsPlayerBlurRadiusDp: Float = ReaderSettings.DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP,
    onSetTtsPlayerBlurRadiusDp: ((Float) -> Unit)? = null,
    ttsPlayerDepth: Float = ReaderSettings.DEFAULT_TTS_PLAYER_DEPTH,
    onSetTtsPlayerDepth: ((Float) -> Unit)? = null,
    ttsPlayerShadow: Float = ReaderSettings.DEFAULT_TTS_PLAYER_SHADOW,
    onSetTtsPlayerShadow: ((Float) -> Unit)? = null,
    ttsLiquidGlassDimLevel: Float = ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_DIM_LEVEL,
    onSetTtsLiquidGlassDimLevel: ((Float) -> Unit)? = null,
    ttsLiquidGlassCornerRadiusDp: Float = ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
    onSetTtsLiquidGlassCornerRadiusDp: ((Float) -> Unit)? = null,
    aiDialogueEnabled: Boolean = false,
    onSetAiDialogueEnabled: ((Boolean) -> Unit)? = null,
    bookCast: List<BookCharacterVoice> = state.bookCast,
    isScanningCast: Boolean = state.isScanningCast,
    dialogueConfig: TtsDialogueConfig? = null,
    onUpdateBookCharacter: ((BookCharacterVoice) -> Unit)? = null,
    onRemoveBookCharacter: ((String) -> Unit)? = null,
    onRescanBookCast: (() -> Unit)? = null,
    onClearBookCast: (() -> Unit)? = null,
    onOpenTtsSettings: (() -> Unit)? = null,
    onSetAndroidEngine: (String?) -> Unit = {},
    onPreviewVoice: ((String) -> Unit)? = null,
    onStopPreview: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val isPlaying = state.playbackState == TtsPlaybackState.PLAYING
    val isBuffering = state.playbackState == TtsPlaybackState.BUFFERING
    val isError = state.playbackState == TtsPlaybackState.ERROR
    val isActive = state.playbackState != TtsPlaybackState.IDLE && !isError
    val accentIconTint = if (chrome.accent.luminance() > 0.45f) DARK_ON_ACCENT else Color.White

    val defaultLabel = stringResource(UiR.string.tts_badge_default)
    val systemDefaultLabel = stringResource(UiR.string.tts_system_default)
    val autoLabel = stringResource(UiR.string.label_auto)
    val numberedFmt = stringResource(UiR.string.tts_voice_numbered)
    val formattedVoices =
        remember(state.availableVoices, defaultLabel, numberedFmt) {
            formatTtsVoices(
                voices = state.availableVoices,
                defaultLabel = defaultLabel,
                numberedLabel = { index -> numberedFmt.format(index) },
            )
        }
    val prioritizedLanguages =
        remember(formattedVoices, state.selectedLanguageTag) {
            buildPrioritizedLanguages(
                formattedVoices = formattedVoices,
                selectedLanguageTag = state.selectedLanguageTag,
            )
        }
    val activeVoiceSummary =
        remember(
            state.selectedVoiceId,
            state.selectedLanguageTag,
            state.multilingualMode,
            formattedVoices,
            systemDefaultLabel,
            autoLabel,
        ) {
            resolveActiveVoiceSummary(
                state = state,
                formattedVoices = formattedVoices,
                systemDefaultLabel = systemDefaultLabel,
                autoLabel = autoLabel,
            )
        }
    var showVoicePicker by remember { mutableStateOf(false) }
    var showCastDialog by remember { mutableStateOf(false) }

    if (showCastDialog && onUpdateBookCharacter != null) {
        TtsBookCastDialog(
            title = stringResource(UiR.string.tts_ai_cast_title),
            cast = bookCast,
            availableVoices = state.availableVoices,
            selectedLanguageTag = state.selectedLanguageTag,
            chrome = chrome,
            dialogueConfig = dialogueConfig,
            isScanning = isScanningCast,
            canRescan = aiDialogueEnabled && state.totalSentences > 0 && onRescanBookCast != null,
            onUpdateCharacter = onUpdateBookCharacter,
            onRemoveCharacter = { name -> onRemoveBookCharacter?.invoke(name) },
            onRescan = onRescanBookCast,
            onClearCast = onClearBookCast,
            onPreviewVoice = onPreviewVoice,
            onStopPreview = onStopPreview,
            onDismiss = { showCastDialog = false },
        )
    }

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

    val headerLabel =
        chapterTitle.takeIf { it.isNotBlank() }
            ?: state.currentSentence?.text?.takeIf { it.isNotBlank() }
            ?: stringResource(UiR.string.tts_voice_read_aloud)
    val statusDotColor =
        when {
            isError -> MaterialTheme.colorScheme.error
            isPlaying || isBuffering -> chrome.accent
            else -> chrome.inkMuted.copy(alpha = 0.65f)
        }
    val chipFill =
        if (chrome.isDark) Color.White.copy(alpha = 0.08f) else chrome.ink.copy(alpha = 0.06f)

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. Borderless header row: subtle dot + chapter title (left) and voice selector chip (right).
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                )
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier =
                    Modifier
                        .clip(CircleShape)
                        .background(chipFill)
                        .clickable { showVoicePicker = true }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Lucide.Volume2,
                    contentDescription = null,
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = activeVoiceSummary,
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.ink.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 128.dp),
                )
                Icon(
                    imageVector = Lucide.ChevronDown,
                    contentDescription = stringResource(UiR.string.tts_choose_voice),
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        state.errorMessage?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        state.statusNotice?.let { notice ->
            Text(
                text = notice,
                color = chrome.accent,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 2. Centered transport stage without surrounding card borders or status pills.
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(26.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onSkipPrevious, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Lucide.SkipBack,
                        contentDescription = stringResource(UiR.string.tts_prev_sentence),
                        tint = chrome.ink.copy(alpha = 0.88f),
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .size(60.dp)
                            .border(1.dp, chrome.accent.copy(alpha = 0.25f), CircleShape)
                            .padding(3.dp)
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
                            color = accentIconTint,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp),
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
                            tint = accentIconTint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                IconButton(onClick = onSkipNext, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Lucide.SkipForward,
                        contentDescription = stringResource(UiR.string.tts_next_sentence),
                        tint = chrome.ink.copy(alpha = 0.88f),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (isActive) {
                IconButton(
                    onClick = onStop,
                    modifier = Modifier.align(Alignment.CenterEnd).size(36.dp),
                ) {
                    Icon(
                        imageVector = Lucide.Square,
                        contentDescription = stringResource(UiR.string.tts_stop_speech),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        QuietHairlineDivider(chrome)

        // 3. Inline Sleep Timer row.
        val timerValues = listOf(null, 15, 30, 60)
        val activeRemaining = state.sleepTimerRemainingMinutes
        val selectedTimerIdx =
            when {
                activeRemaining == null -> 0
                activeRemaining <= 15 -> 1
                activeRemaining <= 30 -> 2
                else -> 3
            }
        val timerLabels =
            listOf(
                stringResource(UiR.string.label_off),
                if (selectedTimerIdx == 1 && activeRemaining != null) "${activeRemaining}m" else "15m",
                if (selectedTimerIdx == 2 && activeRemaining != null) "${activeRemaining}m" else "30m",
                if (selectedTimerIdx == 3 && activeRemaining != null) "${activeRemaining}m" else "60m",
            )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(UiR.string.tts_timer_short),
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(INLINE_LABEL_WIDTH_DP.dp),
            )
            QuietSegmentedControl(
                items = timerLabels,
                selectedIndex = selectedTimerIdx,
                onSelect = { idx -> onSetSleepTimer(timerValues[idx]) },
                chrome = chrome,
                modifier = Modifier.weight(1f),
            )
        }

        // 4. Inline Reading Speed row ([-] ticked slider [+] value).
        val speedLabel = stringResource(UiR.string.tts_speed_short)
        val speedIsCustom = abs(state.speechRate - TtsUiState.DEFAULT_SPEECH_RATE) > 0.01f
        TtsInlineSliderRow(
            label = speedLabel,
            value = state.speechRate,
            valueText = "${"%.2f".format(Locale.US, state.speechRate)}×",
            valueRange = TtsUiState.MIN_RATE..TtsUiState.MAX_RATE,
            step = SLIDER_STEP,
            ticks = SPEED_TICKS,
            highlightValue = speedIsCustom,
            chrome = chrome,
            onValueChange = onSetRate,
        )

        // 5. Inline Pitch row ([-] ticked slider [+] value).
        val pitchLabel = stringResource(UiR.string.tts_pitch)
        val pitchIsCustom = abs(state.pitch - TtsUiState.DEFAULT_PITCH) > 0.01f
        TtsInlineSliderRow(
            label = pitchLabel,
            value = state.pitch,
            valueText = "%.2f".format(Locale.US, state.pitch),
            valueRange = TtsUiState.MIN_PITCH..TtsUiState.MAX_PITCH,
            step = SLIDER_STEP,
            ticks = PITCH_TICKS,
            highlightValue = pitchIsCustom,
            chrome = chrome,
            onValueChange = onSetPitch,
        )

        // 6. Less-frequent options tucked cleanly below without bordered cards (visible on expand/scroll).
        Spacer(Modifier.height(4.dp))
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.tts_strip_quotes),
            subtitle = stringResource(UiR.string.tts_strip_quotes_sub),
            checked = state.stripQuotesAndSymbols,
            onCheckedChange = onSetStripQuotesAndSymbols,
            chrome = chrome,
            fullBleedInCard = false,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.tts_multilingual_auto),
            subtitle = stringResource(UiR.string.tts_multilingual_auto_sub),
            checked = state.multilingualMode,
            onCheckedChange = onSetMultilingualMode,
            chrome = chrome,
            fullBleedInCard = false,
        )
        if (onSetAiDialogueEnabled != null) {
            QuietHairlineDivider(chrome)
            QuietSwitchRow(
                title = stringResource(UiR.string.tts_ai_dialogue_enable),
                subtitle = stringResource(UiR.string.tts_ai_dialogue_enable_sub),
                checked = aiDialogueEnabled,
                onCheckedChange = onSetAiDialogueEnabled,
                chrome = chrome,
                fullBleedInCard = false,
            )
            if ((aiDialogueEnabled || bookCast.isNotEmpty()) && onUpdateBookCharacter != null) {
                val castSubtitle =
                    when {
                        isScanningCast -> stringResource(UiR.string.tts_ai_cast_scanning)
                        bookCast.isEmpty() -> stringResource(UiR.string.tts_ai_cast_empty_row)
                        else -> {
                            val countLabel = stringResource(UiR.string.tts_ai_cast_count, bookCast.size)
                            val namesPreview = bookCast.take(3).joinToString(", ") { it.canonicalName }
                            "$countLabel · $namesPreview"
                        }
                    }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .quietPressHighlight(
                                chrome = chrome,
                                onClick = { showCastDialog = true },
                                cornerRadius = 12.dp,
                                bleedHorizontal = 6.dp,
                                bleedVertical = 4.dp,
                            ).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Lucide.Users,
                        contentDescription = null,
                        tint = if (bookCast.isNotEmpty() || isScanningCast) chrome.accent else chrome.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(UiR.string.tts_ai_cast_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text = castSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isScanningCast) chrome.accent else chrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Lucide.ChevronRight,
                        contentDescription = null,
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (
            onSetTtsPlayerGlassStyle != null ||
            onSetTtsOverlayBlurEnabled != null ||
            onSetTtsPlayerDimLevel != null ||
            onSetTtsPlayerTransparency != null ||
            onSetTtsPlayerBlurRadiusDp != null ||
            onSetTtsPlayerDepth != null ||
            onSetTtsPlayerShadow != null ||
            onSetTtsLiquidGlassDimLevel != null ||
            onSetTtsLiquidGlassCornerRadiusDp != null
        ) {
            QuietHairlineDivider(chrome)
            TtsDrawerPlayerStyleSection(
                glassStyle = ttsPlayerGlassStyle,
                globalOverlayGlassStyle = globalOverlayGlassStyle,
                developerOptionsEnabled = developerOptionsEnabled,
                onSetGlassStyle =
                    onSetTtsPlayerGlassStyle
                        ?: onSetTtsOverlayBlurEnabled?.let { cb ->
                            { style: TtsPlayerGlassStyle -> cb(style != TtsPlayerGlassStyle.SOLID) }
                        },
                dimLevel = ttsPlayerDimLevel,
                onSetDimLevel = onSetTtsPlayerDimLevel,
                transparency = ttsPlayerTransparency,
                onSetTransparency = onSetTtsPlayerTransparency,
                blurRadiusDp = ttsPlayerBlurRadiusDp,
                onSetBlurRadiusDp = onSetTtsPlayerBlurRadiusDp,
                depth = ttsPlayerDepth,
                onSetDepth = onSetTtsPlayerDepth,
                shadow = ttsPlayerShadow,
                onSetShadow = onSetTtsPlayerShadow,
                liquidGlassDimLevel = ttsLiquidGlassDimLevel,
                onSetLiquidGlassDimLevel = onSetTtsLiquidGlassDimLevel,
                liquidGlassCornerRadiusDp = ttsLiquidGlassCornerRadiusDp,
                onSetLiquidGlassCornerRadiusDp = onSetTtsLiquidGlassCornerRadiusDp,
                chrome = chrome,
            )
        }
        QuietHairlineDivider(chrome)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .quietPressHighlight(
                        chrome = chrome,
                        onClick = {
                            if (onOpenTtsSettings != null) {
                                onOpenTtsSettings()
                            } else {
                                runCatching {
                                    context.startActivity(
                                        Intent("com.android.settings.TTS_SETTINGS")
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                        },
                        cornerRadius = 10.dp,
                        bleedHorizontal = 8.dp,
                    ).padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Lucide.Settings,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text =
                    stringResource(
                        if (onOpenTtsSettings != null) {
                            UiR.string.settings_tts
                        } else {
                            UiR.string.tts_system_tts_settings
                        },
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.ink,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Lucide.ChevronRight,
                contentDescription = null,
                tint = chrome.inkMuted.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun resolveEffectiveTtsGlassStyle(
    glassStyle: TtsPlayerGlassStyle,
    globalOverlayGlassStyle: TtsPlayerGlassStyle,
    @Suppress("UNUSED_PARAMETER") developerOptionsEnabled: Boolean,
): TtsPlayerGlassStyle =
    when (glassStyle) {
        TtsPlayerGlassStyle.AUTO ->
            if (globalOverlayGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS) {
                TtsPlayerGlassStyle.LIQUID_GLASS
            } else {
                TtsPlayerGlassStyle.FROSTED
            }
        TtsPlayerGlassStyle.LIQUID_GLASS,
        TtsPlayerGlassStyle.SOLID,
        TtsPlayerGlassStyle.FROSTED,
        -> glassStyle
    }

@Composable
private fun TtsDrawerPlayerStyleSection(
    glassStyle: TtsPlayerGlassStyle,
    globalOverlayGlassStyle: TtsPlayerGlassStyle = TtsPlayerGlassStyle.SOLID,
    onSetGlassStyle: ((TtsPlayerGlassStyle) -> Unit)?,
    developerOptionsEnabled: Boolean = false,
    dimLevel: Float,
    onSetDimLevel: ((Float) -> Unit)?,
    transparency: Float,
    onSetTransparency: ((Float) -> Unit)?,
    blurRadiusDp: Float,
    onSetBlurRadiusDp: ((Float) -> Unit)?,
    depth: Float,
    onSetDepth: ((Float) -> Unit)?,
    shadow: Float,
    onSetShadow: ((Float) -> Unit)?,
    liquidGlassDimLevel: Float,
    onSetLiquidGlassDimLevel: ((Float) -> Unit)?,
    liquidGlassCornerRadiusDp: Float,
    onSetLiquidGlassCornerRadiusDp: ((Float) -> Unit)?,
    chrome: QuietChromeTokens,
) {
    var expanded by remember { mutableStateOf(false) }
    val effectiveGlassStyle =
        resolveEffectiveTtsGlassStyle(
            glassStyle = glassStyle,
            globalOverlayGlassStyle = globalOverlayGlassStyle,
            developerOptionsEnabled = developerOptionsEnabled,
        )
    val isGlass = effectiveGlassStyle != TtsPlayerGlassStyle.SOLID
    val isLiquid = effectiveGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS
    val clampedDim =
        if (isLiquid) {
            liquidGlassDimLevel.coerceIn(
                ReaderSettings.MIN_TTS_LIQUID_GLASS_DIM_LEVEL,
                ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL,
            )
        } else {
            dimLevel.coerceIn(ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL, ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL)
        }
    val activeDimCallback = if (isLiquid) onSetLiquidGlassDimLevel ?: onSetDimLevel else onSetDimLevel
    val activeDimDefault =
        if (isLiquid) ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_DIM_LEVEL else ReaderSettings.DEFAULT_TTS_PLAYER_DIM_LEVEL
    val clampedCornerRadius =
        liquidGlassCornerRadiusDp.coerceIn(
            ReaderSettings.MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
            ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
        )
    val cornerRadiusInt = clampedCornerRadius.roundToInt()
    val clampedTransparency =
        transparency.coerceIn(ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY, ReaderSettings.MAX_TTS_PLAYER_TRANSPARENCY)
    val clampedBlur =
        blurRadiusDp.coerceIn(ReaderSettings.MIN_TTS_PLAYER_BLUR_RADIUS_DP, ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP)
    val clampedDepth =
        depth.coerceIn(ReaderSettings.MIN_TTS_PLAYER_DEPTH, ReaderSettings.MAX_TTS_PLAYER_DEPTH)
    val clampedShadow =
        shadow.coerceIn(ReaderSettings.MIN_TTS_PLAYER_SHADOW, ReaderSettings.MAX_TTS_PLAYER_SHADOW)
    val dimPercent = (clampedDim * PERCENT_SCALE).roundToInt()
    val transparencyPercent = (clampedTransparency * PERCENT_SCALE).roundToInt()
    val depthPercent = (clampedDepth * PERCENT_SCALE).roundToInt()
    val shadowPercent = (clampedShadow * PERCENT_SCALE).roundToInt()
    val blurRadiusInt = clampedBlur.roundToInt()
    val blurShort =
        stringResource(
            when (effectiveGlassStyle) {
                TtsPlayerGlassStyle.AUTO, TtsPlayerGlassStyle.FROSTED -> UiR.string.tts_player_style_frosted_short
                TtsPlayerGlassStyle.SOLID -> UiR.string.tts_player_style_solid_short
                TtsPlayerGlassStyle.LIQUID_GLASS -> UiR.string.tts_player_style_liquid_short
            },
        )
    val styleLabel =
        if (glassStyle == TtsPlayerGlassStyle.AUTO) {
            "${stringResource(UiR.string.tts_player_style_auto_short)} · $blurShort"
        } else {
            blurShort
        }
    val blurSummary = if (isGlass) "$styleLabel (${blurRadiusInt}dp)" else styleLabel
    val summary = "$blurSummary · $dimPercent% · $transparencyPercent%"
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .quietPressHighlight(
                        chrome = chrome,
                        onClick = { expanded = !expanded },
                        cornerRadius = 10.dp,
                        bleedHorizontal = 8.dp,
                    ).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(UiR.string.tts_player_style),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = if (expanded) Lucide.ChevronUp else Lucide.ChevronDown,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (onSetGlassStyle != null) {
                    val glassStyles =
                        listOf(
                            TtsPlayerGlassStyle.AUTO,
                            TtsPlayerGlassStyle.SOLID,
                            TtsPlayerGlassStyle.FROSTED,
                            TtsPlayerGlassStyle.LIQUID_GLASS,
                        )
                    val glassStyleLabels =
                        listOf(
                            stringResource(UiR.string.tts_player_style_auto_short),
                            stringResource(UiR.string.tts_player_style_solid_short),
                            stringResource(UiR.string.tts_player_style_frosted_short),
                            stringResource(UiR.string.tts_player_style_liquid_short),
                        )
                    QuietSegmentedRow(
                        title = stringResource(UiR.string.tts_player_glass_style),
                        items = glassStyleLabels,
                        selectedIndex = glassStyles.indexOf(glassStyle).coerceAtLeast(0),
                        onSelect = { idx -> onSetGlassStyle(glassStyles[idx]) },
                        chrome = chrome,
                    )
                }
                if (isGlass && onSetBlurRadiusDp != null) {
                    TtsInlineSliderRow(
                        label = stringResource(UiR.string.tts_player_blur_radius),
                        value = clampedBlur,
                        valueText = "${blurRadiusInt}dp",
                        valueRange =
                            ReaderSettings.MIN_TTS_PLAYER_BLUR_RADIUS_DP..ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP,
                        step = BLUR_RADIUS_STEP,
                        ticks = BLUR_RADIUS_TICKS,
                        highlightValue = abs(clampedBlur - ReaderSettings.DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP) > 0.5f,
                        chrome = chrome,
                        onValueChange = onSetBlurRadiusDp,
                        labelWidth = PLAYER_STYLE_LABEL_WIDTH_DP.dp,
                    )
                }
                if (isLiquid && onSetLiquidGlassCornerRadiusDp != null) {
                    TtsInlineSliderRow(
                        label = stringResource(UiR.string.tts_player_corner_radius),
                        value = clampedCornerRadius,
                        valueText = "${cornerRadiusInt}dp",
                        valueRange =
                            ReaderSettings.MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP..ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
                        step = CORNER_RADIUS_STEP,
                        ticks = CORNER_RADIUS_TICKS,
                        highlightValue =
                            abs(clampedCornerRadius - ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_CORNER_RADIUS_DP) > 0.5f,
                        chrome = chrome,
                        onValueChange = onSetLiquidGlassCornerRadiusDp,
                        labelWidth = PLAYER_STYLE_LABEL_WIDTH_DP.dp,
                    )
                }
                if (activeDimCallback != null) {
                    TtsInlineSliderRow(
                        label = stringResource(UiR.string.tts_player_dimness),
                        value = clampedDim,
                        valueText = "$dimPercent%",
                        valueRange =
                            if (isLiquid) {
                                ReaderSettings.MIN_TTS_LIQUID_GLASS_DIM_LEVEL..ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL
                            } else {
                                ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL..ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL
                            },
                        step = SLIDER_STEP,
                        ticks = DIM_TICKS,
                        highlightValue = abs(clampedDim - activeDimDefault) > 0.01f,
                        chrome = chrome,
                        onValueChange = activeDimCallback,
                        labelWidth = PLAYER_STYLE_LABEL_WIDTH_DP.dp,
                    )
                }
                if (onSetTransparency != null) {
                    TtsInlineSliderRow(
                        label = stringResource(UiR.string.tts_player_transparency),
                        value = clampedTransparency,
                        valueText = "$transparencyPercent%",
                        valueRange =
                            ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY..ReaderSettings.MAX_TTS_PLAYER_TRANSPARENCY,
                        step = SLIDER_STEP,
                        ticks = TRANSPARENCY_TICKS,
                        highlightValue =
                            abs(clampedTransparency - ReaderSettings.DEFAULT_TTS_PLAYER_TRANSPARENCY) > 0.01f,
                        chrome = chrome,
                        onValueChange = onSetTransparency,
                        labelWidth = PLAYER_STYLE_LABEL_WIDTH_DP.dp,
                    )
                }
                if (onSetDepth != null) {
                    TtsInlineSliderRow(
                        label = stringResource(UiR.string.tts_player_depth),
                        value = clampedDepth,
                        valueText = "$depthPercent%",
                        valueRange = ReaderSettings.MIN_TTS_PLAYER_DEPTH..ReaderSettings.MAX_TTS_PLAYER_DEPTH,
                        step = SLIDER_STEP,
                        ticks = DEPTH_TICKS,
                        highlightValue = abs(clampedDepth - ReaderSettings.DEFAULT_TTS_PLAYER_DEPTH) > 0.01f,
                        chrome = chrome,
                        onValueChange = onSetDepth,
                        labelWidth = PLAYER_STYLE_LABEL_WIDTH_DP.dp,
                    )
                }
                if (onSetShadow != null) {
                    TtsInlineSliderRow(
                        label = stringResource(UiR.string.tts_player_shadow),
                        value = clampedShadow,
                        valueText = "$shadowPercent%",
                        valueRange = ReaderSettings.MIN_TTS_PLAYER_SHADOW..ReaderSettings.MAX_TTS_PLAYER_SHADOW,
                        step = SLIDER_STEP,
                        ticks = SHADOW_TICKS,
                        highlightValue = abs(clampedShadow - ReaderSettings.DEFAULT_TTS_PLAYER_SHADOW) > 0.01f,
                        chrome = chrome,
                        onValueChange = onSetShadow,
                        labelWidth = PLAYER_STYLE_LABEL_WIDTH_DP.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TtsInlineSliderRow(
    label: String,
    value: Float,
    valueText: String,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    ticks: List<Float>,
    highlightValue: Boolean,
    chrome: QuietChromeTokens,
    onValueChange: (Float) -> Unit,
    labelWidth: Dp = INLINE_LABEL_WIDTH_DP.dp,
) {
    val decDesc = stringResource(UiR.string.tts_decrease_cd, label)
    val incDesc = stringResource(UiR.string.tts_increase_cd, label)
    val btnFill =
        if (chrome.isDark) Color.White.copy(alpha = 0.08f) else chrome.ink.copy(alpha = 0.06f)

    fun adjustBy(delta: Float) {
        val next = snapToStep((value + delta).coerceIn(valueRange.start, valueRange.endInclusive), step)
        onValueChange(next)
    }

    Row(
        modifier = Modifier.fillMaxWidth().height(36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = chrome.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(labelWidth),
        )
        TtsStepButton(
            isIncrement = false,
            background = btnFill,
            tint = chrome.ink.copy(alpha = 0.85f),
            contentDesc = decDesc,
            enabled = value > valueRange.start + 0.001f,
            onClick = { adjustBy(-step) },
        )
        TtsTickedSlider(
            value = value,
            valueRange = valueRange,
            step = step,
            ticks = ticks,
            chrome = chrome,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
        )
        TtsStepButton(
            isIncrement = true,
            background = btnFill,
            tint = chrome.ink.copy(alpha = 0.85f),
            contentDesc = incDesc,
            enabled = value < valueRange.endInclusive - 0.001f,
            onClick = { adjustBy(step) },
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (highlightValue) chrome.accent else chrome.inkMuted,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(VALUE_WIDTH_DP.dp),
        )
    }
}

@Composable
private fun TtsStepButton(
    isIncrement: Boolean,
    background: Color,
    tint: Color,
    contentDesc: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val alpha = if (enabled) 1f else 0.35f
    Box(
        modifier =
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(background)
                .clickable(enabled = enabled, onClick = onClick)
                .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(10.dp)) {
            val stroke = 1.6.dp.toPx()
            val cy = size.height / 2f
            drawLine(
                color = tint.copy(alpha = alpha),
                start = Offset(0f, cy),
                end = Offset(size.width, cy),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            if (isIncrement) {
                val cx = size.width / 2f
                drawLine(
                    color = tint.copy(alpha = alpha),
                    start = Offset(cx, 0f),
                    end = Offset(cx, size.height),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun TtsTickedSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    ticks: List<Float>,
    chrome: QuietChromeTokens,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val thumbRadiusPx = with(density) { 7.dp.toPx() }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val currentOnChange by rememberUpdatedState(onValueChange)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isPressed by remember { mutableStateOf(false) }
    val insideGlass = LocalInsideQuietGlassSurface.current
    val useLiquidGlass = LocalQuietGlassLiquid.current || LocalInsideLiquidGlass.current
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val envFrozen = LocalQuietGlassEnvironment.current?.isMotionFrozen == true
    val useVitroLens = useLiquidGlass && glassPolicy.allowLiveRefraction && !glassPolicy.reduceMotion && !envFrozen
    val lensBackdrop = rememberQuietGlassLensBackdrop()
    val opaqueBaseBg =
        if (insideGlass) {
            if (chrome.isDark) Color(0xFF2A2927) else Color(0xFFF3F1EC)
        } else {
            (LocalQuietOpaqueSurfaceColor.current ?: chrome.surface).compositeOver(chrome.surface)
        }
    val glassThumbActive = isPressed && useLiquidGlass
    val glassThumbAlpha by animateFloatAsState(
        targetValue = if (glassThumbActive) 1f else 0f,
        animationSpec = tween(durationMillis = 130),
        label = "tts slider glass thumb alpha",
    )
    val glassThumbWidth by animateDpAsState(
        targetValue = if (glassThumbActive) 42.dp else 16.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.68f),
        label = "tts slider glass thumb width",
    )
    val glassThumbHeight by animateDpAsState(
        targetValue = if (glassThumbActive) 28.dp else 16.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.68f),
        label = "tts slider glass thumb height",
    )
    val thumbCenterXDp =
        with(density) {
            val startX = thumbRadiusPx
            val endX = (widthPx - thumbRadiusPx).coerceAtLeast(startX + 1f)
            (startX + (endX - startX) * fraction).toDp()
        }

    fun updateFromX(x: Float) {
        val startX = thumbRadiusPx
        val endX = (widthPx - thumbRadiusPx).coerceAtLeast(startX + 1f)
        val frac = ((x - startX) / (endX - startX)).coerceIn(0f, 1f)
        val raw = valueRange.start + frac * span
        val snapped = snapToStep(raw.coerceIn(valueRange.start, valueRange.endInclusive), step)
        currentOnChange(snapped)
    }

    Box(
        modifier =
            modifier
                .height(32.dp)
                .graphicsLayer { clip = false }
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .pointerInput(valueRange, step, thumbRadiusPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            isPressed = true
                            try {
                                updateFromX(down.position.x)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val activeChange = event.changes.firstOrNull { it.pressed } ?: break
                                    activeChange.consume()
                                    updateFromX(activeChange.position.x)
                                }
                            } finally {
                                isPressed = false
                            }
                        }
                    },
        ) {
            val trackHeight = 4.dp.toPx()
            val thumbRadius = 7.dp.toPx()
            val ringStroke = 2.dp.toPx()
            val startX = thumbRadius
            val endX = (size.width - thumbRadius).coerceAtLeast(startX + 1f)
            val trackWidth = endX - startX
            val cy = size.height / 2f
            val thumbX = startX + trackWidth * fraction
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            drawRoundRect(
                color = chrome.inkMuted.copy(alpha = 0.24f),
                topLeft = Offset(startX, cy - trackHeight / 2f),
                size = Size(trackWidth, trackHeight),
                cornerRadius = corner,
            )
            ticks.forEach { tick ->
                val tickFrac = ((tick - valueRange.start) / span).coerceIn(0f, 1f)
                val tx = startX + trackWidth * tickFrac
                drawCircle(
                    color = chrome.inkMuted.copy(alpha = 0.36f),
                    radius = 1.6.dp.toPx(),
                    center = Offset(tx, cy),
                )
            }
            val activeWidth = (thumbX - startX).coerceAtLeast(0f)
            if (activeWidth > 0.5f) {
                drawRoundRect(
                    color = chrome.accent,
                    topLeft = Offset(startX, cy - trackHeight / 2f),
                    size = Size(activeWidth, trackHeight),
                    cornerRadius = corner,
                )
            }
            val solidThumbAlpha = (1f - glassThumbAlpha).coerceIn(0f, 1f)
            if (solidThumbAlpha > 0.02f) {
                drawCircle(
                    color = chrome.surface.copy(alpha = solidThumbAlpha),
                    radius = thumbRadius + ringStroke * 0.5f,
                    center = Offset(thumbX, cy),
                )
                drawCircle(
                    color = chrome.accent.copy(alpha = solidThumbAlpha),
                    radius = thumbRadius,
                    center = Offset(thumbX, cy),
                )
                drawCircle(
                    color = chrome.inkMuted.copy(alpha = 0.32f * solidThumbAlpha),
                    radius = thumbRadius + ringStroke * 0.5f,
                    center = Offset(thumbX, cy),
                    style = Stroke(width = 0.8.dp.toPx()),
                )
            }
        }
        if (useVitroLens && glassThumbAlpha > 0.01f && widthPx > 1f) {
            val padX = 28.dp
            val padY = 16.dp
            val sliderWidthDp = with(density) { widthPx.toDp() }
            Box(
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier =
                        Modifier
                            .requiredSize(width = sliderWidthDp + padX * 2, height = 32.dp + padY * 2)
                            .graphicsLayer { alpha = 0.001f }
                            .captureQuietGlassLensBackdrop(lensBackdrop, enabled = true),
                ) {
                    drawRect(color = opaqueBaseBg)
                    val padXPx = padX.toPx()
                    val trackHeight = 4.dp.toPx()
                    val thumbRadius = 7.dp.toPx()
                    val startX = padXPx + thumbRadius
                    val endX = (size.width - padXPx - thumbRadius).coerceAtLeast(startX + 1f)
                    val trackWidth = endX - startX
                    val cy = size.height / 2f
                    val thumbX = startX + trackWidth * fraction
                    val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                    drawRoundRect(
                        color = chrome.inkMuted.copy(alpha = 0.24f),
                        topLeft = Offset(startX, cy - trackHeight / 2f),
                        size = Size(trackWidth, trackHeight),
                        cornerRadius = corner,
                    )
                    ticks.forEach { tick ->
                        val tickFrac = ((tick - valueRange.start) / span).coerceIn(0f, 1f)
                        val tx = startX + trackWidth * tickFrac
                        drawCircle(
                            color = chrome.inkMuted.copy(alpha = 0.36f),
                            radius = 1.6.dp.toPx(),
                            center = Offset(tx, cy),
                        )
                    }
                    val activeWidth = (thumbX - startX).coerceAtLeast(0f)
                    if (activeWidth > 0.5f) {
                        drawRoundRect(
                            color = chrome.accent,
                            topLeft = Offset(startX, cy - trackHeight / 2f),
                            size = Size(activeWidth, trackHeight),
                            cornerRadius = corner,
                        )
                    }
                }
            }
        }
        if (glassThumbAlpha > 0.02f && widthPx > 1f) {
            Box(
                modifier =
                    Modifier
                        .offset(x = thumbCenterXDp - glassThumbWidth / 2f)
                        .requiredSize(width = glassThumbWidth, height = glassThumbHeight)
                        .graphicsLayer { alpha = glassThumbAlpha }
                        .shadow(4.dp, CircleShape)
                        .quietLiquidGlassActiveLens(
                            active = true,
                            shape = CircleShape,
                            chrome = chrome,
                            lensBackdrop = lensBackdrop,
                            maxRefractionHeightDp = 5f,
                            maxRefractionAmountDp = 8f,
                            expandProgress = glassThumbAlpha,
                        ),
            )
        }
    }
}

private fun snapToStep(
    raw: Float,
    step: Float,
): Float = ((raw / step).roundToInt() * step)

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
    chapterTitle: String = "",
    onSetLanguage: (String) -> Unit = {},
    onSetVoice: (String) -> Unit = {},
    onSetMultilingualMode: (Boolean) -> Unit = {},
    onSetStripQuotesAndSymbols: (Boolean) -> Unit = {},
    ttsOverlayBlurEnabled: Boolean = true,
    onSetTtsOverlayBlurEnabled: ((Boolean) -> Unit)? = null,
    ttsPlayerGlassStyle: TtsPlayerGlassStyle =
        if (ttsOverlayBlurEnabled) TtsPlayerGlassStyle.FROSTED else TtsPlayerGlassStyle.SOLID,
    globalOverlayGlassStyle: TtsPlayerGlassStyle = TtsPlayerGlassStyle.SOLID,
    onSetTtsPlayerGlassStyle: ((TtsPlayerGlassStyle) -> Unit)? = null,
    developerOptionsEnabled: Boolean = false,
    ttsPlayerDimLevel: Float = ReaderSettings.DEFAULT_TTS_PLAYER_DIM_LEVEL,
    onSetTtsPlayerDimLevel: ((Float) -> Unit)? = null,
    ttsPlayerTransparency: Float = ReaderSettings.DEFAULT_TTS_PLAYER_TRANSPARENCY,
    onSetTtsPlayerTransparency: ((Float) -> Unit)? = null,
    ttsPlayerBlurRadiusDp: Float = ReaderSettings.DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP,
    onSetTtsPlayerBlurRadiusDp: ((Float) -> Unit)? = null,
    ttsPlayerDepth: Float = ReaderSettings.DEFAULT_TTS_PLAYER_DEPTH,
    onSetTtsPlayerDepth: ((Float) -> Unit)? = null,
    ttsPlayerShadow: Float = ReaderSettings.DEFAULT_TTS_PLAYER_SHADOW,
    onSetTtsPlayerShadow: ((Float) -> Unit)? = null,
    ttsLiquidGlassDimLevel: Float = ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_DIM_LEVEL,
    onSetTtsLiquidGlassDimLevel: ((Float) -> Unit)? = null,
    ttsLiquidGlassCornerRadiusDp: Float = ReaderSettings.DEFAULT_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
    onSetTtsLiquidGlassCornerRadiusDp: ((Float) -> Unit)? = null,
    aiDialogueEnabled: Boolean = false,
    onSetAiDialogueEnabled: ((Boolean) -> Unit)? = null,
    bookCast: List<BookCharacterVoice> = state.bookCast,
    isScanningCast: Boolean = state.isScanningCast,
    dialogueConfig: TtsDialogueConfig? = null,
    onUpdateBookCharacter: ((BookCharacterVoice) -> Unit)? = null,
    onRemoveBookCharacter: ((String) -> Unit)? = null,
    onRescanBookCast: (() -> Unit)? = null,
    onClearBookCast: (() -> Unit)? = null,
    onOpenTtsSettings: (() -> Unit)? = null,
    onSetAndroidEngine: (String?) -> Unit = {},
    onPreviewVoice: ((String) -> Unit)? = null,
    onStopPreview: (() -> Unit)? = null,
) {
    val baseChrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val effectiveGlassStyle =
        resolveEffectiveTtsGlassStyle(
            glassStyle = ttsPlayerGlassStyle,
            globalOverlayGlassStyle = globalOverlayGlassStyle,
            developerOptionsEnabled = developerOptionsEnabled,
        )
    val isGlass = effectiveGlassStyle != TtsPlayerGlassStyle.SOLID
    val isLiquid = effectiveGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS
    val clampedDim =
        if (isLiquid) {
            ttsLiquidGlassDimLevel.coerceIn(
                ReaderSettings.MIN_TTS_LIQUID_GLASS_DIM_LEVEL,
                ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL,
            )
        } else {
            ttsPlayerDimLevel.coerceIn(ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL, ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL)
        }
    val clampedCornerRadius =
        ttsLiquidGlassCornerRadiusDp.coerceIn(
            ReaderSettings.MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
            ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP,
        )
    val clampedTransparency =
        ttsPlayerTransparency.coerceIn(
            ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY,
            ReaderSettings.MAX_TTS_PLAYER_TRANSPARENCY,
        )
    val clampedBlur =
        ttsPlayerBlurRadiusDp.coerceIn(
            ReaderSettings.MIN_TTS_PLAYER_BLUR_RADIUS_DP,
            ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP,
        )
    val clampedDepth =
        ttsPlayerDepth.coerceIn(
            ReaderSettings.MIN_TTS_PLAYER_DEPTH,
            ReaderSettings.MAX_TTS_PLAYER_DEPTH,
        )
    val clampedShadow =
        ttsPlayerShadow.coerceIn(
            ReaderSettings.MIN_TTS_PLAYER_SHADOW,
            ReaderSettings.MAX_TTS_PLAYER_SHADOW,
        )
    val dimmedSurface = lerp(baseChrome.surface, Color.Black, clampedDim * 0.65f)
    val backdropDimAlpha = if (isGlass) clampedDim * 0.78f else 0f
    val useLightInk = !baseChrome.isDark && dimmedSurface.luminance() < 0.30f
    val playerChrome =
        baseChrome.copy(
            surface = dimmedSurface,
            ink = if (useLightInk) Color(0xFFF3EFE9) else baseChrome.ink,
            inkMuted = if (useLightInk) Color(0xFFC8C0B4) else baseChrome.inkMuted,
            border = lerp(baseChrome.border, dimmedSurface, clampedDim * 0.40f),
        )
    val surfaceAlpha = (1f - clampedTransparency).coerceIn(0.18f, 1f)
    val topCorner = if (isLiquid) clampedCornerRadius.dp else 26.dp
    QuietGlassSurface(
        chrome = playerChrome,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = topCorner, topEnd = topCorner),
        color = playerChrome.surface.copy(alpha = surfaceAlpha),
        contentColor = playerChrome.ink,
        lightAlpha = surfaceAlpha,
        darkAlpha = surfaceAlpha,
        blurRadius = clampedBlur.dp,
        sheenStrength = clampedDepth * 1.4f,
        liquidGlass = isLiquid,
        backdropDimAlpha = backdropDimAlpha,
        tonalElevation = 0.dp,
        shadowElevation = (clampedShadow * 22f).dp,
        isTextOverlay = true,
    ) {
        val adaptiveInk = LocalQuietGlassContentColor.current
        val effectiveChrome =
            if (adaptiveInk != null) {
                playerChrome.copy(ink = adaptiveInk, inkMuted = adaptiveInk.copy(alpha = 0.72f))
            } else {
                playerChrome
            }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            QuietSheetDragHandle(
                chrome = effectiveChrome,
                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
            )
            TtsDrawerContent(
                state = state,
                chrome = effectiveChrome,
                chapterTitle = chapterTitle,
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
                onSetStripQuotesAndSymbols = onSetStripQuotesAndSymbols,
                ttsOverlayBlurEnabled = ttsOverlayBlurEnabled,
                onSetTtsOverlayBlurEnabled = onSetTtsOverlayBlurEnabled,
                ttsPlayerGlassStyle = ttsPlayerGlassStyle,
                globalOverlayGlassStyle = globalOverlayGlassStyle,
                onSetTtsPlayerGlassStyle = onSetTtsPlayerGlassStyle,
                developerOptionsEnabled = developerOptionsEnabled,
                ttsPlayerDimLevel = ttsPlayerDimLevel,
                onSetTtsPlayerDimLevel = onSetTtsPlayerDimLevel,
                ttsPlayerTransparency = ttsPlayerTransparency,
                onSetTtsPlayerTransparency = onSetTtsPlayerTransparency,
                ttsPlayerBlurRadiusDp = ttsPlayerBlurRadiusDp,
                onSetTtsPlayerBlurRadiusDp = onSetTtsPlayerBlurRadiusDp,
                ttsPlayerDepth = ttsPlayerDepth,
                onSetTtsPlayerDepth = onSetTtsPlayerDepth,
                ttsPlayerShadow = ttsPlayerShadow,
                onSetTtsPlayerShadow = onSetTtsPlayerShadow,
                ttsLiquidGlassDimLevel = ttsLiquidGlassDimLevel,
                onSetTtsLiquidGlassDimLevel = onSetTtsLiquidGlassDimLevel,
                ttsLiquidGlassCornerRadiusDp = ttsLiquidGlassCornerRadiusDp,
                onSetTtsLiquidGlassCornerRadiusDp = onSetTtsLiquidGlassCornerRadiusDp,
                aiDialogueEnabled = aiDialogueEnabled,
                onSetAiDialogueEnabled = onSetAiDialogueEnabled,
                bookCast = bookCast,
                isScanningCast = isScanningCast,
                dialogueConfig = dialogueConfig,
                onUpdateBookCharacter = onUpdateBookCharacter,
                onRemoveBookCharacter = onRemoveBookCharacter,
                onRescanBookCast = onRescanBookCast,
                onClearBookCast = onClearBookCast,
                onOpenTtsSettings = onOpenTtsSettings,
                onSetAndroidEngine = onSetAndroidEngine,
                onPreviewVoice = onPreviewVoice,
                onStopPreview = onStopPreview,
            )
        }
    }
}

private val DARK_ON_ACCENT = Color(0xFF1F1C18)
private const val INLINE_LABEL_WIDTH_DP = 52
private const val PLAYER_STYLE_LABEL_WIDTH_DP = 88
private const val VALUE_WIDTH_DP = 44
private const val PERCENT_SCALE = 100f
private const val SLIDER_STEP = 0.05f
private const val BLUR_RADIUS_STEP = 2f
private const val CORNER_RADIUS_STEP = 2f
private val SPEED_TICKS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
private val PITCH_TICKS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
private val DIM_TICKS = listOf(0.0f, 0.25f, 0.50f, 0.75f)
private val TRANSPARENCY_TICKS = listOf(0.0f, 0.20f, 0.40f, 0.60f, 0.80f)
private val BLUR_RADIUS_TICKS = listOf(0f, 10f, 20f, 30f, 40f)
private val CORNER_RADIUS_TICKS = listOf(8f, 16f, 24f, 32f)
private val DEPTH_TICKS = listOf(0.0f, 0.25f, 0.50f, 0.75f, 1.0f)
private val SHADOW_TICKS = listOf(0.0f, 0.25f, 0.35f, 0.50f, 0.75f, 1.0f)
