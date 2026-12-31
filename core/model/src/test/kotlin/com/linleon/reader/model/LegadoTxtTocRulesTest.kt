package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegadoTxtTocRulesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val bookId = BookId("legado-toc-test")

    @Test
    fun detectsBonusExtraChapterInsideNumberedBookAndRejectsAuthorNotesAndDialogue() {
        val text =
            """
            1.初见围棋
            应杰看着棋盘沉思。
            468.后记
            双方上面的战斗，一触即发！
            而此时，应杰正在赶来的路上。
            PS：新书已发！
            《都重生了谁下围棋啊》
            都重生八十年代了，谁去下围棋啊？
            你说比赛拿的是2024年数额的奖金？
            番外三
            “累死我了！莹子让一让，给我空个位置坐下来呀。”
            看了一眼气喘吁吁坐下来的应杰，夏莹莹悲哀的叹了一口气。
            番外四：海南之行
            正文结束后的温馨日常。
            """.trimIndent()

        val preview =
            TextBookAnalyzer.preview(
                rawText = text,
                format = BookFormat.TXT,
                fallbackFileName = "go_ai.txt",
                config = HeadingRuleConfig(bookId = bookId, preset = HeadingPreset.AUTO),
            )
        assertTrue(preview.isValid)
        assertEquals(HeadingPreset.NUMBER_AND_TITLE, preview.inferredPreset)
        assertEquals(
            listOf("1.初见围棋", "468.后记", "番外三", "番外四：海南之行"),
            preview.headings.map { it.text },
        )

        // Verify the streaming TXT indexer produces the exact same headings.
        val file = tempFolder.newFile("go_ai.txt").apply { writeText(text) }
        FileSeekableTextSource(file).use { source ->
            val index =
                TextBookIndexer.buildIndex(
                    source = source,
                    fallbackFileName = file.name,
                    config = HeadingRuleConfig(bookId = bookId, preset = HeadingPreset.AUTO),
                )
            assertEquals(
                listOf("1.初见围棋", "468.后记", "番外三", "番外四：海南之行"),
                index.headings.map { it.text },
            )
        }
    }

    @Test
    fun supportsLegadoChineseFormatsAndNegativeLookaheads() {
        val bracketed =
            """
            序章 棋魂觉醒
            正文内容。
            【第一章】落子无悔
            “第一节课开始了。”
            第一节课老师讲了很多。
            正文 第二章 终局之战！
            第一部分先放一边。
            第一集合并完成。
            完本感言
            感谢大家一路陪伴。
            """.trimIndent()

        val preview =
            TextBookAnalyzer.preview(
                rawText = bracketed,
                format = BookFormat.TXT,
                fallbackFileName = "cn_novel.txt",
                config = HeadingRuleConfig(bookId = bookId, preset = HeadingPreset.AUTO),
            )
        assertEquals(HeadingPreset.CHINESE_CHAPTER, preview.inferredPreset)
        assertEquals(
            listOf("序章 棋魂觉醒", "【第一章】落子无悔", "正文 第二章 终局之战！", "完本感言"),
            preview.headings.map { it.text },
        )
    }

    @Test
    fun supportsLegadoVolumeSymbolBracketedAndChineseNumeralSeparators() {
        val volumeText =
            """
            卷一 初入江湖
            少年背起行囊。
            卷二 风起云涌
            江湖风波再起。
            """.trimIndent()
        assertEquals(
            listOf("卷一 初入江湖", "卷二 风起云涌"),
            TextBookAnalyzer
                .preview(volumeText, BookFormat.TXT, "vol.txt", HeadingRuleConfig(bookId, preset = HeadingPreset.AUTO))
                .headings
                .map { it.text },
        )

        val dunhaoNumbered =
            """
            123、黑子先行
            棋局开始。
            124、白子应手
            局势胶着。
            """.trimIndent()
        assertEquals(
            listOf("123、黑子先行", "124、白子应手"),
            TextBookAnalyzer
                .preview(dunhaoNumbered, BookFormat.TXT, "num.txt", HeadingRuleConfig(bookId, preset = HeadingPreset.AUTO))
                .headings
                .map { it.text },
        )

        val cnNumeral =
            """
            一、初见
            那年春天。
            二、重逢
            那年秋天。
            尾声
            故事结束。
            """.trimIndent()
        assertEquals(
            listOf("一、初见", "二、重逢", "尾声"),
            TextBookAnalyzer
                .preview(cnNumeral, BookFormat.TXT, "cnnum.txt", HeadingRuleConfig(bookId, preset = HeadingPreset.AUTO))
                .headings
                .map { it.text },
        )

        val jinjiang =
            """
            ☆、初遇
            正文一。
            ☆、相知
            正文二。
            """.trimIndent()
        assertEquals(
            listOf("☆、初遇", "☆、相知"),
            TextBookAnalyzer
                .preview(jinjiang, BookFormat.TXT, "jj.txt", HeadingRuleConfig(bookId, preset = HeadingPreset.AUTO))
                .headings
                .map { it.text },
        )
    }

    @Test
    fun supportsEnglishExtrasAndRomanNumeralsWhileSkippingProseSentences() {
        val roman =
            """
            Prologue
            Before the match began.
            I. Opening Moves
            He played the corner star point.
            II. Middle Game
            The fight escalated quickly.
            Afterword: Notes from the Author
            Thank you for reading.
            """.trimIndent()

        val preview =
            TextBookAnalyzer.preview(
                rawText = roman,
                format = BookFormat.TXT,
                fallbackFileName = "roman.txt",
                config = HeadingRuleConfig(bookId = bookId, preset = HeadingPreset.AUTO),
            )
        assertEquals(HeadingPreset.ENGLISH_CHAPTER, preview.inferredPreset)
        assertEquals(
            listOf("Prologue", "I. Opening Moves", "II. Middle Game", "Afterword: Notes from the Author"),
            preview.headings.map { it.text },
        )

        // Prose sentences starting with companion keywords must not false-positive.
        assertFalse(LegadoTxtTocRules.passesHeadingGuards("番外我还没写完，大家先等等吧。", 50, false))
        assertFalse(LegadoTxtTocRules.passesHeadingGuards("“番外三”", 50, false))
    }
}
