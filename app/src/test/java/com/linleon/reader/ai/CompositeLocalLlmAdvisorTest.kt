package com.linleon.reader.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
