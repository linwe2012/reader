package com.linleon.reader.model

/** Speech synthesis engine backend. */
enum class TtsEngineType {
    ANDROID_TTS,
    SHERPA_ONNX,
    GEMINI_TTS,
    OPENAI_COMPATIBLE,
}

/** Playback lifecycle for read-aloud listening. */
enum class TtsPlaybackState {
    IDLE,
    BUFFERING,
    PLAYING,
    PAUSED,
    ERROR,
}

/** Known or inferred voice gender for filtering and automatic character casting. */
enum class TtsVoiceGender {
    UNKNOWN,
    FEMALE,
    MALE,
}

/** Selectable voice exposed by Android TTS or an offline voice pack. */
data class TtsVoice(
    val id: String,
    val name: String,
    val locale: String,
    val engine: TtsEngineType,
    val gender: TtsVoiceGender = TtsVoiceGender.UNKNOWN,
    val description: String? = null,
    val traits: Set<String> = emptySet(),
)

/** Downloadable offline neural voice pack (Piper / Kokoro-82M) stored in private storage. */
data class TtsVoicePack(
    val id: String,
    val name: String,
    val modelFamily: String,
    val locale: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val isInstalled: Boolean = false,
    val localDirPath: String? = null,
)

/** Sentence utterance mapped to a Readium locator for synchronized highlighting. */
data class TtsSentence(
    val index: Int,
    val text: String,
    val locator: LocatorData,
    val startOffset: Int = 0,
)

/** Installed Android TextToSpeech engine package and display label. */
data class TtsAndroidEngineInfo(
    val packageName: String,
    val label: String,
)

/** Runtime configuration for Bring-Your-Own-Key cloud TTS engines (Gemini & OpenAI-compatible). */
data class TtsCloudConfig(
    val geminiApiKey: String = "",
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val geminiStylePrompt: String = "",
    val geminiAutoFallbackModel: Boolean = true,
    val geminiAutoFallbackOffline: Boolean = true,
    val geminiBatchMaxChars: Int = DEFAULT_GEMINI_BATCH_MAX_CHARS,
    val openAiBaseUrl: String = DEFAULT_OPENAI_BASE_URL,
    val openAiApiKey: String = "",
    val openAiModel: String = DEFAULT_OPENAI_MODEL,
    val openAiCustomVoice: String = "",
) {
    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-3.8-flash-tts"
        const val FALLBACK_GEMINI_MODEL = "gemini-3.8-flash-lite-tts"
        const val DEFAULT_GEMINI_BATCH_MAX_CHARS = 1800
        val DEFAULT_OPENAI_BASE_URL: String = "https://" + "api.openai.com/v1"
        const val DEFAULT_OPENAI_MODEL = "tts-1"
        val GEMINI_MODEL_PRESETS = listOf(DEFAULT_GEMINI_MODEL, FALLBACK_GEMINI_MODEL)
        val OPENAI_MODEL_PRESETS = listOf("tts-1", "tts-1-hd", "gpt-4o-mini-tts", "kokoro")
    }
}

/** Immutable state snapshot for TTS controls. */
data class TtsUiState(
    val bookId: BookId? = null,
    val playbackState: TtsPlaybackState = TtsPlaybackState.IDLE,
    val engineType: TtsEngineType = TtsEngineType.ANDROID_TTS,
    val availableAndroidEngines: List<TtsAndroidEngineInfo> = emptyList(),
    val selectedAndroidEnginePackage: String? = null,
    val selectedVoiceId: String? = null,
    val selectedLanguageTag: String = "",
    val multilingualMode: Boolean = true,
    val stripQuotesAndSymbols: Boolean = true,
    val availableVoices: List<TtsVoice> = emptyList(),
    val voicePacks: List<TtsVoicePack> = emptyList(),
    val speechRate: Float = DEFAULT_SPEECH_RATE,
    val pitch: Float = DEFAULT_PITCH,
    val sleepTimerRemainingMinutes: Int? = null,
    val currentSentence: TtsSentence? = null,
    val activeWordStart: Int? = null,
    val activeWordEnd: Int? = null,
    val sentenceIndex: Int = 0,
    val totalSentences: Int = 0,
    val activeSpeakerLabel: String? = null,
    val bookCast: List<BookCharacterVoice> = emptyList(),
    val isScanningCast: Boolean = false,
    val downloadingPackId: String? = null,
    val downloadingPackProgress: Float? = null,
    val cloudAudioCacheBytes: Long = 0L,
    val statusNotice: String? = null,
    val errorMessage: String? = null,
) {
    companion object {
        const val MIN_RATE = 0.5f
        const val MAX_RATE = 3.0f
        const val DEFAULT_SPEECH_RATE = 1.0f
        const val MIN_PITCH = 0.5f
        const val MAX_PITCH = 2.0f
        const val DEFAULT_PITCH = 1.0f
    }
}

private val speechWhitespace = Regex("[\\s\\p{Z}]+")

fun normalizeSpeechMatch(text: String): String = text.trim().replace(speechWhitespace, " ")

/** Prefer the exact document. Readium may add a publication root to a relative path. */
fun <T> List<T>.speechChapterIndices(
    target: String,
    allowRelative: Boolean = true,
    href: (T) -> String,
): List<Int> {
    val chapter = target.substringBefore('#').trimStart('/')
    if (chapter.isBlank()) return emptyList()
    val exact = mutableListOf<Int>()
    val relative = mutableListOf<Int>()
    var relativePath: String? = null
    var ambiguous = false
    forEachIndexed { index, item ->
        val path = href(item).substringBefore('#').trimStart('/')
        if (path == chapter) {
            exact.add(index)
        } else if (
            allowRelative && exact.isEmpty() && path.isNotBlank() &&
            (path.endsWith("/$chapter") || chapter.endsWith("/$path"))
        ) {
            if (relativePath == null) relativePath = path
            if (relativePath != path) ambiguous = true
            relative.add(index)
        }
    }
    return exact.ifEmpty { if (ambiguous) emptyList() else relative }
}
