package com.linleon.reader.feature.tts.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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

/** Swappable speech synthesis backend contract. */
interface SpeechSynthesisEngine {
    val engineType: TtsEngineType

    fun availableVoices(): List<TtsVoice>

    fun speak(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    )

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
 * Direct JNI adapter for `com.k2fsa.sherpa.onnx.OfflineTts` bundled via the Sherpa-ONNX Android AAR.
 * Model weights remain out of the base APK and are downloaded on demand into private storage.
 */
class NativeSherpaOnnxRuntime : SherpaOnnxRuntime {
    private var cachedPackId: String? = null
    private var cachedTts: com.k2fsa.sherpa.onnx.OfflineTts? = null

    override fun isAvailable(): Boolean =
        runCatching {
            Class.forName(CLASS_OFFLINE_TTS, false, javaClass.classLoader)
            true
        }.getOrDefault(false)

    override fun synthesize(
        pack: TtsVoicePack,
        text: String,
        speed: Float,
    ): SynthesizedAudio {
        val dirPath = pack.localDirPath ?: error("Voice pack ${pack.name} is not installed")
        val modelFile = File(dirPath, OfflineVoicePackManager.MODEL_MARKER_FILE)
        val tokensFile = File(dirPath, OfflineVoicePackManager.TOKENS_FILE)
        val dataDir = File(dirPath, OfflineVoicePackManager.ESPEAK_DATA_DIR)
        require(modelFile.exists()) { "Missing ONNX model file for ${pack.name}" }

        val tts = getOrCreateTts(pack, modelFile, tokensFile, dataDir)
        val generated = tts.generate(text = text, sid = DEFAULT_SPEAKER_ID, speed = speed)
        return SynthesizedAudio(samples = generated.samples, sampleRate = generated.sampleRate)
    }

    override fun release() {
        runCatching { cachedTts?.release() }
        cachedTts = null
        cachedPackId = null
    }

    @Synchronized
    private fun getOrCreateTts(
        pack: TtsVoicePack,
        modelFile: File,
        tokensFile: File,
        dataDir: File,
    ): com.k2fsa.sherpa.onnx.OfflineTts {
        val existing = cachedTts
        if (cachedPackId == pack.id && existing != null) {
            return existing
        }
        release()

        val vitsConfig =
            com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig(
                model = modelFile.absolutePath,
                tokens = if (tokensFile.exists()) tokensFile.absolutePath else "",
                dataDir = if (dataDir.isDirectory) dataDir.absolutePath else "",
            )
        val modelConfig =
            com.k2fsa.sherpa.onnx.OfflineTtsModelConfig(
                vits = vitsConfig,
                numThreads = DEFAULT_NUM_THREADS,
            )
        val config =
            com.k2fsa.sherpa.onnx
                .OfflineTtsConfig(model = modelConfig)
        val instance =
            com.k2fsa.sherpa.onnx
                .OfflineTts(assetManager = null, config = config)
        cachedPackId = pack.id
        cachedTts = instance
        return instance
    }

    companion object {
        private const val CLASS_OFFLINE_TTS = "com.k2fsa.sherpa.onnx.OfflineTts"
        private const val DEFAULT_SPEAKER_ID = 0
        private const val DEFAULT_NUM_THREADS = 2
    }
}

/** System Android TextToSpeech backend with utterance completion tracking. */
class AndroidTtsEngine(
    context: Context,
) : SpeechSynthesisEngine {
    override val engineType: TtsEngineType = TtsEngineType.ANDROID_TTS

    private var ready = false
    private var activeCallback: (() -> Unit)? = null
    private var activeErrorCallback: ((String) -> Unit)? = null

    private val tts: TextToSpeech =
        TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            if (ready) {
                tts.language = Locale.getDefault()
            }
        }.apply {
            setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        activeCallback?.invoke()
                    }

                    @Deprecated("Deprecated in Android SDK")
                    override fun onError(utteranceId: String?) {
                        activeErrorCallback?.invoke("Speech synthesis failed")
                    }

                    override fun onError(
                        utteranceId: String?,
                        errorCode: Int,
                    ) {
                        activeErrorCallback?.invoke("Speech synthesis error ($errorCode)")
                    }
                },
            )
        }

    override fun availableVoices(): List<TtsVoice> {
        if (!ready) return emptyList()
        return tts.voices
            .orEmpty()
            .map { voice ->
                TtsVoice(
                    id = voice.name,
                    name = voice.name,
                    locale = voice.locale.toLanguageTag(),
                    engine = TtsEngineType.ANDROID_TTS,
                )
            }.sortedBy { it.name }
    }

    override fun speak(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!ready) {
            onError("Android TextToSpeech is still initializing")
            return
        }
        activeCallback = onFinished
        activeErrorCallback = onError
        tts.setSpeechRate(rate)
        tts.setPitch(pitch)
        if (!voiceId.isNullOrBlank()) {
            tts.voices?.firstOrNull { it.name == voiceId }?.let { tts.voice = it }
        }
        val utteranceId = "utt_${sentence.index}"
        val params = Bundle()
        val result = tts.speak(sentence.text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            onError("Failed to queue utterance")
        }
    }

    override fun stop() {
        activeCallback = null
        activeErrorCallback = null
        tts.stop()
    }

    override fun release() {
        stop()
        tts.shutdown()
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
