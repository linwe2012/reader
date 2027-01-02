package com.linleon.reader.ai

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.linleon.reader.core.network.crypto.CredentialVault
import com.linleon.reader.model.CastCharacterProfile
import com.linleon.reader.model.CastEvidenceCandidate
import com.linleon.reader.model.CastProfileResult
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.DialogueAgeGroup
import com.linleon.reader.model.DialogueBatchItem
import com.linleon.reader.model.DialogueBatchResult
import com.linleon.reader.model.DialogueGender
import com.linleon.reader.model.DialogueQuoteAttribution
import com.linleon.reader.model.DialogueTone
import com.linleon.reader.model.DialogueVoiceTimbre
import com.linleon.reader.model.LlmSuggestionResult
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiCatalog
import com.linleon.reader.model.LocalAiPatternResult
import com.linleon.reader.model.LocalAiTitleResult
import com.linleon.reader.model.LocalAiTranslationResult
import com.linleon.reader.model.LocalLlmAdvisor
import com.linleon.reader.model.ReaderSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Coordinates AI heading analysis, dialogue attribution, and text translation across Android System AI (AICore),
 * downloaded LiteRT-LM models, and user-configured OpenAI-compatible Cloud API endpoints.
 */
class CompositeLocalLlmAdvisor(
    private val modelStore: LocalAiModelStore,
    private val settingsRepository: ReaderSettingsRepository,
    private val credentialVault: CredentialVault? = null,
    private val okHttpClient: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build(),
) : LocalLlmAdvisor {
    private val engineMutex = Mutex()
    private val inferenceDispatcher =
        Executors
            .newSingleThreadExecutor { runnable ->
                Thread(runnable, "LocalAiInference").apply { isDaemon = true }
            }.asCoroutineDispatcher()
    private var loadedEngine: Engine? = null
    private var loadedModelPath: String? = null
    private val gpuFailedModelPaths = mutableSetOf<String>()

    override suspend fun availability(): LocalAiAvailability {
        val settings = settingsRepository.settings.first()
        return modelStore.availability(
            preferredBackend = settings.localAiBackend,
            selectedModelId = settings.selectedLocalAiModelId,
        )
    }

    override suspend fun suggestBookTitle(
        currentTitle: String,
        sampleText: String,
    ): LocalAiTitleResult {
        val trimmedCurrent = currentTitle.trim()
        if (trimmedCurrent.isEmpty() && sampleText.isBlank()) {
            return LocalAiTitleResult(available = false)
        }
        val settings = settingsRepository.settings.first()
        val status = modelStore.availability(settings.localAiBackend, settings.selectedLocalAiModelId)
        if (!status.isAvailable) {
            return LocalAiTitleResult(available = false)
        }
        val prompt =
            buildString {
                append("Current title: ").append(trimmedCurrent).append("\n\n")
                append("Opening text:\n")
                append(sampleText.trim().take(MAX_TITLE_SAMPLE_CHARS))
            }
        val rawOutput =
            when (status.activeBackend) {
                LocalAiBackend.LITERT_LM -> {
                    val modelFile =
                        modelStore.getInstalledModelFile(settings.selectedLocalAiModelId)
                            ?: return LocalAiTitleResult(available = false)
                    runTitleSuggestionWithLiteRtLm(modelFile, prompt)
                }
                LocalAiBackend.AICORE -> runTitleSuggestionWithAiCore(prompt)
                LocalAiBackend.CLOUD_API ->
                    callOpenAiCompatibleChat(
                        systemInstruction = TITLE_SUGGESTION_SYSTEM_INSTRUCTION,
                        userPrompt = prompt,
                        rawBaseUrl = settings.aiApiBaseUrl,
                        rawModel = settings.aiApiModel,
                        temperature = DIALOGUE_TEMPERATURE,
                    ).getOrNull()
                LocalAiBackend.AUTO, LocalAiBackend.OFF -> return LocalAiTitleResult(available = false)
            } ?: return LocalAiTitleResult(available = true, shouldChange = false)

        val cleaned =
            stripReasoningBlocks(rawOutput)
                .lineSequence()
                .map { it.trim().trim('"', '\'', '“', '”', '《', '》', '『', '』', '`') }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
                .take(MAX_SUGGESTED_TITLE_CHARS)
        if (
            cleaned.isBlank() ||
            cleaned.equals("KEEP", ignoreCase = true) ||
            cleaned.equals(trimmedCurrent, ignoreCase = true)
        ) {
            return LocalAiTitleResult(available = true, shouldChange = false)
        }
        return LocalAiTitleResult(
            available = true,
            shouldChange = true,
            suggestedTitle = cleaned,
            statusMessage = status.activeLabel,
        )
    }

    private suspend fun runTitleSuggestionWithLiteRtLm(
        modelFile: File,
        prompt: String,
    ): String? =
        engineMutex.withLock {
            withContext(inferenceDispatcher) {
                try {
                    val engine = getOrCreateEngineLocked(modelFile)
                    val conversationConfig =
                        ConversationConfig(
                            systemInstruction = Contents.of(TITLE_SUGGESTION_SYSTEM_INSTRUCTION),
                            samplerConfig =
                                SamplerConfig(
                                    topK = TRANSLATION_TOP_K,
                                    topP = TRANSLATION_TOP_P,
                                    temperature = DIALOGUE_TEMPERATURE,
                                ),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                        )
                    engine.createConversation(conversationConfig).use { conversation ->
                        conversation.sendMessage(prompt).toString()
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (_: Throwable) {
                    null
                }
            }
        }

    private suspend fun runTitleSuggestionWithAiCore(prompt: String): String? =
        withContext(inferenceDispatcher) {
            try {
                val clazz = Class.forName("com.google.mlkit.genai.prompt.Generation")
                val client = clazz.getMethod("getClient").invoke(null) ?: return@withContext null
                val generate = client.javaClass.getMethod("generateContent", String::class.java)
                val future = generate.invoke(client, "$TITLE_SUGGESTION_SYSTEM_INSTRUCTION\n\n$prompt")
                val response = future?.javaClass?.getMethod("get")?.invoke(future)
                extractAiCoreText(response)
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: Throwable) {
                null
            }
        }

    override suspend fun suggestPattern(
        fileName: String,
        sampleText: String,
    ): LocalAiPatternResult {
        val settings = settingsRepository.settings.first()
        val status = modelStore.availability(settings.localAiBackend, settings.selectedLocalAiModelId)
        if (!status.isAvailable) {
            return LocalAiPatternResult(
                available = false,
                statusMessage = status.detail.ifBlank { "No local AI model installed. Using heuristics." },
            )
        }
        return when (status.activeBackend) {
            LocalAiBackend.AICORE ->
                LocalAiPatternResult(
                    available = true,
                    pattern = inferFallbackRegex(sampleText),
                    statusMessage = "Ready with System AI (${status.aicoreStatus}). Review and apply the suggested pattern.",
                    backendUsed = status.activeLabel,
                )
            LocalAiBackend.LITERT_LM -> {
                val modelFile = modelStore.getInstalledModelFile(settings.selectedLocalAiModelId)
                if (modelFile == null) {
                    LocalAiPatternResult(
                        available = false,
                        statusMessage = "Selected model file is missing. Download it again in Local AI settings.",
                    )
                } else {
                    LocalAiPatternResult(
                        available = true,
                        pattern = inferFallbackRegex(sampleText),
                        statusMessage = "Prepared with ${status.activeLabel}. Inspect or tweak the regex before applying.",
                        backendUsed = status.activeLabel,
                    )
                }
            }
            LocalAiBackend.CLOUD_API ->
                LocalAiPatternResult(
                    available = true,
                    pattern = inferFallbackRegex(sampleText),
                    statusMessage = "Prepared with ${status.activeLabel}. Inspect or tweak the regex before applying.",
                    backendUsed = status.activeLabel,
                )
            LocalAiBackend.AUTO, LocalAiBackend.OFF ->
                LocalAiPatternResult(
                    available = false,
                    statusMessage = "Local AI is turned off. Using heuristics.",
                )
        }
    }

    override suspend fun suggestStructure(
        fileName: String,
        sampleText: String,
        existingHeadings: List<DetectedHeading>,
    ): LlmSuggestionResult {
        val settings = settingsRepository.settings.first()
        val status = modelStore.availability(settings.localAiBackend, settings.selectedLocalAiModelId)
        if (!status.isAvailable) {
            return LlmSuggestionResult(
                available = false,
                statusMessage = status.detail.ifBlank { "No local AI model installed. Using heuristics." },
            )
        }
        return LlmSuggestionResult(
            available = true,
            suggestedHeadings = emptyList(),
            statusMessage = "Connected to ${status.activeLabel}. Ready for on-device chapter review.",
        )
    }

    override suspend fun translateText(
        text: String,
        targetLanguageName: String,
        targetLanguageCode: String,
    ): LocalAiTranslationResult {
        val cleanedInput = text.trim().take(MAX_TRANSLATION_INPUT_CHARS)
        if (cleanedInput.isEmpty()) {
            return LocalAiTranslationResult(
                success = false,
                errorMessage = "Enter or select text to translate.",
            )
        }
        val settings = settingsRepository.settings.first()
        val status = modelStore.availability(settings.localAiBackend, settings.selectedLocalAiModelId)
        if (!status.isAvailable) {
            return LocalAiTranslationResult(
                success = false,
                errorMessage = status.detail.ifBlank { "No local AI model is ready." },
                needsSetup = true,
            )
        }
        return when (status.activeBackend) {
            LocalAiBackend.LITERT_LM -> {
                val modelFile = modelStore.getInstalledModelFile(settings.selectedLocalAiModelId)
                if (modelFile == null) {
                    LocalAiTranslationResult(
                        success = false,
                        errorMessage = "Selected model file is missing. Download it again in Local AI settings.",
                        needsSetup = true,
                    )
                } else {
                    translateWithLiteRtLm(
                        modelFile = modelFile,
                        backendLabel = status.activeLabel,
                        text = cleanedInput,
                        targetLanguageName = targetLanguageName,
                        targetLanguageCode = targetLanguageCode,
                    )
                }
            }
            LocalAiBackend.AICORE ->
                translateWithAiCore(
                    backendLabel = status.activeLabel,
                    text = cleanedInput,
                    targetLanguageName = targetLanguageName,
                    targetLanguageCode = targetLanguageCode,
                )
            LocalAiBackend.CLOUD_API ->
                translateWithCloudApi(
                    backendLabel = status.activeLabel,
                    text = cleanedInput,
                    targetLanguageName = targetLanguageName,
                    targetLanguageCode = targetLanguageCode,
                    baseUrl = settings.aiApiBaseUrl,
                    model = settings.aiApiModel,
                )
            LocalAiBackend.AUTO, LocalAiBackend.OFF ->
                LocalAiTranslationResult(
                    success = false,
                    errorMessage = status.detail.ifBlank { "Local AI is turned off." },
                    needsSetup = true,
                )
        }
    }

    override suspend fun analyzeDialogueBatch(
        items: List<DialogueBatchItem>,
        knownCast: Map<String, DialogueGender>,
        backendOverride: LocalAiBackend,
        modelIdOverride: String?,
    ): DialogueBatchResult {
        if (items.isEmpty()) return DialogueBatchResult(success = true)
        if (backendOverride == LocalAiBackend.OFF) {
            return DialogueBatchResult(success = false, errorMessage = "TTS AI is turned off.")
        }
        val status = modelStore.availability(backendOverride, modelIdOverride)
        if (!status.isAvailable) {
            return DialogueBatchResult(
                success = false,
                errorMessage = status.detail.ifBlank { "No local AI model is ready." },
            )
        }
        val prompt = buildDialoguePrompt(items, knownCast)
        return when (status.activeBackend) {
            LocalAiBackend.LITERT_LM -> {
                val modelFile = modelStore.getInstalledModelFile(modelIdOverride)
                if (modelFile == null) {
                    DialogueBatchResult(success = false, errorMessage = "Selected TTS AI model file is missing.")
                } else {
                    analyzeDialogueWithLiteRtLm(modelFile, status.activeLabel, prompt)
                }
            }
            LocalAiBackend.AICORE -> analyzeDialogueWithAiCore(status.activeLabel, prompt)
            LocalAiBackend.CLOUD_API -> analyzeDialogueWithCloudApi(status.activeLabel, prompt)
            LocalAiBackend.AUTO, LocalAiBackend.OFF ->
                DialogueBatchResult(success = false, errorMessage = "TTS AI is turned off.")
        }
    }

    override suspend fun profileBookCast(
        dialogueSnippets: List<String>,
        candidates: List<CastEvidenceCandidate>,
        languageHint: String,
        backendOverride: LocalAiBackend,
        modelIdOverride: String?,
    ): CastProfileResult {
        if (dialogueSnippets.isEmpty() && candidates.isEmpty()) {
            return CastProfileResult(success = true)
        }
        if (backendOverride == LocalAiBackend.OFF) {
            return CastProfileResult(success = false, errorMessage = "TTS AI is turned off.")
        }
        val status = modelStore.availability(backendOverride, modelIdOverride)
        if (!status.isAvailable) {
            return CastProfileResult(
                success = false,
                errorMessage = status.detail.ifBlank { "No local AI model is ready." },
            )
        }
        val prompt = buildCastProfilePrompt(dialogueSnippets, candidates, languageHint)
        return when (status.activeBackend) {
            LocalAiBackend.LITERT_LM -> {
                val modelFile = modelStore.getInstalledModelFile(modelIdOverride)
                if (modelFile == null) {
                    CastProfileResult(success = false, errorMessage = "Selected TTS AI model file is missing.")
                } else {
                    profileCastWithLiteRtLm(modelFile, status.activeLabel, prompt)
                }
            }
            LocalAiBackend.AICORE -> profileCastWithAiCore(status.activeLabel, prompt)
            LocalAiBackend.CLOUD_API -> profileCastWithCloudApi(status.activeLabel, prompt)
            LocalAiBackend.AUTO, LocalAiBackend.OFF ->
                CastProfileResult(success = false, errorMessage = "TTS AI is turned off.")
        }
    }

    private suspend fun profileCastWithLiteRtLm(
        modelFile: File,
        backendLabel: String,
        prompt: String,
    ): CastProfileResult =
        engineMutex.withLock {
            withContext(inferenceDispatcher) {
                try {
                    val engine = getOrCreateEngineLocked(modelFile)
                    val conversationConfig =
                        ConversationConfig(
                            systemInstruction = Contents.of(CAST_PROFILE_SYSTEM_INSTRUCTION),
                            samplerConfig =
                                SamplerConfig(
                                    topK = TRANSLATION_TOP_K,
                                    topP = TRANSLATION_TOP_P,
                                    temperature = DIALOGUE_TEMPERATURE,
                                ),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                        )
                    val rawOutput =
                        engine.createConversation(conversationConfig).use { conversation ->
                            conversation.sendMessage(prompt).toString()
                        }
                    val parsed = parseCastProfileOutput(stripReasoningBlocks(rawOutput))
                    CastProfileResult(
                        success = parsed.isNotEmpty(),
                        profiles = parsed,
                        backendUsed = backendLabel,
                    )
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Throwable) {
                    CastProfileResult(
                        success = false,
                        backendUsed = backendLabel,
                        errorMessage = ex.message ?: "Cast profiling failed.",
                    )
                }
            }
        }

    private suspend fun profileCastWithAiCore(
        backendLabel: String,
        prompt: String,
    ): CastProfileResult =
        withContext(inferenceDispatcher) {
            try {
                val clazz = Class.forName("com.google.mlkit.genai.prompt.Generation")
                val client =
                    clazz.getMethod("getClient").invoke(null)
                        ?: return@withContext CastProfileResult(success = false, backendUsed = backendLabel)
                val generate = client.javaClass.getMethod("generateContent", String::class.java)
                val future = generate.invoke(client, "$CAST_PROFILE_SYSTEM_INSTRUCTION\n\n$prompt")
                val response = future?.javaClass?.getMethod("get")?.invoke(future)
                val extracted = stripReasoningBlocks(extractAiCoreText(response))
                val parsed = parseCastProfileOutput(extracted)
                CastProfileResult(
                    success = parsed.isNotEmpty(),
                    profiles = parsed,
                    backendUsed = backendLabel,
                )
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Throwable) {
                CastProfileResult(
                    success = false,
                    backendUsed = backendLabel,
                    errorMessage = ex.message ?: "System AI cast profiling failed.",
                )
            }
        }

    private fun buildCastProfilePrompt(
        dialogueSnippets: List<String>,
        candidates: List<CastEvidenceCandidate>,
        languageHint: String,
    ): String = Companion.buildCastProfilePrompt(dialogueSnippets, candidates, languageHint)

    private fun parseCastProfileOutput(raw: String): List<CastCharacterProfile> {
        val out = mutableListOf<CastCharacterProfile>()
        for (line in raw.lineSequence()) {
            val trimmed = line.trim().trimStart('-', '*', ' ')
            if (trimmed.isEmpty() || '|' !in trimmed) continue
            val parts = trimmed.split('|').map { it.trim() }
            if (parts.size < 3) continue
            val name = parts[0].trim('"', '\'', '“', '”', '「', '」')
            if (name.isBlank() || name.equals("name", ignoreCase = true)) continue
            val aliases =
                parts
                    .getOrNull(1)
                    .orEmpty()
                    .split(',', '、', ';')
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !it.equals("none", ignoreCase = true) && !it.equals("-", ignoreCase = true) }
            val gender =
                when (parts.getOrNull(2).orEmpty().uppercase(java.util.Locale.ROOT)) {
                    "M", "MALE", "男" -> DialogueGender.MALE
                    "F", "FEMALE", "女" -> DialogueGender.FEMALE
                    else -> DialogueGender.UNKNOWN
                }
            val ageGroup =
                when (parts.getOrNull(3).orEmpty().lowercase(java.util.Locale.ROOT)) {
                    "child", "kid" -> DialogueAgeGroup.CHILD
                    "young", "teen", "youth" -> DialogueAgeGroup.YOUNG
                    "adult" -> DialogueAgeGroup.ADULT
                    "elder", "old", "senior" -> DialogueAgeGroup.ELDER
                    else -> DialogueAgeGroup.UNKNOWN
                }
            val timbre =
                when (parts.getOrNull(4).orEmpty().lowercase(java.util.Locale.ROOT)) {
                    "warm" -> DialogueVoiceTimbre.WARM
                    "bright" -> DialogueVoiceTimbre.BRIGHT
                    "deep" -> DialogueVoiceTimbre.DEEP
                    "soft", "gentle" -> DialogueVoiceTimbre.SOFT
                    "crisp", "clear" -> DialogueVoiceTimbre.CRISP
                    else -> DialogueVoiceTimbre.NEUTRAL
                }
            val pitchBias =
                parts
                    .getOrNull(5)
                    ?.toFloatOrNull()
                    ?.coerceIn(-0.15f, 0.15f)
                    ?: 0f
            out +=
                CastCharacterProfile(
                    canonicalName = name,
                    aliases = aliases,
                    gender = gender,
                    ageGroup = ageGroup,
                    timbre = timbre,
                    pitchBias = pitchBias,
                )
        }
        return out.distinctBy { it.canonicalName.lowercase(java.util.Locale.ROOT) }
    }

    private suspend fun analyzeDialogueWithLiteRtLm(
        modelFile: File,
        backendLabel: String,
        prompt: String,
    ): DialogueBatchResult =
        engineMutex.withLock {
            withContext(inferenceDispatcher) {
                try {
                    val engine = getOrCreateEngineLocked(modelFile)
                    val conversationConfig =
                        ConversationConfig(
                            systemInstruction = Contents.of(DIALOGUE_SYSTEM_INSTRUCTION),
                            samplerConfig =
                                SamplerConfig(
                                    topK = TRANSLATION_TOP_K,
                                    topP = TRANSLATION_TOP_P,
                                    temperature = DIALOGUE_TEMPERATURE,
                                ),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                        )
                    val rawOutput =
                        engine.createConversation(conversationConfig).use { conversation ->
                            conversation.sendMessage(prompt).toString()
                        }
                    val parsed = parseDialogueOutput(stripReasoningBlocks(rawOutput))
                    DialogueBatchResult(
                        success = parsed.isNotEmpty(),
                        attributions = parsed,
                        backendUsed = backendLabel,
                    )
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Throwable) {
                    DialogueBatchResult(
                        success = false,
                        backendUsed = backendLabel,
                        errorMessage = ex.message ?: "Dialogue analysis failed.",
                    )
                }
            }
        }

    private suspend fun analyzeDialogueWithAiCore(
        backendLabel: String,
        prompt: String,
    ): DialogueBatchResult =
        withContext(inferenceDispatcher) {
            try {
                val clazz = Class.forName("com.google.mlkit.genai.prompt.Generation")
                val client =
                    clazz.getMethod("getClient").invoke(null)
                        ?: return@withContext DialogueBatchResult(success = false, backendUsed = backendLabel)
                val generate = client.javaClass.getMethod("generateContent", String::class.java)
                val future = generate.invoke(client, "$DIALOGUE_SYSTEM_INSTRUCTION\n\n$prompt")
                val response = future?.javaClass?.getMethod("get")?.invoke(future)
                val extracted = stripReasoningBlocks(extractAiCoreText(response))
                val parsed = parseDialogueOutput(extracted)
                DialogueBatchResult(
                    success = parsed.isNotEmpty(),
                    attributions = parsed,
                    backendUsed = backendLabel,
                )
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Throwable) {
                DialogueBatchResult(
                    success = false,
                    backendUsed = backendLabel,
                    errorMessage = ex.message ?: "System AI dialogue analysis failed.",
                )
            }
        }

    private fun buildDialoguePrompt(
        items: List<DialogueBatchItem>,
        knownCast: Map<String, DialogueGender>,
    ): String =
        buildString {
            if (knownCast.isNotEmpty()) {
                append("Known cast (reuse exact names when matching): ")
                append(
                    knownCast.entries.take(MAX_KNOWN_CAST_IN_PROMPT).joinToString(", ") { (name, gender) ->
                        val g =
                            when (gender) {
                                DialogueGender.MALE -> "M"
                                DialogueGender.FEMALE -> "F"
                                DialogueGender.UNKNOWN -> "U"
                            }
                        "$name($g)"
                    },
                )
                append("\n\n")
            }
            append("Passage with quote IDs:\n")
            for (item in items) {
                append(item.text.trim().take(MAX_DIALOGUE_LINE_CHARS)).append('\n')
                for (q in item.quotes) {
                    append("  ")
                        .append(q.quoteId)
                        .append(": \"")
                        .append(q.text.take(220))
                        .append("\"\n")
                }
            }
            append("\nOutput one line per quote ID in format: id|speaker|M/F/U|neutral/calm/excited/angry/whisper/sad")
        }

    private fun parseDialogueOutput(raw: String): List<DialogueQuoteAttribution> {
        val results = mutableListOf<DialogueQuoteAttribution>()
        for (line in raw.lineSequence()) {
            val trimmed =
                line
                    .trim()
                    .removePrefix("-")
                    .removePrefix("*")
                    .trim()
            if (trimmed.isEmpty() || '|' !in trimmed) continue
            val parts = trimmed.split('|').map { it.trim() }
            if (parts.size < 3) continue
            val quoteId = parts[0]
            if (!quoteId.startsWith("Q", ignoreCase = true)) continue
            val speaker = parts[1]
            val gender =
                when (parts[2].uppercase()) {
                    "M", "MALE", "男" -> DialogueGender.MALE
                    "F", "FEMALE", "女" -> DialogueGender.FEMALE
                    else -> DialogueGender.UNKNOWN
                }
            val tone =
                when (parts.getOrNull(3)?.lowercase()) {
                    "calm", "soft", "gentle" -> DialogueTone.CALM
                    "excited", "happy", "joyful", "surprised" -> DialogueTone.EXCITED
                    "angry", "furious", "shouting", "stern" -> DialogueTone.ANGRY
                    "whisper", "whispered", "quiet" -> DialogueTone.WHISPER
                    "sad", "somber", "crying", "melancholy" -> DialogueTone.SAD
                    else -> DialogueTone.NEUTRAL
                }
            results +=
                DialogueQuoteAttribution(
                    quoteId = quoteId.uppercase(),
                    speakerName = speaker,
                    gender = gender,
                    tone = tone,
                )
        }
        return results
    }

    private suspend fun translateWithLiteRtLm(
        modelFile: File,
        backendLabel: String,
        text: String,
        targetLanguageName: String,
        targetLanguageCode: String,
    ): LocalAiTranslationResult =
        engineMutex.withLock {
            withContext(inferenceDispatcher) {
                try {
                    val engine = getOrCreateEngineLocked(modelFile)
                    val systemInstruction =
                        "You are a precise literary translator. Translate the user's text naturally into " +
                            "$targetLanguageName ($targetLanguageCode). Output only the translation without " +
                            "explanations, notes, or surrounding quotation marks."
                    val conversationConfig =
                        ConversationConfig(
                            systemInstruction = Contents.of(systemInstruction),
                            samplerConfig =
                                SamplerConfig(
                                    topK = TRANSLATION_TOP_K,
                                    topP = TRANSLATION_TOP_P,
                                    temperature = TRANSLATION_TEMPERATURE,
                                ),
                            thinkingConfig = ThinkingConfig(enableThinking = false),
                        )
                    val rawOutput =
                        engine.createConversation(conversationConfig).use { conversation ->
                            conversation.sendMessage("Translate into $targetLanguageName:\n$text").toString()
                        }
                    val cleaned = stripReasoningBlocks(rawOutput).trim()
                    if (cleaned.isEmpty()) {
                        LocalAiTranslationResult(
                            success = false,
                            backendUsed = backendLabel,
                            errorMessage = "The local model returned an empty translation.",
                        )
                    } else {
                        LocalAiTranslationResult(
                            success = true,
                            translatedText = cleaned,
                            backendUsed = backendLabel,
                        )
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Throwable) {
                    val message =
                        when (ex) {
                            is UnsatisfiedLinkError -> "Local AI runtime is not supported on this device architecture."
                            is OutOfMemoryError -> "Not enough memory to run this model. Try a smaller model in Local AI settings."
                            else -> ex.message?.takeIf { it.isNotBlank() } ?: "Local AI translation failed."
                        }
                    LocalAiTranslationResult(
                        success = false,
                        backendUsed = backendLabel,
                        errorMessage = message,
                    )
                }
            }
        }

    private fun getOrCreateEngineLocked(modelFile: File): Engine {
        val targetPath = modelFile.absolutePath
        val existing = loadedEngine
        if (existing != null && loadedModelPath == targetPath) {
            return existing
        }
        if (existing != null) {
            runCatching { existing.close() }
            loadedEngine = null
            loadedModelPath = null
        }
        val cacheDirPath = modelStore.cacheDir.absolutePath
        val engine =
            if (targetPath !in gpuFailedModelPaths) {
                var gpuEngine: Engine? = null
                try {
                    gpuEngine =
                        Engine(
                            EngineConfig(
                                modelPath = targetPath,
                                backend = Backend.GPU(),
                                cacheDir = cacheDirPath,
                            ),
                        )
                    gpuEngine.initialize()
                    gpuEngine
                } catch (ex: CancellationException) {
                    runCatching { gpuEngine?.close() }
                    throw ex
                } catch (ex: Throwable) {
                    runCatching { gpuEngine?.close() }
                    gpuFailedModelPaths += targetPath
                    Log.w(TAG, "LiteRT-LM GPU init failed for $targetPath; falling back to CPU", ex)
                    Engine(
                        EngineConfig(
                            modelPath = targetPath,
                            backend = Backend.CPU(),
                            cacheDir = cacheDirPath,
                        ),
                    ).also { it.initialize() }
                }
            } else {
                Engine(
                    EngineConfig(
                        modelPath = targetPath,
                        backend = Backend.CPU(),
                        cacheDir = cacheDirPath,
                    ),
                ).also { it.initialize() }
            }
        loadedEngine = engine
        loadedModelPath = targetPath
        return engine
    }

    private suspend fun translateWithAiCore(
        backendLabel: String,
        text: String,
        targetLanguageName: String,
        targetLanguageCode: String,
    ): LocalAiTranslationResult =
        withContext(inferenceDispatcher) {
            try {
                val clazz = Class.forName("com.google.mlkit.genai.prompt.Generation")
                val client =
                    clazz.getMethod("getClient").invoke(null)
                        ?: return@withContext LocalAiTranslationResult(
                            success = false,
                            backendUsed = backendLabel,
                            errorMessage = "System AI client is unavailable.",
                            needsSetup = true,
                        )
                val prompt =
                    "Translate the following text into $targetLanguageName ($targetLanguageCode). " +
                        "Output only the translation without explanations:\n$text"
                val generate = client.javaClass.getMethod("generateContent", String::class.java)
                val future = generate.invoke(client, prompt)
                val response = future?.javaClass?.getMethod("get")?.invoke(future)
                val extracted = extractAiCoreText(response).trim()
                if (extracted.isEmpty()) {
                    LocalAiTranslationResult(
                        success = false,
                        backendUsed = backendLabel,
                        errorMessage = "System AI returned an empty translation.",
                    )
                } else {
                    LocalAiTranslationResult(
                        success = true,
                        translatedText = stripReasoningBlocks(extracted).trim(),
                        backendUsed = backendLabel,
                    )
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Throwable) {
                LocalAiTranslationResult(
                    success = false,
                    backendUsed = backendLabel,
                    errorMessage = ex.message?.takeIf { it.isNotBlank() } ?: "System AI translation failed.",
                )
            }
        }

    private suspend fun translateWithCloudApi(
        backendLabel: String,
        text: String,
        targetLanguageName: String,
        targetLanguageCode: String,
        baseUrl: String,
        model: String,
    ): LocalAiTranslationResult {
        val systemInstruction =
            "You are a precise literary translator. Translate the user's text naturally into " +
                "$targetLanguageName ($targetLanguageCode). Output only the translation without " +
                "explanations, notes, or surrounding quotation marks."
        val result =
            callOpenAiCompatibleChat(
                systemInstruction = systemInstruction,
                userPrompt = "Translate into $targetLanguageName:\n$text",
                rawBaseUrl = baseUrl,
                rawModel = model,
                temperature = TRANSLATION_TEMPERATURE,
            )
        val resolvedModel = model.trim().ifBlank { LocalAiCatalog.DEFAULT_AI_API_MODEL }
        val label = "$backendLabel · $resolvedModel"
        return result.fold(
            onSuccess = { raw ->
                val cleaned = stripReasoningBlocks(raw).trim()
                if (cleaned.isEmpty()) {
                    LocalAiTranslationResult(
                        success = false,
                        backendUsed = label,
                        errorMessage = "The API returned an empty translation.",
                    )
                } else {
                    LocalAiTranslationResult(
                        success = true,
                        translatedText = cleaned,
                        backendUsed = label,
                    )
                }
            },
            onFailure = { ex ->
                LocalAiTranslationResult(
                    success = false,
                    backendUsed = label,
                    errorMessage = ex.message?.takeIf { it.isNotBlank() } ?: "Cloud API translation failed.",
                    needsSetup = ex is IllegalStateException,
                )
            },
        )
    }

    private suspend fun analyzeDialogueWithCloudApi(
        backendLabel: String,
        prompt: String,
    ): DialogueBatchResult {
        val settings = settingsRepository.settings.first()
        return callOpenAiCompatibleChat(
            systemInstruction = DIALOGUE_SYSTEM_INSTRUCTION,
            userPrompt = prompt,
            rawBaseUrl = settings.aiApiBaseUrl,
            rawModel = settings.aiApiModel,
            temperature = DIALOGUE_TEMPERATURE,
        ).fold(
            onSuccess = { raw ->
                val parsed = parseDialogueOutput(stripReasoningBlocks(raw))
                DialogueBatchResult(
                    success = parsed.isNotEmpty(),
                    attributions = parsed,
                    backendUsed = backendLabel,
                )
            },
            onFailure = { ex ->
                DialogueBatchResult(
                    success = false,
                    backendUsed = backendLabel,
                    errorMessage = ex.message ?: "Cloud API dialogue analysis failed.",
                )
            },
        )
    }

    private suspend fun profileCastWithCloudApi(
        backendLabel: String,
        prompt: String,
    ): CastProfileResult {
        val settings = settingsRepository.settings.first()
        return callOpenAiCompatibleChat(
            systemInstruction = CAST_PROFILE_SYSTEM_INSTRUCTION,
            userPrompt = prompt,
            rawBaseUrl = settings.aiApiBaseUrl,
            rawModel = settings.aiApiModel,
            temperature = DIALOGUE_TEMPERATURE,
        ).fold(
            onSuccess = { raw ->
                val parsed = parseCastProfileOutput(stripReasoningBlocks(raw))
                CastProfileResult(
                    success = parsed.isNotEmpty(),
                    profiles = parsed,
                    backendUsed = backendLabel,
                )
            },
            onFailure = { ex ->
                CastProfileResult(
                    success = false,
                    backendUsed = backendLabel,
                    errorMessage = ex.message ?: "Cloud API cast profiling failed.",
                )
            },
        )
    }

    private suspend fun callOpenAiCompatibleChat(
        systemInstruction: String,
        userPrompt: String,
        rawBaseUrl: String,
        rawModel: String,
        temperature: Double,
    ): Result<String> =
        withContext(Dispatchers.IO) {
            val apiKey = credentialVault?.getSecret(LocalAiModelStore.AI_CLOUD_API_KEY_ID)?.trim().orEmpty()
            if (apiKey.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("API key is not configured. Add it in AI Settings."),
                )
            }
            val baseUrl = rawBaseUrl.trim().ifBlank { LocalAiCatalog.DEFAULT_AI_API_BASE_URL }.trimEnd('/')
            val endpoint =
                if (baseUrl.endsWith("/chat/completions", ignoreCase = true)) {
                    baseUrl
                } else {
                    "$baseUrl/chat/completions"
                }
            val model = rawModel.trim().ifBlank { LocalAiCatalog.DEFAULT_AI_API_MODEL }
            val messagesArray =
                JSONArray()
                    .put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", systemInstruction),
                    ).put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", userPrompt),
                    )
            val payload =
                JSONObject()
                    .put("model", model)
                    .put("temperature", temperature)
                    .put("messages", messagesArray)
                    .toString()
            try {
                val request =
                    Request
                        .Builder()
                        .url(endpoint)
                        .header("Authorization", "Bearer $apiKey")
                        .header("Content-Type", "application/json")
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                okHttpClient.newCall(request).execute().use { response ->
                    val responseBody = response.body.string()
                    if (!response.isSuccessful) {
                        val apiErr = parseOpenAiErrorMessage(responseBody)
                        val msg =
                            if (!apiErr.isNullOrBlank()) {
                                "API error (${response.code}): $apiErr"
                            } else {
                                "API request failed (HTTP ${response.code})."
                            }
                        return@withContext Result.failure(RuntimeException(msg))
                    }
                    val content = parseOpenAiChatResponse(responseBody)
                    if (content.isNullOrBlank()) {
                        Result.failure(RuntimeException("The API returned an empty response."))
                    } else {
                        Result.success(content)
                    }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Throwable) {
                Result.failure(ex)
            }
        }

    private fun extractAiCoreText(response: Any?): String {
        if (response == null) return ""
        val candidates =
            runCatching {
                response.javaClass.getMethod("getCandidates").invoke(response) as? List<*>
            }.getOrNull()
        val firstCandidate = candidates?.firstOrNull()
        val candidateText =
            firstCandidate?.let {
                runCatching { it.javaClass.getMethod("getText").invoke(it) as? String }.getOrNull()
            }
        if (!candidateText.isNullOrBlank()) return candidateText
        val directText = runCatching { response.javaClass.getMethod("getText").invoke(response) as? String }.getOrNull()
        return directText ?: response.toString()
    }

    private fun stripReasoningBlocks(raw: String): String =
        raw
            .replace(THINK_TAG_REGEX, "")
            .trim()
            .removePrefix("\"")
            .removeSuffix("\"")

    private fun inferFallbackRegex(sampleText: String): String {
        val lines = sampleText.lineSequence().take(400).toList()
        val chineseCount = lines.count { chineseChapterRegex.matches(it) }
        if (chineseCount >= 2) {
            return "^[ \\t]*(?:第[0-9一二三四五六七八九十百千万零〇两]+[章节回卷部篇]|序章|尾声|楔子).*$"
        }
        val numTitleCount = lines.count { numberAndTitleRegex.matches(it) }
        if (numTitleCount >= 2) {
            return "^[ \\t]*[0-9]+\\.[ \\t]*[^0-9\\s\\.].*$"
        }
        val numOnlyCount = lines.count { numberOnlyRegex.matches(it) }
        if (numOnlyCount >= 2) {
            return "^[ \\t]*[0-9]+\\.[ \\t]*$"
        }
        return "^[ \\t]*(?:chapter|part|book|prologue|epilogue)\\b.*$"
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_TRANSLATION_INPUT_CHARS = 2_000

        internal fun parseOpenAiChatResponse(body: String): String? =
            runCatching {
                val root = JSONObject(body)
                val choices = root.optJSONArray("choices") ?: return@runCatching null
                if (choices.length() == 0) return@runCatching null
                val first = choices.optJSONObject(0) ?: return@runCatching null
                val message = first.optJSONObject("message")
                val contentObj = message?.opt("content") ?: first.opt("text")
                when (contentObj) {
                    is String -> contentObj.trim().takeIf { it.isNotEmpty() }
                    is JSONArray -> {
                        buildString {
                            for (i in 0 until contentObj.length()) {
                                val part = contentObj.optJSONObject(i) ?: continue
                                val text = part.optString("text", "")
                                if (text.isNotEmpty()) append(text)
                            }
                        }.trim().takeIf { it.isNotEmpty() }
                    }
                    else -> null
                }
            }.getOrNull()

        internal fun parseOpenAiErrorMessage(body: String): String? =
            runCatching {
                val root = JSONObject(body)
                val errorObj = root.optJSONObject("error")
                errorObj?.optString("message", "")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: root.optString("message", "").trim().takeIf { it.isNotEmpty() }
            }.getOrNull()

        internal fun buildCastProfilePrompt(
            dialogueSnippets: List<String>,
            candidates: List<CastEvidenceCandidate>,
            languageHint: String,
        ): String =
            buildString {
                append("Book language: ").append(languageHint.ifBlank { "auto" }).append("\n\n")
                if (candidates.isNotEmpty()) {
                    append("Candidate characters and context excerpts:\n")
                    for (c in candidates.take(MAX_CAST_CANDIDATES_IN_PROMPT)) {
                        append("- ").append(c.name).append(":\n")
                        for (snippet in c.snippets.take(MAX_SNIPPETS_PER_CANDIDATE)) {
                            append("  ").append(snippet.take(MAX_CAST_SNIPPET_CHARS)).append('\n')
                        }
                    }
                    append('\n')
                }
                if (dialogueSnippets.isNotEmpty() && candidates.size < MIN_CANDIDATES_TO_SKIP_RAW_DIALOGUE) {
                    append("Dialogue excerpts:\n")
                    for (snippet in dialogueSnippets.take(MAX_FALLBACK_DIALOGUE_SNIPPETS)) {
                        append("- ").append(snippet.take(MAX_CAST_SNIPPET_CHARS)).append('\n')
                    }
                    append('\n')
                }
                append(
                    "Output one line per recurring speaking character: " +
                        "name|aliases_comma_or_empty|M/F/U|child/young/adult/elder/unknown|warm/bright/deep/soft/crisp/neutral|pitchBias(-0.15..0.15)",
                )
            }

        private const val TAG = "CompositeLocalLlmAdvisor"
        private const val MAX_CAST_CANDIDATES_IN_PROMPT = 6
        private const val MAX_SNIPPETS_PER_CANDIDATE = 2
        private const val MAX_CAST_SNIPPET_CHARS = 200
        private const val MIN_CANDIDATES_TO_SKIP_RAW_DIALOGUE = 3
        private const val MAX_FALLBACK_DIALOGUE_SNIPPETS = 8
        private const val TRANSLATION_TOP_K = 20
        private const val TRANSLATION_TOP_P = 0.9
        private const val TRANSLATION_TEMPERATURE = 0.2
        private const val DIALOGUE_TEMPERATURE = 0.1
        private const val MAX_KNOWN_CAST_IN_PROMPT = 24
        private const val MAX_DIALOGUE_LINE_CHARS = 320
        private const val MAX_TITLE_SAMPLE_CHARS = 1_800
        private const val MAX_SUGGESTED_TITLE_CHARS = 120
        private const val TITLE_SUGGESTION_SYSTEM_INSTRUCTION =
            "You review a book's current title against its opening text. " +
                "If the current title is already a clean, accurate book title, reply ONLY with KEEP. " +
                "If the current title looks like a raw filename, contains site tags, author clutter, numbers, or is inaccurate, " +
                "reply ONLY with the clean book title on a single line in the book's language and nothing else."
        private const val DIALOGUE_SYSTEM_INSTRUCTION =
            "You identify who speaks each quoted line in a novel from context. " +
                "Infer speaker name, gender (M, F, or U), and tone (neutral, calm, excited, angry, whisper, sad). " +
                "Reuse names from the known cast whenever possible. " +
                "Reply ONLY with lines formatted as id|speaker|M/F/U|tone and nothing else."
        private const val CAST_PROFILE_SYSTEM_INSTRUCTION =
            "You extract recurring speaking characters from novel excerpts and infer their voice profile for audiobook casting. " +
                "Use the character's original name in the book's language. " +
                "Reply ONLY with pipe-delimited lines formatted as " +
                "name|aliases_comma_or_empty|M/F/U|child/young/adult/elder/unknown|warm/bright/deep/soft/crisp/neutral|pitchBias " +
                "and nothing else."
        private val THINK_TAG_REGEX = Regex("<think>[\\s\\S]*?</think>\\s*", RegexOption.IGNORE_CASE)
        private val chineseChapterRegex =
            Regex("^[ \\t]*(?:第[0-9一二三四五六七八九十百千万零〇两]+[章节回卷部篇]|序章|尾声|楔子).*$")
        private val numberAndTitleRegex = Regex("^[ \\t]*[0-9]+\\.[ \\t]*[^0-9\\s\\.].*$")
        private val numberOnlyRegex = Regex("^[ \\t]*[0-9]+\\.[ \\t]*$")
    }
}
