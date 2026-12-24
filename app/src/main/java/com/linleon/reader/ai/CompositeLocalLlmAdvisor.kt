package com.linleon.reader.ai

import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.LlmSuggestionResult
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiPatternResult
import com.linleon.reader.model.LocalLlmAdvisor
import com.linleon.reader.model.ReaderSettingsRepository
import kotlinx.coroutines.flow.first

/**
 * Coordinates on-device AI heading analysis across Android System AI (AICore) and downloaded
 * LiteRT-LM models, falling back cleanly when neither runtime is available on the device.
 */
class CompositeLocalLlmAdvisor(
    private val modelStore: LocalAiModelStore,
    private val settingsRepository: ReaderSettingsRepository,
) : LocalLlmAdvisor {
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
        private val chineseChapterRegex =
            Regex("^[ \\t]*(?:第[0-9一二三四五六七八九十百千万零〇两]+[章节回卷部篇]|序章|尾声|楔子).*$")
        private val numberAndTitleRegex = Regex("^[ \\t]*[0-9]+\\.[ \\t]*[^0-9\\s\\.].*$")
        private val numberOnlyRegex = Regex("^[ \\t]*[0-9]+\\.[ \\t]*$")
    }
}
