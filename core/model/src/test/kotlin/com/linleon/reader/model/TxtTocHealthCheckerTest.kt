package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TxtTocHealthCheckerTest {
    @Test
    fun extractAndParseChapterNumbersSupportsArabicAndChinese() {
        assertEquals(458, TxtTocHealthChecker.extractChapterNumber("Chapter 458: Dawn"))
        assertEquals(458, TxtTocHealthChecker.extractChapterNumber("458. Return"))
        assertEquals(458, TxtTocHealthChecker.extractChapterNumber("458.高原"))
        assertEquals(461, TxtTocHealthChecker.extractChapterNumber("461.神之一挖"))
        assertEquals(null, TxtTocHealthChecker.extractChapterNumber("3.14 pi"))
        assertEquals(458, TxtTocHealthChecker.extractChapterNumber("第458章 归来"))
        assertEquals(1, TxtTocHealthChecker.extractChapterNumber("第一章 初见"))
        assertEquals(458, TxtTocHealthChecker.extractChapterNumber("第四百五十八章 黎明"))
        assertEquals(120, TxtTocHealthChecker.extractChapterNumber("第一百二十回 结局"))
        assertEquals(2, TxtTocHealthChecker.extractChapterNumber("卷二 风云"))
        assertEquals(1001, TxtTocHealthChecker.parseChineseNumeral("一千零一"))
        assertEquals(2345, TxtTocHealthChecker.parseChineseNumeral("两千三百四十五"))
        assertEquals(120, TxtTocHealthChecker.parseChineseNumeral("一百二"))
        assertEquals(2024, TxtTocHealthChecker.parseChineseNumeral("二〇二四"))
    }

    @Test
    fun healthyTocReportsNoIssues() {
        val headings =
            listOf(
                TextHeading(lineIndex = 0, title = "第一章 开始", progression = 0.0),
                TextHeading(lineIndex = 10, title = "第二章 转折", progression = 0.5),
                TextHeading(lineIndex = 20, title = "第三章 结束", progression = 1.0),
            )
        val report = TxtTocHealthChecker.analyze(headings, totalLines = 30)
        assertTrue(report.isHealthy)
        assertEquals(3, report.totalHeadings)
        assertTrue(report.issues.isEmpty())
    }

    @Test
    fun detectsMissingRangeDuplicateAndShortStub() {
        val headings =
            listOf(
                TextHeading(lineIndex = 0, title = "Chapter 1: Intro"),
                TextHeading(lineIndex = 1, title = "Chapter 2: Stub Next"),
                TextHeading(lineIndex = 15, title = "Chapter 2: Stub Next"),
                TextHeading(lineIndex = 30, title = "Chapter 5: Jump"),
            )
        val report = TxtTocHealthChecker.analyze(headings, totalLines = 60)
        assertFalse(report.isHealthy)

        val stub = report.issues.first { it.kind == TocIssueKind.SHORT_STUB }
        assertEquals(0, stub.startLine)
        assertEquals(1, stub.endLine)

        val dup = report.issues.first { it.kind == TocIssueKind.DUPLICATE_CHAPTER }
        assertEquals(2, dup.actualNumber)
        assertEquals(1, dup.startLine)
        assertEquals(15, dup.endLine)

        val missing = report.issues.first { it.kind == TocIssueKind.MISSING_RANGE }
        assertEquals(3, missing.expectedNumber)
        assertEquals(5, missing.actualNumber)
        assertEquals(15, missing.startLine)
        assertEquals(30, missing.endLine)
    }

    @Test
    fun volumeHeadingFollowedByChapterOneDoesNotFalseFlagDuplicate() {
        val headings =
            listOf(
                TextHeading(lineIndex = 0, title = "卷一 起风"),
                TextHeading(lineIndex = 5, title = "第一章 初见"),
                TextHeading(lineIndex = 20, title = "第二章 相识"),
                TextHeading(lineIndex = 40, title = "卷二 暗流"),
                TextHeading(lineIndex = 45, title = "第一章 再遇"),
            )
        val report = TxtTocHealthChecker.analyze(headings, totalLines = 80)
        assertTrue(report.isHealthy)
    }
}
