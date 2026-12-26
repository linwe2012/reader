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
