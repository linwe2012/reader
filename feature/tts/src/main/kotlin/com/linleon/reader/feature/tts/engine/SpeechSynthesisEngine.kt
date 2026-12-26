package com.linleon.reader.feature.tts.engine

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.linleon.reader.model.TtsAndroidEngineInfo
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoicePack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** Swappable speech synthesis backend contract. */
interface SpeechSynthesisEngine {
    val engineType: TtsEngineType

    fun availableVoices(): List<TtsVoice>

    fun availableAndroidEngines(): List<TtsAndroidEngineInfo> = emptyList()

    fun selectedAndroidEnginePackage(): String? = null

    fun selectAndroidEngine(packageName: String?) = Unit

    fun isReady(): Boolean = true

    fun lastInitError(): String? = null

    /** Returns the engine's current character offset within the active sentence (API 26+ on Android TTS). */
    fun currentCharOffset(): Int = 0

    fun speak(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    )

    fun speak(
        sentence: TtsSentence,
        voiceId: String?,
        languageTag: String,
        multilingualMode: Boolean,
        rate: Float,
        pitch: Float,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
        onStarted: () -> Unit = {},
    ) = speak(sentence, voiceId, rate, pitch, onFinished, onError)

    fun stop()

    fun release()
}

/** Synthesized mono float PCM audio returned by an offline neural TTS runtime. */
data class SynthesizedAudio(
    val samples: FloatArray,
    val sampleRate: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SynthesizedAudio) return false
        return sampleRate == other.sampleRate && samples.contentEquals(other.samples)
    }

    override fun hashCode(): Int = 31 * samples.contentHashCode() + sampleRate
}

/** Abstraction over the Sherpa-ONNX JNI runtime so synthesis is real on-device and testable in JVM tests. */
interface SherpaOnnxRuntime {
    fun isAvailable(): Boolean

    fun synthesize(
        pack: TtsVoicePack,
        text: String,
        speed: Float,
    ): SynthesizedAudio

    fun release()
}

/** Abstraction over PCM playback (`AudioTrack` on Android, mockable in JVM tests). */
interface PcmAudioPlayer {
    fun play(
        audio: SynthesizedAudio,
        isCancelled: () -> Boolean,
    )

    fun stop()
}

/** Android `AudioTrack` player streaming mono `ENCODING_PCM_FLOAT` neural TTS samples. */
class AndroidAudioTrackPcmPlayer : PcmAudioPlayer {
    @Volatile
    private var activeTrack: AudioTrack? = null

    override fun play(
        audio: SynthesizedAudio,
        isCancelled: () -> Boolean,
    ) {
        if (audio.samples.isEmpty() || audio.sampleRate <= 0 || isCancelled()) return
        val minBuf =
            AudioTrack
                .getMinBufferSize(
                    audio.sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_FLOAT,
                ).coerceAtLeast(PCM_CHUNK_SAMPLES * FLOAT_BYTES)

        val track =
            AudioTrack
                .Builder()
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                ).setAudioFormat(
                    AudioFormat
                        .Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(audio.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                ).setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

        activeTrack = track
        try {
            track.play()
            var offset = 0
            while (offset < audio.samples.size && !isCancelled()) {
                val count = (audio.samples.size - offset).coerceAtMost(PCM_CHUNK_SAMPLES)
                val written = track.write(audio.samples, offset, count, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
            if (!isCancelled()) {
                runCatching { track.stop() }
            }
        } finally {
            activeTrack = null
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.release() }
        }
    }

    override fun stop() {
        val track = activeTrack ?: return
        runCatching { track.pause() }
        runCatching { track.flush() }
    }

    companion object {
        private const val PCM_CHUNK_SAMPLES = 2048
        private const val FLOAT_BYTES = 4
    }
}

/**
 * Stub adapter for optional offline neural TTS when the native Sherpa-ONNX runtime is not bundled.
 * Base builds use system Android TextToSpeech to keep APK size small.
 */
class NativeSherpaOnnxRuntime : SherpaOnnxRuntime {
    override fun isAvailable(): Boolean = false

    override fun synthesize(
        pack: TtsVoicePack,
        text: String,
        speed: Float,
    ): SynthesizedAudio = error("Sherpa-ONNX native runtime is not bundled in this build; use system Android TTS.")

    override fun release() = Unit
}

/** System Android TextToSpeech backend with automatic engine fallback and lazy init queue. */
class AndroidTtsEngine(
    context: Context,
    private val onVoicesReady: () -> Unit = {},
) : SpeechSynthesisEngine {
    override val engineType: TtsEngineType = TtsEngineType.ANDROID_TTS

    private val appCtx: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bindGeneration = AtomicLong(0L)
    private val utteranceSeq = AtomicLong(0L)

    @Volatile
    private var ready = false

    @Volatile
    private var initFailed = false

    @Volatile
    private var lastInitErrorMessage: String? = null

    @Volatile
    private var binding = false

    @Volatile
    private var preferredEnginePackage: String? = null

    @Volatile
    private var activeEnginePackage: String? = null

    @Volatile
    private var pendingSpeak: (() -> Unit)? = null

    @Volatile
    private var currentRequest: SpeakRequest? = null

    @Volatile
    private var activeCallback: (() -> Unit)? = null

    @Volatile
    private var activeStartedCallback: (() -> Unit)? = null

    @Volatile
    private var activeErrorCallback: ((String) -> Unit)? = null

    @Volatile
    private var expectedUtteranceId: String? = null

    @Volatile
    private var currentBaseCharOffset: Int = 0

    @Volatile
    private var lastRangeStart: Int = 0

    @Volatile
    private var hasRangeProgress: Boolean = false

    private var bindTimeoutRunnable: Runnable? = null
    private var utteranceTimeoutRunnable: Runnable? = null

    private var tts: TextToSpeech? = null

    private data class SpeakRequest(
        val sentence: TtsSentence,
        val voiceId: String?,
        val languageTag: String,
        val multilingualMode: Boolean,
        val rate: Float,
        val pitch: Float,
        val triedDefaultVoice: Boolean = false,
        val triedEngines: Set<String> = emptySet(),
    )

    init {
        startBindSequence()
    }

    override fun isReady(): Boolean = ready

    override fun lastInitError(): String? = lastInitErrorMessage

    override fun currentCharOffset(): Int = if (hasRangeProgress) (currentBaseCharOffset + lastRangeStart).coerceAtLeast(0) else 0

    override fun availableAndroidEngines(): List<TtsAndroidEngineInfo> = discoverInstalledEngines()

    override fun selectedAndroidEnginePackage(): String? = preferredEnginePackage

    override fun selectAndroidEngine(packageName: String?) {
        val target = packageName?.takeIf { it.isNotBlank() }
        if (target == preferredEnginePackage && (ready || binding) && !initFailed) {
            if (ready) onVoicesReady()
            return
        }
        preferredEnginePackage = target
        stop()
        binding = false
        startBindSequence()
    }

    private fun startBindSequence() {
        if (binding) return
        binding = true
        ready = false
        initFailed = false
        lastInitErrorMessage = null
        val fallbacks = discoverInstalledEngines().map { it.packageName }
        val preferred = preferredEnginePackage
        if (preferred != null) {
            bindEngine(enginePackage = preferred, remainingFallbacks = fallbacks.filterNot { it == preferred })
        } else {
            bindEngine(enginePackage = null, remainingFallbacks = fallbacks)
        }
    }

    private fun cancelBindTimeout() {
        bindTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        bindTimeoutRunnable = null
    }

    private fun cancelUtteranceTimeout() {
        utteranceTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        utteranceTimeoutRunnable = null
    }

    private fun failInit(message: String) {
        android.util.Log.w(TAG, "failInit: $message")
        binding = false
        ready = false
        initFailed = true
        lastInitErrorMessage = message
        pendingSpeak = null
        currentRequest = null
        val errCb = activeErrorCallback
        activeCallback = null
        activeStartedCallback = null
        activeErrorCallback = null
        onVoicesReady()
        errCb?.invoke(message)
    }

    private fun handleSpeakFailure(
        generation: Long,
        utteranceId: String?,
        message: String,
    ) {
        if (generation != bindGeneration.get() || utteranceId != expectedUtteranceId) return
        cancelUtteranceTimeout()
        expectedUtteranceId = null
        val req = currentRequest
        if (req != null) {
            if (!req.triedDefaultVoice && !req.voiceId.isNullOrBlank()) {
                android.util.Log.w(TAG, "Speak failed ($message) with voice=${req.voiceId}; retrying with default local voice")
                val retryReq = req.copy(voiceId = null, triedDefaultVoice = true)
                currentRequest = retryReq
                mainHandler.post { speakNow(retryReq) }
                return
            }
            val currentPkg = activeEnginePackage ?: preferredEnginePackage
            val updatedTried = if (currentPkg != null) req.triedEngines + currentPkg else req.triedEngines
            val nextEngines =
                discoverInstalledEngines()
                    .map { it.packageName }
                    .filterNot { it in updatedTried }
            val nextPkg = nextEngines.firstOrNull()
            if (nextPkg != null) {
                android.util.Log.w(TAG, "Speak failed ($message) on engine=$currentPkg; falling back to engine=$nextPkg")
                val fallbackReq =
                    req.copy(
                        voiceId = null,
                        triedDefaultVoice = true,
                        triedEngines = updatedTried,
                    )
                currentRequest = fallbackReq
                pendingSpeak = { speakNow(fallbackReq) }
                preferredEnginePackage = nextPkg
                binding = true
                ready = false
                initFailed = false
                mainHandler.post {
                    bindEngine(enginePackage = nextPkg, remainingFallbacks = nextEngines.drop(1))
                }
                return
            }
        }
        android.util.Log.e(TAG, "Speak failed permanently: $message")
        currentRequest = null
        val errCb = activeErrorCallback
        activeCallback = null
        activeStartedCallback = null
        activeErrorCallback = null
        errCb?.invoke(message)
    }

    private fun scheduleBindTimeout(
        generation: Long,
        remainingFallbacks: List<String>,
    ) {
        cancelBindTimeout()
        val runnable =
            Runnable {
                if (generation != bindGeneration.get() || ready) return@Runnable
                if (remainingFallbacks.isNotEmpty()) {
                    bindEngine(remainingFallbacks.first(), remainingFallbacks.drop(1))
                } else {
                    failInit("Android TextToSpeech engine timed out. Check System TTS settings.")
                }
            }
        bindTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, BIND_TIMEOUT_MS)
    }

    private fun scheduleUtteranceStartTimeout(
        generation: Long,
        utteranceId: String,
    ) {
        cancelUtteranceTimeout()
        val runnable =
            Runnable {
                if (generation != bindGeneration.get() || expectedUtteranceId != utteranceId) return@Runnable
                android.util.Log.w(TAG, "Utterance start timed out: $utteranceId engine=$activeEnginePackage")
                runCatching { tts?.stop() }
                handleSpeakFailure(
                    generation = generation,
                    utteranceId = utteranceId,
                    message = "Speech engine did not start speaking. Check System TTS voice data.",
                )
            }
        utteranceTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, UTTERANCE_START_TIMEOUT_MS)
    }

    private fun discoverInstalledEngines(): List<TtsAndroidEngineInfo> =
        runCatching {
            val pm = appCtx.packageManager
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            val resolved = pm.queryIntentServices(intent, 0)
            resolved
                .mapNotNull { info ->
                    val pkg = info.serviceInfo?.packageName?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val label =
                        runCatching { info.loadLabel(pm).toString().trim() }
                            .getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: pkg
                    TtsAndroidEngineInfo(packageName = pkg, label = label)
                }.distinctBy { it.packageName }
                .sortedWith(
                    compareBy<TtsAndroidEngineInfo> { if (it.packageName == GOOGLE_TTS_PACKAGE) 0 else 1 }
                        .thenBy { it.label.lowercase(Locale.ROOT) },
                )
        }.getOrDefault(emptyList())

    private fun isVoiceInstalled(voice: android.speech.tts.Voice): Boolean {
        val features = voice.features ?: return true
        return TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features
    }

    private fun bindEngine(
        enginePackage: String?,
        remainingFallbacks: List<String>,
    ) {
        val generation = bindGeneration.incrementAndGet()
        cancelBindTimeout()
        runCatching { tts?.shutdown() }
        tts = null
        val listener =
            TextToSpeech.OnInitListener { status ->
                if (generation != bindGeneration.get()) return@OnInitListener
                cancelBindTimeout()
                val resolvedPkg = enginePackage ?: runCatching { tts?.defaultEngine }.getOrNull()
                android.util.Log.i(TAG, "onInit: status=$status target=$enginePackage resolved=$resolvedPkg")
                if (status == TextToSpeech.SUCCESS) {
                    activeEnginePackage = resolvedPkg
                    binding = false
                    ready = true
                    initFailed = false
                    lastInitErrorMessage = null
                    runCatching {
                        tts?.setAudioAttributes(
                            AudioAttributes
                                .Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build(),
                        )
                    }
                    runCatching {
                        val langResult = tts?.setLanguage(Locale.getDefault()) ?: TextToSpeech.LANG_MISSING_DATA
                        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                            tts?.setLanguage(Locale.US)
                        }
                    }
                    val queued = pendingSpeak
                    pendingSpeak = null
                    onVoicesReady()
                    queued?.invoke()
                } else if (remainingFallbacks.isNotEmpty()) {
                    bindEngine(remainingFallbacks.first(), remainingFallbacks.drop(1))
                } else {
                    failInit("No working Android TextToSpeech engine found. Install or enable a TTS engine in System settings.")
                }
            }
        val instanceResult =
            runCatching {
                if (enginePackage == null) {
                    TextToSpeech(appCtx, listener)
                } else {
                    TextToSpeech(appCtx, listener, enginePackage)
                }
            }
        val instance = instanceResult.getOrNull()
        if (instance == null) {
            if (remainingFallbacks.isNotEmpty()) {
                bindEngine(remainingFallbacks.first(), remainingFallbacks.drop(1))
            } else {
                val message =
                    instanceResult.exceptionOrNull()?.message?.let { "Failed to start TextToSpeech: $it" }
                        ?: "No working Android TextToSpeech engine found. Install or enable a TTS engine in System settings."
                failInit(message)
            }
            return
        }
        instance.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (generation != bindGeneration.get() || utteranceId != expectedUtteranceId) return
                    android.util.Log.i(TAG, "onStart: $utteranceId engine=$activeEnginePackage")
                    cancelUtteranceTimeout()
                    activeStartedCallback?.invoke()
                }

                override fun onRangeStart(
                    utteranceId: String?,
                    start: Int,
                    end: Int,
                    frame: Int,
                ) {
                    if (generation != bindGeneration.get() || utteranceId != expectedUtteranceId) return
                    if (start >= 0) {
                        hasRangeProgress = true
                        lastRangeStart = start
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (generation != bindGeneration.get() || utteranceId != expectedUtteranceId) return
                    android.util.Log.i(TAG, "onDone: $utteranceId engine=$activeEnginePackage")
                    cancelUtteranceTimeout()
                    expectedUtteranceId = null
                    currentRequest = null
                    val cb = activeCallback
                    activeCallback = null
                    activeStartedCallback = null
                    activeErrorCallback = null
                    cb?.invoke()
                }

                @Deprecated("Deprecated in Android SDK")
                override fun onError(utteranceId: String?) {
                    android.util.Log.w(TAG, "onError(deprecated): $utteranceId engine=$activeEnginePackage")
                    handleSpeakFailure(generation, utteranceId, "Speech synthesis failed")
                }

                override fun onError(
                    utteranceId: String?,
                    errorCode: Int,
                ) {
                    android.util.Log.w(TAG, "onError: $utteranceId code=$errorCode engine=$activeEnginePackage")
                    handleSpeakFailure(generation, utteranceId, "Speech synthesis error ($errorCode)")
                }
            },
        )
        tts = instance
        scheduleBindTimeout(generation, remainingFallbacks)
    }

    override fun availableVoices(): List<TtsVoice> {
        val engine = tts ?: return emptyList()
        if (!ready) return emptyList()
        return runCatching {
            val allVoices = engine.voices.orEmpty().filter(::isVoiceInstalled)
            val localVoices = allVoices.filter { !it.isNetworkConnectionRequired }
            val usable = localVoices.ifEmpty { allVoices }
            usable
                .map { voice ->
                    TtsVoice(
                        id = voice.name,
                        name = voice.name,
                        locale = voice.locale.toLanguageTag(),
                        engine = TtsEngineType.ANDROID_TTS,
                    )
                }.sortedBy { it.name }
        }.getOrDefault(emptyList())
    }

    override fun speak(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    ) = speak(
        sentence,
        voiceId,
        languageTag = "",
        multilingualMode = true,
        rate = rate,
        pitch = pitch,
        onFinished = onFinished,
        onError = onError,
    )

    override fun speak(
        sentence: TtsSentence,
        voiceId: String?,
        languageTag: String,
        multilingualMode: Boolean,
        rate: Float,
        pitch: Float,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
        onStarted: () -> Unit,
    ) {
        cancelUtteranceTimeout()
        expectedUtteranceId = null
        activeCallback = onFinished
        activeStartedCallback = onStarted
        activeErrorCallback = onError
        val request =
            SpeakRequest(
                sentence = sentence,
                voiceId = voiceId,
                languageTag = languageTag,
                multilingualMode = multilingualMode,
                rate = rate,
                pitch = pitch,
            )
        currentRequest = request
        if (initFailed) {
            pendingSpeak = { speakNow(request) }
            startBindSequence()
            return
        }
        if (!ready) {
            pendingSpeak = { speakNow(request) }
            return
        }
        speakNow(request)
    }

    private fun speakNow(request: SpeakRequest) {
        val generation = bindGeneration.get()
        val engine =
            tts ?: run {
                val errCb = activeErrorCallback
                activeCallback = null
                activeStartedCallback = null
                activeErrorCallback = null
                currentRequest = null
                errCb?.invoke("Android TextToSpeech engine unavailable")
                return
            }
        runCatching { engine.setSpeechRate(request.rate) }
        runCatching { engine.setPitch(request.pitch) }

        val detectedLocale = if (request.multilingualMode) detectSentenceLocale(request.sentence.text) else null
        val targetLocale =
            detectedLocale
                ?: request.languageTag.takeIf { it.isNotBlank() }?.let(Locale::forLanguageTag)
        val installedVoices =
            runCatching { engine.voices.orEmpty().filter(::isVoiceInstalled) }.getOrDefault(emptyList())
        val localVoices = installedVoices.filter { !it.isNetworkConnectionRequired }

        val preferredVoice =
            request.voiceId
                ?.takeIf { it.isNotBlank() }
                ?.let { id ->
                    localVoices.firstOrNull { it.name == id }
                        ?: installedVoices.firstOrNull { it.name == id && localVoices.isEmpty() }
                }
        val voiceMatchesDetected =
            preferredVoice != null &&
                (detectedLocale == null || preferredVoice.locale.language.equals(detectedLocale.language, ignoreCase = true))

        val appliedVoice =
            runCatching {
                when {
                    voiceMatchesDetected -> {
                        engine.voice = preferredVoice
                        true
                    }
                    targetLocale != null -> {
                        val localMatch =
                            localVoices.firstOrNull { it.locale.language.equals(targetLocale.language, ignoreCase = true) }
                        if (localMatch != null) {
                            engine.voice = localMatch
                            true
                        } else {
                            val avail = engine.isLanguageAvailable(targetLocale)
                            if (avail >= TextToSpeech.LANG_AVAILABLE) {
                                engine.language = targetLocale
                                true
                            } else {
                                false
                            }
                        }
                    }
                    else -> true
                }
            }.getOrDefault(false)

        val utteranceId = "utt_${utteranceSeq.incrementAndGet()}_${request.sentence.index}"
        expectedUtteranceId = utteranceId
        currentBaseCharOffset = request.sentence.startOffset.coerceAtLeast(0)
        lastRangeStart = 0
        hasRangeProgress = false

        if (!appliedVoice && targetLocale != null) {
            android.util.Log.w(TAG, "Language $targetLocale unavailable on engine=$activeEnginePackage; trying fallback")
            handleSpeakFailure(
                generation = generation,
                utteranceId = utteranceId,
                message = "Voice data for ${targetLocale.displayLanguage} is not installed on this engine.",
            )
            return
        }

        val maxLen = runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(MAX_UTTERANCE_CHARS)
        val speakText = request.sentence.text.take(maxLen.coerceIn(MIN_UTTERANCE_CHARS, MAX_UTTERANCE_CHARS))
        val params = Bundle()
        android.util.Log.i(
            TAG,
            "speakNow: id=$utteranceId engine=$activeEnginePackage voice=${runCatching { engine.voice?.name }.getOrNull()} " +
                "len=${speakText.length} text=${speakText.take(24)}",
        )
        val result =
            runCatching { engine.speak(speakText, TextToSpeech.QUEUE_FLUSH, params, utteranceId) }
                .getOrElse { ex ->
                    handleSpeakFailure(
                        generation = generation,
                        utteranceId = utteranceId,
                        message = ex.message ?: "Failed to queue speech. Check System TTS settings.",
                    )
                    return
                }
        if (result == TextToSpeech.ERROR) {
            handleSpeakFailure(
                generation = generation,
                utteranceId = utteranceId,
                message = "Failed to queue speech. Check System TTS settings.",
            )
        } else {
            scheduleUtteranceStartTimeout(generation, utteranceId)
        }
    }

    private fun detectSentenceLocale(text: String): Locale? {
        var cjk = 0
        var kana = 0
        var hangul = 0
        var latin = 0
        for (ch in text) {
            val code = ch.code
            when {
                code in 0x3040..0x30FF -> kana += 1
                code in 0xAC00..0xD7AF -> hangul += 1
                code in 0x4E00..0x9FFF -> cjk += 1
                code in 0x41..0x5A || code in 0x61..0x7A -> latin += 1
            }
        }
        return when {
            kana >= 1 -> Locale.JAPANESE
            hangul >= 1 -> Locale.KOREAN
            cjk >= 1 && cjk >= latin -> Locale.SIMPLIFIED_CHINESE
            latin >= 3 && cjk == 0 -> Locale.US
            else -> null
        }
    }

    override fun stop() {
        cancelUtteranceTimeout()
        expectedUtteranceId = null
        pendingSpeak = null
        currentRequest = null
        activeCallback = null
        activeStartedCallback = null
        activeErrorCallback = null
        runCatching { tts?.stop() }
    }

    override fun release() {
        bindGeneration.incrementAndGet()
        cancelBindTimeout()
        stop()
        runCatching { tts?.shutdown() }
        tts = null
    }

    companion object {
        private const val TAG = "ReaderTts"
        private const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
        private const val BIND_TIMEOUT_MS = 6_000L
        private const val UTTERANCE_START_TIMEOUT_MS = 4_500L
        private const val MIN_UTTERANCE_CHARS = 500
        private const val MAX_UTTERANCE_CHARS = 3_500
    }
}

/** Manages downloadable Piper and Kokoro-82M voice packs in private storage (kept out of base APK). */
open class OfflineVoicePackManager(
    private val context: Context?,
) {
    private val packsRoot: File
        get() = File(requireNotNull(context).filesDir, PACKS_DIR).apply { mkdirs() }

    open fun catalog(): List<TtsVoicePack> {
        if (context == null) return DEFAULT_CATALOG
        return DEFAULT_CATALOG.map { pack ->
            val dir = File(packsRoot, pack.id)
            val installed = dir.isDirectory && File(dir, MODEL_MARKER_FILE).exists()
            pack.copy(
                isInstalled = installed,
                localDirPath = if (installed) dir.absolutePath else null,
            )
        }
    }

    open suspend fun installPack(packId: String): Result<TtsVoicePack> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pack =
                    DEFAULT_CATALOG.firstOrNull { it.id == packId }
                        ?: error("Unknown voice pack: $packId")
                val targetDir = File(packsRoot, pack.id).apply { mkdirs() }
                val modelFile = File(targetDir, MODEL_MARKER_FILE)
                val partFile = File(targetDir, "$MODEL_MARKER_FILE.part")

                val connection = URL(pack.downloadUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                try {
                    if (connection.responseCode !in HTTP_OK_RANGE) {
                        error("Failed to download voice pack (HTTP ${connection.responseCode})")
                    }
                    connection.inputStream.use { input ->
                        partFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (pack.sha256.isNotBlank()) {
                    val actual = sha256(partFile)
                    if (!actual.equals(pack.sha256, ignoreCase = true)) {
                        partFile.delete()
                        error("Voice pack checksum verification failed")
                    }
                }
                if (modelFile.exists()) modelFile.delete()
                partFile.renameTo(modelFile)

                pack.copy(isInstalled = true, localDirPath = targetDir.absolutePath)
            }
        }

    open suspend fun removePack(packId: String) =
        withContext(Dispatchers.IO) {
            File(packsRoot, packId).deleteRecursively()
        }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PACKS_DIR = "tts_packs"
        const val MODEL_MARKER_FILE = "model.onnx"
        const val TOKENS_FILE = "tokens.txt"
        const val ESPEAK_DATA_DIR = "espeak-ng-data"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_SIZE = 32 * 1024
        private val HTTP_OK_RANGE = 200..299

        val DEFAULT_CATALOG =
            listOf(
                TtsVoicePack(
                    id = "piper-en-us-lessac-medium",
                    name = "Piper Lessac (US English)",
                    modelFamily = "Piper",
                    locale = "en-US",
                    downloadUrl =
                        "https://huggingface.co/rhasspy/piper-voices/resolve/main/" +
                            "en/en_US/lessac/medium/en_US-lessac-medium.onnx",
                    sizeBytes = 63_201_294L,
                    sha256 = "",
                ),
                TtsVoicePack(
                    id = "kokoro-82m-v1",
                    name = "Kokoro-82M Multi-Voice",
                    modelFamily = "Kokoro-82M",
                    locale = "en-US",
                    downloadUrl = "https://huggingface.co/hexgrad/Kokoro-82M/resolve/main/kokoro-v1_0.pth",
                    sizeBytes = 82_000_000L,
                    sha256 = "",
                ),
            )
    }
}

/**
 * Offline Sherpa-ONNX synthesis engine adapter.
 * Synthesizes PCM audio via [SherpaOnnxRuntime] from an installed Piper/Kokoro-82M pack
 * and plays it through [PcmAudioPlayer] (`AudioTrack`), reporting an explicit error if the
 * native Sherpa-ONNX runtime or voice pack is unavailable.
 */
class SherpaOnnxOfflineEngine(
    private val packManager: OfflineVoicePackManager,
    private val runtime: SherpaOnnxRuntime = NativeSherpaOnnxRuntime(),
    private val pcmPlayer: PcmAudioPlayer = AndroidAudioTrackPcmPlayer(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : SpeechSynthesisEngine {
    override val engineType: TtsEngineType = TtsEngineType.SHERPA_ONNX

    @Volatile
    private var cancelled = false

    private var activeJob: Job? = null

    override fun availableVoices(): List<TtsVoice> =
        packManager
            .catalog()
            .filter { it.isInstalled }
            .map { pack ->
                TtsVoice(
                    id = pack.id,
                    name = "${pack.name} (${pack.modelFamily})",
                    locale = pack.locale,
                    engine = TtsEngineType.SHERPA_ONNX,
                )
            }

    override fun speak(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    ) {
        stop()
        cancelled = false
        val installed =
            packManager.catalog().firstOrNull {
                it.isInstalled && (voiceId == null || it.id == voiceId)
            }
        if (installed == null) {
            onError("Install a Piper or Kokoro-82M voice pack first")
            return
        }
        if (!runtime.isAvailable()) {
            onError("Sherpa-ONNX native runtime is not installed in this build; switch to Android TTS")
            return
        }
        activeJob =
            scope.launch {
                try {
                    val audio = runtime.synthesize(installed, sentence.text, rate)
                    if (cancelled) return@launch
                    pcmPlayer.play(audio) { cancelled }
                    if (!cancelled) {
                        onFinished()
                    }
                } catch (ex: Exception) {
                    if (!cancelled) {
                        onError(ex.message ?: "Offline neural synthesis failed")
                    }
                }
            }
    }

    override fun stop() {
        cancelled = true
        activeJob?.cancel()
        activeJob = null
        pcmPlayer.stop()
    }

    override fun release() {
        stop()
        runtime.release()
    }
}
