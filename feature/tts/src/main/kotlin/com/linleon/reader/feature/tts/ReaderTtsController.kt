package com.linleon.reader.feature.tts

import com.linleon.reader.feature.tts.engine.CloudTtsAudioCache
import com.linleon.reader.feature.tts.engine.GeminiTtsEngine
import com.linleon.reader.feature.tts.engine.OfflineVoicePackManager
import com.linleon.reader.feature.tts.engine.OpenAiCompatibleTtsEngine
import com.linleon.reader.feature.tts.engine.SpeechSynthesisEngine
import com.linleon.reader.feature.tts.service.TtsServiceRegistry
import com.linleon.reader.model.BookCharacterVoice
import com.linleon.reader.model.BookId
import com.linleon.reader.model.CachedQuoteAttribution
import com.linleon.reader.model.DialogueBatchItem
import com.linleon.reader.model.DialogueBatchQuote
import com.linleon.reader.model.DialogueTone
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalLlmAdvisor
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TtsCloudConfig
import com.linleon.reader.model.TtsController
import com.linleon.reader.model.TtsDialogueConfig
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsPlaybackState
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.TtsVoicePack
import com.linleon.reader.model.normalizeSpeechMatch
import com.linleon.reader.model.speechChapterIndices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Coordinates read-aloud playback, sentence-to-locator sync, sleep timer, and MediaSession service linkage. */
class ReaderTtsController(
    private val androidEngine: SpeechSynthesisEngine,
    private val offlineEngine: SpeechSynthesisEngine,
    private val packManager: OfflineVoicePackManager? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val sleepTickMs: Long = MINUTE_MS,
    private val onServiceStateChanged: (active: Boolean) -> Unit = {},
    private val onAudioFocusRequest: (request: Boolean) -> Unit = {},
    private val dialogueAdvisor: LocalLlmAdvisor? = null,
    private val dialogueStore: BookDialogueStore? = null,
    private val geminiEngine: SpeechSynthesisEngine? = null,
    private val openAiEngine: SpeechSynthesisEngine? = null,
    private val cloudAudioCache: CloudTtsAudioCache? = null,
) : TtsController {
    private val _state =
        MutableStateFlow(
            TtsUiState(
                availableAndroidEngines = androidEngine.availableAndroidEngines(),
                selectedAndroidEnginePackage = androidEngine.selectedAndroidEnginePackage(),
                voicePacks = packManager?.catalog().orEmpty(),
                cloudAudioCacheBytes = cloudAudioCache?.totalSizeBytes() ?: 0L,
            ),
        )
    override val state: StateFlow<TtsUiState> = _state.asStateFlow()

    private var sentences: List<TtsSentence> = emptyList()
    private var pendingLoad: Job? = null
    private var sleepTimerJob: Job? = null
    private var rateRestartJob: Job? = null
    private var dialoguePrefetchJob: Job? = null
    private var castScanJob: Job? = null
    private var dialogueConfig: TtsDialogueConfig = TtsDialogueConfig()
    private val inFlightDialogueHashes = mutableSetOf<String>()
    private val autoCastScannedBooks = mutableSetOf<String>()
    private var pausedByAudioFocus = false
    private var isPreviewing = false
    private var playbackGeneration = 0L
    private var pausedCharOffset = 0
    private var pausedSentenceIndex = -1

    init {
        TtsServiceRegistry.attach(this)
    }

    private fun activeEngine(type: TtsEngineType = _state.value.engineType): SpeechSynthesisEngine =
        when (type) {
            TtsEngineType.SHERPA_ONNX -> offlineEngine
            TtsEngineType.GEMINI_TTS -> geminiEngine ?: androidEngine
            TtsEngineType.OPENAI_COMPATIBLE -> openAiEngine ?: androidEngine
            TtsEngineType.ANDROID_TTS -> androidEngine
        }

    fun onCloudStatusNotice(notice: String?) {
        scope.launch {
            _state.update {
                it.copy(
                    statusNotice = notice,
                    cloudAudioCacheBytes = cloudAudioCache?.totalSizeBytes() ?: it.cloudAudioCacheBytes,
                )
            }
        }
    }

    fun onCloudQuotaExhaustedFallback(reason: String): Boolean {
        if (sentences.isEmpty() || isPreviewing) return false
        val hasOfflinePack = packManager?.catalog()?.any { it.isInstalled } == true
        val fallbackType = if (hasOfflinePack) TtsEngineType.SHERPA_ONNX else TtsEngineType.ANDROID_TTS
        scope.launch {
            val resumeIndex = _state.value.sentenceIndex.coerceIn(0, sentences.lastIndex)
            activeEngine().stop()
            _state.update {
                it.copy(
                    engineType = fallbackType,
                    availableVoices = activeEngine(fallbackType).availableVoices(),
                    selectedVoiceId = null,
                    statusNotice = "Cloud quota reached · switched to local TTS",
                    errorMessage = null,
                )
            }
            speakIndex(resumeIndex)
        }
        return true
    }

    override suspend fun loadAndPlay(
        bookId: BookId,
        load: suspend () -> Pair<List<TtsSentence>, Int>?,
    ) {
        val (queue, index) =
            coroutineScope {
                pendingLoad?.cancel()
                val request = coroutineContext.job
                pendingLoad = request
                try {
                    val result = load()
                    ensureActive()
                    result
                } finally {
                    if (pendingLoad === request) pendingLoad = null
                }
            } ?: return
        loadSentences(bookId, queue, index)
        play()
    }

    override fun loadSentences(
        bookId: BookId,
        sentences: List<TtsSentence>,
        startIndex: Int,
    ) {
        stop()
        this.sentences = sentences
        val clamped = if (sentences.isEmpty()) 0 else startIndex.coerceIn(0, sentences.lastIndex)
        val savedCast = dialogueStore?.getCast(bookId).orEmpty()
        _state.update {
            it.copy(
                bookId = bookId,
                playbackState = TtsPlaybackState.IDLE,
                availableVoices = activeEngine().availableVoices(),
                voicePacks = packManager?.catalog().orEmpty(),
                currentSentence = sentences.getOrNull(clamped),
                activeWordStart = null,
                activeWordEnd = null,
                sentenceIndex = clamped,
                totalSentences = sentences.size,
                bookCast = savedCast,
                isScanningCast = false,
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
        val resumeOffset = if (pausedSentenceIndex == index) pausedCharOffset else 0
        speakIndex(index, startCharOffset = resumeOffset)
    }

    override fun pause() {
        pendingLoad?.cancel()
        playbackGeneration++
        rateRestartJob?.cancel()
        rateRestartJob = null
        val curIndex = _state.value.sentenceIndex
        val liveOffset = activeEngine().currentCharOffset()
        if (liveOffset > 0) {
            pausedCharOffset = liveOffset
            pausedSentenceIndex = curIndex
        } else if (pausedSentenceIndex != curIndex) {
            pausedCharOffset = 0
            pausedSentenceIndex = curIndex
        }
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
        pendingLoad?.cancel()
        playbackGeneration++
        rateRestartJob?.cancel()
        rateRestartJob = null
        dialoguePrefetchJob?.cancel()
        dialoguePrefetchJob = null
        castScanJob?.cancel()
        castScanJob = null
        inFlightDialogueHashes.clear()
        isPreviewing = false
        pausedCharOffset = 0
        pausedSentenceIndex = -1
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sentences = emptyList()
        androidEngine.setOnRangeStartListener(null)
        androidEngine.stop()
        offlineEngine.stop()
        geminiEngine?.stop()
        openAiEngine?.stop()
        onAudioFocusRequest(false)
        onServiceStateChanged(false)
        _state.update {
            it.copy(
                playbackState = TtsPlaybackState.IDLE,
                currentSentence = null,
                activeWordStart = null,
                activeWordEnd = null,
                sentenceIndex = 0,
                totalSentences = 0,
                activeSpeakerLabel = null,
                isScanningCast = false,
                sleepTimerRemainingMinutes = null,
                errorMessage = null,
            )
        }
    }

    override fun skipNext() {
        pendingLoad?.cancel()
        if (sentences.isEmpty()) return
        val next = (_state.value.sentenceIndex + 1).coerceAtMost(sentences.lastIndex)
        val wasPlaying = _state.value.playbackState == TtsPlaybackState.PLAYING
        pausedCharOffset = 0
        pausedSentenceIndex = -1
        activeEngine().stop()
        _state.update {
            it.copy(
                sentenceIndex = next,
                currentSentence = sentences[next],
                activeWordStart = null,
                activeWordEnd = null,
            )
        }
        if (wasPlaying) speakIndex(next)
    }

    override fun skipPrevious() {
        pendingLoad?.cancel()
        if (sentences.isEmpty()) return
        val prev = (_state.value.sentenceIndex - 1).coerceAtLeast(0)
        val wasPlaying = _state.value.playbackState == TtsPlaybackState.PLAYING
        pausedCharOffset = 0
        pausedSentenceIndex = -1
        activeEngine().stop()
        _state.update {
            it.copy(
                sentenceIndex = prev,
                currentSentence = sentences[prev],
                activeWordStart = null,
                activeWordEnd = null,
            )
        }
        if (wasPlaying) speakIndex(prev)
    }

    override fun jumpToSentence(index: Int) {
        pendingLoad?.cancel()
        if (sentences.isEmpty()) return
        val clamped = index.coerceIn(0, sentences.lastIndex)
        pausedCharOffset = 0
        pausedSentenceIndex = -1
        activeEngine().stop()
        pausedByAudioFocus = false
        onAudioFocusRequest(true)
        onServiceStateChanged(true)
        _state.update {
            it.copy(
                sentenceIndex = clamped,
                currentSentence = sentences[clamped],
                activeWordStart = null,
                activeWordEnd = null,
            )
        }
        speakIndex(clamped)
    }

    override fun jumpToTextMatch(
        lineIndex: Int?,
        href: String?,
        sentenceText: String,
    ): Boolean {
        if (sentences.isEmpty()) return false
        val query = normalizeSpeechMatch(sentenceText)
        val candidateIndices =
            when {
                lineIndex != null -> {
                    val targetHref = "line:$lineIndex"
                    sentences.indices.filter { sentences[it].locator.href == targetHref }
                }
                !href.isNullOrBlank() -> {
                    sentences.speechChapterIndices(href, allowRelative = false) { it.locator.href }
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
            } else if (hasExplicitAnchor) {
                // A partial queue can omit the exact sentence even within a matching chapter or line.
                pool.firstOrNull { normalizeSpeechMatch(sentences[it].text) == query }
            } else {
                pool.firstOrNull { normalizeSpeechMatch(sentences[it].text) == query }
                    ?: pool.firstOrNull {
                        val norm = normalizeSpeechMatch(sentences[it].text)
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

    override fun setDialogueConfig(config: TtsDialogueConfig) {
        val previous = dialogueConfig
        dialogueConfig = config
        if (!config.enabled) {
            dialoguePrefetchJob?.cancel()
            dialoguePrefetchJob = null
            castScanJob?.cancel()
            castScanJob = null
            inFlightDialogueHashes.clear()
            _state.update { it.copy(activeSpeakerLabel = null, isScanningCast = false) }
        } else if ((!previous.enabled || previous.backend != config.backend || previous.modelId != config.modelId) &&
            sentences.isNotEmpty() &&
            (_state.value.playbackState == TtsPlaybackState.PLAYING || _state.value.playbackState == TtsPlaybackState.BUFFERING)
        ) {
            scheduleAutoCastIfNeeded()
            scheduleDialoguePrefetch(_state.value.sentenceIndex)
        }
    }

    override fun clearBookDialogueCache(bookId: BookId?) {
        val store = dialogueStore ?: return
        inFlightDialogueHashes.clear()
        if (bookId != null) {
            autoCastScannedBooks.remove(bookId.value)
            store.clearBook(bookId)
            if (_state.value.bookId == bookId) {
                _state.update { it.copy(bookCast = emptyList(), isScanningCast = false) }
            }
        } else {
            autoCastScannedBooks.clear()
            store.clearAll()
            _state.update { it.copy(bookCast = emptyList(), isScanningCast = false) }
        }
    }

    override fun getBookCast(bookId: BookId): List<BookCharacterVoice> = dialogueStore?.getCast(bookId).orEmpty()

    override fun updateBookCharacter(
        bookId: BookId,
        character: BookCharacterVoice,
    ) {
        val store = dialogueStore ?: return
        val updated = store.updateCharacter(bookId, character)
        if (_state.value.bookId == bookId) {
            _state.update { it.copy(bookCast = updated) }
        }
    }

    override fun removeBookCharacter(
        bookId: BookId,
        canonicalName: String,
    ) {
        val store = dialogueStore ?: return
        val updated = store.removeCharacter(bookId, canonicalName)
        if (_state.value.bookId == bookId) {
            _state.update { it.copy(bookCast = updated) }
        }
    }

    override fun rescanBookCast() {
        scheduleAutoCastIfNeeded(force = true)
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
            prepareTextForSpeech(text, current.stripQuotesAndSymbols).ifBlank { text }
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
        val targetEngine = activeEngine(engineType)
        _state.update {
            it.copy(
                engineType = engineType,
                playbackState = if (wasPlaying && sentences.isEmpty()) TtsPlaybackState.IDLE else it.playbackState,
                availableVoices = targetEngine.availableVoices(),
                selectedVoiceId = null,
                statusNotice = null,
                errorMessage = null,
                cloudAudioCacheBytes = cloudAudioCache?.totalSizeBytes() ?: it.cloudAudioCacheBytes,
            )
        }
        if (wasPlaying && sentences.isNotEmpty()) play()
    }

    override fun setCloudConfig(config: TtsCloudConfig) {
        (geminiEngine as? GeminiTtsEngine)?.updateConfig(config)
        (openAiEngine as? OpenAiCompatibleTtsEngine)?.updateConfig(config)
        val currentType = _state.value.engineType
        if (currentType == TtsEngineType.GEMINI_TTS || currentType == TtsEngineType.OPENAI_COMPATIBLE) {
            val voices = activeEngine(currentType).availableVoices()
            _state.update { cur ->
                cur.copy(
                    availableVoices = voices,
                    cloudAudioCacheBytes = cloudAudioCache?.totalSizeBytes() ?: cur.cloudAudioCacheBytes,
                    errorMessage = if (activeEngine(currentType).isReady()) null else cur.errorMessage,
                )
            }
        }
    }

    override fun clearCloudAudioCache() {
        cloudAudioCache?.clear()
        _state.update { it.copy(cloudAudioCacheBytes = 0L) }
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
        _state.update { it.copy(downloadingPackId = packId, downloadingPackProgress = 0f, errorMessage = null) }
        val result =
            manager.installPackWithProgress(packId) { progress ->
                _state.update {
                    if (it.downloadingPackId == packId) it.copy(downloadingPackProgress = progress) else it
                }
            }
        _state.update {
            it.copy(
                downloadingPackId = null,
                downloadingPackProgress = null,
                voicePacks = manager.catalog(),
                availableVoices = activeEngine().availableVoices(),
                errorMessage = result.exceptionOrNull()?.message ?: it.errorMessage,
            )
        }
        return result
    }

    override suspend fun removeVoicePack(packId: String) {
        val manager = packManager ?: return
        manager.removePack(packId)
        _state.update {
            val clearSelection =
                it.selectedVoiceId == packId || it.selectedVoiceId?.startsWith("$packId#") == true
            it.copy(
                voicePacks = manager.catalog(),
                availableVoices = activeEngine().availableVoices(),
                selectedVoiceId = if (clearSelection) null else it.selectedVoiceId,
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
        val config = dialogueConfig
        if (config.enabled) {
            scheduleAutoCastIfNeeded()
            scheduleDialoguePrefetch(index)
        }
        val bookId = current.bookId
        if (config.enabled && startCharOffset == 0 && bookId != null && dialogueStore != null) {
            val segments = DialogueSegmenter.splitIntoSegments(sentence.text)
            if (segments.any { it.isQuote }) {
                val hash = DialogueSegmenter.sentenceHash(sentence.text)
                val cached = dialogueStore.getCachedAttributions(bookId, hash)
                if (!cached.isNullOrEmpty()) {
                    val gen = ++playbackGeneration
                    speakDialogueSegment(
                        sentenceIndex = index,
                        sentence = sentence,
                        segments = segments,
                        segmentIdx = 0,
                        attributions = cached,
                        gen = gen,
                    )
                    return
                }
            }
        }
        val engine = activeEngine()
        val batchBudget = if (!config.enabled && startCharOffset == 0) engine.maxBatchChars() else 0
        val batch = if (batchBudget > 0) buildBatchedChunk(index, batchBudget, current.stripQuotesAndSymbols) else null
        val spokenText = batch?.text ?: prepareTextForSpeech(sentence.text, current.stripQuotesAndSymbols)
        val nextIndexAfterThis = (batch?.endIndex ?: index) + 1
        if (spokenText.isBlank()) {
            if (nextIndexAfterThis < sentences.size) {
                speakIndex(nextIndexAfterThis)
            } else {
                stop()
            }
            return
        }
        val safeOffset =
            if (batch == null && startCharOffset in 1 until spokenText.length) {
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
        val isCloudEngine =
            current.engineType == TtsEngineType.GEMINI_TTS || current.engineType == TtsEngineType.OPENAI_COMPATIBLE
        val initialState =
            if (!isCloudEngine && engine.isReady()) TtsPlaybackState.PLAYING else TtsPlaybackState.BUFFERING
        pausedCharOffset = safeOffset
        pausedSentenceIndex = index
        val isSingleSentence = batch == null
        _state.update {
            it.copy(
                playbackState = initialState,
                sentenceIndex = index,
                currentSentence = sentence,
                activeWordStart = if (isSingleSentence && safeOffset > 0) safeOffset else null,
                activeWordEnd = null,
                activeSpeakerLabel = null,
                errorMessage = null,
            )
        }
        engine.setOnRangeStartListener(
            if (isSingleSentence) {
                { start, end ->
                    scope.launch {
                        if (gen != playbackGeneration) return@launch
                        val clampedStart = start.coerceAtLeast(0)
                        val clampedEnd = end.coerceAtLeast(clampedStart)
                        pausedCharOffset = clampedStart
                        pausedSentenceIndex = index
                        _state.update {
                            if (it.sentenceIndex == index) {
                                it.copy(
                                    activeWordStart = clampedStart,
                                    activeWordEnd = if (clampedEnd > clampedStart) clampedEnd else null,
                                )
                            } else {
                                it
                            }
                        }
                    }
                }
            } else {
                null
            },
        )
        engine.speak(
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
                        it.copy(
                            playbackState =
                                if (it.playbackState == TtsPlaybackState.BUFFERING) {
                                    TtsPlaybackState.PLAYING
                                } else {
                                    it.playbackState
                                },
                            cloudAudioCacheBytes = cloudAudioCache?.totalSizeBytes() ?: it.cloudAudioCacheBytes,
                        )
                    }
                }
            },
            onFinished = {
                scope.launch {
                    if (gen != playbackGeneration) return@launch
                    if (_state.value.playbackState == TtsPlaybackState.PLAYING ||
                        _state.value.playbackState == TtsPlaybackState.BUFFERING
                    ) {
                        if (nextIndexAfterThis < sentences.size) {
                            speakIndex(nextIndexAfterThis)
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
        prefetchNextAudio(nextIndexAfterThis)
    }

    private fun speakDialogueSegment(
        sentenceIndex: Int,
        sentence: TtsSentence,
        segments: List<DialogueSegment>,
        segmentIdx: Int,
        attributions: List<CachedQuoteAttribution>,
        gen: Long,
    ) {
        if (gen != playbackGeneration) return
        val segment = segments.getOrNull(segmentIdx)
        if (segment == null) {
            val next = sentenceIndex + 1
            if (next < sentences.size) speakIndex(next) else stop()
            return
        }
        val current = _state.value
        val config = dialogueConfig
        val spokenText = prepareTextForSpeech(segment.text, current.stripQuotesAndSymbols)
        if (spokenText.isBlank()) {
            speakDialogueSegment(sentenceIndex, sentence, segments, segmentIdx + 1, attributions, gen)
            return
        }
        val attr = if (segment.isQuote) attributions.firstOrNull { it.quoteIndex == segment.quoteIndex } else null
        val bookId = current.bookId
        val character =
            if (attr != null && bookId != null && attr.speakerName.isNotBlank()) {
                dialogueStore?.lookupCharacter(bookId, attr.speakerName)
            } else {
                null
            }
        val resolvedVoiceId =
            resolveVoiceForAttribution(
                attr = attr,
                characterVoiceId = character?.assignedVoiceId,
                config = config,
                current = current,
            )
        val (effectiveRate, baseTonePitch) =
            DialogueSegmenter.applyTone(
                baseRate = current.speechRate,
                basePitch = current.pitch,
                tone = attr?.tone ?: DialogueTone.NEUTRAL,
                toneModulationEnabled = config.toneModulationEnabled && attr != null,
            )
        val effectivePitch =
            (baseTonePitch + (character?.pitchBias ?: 0f))
                .coerceIn(TtsUiState.MIN_PITCH, TtsUiState.MAX_PITCH)
        val speakerLabel = attr?.speakerName?.takeIf { it.isNotBlank() }
        val initialState = if (activeEngine().isReady()) TtsPlaybackState.PLAYING else TtsPlaybackState.BUFFERING
        _state.update {
            it.copy(
                playbackState = initialState,
                sentenceIndex = sentenceIndex,
                currentSentence = sentence,
                activeSpeakerLabel = speakerLabel,
                errorMessage = null,
            )
        }
        activeEngine().speak(
            sentence = sentence.copy(text = spokenText, startOffset = 0),
            voiceId = resolvedVoiceId,
            languageTag = current.selectedLanguageTag,
            multilingualMode = current.multilingualMode,
            rate = effectiveRate,
            pitch = effectivePitch,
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
                        if (segmentIdx + 1 < segments.size) {
                            speakDialogueSegment(sentenceIndex, sentence, segments, segmentIdx + 1, attributions, gen)
                        } else {
                            val next = sentenceIndex + 1
                            if (next < sentences.size) {
                                speakIndex(next)
                            } else {
                                stop()
                            }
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
        prefetchNextDialogueSegment(
            sentenceIndex = sentenceIndex,
            sentence = sentence,
            segments = segments,
            nextSegmentIdx = segmentIdx + 1,
            attributions = attributions,
        )
    }

    private fun scheduleDialoguePrefetch(fromIndex: Int) {
        val advisor = dialogueAdvisor ?: return
        val store = dialogueStore ?: return
        val config = dialogueConfig
        if (!config.enabled || config.backend == LocalAiBackend.OFF) return
        val bookId = _state.value.bookId ?: return
        if (dialoguePrefetchJob?.isActive == true) return

        val endIndex = minOf(sentences.lastIndex, fromIndex + DIALOGUE_LOOKAHEAD_WINDOW - 1)
        if (fromIndex > endIndex) return

        val contextStart = maxOf(0, fromIndex - DIALOGUE_CONTEXT_PREFIX)
        val itemsToAnalyze = mutableListOf<DialogueBatchItem>()
        val targetHashes = mutableListOf<String>()
        var quoteCounter = 1

        for (i in contextStart..endIndex) {
            val text = sentences[i].text
            val segments = DialogueSegmenter.splitIntoSegments(text)
            val hash = DialogueSegmenter.sentenceHash(text)
            val isTarget = i >= fromIndex
            val quoteSegments = segments.filter { it.isQuote }
            val needsAnalysis =
                isTarget &&
                    quoteSegments.isNotEmpty() &&
                    store.getCachedAttributions(bookId, hash) == null &&
                    hash !in inFlightDialogueHashes
            if (needsAnalysis) {
                val quotes =
                    quoteSegments.map { seg ->
                        DialogueBatchQuote(
                            quoteId = "Q${quoteCounter++}",
                            quoteIndex = seg.quoteIndex,
                            text = seg.text,
                        )
                    }
                itemsToAnalyze += DialogueBatchItem(sentenceHash = hash, text = text, quotes = quotes)
                targetHashes += hash
            } else if ((i in contextStart..endIndex && itemsToAnalyze.isNotEmpty()) || i < fromIndex) {
                itemsToAnalyze += DialogueBatchItem(sentenceHash = hash, text = text, quotes = emptyList())
            }
        }
        if (targetHashes.isEmpty()) return

        inFlightDialogueHashes.addAll(targetHashes)
        val knownCast = store.knownCast(bookId)
        dialoguePrefetchJob =
            scope.launch {
                try {
                    val result =
                        withContext(Dispatchers.IO) {
                            advisor.analyzeDialogueBatch(
                                items = itemsToAnalyze,
                                knownCast = knownCast,
                                backendOverride = config.backend,
                                modelIdOverride = config.modelId,
                            )
                        }
                    if (result.success && result.attributions.isNotEmpty()) {
                        val updatedCast =
                            withContext(Dispatchers.IO) {
                                store.recordBatchResults(
                                    bookId = bookId,
                                    items = itemsToAnalyze.filter { it.quotes.isNotEmpty() },
                                    attributions = result.attributions,
                                )
                                store.getCast(bookId)
                            }
                        _state.update { if (it.bookId == bookId) it.copy(bookCast = updatedCast) else it }
                    }
                } finally {
                    inFlightDialogueHashes.removeAll(targetHashes.toSet())
                }
            }
    }

    private fun resolveVoiceForAttribution(
        attr: CachedQuoteAttribution?,
        characterVoiceId: String?,
        config: TtsDialogueConfig,
        current: TtsUiState,
    ): String? {
        if (attr == null) return current.selectedVoiceId
        val available = current.availableVoices
        if (!characterVoiceId.isNullOrBlank() &&
            (available.isEmpty() || available.any { it.id == characterVoiceId })
        ) {
            return characterVoiceId
        }
        val slotVoice = config.voiceIdFor(attr.slot)
        return if (slotVoice != null && (available.isEmpty() || available.any { it.id == slotVoice })) {
            slotVoice
        } else {
            current.selectedVoiceId
        }
    }

    private fun prefetchNextAudio(nextIndex: Int) {
        val nextSentence = sentences.getOrNull(nextIndex) ?: return
        val current = _state.value
        val config = dialogueConfig
        val bookId = current.bookId
        if (config.enabled && bookId != null && dialogueStore != null) {
            val segments = DialogueSegmenter.splitIntoSegments(nextSentence.text)
            if (segments.any { it.isQuote }) {
                val hash = DialogueSegmenter.sentenceHash(nextSentence.text)
                val cached = dialogueStore.getCachedAttributions(bookId, hash)
                if (!cached.isNullOrEmpty()) {
                    prefetchNextDialogueSegment(
                        sentenceIndex = nextIndex,
                        sentence = nextSentence,
                        segments = segments,
                        nextSegmentIdx = 0,
                        attributions = cached,
                    )
                    return
                }
            }
        }
        val engine = activeEngine()
        val batchBudget = if (!config.enabled) engine.maxBatchChars() else 0
        val spokenText =
            if (batchBudget > 0) {
                buildBatchedChunk(nextIndex, batchBudget, current.stripQuotesAndSymbols).text
            } else {
                prepareTextForSpeech(nextSentence.text, current.stripQuotesAndSymbols)
            }
        if (spokenText.isBlank()) return
        engine.prefetch(
            sentence = nextSentence.copy(text = spokenText, startOffset = 0),
            voiceId = current.selectedVoiceId,
            rate = current.speechRate,
            pitch = current.pitch,
        )
    }

    private fun prefetchNextDialogueSegment(
        sentenceIndex: Int,
        sentence: TtsSentence,
        segments: List<DialogueSegment>,
        nextSegmentIdx: Int,
        attributions: List<CachedQuoteAttribution>,
    ) {
        val current = _state.value
        val config = dialogueConfig
        var idx = nextSegmentIdx
        while (idx < segments.size) {
            val seg = segments[idx]
            val spokenText = prepareTextForSpeech(seg.text, current.stripQuotesAndSymbols)
            if (spokenText.isNotBlank()) {
                val attr = if (seg.isQuote) attributions.firstOrNull { it.quoteIndex == seg.quoteIndex } else null
                val bookId = current.bookId
                val character =
                    if (attr != null && bookId != null && attr.speakerName.isNotBlank()) {
                        dialogueStore?.lookupCharacter(bookId, attr.speakerName)
                    } else {
                        null
                    }
                val resolvedVoiceId =
                    resolveVoiceForAttribution(
                        attr = attr,
                        characterVoiceId = character?.assignedVoiceId,
                        config = config,
                        current = current,
                    )
                val (effectiveRate, baseTonePitch) =
                    DialogueSegmenter.applyTone(
                        baseRate = current.speechRate,
                        basePitch = current.pitch,
                        tone = attr?.tone ?: DialogueTone.NEUTRAL,
                        toneModulationEnabled = config.toneModulationEnabled && attr != null,
                    )
                val effectivePitch =
                    (baseTonePitch + (character?.pitchBias ?: 0f))
                        .coerceIn(TtsUiState.MIN_PITCH, TtsUiState.MAX_PITCH)
                activeEngine().prefetch(
                    sentence = sentence.copy(text = spokenText, startOffset = 0),
                    voiceId = resolvedVoiceId,
                    rate = effectiveRate,
                    pitch = effectivePitch,
                )
                return
            }
            idx++
        }
        prefetchNextAudio(sentenceIndex + 1)
    }

    private fun scheduleAutoCastIfNeeded(force: Boolean = false) {
        val advisor = dialogueAdvisor ?: return
        val store = dialogueStore ?: return
        val config = dialogueConfig
        if (!config.enabled || config.backend == LocalAiBackend.OFF) return
        val bookId = _state.value.bookId ?: return
        if (force) {
            castScanJob?.cancel()
            castScanJob = null
            autoCastScannedBooks.remove(bookId.value)
        } else {
            if (castScanJob?.isActive == true) return
            if (bookId.value in autoCastScannedBooks) return
            val existing = store.getCast(bookId)
            if (existing.isNotEmpty()) {
                autoCastScannedBooks += bookId.value
                _state.update { if (it.bookId == bookId) it.copy(bookCast = existing) else it }
                return
            }
        }
        val snapshotSentences = sentences.toList()
        if (snapshotSentences.isEmpty()) return
        val fallbackLang = _state.value.selectedLanguageTag
        val availableVoices = _state.value.availableVoices
        val narratorVoiceId = _state.value.selectedVoiceId
        autoCastScannedBooks += bookId.value
        _state.update { if (it.bookId == bookId) it.copy(isScanningCast = true) else it }
        castScanJob =
            scope.launch(Dispatchers.IO) {
                try {
                    runCatching {
                        val evidence =
                            BookCastHarvester.harvestCastEvidence(
                                sentences = snapshotSentences,
                                fallbackLanguageTag = fallbackLang,
                            )
                        if (evidence.dialogueSnippets.isEmpty() && evidence.candidates.isEmpty()) return@runCatching
                        val provisionalProfiles = BookCastHarvester.inferProvisionalCastProfiles(evidence)
                        if (provisionalProfiles.isNotEmpty()) {
                            val provisionalMatched =
                                BookCastHarvester.matchVoicesForCast(
                                    profiles = provisionalProfiles,
                                    availableVoices = availableVoices,
                                    preferredLanguageTag = evidence.languageHint,
                                    narratorVoiceId = narratorVoiceId,
                                    existingCast = store.getCastMap(bookId),
                                )
                            if (provisionalMatched.isNotEmpty()) {
                                store.mergeCastProfiles(bookId, provisionalMatched)
                                val provisionalCast = store.getCast(bookId)
                                _state.update {
                                    if (it.bookId == bookId) it.copy(bookCast = provisionalCast) else it
                                }
                            }
                        }
                        val result =
                            advisor.profileBookCast(
                                dialogueSnippets = evidence.dialogueSnippets,
                                candidates = evidence.candidates,
                                languageHint = evidence.languageHint,
                                backendOverride = config.backend,
                                modelIdOverride = config.modelId,
                            )
                        if (result.success && result.profiles.isNotEmpty()) {
                            val matched =
                                BookCastHarvester.matchVoicesForCast(
                                    profiles = result.profiles,
                                    availableVoices = availableVoices,
                                    preferredLanguageTag = evidence.languageHint,
                                    narratorVoiceId = narratorVoiceId,
                                    existingCast = store.getCastMap(bookId),
                                )
                            store.mergeCastProfiles(bookId, matched)
                        }
                    }
                } finally {
                    val latestCast = store.getCast(bookId)
                    _state.update {
                        if (it.bookId == bookId) {
                            it.copy(bookCast = latestCast, isScanningCast = false)
                        } else {
                            it.copy(isScanningCast = false)
                        }
                    }
                }
            }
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

    private data class BatchedChunk(
        val endIndex: Int,
        val text: String,
    )

    private fun buildBatchedChunk(
        startIndex: Int,
        maxChars: Int,
        stripQuotesAndSymbols: Boolean,
    ): BatchedChunk {
        val first = sentences[startIndex]
        val chapterHref = first.locator.href.substringBefore('#')
        val builder = StringBuilder()
        var lastIndex = startIndex
        var count = 0
        var i = startIndex
        while (i < sentences.size && count < MAX_BATCH_SENTENCES) {
            val candidate = sentences[i]
            val candidateChapter = candidate.locator.href.substringBefore('#')
            if (i > startIndex && chapterHref.isNotBlank() && candidateChapter != chapterHref) {
                break
            }
            val cleaned = prepareTextForSpeech(candidate.text, stripQuotesAndSymbols).trim()
            if (cleaned.isNotEmpty()) {
                val separatorLen = if (builder.isEmpty()) 0 else 1
                if (builder.isNotEmpty() && builder.length + separatorLen + cleaned.length > maxChars) {
                    break
                }
                if (builder.isNotEmpty()) builder.append(' ')
                builder.append(cleaned)
            }
            lastIndex = i
            count++
            i++
        }
        return BatchedChunk(endIndex = lastIndex, text = builder.toString())
    }

    private fun prepareTextForSpeech(
        text: String,
        stripQuotesAndSymbols: Boolean,
    ): String =
        if (stripQuotesAndSymbols) {
            TtsTextSanitizer.sanitizeForSpeech(text)
        } else {
            TtsTextSanitizer.normalizePunctuationForSpeech(text)
        }

    companion object {
        private const val MINUTE_MS = 60_000L
        private const val PREVIEW_UTTERANCE_INDEX = -1
        private const val RATE_CHANGE_EPSILON = 0.005f
        private const val RATE_RESTART_DEBOUNCE_MS = 120L
        private const val DIALOGUE_LOOKAHEAD_WINDOW = 12
        private const val DIALOGUE_CONTEXT_PREFIX = 2
        private const val MAX_BATCH_SENTENCES = 16
    }
}
