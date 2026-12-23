package com.linleon.reader.core.network.opds

import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.RemoteCatalogPage
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.RemoteEntryKind
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/** Parses OPDS 1.2 Atom XML and OPDS 2.0 JSON catalogs including pagination and Calibre search. */
object OpdsParser {
    const val ACQUISITION_PREFIX = "http://opds-spec.org/acquisition"

    fun parse(
        profileId: String,
        baseUrl: String,
        body: String,
        contentType: String? = null,
    ): RemoteCatalogPage {
        val trimmed = body.trim()
        val isJson = contentType?.contains("json", ignoreCase = true) == true || trimmed.startsWith("{")
        return if (isJson) {
            parseOpds2Json(profileId, baseUrl, trimmed)
        } else {
            parseOpds1Atom(profileId, baseUrl, trimmed)
        }
    }

    fun parseOpds1Atom(
        profileId: String,
        baseUrl: String,
        xml: String,
    ): RemoteCatalogPage {
        val factory =
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val root = doc.documentElement
        val feedTitle = firstChildText(root, "title").orEmpty().ifBlank { "Catalog" }

        var nextUrl: String? = null
        var searchTemplate: String? = null
        val rootLinks = directChildren(root, "link")
        for (link in rootLinks) {
            val rel = link.getAttribute("rel")
            val href = link.getAttribute("href")
            if (href.isBlank()) continue
            when {
                rel == "next" -> nextUrl = resolveUrl(baseUrl, href)
                rel == "search" -> searchTemplate = resolveUrl(baseUrl, href)
            }
        }

        val entries = mutableListOf<RemoteEntry>()
        val entryNodes = directChildren(root, "entry")
        for ((index, entryEl) in entryNodes.withIndex()) {
            val entryId = firstChildText(entryEl, "id") ?: "atom-$index"
            val title = firstChildText(entryEl, "title").orEmpty().ifBlank { "Untitled" }
            val author =
                directChildren(entryEl, "author")
                    .mapNotNull { firstChildText(it, "name") }
                    .joinToString(", ")
            val tags =
                directChildren(entryEl, "category")
                    .mapNotNull { it.getAttribute("label").ifBlank { it.getAttribute("term") }.takeIf(String::isNotBlank) }

            val links = directChildren(entryEl, "link")
            val coverUrl =
                links
                    .firstOrNull {
                        val rel = it.getAttribute("rel")
                        rel.contains("image") || rel.contains("thumbnail")
                    }?.getAttribute("href")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { resolveUrl(baseUrl, it) }

            val acquisition =
                links.firstOrNull { link ->
                    val rel = link.getAttribute("rel")
                    val type = link.getAttribute("type")
                    rel.startsWith(ACQUISITION_PREFIX) && BookFormat.fromMimeOrName(type, link.getAttribute("href")) != null
                }
            if (acquisition != null) {
                val href = resolveUrl(baseUrl, acquisition.getAttribute("href"))
                val format = BookFormat.fromMimeOrName(acquisition.getAttribute("type"), href)
                entries +=
                    RemoteEntry(
                        id = entryId,
                        profileId = profileId,
                        kind = RemoteEntryKind.BOOK,
                        title = title,
                        author = author,
                        pathOrUrl = href,
                        format = format,
                        coverUrl = coverUrl,
                        tags = tags,
                    )
            } else {
                val navLink =
                    links.firstOrNull { link ->
                        val type = link.getAttribute("type")
                        type.contains("atom+xml") || link.getAttribute("rel") == "subsection"
                    }
                if (navLink != null && navLink.getAttribute("href").isNotBlank()) {
                    entries +=
                        RemoteEntry(
                            id = entryId,
                            profileId = profileId,
                            kind = RemoteEntryKind.OPDS_FEED,
                            title = title,
                            author = author,
                            pathOrUrl = resolveUrl(baseUrl, navLink.getAttribute("href")),
                            coverUrl = coverUrl,
                            tags = tags,
                        )
                }
            }
        }
        return RemoteCatalogPage(
            title = feedTitle,
            entries = entries,
            nextPageUrl = nextUrl,
            searchUrlTemplate = searchTemplate,
        )
    }

    fun parseOpds2Json(
        profileId: String,
        baseUrl: String,
        json: String,
    ): RemoteCatalogPage {
        val root = JSONObject(json)
        val metadata = root.optJSONObject("metadata")
        val feedTitle = metadata?.optString("title")?.takeIf { it.isNotBlank() } ?: "Catalog"

        var nextUrl: String? = null
        var searchTemplate: String? = null
        val links = root.optJSONArray("links") ?: JSONArray()
        for (i in 0 until links.length()) {
            val link = links.optJSONObject(i) ?: continue
            val rel = link.optString("rel")
            val href = link.optString("href")
            if (href.isBlank()) continue
            when (rel) {
                "next" -> nextUrl = resolveUrl(baseUrl, href)
                "search" -> searchTemplate = resolveUrl(baseUrl, href)
            }
        }

        val entries = mutableListOf<RemoteEntry>()
        val navigation = root.optJSONArray("navigation") ?: JSONArray()
        for (i in 0 until navigation.length()) {
            val nav = navigation.optJSONObject(i) ?: continue
            val href = nav.optString("href")
            if (href.isBlank()) continue
            entries +=
                RemoteEntry(
                    id = "nav-$i-$href",
                    profileId = profileId,
                    kind = RemoteEntryKind.OPDS_FEED,
                    title = nav.optString("title").ifBlank { href },
                    pathOrUrl = resolveUrl(baseUrl, href),
                )
        }

        val publications = root.optJSONArray("publications") ?: JSONArray()
        for (i in 0 until publications.length()) {
            val pub = publications.optJSONObject(i) ?: continue
            val pubMeta = pub.optJSONObject("metadata") ?: JSONObject()
            val title = pubMeta.optString("title").ifBlank { "Untitled" }
            val identifier = pubMeta.optString("identifier").ifBlank { "pub-$i-$title" }
            val author = extractOpds2Author(pubMeta)
            val series =
                pubMeta
                    .optJSONObject("belongsTo")
                    ?.optJSONObject("series")
                    ?.optString("name")
                    ?.takeIf { it.isNotBlank() }
            val tags = extractOpds2Subjects(pubMeta)
            val coverUrl =
                pub
                    .optJSONArray("images")
                    ?.optJSONObject(0)
                    ?.optString("href")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { resolveUrl(baseUrl, it) }

            val pubLinks = pub.optJSONArray("links") ?: JSONArray()
            for (j in 0 until pubLinks.length()) {
                val link = pubLinks.optJSONObject(j) ?: continue
                val href = link.optString("href")
                val type = link.optString("type")
                val format = BookFormat.fromMimeOrName(type, href)
                if (href.isNotBlank() && format != null) {
                    entries +=
                        RemoteEntry(
                            id = identifier,
                            profileId = profileId,
                            kind = RemoteEntryKind.BOOK,
                            title = title,
                            author = author,
                            pathOrUrl = resolveUrl(baseUrl, href),
                            format = format,
                            coverUrl = coverUrl,
                            series = series,
                            tags = tags,
                        )
                    break
                }
            }
        }
        return RemoteCatalogPage(
            title = feedTitle,
            entries = entries,
            nextPageUrl = nextUrl,
            searchUrlTemplate = searchTemplate,
        )
    }

    private fun extractOpds2Author(meta: JSONObject): String {
        val raw = meta.opt("author") ?: return ""
        return when (raw) {
            is String -> raw
            is JSONObject -> raw.optString("name")
            is JSONArray ->
                (0 until raw.length())
                    .mapNotNull { idx ->
                        when (val item = raw.opt(idx)) {
                            is String -> item
                            is JSONObject -> item.optString("name").takeIf { it.isNotBlank() }
                            else -> null
                        }
                    }.joinToString(", ")
            else -> ""
        }
    }

    private fun extractOpds2Subjects(meta: JSONObject): List<String> {
        val arr = meta.optJSONArray("subject") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { idx ->
            when (val item = arr.opt(idx)) {
                is String -> item
                is JSONObject -> item.optString("name").takeIf { it.isNotBlank() }
                else -> null
            }
        }
    }

    private fun directChildren(
        parent: Element,
        tagName: String,
    ): List<Element> {
        val result = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && node.tagName.substringAfter(':') == tagName) {
                result += node
            }
        }
        return result
    }

    private fun firstChildText(
        parent: Element,
        tagName: String,
    ): String? =
        directChildren(parent, tagName)
            .firstOrNull()
            ?.textContent
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    internal fun resolveUrl(
        baseUrl: String,
        href: String,
    ): String = runCatching { URI(baseUrl).resolve(href).toString() }.getOrDefault(href)
}
