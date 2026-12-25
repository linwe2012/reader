package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class TxtToEpubConverterTest {
    @Test
    fun buildsValidEpub3FromGb18030WebNovel() {
        val sample =
            """
            『围棋：我和AI五五开/作者:一剑刺刺刺』
            『状态:连载中』
            『内容简介:
            一个携带围棋顶尖AI系统的少年穿越故事。』
            爱下电子书Txt版阅读 https://ixdzs8.com
            ------章节内容开始------
            番外七
            一段无关的乱入文本。
            1.应杰
            “白棋差不多可以倒贴目了。”
            棋馆里一堆人围在棋桌旁。
            2.时代的眼泪
            新的一章开始了。
            3.少年和少女
            第三章正文内容。
            """.trimIndent()

        val tmpDir = Files.createTempDirectory("txt-epub-test").toFile()
        try {
            val src = tmpDir.resolve("novel.txt")
            val dst = tmpDir.resolve("novel.epub")
            src.writeBytes(sample.toByteArray(Charset.forName("GB18030")))

            val result = TxtToEpubConverter.convertFile(src, dst, fallbackTitle = "fallback")
            assertEquals("围棋：我和AI五五开", result.title)
            assertEquals("一剑刺刺刺", result.author)
            assertEquals(3, result.chapterCount)
            assertTrue(result.bytesWritten > 0L)

            val entries = mutableListOf<Pair<String, String>>()
            var firstMethod = -1
            ZipInputStream(ByteArrayInputStream(dst.readBytes())).use { zip ->
                var idx = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (idx == 0) firstMethod = entry.method
                    val out = ByteArrayOutputStream()
                    zip.copyTo(out)
                    entries.add(entry.name to out.toString("UTF-8"))
                    idx += 1
                }
            }

            assertEquals("mimetype", entries.first().first)
            assertEquals("application/epub+zip", entries.first().second)
            assertEquals(ZipEntry.STORED, firstMethod)

            val byName = entries.toMap()
            val opf = requireNotNull(byName["OEBPS/content.opf"])
            assertTrue(opf.contains("围棋：我和AI五五开"))
            assertTrue(opf.contains("一剑刺刺刺"))
            assertTrue(opf.contains("OEBPS/chapter_0001.xhtml".removePrefix("OEBPS/")))

            val ch1 = requireNotNull(byName["OEBPS/chapter_0001.xhtml"])
            assertTrue(ch1.contains("1.应杰"))
            assertTrue(ch1.contains("白棋差不多可以倒贴目了"))
            assertTrue(!ch1.contains("无关的乱入文本"))
            assertTrue(!ch1.contains("ixdzs8"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
