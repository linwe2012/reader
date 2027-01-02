package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TxtTypographyTransformerTest {
    @Test
    fun reflowHardWrappedLinesJoinsProseAndPreservesStructure() {
        val lines =
            listOf(
                "Chapter 1 The Beginning",
                "",
                "This is a hard-wrapped line of English prose that runs past",
                "fifty characters and continues onto the next line smoothly.",
                "",
                "- First bullet item",
                "- Second bullet item",
                "1. Ordered item",
                "",
                "\"Wait for me at the corner,\" she called out.",
                "\"I will be right there,\" he answered.",
                "----",
                "      Centered Title",
            )

        val reflowed = TxtTypographyTransformer.reflowHardWrappedLines(lines)
        assertEquals(
            listOf(
                "Chapter 1 The Beginning",
                "",
                "This is a hard-wrapped line of English prose that runs past fifty characters and continues onto the next line smoothly.",
                "",
                "- First bullet item",
                "- Second bullet item",
                "1. Ordered item",
                "",
                "\"Wait for me at the corner,\" she called out.",
                "\"I will be right there,\" he answered.",
                "----",
                "      Centered Title",
            ),
            reflowed,
        )
    }

    @Test
    fun reflowHardWrappedLinesSupportsCustomHeadingPredicateAndCjkJoinsWithoutSpaces() {
        val lines =
            listOf(
                "Custom Marker Section",
                "今天天气非常好，我们沿着河边散步了很久，直到太阳落山也没有觉得",
                "疲惫，反而觉得心情特别舒畅。",
            )

        val reflowed =
            TxtTypographyTransformer.reflowHardWrappedLines(lines) { trimmed ->
                trimmed == "Custom Marker Section"
            }

        assertEquals(
            listOf(
                "Custom Marker Section",
                "今天天气非常好，我们沿着河边散步了很久，直到太阳落山也没有觉得疲惫，反而觉得心情特别舒畅。",
            ),
            reflowed,
        )
    }

    @Test
    fun normalizeFullWidthPunctuationPreservesNumbersUrlsAndEnglish() {
        assertEquals(
            "你好，世界！这是真的吗？注意：第一；第二。",
            TxtTypographyTransformer.normalizeFullWidthPunctuation("你好,世界!这是真的吗?注意:第一;第二."),
        )
        assertEquals(
            "版本3.14发布，耗时12:30，金额1,000元。",
            TxtTypographyTransformer.normalizeFullWidthPunctuation("版本3.14发布,耗时12:30,金额1,000元."),
        )
        assertEquals(
            "访问https://example.com/a?b=1查看！",
            TxtTypographyTransformer.normalizeFullWidthPunctuation("访问https://example.com/a?b=1查看!"),
        )
        assertEquals(
            "中文（English）和（测试）",
            TxtTypographyTransformer.normalizeFullWidthPunctuation("中文(English)和(测试)"),
        )
        val english = "Hello, world! It costs $3.14 at 12:30 (see https://example.com/a?b=1)."
        assertEquals(english, TxtTypographyTransformer.normalizeFullWidthPunctuation(english))
    }

    @Test
    fun convertSmartQuotesHandlesEnglishContractionsAndCjkDialogue() {
        assertEquals(
            "He said “don’t stop” and grabbed the students’ books.",
            TxtTypographyTransformer.convertSmartQuotes("He said \"don't stop\" and grabbed the students' books."),
        )
        assertEquals(
            "他说：“你好，‘世界’！”",
            TxtTypographyTransformer.convertSmartQuotes("他说：\"你好，'世界'！\""),
        )
        assertEquals(
            "她说“没关系。”然后笑了。",
            TxtTypographyTransformer.convertSmartQuotes("她说\"没关系。\"然后笑了。"),
        )
    }

    @Test
    fun applyCjkLatinSpacingIsIdempotent() {
        val once = TxtTypographyTransformer.applyCjkLatinSpacing("使用Android 15和Kotlin进行开发。")
        assertEquals("使用 Android 15 和 Kotlin 进行开发。", once)
        assertEquals(once, TxtTypographyTransformer.applyCjkLatinSpacing(once))
        assertEquals("中文，English!", TxtTypographyTransformer.applyCjkLatinSpacing("中文，English!"))
    }

    @Test
    fun transformLineAppliesEnabledOptionsAndIndent() {
        val options =
            TxtTypographyOptions(
                firstLineIndentCjk = true,
                fullWidthPunctuation = true,
                smartQuotes = true,
                cjkLatinSpacing = true,
            )
        assertEquals(
            "\u3000\u3000他说：“我在用 Android 15 号。”",
            TxtTypographyTransformer.transformLine("他说:\"我在用Android 15号.\"", options),
        )
        // Headings must not be indented.
        assertEquals(
            "第一章 初见",
            TxtTypographyTransformer.transformLine("第一章 初见", options),
        )
        // Pure English lines must not be indented.
        assertEquals(
            "“Hello,” she said.",
            TxtTypographyTransformer.transformLine("\"Hello,\" she said.", options),
        )
    }

    @Test
    fun looksLikeCjkTextDetectsThresholdProperly() {
        assertTrue(TxtTypographyTransformer.looksLikeCjkText("第一章 初见黎明"))
        assertTrue(TxtTypographyTransformer.looksLikeCjkText("a b c d e f 中"))
        assertFalse(TxtTypographyTransformer.looksLikeCjkText("This is pure English prose without CJK."))
        assertFalse(TxtTypographyTransformer.looksLikeCjkText(""))
    }


    @Test
    fun cjkLatinSpacingDefaultsOnAndResetsOn() {
        assertTrue(ReaderSettings.DEFAULT_TXT_CJK_LATIN_SPACING)
        assertTrue(ReaderSettings().txtCjkLatinSpacing)
        assertTrue(ReaderSettings(txtCjkLatinSpacing = false).withResetTxtDefaults().txtCjkLatinSpacing)
    }
}
