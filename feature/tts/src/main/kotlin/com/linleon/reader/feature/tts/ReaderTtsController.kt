package com.linleon.reader.feature.tts

import com.linleon.reader.feature.tts.engine.OfflineVoicePackManager
import com.linleon.reader.feature.tts.engine.SpeechSynthesisEngine
import com.linleon.reader.feature.tts.service.TtsServiceRegistry
import com.linleon.reader.model.BookId
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TtsController
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.TtsVoicePack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Coordinates read-aloud playback, sentence-to-locator sync, sleep timer, and MediaSession service linkage. */
class ReaderTtsController(
    private val androidEngine: SpeechSynthesisEngine,
    private val offlineEngine: SpeechSynthesisEngine,
    private val packManager: OfflineVoicePackManager? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val sleepTickMs: Long = MINUTE_MS,
    private val onServiceStateChanged: (active: Boolean) -> Unit = {},
    private val onAudioFocusRequest: (request: Boolean) -> Unit = {},
) : TtsController {
    private val _state =
        MutableStateFlow(
            TtsUiState(
                availableAndroidEngines = androidEngine.availableAndroidEngines(),
                selectedAndroidEnginePackage = androidEngine.selectedAndroidEnginePackage(),
                voicePacks = packManager?.catalog().orEmpty(),
            ),
        )
    override val state: StateFlow<TtsUiState> = _state.asStateFlow()

    private var sentences: List<TtsSentence> = emptyList()
    private var sleepTimerJob: Job? = null
    private var rateRestartJob: Job? = null
    private var pausedByAudioFocus = false
    private var isPreviewing = false
    private var playbackGeneration = 0L

    init {
        TtsServiceRegistry.attach(this)
    }

    private fun activeEngine(): SpeechSynthesisEngine =
        if (_state.value.engineType == TtsEngineType.SHERPA_ONNX) offlineEngine else androidEngine

    override fun loadSentences(
        bookId: BookId,
        sentences: List<TtsSentence>,
        startIndex: Int,
    ) {
        stop()
        this.sentences = sentences
        val clamped = if (sentences.isEmpty()) 0 else startIndex.coerceIn(0, sentences.lastIndex)
        _state.update {
            it.copy(
                bookId = bookId,
                playbackState = TtsPlaybackState.IDLE,
                availableVoices = activeEngine().availableVoices(),
                voicePacks = packManager?.catalog().orEmpty(),
                currentSentence = sentences.getOrNull(clamped),
                sentenceIndex = clamped,
                totalSentences = sentences.size,
                errorMessage = null,
            )
        }
    }

    override fun play() {
        if (sentences.isEmpty()) {
            _state.update {
                it.copy(
                    playbackState = TtsPlaybackState.ERROR,
                    errorMessage = "No readable text found for speech",
                )
            }
            return
        }
        pausedByAudioFocus = false
        onAudioFocusRequest(true)
        onServiceStateChanged(true)
        val refreshedVoices = activeEngine().availableVoices()
        if (refreshedVoices.isNotEmpty()) {
            _state.update { cur ->
                val validSelected = cur.selectedVoiceId?.takeIf { id -> refreshedVoices.any { it.id == id } }
                cur.copy(
                    availableVoices = refreshedVoices,
                    selectedVoiceId = validSelected,
                )
            }
        }
        val index = _state.value.sentenceIndex.coerceIn(0, sentences.lastIndex)
        speakIndex(index)
    }

    override fun pause() {
        playbackGeneration++
        rateRestartJob?.cancel()
        rateRestartJob = null
        activeEngine().stop()
        _state.update {
            if (it.playbackState == TtsPlaybackState.PLAYING || it.playbackState == TtsPlaybackState.BUFFERING) {
                it.copy(playbackState = TtsPlaybackState.PAUSED)
            } else {
                it
            }
        }
    }

    override fun stop() {
        playbackGeneration++
        rateRestartJob?.cancel()
        rateRestartJob = null
        isPreviewing = false
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sentences = emptyList()
        androidEngine.stop()
        offlineEngine.stop()
        onAudioFocusRequest(false)
        onServiceStateChanged(false)
        _state.update {
            it.copy(
                playbackState = TtsPlaybackState.IDLE,
                currentSentence = null,
                sentenceIndex = 0,
                totalSentences = 0,
                sleepTimerRemainingMinutes = null,
                errorMessage = null,
            )
        }
    }

    override fun skipNext() {
        if (sentences.isEmpty()) return
        val next = (_state.value.sentenceIndex + 1).coerceAtMost(sentences.lastIndex)
        val wasPlaying = _state.value.playbackState == TtsPlaybackState.PLAYING
        activeEngine().stop()
        _state.update { it.copy(sentenceIndex = next, currentSentence = sentences[next]) }
        if (wasPlaying) speakIndex(next)
    }

    override fun skipPrevious() {
        if (sentences.isEmpty()) return
        val prev = (_state.value.sentenceIndex - 1).coerceAtLeast(0)
        val wasPlaying = _state.value.playbackState == TtsPlaybackState.PLAYING
        activeEngine().stop()
        _state.update { it.copy(sentenceIndex = prev, currentSentence = sentences[prev]) }
        if (wasPlaying) speakIndex(prev)
    }

    override fun jumpToSentence(index: Int) {
        if (sentences.isEmpty()) return
        val clamped = index.coerceIn(0, sentences.lastIndex)
        activeEngine().stop()
        pausedByAudioFocus = false
        onAudioFocusRequest(true)
        onServiceStateChanged(true)
        _state.update { it.copy(sentenceIndex = clamped, currentSentence = sentences[clamped]) }
        speakIndex(clamped)
    }

    override fun jumpToTextMatch(
        lineIndex: Int?,
        href: String?,
        sentenceText: String,
    ): Boolean {
        if (sentences.isEmpty()) return false
        val query = normalizeForMatch(sentenceText)
        val candidateIndices =
            when {
                lineIndex != null -> {
                    val targetHref = "line:$lineIndex"
                    sentences.indices.filter { sentences[it].locator.href == targetHref }
                }
                !href.isNullOrBlank() -> {
                    val cleanHref = href.substringBefore('#')
                    sentences.indices.filter {
                        val sHref = sentences[it].locator.href.substringBefore('#')
                        sHref == cleanHref || sHref.endsWith(cleanHref) || cleanHref.endsWith(sHref)
                    }
                }
                else -> sentences.indices.toList()
            }
        val hasExplicitAnchor = lineIndex != null || !href.isNullOrBlank()
        if (hasExplicitAnchor && candidateIndices.isEmpty()) {
            // Never jump to an unrelated chapter/line when the tapped target is outside the loaded queue;
            // let ReaderViewModel reload sentences starting at the tapped chapter/line.
            return false
        }
        val pool = candidateIndices.ifEmpty { sentences.indices.toList() }
        val matchedIdx =
            if (query.isEmpty()) {
                candidateIndices.firstOrNull()
            } else {
                pool.firstOrNull { normalizeForMatch(sentences[it].text) == query }
                    ?: pool.firstOrNull {
                        val norm = normalizeForMatch(sentences[it].text)
                        norm.contains(query) || query.contains(norm)
                    }
                    ?: candidateIndices.firstOrNull()
            }
        if (matchedIdx == null) return false
        jumpToSentence(matchedIdx)
        return true
    }

    override fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(TtsUiState.MIN_RATE, TtsUiState.MAX_RATE)
        val previous = _state.value.speechRate
        _state.update { it.copy(speechRate = clamped) }
        val activeState = _state.value.playbackState
        val isActiveBookPlayback =
            !isPreviewing &&
                sentences.isNotEmpty() &&
                (activeState == TtsPlaybackState.PLAYING || activeState == TtsPlaybackState.BUFFERING)
        if (isActiveBookPlayback && kotlin.math.abs(clamped - previous) >= RATE_CHANGE_EPSILON) {
            val resumeOffset = activeEngine().currentCharOffset()
            val idx = _state.value.sentenceIndex.coerceIn(0, sentences.lastIndex)
            rateRestartJob?.cancel()
            rateRestartJob =
                scope.launch {
                    delay(RATE_RESTART_DEBOUNCE_MS)
                    val curState = _state.value.playbackState
                    if (!isPreviewing &&
                        sentences.isNotEmpty() &&
                        (curState == TtsPlaybackState.PLAYING || curState == TtsPlaybackState.BUFFERING)
                    ) {
                        val safeIdx = _state.value.sentenceIndex.coerceIn(0, sentences.lastIndex)
                        val latestOffset = maxOf(resumeOffset, activeEngine().currentCharOffset())
                        activeEngine().stop()
                        speakIndex(if (safeIdx == idx) idx else safeIdx, startCharOffset = if (safeIdx == idx) latestOffset else 0)
                    }
                }
        }
    }

    override fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(TtsUiState.MIN_PITCH, TtsUiState.MAX_PITCH)
        _state.update { it.copy(pitch = clamped) }
    }

    override fun setVoice(voiceId: String) {
        _state.update { it.copy(selectedVoiceId = voiceId.ifBlank { null }) }
    }

    override fun setLanguage(languageTag: String) {
        _state.update {
            it.copy(
                selectedLanguageTag = languageTag,
                selectedVoiceId = null,
                availableVoices = activeEngine().availableVoices(),
            )
        }
    }

    override fun setMultilingualMode(enabled: Boolean) {
        _state.update { it.copy(multilingualMode = enabled) }
    }

    override fun setStripQuotesAndSymbols(enabled: Boolean) {
        _state.update { it.copy(stripQuotesAndSymbols = enabled) }
    }

    override fun refreshVoices() {
        val initError = activeEngine().lastInitError()
        _state.update {
            it.copy(
                availableAndroidEngines = androidEngine.availableAndroidEngines(),
                selectedAndroidEnginePackage = androidEngine.selectedAndroidEnginePackage(),
                availableVoices = activeEngine().availableVoices(),
                errorMessage = initError ?: if (it.playbackState == TtsPlaybackState.ERROR) it.errorMessage else null,
                playbackState =
                    when {
                        initError != null && it.playbackState == TtsPlaybackState.IDLE -> TtsPlaybackState.ERROR
                        initError == null && it.playbackState == TtsPlaybackState.ERROR -> TtsPlaybackState.IDLE
                        else -> it.playbackState
                    },
            )
        }
    }

    override fun previewVoice(sampleText: String) {
        val text = sampleText.trim()
        if (text.isEmpty()) return
        rateRestartJob?.cancel()
        rateRestartJob = null
        isPreviewing = true
        activeEngine().stop()
        val current = _state.value
        val spokenText =
            if (current.stripQuotesAndSymbols) {
                TtsTextSanitizer.sanitizeForSpeech(text).ifBlank { text }
            } else {
                text
            }
        val sampleSentence =
            TtsSentence(
                index = PREVIEW_UTTERANCE_INDEX,
                text = spokenText,
                locator = LocatorData(href = "preview"),
            )
        val initialState = if (activeEngine().isReady()) TtsPlaybackState.PLAYING else TtsPlaybackState.BUFFERING
        _state.update {
            it.copy(
                playbackState = initialState,
                errorMessage = null,
            )
        }
        activeEngine().speak(
            sentence = sampleSentence,
            voiceId = current.selectedVoiceId,
            languageTag = current.selectedLanguageTag,
            multilingualMode = current.multilingualMode,
            rate = current.speechRate,
            pitch = current.pitch,
            onStarted = {
                scope.launch {
                    _state.update {
                        if (it.playbackState == TtsPlaybackState.BUFFERING) {
                            it.copy(playbackState = TtsPlaybackState.PLAYING)
                        } else {
                            it
                        }
                    }
                }
            },
            onFinished = {
                scope.launch {
                    _state.update { it.copy(playbackState = TtsPlaybackState.IDLE) }
                }
            },
            onError = { message ->
                scope.launch {
                    _state.update {
                        it.copy(
                            playbackState = TtsPlaybackState.ERROR,
                            errorMessage = message,
                        )
                    }
                }
            },
        )
    }

    override fun setEngine(engineType: TtsEngineType) {
        val wasPlaying = _state.value.playbackState == TtsPlaybackState.PLAYING
        activeEngine().stop()
        _state.update {
            it.copy(
                engineType = engineType,
                playbackState = if (wasPlaying && sentences.isEmpty()) TtsPlaybackState.IDLE else it.playbackState,
                availableVoices =
                    if (engineType == TtsEngineType.SHERPA_ONNX) {
                        offlineEngine.availableVoices()
                    } else {
                        androidEngine.availableVoices()
                    },
                selectedVoiceId = null,
                errorMessage = null,
            )
        }
        if (wasPlaying && sentences.isNotEmpty()) play()
    }

    override fun setAndroidEngine(packageName: String?) {
        val normalized = packageName?.takeIf { it.isNotBlank() }
        val wasPlaying =
            _state.value.playbackState == TtsPlaybackState.PLAYING ||
                _state.value.playbackState == TtsPlaybackState.BUFFERING
        androidEngine.stop()
        _state.update {
            it.copy(
                playbackState = if (wasPlaying && sentences.isEmpty()) TtsPlaybackState.IDLE else it.playbackState,
                availableAndroidEngines = androidEngine.availableAndroidEngines(),
                selectedAndroidEnginePackage = normalized,
                selectedVoiceId = null,
                availableVoices = emptyList(),
                errorMessage = null,
            )
        }
        androidEngine.selectAndroidEngine(normalized)
        if (wasPlaying && sentences.isNotEmpty()) play()
    }

    override fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes == null || minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingMinutes = null) }
            return
        }
        _state.update { it.copy(sleepTimerRemainingMinutes = minutes) }
        sleepTimerJob =
            scope.launch {
                var remaining = minutes
                while (remaining > 0) {
                    delay(sleepTickMs)
                    remaining -= 1
                    _state.update { it.copy(sleepTimerRemainingMinutes = remaining.takeIf { r -> r > 0 }) }
                }
                pause()
            }
    }

    override suspend fun installVoicePack(packId: String): Result<TtsVoicePack> {
        val manager = packManager ?: return Result.failure(IllegalStateException("Voice pack manager unavailable"))
        val result = manager.installPack(packId)
        _state.update {
            it.copy(
                voicePacks = manager.catalog(),
                availableVoices = activeEngine().availableVoices(),
            )
        }
        return result
    }

    override suspend fun removeVoicePack(packId: String) {
        val manager = packManager ?: return
        manager.removePack(packId)
        _state.update {
            it.copy(
                voicePacks = manager.catalog(),
                availableVoices = activeEngine().availableVoices(),
            )
        }
    }

    fun onAudioFocusLost(transient: Boolean) {
        if (_state.value.playbackState == TtsPlaybackState.PLAYING) {
            pausedByAudioFocus = transient
            pause()
        }
    }

    fun onAudioFocusGained() {
        if (pausedByAudioFocus && _state.value.playbackState == TtsPlaybackState.PAUSED) {
            pausedByAudioFocus = false
            play()
        }
    }

    private fun speakIndex(
        index: Int,
        startCharOffset: Int = 0,
    ) {
        val sentence =
            sentences.getOrNull(index) ?: run {
                stop()
                return
            }
        isPreviewing = false
        val current = _state.value
        val spokenText =
            if (current.stripQuotesAndSymbols) {
                TtsTextSanitizer.sanitizeForSpeech(sentence.text)
            } else {
                sentence.text
            }
        if (spokenText.isBlank()) {
            val next = index + 1
            if (next < sentences.size) {
                speakIndex(next)
            } else {
                stop()
            }
            return
        }
        val safeOffset =
            if (startCharOffset in 1 until spokenText.length) {
                snapToWordBoundary(spokenText, startCharOffset)
            } else {
                0
            }
        val sliceText = if (safeOffset > 0) spokenText.substring(safeOffset) else spokenText
        val spokenSentence =
            if (sliceText == sentence.text && safeOffset == 0) {
                sentence
            } else {
                sentence.copy(text = sliceText, startOffset = safeOffset)
            }
        val gen = ++playbackGeneration
        val initialState = if (activeEngine().isReady()) TtsPlaybackState.PLAYING else TtsPlaybackState.BUFFERING
        _state.update {
            it.copy(
                playbackState = initialState,
                sentenceIndex = index,
                currentSentence = sentence,
                errorMessage = null,
            )
        }
        activeEngine().speak(
            sentence = spokenSentence,
            voiceId = current.selectedVoiceId,
            languageTag = current.selectedLanguageTag,
            multilingualMode = current.multilingualMode,
            rate = current.speechRate,
            pitch = current.pitch,
            onStarted = {
                scope.launch {
                    if (gen != playbackGeneration) return@launch
                    _state.update {
                        if (it.playbackState == TtsPlaybackState.BUFFERING) {
                            it.copy(playbackState = TtsPlaybackState.PLAYING)
                        } else {
                            it
                        }
                    }
                }
            },
            onFinished = {
                scope.launch {
                    if (gen != playbackGeneration) return@launch
                    if (_state.value.playbackState == TtsPlaybackState.PLAYING) {
                        val next = index + 1
                        if (next < sentences.size) {
                            speakIndex(next)
                        } else {
                            stop()
                        }
                    }
                }
            },
            onError = { message ->
                scope.launch {
                    if (gen != playbackGeneration) return@launch
                    _state.update {
                        it.copy(
                            playbackState = TtsPlaybackState.ERROR,
                            errorMessage = message,
                        )
                    }
                }
            },
        )
    }

    private fun snapToWordBoundary(
        text: String,
        offset: Int,
    ): Int {
        var i = offset.coerceIn(0, text.length - 1)
        // Walk back briefly on ASCII words so we don't chop a word in half on speed change.
        var steps = 0
        while (i > 0 && steps < 12 && text[i - 1].isLetterOrDigit() && text[i].isLetterOrDigit() && text[i].code < 128) {
            i -= 1
            steps += 1
        }
        return i
    }

    private fun normalizeForMatch(text: String): String = text.trim().replace(WHITESPACE_REGEX, " ")

    companion object {
        private const val MINUTE_MS = 60_000L
        private const val PREVIEW_UTTERANCE_INDEX = -1
        private const val RATE_CHANGE_EPSILON = 0.005f
        private const val RATE_RESTART_DEBOUNCE_MS = 120L
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
