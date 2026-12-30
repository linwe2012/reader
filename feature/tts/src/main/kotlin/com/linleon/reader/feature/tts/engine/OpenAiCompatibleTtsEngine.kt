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
import java.util.Locale

/**
 * OpenAI-compatible `/v1/audio/speech` TTS engine.
 *
 * Works with OpenAI (`https://api.openai.com/v1`), Groq, Together, DeepInfra, and self-hosted
 * OpenAI-compatible bridges (Kokoro-FastAPI, Speaches, OpenedAI-Speech, Edge-TTS proxies).
 * API key is optional so local LAN / self-hosted servers without auth work seamlessly.
 */
class OpenAiCompatibleTtsEngine(
    private val audioCache: CloudTtsAudioCache,
    private val httpTransport: CloudTtsHttpTransport = UrlConnectionCloudTtsHttpTransport(),
    private val pcmPlayer: PcmAudioPlayer = AndroidAudioTrackPcmPlayer(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : SpeechSynthesisEngine {
    override val engineType: TtsEngineType = TtsEngineType.OPENAI_COMPATIBLE

    @Volatile
    private var config: TtsCloudConfig = TtsCloudConfig()

    @Volatile
    private var cancelled = false

    private var activeJob: Job? = null
    private var prefetchJob: Job? = null

    fun updateConfig(newConfig: TtsCloudConfig) {
        config = newConfig
    }

    override fun isReady(): Boolean {
        val baseUrl = config.openAiBaseUrl.trim()
        if (baseUrl.isEmpty()) return false
        val isOfficialOpenAi = baseUrl.contains("api.openai.com", ignoreCase = true)
        return !isOfficialOpenAi || config.openAiApiKey.isNotBlank()
    }

    override fun lastInitError(): String? {
        val baseUrl = config.openAiBaseUrl.trim()
        if (baseUrl.isEmpty()) {
            return "Set an OpenAI-compatible base URL in TTS settings"
        }
        val isOfficialOpenAi = baseUrl.contains("api.openai.com", ignoreCase = true)
        if (isOfficialOpenAi && config.openAiApiKey.isBlank()) {
            return "Add your OpenAI API key or point Base URL to a local OpenAI-compatible TTS server"
        }
        return null
    }

    override fun availableVoices(): List<TtsVoice> {
        val custom = config.openAiCustomVoice.trim()
        if (custom.isEmpty() || PRESET_VOICES.any { it.id.equals(custom, ignoreCase = true) }) {
            return PRESET_VOICES
        }
        val customVoice =
            TtsVoice(
                id = custom,
                name = "$custom (Custom)", // i18n-ignore
                locale = "mul",
                engine = TtsEngineType.OPENAI_COMPATIBLE,
                gender = TtsVoiceGender.UNKNOWN,
                description = "Custom OpenAI-compatible voice ID",
            )
        return listOf(customVoice) + PRESET_VOICES
    }

    override fun prefetch(
        sentence: TtsSentence,
        voiceId: String?,
        rate: Float,
        pitch: Float,
    ) {
        val text = sentence.text.trim()
        if (text.isEmpty() || !isReady()) return
        val currentConfig = config
        val voice = resolveVoice(voiceId, currentConfig)
        val clampedSpeed = rate.coerceIn(MIN_OPENAI_SPEED, MAX_OPENAI_SPEED)
        val cacheKey = buildCacheKey(currentConfig, voice, clampedSpeed, text)
        if (audioCache.get(cacheKey) != null) return
        prefetchJob?.cancel()
        prefetchJob =
            scope.launch {
                runCatching {
                    synthesize(text = text, voice = voice, speed = clampedSpeed, currentConfig = currentConfig)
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
        val initError = lastInitError()
        if (initError != null) {
            onError(initError)
            return
        }
        val text = sentence.text.trim()
        if (text.isEmpty()) {
            onFinished()
            return
        }
        val voice = resolveVoice(voiceId, currentConfig)
        val clampedSpeed = rate.coerceIn(MIN_OPENAI_SPEED, MAX_OPENAI_SPEED)
        activeJob =
            scope.launch {
                try {
                    val audio =
                        synthesize(
                            text = text,
                            voice = voice,
                            speed = clampedSpeed,
                            currentConfig = currentConfig,
                        )
                    if (cancelled) return@launch
                    onStarted()
                    pcmPlayer.play(audio = audio, speed = 1.0f, isCancelled = { cancelled })
                    if (!cancelled) {
                        onFinished()
                    }
                } catch (ex: Exception) {
                    if (!cancelled) {
                        onError(ex.message ?: "OpenAI-compatible TTS synthesis failed")
                    }
                }
            }
    }

    internal fun synthesize(
        text: String,
        voice: String,
        speed: Float,
        currentConfig: TtsCloudConfig,
    ): SynthesizedAudio {
        val cacheKey = buildCacheKey(currentConfig, voice, speed, text)
        audioCache.get(cacheKey)?.let { return it }

        val endpoint = normalizeSpeechEndpoint(currentConfig.openAiBaseUrl)
        val model = currentConfig.openAiModel.trim().ifBlank { TtsCloudConfig.DEFAULT_OPENAI_MODEL }
        val headers =
            buildMap {
                val key = currentConfig.openAiApiKey.trim()
                if (key.isNotEmpty()) {
                    put("Authorization", "Bearer $key")
                }
            }

        var response = postSpeech(endpoint, headers, model, voice, text, speed, responseFormat = "pcm")
        // Some self-hosted OpenAI-compatible servers only support WAV and reject "pcm" with 400/422.
        if (response.statusCode == 400 || response.statusCode == 422) {
            val wavRetry = postSpeech(endpoint, headers, model, voice, text, speed, responseFormat = "wav")
            if (wavRetry.statusCode in 200..299) {
                response = wavRetry
            }
        }
        if (response.statusCode !in 200..299) {
            throw IllegalStateException(extractErrorMessage(response))
        }
        val audio =
            CloudAudioDecoder.decodePcmOrWav(
                bytes = response.body,
                mimeType = response.contentType,
                defaultSampleRate = CloudAudioDecoder.DEFAULT_SAMPLE_RATE,
            )
        if (audio.samples.isEmpty()) {
            throw IllegalStateException("TTS server returned empty audio")
        }
        audioCache.put(cacheKey, audio)
        return audio
    }

    private fun postSpeech(
        endpoint: String,
        headers: Map<String, String>,
        model: String,
        voice: String,
        text: String,
        speed: Float,
        responseFormat: String,
    ): CloudHttpResponse {
        val speedLiteral = String.format(Locale.US, "%.2f", speed.toDouble())
        val body =
            "{\"model\":${CloudJson.quote(model)}," +
                "\"input\":${CloudJson.quote(text)}," +
                "\"voice\":${CloudJson.quote(voice)}," +
                "\"response_format\":${CloudJson.quote(responseFormat)}," +
                "\"speed\":$speedLiteral}"
        return httpTransport.postJson(
            url = endpoint,
            headers = headers,
            jsonBody = body,
        )
    }

    private fun extractErrorMessage(response: CloudHttpResponse): String {
        val parsed = CloudJson.findStringField(response.bodyText, "message", "detail", "error")
        return when {
            parsed != null -> "OpenAI TTS (${response.statusCode}): $parsed"
            response.statusCode == 401 || response.statusCode == 403 ->
                "OpenAI TTS authentication failed (HTTP ${response.statusCode})"
            response.statusCode == 429 -> "OpenAI TTS rate limit exceeded (HTTP 429)"
            else -> "OpenAI TTS request failed (HTTP ${response.statusCode})"
        }
    }

    private fun resolveVoice(
        voiceId: String?,
        currentConfig: TtsCloudConfig,
    ): String =
        voiceId?.trim()?.takeIf { it.isNotEmpty() }
            ?: currentConfig.openAiCustomVoice.trim().takeIf { it.isNotEmpty() }
            ?: DEFAULT_VOICE

    private fun buildCacheKey(
        currentConfig: TtsCloudConfig,
        voice: String,
        speed: Float,
        text: String,
    ): String {
        val endpoint = normalizeSpeechEndpoint(currentConfig.openAiBaseUrl)
        val model = currentConfig.openAiModel.trim().ifBlank { TtsCloudConfig.DEFAULT_OPENAI_MODEL }
        val speedBucket = kotlin.math.round(speed * 100f).toInt()
        return "openai|$endpoint|$model|$voice|$speedBucket|$text"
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
    }

    override fun release() {
        stop()
    }

    companion object {
        private const val DEFAULT_VOICE = "alloy"
        private const val MIN_OPENAI_SPEED = 0.25f
        private const val MAX_OPENAI_SPEED = 4.0f

        fun normalizeSpeechEndpoint(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return "${TtsCloudConfig.DEFAULT_OPENAI_BASE_URL}/audio/speech"
            if (trimmed.endsWith("/audio/speech", ignoreCase = true)) {
                return trimmed
            }
            val afterScheme = trimmed.substringAfter("://", missingDelimiterValue = "")
            return if (afterScheme.isNotEmpty() && !afterScheme.contains('/')) {
                "$trimmed/v1/audio/speech"
            } else {
                "$trimmed/audio/speech"
            }
        }

        val PRESET_VOICES: List<TtsVoice> =
            listOf(
                openAiVoice("alloy", TtsVoiceGender.UNKNOWN, "Neutral, balanced voice", setOf("calm", "adult")),
                openAiVoice("ash", TtsVoiceGender.MALE, "Clear, expressive male voice", setOf("crisp", "adult")),
                openAiVoice("ballad", TtsVoiceGender.MALE, "Warm, storytelling male voice", setOf("warm", "adult")),
                openAiVoice("coral", TtsVoiceGender.FEMALE, "Warm, natural female voice", setOf("warm", "adult")),
                openAiVoice("echo", TtsVoiceGender.MALE, "Smooth, steady male voice", setOf("calm", "adult")),
                openAiVoice("fable", TtsVoiceGender.UNKNOWN, "Expressive narrative voice", setOf("bright", "adult")),
                openAiVoice("nova", TtsVoiceGender.FEMALE, "Bright, friendly female voice", setOf("bright", "young")),
                openAiVoice("onyx", TtsVoiceGender.MALE, "Deep, authoritative male voice", setOf("deep", "adult")),
                openAiVoice("sage", TtsVoiceGender.FEMALE, "Calm, thoughtful female voice", setOf("calm", "soft")),
                openAiVoice("shimmer", TtsVoiceGender.FEMALE, "Clear, gentle female voice", setOf("soft", "young")),
                openAiVoice("verse", TtsVoiceGender.MALE, "Dynamic, versatile male voice", setOf("bright", "adult")),
            )

        private fun openAiVoice(
            id: String,
            gender: TtsVoiceGender,
            description: String,
            traits: Set<String>,
        ): TtsVoice =
            TtsVoice(
                id = id,
                name = id.replaceFirstChar { it.uppercaseChar() }, // i18n-ignore
                locale = "mul",
                engine = TtsEngineType.OPENAI_COMPATIBLE,
                gender = gender,
                description = description,
                traits = traits,
            )
    }
}
