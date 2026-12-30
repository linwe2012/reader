package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.Charset

class IndexedTextBookTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun oversizedLineSearchAndWindowAgreeOnFollowingParagraph() {
        val file = tempFolder.newFile("oversized.txt")
        val rare = "\uD842\uDFB7"
        file.writeText("文" + "a".repeat(4 * 1024 * 1024 - 4) + rare + "tail\nfollowing marker")
        FileSeekableTextSource(file).use { source ->
            val config = HeadingRuleConfig(BookId("oversized"), preset = HeadingPreset.OFF)
            val index = TextBookIndexer.buildIndex(source, file.name, config)
            val session = IndexedTextBookSession(source, index)
            val hit = session.searchAll("marker").single()
            val blocks = session.openWindowForLine(hit.lineIndex).analyzedBook.blocks
            assertEquals(hit.lineIndex, blocks.last().lineIndex)
            assertEquals(1, session.searchAll("${rare}tail").size)
        }
    }

    @Test
    fun searchSnippetIncludesWholeCharactersAroundExactMatch() {
        val file = tempFolder.newFile("snippet.txt")
        val rare = "\uD842\uDFB7"
        file.writeText("before${rare}abMarkerxy${rare}after")
        FileSeekableTextSource(file).use { source ->
            val config = HeadingRuleConfig(BookId("snippet"), preset = HeadingPreset.OFF)
            val index = TextBookIndexer.buildIndex(source, file.name, config)
            val hit = TextBookIndexer.searchAll(source, index, "marker", snippetRadius = 3).single()
            assertEquals("…${rare}abMarkerxy$rare…", hit.snippet)
            assertEquals("Marker", hit.snippet.substring(hit.matchStartInSnippet, hit.matchEndInSnippet))
        }
    }

    @Test
    fun longParagraphKeepsSupplementaryCharactersIntactAcrossBlocks() {
        val file = tempFolder.newFile("long.txt")
        val text = "文".repeat(1199) + "\uD842\uDFB7" + "続".repeat(1196) + "  next word"
        file.writeText(text)
        FileSeekableTextSource(file).use { source ->
            val config = HeadingRuleConfig(BookId("long"), preset = HeadingPreset.OFF)
            val index = TextBookIndexer.buildIndex(source, file.name, config)
            val window = IndexedTextBookSession(source, index).openWindowForLine(0)
            val pieces = window.analyzedBook.blocks.map { (it as TextBlock.Paragraph).text }
            assertEquals(
                pieces.runningFold(0) { offset, piece -> offset + piece.length }.dropLast(1),
                window.analyzedBook.blocks.map { (it as TextBlock.Paragraph).lineOffset },
            )
            assertTrue(pieces.size > 1)
            assertTrue(pieces.all { it.length <= 1200 && Charsets.UTF_8.newEncoder().canEncode(it) })
            assertEquals(text, pieces.joinToString(""))
        }
    }

    @Test
    fun searchStopsDuringDenseMatchesInOneChunk() {
        val file = tempFolder.newFile("dense.txt")
        file.writeText("marker ".repeat(1000))
        FileSeekableTextSource(file).use { source ->
            val index = TextBookIndexer.buildIndex(source, file.name, HeadingRuleConfig(BookId("dense")))
            assertEquals(1, index.chunkCount)
            val session = IndexedTextBookSession(source, index)
            var checks = 0
            val partial = session.searchAll("marker", maxResults = 200) { ++checks >= 10 }
            assertTrue("Returned ${partial.size} hits", partial.size in 1..9)
            assertEquals(10, checks)
            assertEquals(listOf(0, 7, 14), session.searchAll("marker", maxResults = 3).map { it.charOffsetInLine })
        }
    }

    @Test
    fun shortReadsPreserveEncodingPreviewAndSearch() {
        val file = tempFolder.newFile("short.txt")
        val content = "Chapter 1\n中文 paragraph\nlast marker"
        file.writeBytes(content.toByteArray(Charsets.UTF_16))
        FileSeekableTextSource(file).use { actual ->
            val source =
                object : SeekableTextSource by actual {
                    override fun readAt(
                        offset: Long,
                        buffer: ByteArray,
                        length: Int,
                    ): Int = actual.readAt(offset, buffer, minOf(length, 1))
                }
            val index = TextBookIndexer.buildIndex(source, file.name, HeadingRuleConfig(BookId("short")))
            assertEquals(2, index.bomOffset)
            val session = IndexedTextBookSession(source, index)
            assertEquals(content, session.readSampleText())
            var checks = 0
            assertTrue(session.searchAll("marker") { ++checks >= 4 }.isEmpty())
            assertEquals(4, checks)
            assertEquals(2, session.searchAll("marker").single().lineIndex)
            assertEquals(
                "last marker",
                (
                    session
                        .openWindowForLine(2)
                        .analyzedBook.blocks
                        .last() as TextBlock.Paragraph
                ).text,
            )
        }
    }

    @Test
    fun reopenReindexesEqualSizeReplacementWithNewTimestamp() {
        val file = tempFolder.newFile("replacement.txt")
        val cache = tempFolder.root.resolve("replacement.idx")
        val config = HeadingRuleConfig(BookId("replacement"), preset = HeadingPreset.ENGLISH_CHAPTER)
        file.writeText("Chapter 1\nold marker")
        FileSeekableTextSource(file).use { source ->
            val first = TextBookIndexer.loadOrBuildIndex(source, cache, file.name, config)
            assertEquals("Chapter 1", first.headings.single().text)
            file.writeText("new marker\nChapter 2")
            assertEquals(source.length, file.length())
            assertTrue(file.setLastModified(source.lastModifiedEpochMs + 5000))
        }
        FileSeekableTextSource(file).use { source ->
            val index = TextBookIndexer.loadOrBuildIndex(source, cache, file.name, config)
            assertEquals("Chapter 2", index.headings.single().text)
            assertEquals(1, index.headings.single().lineIndex)
            assertEquals(0, IndexedTextBookSession(source, index).searchAll("new marker").single().lineIndex)
        }
    }

    @Test
    fun unknownTimeReopenChecksContentWithoutReadingWholeBook() {
        val file = tempFolder.newFile("unknown.txt")
        val cache = tempFolder.root.resolve("unknown.idx")
        val config = HeadingRuleConfig(BookId("unknown"), preset = HeadingPreset.ENGLISH_CHAPTER)
        val body = "body paragraph\n".repeat(10000)
        file.writeText(body + "Chapter 1\nold marker\n" + body)
        FileSeekableTextSource(file).use { actual ->
            var bytes = 0
            val source =
                object : SeekableTextSource by actual {
                    override val lastModifiedEpochMs = 0L

                    override fun readAt(
                        offset: Long,
                        buffer: ByteArray,
                        length: Int,
                    ): Int = actual.readAt(offset, buffer, length).also { bytes += it }
                }

            fun reopen() = TextBookIndexer.loadOrBuildIndex(source, cache, file.name, config)
            val first = reopen()
            assertEquals("Chapter 1", first.headings.single().text)
            bytes = 0
            assertEquals(first, reopen())
            assertTrue(bytes <= 12 * 1024)
            file.writeText(body + "new\nmarker\nChapter 2\n" + body)
            assertEquals(source.length, file.length())
            val updated = reopen()
            assertEquals("Chapter 2", updated.headings.single().text)
            assertEquals(10002, updated.headings.single().lineIndex)
            assertEquals(TextBookIndexer.buildIndex(source, file.name, config), updated)
            assertEquals(10001, IndexedTextBookSession(source, updated).searchAll("marker").single().lineIndex)
        }
    }

    @Test
    fun prematureEofCannotPoisonReopenedIndex() {
        val file = tempFolder.newFile("truncated.txt")
        val cache = tempFolder.root.resolve("retry.idx")
        val config = HeadingRuleConfig(BookId("retry"), preset = HeadingPreset.ENGLISH_CHAPTER)
        val content = "Chapter 1\n" + "body\n".repeat(16000) + "Chapter 2\nlast marker"
        file.writeText(content)
        FileSeekableTextSource(file).use { source ->
            file.writeText(content.take(70000))
            val result = runCatching { TextBookIndexer.loadOrBuildIndex(source, cache, file.name, config) }
            assertTrue(result.exceptionOrNull() is java.io.EOFException)
            assertFalse(cache.exists())
            file.writeText(content)
            val index = TextBookIndexer.loadOrBuildIndex(source, cache, file.name, config)
            assertEquals(2, index.headings.size)
            assertEquals(16002, IndexedTextBookSession(source, index).searchAll("marker").single().lineIndex)
        }
    }

    @Test
    fun gb18030MultibyteChunksNeverSplitCharactersAndMatchHeadings() {
        val gb18030 = Charset.forName("GB18030")
        val content =
            buildString {
                repeat(40) { ch ->
                    appendLine("${ch + 1}.第${ch + 1}章 围棋与AI")
                    repeat(6) { p ->
                        appendLine("这是第${ch + 1}章第${p + 1}段，落子无悔，局势胶着。你好，世界！\uD842\uDFB7")
                    }
                }
            }
        val bookFile = tempFolder.newFile("novel_gb18030.txt")
        bookFile.writeBytes(content.toByteArray(gb18030))
        val cacheFile = tempFolder.newFile("novel_gb18030.idx")

        val config =
            HeadingRuleConfig(
                bookId = BookId("gb18030-book"),
                preset = HeadingPreset.NUMBER_AND_TITLE,
            )

        FileSeekableTextSource(bookFile).use { source ->
            val index =
                TextBookIndexer.loadOrBuildIndex(
                    source = source,
                    cacheFile = cacheFile,
                    fallbackFileName = "novel_gb18030.txt",
                    config = config,
                    targetChunkBytes = 512,
                )

            assertEquals("GB18030", index.charsetName)
            assertTrue("Expected multiple chunks for small targetChunkBytes", index.chunkCount > 5)
            assertEquals(40, index.headings.size)
            assertEquals("1.第1章 围棋与AI", index.headings.first().text)
            assertEquals("40.第40章 围棋与AI", index.headings.last().text)

            // Random seek across every chunk and verify zero U+FFFD replacement chars.
            for (chunkIdx in 0 until index.chunkCount) {
                val window = TextBookIndexer.readWindow(source, index, chunkIdx, chunkIdx)
                for (block in window.analyzedBook.blocks) {
                    val text =
                        when (block) {
                            is TextBlock.Heading -> block.text
                            is TextBlock.Paragraph -> block.text
                            else -> ""
                        }
                    assertFalse("Garbled replacement char in chunk $chunkIdx: $text", '\uFFFD' in text)
                }
            }

            // O(log N) TOC jump directly to chapter 30.
            val ch30 = index.headings[29]
            val session = IndexedTextBookSession(source, index, windowRadiusChunks = 0)
            val win30 = session.openWindowForLine(ch30.lineIndex)
            assertTrue(
                win30.analyzedBook.blocks.any { it is TextBlock.Heading && it.text == ch30.text },
            )
        }
    }

    @Test
    fun indexCacheTracksDetectionModeWithUnchangedPresetAndPattern() {
        val file = tempFolder.newFile("modes.txt").apply { writeText("Chapter 1\nFirst passage\nMarker A\nSecond passage") }
        val cache = tempFolder.newFile("modes.idx")
        val heuristics =
            HeadingRuleConfig(
                BookId("modes"),
                detectionMode = HeadingDetectionMode.HEURISTICS,
                customRegex = "Marker [A-Z]",
            )
        val pattern = heuristics.copy(detectionMode = HeadingDetectionMode.AI_PATTERN, enableLocalLlmSuggestions = true)
        FileSeekableTextSource(file).use { source ->
            fun chapters(config: HeadingRuleConfig) =
                TextBookIndexer.loadOrBuildIndex(source, cache, file.name, config).headings.map { it.text }

            assertEquals(listOf("Chapter 1"), chapters(heuristics))
            assertEquals(listOf("Marker A"), chapters(pattern))
            assertEquals(listOf("Chapter 1"), chapters(heuristics))
        }
    }

    @Test
    fun indexCacheRoundTripsAndInvalidatesWhenFileOrRuleChanges() {
        val bookFile = tempFolder.newFile("cache_test.txt")
        bookFile.writeText(
            (1..30).joinToString("\n") { "Chapter $it\nLine body for chapter $it with readable text." },
            Charsets.UTF_8,
        )
        val cacheFile = tempFolder.newFile("cache_test.idx")
        val englishConfig = HeadingRuleConfig(BookId("b1"), preset = HeadingPreset.ENGLISH_CHAPTER)
        val offConfig = HeadingRuleConfig(BookId("b1"), preset = HeadingPreset.OFF)

        FileSeekableTextSource(bookFile).use { source ->
            val built = TextBookIndexer.loadOrBuildIndex(source, cacheFile, "cache_test.txt", englishConfig, targetChunkBytes = 256)
            assertEquals(30, built.headings.size)

            val loaded = TextBookIndex.readFrom(cacheFile)
            assertNotNull(loaded)
            assertEquals(built, loaded)
            assertTrue(loaded!!.matches(source.length, source.lastModifiedEpochMs, TextBookIndexer.headingRuleSignature(englishConfig)))
            assertFalse(loaded.matches(source.length, source.lastModifiedEpochMs, TextBookIndexer.headingRuleSignature(offConfig)))
            assertFalse(
                loaded.matches(source.length + 10L, source.lastModifiedEpochMs, TextBookIndexer.headingRuleSignature(englishConfig)),
            )

            // Rebuilding with OFF rule invalidates and replaces the cache.
            val rebuiltOff = TextBookIndexer.loadOrBuildIndex(source, cacheFile, "cache_test.txt", offConfig, targetChunkBytes = 256)
            assertEquals(0, rebuiltOff.headings.size)
        }
    }

    @Test
    fun detectsUtf16LeBomAndChunksOnAlignedNewlines() {
        val text = (1..20).joinToString("\r\n") { "Chapter $it\r\n日本語と中文のテキスト。" }
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val bookFile = tempFolder.newFile("utf16.txt")
        bookFile.writeBytes(bom + text.toByteArray(Charsets.UTF_16LE))

        val config = HeadingRuleConfig(BookId("u16"), preset = HeadingPreset.ENGLISH_CHAPTER)
        FileSeekableTextSource(bookFile).use { source ->
            val index = TextBookIndexer.buildIndex(source, "utf16.txt", config, targetChunkBytes = 256)
            assertEquals("UTF-16LE", index.charsetName)
            assertEquals(2, index.bomOffset)
            assertTrue(index.chunkCount > 1)
            assertEquals(20, index.headings.size)

            val midWindow = TextBookIndexer.readWindow(source, index, 1, 1)
            val allText =
                midWindow.analyzedBook.blocks.joinToString("\n") { block ->
                    when (block) {
                        is TextBlock.Heading -> block.text
                        is TextBlock.Paragraph -> block.text
                        else -> ""
                    }
                }
            assertFalse('\uFFFD' in allText)
            assertTrue(allText.contains("日本語と中文のテキスト。"))
        }
    }

    @Test
    fun redetectsLegacyEncodingAfterLongAsciiPreface() {
        val gb18030 = Charset.forName("GB18030")
        val asciiHeader = "Preface line with ASCII metadata.\n".repeat(40)
        val chineseBody = "1.开篇\n这是藏在英文前言后面的中文GB18030正文。\n".repeat(10)
        val bookFile = tempFolder.newFile("ascii_then_gb.txt")
        bookFile.writeBytes((asciiHeader + chineseBody).toByteArray(gb18030))

        val config = HeadingRuleConfig(BookId("ascii-gb"), preset = HeadingPreset.NUMBER_AND_TITLE)
        FileSeekableTextSource(bookFile).use { source ->
            val index = TextBookIndexer.buildIndex(source, "ascii_then_gb.txt", config, targetChunkBytes = 512)
            assertEquals("GB18030", index.charsetName)
            val lastWin = TextBookIndexer.readWindow(source, index, index.chunkCount - 1, index.chunkCount - 1)
            val joined =
                lastWin.analyzedBook.blocks.joinToString("\n") {
                    when (it) {
                        is TextBlock.Heading -> it.text
                        is TextBlock.Paragraph -> it.text
                        else -> ""
                    }
                }
            assertFalse('\uFFFD' in joined)
            assertTrue(joined.contains("这是藏在英文前言后面的中文GB18030正文。"))
        }
    }

    @Test
    fun progressionJumpRecoversExactChunkAtLineBoundary() {
        val file = tempFolder.newFile("boundary.txt")
        file.writeText((0..22).joinToString("\n") { "Passage $it".padEnd(600, 'x') })
        FileSeekableTextSource(file).use { source ->
            val config = HeadingRuleConfig(BookId("boundary"), preset = HeadingPreset.OFF)
            val index = TextBookIndexer.buildIndex(source, file.name, config, targetChunkBytes = 1024)
            val session = IndexedTextBookSession(source, index, windowRadiusChunks = 0)
            assertEquals(15, session.openWindowForLine(15).startLineIndex)
            assertEquals(15, session.openWindowForProgression(index.lineToProgression(15)).startLineIndex)
            assertEquals(12, session.openWindowForProgression(14.99 / 22).startLineIndex)
        }
    }

    @Test
    fun progressionJumpIncludesMiddleLineDespiteUnevenByteLengths() {
        val file = tempFolder.newFile("uneven.txt")
        file.writeText((0..1000).joinToString("\n") { if (it < 100) "x".repeat(512) else "Passage $it" })
        FileSeekableTextSource(file).use { source ->
            val config = HeadingRuleConfig(BookId("uneven"), preset = HeadingPreset.OFF)
            val index = TextBookIndexer.buildIndex(source, file.name, config, targetChunkBytes = 1024)
            val window = IndexedTextBookSession(source, index).openWindowForProgression(0.5)
            assertTrue(window.analyzedBook.blocks.any { it.lineIndex == 500 })
            assertTrue(window.startByteOffset > 0L)
            assertTrue(window.endByteOffset < index.fileSizeBytes)
        }
    }

    @Test
    fun progressionJumpOpensExactTargetWindowWithoutReadingFullFile() {
        val lines = (0 until 500).map { i -> "Line $i: Quick brown fox jumps over the lazy dog." }
        val bookFile = tempFolder.newFile("jump_test.txt")
        bookFile.writeText(lines.joinToString("\n"), Charsets.UTF_8)

        val config = HeadingRuleConfig(BookId("jump"), preset = HeadingPreset.OFF)
        FileSeekableTextSource(bookFile).use { source ->
            val index = TextBookIndexer.buildIndex(source, "jump_test.txt", config, targetChunkBytes = 1024)
            val session = IndexedTextBookSession(source, index, windowRadiusChunks = 0)
            val midWin = session.openWindowForProgression(0.5)
            assertTrue(midWin.startLineIndex in 180..320)
            assertTrue(midWin.startByteOffset > 0L)
            assertTrue(midWin.endByteOffset < index.fileSizeBytes)
        }
    }

    @Test
    fun splitCrLfAtReadBoundaryCountsAsOneSeparator() {
        val file = tempFolder.newFile("boundary.txt")
        val prefix = "first\r" + "x".repeat(64 * 1024 - 7)
        file.writeText("$prefix\r\nfinal marker")
        FileSeekableTextSource(file).use { source ->
            val config = HeadingRuleConfig(BookId("boundary"), preset = HeadingPreset.ENGLISH_CHAPTER)
            val index = TextBookIndexer.buildIndex(source, file.name, config, targetChunkBytes = 512)
            assertEquals(3, index.totalLines)
            val session = IndexedTextBookSession(source, index, windowRadiusChunks = 0)
            val hit = session.searchAll("marker").single()
            assertEquals(2, hit.lineIndex)
            val blocks = session.openWindowForLine(hit.lineIndex).analyzedBook.blocks
            assertEquals("final marker", (blocks.last() as TextBlock.Paragraph).text)
        }
    }

    @Test
    fun mixedLineEndingsKeepSearchAndReopenedWindowsAligned() {
        checkSearchLines("mixed", Charsets.UTF_8, listOf("\r", "\r\n", "\n"))
    }

    @Test
    fun utf16NewlineLookalikesDoNotSplitSearchWindows() {
        checkSearchLines("little", Charsets.UTF_16LE, listOf("\n"))
        checkSearchLines("big", Charsets.UTF_16BE, listOf("\n"))
    }

    private fun checkSearchLines(
        name: String,
        charset: Charset,
        endings: List<String>,
    ) {
        val lines = List(80) { "Paragraph $it \u0A00 marker " + "x".repeat(64) }
        val text = lines.mapIndexed { i, line -> line + endings[i % endings.size] }.joinToString("")
        val file = tempFolder.newFile("$name.txt")
        file.writeText(if (charset == Charsets.UTF_8) text else "\uFEFF$text", charset)
        FileSeekableTextSource(file).use { source ->
            val config = HeadingRuleConfig(BookId(name), preset = HeadingPreset.ENGLISH_CHAPTER)
            val index = TextBookIndexer.buildIndex(source, file.name, config, targetChunkBytes = 512)
            assertEquals(lines.size, index.totalLines)
            assertTrue(index.chunkCount > 1)
            val session = IndexedTextBookSession(source, index, windowRadiusChunks = 0)
            val hits = session.searchAll("marker")
            assertEquals(lines.indices.toList(), hits.map { it.lineIndex })
            for (hit in hits) {
                assertEquals("marker", hit.snippet.substring(hit.matchStartInSnippet, hit.matchEndInSnippet))
                val window = session.openWindowForLine(hit.lineIndex)
                val block = window.analyzedBook.blocks.single { it.lineIndex == hit.lineIndex } as TextBlock.Paragraph
                assertEquals(lines[hit.lineIndex], block.text)
            }
        }
    }

    @Test
    fun searchAllStreamsAcrossAllChunksAndResolvesChaptersAndOffsets() {
        val content =
            buildString {
                repeat(25) { ch ->
                    appendLine("Chapter ${ch + 1}")
                    repeat(8) { p ->
                        if (ch == 0 && p == 2) {
                            appendLine("Opening clue: 围棋终局在此。")
                        } else if (ch == 12 && p == 4) {
                            appendLine("Middle mention of 围棋终局 in chapter thirteen.")
                        } else if (ch == 24 && p == 6) {
                            appendLine("Final chapter echoes 围棋终局 at the very end.")
                        } else {
                            appendLine("Filler paragraph $p in chapter ${ch + 1} with ordinary narrative text.")
                        }
                    }
                }
            }
        val bookFile = tempFolder.newFile("whole_book_search.txt")
        bookFile.writeText(content, Charsets.UTF_8)

        val config = HeadingRuleConfig(BookId("search-book"), preset = HeadingPreset.ENGLISH_CHAPTER)
        FileSeekableTextSource(bookFile).use { source ->
            val index = TextBookIndexer.buildIndex(source, "whole_book_search.txt", config, targetChunkBytes = 512)
            assertTrue("Expected multiple chunks", index.chunkCount > 5)

            val session = IndexedTextBookSession(source, index, windowRadiusChunks = 0)
            val hits = session.searchAll("围棋终局", maxResults = 50)
            assertEquals(3, hits.size)
            assertEquals("Chapter 1", hits[0].chapterTitle)
            assertEquals("Chapter 13", hits[1].chapterTitle)
            assertEquals("Chapter 25", hits[2].chapterTitle)
            for (hit in hits) {
                assertEquals("围棋终局", hit.snippet.substring(hit.matchStartInSnippet, hit.matchEndInSnippet))
            }

            // Single CJK character query works, while single ASCII character returns empty.
            val singleCjkHits = session.searchAll("终", maxResults = 10)
            assertEquals(3, singleCjkHits.size)
            assertTrue(session.searchAll("a", maxResults = 10).isEmpty())

            // Respects maxResults cap.
            val capped = session.searchAll("Filler", maxResults = 5)
            assertEquals(5, capped.size)
        }
    }
}
