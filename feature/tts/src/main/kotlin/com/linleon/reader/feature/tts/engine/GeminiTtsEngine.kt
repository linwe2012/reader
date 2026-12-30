package com.linleon.reader.feature.tts.engine

import com.linleon.reader.model.TtsCloudConfig
import com.linleon.reader.model.TtsEngineType
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TtsVoice
import com.linleon.reader.model.TtsVoiceGender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Thrown when a cloud TTS provider reports quota/rate exhaustion across all allowed models. */
class CloudQuotaExhaustedException(
    message: String,
) : RuntimeException(message)

/**
 * Bring-Your-Own-Key Gemini TTS engine using Google AI Studio (`generativelanguage.googleapis.com`).
 *
 * Maximizes tight free-tier RPD quotas via:
 * - Long-chunk sentence batching ([maxBatchChars])
 * - Persistent disk + memory audio caching ([CloudTtsAudioCache])
 * - Automatic 429 cascade from `gemini-3.8-flash-tts` to `gemini-3.8-flash-lite-tts`
 * - Optional callback ([onQuotaExhausted]) so [com.linleon.reader.feature.tts.ReaderTtsController]
 *   can seamlessly fall back to local TTS when cloud quota runs out.
 */
class GeminiTtsEngine(
    private val audioCache: CloudTtsAudioCache,
    private val httpTransport: CloudTtsHttpTransport = UrlConnectionCloudTtsHttpTransport(),
    private val pcmPlayer: PcmAudioPlayer = AndroidAudioTrackPcmPlayer(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val onStatusNotice: (String?) -> Unit = {},
    private val onQuotaExhausted: (String) -> Boolean = { false },
) : SpeechSynthesisEngine {
    override val engineType: TtsEngineType = TtsEngineType.GEMINI_TTS

    @Volatile
    private var config: TtsCloudConfig = TtsCloudConfig()

    @Volatile
    private var cancelled = false

    private var activeJob: Job? = null
    private var prefetchJob: Job? = null
    private val exhaustedUntilMs = ConcurrentHashMap<String, Long>()

    fun updateConfig(newConfig: TtsCloudConfig) {
        val keyChanged = newConfig.geminiApiKey != config.geminiApiKey
        val modelChanged = newConfig.geminiModel != config.geminiModel
        config = newConfig
        if (keyChanged || modelChanged) {
            exhaustedUntilMs.clear()
        }
    }

    override fun isReady(): Boolean = config.geminiApiKey.isNotBlank()

    override fun lastInitError(): String? =
        if (config.geminiApiKey.isBlank()) {
            "Add your Gemini API key in TTS settings to use Gemini TTS"
        } else {
            null
        }

    override fun maxBatchChars(): Int = config.geminiBatchMaxChars.coerceIn(400, 4000)

    override fun availableVoices(): List<TtsVoice> = GEMINI_VOICES

    override fun prefetch(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
    ) {
        val text = sentence.text.trim()
        if (text.isEmpty() || config.geminiApiKey.isBlank()) return
        val voice = resolveVoiceName(voiceId)
        val model = selectInitialModel(config)
        val cacheKey = buildCacheKey(model, voice, config.geminiStylePrompt, text)
        if (audioCache.get(cacheKey) != null) return
        prefetchJob?.cancel()
        prefetchJob =
            scope.launch {
                runCatching {
                    synthesizeWithFallback(text = text, voiceName = voice, currentConfig = config)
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
    ) = speak(
        sentence = sentence,
        voiceId = voiceId,
        languageTag = "",
        multilingualMode = true,
        rate = rate,
        pitch = pitch,
        onFinished = onFinished,
        onError = onError,
        onStarted = {},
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
        stopActivePlaybackOnly()
        cancelled = false
        val currentConfig = config
        if (currentConfig.geminiApiKey.isBlank()) {
            onError("Add your Gemini API key in TTS settings to use Gemini TTS")
            return
        }
        val text = sentence.text.trim()
        if (text.isEmpty()) {
            onFinished()
            return
        }
        val voiceName = resolveVoiceName(voiceId)
        activeJob =
            scope.launch {
                try {
                    val audio = synthesizeWithFallback(text = text, voiceName = voiceName, currentConfig = currentConfig)
                    if (cancelled) return@launch
                    onStarted()
                    pcmPlayer.play(audio = audio, speed = rate, isCancelled = { cancelled })
                    if (!cancelled) {
                        onFinished()
                    }
                } catch (quota: CloudQuotaExhaustedException) {
                    if (!cancelled) {
                        val handled =
                            currentConfig.geminiAutoFallbackOffline &&
                                onQuotaExhausted(quota.message ?: "Gemini TTS quota exhausted")
                        if (!handled) {
                            onError(quota.message ?: "Gemini TTS quota exhausted")
                        }
                    }
                } catch (ex: Exception) {
                    if (!cancelled) {
                        onError(ex.message ?: "Gemini TTS synthesis failed")
                    }
                }
            }
    }

    internal fun synthesizeWithFallback(
        text: String,
        voiceName: String,
        currentConfig: TtsCloudConfig,
    ): SynthesizedAudio {
        val primaryModel = currentConfig.geminiModel.trim().ifBlank { TtsCloudConfig.DEFAULT_GEMINI_MODEL }
        val candidates = buildModelCandidateOrder(primaryModel, currentConfig.geminiAutoFallbackModel)
        var lastQuotaError: String? = null

        for ((idx, model) in candidates.withIndex()) {
            val cacheKey = buildCacheKey(model, voiceName, currentConfig.geminiStylePrompt, text)
            audioCache.get(cacheKey)?.let { cached ->
                if (idx > 0) {
                    onStatusNotice("Using $model (cached)")
                }
                return cached
            }
            if (isModelExhausted(model) && idx < candidates.lastIndex) {
                continue
            }
            val result = requestGeminiAudio(model = model, voiceName = voiceName, text = text, currentConfig = currentConfig)
            when (result) {
                is GeminiCallResult.Success -> {
                    audioCache.put(cacheKey, result.audio)
                    if (model != primaryModel) {
                        onStatusNotice("Quota reached on $primaryModel · switched to $model")
                    } else {
                        onStatusNotice(null)
                    }
                    return result.audio
                }
                is GeminiCallResult.QuotaExceeded -> {
                    exhaustedUntilMs[model] = clockMs() + QUOTA_COOLDOWN_MS
                    lastQuotaError = result.message
                }
                is GeminiCallResult.Failure -> {
                    throw IllegalStateException(result.message)
                }
            }
        }
        throw CloudQuotaExhaustedException(
            lastQuotaError ?: "Gemini TTS rate limit reached (HTTP 429). Try again later or switch to local TTS.",
        )
    }

    private sealed interface GeminiCallResult {
        data class Success(
            val audio: SynthesizedAudio,
        ) : GeminiCallResult

        data class QuotaExceeded(
            val message: String,
        ) : GeminiCallResult

        data class Failure(
            val message: String,
        ) : GeminiCallResult
    }

    private fun requestGeminiAudio(
        model: String,
        voiceName: String,
        text: String,
        currentConfig: TtsCloudConfig,
    ): GeminiCallResult {
        val url = "$GEMINI_BASE_URL/models/$model:generateContent"
        val prompt = currentConfig.geminiStylePrompt.trim()
        val combinedText = if (prompt.isNotEmpty()) "$prompt:\n$text" else text
        val payload =
            "{\"contents\":[{\"parts\":[{\"text\":${CloudJson.quote(combinedText)}}]}]," +
                "\"generationConfig\":{\"responseModalities\":[\"AUDIO\"]," +
                "\"speechConfig\":{\"voiceConfig\":{\"prebuiltVoiceConfig\":{\"voiceName\":${CloudJson.quote(voiceName)}}}}}}"

        val response =
            httpTransport.postJson(
                url = url,
                headers = mapOf("x-goog-api-key" to currentConfig.geminiApiKey.trim()),
                jsonBody = payload,
            )

        if (response.statusCode == 429) {
            return GeminiCallResult.QuotaExceeded(extractGeminiErrorMessage(response.bodyText, response.statusCode))
        }
        if (response.statusCode !in 200..299) {
            val message = extractGeminiErrorMessage(response.bodyText, response.statusCode)
            if (message.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                message.contains("quota", ignoreCase = true)
            ) {
                return GeminiCallResult.QuotaExceeded(message)
            }
            return GeminiCallResult.Failure(message)
        }

        val parsed = parseGeminiAudioResponse(response.bodyText)
        return if (parsed != null && parsed.samples.isNotEmpty()) {
            GeminiCallResult.Success(parsed)
        } else {
            GeminiCallResult.Failure("Gemini TTS returned no audio data")
        }
    }

    private fun parseGeminiAudioResponse(body: String): SynthesizedAudio? {
        val chunks = CloudJson.findAllInlineData(body)
        if (chunks.isEmpty()) return null
        val pcmBuffer = ByteArrayOutputStream()
        var detectedMime: String? = null
        val decoder = Base64.getDecoder()

        for ((mime, dataB64) in chunks) {
            if (detectedMime == null && !mime.isNullOrBlank()) {
                detectedMime = mime
            }
            val decoded = runCatching { decoder.decode(dataB64) }.getOrNull() ?: continue
            pcmBuffer.write(decoded)
        }
        val rawBytes = pcmBuffer.toByteArray()
        if (rawBytes.isEmpty()) return null
        return CloudAudioDecoder.decodePcmOrWav(rawBytes, mimeType = detectedMime)
    }

    private fun extractGeminiErrorMessage(
        body: String,
        statusCode: Int,
    ): String {
        val msg = CloudJson.findStringField(body, "message")
        return when {
            msg != null -> "Gemini TTS ($statusCode): $msg"
            statusCode == 401 || statusCode == 403 -> "Gemini API key rejected (HTTP $statusCode)"
            statusCode == 429 -> "Gemini TTS quota exceeded (HTTP 429)"
            else -> "Gemini TTS request failed (HTTP $statusCode)"
        }
    }

    private fun selectInitialModel(currentConfig: TtsCloudConfig): String {
        val primary = currentConfig.geminiModel.trim().ifBlank { TtsCloudConfig.DEFAULT_GEMINI_MODEL }
        val candidates = buildModelCandidateOrder(primary, currentConfig.geminiAutoFallbackModel)
        return candidates.firstOrNull { !isModelExhausted(it) } ?: primary
    }

    private fun buildModelCandidateOrder(
        primary: String,
        autoFallback: Boolean,
    ): List<String> {
        if (!autoFallback) return listOf(primary)
        val alternate =
            when (primary) {
                TtsCloudConfig.DEFAULT_GEMINI_MODEL -> TtsCloudConfig.FALLBACK_GEMINI_MODEL
                TtsCloudConfig.FALLBACK_GEMINI_MODEL -> TtsCloudConfig.DEFAULT_GEMINI_MODEL
                else -> TtsCloudConfig.FALLBACK_GEMINI_MODEL
            }
        return if (alternate == primary) listOf(primary) else listOf(primary, alternate)
    }

    private fun isModelExhausted(model: String): Boolean {
        val until = exhaustedUntilMs[model] ?: return false
        if (clockMs() >= until) {
            exhaustedUntilMs.remove(model)
            return false
        }
        return true
    }

    private fun resolveVoiceName(voiceId: String?): String {
        val cleaned = voiceId?.trim().orEmpty()
        if (cleaned.isEmpty()) return DEFAULT_VOICE_NAME
        val match = GEMINI_VOICES.firstOrNull { it.id.equals(cleaned, ignoreCase = true) }
        return match?.id ?: cleaned
    }

    private fun buildCacheKey(
        model: String,
        voiceName: String,
        stylePrompt: String,
        text: String,
    ): String = "gemini|$model|$voiceName|${stylePrompt.trim()}|$text"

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
    }

    override fun release() {
        stop()
    }

    companion object {
        private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val DEFAULT_VOICE_NAME = "Kore"
        private const val QUOTA_COOLDOWN_MS = 15L * 60L * 1000L

        val GEMINI_VOICES: List<TtsVoice> =
            listOf(
                geminiVoice("Kore", TtsVoiceGender.FEMALE, "Firm, clear narrator", setOf("crisp", "adult")),
                geminiVoice("Puck", TtsVoiceGender.MALE, "Upbeat, lively voice", setOf("bright", "young")),
                geminiVoice("Charon", TtsVoiceGender.MALE, "Informative, steady voice", setOf("deep", "adult")),
                geminiVoice("Aoede", TtsVoiceGender.FEMALE, "Breezy, expressive narrator", setOf("warm", "adult")),
                geminiVoice("Fenrir", TtsVoiceGender.MALE, "Excitable, dynamic voice", setOf("bright", "adult")),
                geminiVoice("Zephyr", TtsVoiceGender.FEMALE, "Bright, friendly voice", setOf("bright", "young")),
                geminiVoice("Leda", TtsVoiceGender.FEMALE, "Youthful, gentle voice", setOf("soft", "young")),
                geminiVoice("Orus", TtsVoiceGender.MALE, "Firm, grounded narrator", setOf("deep", "adult")),
                geminiVoice("Callirrhoe", TtsVoiceGender.FEMALE, "Easy-going, calm voice", setOf("calm", "soft")),
                geminiVoice("Autonoe", TtsVoiceGender.FEMALE, "Bright, articulate voice", setOf("bright", "crisp")),
                geminiVoice("Enceladus", TtsVoiceGender.MALE, "Breathy, intimate voice", setOf("soft", "calm")),
                geminiVoice("Iapetus", TtsVoiceGender.MALE, "Clear, crisp voice", setOf("crisp", "adult")),
                geminiVoice("Umbriel", TtsVoiceGender.MALE, "Easy-going, relaxed voice", setOf("calm", "warm")),
                geminiVoice("Algieba", TtsVoiceGender.MALE, "Smooth, warm voice", setOf("warm", "adult")),
                geminiVoice("Despina", TtsVoiceGender.FEMALE, "Smooth, poised voice", setOf("warm", "adult")),
                geminiVoice("Erinome", TtsVoiceGender.FEMALE, "Clear, measured voice", setOf("crisp", "adult")),
                geminiVoice("Algenib", TtsVoiceGender.MALE, "Gravelly, seasoned voice", setOf("deep", "elder")),
                geminiVoice("Rasalgethi", TtsVoiceGender.MALE, "Informative, calm voice", setOf("calm", "adult")),
                geminiVoice("Laomedeia", TtsVoiceGender.FEMALE, "Upbeat, warm voice", setOf("bright", "warm")),
                geminiVoice("Achernar", TtsVoiceGender.FEMALE, "Soft, soothing voice", setOf("soft", "calm")),
                geminiVoice("Alnilam", TtsVoiceGender.MALE, "Firm, resonant voice", setOf("deep", "adult")),
                geminiVoice("Schedar", TtsVoiceGender.MALE, "Even, steady narrator", setOf("calm", "adult")),
                geminiVoice("Gacrux", TtsVoiceGender.FEMALE, "Mature, poised narrator", setOf("warm", "elder")),
                geminiVoice("Pulcherrima", TtsVoiceGender.FEMALE, "Forward, clear voice", setOf("crisp", "adult")),
                geminiVoice("Achird", TtsVoiceGender.MALE, "Friendly, conversational voice", setOf("warm", "young")),
                geminiVoice("Zubenelgenubi", TtsVoiceGender.MALE, "Casual, natural voice", setOf("calm", "adult")),
                geminiVoice("Vindemiatrix", TtsVoiceGender.FEMALE, "Gentle, calm voice", setOf("soft", "calm")),
                geminiVoice("Sadachbia", TtsVoiceGender.MALE, "Lively, expressive voice", setOf("bright", "young")),
                geminiVoice("Sadaltager", TtsVoiceGender.MALE, "Knowledgeable, measured voice", setOf("calm", "elder")),
                geminiVoice("Sulafat", TtsVoiceGender.FEMALE, "Warm, comforting narrator", setOf("warm", "adult")),
            )

        private fun geminiVoice(
            name: String,
            gender: TtsVoiceGender,
            description: String,
            traits: Set<String>,
        ): TtsVoice =
            TtsVoice(
                id = name,
                name = "$name (Gemini)", // i18n-ignore
                locale = Locale.ROOT.toLanguageTag().ifBlank { "mul" },
                engine = TtsEngineType.GEMINI_TTS,
                gender = gender,
                description = description,
                traits = traits,
            )
    }
}
