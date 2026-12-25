package com.linleon.reader.model

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Extracted metadata & chapter preview returned by [TxtToEpubConverter]. */
data class EpubConversionResult(
    val title: String,
    val author: String?,
    val sourceCharsetName: String,
    val chapterCount: Int,
    val bytesWritten: Long,
)

/**
 * Pure-Kotlin, zero-dependency converter that turns plain-text novels (GB18030, GBK, Big5,
 * Shift_JIS, UTF-8, etc.) into valid UTF-8 EPUB 3 packages with clickable Table of Contents,
 * extracted metadata, cleaned promo lines, and a minimalist typographic SVG cover.
 */
object TxtToEpubConverter {
    private const val MIN_CHAPTERS_FOR_NUMBERED_REGEX = 3
    private val BOOK_HEADER_REGEX =
        Regex("^[『《]([^/／》』]+?)(?:[/／]\\s*作者\\s*[:：]\\s*([^』》]+))?[』》]\\s*$")
    private val SYNOPSIS_START_REGEX = Regex("^『?\\s*内容简介\\s*[:：]\\s*(.*)$")
    private val CN_CHAPTER_REGEX =
        Regex(
            "^\\s*(第[零一二三四五六七八九十百千万0-9]+[章节回卷篇集部][^\\n。！？；，]{0,40}" +
                "|番外[^\\n。！？；，]{0,40}|序[章言]?[^\\n。！？；，]{0,30})\\s*$",
        )
    private val NUMBERED_CHAPTER_REGEX =
        Regex("^\\s*(?:第\\d+章\\s*)?(\\d{1,4})[.、．]\\s*(\\S[^\\n]{0,44})\\s*$")
    private val EN_CHAPTER_REGEX = Regex("^\\s*(?:Chapter|CHAPTER)\\s+\\d+[^\\n]{0,60}\\s*$")
    private val PROMO_LINE_REGEX =
        Regex("(https?://|ixdzs|电子书.*下载|------章节内容开始------)", RegexOption.IGNORE_CASE)

    /** Converts [sourceFile] into a valid EPUB 3 file at [outputFile] without modifying the source. */
    fun convertFile(
        sourceFile: File,
        outputFile: File,
        fallbackTitle: String,
        fallbackAuthor: String? = null,
    ): EpubConversionResult {
        val rawBytes = sourceFile.readBytes()
        val decoded = TextEncodingDetector.decode(rawBytes)
        require(!decoded.isBinary) { "File appears to be binary rather than plain text." }
        val parent = outputFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tempFile = File(parent ?: outputFile.absoluteFile.parentFile, ".${outputFile.name}.epub.tmp")
        return try {
            val result =
                tempFile.outputStream().use { out ->
                    convertTextToStream(
                        rawText = decoded.text,
                        sourceCharsetName = decoded.charsetName,
                        fallbackTitle = fallbackTitle,
                        fallbackAuthor = fallbackAuthor,
                        output = out,
                    )
                }
            val size = tempFile.length()
            if (outputFile.exists() && !outputFile.delete()) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            } else if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }
            result.copy(bytesWritten = size)
        } catch (err: Exception) {
            tempFile.delete()
            throw err
        }
    }

    /** Converts decoded [rawText] into an EPUB 3 stream written to [output]. */
    fun convertTextToStream(
        rawText: String,
        sourceCharsetName: String,
        fallbackTitle: String,
        fallbackAuthor: String? = null,
        output: OutputStream,
    ): EpubConversionResult {
        val parsed = parseNovel(rawText, fallbackTitle, fallbackAuthor)
        val bookUuid = "urn:uuid:${UUID.nameUUIDFromBytes("${parsed.title}:${parsed.author}".toByteArray())}"
        val language =
            if (parsed.chapters.any { ch -> ch.lines.any { line -> line.any { it.code > 0x4E00 } } }) "zh" else "en"

        val countingOut = CountingOutputStream(output)
        ZipOutputStream(countingOut, StandardCharsets.UTF_8).use { zip ->
            // EPUB spec requires `mimetype` as the very first entry, stored uncompressed with no extra field.
            writeStoredEntry(zip, "mimetype", "application/epub+zip".toByteArray(StandardCharsets.US_ASCII))
            writeUtf8Entry(zip, "META-INF/container.xml", containerXml())
            writeUtf8Entry(zip, "OEBPS/style.css", baseCss())
            writeUtf8Entry(zip, "OEBPS/cover.svg", buildCoverSvg(parsed.title, parsed.author))
            writeUtf8Entry(zip, "OEBPS/cover.xhtml", coverXhtml(parsed.title))

            parsed.chapters.forEachIndexed { idx, chapter ->
                val fileName = chapterFileName(idx)
                writeUtf8Entry(zip, "OEBPS/$fileName", chapterXhtml(chapter.title, chapter.lines, language))
            }

            writeUtf8Entry(zip, "OEBPS/nav.xhtml", navXhtml(parsed.title, parsed.chapters, language))
            writeUtf8Entry(zip, "OEBPS/toc.ncx", tocNcx(bookUuid, parsed.title, parsed.chapters))
            writeUtf8Entry(
                zip,
                "OEBPS/content.opf",
                contentOpf(
                    uuid = bookUuid,
                    title = parsed.title,
                    author = parsed.author,
                    description = parsed.description,
                    language = language,
                    chapters = parsed.chapters,
                ),
            )
        }

        return EpubConversionResult(
            title = parsed.title,
            author = parsed.author,
            sourceCharsetName = sourceCharsetName,
            chapterCount = parsed.chapters.size,
            bytesWritten = countingOut.count,
        )
    }

    private fun parseNovel(
        rawText: String,
        fallbackTitle: String,
        fallbackAuthor: String?,
    ): ParsedNovel {
        val lines = rawText.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var title = fallbackTitle.trim().ifBlank { "Untitled" }
        var author = fallbackAuthor?.trim()?.takeIf { it.isNotBlank() }
        val descLines = mutableListOf<String>()
        var inSynopsis = false
        var contentStartIndex = 0

        var foundTitle = false
        val scanLimit = minOf(lines.size, 30)
        for (i in 0 until scanLimit) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("『状态:") || trimmed.startsWith("『狀態:")) {
                contentStartIndex = i + 1
                continue
            }
            val headerMatch = BOOK_HEADER_REGEX.matchEntire(trimmed)
            if (headerMatch != null) {
                title = headerMatch.groupValues[1].trim().ifBlank { title }
                val foundAuthor = headerMatch.groupValues[2].trim()
                if (foundAuthor.isNotBlank()) author = foundAuthor
                contentStartIndex = i + 1
                continue
            }
            val synMatch = SYNOPSIS_START_REGEX.matchEntire(trimmed)
            if (synMatch != null) {
                inSynopsis = true
                val firstPart = synMatch.groupValues[1].removeSuffix("』").trim()
                if (firstPart.isNotEmpty()) descLines.add(firstPart)
                contentStartIndex = i + 1
                continue
            }
            if (PROMO_LINE_REGEX.containsMatchIn(trimmed)) {
                inSynopsis = false
                contentStartIndex = i + 1
                continue
            }
            if (inSynopsis) {
                descLines.add(trimmed.removeSuffix("』").trim())
                if (trimmed.endsWith("』")) inSynopsis = false
                contentStartIndex = i + 1
                continue
            }
            if (!foundTitle) {
                val headerMatch = BOOK_HEADER_REGEX.matchEntire(trimmed)
                if (headerMatch != null) {
                    val extractedTitle = headerMatch.groupValues[1].trim()
                    if (extractedTitle.isNotBlank()) {
                        title = extractedTitle
                        foundTitle = true
                    }
                    val foundAuthor = headerMatch.groupValues[2].trim()
                    if (foundAuthor.isNotBlank()) author = foundAuthor
                    contentStartIndex = i + 1
                    continue
                }
            }
            break
        }

        val bodyLines = lines.subList(contentStartIndex, lines.size)
        val numberedMatches = bodyLines.count { NUMBERED_CHAPTER_REGEX.matches(it) }
        val useNumbered = numberedMatches >= MIN_CHAPTERS_FOR_NUMBERED_REGEX

        val chapters = mutableListOf<EpubChapter>()
        var currentTitle: String? = null
        val currentLines = mutableListOf<String>()

        fun flushChapter() {
            val heading = currentTitle ?: return
            val cleaned = currentLines.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
            if (cleaned.isNotEmpty()) {
                chapters.add(EpubChapter(title = heading, lines = cleaned))
            }
            currentLines.clear()
        }

        // Skip garbled pre-chapter-1 excerpt if a numbered "1.xxx" heading appears near the top.
        var startBodyAt = 0
        if (useNumbered) {
            val firstChIdx =
                bodyLines
                    .take(80)
                    .indexOfFirst { ln ->
                        val m = NUMBERED_CHAPTER_REGEX.matchEntire(ln)
                        m != null && m.groupValues[1] == "1"
                    }
            if (firstChIdx > 0) {
                startBodyAt = firstChIdx
            }
        }

        for (i in startBodyAt until bodyLines.size) {
            val raw = bodyLines[i]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || PROMO_LINE_REGEX.containsMatchIn(trimmed)) continue
            val isSentence = trimmed.endsWith('。') || trimmed.endsWith('！') || trimmed.endsWith('？')
            val isHeading =
                !isSentence &&
                    (
                        CN_CHAPTER_REGEX.matches(trimmed) ||
                            EN_CHAPTER_REGEX.matches(trimmed) ||
                            (useNumbered && NUMBERED_CHAPTER_REGEX.matches(trimmed))
                    )
            if (isHeading) {
                flushChapter()
                currentTitle = trimmed
            } else {
                if (currentTitle == null) {
                    currentTitle = title
                }
                currentLines.add(trimmed)
            }
        }
        flushChapter()

        if (chapters.isEmpty()) {
            val fallbackLines = bodyLines.map { it.trim() }.filter { it.isNotEmpty() }
            chapters.add(EpubChapter(title = title, lines = fallbackLines.ifEmpty { listOf("") }))
        }
        return ParsedNovel(
            title = title,
            author = author,
            description = descLines.joinToString("\n").takeIf { it.isNotBlank() },
            chapters = chapters,
        )
    }

    private fun writeStoredEntry(
        zip: ZipOutputStream,
        name: String,
        bytes: ByteArray,
    ) {
        val crc = CRC32().apply { update(bytes) }
        val entry =
            ZipEntry(name).apply {
                method = ZipEntry.STORED
                size = bytes.size.toLong()
                compressedSize = bytes.size.toLong()
                this.crc = crc.value
            }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun writeUtf8Entry(
        zip: ZipOutputStream,
        name: String,
        content: String,
    ) {
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun chapterFileName(index: Int): String = "chapter_${(index + 1).toString().padStart(4, '0')}.xhtml"

    private fun xmlEscape(raw: String): String =
        buildString(raw.length + 16) {
            for (ch in raw) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }

    private fun containerXml(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
        """.trimIndent()

    private fun baseCss(): String =
        """
        body { line-height: 1.65; margin: 1em; }
        h1, h2 { line-height: 1.3; margin-bottom: 0.8em; }
        p { text-indent: 2em; margin: 0.45em 0; }
        """.trimIndent()

    private fun buildCoverSvg(
        title: String,
        author: String?,
    ): String {
        val safeTitle = xmlEscape(title.take(32))
        val safeAuthor = author?.let { xmlEscape(it.take(24)) }.orEmpty()
        return """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 600 880" width="600" height="880">
              <rect width="600" height="880" fill="#EFEAE0"/>
              <rect x="28" y="28" width="544" height="824" rx="18" fill="none" stroke="#8C98A0" stroke-width="3"/>
              <text x="300" y="390" text-anchor="middle" font-size="38" fill="#2E2A26">$safeTitle</text>
              <text x="300" y="465" text-anchor="middle" font-size="22" fill="#6E665E">$safeAuthor</text>
            </svg>
            """.trimIndent()
    }

    private fun coverXhtml(title: String): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE html>
        <html xmlns="http://www.w3.org/1999/xhtml">
        <head><title>${xmlEscape(title)}</title></head>
        <body style="margin:0;padding:0;text-align:center;">
          <img src="cover.svg" alt="${xmlEscape(title)}" style="max-width:100%;height:auto;"/>
        </body>
        </html>
        """.trimIndent()

    private fun chapterXhtml(
        heading: String,
        paragraphs: List<String>,
        language: String,
    ): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("<!DOCTYPE html>")
            appendLine("""<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$language">""")
            appendLine("<head>")
            appendLine("""  <meta charset="UTF-8"/>""")
            appendLine("  <title>${xmlEscape(heading)}</title>")
            appendLine("""  <link rel="stylesheet" type="text/css" href="style.css"/>""")
            appendLine("</head>")
            appendLine("<body>")
            appendLine("  <h2>${xmlEscape(heading)}</h2>")
            for (line in paragraphs) {
                appendLine("  <p>${xmlEscape(line)}</p>")
            }
            appendLine("</body>")
            appendLine("</html>")
        }

    private fun navXhtml(
        title: String,
        chapters: List<EpubChapter>,
        language: String,
    ): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("<!DOCTYPE html>")
            appendLine(
                """<html xmlns="http://www.w3.org/1999/xhtml" """ +
                    """xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="$language">""",
            )
            appendLine("""<head><meta charset="UTF-8"/><title>${xmlEscape(title)}</title></head>""")
            appendLine("<body>")
            appendLine("""  <nav epub:type="toc" id="toc">""")
            appendLine("    <h1>${xmlEscape(title)}</h1>")
            appendLine("    <ol>")
            chapters.forEachIndexed { idx, ch ->
                appendLine("""      <li><a href="${chapterFileName(idx)}">${xmlEscape(ch.title)}</a></li>""")
            }
            appendLine("    </ol>")
            appendLine("  </nav>")
            appendLine("</body>")
            appendLine("</html>")
        }

    private fun tocNcx(
        uuid: String,
        title: String,
        chapters: List<EpubChapter>,
    ): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">""")
            appendLine("  <head>")
            appendLine("""    <meta name="dtb:uid" content="$uuid"/>""")
            appendLine("""    <meta name="dtb:depth" content="1"/>""")
            appendLine("  </head>")
            appendLine("  <docTitle><text>${xmlEscape(title)}</text></docTitle>")
            appendLine("  <navMap>")
            chapters.forEachIndexed { idx, ch ->
                val order = idx + 1
                appendLine("""    <navPoint id="ch$order" playOrder="$order">""")
                appendLine("      <navLabel><text>${xmlEscape(ch.title)}</text></navLabel>")
                appendLine("""      <content src="${chapterFileName(idx)}"/>""")
                appendLine("    </navPoint>")
            }
            appendLine("  </navMap>")
            appendLine("</ncx>")
        }

    private fun contentOpf(
        uuid: String,
        title: String,
        author: String?,
        description: String?,
        language: String,
        chapters: List<EpubChapter>,
    ): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">""")
            appendLine("""  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">""")
            appendLine("""    <dc:identifier id="uid">$uuid</dc:identifier>""")
            appendLine("    <dc:title>${xmlEscape(title)}</dc:title>")
            appendLine("    <dc:language>$language</dc:language>")
            if (!author.isNullOrBlank()) {
                appendLine("    <dc:creator>${xmlEscape(author)}</dc:creator>")
            }
            if (!description.isNullOrBlank()) {
                appendLine("    <dc:description>${xmlEscape(description)}</dc:description>")
            }
            appendLine("  </metadata>")
            appendLine("  <manifest>")
            appendLine(
                """    <item id="nav" href="nav.xhtml" """ +
                    """media-type="application/xhtml+xml" properties="nav"/>""",
            )
            appendLine("""    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""")
            appendLine("""    <item id="css" href="style.css" media-type="text/css"/>""")
            appendLine(
                """    <item id="cover-img" href="cover.svg" """ +
                    """media-type="image/svg+xml" properties="cover-image"/>""",
            )
            appendLine("""    <item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>""")
            chapters.forEachIndexed { idx, _ ->
                val id = "ch${idx + 1}"
                appendLine(
                    """    <item id="$id" href="${chapterFileName(idx)}" media-type="application/xhtml+xml"/>""",
                )
            }
            appendLine("  </manifest>")
            appendLine("""  <spine toc="ncx">""")
            appendLine("""    <itemref idref="cover" linear="no"/>""")
            chapters.forEachIndexed { idx, _ ->
                appendLine("""    <itemref idref="ch${idx + 1}"/>""")
            }
            appendLine("  </spine>")
            appendLine("</package>")
        }

    private data class EpubChapter(
        val title: String,
        val lines: List<String>,
    )

    private data class ParsedNovel(
        val title: String,
        val author: String?,
        val description: String?,
        val chapters: List<EpubChapter>,
    )

    private class CountingOutputStream(
        private val delegate: OutputStream,
    ) : OutputStream() {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            count += 1L
        }

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            delegate.write(b, off, len)
            count += len.toLong()
        }

        override fun flush() = delegate.flush()
    }
}
