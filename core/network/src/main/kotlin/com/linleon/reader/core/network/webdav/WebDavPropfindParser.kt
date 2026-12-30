package com.linleon.reader.core.network.webdav

import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.RemoteEntryKind
import okhttp3.HttpUrl
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.IOException
import java.io.StringReader
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory

/** Namespace-agnostic parser for WebDAV `207 Multi-Status` PROPFIND XML responses. */
internal object WebDavPropfindParser {
    fun parse(
        profileId: String,
        requestUrl: String,
        xml: String,
    ): List<RemoteEntry> {
        val baseUrl = WebDavUrlResolver.parseHttpUrl(requestUrl) ?: throw IOException("Invalid WebDAV request URL")
        val selfPath = WebDavUrlResolver.comparablePath(baseUrl)
        val cleanXml = xml.trimStart('\uFEFF').trim()
        val factory =
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(cleanXml)))
        val entries =
            directChildren(doc.documentElement, "response").mapNotNull { responseEl ->
                parseResponseEntry(profileId, baseUrl, selfPath, responseEl)
            }
        return entries.sortedWith(
            compareBy<RemoteEntry> { if (it.kind == RemoteEntryKind.DIRECTORY) 0 else 1 }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
        )
    }

    private fun parseResponseEntry(
        profileId: String,
        baseUrl: HttpUrl,
        selfPath: String,
        responseEl: Element,
    ): RemoteEntry? {
        val rawHref = childText(responseEl, "href").orEmpty()
        val resolved =
            if (rawHref.isEmpty() || WebDavUrlResolver.hasTraversalSegment(rawHref)) {
                null
            } else if (rawHref.contains("://")) {
                WebDavUrlResolver.parseHttpUrl(rawHref)
            } else {
                baseUrl.resolve(rawHref)
            }
        val validTarget =
            resolved?.takeIf {
                WebDavUrlResolver.isSameOrigin(baseUrl, it) && WebDavUrlResolver.comparablePath(it) != selfPath
            }
        return validTarget?.let { target ->
            selectOkProp(responseEl)?.let { prop -> buildEntry(profileId, target, prop) }
        }
    }

    private fun selectOkProp(responseEl: Element): Element? {
        val propStats = directChildren(responseEl, "propstat")
        val okPropStat =
            propStats.firstOrNull { ps ->
                val status = childText(ps, "status").orEmpty()
                status.contains(" 200 ") || status.contains("200 OK", ignoreCase = true)
            } ?: propStats.firstOrNull()
        return okPropStat?.let { directChildren(it, "prop").firstOrNull() }
    }

    private fun buildEntry(
        profileId: String,
        resolved: HttpUrl,
        prop: Element,
    ): RemoteEntry? {
        val displayName = childText(prop, "displayname").orEmpty()
        val contentLength = childText(prop, "getcontentlength")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val lastModifiedMs =
            childText(prop, "getlastmodified")?.let { rawDate ->
                runCatching {
                    ZonedDateTime.parse(rawDate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                }.getOrNull()
            } ?: 0L
        val contentType = childText(prop, "getcontenttype")
        val resourceType = directChildren(prop, "resourcetype").firstOrNull()
        val isCollection = resourceType != null && directChildren(resourceType, "collection").isNotEmpty()
        val lastSegment = resolved.pathSegments.lastOrNull { it.isNotEmpty() }.orEmpty()
        val effectiveName = displayName.takeIf { it.isNotBlank() && it != "/" } ?: lastSegment
        if (effectiveName.isBlank()) return null

        return if (isCollection) {
            val dirUrl = resolved.toString().let { if (it.endsWith("/")) it else "$it/" }
            RemoteEntry(
                id = "$profileId:$dirUrl",
                profileId = profileId,
                kind = RemoteEntryKind.DIRECTORY,
                title = effectiveName,
                pathOrUrl = dirUrl,
                lastModifiedEpochMs = lastModifiedMs,
            )
        } else {
            val format =
                BookFormat.fromMimeOrName(contentType, lastSegment)
                    ?: BookFormat.fromMimeOrName(contentType, effectiveName)
            format?.let { resolvedFormat ->
                val fileUrl = resolved.toString()
                RemoteEntry(
                    id = "$profileId:$fileUrl",
                    profileId = profileId,
                    kind = RemoteEntryKind.BOOK,
                    title = effectiveName.substringBeforeLast('.').ifBlank { effectiveName },
                    pathOrUrl = fileUrl,
                    format = resolvedFormat,
                    sizeBytes = contentLength,
                    lastModifiedEpochMs = lastModifiedMs,
                )
            }
        }
    }

    private fun childText(
        parent: Element,
        localName: String,
    ): String? =
        directChildren(parent, localName)
            .firstOrNull()
            ?.textContent
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun directChildren(
        parent: Element,
        localName: String,
    ): List<Element> {
        val result = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && node.tagName.substringAfter(':').equals(localName, ignoreCase = true)) {
                result += node
            }
        }
        return result
    }
}
