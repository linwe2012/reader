package com.linleon.reader.ai

import com.linleon.reader.model.CastEvidenceCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CompositeLocalLlmAdvisorTest {
    @Test
    fun parseOpenAiChatResponseExtractsStandardStringContent() {
        val body =
            """
            {
              "id": "chatcmpl-123",
              "choices": [
                {
                  "index": 0,
                  "message": {
                    "role": "assistant",
                    "content": "  你好，世界  "
                  }
                }
              ]
            }
            """.trimIndent()
        assertEquals("你好，世界", CompositeLocalLlmAdvisor.parseOpenAiChatResponse(body))
    }

    @Test
    fun parseOpenAiChatResponseExtractsStructuredArrayContent() {
        val body =
            """
            {
              "choices": [
                {
                  "message": {
                    "content": [
                      {"type": "text", "text": "Hello "},
                      {"type": "text", "text": "world"}
                    ]
                  }
                }
              ]
            }
            """.trimIndent()
        assertEquals("Hello world", CompositeLocalLlmAdvisor.parseOpenAiChatResponse(body))
    }

    @Test
    fun parseOpenAiErrorMessageExtractsNestedAndTopLevelMessages() {
        val nested = """{"error":{"message":"Incorrect API key provided","type":"invalid_request_error"}}"""
        assertEquals("Incorrect API key provided", CompositeLocalLlmAdvisor.parseOpenAiErrorMessage(nested))

        val flat = """{"message":"Rate limit exceeded"}"""
        assertEquals("Rate limit exceeded", CompositeLocalLlmAdvisor.parseOpenAiErrorMessage(flat))

        assertNull(CompositeLocalLlmAdvisor.parseOpenAiErrorMessage("not json"))
    }

    @Test
    fun buildCastProfilePromptSkipsRawDialogueWhenEnoughCandidatesExist() {
        val candidates =
            (1..8).map { i ->
                CastEvidenceCandidate(
                    name = "Char$i",
                    snippets = listOf("Snippet A for $i", "Snippet B for $i", "Snippet C for $i"),
                )
            }
        val prompt =
            CompositeLocalLlmAdvisor.buildCastProfilePrompt(
                dialogueSnippets = listOf("Raw dialogue 1", "Raw dialogue 2"),
                candidates = candidates,
                languageHint = "zh",
            )
        assertTrue(prompt.contains("- Char6:"))
        assertFalse(prompt.contains("- Char7:"))
        assertFalse(prompt.contains("Snippet C"))
        assertFalse(prompt.contains("Dialogue excerpts:"))
    }

    @Test
    fun buildCastProfilePromptIncludesCappedDialogueWhenFewCandidatesExist() {
        val candidates =
            listOf(
                CastEvidenceCandidate(
                    name = "Solo",
                    snippets = listOf("Intro snippet"),
                ),
            )
        val rawSnippets = (1..12).map { "Raw dialogue line $it" }
        val prompt =
            CompositeLocalLlmAdvisor.buildCastProfilePrompt(
                dialogueSnippets = rawSnippets,
                candidates = candidates,
                languageHint = "en",
            )
        assertTrue(prompt.contains("Dialogue excerpts:"))
        assertTrue(prompt.contains("Raw dialogue line 8"))
        assertFalse(prompt.contains("Raw dialogue line 9"))
    }
}
