package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextReplacementRuleTest {
    @Test
    fun `literal replacement respects ignoreCase and enabled`() {
        val rules =
            listOf(
                TextReplacementRule(
                    id = "r1",
                    name = "Fix typo",
                    pattern = "Teh",
                    replacement = "The",
                    isRegex = false,
                    ignoreCase = true,
                    enabled = true,
                ),
                TextReplacementRule(
                    id = "r2",
                    name = "Disabled",
                    pattern = "fox",
                    replacement = "cat",
                    enabled = false,
                ),
            )
        assertEquals("The quick brown fox", TextReplacementEngine.apply("teh quick brown fox", rules))
    }

    @Test
    fun `regex replacement strips PS notes and watermarks safely`() {
        val psPreset = TextReplacementPresets.byId(TextReplacementPresets.ID_PS_NOTES)!!
        val watermarkPreset = TextReplacementPresets.byId(TextReplacementPresets.ID_SITE_WATERMARKS)!!
        val sample =
            """
            双方上面的战斗，一触即发！
            PS：新书已发！
            访问 www.biquge.cc 获取最新章节
            """.trimIndent()
        val cleaned = TextReplacementEngine.apply(sample, listOf(psPreset, watermarkPreset))
        assertTrue(cleaned.contains("双方上面的战斗，一触即发！"))
        assertTrue(!cleaned.contains("PS：新书已发"))
        assertTrue(!cleaned.contains("www.biquge.cc"))
    }

    @Test
    fun `invalid regex is validated and ignored gracefully at runtime`() {
        assertNotNull(TextReplacementEngine.validateRegex("[unclosed"))
        assertNull(TextReplacementEngine.validateRegex("""^PS[：:].*$"""))
        val badRule =
            TextReplacementRule(
                id = "bad",
                name = "Bad regex",
                pattern = "[unclosed",
                replacement = "",
                isRegex = true,
            )
        assertEquals("hello world", TextReplacementEngine.apply("hello world", listOf(badRule)))
    }

    @Test
    fun `activeReplacementRulesForBook filters global and matching per-book rules`() {
        val globalRule = TextReplacementRule(id = "g1", name = "Global", pattern = "a", replacement = "b")
        val bookARule = TextReplacementRule(id = "bA", name = "Book A", pattern = "x", replacement = "y", bookId = "book-a")
        val bookBRule = TextReplacementRule(id = "bB", name = "Book B", pattern = "x", replacement = "z", bookId = "book-b")
        val disabledRule = TextReplacementRule(id = "d1", name = "Off", pattern = "c", replacement = "d", enabled = false)
        val settings = ReaderSettings(textReplacementRules = listOf(globalRule, bookARule, bookBRule, disabledRule))

        assertEquals(listOf(globalRule, bookARule), settings.activeReplacementRulesForBook("book-a"))
        assertEquals(listOf(globalRule, bookBRule), settings.activeReplacementRulesForBook("book-b"))
        assertEquals(listOf(globalRule), settings.activeReplacementRulesForBook(null))
    }

    @Test
    fun `codec round-trips multiline patterns, tabs, backslashes, and scopes`() {
        val rules =
            listOf(
                TextReplacementPresets.byId(TextReplacementPresets.ID_PS_NOTES)!!,
                TextReplacementRule(
                    id = "custom-1",
                    name = "Tab\tAnd\nLine",
                    pattern = """foo\bar\tbaz""",
                    replacement = "line1\nline2",
                    isRegex = false,
                    ignoreCase = true,
                    enabled = false,
                    bookId = "book-42",
                    isBuiltIn = false,
                ),
            )
        val encoded = TextReplacementRuleCodec.encode(rules)
        val decoded = TextReplacementRuleCodec.decode(encoded)
        assertEquals(rules, decoded)
    }
}
