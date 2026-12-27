package com.linleon.reader.feature.library.importer

import java.io.File
import java.util.zip.ZipFile

/** Lightweight metadata extracted directly from an EPUB ZIP container without booting Readium. */
data class FastEpubMetadata(
    val title: String?,
    val author: String,
    val coverBytes: ByteArray?,
    val coverMimeType: String?,
)

/**
 * High-speed EPUB metadata & cover extractor using direct [ZipFile] reads of
 * `META-INF/container.xml` and the OPF package document.
 * Avoids spinning up Readium's PublicationOpener during bulk library scans.
 */
object FastEpubMetadataParser {
    private const val CONTAINER_ENTRY = "META-INF/container.xml"
    private const val MAX_XML_BYTES = 512 * 1024
    private const val MAX_COVER_BYTES = 12 * 1024 * 1024

    private val ROOTFILE_PATH_REGEX =
        Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val DC_TITLE_REGEX =
        Regex(
            """<(?:[a-z0-9_-]+:)?title\b[^>]*>(.*?)</(?:[a-z0-9_-]+:)?title>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val DC_CREATOR_REGEX =
        Regex(
            """<(?:[a-z0-9_-]+:)?creator\b[^>]*>(.*?)</(?:[a-z0-9_-]+:)?creator>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val ITEM_TAG_REGEX =
        Regex("""<item\b([^>]+)/?>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val META_TAG_REGEX =
        Regex("""<meta\b([^>]+)/?>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ATTR_REGEX =
        Regex("""([a-z0-9_:-]+)\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

    fun parse(file: File): FastEpubMetadata? {
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            ZipFile(file).use { zip ->
                val containerXml = readTextEntry(zip, CONTAINER_ENTRY) ?: return@use null
                val opfPath =
                    ROOTFILE_PATH_REGEX
                        .find(containerXml)
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: return@use null
                val opfXml = readTextEntry(zip, opfPath) ?: return@use null

                val title =
                    DC_TITLE_REGEX
                        .find(opfXml)
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.let(::cleanXmlText)
                        ?.takeIf { it.isNotBlank() }
                val author =
                    DC_CREATOR_REGEX
                        .findAll(opfXml)
                        .mapNotNull {
                            it.groupValues
                                .getOrNull(1)
                                ?.let(::cleanXmlText)
                                ?.takeIf(String::isNotBlank)
                        }.distinct()
                        .joinToString(", ")

                val coverRef = findCoverItem(opfXml)
                val coverBytes =
                    coverRef?.first?.let { href ->
                        val resolvedPath = resolveRelativeZipPath(opfPath, href)
                        readBinaryEntry(zip, resolvedPath)
                    }

                FastEpubMetadata(
                    title = title,
                    author = author,
                    coverBytes = coverBytes,
                    coverMimeType = coverRef?.second,
                )
            }
        }.getOrNull()
    }

    private fun findCoverItem(opfXml: String): Pair<String, String?>? {
        val items =
            ITEM_TAG_REGEX
                .findAll(opfXml)
                .map { match ->
                    parseAttributes(match.groupValues[1])
                }.toList()

        // 1. EPUB 3: <item properties="...cover-image..." href="..." media-type="..."/>
        val epub3Cover =
            items.firstOrNull { attrs ->
                attrs["properties"]?.split(Regex("\\s+"))?.any { it.equals("cover-image", ignoreCase = true) } == true
            }
        if (epub3Cover != null) {
            val href = epub3Cover["href"]?.takeIf { it.isNotBlank() }
            if (href != null) return href to epub3Cover["media-type"]
        }

        // 2. EPUB 2: <meta name="cover" content="cover-id"/>
        val coverId =
            META_TAG_REGEX
                .findAll(opfXml)
                .map { parseAttributes(it.groupValues[1]) }
                .firstOrNull { it["name"].equals("cover", ignoreCase = true) }
                ?.get("content")
                ?.takeIf { it.isNotBlank() }
        if (coverId != null) {
            val matchedItem = items.firstOrNull { it["id"] == coverId }
            val href = matchedItem?.get("href")?.takeIf { it.isNotBlank() }
            if (href != null) return href to matchedItem["media-type"]
        }

        return null
    }

    private fun parseAttributes(raw: String): Map<String, String> =
        ATTR_REGEX.findAll(raw).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    private fun resolveRelativeZipPath(
        opfPath: String,
        href: String,
    ): String {
        val cleanHref = href.substringBefore('#').substringBefore('?')
        val decodedHref = runCatching { java.net.URLDecoder.decode(cleanHref, "UTF-8") }.getOrDefault(cleanHref)
        val baseDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "")
        val combined = if (baseDir.isEmpty()) decodedHref else "$baseDir/$decodedHref"
        val segments = ArrayDeque<String>()
        for (part in combined.split('/')) {
            when {
                part.isEmpty() || part == "." -> Unit
                part == ".." -> if (segments.isNotEmpty()) segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        return segments.joinToString("/")
    }

    private fun readTextEntry(
        zip: ZipFile,
        path: String,
    ): String? {
        val entry = zip.getEntry(path) ?: return null
        if (entry.size > MAX_XML_BYTES) return null
        return zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun readBinaryEntry(
        zip: ZipFile,
        path: String,
    ): ByteArray? {
        val entry = zip.getEntry(path) ?: return null
        if (entry.size > MAX_COVER_BYTES) return null
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    private fun cleanXmlText(raw: String): String =
        raw
            .replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")
            .trim()
}
