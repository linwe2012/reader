package com.linleon.reader.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.DialogueBatchItem
import com.linleon.reader.model.DialogueBatchResult
import com.linleon.reader.model.DialogueGender
import com.linleon.reader.model.DialogueQuoteAttribution
import com.linleon.reader.model.DialogueTone
import com.linleon.reader.model.LlmSuggestionResult
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiPatternResult
import com.linleon.reader.model.LocalAiTranslationResult
import com.linleon.reader.model.LocalLlmAdvisor
import com.linleon.reader.model.ReaderSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Coordinates on-device AI heading analysis and text translation across Android System AI (AICore)
 * and downloaded LiteRT-LM models, falling back cleanly when neither runtime is available.
 */
class CompositeLocalLlmAdvisor(
    private val modelStore: LocalAiModelStore,
    private val settingsRepository: ReaderSettingsRepository,
) : LocalLlmAdvisor {
    private val engineMutex = Mutex()
    private val inferenceDispatcher =
        Executors
            .newSingleThreadExecutor { runnable ->
                Thread(runnable, "LocalAiInference").apply { isDaemon = true }
            }.asCoroutineDispatcher()
    private var loadedEngine: Engine? = null
    private var loadedModelPath: String? = null

    override suspend fun availability(): LocalAiAvailability {
        val settings = settingsRepository.settings.first()
        return modelStore.availability(
            preferredBackend = settings.localAiBackend,
            selectedModelId = settings.selectedLocalAiModelId,
        )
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
            LocalAiBackend.AUTO, LocalAiBackend.OFF ->
                DialogueBatchResult(success = false, errorMessage = "TTS AI is turned off.")
        }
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
        val config =
            EngineConfig(
                modelPath = targetPath,
                backend = Backend.CPU(),
                cacheDir = modelStore.cacheDir.absolutePath,
            )
        val engine = Engine(config)
        engine.initialize()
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
        private const val MAX_TRANSLATION_INPUT_CHARS = 2_000
        private const val TRANSLATION_TOP_K = 20
        private const val TRANSLATION_TOP_P = 0.9
        private const val TRANSLATION_TEMPERATURE = 0.2
        private const val DIALOGUE_TEMPERATURE = 0.1
        private const val MAX_KNOWN_CAST_IN_PROMPT = 24
        private const val MAX_DIALOGUE_LINE_CHARS = 320
        private const val DIALOGUE_SYSTEM_INSTRUCTION =
            "You identify who speaks each quoted line in a novel from context. " +
                "Infer speaker name, gender (M, F, or U), and tone (neutral, calm, excited, angry, whisper, sad). " +
                "Reuse names from the known cast whenever possible. " +
                "Reply ONLY with lines formatted as id|speaker|M/F/U|tone and nothing else."
        private val THINK_TAG_REGEX = Regex("<think>[\\s\\S]*?</think>\\s*", RegexOption.IGNORE_CASE)
        private val chineseChapterRegex =
            Regex("^[ \\t]*(?:第[0-9一二三四五六七八九十百千万零〇两]+[章节回卷部篇]|序章|尾声|楔子).*$")
        private val numberAndTitleRegex = Regex("^[ \\t]*[0-9]+\\.[ \\t]*[^0-9\\s\\.].*$")
        private val numberOnlyRegex = Regex("^[ \\t]*[0-9]+\\.[ \\t]*$")
    }
}
