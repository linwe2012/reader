package com.linleon.reader.feature.reader.style

import com.linleon.reader.feature.reader.text.ChineseScriptConverter
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.TextReplacementRule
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
class EpubChineseScriptBridgeTest {
    @Test
    fun convertBatchRespectsModeAndOmitsUnchangedOrEmptyEntries() {
        val simplified = "鼠标里面的硅二极管坏了，围棋软件和网络。"
        val expectedTw = "滑鼠裡面的矽二極體壞了，圍棋軟體和網路。"

        assertTrue(EpubChineseScriptBridge.convertBatch(emptyList(), ChineseScriptMode.TRADITIONAL_TW).isEmpty())
        assertTrue(
            EpubChineseScriptBridge
                .convertBatch(listOf(simplified, "Hello 123"), ChineseScriptMode.ORIGINAL)
                .isEmpty(),
        )

        val twMap =
            EpubChineseScriptBridge.convertBatch(
                listOf(simplified, simplified, "Hello 123", ""),
                ChineseScriptMode.TRADITIONAL_TW,
            )
        assertEquals(mapOf(simplified to expectedTw), twMap)

        val traditional = ChineseScriptConverter.convert(simplified, ChineseScriptMode.TRADITIONAL)
        val backMap =
            EpubChineseScriptBridge.convertBatch(
                listOf(traditional, "12345"),
                ChineseScriptMode.SIMPLIFIED,
            )
        assertEquals(mapOf(traditional to simplified), backMap)
    }

    @Test
    fun convertBatchAppliesReplacementRulesWithAndWithoutScriptConversion() {
        val rules =
            listOf(
                TextReplacementRule(
                    id = "r1",
                    name = "Remove watermark",
                    pattern = "[AD]",
                    replacement = "",
                    isRegex = false,
                ),
            )
        val replacedOnly =
            EpubChineseScriptBridge.convertBatch(
                listOf("Hello [AD] world", "Unchanged"),
                ChineseScriptMode.ORIGINAL,
                rules,
            )
        assertEquals(mapOf("Hello [AD] world" to "Hello  world"), replacedOnly)

        val extractAll = EpubChineseScriptBridge.buildExtractTextsScript(includeNonCjk = true)
        assertTrue(extractAll.contains("if (!orig.trim()) continue;"))
        assertFalse(extractAll.contains("if (!cjk.test(orig)) continue;"))
    }

    @Test
    fun unquoteJsResultHandlesNullQuotedUnquotedAndMalformedInputs() {
        assertNull(EpubChineseScriptBridge.unquoteJsResult(null))
        assertNull(EpubChineseScriptBridge.unquoteJsResult(""))
        assertNull(EpubChineseScriptBridge.unquoteJsResult("   "))
        assertNull(EpubChineseScriptBridge.unquoteJsResult("null"))
        assertNull(EpubChineseScriptBridge.unquoteJsResult("undefined"))
        assertNull(EpubChineseScriptBridge.unquoteJsResult("\"unterminated"))
        assertEquals("", EpubChineseScriptBridge.unquoteJsResult("\"\""))
        assertEquals("a\nb", EpubChineseScriptBridge.unquoteJsResult("\"a\\nb\""))
        assertEquals(
            "[\"你好\",\"世界\"]",
            EpubChineseScriptBridge.unquoteJsResult("\"[\\\"你好\\\",\\\"世界\\\"]\""),
        )
        assertEquals("[\"你好\"]", EpubChineseScriptBridge.unquoteJsResult("[\"你好\"]"))
    }

    @Test
    fun parseExtractedTextsDeduplicatesAndFiltersInvalidItems() {
        assertTrue(EpubChineseScriptBridge.parseExtractedTexts(null).isEmpty())
        assertTrue(EpubChineseScriptBridge.parseExtractedTexts("null").isEmpty())
        assertTrue(EpubChineseScriptBridge.parseExtractedTexts("\"[]\"").isEmpty())
        assertTrue(EpubChineseScriptBridge.parseExtractedTexts("\"not-json\"").isEmpty())

        val raw = "\"[\\\"你好\\\",123,null,\\\"\\\",\\\"你好\\\",\\\"世界\\\"]\""
        assertEquals(listOf("你好", "世界"), EpubChineseScriptBridge.parseExtractedTexts(raw))

        assertEquals(
            listOf("繁體", "简体"),
            EpubChineseScriptBridge.parseExtractedTexts("[\"繁體\",\"简体\",\"繁體\"]"),
        )
    }

    @Test
    fun extractScriptSkipsNonProseTagsCachesOriginalsAndClampsLimit() {
        val script = EpubChineseScriptBridge.buildExtractTextsScript(maxBatchSize = 25)
        assertTrue(script.contains("window.__readerOrigTextNodes"))
        assertTrue(script.contains("new WeakMap()"))
        assertTrue(script.contains("document.body"))
        assertTrue(script.contains("""/[\u3400-\u4DBF\u4E00-\u9FFF\uF900-\uFAFF]/"""))
        assertTrue(script.contains("var limit = 25;"))
        listOf("SCRIPT", "STYLE", "SVG", "NOSCRIPT", "TEXTAREA", "CODE", "PRE").forEach { tag ->
            assertTrue("Expected skip tag $tag", script.contains("$tag: 1"))
        }

        val clamped = EpubChineseScriptBridge.buildExtractTextsScript(maxBatchSize = 0)
        assertTrue(clamped.contains("var limit = 1;"))
    }

    @Test
    fun applyAndRestoreScriptsEscapeJsonAndUseWeakMap() {
        val applyScript =
            EpubChineseScriptBridge.buildApplyScript(
                mapOf(
                    "甲\"乙\n\u2028" to "丙\\丁\u2029",
                ),
            )
        assertTrue(applyScript.contains("window.__readerOrigTextNodes"))
        assertTrue(applyScript.contains("hasOwnProperty"))
        assertTrue(applyScript.contains("甲\\\"乙\\n\\u2028"))
        assertTrue(applyScript.contains("丙\\\\丁\\u2029"))
        assertFalse(applyScript.contains('\u2028'))
        assertFalse(applyScript.contains('\u2029'))
        listOf("SCRIPT", "STYLE", "SVG", "NOSCRIPT", "TEXTAREA", "CODE", "PRE").forEach { tag ->
            assertTrue("Expected skip tag $tag", applyScript.contains("$tag: 1"))
        }

        val restoreScript = EpubChineseScriptBridge.buildRestoreScript()
        assertTrue(restoreScript.contains("window.__readerOrigTextNodes"))
        assertTrue(restoreScript.contains("document.body"))
        assertTrue(restoreScript.contains("NodeFilter.SHOW_TEXT"))
        assertTrue(restoreScript.contains("origMap.delete(node)"))
    }
}
