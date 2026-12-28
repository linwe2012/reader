package com.linleon.reader.feature.reader.session

import android.content.Context
import androidx.core.net.toUri
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.MobiToEpubConverter
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.TtsSentence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.adapter.pdfium.document.PdfiumDocumentFactory
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.presentation.presentation
import org.readium.r2.shared.publication.services.content.content
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.asset.Asset
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

/** Active Readium publication handle with clean close semantics. */
class OpenedPublication(
    val publication: Publication,
    private val asset: Asset,
    val isFixedLayout: Boolean,
    val tocItems: List<TocItem>,
) : AutoCloseable {
    override fun close() {
        publication.close()
        asset.close()
    }
}

/** Opens local SAF or downloaded EPUB/PDF files via Readium off the main thread. */
class ReadiumPublicationSession(
    private val context: Context,
) {
    private val httpClient by lazy { DefaultHttpClient() }
    private val assetRetriever by lazy { AssetRetriever(context.contentResolver, httpClient) }
    private val publicationOpener by lazy {
        PublicationOpener(
            publicationParser =
                DefaultPublicationParser(
                    context = context,
                    httpClient = httpClient,
                    assetRetriever = assetRetriever,
                    pdfFactory = PdfiumDocumentFactory(context),
                ),
        )
    }
    private val publicationCacheLock = Any()
    private val publicationCache =
        object : LinkedHashMap<String, OpenedPublication>(MAX_CACHED_PUBLICATIONS + 1, 0.75f, true) {}

    /** Pre-initializes Readium parser/retriever singletons off the main thread during app idle. */
    fun warmUp() {
        runCatching { publicationOpener }
    }

    /** Evicts and closes all cached publications from memory. */
    fun clearPublicationCache() {
        val toClose =
            synchronized(publicationCacheLock) {
                val values = publicationCache.values.toList()
                publicationCache.clear()
                values
            }
        toClose.forEach { runCatching { it.close() } }
    }

    /** Returns disk size in bytes of converted Kindle EPUBs in cacheDir. */
    fun convertedEpubsCacheBytes(): Long {
        val dir = File(context.cacheDir, CONVERTED_EPUBS_DIR_NAME)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter(File::isFile).sumOf(File::length)
    }

    /** Deletes converted Kindle EPUBs from cacheDir and clears open publication handles. */
    fun clearConvertedEpubsCache() {
        clearPublicationCache()
        val dir = File(context.cacheDir, CONVERTED_EPUBS_DIR_NAME)
        if (dir.exists()) {
            dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        }
    }

    suspend fun openBook(book: Book): Result<OpenedPublication> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cacheKey = publicationCacheKey(book)
                synchronized(publicationCacheLock) {
                    publicationCache[cacheKey]
                }?.let { return@runCatching it }

                val targetUrl =
                    if (book.format.isKindleFormat) {
                        resolveOrConvertKindleBook(book).toUrl()
                    } else {
                        resolveAbsoluteUrl(book)
                            ?: error("Book file is not accessible locally")
                    }

                val asset =
                    when (val result = assetRetriever.retrieve(targetUrl)) {
                        is Try.Success -> result.value
                        is Try.Failure -> error("Unable to open book asset: ${result.value.message}")
                    }

                val publication =
                    when (val opened = publicationOpener.open(asset, allowUserInteraction = false)) {
                        is Try.Success -> opened.value
                        is Try.Failure -> {
                            asset.close()
                            error("Unable to parse publication: ${opened.value.message}")
                        }
                    }

                val isFixed =
                    book.format == BookFormat.PDF ||
                        publication.metadata.presentation.layout
                            ?.name
                            .equals("FIXED", ignoreCase = true)
                val openedPub =
                    OpenedPublication(
                        publication = publication,
                        asset = asset,
                        isFixedLayout = isFixed,
                        tocItems = flattenToc(publication.tableOfContents),
                    )
                var evicted: OpenedPublication? = null
                var existing: OpenedPublication? = null
                synchronized(publicationCacheLock) {
                    existing = publicationCache[cacheKey]
                    if (existing == null) {
                        publicationCache[cacheKey] = openedPub
                        if (publicationCache.size > MAX_CACHED_PUBLICATIONS) {
                            val oldestKey = publicationCache.keys.firstOrNull()
                            if (oldestKey != null && oldestKey != cacheKey) {
                                evicted = publicationCache.remove(oldestKey)
                            }
                        }
                    }
                }
                existing?.let {
                    runCatching { openedPub.close() }
                    return@runCatching it
                }
                evicted?.let { runCatching { it.close() } }
                openedPub
            }
        }

    private fun publicationCacheKey(book: Book): String {
        val localPath = book.localFilePath?.takeIf { it.isNotBlank() }
        val file = localPath?.let(::File)?.takeIf(File::exists)
        val stamp = file?.let { "${it.lastModified()}:${it.length()}" } ?: book.sourceUri
        return "${book.id.value}|${book.format.name}|$stamp"
    }

    @OptIn(ExperimentalReadiumApi::class)
    suspend fun extractTtsSentences(
        publication: Publication,
        startLocator: Locator? = null,
        maxSentences: Int = MAX_TTS_SENTENCES,
    ): List<TtsSentence> =
        withContext(Dispatchers.IO) {
            val content =
                publication.content(start = startLocator)
                    ?: publication.content()
                    ?: return@withContext emptyList()
            val iterator = content.iterator()
            collectSpeech(maxSentences, { iterator.hasNext() }) {
                val element = iterator.next()
                val text =
                    when (element) {
                        is org.readium.r2.shared.publication.services.content.Content.TextElement ->
                            element.segments.joinToString(separator = "") { it.text }.trim()
                        else -> element.accessibilityLabel?.trim().orEmpty()
                    }
                if (text.isBlank()) null else text to toLocatorData(element.locator)
            }
        }

    /**
     * Full-book search across a Readium EPUB/PDF publication.
     * Returns `null` if the publication does not support full-text search (caller can fall back to TOC).
     */
    @OptIn(ExperimentalReadiumApi::class)
    suspend fun searchPublication(
        publication: Publication,
        query: String,
        maxResults: Int = MAX_SEARCH_RESULTS,
    ): List<LocatorData>? =
        withContext(Dispatchers.IO) {
            val needle = query.trim()
            if (needle.isEmpty()) return@withContext emptyList()
            val iterator = publication.search(needle) ?: return@withContext null
            val results = mutableListOf<LocatorData>()
            try {
                while (results.size < maxResults) {
                    ensureActive()
                    val collection =
                        when (val next = iterator.next()) {
                            is Try.Success -> next.value ?: break
                            is Try.Failure -> break
                        }
                    for (locator in collection.locators) {
                        results += toLocatorData(locator)
                        if (results.size >= maxResults) break
                    }
                }
            } finally {
                runCatching { iterator.close() }
            }
            results
        }

    private fun resolveOrConvertKindleBook(book: Book): File {
        val convertedDir = File(context.cacheDir, CONVERTED_EPUBS_DIR_NAME).apply { mkdirs() }
        val cacheKey = book.checksumSha256?.ifBlank { null } ?: book.id.value
        val cachedEpub = File(convertedDir, "$cacheKey.epub")

        val localFile =
            book.localFilePath
                ?.takeIf { it.isNotBlank() }
                ?.let(::File)
                ?.takeIf(File::isFile)
        if (localFile != null) {
            val isStale =
                !cachedEpub.exists() ||
                    cachedEpub.length() == 0L ||
                    localFile.lastModified() > cachedEpub.lastModified()
            if (isStale) {
                MobiToEpubConverter
                    .convertToEpub(
                        sourceFile = localFile,
                        outputFile = cachedEpub,
                        fallbackTitle = book.title,
                    ).getOrThrow()
            }
            return cachedEpub
        }

        if (cachedEpub.exists() && cachedEpub.length() > 0L) {
            return cachedEpub
        }

        val tempSource = File.createTempFile("kindle_src_", ".tmp", convertedDir)
        return try {
            val input =
                context.contentResolver.openInputStream(book.sourceUri.toUri())
                    ?: error("Book file is not accessible locally")
            input.use { stream ->
                tempSource.outputStream().use { out -> stream.copyTo(out) }
            }
            MobiToEpubConverter
                .convertToEpub(
                    sourceFile = tempSource,
                    outputFile = cachedEpub,
                    fallbackTitle = book.title,
                ).getOrThrow()
            cachedEpub
        } finally {
            tempSource.delete()
        }
    }

    private fun resolveAbsoluteUrl(book: Book): AbsoluteUrl? {
        val localPath = book.localFilePath?.takeIf { it.isNotBlank() }
        if (localPath != null) {
            val file = File(localPath)
            if (file.exists()) {
                return file.toUrl()
            }
        }
        val uri = book.sourceUri.toUri()
        return uri.toUrl() as? AbsoluteUrl
    }

    private fun flattenToc(
        links: List<Link>,
        level: Int = 0,
    ): List<TocItem> {
        val items = mutableListOf<TocItem>()
        for (link in links) {
            items +=
                TocItem(
                    href = link.href.toString(),
                    title = link.title?.takeIf { it.isNotBlank() } ?: link.href.toString(),
                    level = level,
                )
            if (link.children.isNotEmpty()) {
                items += flattenToc(link.children, level + 1)
            }
        }
        return items
    }

    companion object {
        private const val CONVERTED_EPUBS_DIR_NAME = "converted_epubs"
        private const val MAX_CACHED_PUBLICATIONS = 3
        private const val MAX_TTS_SENTENCES = 2_000
        private const val MAX_SEARCH_RESULTS = 200
        private const val SPEECH_CONTEXT_CHARS = 64
        private const val MAX_SENTENCE_CHARS = 300
        private val SENTENCE_SPLIT_REGEX = Regex("""(?<=[.!?。！？；;])(?:(?<!\d\.)|(?!\d))\s*""")

        fun toLocatorData(locator: Locator): LocatorData =
            LocatorData(
                href = locator.href.toString(),
                type = locator.mediaType.toString(),
                title = locator.title,
                progression = locator.locations.progression,
                totalProgression = locator.locations.totalProgression,
                position = locator.locations.position,
                highlightText = locator.text.highlight,
                textBefore = locator.text.before,
                textAfter = locator.text.after,
                rawJson = locator.toJSON().toString(),
            )

        fun fromLocatorJson(json: String): Locator? =
            runCatching {
                Locator.fromJSON(JSONObject(json))
            }.getOrNull() ?: LocatorCodec.decode(json)?.let { decoded ->
                runCatching { Locator.fromJSON(JSONObject(LocatorCodec.encode(decoded))) }.getOrNull()
            }

        internal suspend fun collectSpeech(
            maxSentences: Int,
            hasNext: suspend () -> Boolean,
            parse: (String) -> JSONObject = ::JSONObject,
            next: suspend () -> Pair<String, LocatorData>?,
        ): List<TtsSentence> {
            val sentences = mutableListOf<TtsSentence>()
            val context = currentCoroutineContext()
            while (sentences.size < maxSentences) {
                context.ensureActive()
                if (!hasNext()) break
                context.ensureActive()
                val (text, locator) = next() ?: continue
                context.ensureActive()
                // Each sentence stores an immutable JSON string before the next update.
                val json by lazy(LazyThreadSafetyMode.NONE) { locator.rawJson?.let(parse) }
                var cursor = 0
                for (chunk in splitIntoSentences(text).take(maxSentences - sentences.size)) {
                    context.ensureActive()
                    val start = text.indexOf(chunk, cursor)
                    cursor = start + chunk.length
                    val target =
                        if (text == chunk && locator.highlightText == chunk) {
                            locator
                        } else {
                            locator.forSpeech(text, chunk, start, cursor, json)
                        }
                    sentences += TtsSentence(sentences.size, chunk, target)
                }
            }
            return sentences
        }

        private fun LocatorData.forSpeech(
            source: String,
            chunk: String,
            start: Int,
            end: Int,
            json: JSONObject?,
        ): LocatorData {
            // Bound context without copying the entire paragraph for every sentence.
            var left = (start - SPEECH_CONTEXT_CHARS).coerceAtLeast(0)
            var right = end + minOf(SPEECH_CONTEXT_CHARS, source.length - end)
            if (left > 0 && source[left].isLowSurrogate()) left--
            if (right < source.length && source[right].isLowSurrogate()) right++
            val before = ((if (left == 0) textBefore.orEmpty() else "") + source.substring(left, start)).ifEmpty { null }
            val after = (source.substring(end, right) + (if (right == source.length) textAfter.orEmpty() else "")).ifEmpty { null }
            // Navigation prefers the original Readium JSON, including fragment and CSS anchors.
            if (json != null) {
                val text = json.optJSONObject("text") ?: JSONObject()
                text.put("before", before).put("highlight", chunk).put("after", after)
                json.put("text", text)
            }
            return copy(highlightText = chunk, textBefore = before, textAfter = after, rawJson = json?.toString())
        }

        private fun splitIntoSentences(text: String): Sequence<String> =
            sequence {
                for (sentence in text.splitToSequence(SENTENCE_SPLIT_REGEX)) {
                    val part = sentence.trim()
                    var start = 0
                    while (start < part.length) {
                        var end = start + minOf(MAX_SENTENCE_CHARS, part.length - start)
                        if (end < part.length && Character.isSurrogatePair(part[end - 1], part[end])) end--
                        yield(part.substring(start, end))
                        start = end
                    }
                }
            }
    }
}
