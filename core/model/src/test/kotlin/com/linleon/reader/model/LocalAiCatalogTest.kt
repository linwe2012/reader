package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAiCatalogTest {
    @Test
    fun translationCapableModelsFilterExcludesSub2BScanOnlyModels() {
        val translationIds = LocalAiCatalog.translationCapableModels.map { it.id }.toSet()
        assertFalse("qwen3-0.6b" in translationIds)
        assertFalse("qwen3.5-0.8b" in translationIds)
        assertFalse("gemma-3-1b-it" in translationIds)

        assertTrue("qwen3.5-2b" in translationIds)
        assertTrue("gemma-4-e2b-it" in translationIds)
        assertTrue("qwen3.5-4b" in translationIds)
        assertTrue("gemma-4-e4b-it" in translationIds)
    }

    @Test
    fun recommendedModelRespectsTranslationCapabilityFilter() {
        assertEquals("gemma-3-1b-it", LocalAiCatalog.recommendedModelId(totalRamGb = 4, requireTranslation = false))
        assertEquals("qwen3.5-0.8b", LocalAiCatalog.recommendedModelId(totalRamGb = 6, requireTranslation = false))
        assertEquals("qwen3.5-2b", LocalAiCatalog.recommendedModelId(totalRamGb = 6, requireTranslation = true))
        assertEquals("qwen3.5-4b", LocalAiCatalog.recommendedModelId(totalRamGb = 12, requireTranslation = true))
    }

    @Test
    fun apiPresetsCoverCommonOpenAiCompatibleProviders() {
        val labels = LocalAiCatalog.API_PRESETS.map { it.label }
        assertTrue("OpenAI" in labels)
        assertTrue("DeepSeek" in labels)
        assertTrue("OpenRouter" in labels)
        assertTrue("Gemini" in labels)
    }
}
