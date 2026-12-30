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
import java.time.Instant
import java.time.OffsetDateTime
import javax.xml.parsers.DocumentBuilderFactory

/** Parses OPDS 1.2 Atom XML and OPDS 2.0 JSON catalogs including groups, pagination, and search. */
object OpdsParser {
    const val ACQUISITION_PREFIX = "http://opds-spec.org/acquisition"
    private const val IMAGE_REL_TOKEN = "image"
    private const val THUMBNAIL_REL_TOKEN = "thumbnail"
    private const val COVER_REL_TOKEN = "cover"
    private val WHITESPACE_REGEX = Regex("\\s+")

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
            val rels = link.getAttribute("rel").lowercase().split(WHITESPACE_REGEX)
            val href = link.getAttribute("href")
            if (href.isBlank()) continue
            when {
                "next" in rels -> nextUrl = resolveUrl(baseUrl, href)
                "search" in rels -> searchTemplate = resolveUrl(baseUrl, href)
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
                val sizeBytes = acquisition.getAttribute("length").toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                val updatedMs = parseIsoTimestampMs(firstChildText(entryEl, "updated"))
                entries +=
                    RemoteEntry(
                        id = entryId,
                        profileId = profileId,
                        kind = RemoteEntryKind.BOOK,
                        title = title,
                        author = author,
                        pathOrUrl = href,
                        format = format,
                        sizeBytes = sizeBytes,
                        lastModifiedEpochMs = updatedMs,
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
                    val updatedMs = parseIsoTimestampMs(firstChildText(entryEl, "updated"))
                    entries +=
                        RemoteEntry(
                            id = entryId,
                            profileId = profileId,
                            kind = RemoteEntryKind.OPDS_FEED,
                            title = title,
                            author = author,
                            pathOrUrl = resolveUrl(baseUrl, navLink.getAttribute("href")),
                            lastModifiedEpochMs = updatedMs,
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
            val rels = linkRels(link)
            val href = link.optString("href")
            if (href.isBlank()) continue
            when {
                "next" in rels -> nextUrl = resolveUrl(baseUrl, href)
                "search" in rels -> searchTemplate = resolveUrl(baseUrl, href)
            }
        }

        val entries = mutableListOf<RemoteEntry>()
        parseOpds2Collection(root, profileId, baseUrl, idPrefix = "", entries = entries)

        val groups = root.optJSONArray("groups") ?: JSONArray()
        for (g in 0 until groups.length()) {
            val group = groups.optJSONObject(g) ?: continue
            val beforeCount = entries.size
            parseOpds2Collection(group, profileId, baseUrl, idPrefix = "group-$g-", entries = entries)
            if (entries.size == beforeCount) {
                val groupLinks = group.optJSONArray("links") ?: JSONArray()
                val feedLink =
                    (0 until groupLinks.length())
                        .mapNotNull { groupLinks.optJSONObject(it) }
                        .firstOrNull { link ->
                            val rels = linkRels(link)
                            val type = link.optString("type").lowercase()
                            link.optString("href").isNotBlank() && ("self" in rels || type.contains("opds+json"))
                        }
                if (feedLink != null) {
                    val href = feedLink.optString("href")
                    val groupTitle =
                        group.optJSONObject("metadata")?.optString("title")?.takeIf { it.isNotBlank() } ?: href
                    entries +=
                        RemoteEntry(
                            id = "group-$g-$href",
                            profileId = profileId,
                            kind = RemoteEntryKind.OPDS_FEED,
                            title = groupTitle,
                            pathOrUrl = resolveUrl(baseUrl, href),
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

    private fun parseOpds2Collection(
        container: JSONObject,
        profileId: String,
        baseUrl: String,
        idPrefix: String,
        entries: MutableList<RemoteEntry>,
    ) {
        val navigation = container.optJSONArray("navigation") ?: JSONArray()
        for (i in 0 until navigation.length()) {
            val nav = navigation.optJSONObject(i) ?: continue
            val href = nav.optString("href")
            if (href.isBlank()) continue
            val coverUrl =
                nav
                    .optJSONArray("images")
                    ?.optJSONObject(0)
                    ?.optString("href")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { resolveUrl(baseUrl, it) }
            entries +=
                RemoteEntry(
                    id = "${idPrefix}nav-$i-$href",
                    profileId = profileId,
                    kind = RemoteEntryKind.OPDS_FEED,
                    title = nav.optString("title").ifBlank { href },
                    pathOrUrl = resolveUrl(baseUrl, href),
                    coverUrl = coverUrl,
                )
        }

        val publications = container.optJSONArray("publications") ?: JSONArray()
        for (i in 0 until publications.length()) {
            val pub = publications.optJSONObject(i) ?: continue
            parseOpds2Publication(pub, profileId, baseUrl, "${idPrefix}pub-$i")?.let { entries += it }
        }
    }

    private fun parseOpds2Publication(
        pub: JSONObject,
        profileId: String,
        baseUrl: String,
        fallbackId: String,
    ): RemoteEntry? {
        val pubMeta = pub.optJSONObject("metadata") ?: JSONObject()
        val title = pubMeta.optString("title").ifBlank { "Untitled" }
        val identifier = pubMeta.optString("identifier").ifBlank { "$fallbackId-$title" }
        val author = extractOpds2Author(pubMeta)
        val series =
            pubMeta
                .optJSONObject("belongsTo")
                ?.optJSONObject("series")
                ?.optString("name")
                ?.takeIf { it.isNotBlank() }
        val tags = extractOpds2Subjects(pubMeta)
        val pubLinks = pub.optJSONArray("links") ?: JSONArray()
        val linkObjects = (0 until pubLinks.length()).mapNotNull { pubLinks.optJSONObject(it) }
        val imageHref =
            pub
                .optJSONArray("images")
                ?.optJSONObject(0)
                ?.optString("href")
                ?.takeIf { it.isNotBlank() }
                ?: linkObjects
                    .firstOrNull { link ->
                        linkRels(link).any { rel ->
                            IMAGE_REL_TOKEN in rel || THUMBNAIL_REL_TOKEN in rel || COVER_REL_TOKEN in rel
                        }
                    }?.optString("href")
                    ?.takeIf { it.isNotBlank() }
        val coverUrl = imageHref?.let { resolveUrl(baseUrl, it) }

        val supportedLinks =
            linkObjects.mapNotNull { link ->
                val href = link.optString("href")
                val format = BookFormat.fromMimeOrName(link.optString("type"), href)
                if (href.isNotBlank() && format != null) Triple(link, href, format) else null
            }
        val chosen =
            supportedLinks.firstOrNull { (link, _, _) ->
                linkRels(link).any { it.startsWith(ACQUISITION_PREFIX) }
            } ?: supportedLinks.firstOrNull { (link, _, _) ->
                linkRels(link).none { IMAGE_REL_TOKEN in it || THUMBNAIL_REL_TOKEN in it }
            }
        return chosen?.let { (link, href, format) ->
            val sizeBytes = link.optLong("length", 0L).coerceAtLeast(0L)
            val modifiedMs = parseIsoTimestampMs(pubMeta.optString("modified").takeIf { it.isNotBlank() })
            RemoteEntry(
                id = identifier,
                profileId = profileId,
                kind = RemoteEntryKind.BOOK,
                title = title,
                author = author,
                pathOrUrl = resolveUrl(baseUrl, href),
                format = format,
                sizeBytes = sizeBytes,
                lastModifiedEpochMs = modifiedMs,
                coverUrl = coverUrl,
                series = series,
                tags = tags,
            )
        }
    }

    private fun linkRels(link: JSONObject): List<String> {
        val raw = link.opt("rel") ?: return emptyList()
        return when (raw) {
            is String -> raw.lowercase().split(WHITESPACE_REGEX).filter { it.isNotBlank() }
            is JSONArray ->
                (0 until raw.length())
                    .mapNotNull { raw.optString(it).takeIf(String::isNotBlank)?.lowercase() }
            else -> emptyList()
        }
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

    private fun parseIsoTimestampMs(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return runCatching { Instant.parse(raw).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .getOrDefault(0L)
    }
}
