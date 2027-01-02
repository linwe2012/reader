package com.linleon.reader.feature.tts.engine

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.linleon.reader.model.TtsAndroidEngineInfo
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoiceGender
import com.linleon.reader.model.TtsVoicePack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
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

    /**
     * Maximum character budget for grouping consecutive sentences into a single synthesis request.
     * Returning 0 keeps per-sentence playback; cloud engines with tight RPD quotas return > 0.
     */
    fun maxBatchChars(): Int = 0

    /**
     * Optional background pre-synthesis hint for the next sentence or dialogue segment so
     * transitions between speakers and sentences play without synthesis pauses.
     */
    fun prefetch(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
    ) = Unit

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

    /** Optional callback invoked as the engine advances to each spoken word (offset relative to full sentence). */
    fun setOnRangeStartListener(listener: ((startOffset: Int, endOffset: Int) -> Unit)?) = Unit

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
        speakerId: Int = 0,
    ): SynthesizedAudio

    fun release()
}

/** Abstraction over PCM playback (`AudioTrack` on Android, mockable in JVM tests). */
interface PcmAudioPlayer {
    fun play(
        audio: SynthesizedAudio,
        isCancelled: () -> Boolean,
    )

    fun play(
        audio: SynthesizedAudio,
        speed: Float,
        isCancelled: () -> Boolean,
    ) = play(audio, isCancelled)

    fun stop()
}

/** Android `AudioTrack` player streaming mono `ENCODING_PCM_FLOAT` neural TTS samples. */
class AndroidAudioTrackPcmPlayer : PcmAudioPlayer {
    @Volatile
    private var activeTrack: AudioTrack? = null

    override fun play(
        audio: SynthesizedAudio,
        isCancelled: () -> Boolean,
    ) = play(audio, speed = 1.0f, isCancelled = isCancelled)

    override fun play(
        audio: SynthesizedAudio,
        speed: Float,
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
            val safeSpeed = speed.coerceIn(0.5f, 3.0f)
            if (kotlin.math.abs(safeSpeed - 1.0f) > 0.01f) {
                runCatching { track.playbackParams = PlaybackParams().setSpeed(safeSpeed) }
            }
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
 * Real Sherpa-ONNX JNI runtime supporting Kokoro-82M, Matcha-TTS, and Piper/VITS offline voice packs.
 * Returns `isAvailable() == false` in pure JVM unit tests where `libsherpa-onnx-jni.so` cannot load.
 */
class NativeSherpaOnnxRuntime : SherpaOnnxRuntime {
    @Volatile
    private var activePackId: String? = null
    private var activeTts: OfflineTts? = null

    override fun isAvailable(): Boolean =
        runCatching {
            System.loadLibrary("sherpa-onnx-jni")
            true
        }.getOrDefault(false)

    @Synchronized
    override fun synthesize(
        pack: TtsVoicePack,
        text: String,
        speed: Float,
        speakerId: Int,
    ): SynthesizedAudio {
        check(isAvailable()) { "Sherpa-ONNX native runtime failed to load." }
        val packDir = File(pack.localDirPath ?: error("Voice pack directory missing for ${pack.id}"))
        val tts =
            if (activePackId == pack.id && activeTts != null) {
                activeTts!!
            } else {
                runCatching { activeTts?.release() }
                activeTts = null
                activePackId = null
                val config = buildOfflineTtsConfig(pack, packDir)
                OfflineTts(assetManager = null, config = config).also {
                    activeTts = it
                    activePackId = pack.id
                }
            }
        val safeSpeed = speed.coerceIn(0.5f, 3.0f)
        val safeSid = speakerId.coerceAtLeast(0)
        val audio = tts.generate(text = text, sid = safeSid, speed = safeSpeed)
        return SynthesizedAudio(samples = audio.samples, sampleRate = audio.sampleRate)
    }

    @Synchronized
    override fun release() {
        runCatching { activeTts?.release() }
        activeTts = null
        activePackId = null
    }

    private fun buildOfflineTtsConfig(
        pack: TtsVoicePack,
        packDir: File,
    ): OfflineTtsConfig {
        val tokens = findTopFile(packDir) { it.name == "tokens.txt" }?.absolutePath.orEmpty()
        val dataDir = File(packDir, "espeak-ng-data").takeIf { it.isDirectory }?.absolutePath.orEmpty()
        val dictDir = File(packDir, "dict").takeIf { it.isDirectory }?.absolutePath.orEmpty()
        val lexicons =
            packDir
                .listFiles()
                ?.filter { it.isFile && it.name.startsWith("lexicon") && it.name.endsWith(".txt") }
                ?.sortedBy { it.name }
                ?.joinToString(",") { it.absolutePath }
                .orEmpty()
        val ruleFsts =
            packDir
                .listFiles()
                ?.filter { it.isFile && it.name.endsWith(".fst") }
                ?.sortedBy { it.name }
                ?.joinToString(",") { it.absolutePath }
                .orEmpty()
        val onnxFiles =
            packDir
                .listFiles()
                ?.filter { it.isFile && it.name.endsWith(".onnx") }
                ?.sortedBy { it.name }
                .orEmpty()

        val family = pack.modelFamily.lowercase(Locale.US)
        val modelConfig =
            when {
                "kokoro" in family -> {
                    val model =
                        onnxFiles.firstOrNull { "int8" in it.name }?.absolutePath
                            ?: onnxFiles.firstOrNull()?.absolutePath
                            ?: error("Kokoro model .onnx missing in ${packDir.name}")
                    val voices = findTopFile(packDir) { it.name == "voices.bin" }?.absolutePath.orEmpty()
                    OfflineTtsModelConfig(
                        kokoro =
                            OfflineTtsKokoroModelConfig(
                                model = model,
                                voices = voices,
                                tokens = tokens,
                                dataDir = dataDir,
                                lexicon = lexicons,
                                dictDir = dictDir,
                            ),
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                    )
                }
                "matcha" in family -> {
                    val vocoder =
                        onnxFiles.firstOrNull { "vocos" in it.name.lowercase(Locale.US) }?.absolutePath
                            ?: error("Matcha vocoder .onnx missing in ${packDir.name}")
                    val acoustic =
                        onnxFiles.firstOrNull { "vocos" !in it.name.lowercase(Locale.US) }?.absolutePath
                            ?: error("Matcha acoustic .onnx missing in ${packDir.name}")
                    OfflineTtsModelConfig(
                        matcha =
                            OfflineTtsMatchaModelConfig(
                                acousticModel = acoustic,
                                vocoder = vocoder,
                                lexicon = lexicons,
                                tokens = tokens,
                                dataDir = dataDir,
                                dictDir = dictDir,
                            ),
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                    )
                }
                else -> {
                    val model =
                        onnxFiles.firstOrNull { "int8" in it.name }?.absolutePath
                            ?: onnxFiles.firstOrNull()?.absolutePath
                            ?: error("Piper/VITS model .onnx missing in ${packDir.name}")
                    OfflineTtsModelConfig(
                        vits =
                            OfflineTtsVitsModelConfig(
                                model = model,
                                lexicon = lexicons,
                                tokens = tokens,
                                dataDir = dataDir,
                                dictDir = dictDir,
                            ),
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                    )
                }
            }
        return OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = ruleFsts,
            maxNumSentences = 1,
        )
    }

    private fun findTopFile(
        dir: File,
        predicate: (File) -> Boolean,
    ): File? = dir.listFiles()?.firstOrNull { it.isFile && predicate(it) }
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
    private var activeRangeCallback: ((Int, Int) -> Unit)? = null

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
                        val absStart = currentBaseCharOffset + start
                        val absEnd = if (end > start) currentBaseCharOffset + end else absStart
                        activeRangeCallback?.invoke(absStart, absEnd)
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
                    val meta = lookupAndroidVoiceMeta(voice.name)
                    TtsVoice(
                        id = voice.name,
                        name = voice.name,
                        locale = voice.locale.toLanguageTag(),
                        engine = TtsEngineType.ANDROID_TTS,
                        gender = meta.gender,
                        description = meta.description,
                        traits = meta.traits,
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

    override fun setOnRangeStartListener(listener: ((startOffset: Int, endOffset: Int) -> Unit)?) {
        activeRangeCallback = listener
    }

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
            val installed =
                dir.isDirectory &&
                    (File(dir, READY_MARKER_FILE).exists() || File(dir, MODEL_MARKER_FILE).exists())
            pack.copy(
                isInstalled = installed,
                localDirPath = if (installed) dir.absolutePath else null,
            )
        }
    }

    open suspend fun installPack(packId: String): Result<TtsVoicePack> = installPackWithProgress(packId) {}

    open suspend fun installPackWithProgress(
        packId: String,
        onProgress: (Float) -> Unit,
    ): Result<TtsVoicePack> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pack =
                    DEFAULT_CATALOG.firstOrNull { it.id == packId }
                        ?: error("Unknown voice pack: $packId")
                val targetDir =
                    File(packsRoot, pack.id).apply {
                        deleteRecursively()
                        mkdirs()
                    }
                val archiveFile = File(targetDir, "archive.tar.bz2.part")
                val readyMarker = File(targetDir, READY_MARKER_FILE)

                try {
                    downloadWithRedirects(pack.downloadUrl, archiveFile, pack.sizeBytes, onProgress)
                    if (pack.sha256.isNotBlank()) {
                        val actual = sha256(archiveFile)
                        if (!actual.equals(pack.sha256, ignoreCase = true)) {
                            error("Voice pack checksum verification failed")
                        }
                    }
                    if (pack.downloadUrl.endsWith(".tar.bz2", ignoreCase = true)) {
                        onProgress(EXTRACTING_PROGRESS)
                        extractTarBz2StrippingRoot(archiveFile, targetDir)
                        archiveFile.delete()
                    } else {
                        archiveFile.renameTo(File(targetDir, MODEL_MARKER_FILE))
                    }
                    readyMarker.writeText(pack.id)
                    onProgress(1f)
                } catch (ex: Exception) {
                    targetDir.deleteRecursively()
                    throw ex
                }

                pack.copy(isInstalled = true, localDirPath = targetDir.absolutePath)
            }
        }

    private fun downloadWithRedirects(
        startUrl: String,
        dest: File,
        expectedBytes: Long,
        onProgress: (Float) -> Unit,
    ) {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < MAX_REDIRECTS) {
            val connection = URL(currentUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            try {
                val code = connection.responseCode
                if (code in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location") ?: error("Redirect missing Location")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in HTTP_OK_RANGE) {
                    error("Failed to download voice pack (HTTP $code)")
                }
                val total = connection.contentLengthLong.takeIf { it > 0L } ?: expectedBytes.coerceAtLeast(1L)
                var readTotal = 0L
                var lastPct = -1
                val buffer = ByteArray(BUFFER_SIZE)
                connection.inputStream.use { input ->
                    dest.outputStream().use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            readTotal += read
                            val frac = (readTotal.toFloat() / total.toFloat()).coerceIn(0f, 0.98f)
                            val pct = (frac * 100f).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(frac)
                            }
                        }
                    }
                }
                return
            } finally {
                connection.disconnect()
            }
        }
        error("Too many redirects while downloading voice pack")
    }

    private fun extractTarBz2StrippingRoot(
        archive: File,
        destDir: File,
    ) {
        val canonicalDest = destDir.canonicalPath + File.separator
        BufferedInputStream(archive.inputStream()).use { bufIn ->
            BZip2CompressorInputStream(bufIn).use { bzIn ->
                TarArchiveInputStream(bzIn).use { tarIn ->
                    var entry = tarIn.nextEntry
                    while (entry != null) {
                        val rawName = entry.name.replace('\\', '/').trimStart('/')
                        val stripped = rawName.substringAfter('/', missingDelimiterValue = "").trimStart('/')
                        if (stripped.isNotBlank() && !stripped.contains("..")) {
                            val outFile = File(destDir, stripped)
                            if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                                error("Blocked unsafe archive entry: $rawName")
                            }
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                outFile.outputStream().use { out -> tarIn.copyTo(out) }
                            }
                        }
                        entry = tarIn.nextEntry
                    }
                }
            }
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
        const val READY_MARKER_FILE = "pack.ready"
        const val TOKENS_FILE = "tokens.txt"
        const val ESPEAK_DATA_DIR = "espeak-ng-data"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val BUFFER_SIZE = 32 * 1024
        private const val MAX_REDIRECTS = 6
        private const val EXTRACTING_PROGRESS = 0.99f
        private val HTTP_OK_RANGE = 200..299
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        val DEFAULT_CATALOG =
            listOf(
                TtsVoicePack(
                    id = "piper-en-us-lessac-medium",
                    name = "Piper Lessac (US English, int8)",
                    modelFamily = "Piper",
                    locale = "en-US",
                    downloadUrl =
                        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/" +
                            "vits-piper-en_US-lessac-medium-int8.tar.bz2",
                    sizeBytes = 21_000_000L,
                    sha256 = "",
                ),
                TtsVoicePack(
                    id = "kokoro-82m-v1",
                    name = "Kokoro-82M Multi-Lang v1.1 (ZH/EN, int8)",
                    modelFamily = "Kokoro-82M",
                    locale = "zh-CN",
                    downloadUrl =
                        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/" +
                            "kokoro-int8-multi-lang-v1_1.tar.bz2",
                    sizeBytes = 147_100_000L,
                    sha256 = "",
                ),
                TtsVoicePack(
                    id = "matcha-zh-en",
                    name = "Matcha-TTS Icefall (ZH/EN)",
                    modelFamily = "Matcha-TTS",
                    locale = "zh-CN",
                    downloadUrl =
                        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/" +
                            "matcha-icefall-zh-en.tar.bz2",
                    sizeBytes = 79_000_000L,
                    sha256 = "",
                ),
            )

        private val KOKORO_V1_1_SPEAKER_CODES = buildKokoroV11SpeakerCodes()

        private data class KokoroAcousticProfile(
            val f0Hz: Int,
            val age: String,
            val timbre: String,
            val coreCast: Boolean,
        )

        /**
         * Offline acoustic measurements (median F0 pitch, spectral centroid/warmth timbre,
         * and farthest-point high-contrast core cast) profiled across all 103 Kokoro-82M v1.1 voices.
         */
        private val KOKORO_V1_1_ACOUSTIC_PROFILES: Map<String, KokoroAcousticProfile> =
            mapOf(
                "af_maple" to KokoroAcousticProfile(f0Hz = 199, age = "young", timbre = "bright", coreCast = true),
                "af_sol" to KokoroAcousticProfile(f0Hz = 175, age = "adult", timbre = "crisp", coreCast = true),
                "bf_vale" to KokoroAcousticProfile(f0Hz = 156, age = "adult", timbre = "soft", coreCast = true),
                "zf_001" to KokoroAcousticProfile(f0Hz = 266, age = "young", timbre = "soft", coreCast = false),
                "zf_002" to KokoroAcousticProfile(f0Hz = 223, age = "adult", timbre = "soft", coreCast = false),
                "zf_003" to KokoroAcousticProfile(f0Hz = 227, age = "adult", timbre = "soft", coreCast = false),
                "zf_004" to KokoroAcousticProfile(f0Hz = 228, age = "adult", timbre = "soft", coreCast = false),
                "zf_005" to KokoroAcousticProfile(f0Hz = 227, age = "adult", timbre = "warm", coreCast = false),
                "zf_006" to KokoroAcousticProfile(f0Hz = 206, age = "adult", timbre = "warm", coreCast = false),
                "zf_007" to KokoroAcousticProfile(f0Hz = 210, age = "adult", timbre = "warm", coreCast = false),
                "zf_008" to KokoroAcousticProfile(f0Hz = 217, age = "adult", timbre = "soft", coreCast = false),
                "zf_017" to KokoroAcousticProfile(f0Hz = 302, age = "young", timbre = "crisp", coreCast = true),
                "zf_018" to KokoroAcousticProfile(f0Hz = 242, age = "adult", timbre = "crisp", coreCast = false),
                "zf_019" to KokoroAcousticProfile(f0Hz = 179, age = "adult", timbre = "soft", coreCast = false),
                "zf_021" to KokoroAcousticProfile(f0Hz = 254, age = "adult", timbre = "warm", coreCast = false),
                "zf_022" to KokoroAcousticProfile(f0Hz = 198, age = "adult", timbre = "warm", coreCast = false),
                "zf_023" to KokoroAcousticProfile(f0Hz = 224, age = "adult", timbre = "soft", coreCast = false),
                "zf_024" to KokoroAcousticProfile(f0Hz = 223, age = "adult", timbre = "crisp", coreCast = true),
                "zf_026" to KokoroAcousticProfile(f0Hz = 234, age = "adult", timbre = "soft", coreCast = false),
                "zf_027" to KokoroAcousticProfile(f0Hz = 228, age = "adult", timbre = "warm", coreCast = false),
                "zf_028" to KokoroAcousticProfile(f0Hz = 251, age = "adult", timbre = "warm", coreCast = false),
                "zf_032" to KokoroAcousticProfile(f0Hz = 227, age = "adult", timbre = "soft", coreCast = false),
                "zf_036" to KokoroAcousticProfile(f0Hz = 210, age = "adult", timbre = "soft", coreCast = false),
                "zf_038" to KokoroAcousticProfile(f0Hz = 307, age = "young", timbre = "bright", coreCast = false),
                "zf_039" to KokoroAcousticProfile(f0Hz = 221, age = "adult", timbre = "crisp", coreCast = false),
                "zf_040" to KokoroAcousticProfile(f0Hz = 210, age = "adult", timbre = "soft", coreCast = false),
                "zf_042" to KokoroAcousticProfile(f0Hz = 260, age = "adult", timbre = "crisp", coreCast = false),
                "zf_043" to KokoroAcousticProfile(f0Hz = 268, age = "young", timbre = "bright", coreCast = false),
                "zf_044" to KokoroAcousticProfile(f0Hz = 233, age = "adult", timbre = "crisp", coreCast = false),
                "zf_046" to KokoroAcousticProfile(f0Hz = 172, age = "adult", timbre = "crisp", coreCast = true),
                "zf_047" to KokoroAcousticProfile(f0Hz = 217, age = "adult", timbre = "warm", coreCast = false),
                "zf_048" to KokoroAcousticProfile(f0Hz = 233, age = "adult", timbre = "warm", coreCast = false),
                "zf_049" to KokoroAcousticProfile(f0Hz = 240, age = "adult", timbre = "bright", coreCast = false),
                "zf_051" to KokoroAcousticProfile(f0Hz = 203, age = "adult", timbre = "soft", coreCast = false),
                "zf_059" to KokoroAcousticProfile(f0Hz = 222, age = "adult", timbre = "crisp", coreCast = false),
                "zf_060" to KokoroAcousticProfile(f0Hz = 260, age = "adult", timbre = "bright", coreCast = false),
                "zf_067" to KokoroAcousticProfile(f0Hz = 268, age = "young", timbre = "bright", coreCast = true),
                "zf_070" to KokoroAcousticProfile(f0Hz = 265, age = "adult", timbre = "crisp", coreCast = false),
                "zf_071" to KokoroAcousticProfile(f0Hz = 251, age = "adult", timbre = "warm", coreCast = false),
                "zf_072" to KokoroAcousticProfile(f0Hz = 301, age = "young", timbre = "bright", coreCast = false),
                "zf_073" to KokoroAcousticProfile(f0Hz = 316, age = "young", timbre = "crisp", coreCast = true),
                "zf_074" to KokoroAcousticProfile(f0Hz = 326, age = "young", timbre = "bright", coreCast = false),
                "zf_075" to KokoroAcousticProfile(f0Hz = 249, age = "adult", timbre = "bright", coreCast = false),
                "zf_076" to KokoroAcousticProfile(f0Hz = 292, age = "young", timbre = "bright", coreCast = false),
                "zf_077" to KokoroAcousticProfile(f0Hz = 281, age = "young", timbre = "bright", coreCast = false),
                "zf_078" to KokoroAcousticProfile(f0Hz = 225, age = "adult", timbre = "warm", coreCast = false),
                "zf_079" to KokoroAcousticProfile(f0Hz = 142, age = "adult", timbre = "crisp", coreCast = true),
                "zf_083" to KokoroAcousticProfile(f0Hz = 242, age = "adult", timbre = "bright", coreCast = false),
                "zf_084" to KokoroAcousticProfile(f0Hz = 278, age = "young", timbre = "crisp", coreCast = false),
                "zf_085" to KokoroAcousticProfile(f0Hz = 280, age = "young", timbre = "crisp", coreCast = false),
                "zf_086" to KokoroAcousticProfile(f0Hz = 238, age = "adult", timbre = "bright", coreCast = true),
                "zf_087" to KokoroAcousticProfile(f0Hz = 240, age = "adult", timbre = "bright", coreCast = true),
                "zf_088" to KokoroAcousticProfile(f0Hz = 252, age = "adult", timbre = "warm", coreCast = false),
                "zf_090" to KokoroAcousticProfile(f0Hz = 233, age = "adult", timbre = "crisp", coreCast = false),
                "zf_092" to KokoroAcousticProfile(f0Hz = 293, age = "young", timbre = "bright", coreCast = false),
                "zf_093" to KokoroAcousticProfile(f0Hz = 270, age = "young", timbre = "warm", coreCast = false),
                "zf_094" to KokoroAcousticProfile(f0Hz = 202, age = "adult", timbre = "soft", coreCast = true),
                "zf_099" to KokoroAcousticProfile(f0Hz = 189, age = "adult", timbre = "soft", coreCast = true),
                "zm_009" to KokoroAcousticProfile(f0Hz = 121, age = "adult", timbre = "crisp", coreCast = true),
                "zm_010" to KokoroAcousticProfile(f0Hz = 131, age = "adult", timbre = "warm", coreCast = false),
                "zm_011" to KokoroAcousticProfile(f0Hz = 115, age = "elder", timbre = "deep", coreCast = true),
                "zm_012" to KokoroAcousticProfile(f0Hz = 143, age = "adult", timbre = "crisp", coreCast = false),
                "zm_013" to KokoroAcousticProfile(f0Hz = 126, age = "adult", timbre = "warm", coreCast = false),
                "zm_014" to KokoroAcousticProfile(f0Hz = 109, age = "elder", timbre = "deep", coreCast = false),
                "zm_015" to KokoroAcousticProfile(f0Hz = 126, age = "adult", timbre = "deep", coreCast = false),
                "zm_016" to KokoroAcousticProfile(f0Hz = 163, age = "young", timbre = "warm", coreCast = true),
                "zm_020" to KokoroAcousticProfile(f0Hz = 205, age = "young", timbre = "crisp", coreCast = true),
                "zm_025" to KokoroAcousticProfile(f0Hz = 119, age = "elder", timbre = "deep", coreCast = false),
                "zm_029" to KokoroAcousticProfile(f0Hz = 103, age = "elder", timbre = "deep", coreCast = false),
                "zm_030" to KokoroAcousticProfile(f0Hz = 130, age = "adult", timbre = "crisp", coreCast = false),
                "zm_031" to KokoroAcousticProfile(f0Hz = 124, age = "adult", timbre = "deep", coreCast = false),
                "zm_033" to KokoroAcousticProfile(f0Hz = 109, age = "elder", timbre = "deep", coreCast = true),
                "zm_034" to KokoroAcousticProfile(f0Hz = 110, age = "elder", timbre = "deep", coreCast = false),
                "zm_035" to KokoroAcousticProfile(f0Hz = 138, age = "adult", timbre = "warm", coreCast = false),
                "zm_037" to KokoroAcousticProfile(f0Hz = 132, age = "adult", timbre = "warm", coreCast = false),
                "zm_041" to KokoroAcousticProfile(f0Hz = 200, age = "young", timbre = "crisp", coreCast = true),
                "zm_045" to KokoroAcousticProfile(f0Hz = 154, age = "young", timbre = "crisp", coreCast = false),
                "zm_050" to KokoroAcousticProfile(f0Hz = 151, age = "young", timbre = "bright", coreCast = false),
                "zm_052" to KokoroAcousticProfile(f0Hz = 155, age = "young", timbre = "warm", coreCast = false),
                "zm_053" to KokoroAcousticProfile(f0Hz = 133, age = "adult", timbre = "crisp", coreCast = false),
                "zm_054" to KokoroAcousticProfile(f0Hz = 153, age = "young", timbre = "bright", coreCast = false),
                "zm_055" to KokoroAcousticProfile(f0Hz = 121, age = "adult", timbre = "deep", coreCast = false),
                "zm_056" to KokoroAcousticProfile(f0Hz = 150, age = "adult", timbre = "bright", coreCast = false),
                "zm_057" to KokoroAcousticProfile(f0Hz = 139, age = "adult", timbre = "crisp", coreCast = true),
                "zm_058" to KokoroAcousticProfile(f0Hz = 141, age = "adult", timbre = "bright", coreCast = false),
                "zm_061" to KokoroAcousticProfile(f0Hz = 171, age = "young", timbre = "warm", coreCast = false),
                "zm_062" to KokoroAcousticProfile(f0Hz = 146, age = "adult", timbre = "crisp", coreCast = false),
                "zm_063" to KokoroAcousticProfile(f0Hz = 164, age = "young", timbre = "warm", coreCast = false),
                "zm_064" to KokoroAcousticProfile(f0Hz = 124, age = "adult", timbre = "crisp", coreCast = false),
                "zm_065" to KokoroAcousticProfile(f0Hz = 168, age = "young", timbre = "bright", coreCast = true),
                "zm_066" to KokoroAcousticProfile(f0Hz = 133, age = "adult", timbre = "warm", coreCast = false),
                "zm_068" to KokoroAcousticProfile(f0Hz = 147, age = "adult", timbre = "crisp", coreCast = false),
                "zm_069" to KokoroAcousticProfile(f0Hz = 147, age = "adult", timbre = "bright", coreCast = false),
                "zm_080" to KokoroAcousticProfile(f0Hz = 127, age = "adult", timbre = "warm", coreCast = true),
                "zm_081" to KokoroAcousticProfile(f0Hz = 138, age = "adult", timbre = "crisp", coreCast = true),
                "zm_082" to KokoroAcousticProfile(f0Hz = 139, age = "adult", timbre = "warm", coreCast = false),
                "zm_089" to KokoroAcousticProfile(f0Hz = 144, age = "adult", timbre = "bright", coreCast = false),
                "zm_091" to KokoroAcousticProfile(f0Hz = 140, age = "adult", timbre = "bright", coreCast = false),
                "zm_095" to KokoroAcousticProfile(f0Hz = 160, age = "young", timbre = "warm", coreCast = false),
                "zm_096" to KokoroAcousticProfile(f0Hz = 164, age = "young", timbre = "warm", coreCast = false),
                "zm_097" to KokoroAcousticProfile(f0Hz = 126, age = "adult", timbre = "deep", coreCast = false),
                "zm_098" to KokoroAcousticProfile(f0Hz = 108, age = "elder", timbre = "deep", coreCast = false),
                "zm_100" to KokoroAcousticProfile(f0Hz = 141, age = "adult", timbre = "warm", coreCast = false),
            )

        private fun describeKokoroProfile(
            profile: KokoroAcousticProfile,
            languageLabel: String,
        ): String {
            val timbreWord =
                when (profile.timbre) {
                    "deep" -> "Deep"
                    "bright" -> "Bright"
                    "soft" -> "Soft"
                    "crisp" -> "Crisp"
                    else -> "Warm"
                }
            val ageWord =
                when (profile.age) {
                    "young" -> "youthful"
                    "elder" -> "mature"
                    else -> "steady"
                }
            return "$timbreWord, $ageWord $languageLabel (~${profile.f0Hz} Hz)"
        }

        private fun traitsForKokoroProfile(profile: KokoroAcousticProfile): Set<String> =
            buildSet {
                add(profile.age)
                add(profile.timbre)
                if (profile.coreCast) add("core")
            }

        val KOKORO_V1_1_SPEAKERS: List<OfflineVoiceSpeaker> =
            KOKORO_V1_1_SPEAKER_CODES.mapIndexed { sid, code ->
                val measured = KOKORO_V1_1_ACOUSTIC_PROFILES[code]
                val (label, locale, gender, description, traits) =
                    when {
                        code == "af_maple" ->
                            VoiceSpec(
                                label = "Kokoro · Maple (US Female)", // i18n-ignore
                                locale = "en-US",
                                gender = TtsVoiceGender.FEMALE,
                                description =
                                    measured?.let { describeKokoroProfile(it, "US English female voice") }
                                        ?: "Warm, expressive US English female narrator",
                                traits = measured?.let(::traitsForKokoroProfile) ?: setOf("bright", "young", "core"),
                            )
                        code == "af_sol" ->
                            VoiceSpec(
                                label = "Kokoro · Sol (US Female)", // i18n-ignore
                                locale = "en-US",
                                gender = TtsVoiceGender.FEMALE,
                                description =
                                    measured?.let { describeKokoroProfile(it, "US English female voice") }
                                        ?: "Bright, clear US English female voice",
                                traits = measured?.let(::traitsForKokoroProfile) ?: setOf("crisp", "adult", "core"),
                            )
                        code == "bf_vale" ->
                            VoiceSpec(
                                label = "Kokoro · Vale (UK Female)", // i18n-ignore
                                locale = "en-GB",
                                gender = TtsVoiceGender.FEMALE,
                                description =
                                    measured?.let { describeKokoroProfile(it, "UK English female voice") }
                                        ?: "Calm, refined British English female voice",
                                traits = measured?.let(::traitsForKokoroProfile) ?: setOf("soft", "adult", "core"),
                            )
                        code.startsWith("zf_") ->
                            VoiceSpec(
                                label = "Kokoro · Chinese Female ${code.removePrefix("zf_")} ($code)", // i18n-ignore
                                locale = "zh-CN",
                                gender = TtsVoiceGender.FEMALE,
                                description =
                                    measured?.let { describeKokoroProfile(it, "Mandarin female voice") }
                                        ?: "Mandarin female voice",
                                traits = measured?.let(::traitsForKokoroProfile) ?: setOf("warm", "adult"),
                            )
                        code.startsWith("zm_") ->
                            VoiceSpec(
                                label = "Kokoro · Chinese Male ${code.removePrefix("zm_")} ($code)", // i18n-ignore
                                locale = "zh-CN",
                                gender = TtsVoiceGender.MALE,
                                description =
                                    measured?.let { describeKokoroProfile(it, "Mandarin male voice") }
                                        ?: "Mandarin male voice",
                                traits = measured?.let(::traitsForKokoroProfile) ?: setOf("deep", "adult"),
                            )
                        else ->
                            VoiceSpec(
                                label = "Kokoro · $code", // i18n-ignore
                                locale = "zh-CN",
                                gender = TtsVoiceGender.UNKNOWN,
                                description = "Kokoro-82M neural voice",
                                traits = emptySet(),
                            )
                    }
                OfflineVoiceSpeaker(
                    sid = sid,
                    code = code,
                    displayName = label,
                    locale = locale,
                    gender = gender,
                    description = description,
                    traits = traits,
                )
            }

        private data class VoiceSpec(
            val label: String,
            val locale: String,
            val gender: TtsVoiceGender,
            val description: String,
            val traits: Set<String>,
        )

        fun packMetadata(packId: String): Triple<TtsVoiceGender, String?, Set<String>> =
            when (packId) {
                "piper-en-us-lessac-medium" ->
                    Triple(
                        TtsVoiceGender.FEMALE,
                        "Balanced, natural US English narrator",
                        setOf("warm", "crisp", "adult"),
                    )
                "matcha-zh-en" ->
                    Triple(
                        TtsVoiceGender.FEMALE,
                        "Smooth bilingual Chinese & English voice",
                        setOf("calm", "soft", "adult"),
                    )
                else -> Triple(TtsVoiceGender.UNKNOWN, null, emptySet())
            }

        fun speakersForPack(packId: String): List<OfflineVoiceSpeaker> =
            when (packId) {
                "kokoro-82m-v1" -> KOKORO_V1_1_SPEAKERS
                else -> emptyList()
            }

        fun encodeVoiceId(
            packId: String,
            speakerId: Int,
        ): String = "$packId#$speakerId"

        fun parseVoiceId(voiceId: String?): Pair<String?, Int> {
            if (voiceId.isNullOrBlank()) return null to 0
            val idx = voiceId.indexOf('#')
            if (idx < 0) return voiceId to 0
            val packId = voiceId.substring(0, idx).takeIf { it.isNotBlank() }
            val sid = voiceId.substring(idx + 1).toIntOrNull()?.coerceAtLeast(0) ?: 0
            return packId to sid
        }

        private fun buildKokoroV11SpeakerCodes(): List<String> {
            val female =
                "001,002,003,004,005,006,007,008,017,018,019,021,022,023,024,026,027,028,032,036,038,039,040," +
                    "042,043,044,046,047,048,049,051,059,060,067,070,071,072,073,074,075,076,077,078,079,083,084," +
                    "085,086,087,088,090,092,093,094,099"
            val male =
                "009,010,011,012,013,014,015,016,020,025,029,030,031,033,034,035,037,041,045,050,052,053,054," +
                    "055,056,057,058,061,062,063,064,065,066,068,069,080,081,082,089,091,095,096,097,098,100"
            return listOf("af_maple", "af_sol", "bf_vale") +
                female.split(',').map { "zf_$it" } +
                male.split(',').map { "zm_$it" }
        }
    }
}

/** Curated metadata entry for known Android/Google TTS voice IDs. */
internal data class CuratedVoiceMeta(
    val gender: TtsVoiceGender = TtsVoiceGender.UNKNOWN,
    val description: String? = null,
    val traits: Set<String> = emptySet(),
)

/**
 * Best-effort curated catalog for widely-installed Google TTS voice identifiers plus explicit
 * name hints. Unrecognized system voices return [TtsVoiceGender.UNKNOWN] cleanly.
 */
internal fun lookupAndroidVoiceMeta(voiceName: String): CuratedVoiceMeta {
    val lower = voiceName.lowercase(Locale.ROOT)
    val curatedByCode: Map<String, CuratedVoiceMeta> =
        mapOf(
            // Google TTS US English
            "en-us-x-sfg" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Clear US English female voice", setOf("crisp", "adult")),
            "en-us-x-tpf" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Warm US English female voice", setOf("warm", "adult")),
            "en-us-x-iob" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Bright US English female voice", setOf("bright", "young")),
            "en-us-x-iog" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Soft US English female voice", setOf("soft", "adult")),
            "en-us-x-tpc" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Steady US English female voice", setOf("warm", "adult")),
            "en-us-x-tpd" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Clear US English male voice", setOf("crisp", "adult")),
            "en-us-x-iol" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Deep US English male voice", setOf("deep", "adult")),
            "en-us-x-iom" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Warm US English male voice", setOf("warm", "adult")),
            // Google TTS UK English
            "en-gb-x-gba" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Calm UK English female voice", setOf("soft", "adult")),
            "en-gb-x-gbc" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Bright UK English female voice", setOf("bright", "young")),
            "en-gb-x-rjs" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Clear UK English male voice", setOf("crisp", "adult")),
            "en-gb-x-gbb" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Warm UK English male voice", setOf("warm", "adult")),
            "en-gb-x-gbd" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Deep UK English male voice", setOf("deep", "elder")),
            // Google TTS Mandarin Chinese
            "cmn-cn-x-ccc" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Clear Mandarin female voice", setOf("crisp", "adult")),
            "cmn-cn-x-ccd" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Steady Mandarin male voice", setOf("deep", "adult")),
            "cmn-cn-x-cce" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Warm Mandarin male voice", setOf("warm", "adult")),
            "cmn-cn-x-ssa" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Warm Mandarin female voice", setOf("warm", "adult")),
            "cmn-tw-x-ctc" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Soft Taiwan Mandarin female voice", setOf("soft", "adult")),
            "cmn-tw-x-ctd" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Warm Taiwan Mandarin male voice", setOf("warm", "adult")),
            // Google TTS Japanese
            "ja-jp-x-jab" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Clear Japanese female voice", setOf("crisp", "adult")),
            "ja-jp-x-jac" to CuratedVoiceMeta(TtsVoiceGender.FEMALE, "Bright Japanese female voice", setOf("bright", "young")),
            "ja-jp-x-jad" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Steady Japanese male voice", setOf("deep", "adult")),
            "ja-jp-x-htm" to CuratedVoiceMeta(TtsVoiceGender.MALE, "Warm Japanese male voice", setOf("warm", "adult")),
        )
    for ((prefix, meta) in curatedByCode) {
        if (lower.startsWith(prefix)) return meta
    }
    return when {
        lower.contains("female") || lower.contains("_f_") ->
            CuratedVoiceMeta(gender = TtsVoiceGender.FEMALE)
        lower.contains("male") || lower.contains("_m_") ->
            CuratedVoiceMeta(gender = TtsVoiceGender.MALE)
        else -> CuratedVoiceMeta()
    }
}

/** Individual speaker entry within a multi-speaker Sherpa-ONNX voice pack (e.g. Kokoro-82M v1.1). */
data class OfflineVoiceSpeaker(
    val sid: Int,
    val code: String,
    val displayName: String,
    val locale: String,
    val gender: TtsVoiceGender = TtsVoiceGender.UNKNOWN,
    val description: String? = null,
    val traits: Set<String> = emptySet(),
)

/**
 * Offline Sherpa-ONNX synthesis engine adapter.
 * Synthesizes PCM audio via [SherpaOnnxRuntime] from an installed Piper/Kokoro-82M pack
 * and plays it through [PcmAudioPlayer] (`AudioTrack`), with background 1-segment PCM prefetching
 * to eliminate audible gaps between consecutive sentences and dialogue speaker switches.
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
    private var prefetchJob: Job? = null

    private data class PrefetchKey(
        val packId: String,
        val speakerId: Int,
        val rateBits: Int,
        val text: String,
    )

    private val prefetchLock = Any()
    private val prefetchedAudio = LinkedHashMap<PrefetchKey, SynthesizedAudio>(4, 0.75f, true)

    override fun availableVoices(): List<TtsVoice> =
        packManager
            .catalog()
            .filter { it.isInstalled }
            .flatMap { pack ->
                val speakers = OfflineVoicePackManager.speakersForPack(pack.id)
                if (speakers.isEmpty()) {
                    val (gender, description, traits) = OfflineVoicePackManager.packMetadata(pack.id)
                    listOf(
                        TtsVoice(
                            id = pack.id,
                            name = "${pack.name} (${pack.modelFamily})",
                            locale = pack.locale,
                            engine = TtsEngineType.SHERPA_ONNX,
                            gender = gender,
                            description = description,
                            traits = traits,
                        ),
                    )
                } else {
                    speakers.map { speaker ->
                        TtsVoice(
                            id = OfflineVoicePackManager.encodeVoiceId(pack.id, speaker.sid),
                            name = speaker.displayName,
                            locale = speaker.locale,
                            engine = TtsEngineType.SHERPA_ONNX,
                            gender = speaker.gender,
                            description = speaker.description,
                            traits = speaker.traits,
                        )
                    }
                }
            }

    override fun prefetch(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
    ) {
        if (sentence.text.isBlank() || !runtime.isAvailable()) return
        val (requestedPackId, speakerId) = OfflineVoicePackManager.parseVoiceId(voiceId)
        val installed =
            packManager.catalog().firstOrNull {
                it.isInstalled && (requestedPackId == null || it.id == requestedPackId)
            } ?: return
        val key =
            PrefetchKey(
                packId = installed.id,
                speakerId = speakerId,
                rateBits = rate.toBits(),
                text = sentence.text,
            )
        synchronized(prefetchLock) {
            if (prefetchedAudio.containsKey(key)) return
        }
        prefetchJob?.cancel()
        prefetchJob =
            scope.launch {
                runCatching {
                    val audio = runtime.synthesize(installed, sentence.text, rate, speakerId)
                    synchronized(prefetchLock) {
                        prefetchedAudio[key] = audio
                        while (prefetchedAudio.size > MAX_PREFETCH_ENTRIES) {
                            val oldest = prefetchedAudio.keys.firstOrNull() ?: break
                            prefetchedAudio.remove(oldest)
                        }
                    }
                }
            }
    }

    override fun speak(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    ) {
        stopActivePlaybackOnly()
        cancelled = false
        val (requestedPackId, speakerId) = OfflineVoicePackManager.parseVoiceId(voiceId)
        val installed =
            packManager.catalog().firstOrNull {
                it.isInstalled && (requestedPackId == null || it.id == requestedPackId)
            }
        if (installed == null) {
            onError("Install a Piper or Kokoro-82M voice pack first")
            return
        }
        if (!runtime.isAvailable()) {
            onError("Sherpa-ONNX native runtime is not installed in this build; switch to Android TTS")
            return
        }
        val key =
            PrefetchKey(
                packId = installed.id,
                speakerId = speakerId,
                rateBits = rate.toBits(),
                text = sentence.text,
            )
        activeJob =
            scope.launch {
                try {
                    val cached = synchronized(prefetchLock) { prefetchedAudio.remove(key) }
                    val audio = cached ?: runtime.synthesize(installed, sentence.text, rate, speakerId)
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

    private fun stopActivePlaybackOnly() {
        cancelled = true
        activeJob?.cancel()
        activeJob = null
        pcmPlayer.stop()
    }

    override fun stop() {
        stopActivePlaybackOnly()
        prefetchJob?.cancel()
        prefetchJob = null
        synchronized(prefetchLock) { prefetchedAudio.clear() }
    }

    override fun release() {
        stop()
        runtime.release()
    }

    companion object {
        private const val MAX_PREFETCH_ENTRIES = 3
    }
}
