package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoadmapContractsTest {
    private val sampleBookId = BookId("roadmap-test-book")

    @Test
    fun bookFormatRecognizesTxtAndMarkdownExtensionsAndMimes() {
        assertEquals(BookFormat.TXT, BookFormat.fromMimeOrName("text/plain", "novel.txt"))
        assertEquals(BookFormat.MARKDOWN, BookFormat.fromMimeOrName("text/markdown", "notes.md"))
        assertEquals(BookFormat.MARKDOWN, BookFormat.fromMimeOrName(null, "guide.markdown"))
        assertEquals(BookFormat.MOBI, BookFormat.fromMimeOrName("application/x-mobipocket-ebook", "book.mobi"))
        assertEquals(BookFormat.MOBI, BookFormat.fromMimeOrName(null, "legacy.prc"))
        assertEquals(BookFormat.AZW3, BookFormat.fromMimeOrName("application/vnd.amazon.ebook", "book.azw3"))
        assertEquals(BookFormat.AZW3, BookFormat.fromMimeOrName("application/x-mobipocket-ebook", "book.kf8"))
        assertTrue(BookFormat.TXT.isPlainOrMarkdown)
        assertTrue(BookFormat.MARKDOWN.isPlainOrMarkdown)
        assertFalse(BookFormat.EPUB.isPlainOrMarkdown)
        assertTrue(BookFormat.MOBI.isKindleFormat)
        assertTrue(BookFormat.AZW3.isKindleFormat)
        assertFalse(BookFormat.EPUB.isKindleFormat)
    }

    @Test
    fun numberedLinePresetMatchesStandaloneAndSkipsBodyText() {
        val text =
            """
            Opening Title

            333.

            He counted 333. Then walked 333.5 miles.

            334.
            """.trimIndent()

        val preview =
            TextBookAnalyzer.preview(
                rawText = text,
                format = BookFormat.TXT,
                fallbackFileName = "book.txt",
                config = HeadingRuleConfig(bookId = sampleBookId, preset = HeadingPreset.NUMBERED_LINE),
            )
        assertTrue(preview.isValid)
        assertEquals(listOf("333.", "334."), preview.headings.map { it.text })
    }

    @Test
    fun markdownPreservesExplicitHeadingsSkipsCodeAndListsAndAllowsIsolatedNumberedLine() {
        val md =
            """
            # Book Title

            ## The Return

            - Item one
            1. List item

            ```
            333.
            ## Not a heading
            ```

            333.

            Body paragraph with 333.5 miles and He counted 333.
            """.trimIndent()

        val result =
            TextBookAnalyzer.analyze(
                rawText = md,
                format = BookFormat.MARKDOWN,
                fallbackFileName = "fallback.md",
                config = HeadingRuleConfig(bookId = sampleBookId, preset = HeadingPreset.NUMBERED_LINE),
            )
        assertEquals("Book Title", result.suggestedTitle)
        assertEquals(listOf("Book Title", "The Return", "333."), result.headings.map { it.text })
        assertEquals(1, result.headings.count { it.text == "The Return" })
        assertEquals(3, result.tocItems.size)
    }

    @Test
    fun numberAndTitleEnglishChineseAndOffPresetsWork() {
        assertEquals(
            listOf("333. The Return", "1.应杰"),
            TextBookAnalyzer
                .preview(
                    "333. The Return\n1.应杰\n333.5 miles",
                    BookFormat.TXT,
                    "a.txt",
                    HeadingRuleConfig(sampleBookId, preset = HeadingPreset.NUMBER_AND_TITLE),
                ).headings
                .map { it.text },
        )
        assertEquals(
            listOf("Chapter 12"),
            TextBookAnalyzer
                .preview(
                    "Chapter 12\nRegular sentence.",
                    BookFormat.TXT,
                    "a.txt",
                    HeadingRuleConfig(sampleBookId, preset = HeadingPreset.ENGLISH_CHAPTER),
                ).headings
                .map { it.text },
        )
        assertEquals(
            listOf("第十二章"),
            TextBookAnalyzer
                .preview(
                    "第十二章\n正文内容。",
                    BookFormat.TXT,
                    "a.txt",
                    HeadingRuleConfig(sampleBookId, preset = HeadingPreset.CHINESE_CHAPTER),
                ).headings
                .map { it.text },
        )
        assertTrue(
            TextBookAnalyzer
                .preview(
                    "Chapter 12\n333.",
                    BookFormat.TXT,
                    "a.txt",
                    HeadingRuleConfig(sampleBookId, detectChaptersEnabled = false, preset = HeadingPreset.ENGLISH_CHAPTER),
                ).headings
                .isEmpty(),
        )
    }

    @Test
    fun customRegexReportsInvalidPatternClearly() {
        val invalid =
            TextBookAnalyzer.preview(
                rawText = "Act I\nHello",
                format = BookFormat.TXT,
                fallbackFileName = "play.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.CUSTOM, customRegex = "[unclosed"),
            )
        assertFalse(invalid.isValid)
        assertNotNull(invalid.errorMessage)
        assertTrue(invalid.errorMessage!!.contains("Invalid regex", ignoreCase = true))

        val valid =
            TextBookAnalyzer.preview(
                rawText = "Act I\nHello\nAct II",
                format = BookFormat.TXT,
                fallbackFileName = "play.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.CUSTOM, customRegex = "^Act [IVX]+$"),
            )
        assertTrue(valid.isValid)
        assertEquals(listOf("Act I", "Act II"), valid.headings.map { it.text })
    }

    @Test
    fun folderScanEvaluatorEnforcesExclusionsHiddenAndTxtMinSize() {
        val cfg =
            FolderScanConfig(
                treeUri = "content://tree/books",
                displayName = "Books",
                includeSubfolders = true,
                discoverTxt = true,
                minTxtSizeBytes = 1024L,
                includeHiddenFiles = false,
                includeHiddenFolders = false,
                excludedPaths = setOf("drafts"),
                excludedPatterns = listOf("*.tmp.txt"),
            )

        assertTrue(FolderScanEvaluator.evaluateFile(cfg, "novel.epub", "novel.epub", null, 50_000).included)
        assertFalse(FolderScanEvaluator.evaluateFile(cfg, "note.txt", "note.txt", null, 120).included)
        assertTrue(FolderScanEvaluator.evaluateFile(cfg, "big.txt", "big.txt", null, 4096).included)
        assertTrue(FolderScanEvaluator.evaluateFile(cfg, "notes.md", "notes.md", null, 100).included)
        assertFalse(FolderScanEvaluator.evaluateFile(cfg, ".secret.epub", ".secret.epub", null, 50_000).included)
        assertFalse(FolderScanEvaluator.evaluateFile(cfg, ".hidden/book.epub", "book.epub", null, 50_000).included)
        assertFalse(FolderScanEvaluator.evaluateFile(cfg, "drafts/book.epub", "book.epub", null, 50_000).included)
        assertFalse(FolderScanEvaluator.evaluateFile(cfg, "ch1.tmp.txt", "ch1.tmp.txt", null, 9000).included)
    }

    @Test
    fun versionComparatorAndAbiAssetSelectionWork() {
        assertTrue(VersionComparator.compare("0.1.0", "v0.2.0") > 0)
        assertTrue(VersionComparator.compare("preview-v0.1.0", "0.1.1") > 0)
        assertEquals(0, VersionComparator.compare("v0.1.0", "preview-v0.1.0"))
        assertEquals(0, VersionComparator.compare("v0.2.18-preview", "preview-v0.2.18"))
        assertTrue(VersionComparator.compare("preview-v0.2.9", "v0.2.18-preview") > 0)
        assertTrue(VersionComparator.compare("0.2.18", "v0.2.19-preview") > 0)
        assertTrue(VersionComparator.compare("0.2.0", "v0.1.9") < 0)
        assertTrue(VersionComparator.compare("0.2.106-beta.1", "v0.2.106-beta.2") > 0)
        assertTrue(VersionComparator.compare("0.2.106-beta.2", "v0.2.106") > 0)
        assertTrue(VersionComparator.compare("0.2.106", "v0.2.106-beta.2") < 0)
        assertTrue(VersionComparator.compare("0.2.106", "v0.2.107-beta.1") > 0)
        assertTrue(VersionComparator.compare("v0.2.106-alpha.1", "v0.2.106-beta.1") > 0)
        assertTrue(VersionComparator.compare("v0.2.106-beta.3", "v0.2.106-rc.1") > 0)
        assertEquals(0, VersionComparator.compare("0.2.106-beta.2", "v0.2.106-beta.2"))

        val betaInfo =
            AppUpdateInfo(
                tagName = "v0.2.106-beta.2",
                version = "0.2.106",
                title = "Reader v0.2.106-beta.2 (Beta)",
                notes = "",
                htmlUrl = "",
                isPrerelease = true,
                assets = emptyList(),
            )
        assertEquals("0.2.106-beta.2", betaInfo.displayVersion)
        assertEquals("0.2.106", betaInfo.copy(tagName = "v0.2.106", isPrerelease = false).displayVersion)

        val assets =
            listOf(
                AppReleaseAsset("reader-v0.2.0-armeabi-v7a.apk", "https://example.com/v7.apk"),
                AppReleaseAsset("reader-v0.2.0-arm64-v8a.apk", "https://example.com/v8.apk"),
                AppReleaseAsset("reader-v0.2.0-universal.apk", "https://example.com/uni.apk"),
                AppReleaseAsset("reader-v0.2.0.aab", "https://example.com/app.aab"),
            )
        assertEquals(
            "reader-v0.2.0-arm64-v8a.apk",
            VersionComparator.selectBestApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))?.name,
        )
        assertEquals(
            "reader-v0.2.0-armeabi-v7a.apk",
            VersionComparator.selectBestApkAsset(assets, listOf("armeabi-v7a"))?.name,
        )
        assertEquals(
            "reader-v0.2.0-universal.apk",
            VersionComparator.selectBestApkAsset(assets, listOf("x86_64"))?.name,
        )
    }

    @Test
    fun textEncodingDetectorHandlesUtf8BomUtf16AndChineseGbk() {
        val chinese = "第一章 初见\n他走进了安静的图书馆。"
        val utf8Bytes = chinese.toByteArray(Charsets.UTF_8)
        assertEquals(chinese, TextEncodingDetector.decode(utf8Bytes).text)

        val gbkBytes = chinese.toByteArray(charset("GB18030"))
        val gbkDecoded = TextEncodingDetector.decode(gbkBytes)
        assertFalse(gbkDecoded.isBinary)
        assertEquals(chinese, gbkDecoded.text)

        val utf16Bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + chinese.toByteArray(Charsets.UTF_16LE)
        val utf16Decoded = TextEncodingDetector.decode(utf16Bytes)
        assertEquals(chinese, utf16Decoded.text)

        val fakePdfBytes = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x37)
        assertTrue(TextEncodingDetector.decode(fakePdfBytes).isBinary)

        // Garbled opening line must never replace the filename.
        assertEquals(
            "fallback",
            TextBookAnalyzer.suggestTitle("\uFFFD\uFFFDX\uFFFD壺\n正文", BookFormat.TXT, "fallback.txt", true),
        )
    }

    @Test
    fun txtWithoutBlankLinesSplitsParagraphsAndCapsOversizedBlocks() {
        val novel = (1..200).joinToString("\n") { "　　第${it}段内容在这里。" }
        val analyzed =
            TextBookAnalyzer.analyze(
                rawText = novel,
                format = BookFormat.TXT,
                fallbackFileName = "novel.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.OFF),
            )
        assertEquals(200, analyzed.blocks.size)

        val giantLine = "这是一个很长的句子。".repeat(500)
        val split =
            TextBookAnalyzer.analyze(
                rawText = giantLine,
                format = BookFormat.TXT,
                fallbackFileName = "giant.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.OFF),
            )
        assertTrue(split.blocks.size >= 4)
        assertTrue(
            split.blocks.all { block ->
                block is TextBlock.Paragraph && block.text.length <= 1_200
            },
        )
    }

    @Test
    fun autoPresetInfersChineseEnglishNumberedAndHandlesPlainProse() {
        val chinesePreview =
            TextBookAnalyzer.preview(
                rawText = "第一章 初见\n他走进了安静的图书馆。\n第二章 重逢\n窗外下着小雨。",
                format = BookFormat.TXT,
                fallbackFileName = "cn.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.AUTO),
            )
        assertEquals(HeadingPreset.CHINESE_CHAPTER, chinesePreview.inferredPreset)
        assertEquals(listOf("第一章 初见", "第二章 重逢"), chinesePreview.headings.map { it.text })

        val englishPreview =
            TextBookAnalyzer.preview(
                rawText = "Chapter 1: Dawn\nThe sun rose.\nChapter 2: Dusk\nNight fell.",
                format = BookFormat.TXT,
                fallbackFileName = "en.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.AUTO),
            )
        assertEquals(HeadingPreset.ENGLISH_CHAPTER, englishPreview.inferredPreset)
        assertEquals(listOf("Chapter 1: Dawn", "Chapter 2: Dusk"), englishPreview.headings.map { it.text })

        val numTitlePreview =
            TextBookAnalyzer.preview(
                rawText = "1. The Beginning\nSome prose.\n2. The Journey\nMore prose.",
                format = BookFormat.TXT,
                fallbackFileName = "numtitle.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.AUTO),
            )
        assertEquals(HeadingPreset.NUMBER_AND_TITLE, numTitlePreview.inferredPreset)
        assertEquals(listOf("1. The Beginning", "2. The Journey"), numTitlePreview.headings.map { it.text })

        val numberedPreview =
            TextBookAnalyzer.preview(
                rawText = "Intro\n\n1.\n\nBody one.\n\n2.\n\nBody two.",
                format = BookFormat.TXT,
                fallbackFileName = "num.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.AUTO),
            )
        assertEquals(HeadingPreset.NUMBERED_LINE, numberedPreview.inferredPreset)
        assertEquals(listOf("1.", "2."), numberedPreview.headings.map { it.text })

        val plainPreview =
            TextBookAnalyzer.preview(
                rawText = "Just a quiet afternoon in the park.\nNothing structured here at all.",
                format = BookFormat.TXT,
                fallbackFileName = "plain.txt",
                config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.AUTO),
            )
        assertNull(plainPreview.inferredPreset)
        assertTrue(plainPreview.headings.isEmpty())
    }

    @Test
    fun indexedTextBookIndexerSupportsAutoPreset() {
        val tempFile = File.createTempFile("auto-preset-test", ".txt")
        try {
            tempFile.writeText("第一章 开始\n正文第一段。\n第二章 继续\n正文第二段。")
            FileSeekableTextSource(tempFile).use { source ->
                val index =
                    TextBookIndexer.buildIndex(
                        source = source,
                        fallbackFileName = tempFile.name,
                        config = HeadingRuleConfig(sampleBookId, preset = HeadingPreset.AUTO),
                    )
                assertEquals(listOf("第一章 开始", "第二章 继续"), index.headings.map { it.text })
            }
        } finally {
            tempFile.delete()
        }
    }
}
