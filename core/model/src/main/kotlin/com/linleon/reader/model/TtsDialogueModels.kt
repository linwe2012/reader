package com.linleon.reader.model

/** Assignable TTS voice slots for narration and AI-attributed dialogue characters. */
enum class TtsVoiceSlot {
    NARRATOR,
    MALE_1,
    MALE_2,
    FEMALE_1,
    FEMALE_2,
}

/** Coarse speaker gender inferred by on-device AI for mapping characters to voice slots. */
enum class DialogueGender {
    MALE,
    FEMALE,
    UNKNOWN,
}

/** Dialogue delivery tone inferred by on-device AI for optional pitch and speed modulation. */
enum class DialogueTone(
    val pitchDelta: Float,
    val rateMultiplier: Float,
) {
    NEUTRAL(0f, 1.0f),
    CALM(-0.04f, 0.96f),
    EXCITED(0.10f, 1.07f),
    ANGRY(-0.06f, 1.08f),
    WHISPER(-0.08f, 0.90f),
    SAD(-0.09f, 0.92f),
}

/** Separate TTS AI dialogue attribution configuration and character voice slot bindings. */
data class TtsDialogueConfig(
    val enabled: Boolean = false,
    val toneModulationEnabled: Boolean = true,
    val backend: LocalAiBackend = LocalAiBackend.AUTO,
    val modelId: String? = null,
    val male1VoiceId: String? = null,
    val male2VoiceId: String? = null,
    val female1VoiceId: String? = null,
    val female2VoiceId: String? = null,
) {
    val hasAnyCharacterVoice: Boolean
        get() =
            !male1VoiceId.isNullOrBlank() ||
                !male2VoiceId.isNullOrBlank() ||
                !female1VoiceId.isNullOrBlank() ||
                !female2VoiceId.isNullOrBlank()

    fun voiceIdFor(slot: TtsVoiceSlot): String? =
        when (slot) {
            TtsVoiceSlot.NARRATOR -> null
            TtsVoiceSlot.MALE_1 -> male1VoiceId?.takeIf { it.isNotBlank() } ?: male2VoiceId?.takeIf { it.isNotBlank() }
            TtsVoiceSlot.MALE_2 -> male2VoiceId?.takeIf { it.isNotBlank() } ?: male1VoiceId?.takeIf { it.isNotBlank() }
            TtsVoiceSlot.FEMALE_1 -> female1VoiceId?.takeIf { it.isNotBlank() } ?: female2VoiceId?.takeIf { it.isNotBlank() }
            TtsVoiceSlot.FEMALE_2 -> female2VoiceId?.takeIf { it.isNotBlank() } ?: female1VoiceId?.takeIf { it.isNotBlank() }
        }
}

/** Coarse speaker age bracket inferred by on-device AI for auto-casting. */
enum class DialogueAgeGroup {
    UNKNOWN,
    CHILD,
    YOUNG,
    ADULT,
    ELDER,
}

/** Coarse voice timbre inferred by on-device AI for matching curated TTS voices. */
enum class DialogueVoiceTimbre {
    NEUTRAL,
    WARM,
    BRIGHT,
    DEEP,
    SOFT,
    CRISP,
}

/** Stabilized per-book speaker profile and voice assignment persisted across sessions. */
data class BookCharacterVoice(
    val canonicalName: String,
    val gender: DialogueGender,
    val slot: TtsVoiceSlot,
    val ageGroup: DialogueAgeGroup = DialogueAgeGroup.UNKNOWN,
    val timbre: DialogueVoiceTimbre = DialogueVoiceTimbre.NEUTRAL,
    val pitchBias: Float = 0f,
    val assignedVoiceId: String? = null,
    val aliases: List<String> = emptyList(),
)

/** Evidence snippets gathered locally for a candidate character in a book. */
data class CastEvidenceCandidate(
    val name: String,
    val snippets: List<String>,
)

/** Structured character voice profile returned by on-device AI cast profiling. */
data class CastCharacterProfile(
    val canonicalName: String,
    val aliases: List<String> = emptyList(),
    val gender: DialogueGender = DialogueGender.UNKNOWN,
    val ageGroup: DialogueAgeGroup = DialogueAgeGroup.UNKNOWN,
    val timbre: DialogueVoiceTimbre = DialogueVoiceTimbre.NEUTRAL,
    val pitchBias: Float = 0f,
)

/** Result of profiling a book's recurring cast for automatic voice assignment. */
data class CastProfileResult(
    val success: Boolean,
    val profiles: List<CastCharacterProfile> = emptyList(),
    val backendUsed: String = "",
    val errorMessage: String? = null,
)

/** Cached attribution for a single quoted span inside a sentence. */
data class CachedQuoteAttribution(
    val quoteIndex: Int,
    val speakerName: String,
    val gender: DialogueGender,
    val slot: TtsVoiceSlot,
    val tone: DialogueTone = DialogueTone.NEUTRAL,
)

/** Quote input passed in a lookahead batch to the on-device AI advisor. */
data class DialogueBatchQuote(
    val quoteId: String,
    val quoteIndex: Int,
    val text: String,
)

/** Sentence/paragraph context with its extracted quoted spans for batch AI speaker attribution. */
data class DialogueBatchItem(
    val sentenceHash: String,
    val text: String,
    val quotes: List<DialogueBatchQuote>,
)

/** Per-quote speaker and tone attribution returned by the on-device AI advisor. */
data class DialogueQuoteAttribution(
    val quoteId: String,
    val speakerName: String,
    val gender: DialogueGender,
    val tone: DialogueTone = DialogueTone.NEUTRAL,
)

/** Result of analyzing a lookahead batch of dialogue sentences. */
data class DialogueBatchResult(
    val success: Boolean,
    val attributions: List<DialogueQuoteAttribution> = emptyList(),
    val backendUsed: String = "",
    val errorMessage: String? = null,
)
