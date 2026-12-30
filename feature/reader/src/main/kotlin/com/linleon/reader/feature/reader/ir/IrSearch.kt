package com.linleon.reader.feature.reader.ir

import com.linleon.reader.model.TextBookSearchHit
import org.json.JSONArray
import org.json.JSONObject

/** Matching mode for the Rust IR native search engine. */
enum class IrSearchMode(
    val code: Int,
) {
    LITERAL(0),
    REGEX(1),
}

/** Bitmask constants selecting which IR block kinds to search. */
object IrSearchScope {
    const val TITLES: Int = 1 shl 0
    const val PARAGRAPHS: Int = 1 shl 1
    const val QUOTES: Int = 1 shl 2
    const val LISTS: Int = 1 shl 3
    const val TABLES: Int = 1 shl 4
    const val CODE: Int = 1 shl 5
    const val FOOTNOTES: Int = 1 shl 6
    const val CAPTIONS: Int = 1 shl 7

    const val TITLES_ONLY: Int = TITLES
    const val ALL_TEXT: Int = TITLES or PARAGRAPHS or QUOTES or LISTS or TABLES or CODE or FOOTNOTES
    const val ALL: Int = ALL_TEXT or CAPTIONS
}

/** Bitmask constants selecting which optional metadata fields Rust computes and returns. */
object IrSearchFields {
    const val LOCATION_ONLY: Int = 0
    const val CHAPTER_TITLE: Int = 1 shl 0
    const val SECTION_HEADING: Int = 1 shl 1
    const val SNIPPET: Int = 1 shl 2
    const val BLOCK_KIND: Int = 1 shl 3
    const val PAGE_ESTIMATE: Int = 1 shl 4

    const val DEFAULT_UI: Int = CHAPTER_TITLE or SECTION_HEADING or SNIPPET or PAGE_ESTIMATE
    const val ALL: Int = CHAPTER_TITLE or SECTION_HEADING or SNIPPET or BLOCK_KIND or PAGE_ESTIMATE
}

/** Customizable search request passed to [NativeBookIrSession.search] or [NativeBookIrSession.startSearchCursor]. */
data class IrSearchQuery(
    val query: String,
    val mode: IrSearchMode = IrSearchMode.LITERAL,
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
    val scopeMask: Int = IrSearchScope.ALL_TEXT,
    val includeFields: Int = IrSearchFields.ALL,
    val chapterStart: Int? = null,
    val chapterEnd: Int? = null,
    val maxResults: Int = DEFAULT_MAX_RESULTS,
    val snippetRadius: Int = DEFAULT_SNIPPET_RADIUS,
    val charsPerPage: Int = DEFAULT_CHARS_PER_PAGE,
) {
    companion object {
        const val DEFAULT_MAX_RESULTS: Int = 200
        const val DEFAULT_SNIPPET_RADIUS: Int = 36
        const val DEFAULT_CHARS_PER_PAGE: Int = 1024

        fun regex(
            pattern: String,
            scopeMask: Int = IrSearchScope.ALL_TEXT,
            includeFields: Int = IrSearchFields.ALL,
        ): IrSearchQuery =
            IrSearchQuery(
                query = pattern,
                mode = IrSearchMode.REGEX,
                scopeMask = scopeMask,
                includeFields = includeFields,
            )

        fun titlesOnly(
            query: String,
            mode: IrSearchMode = IrSearchMode.LITERAL,
            includeFields: Int = IrSearchFields.ALL,
        ): IrSearchQuery =
            IrSearchQuery(
                query = query,
                mode = mode,
                scopeMask = IrSearchScope.TITLES_ONLY,
                includeFields = includeFields,
            )
    }
}

/** Single structured hit returned by the Rust IR search engine. */
data class IrSearchHit(
    val chapterIndex: Int,
    val slotIndex: Int,
    val slotCount: Int,
    val lineIndex: Int,
    val progression: Double,
    val charOffsetInLine: Int,
    val matchLength: Int,
    val chapterTitle: String = "",
    val sectionHeading: String = "",
    val snippet: String = "",
    val matchStartInSnippet: Int = -1,
    val matchEndInSnippet: Int = -1,
    val blockKind: String = "",
    val virtualPage: Int = 0,
) {
    fun toTextBookSearchHit(): TextBookSearchHit =
        TextBookSearchHit(
            lineIndex = lineIndex,
            snippet = snippet,
            chapterTitle = chapterTitle.ifBlank { sectionHeading },
            progression = progression,
            matchStartInSnippet = matchStartInSnippet,
            matchEndInSnippet = matchEndInSnippet,
            charOffsetInLine = charOffsetInLine,
        )
}

/**
 * Resolves `(chapter, section)` for an IR search hit, avoiding repeating the book title when an
 * EPUB's XHTML `<title>` tag mirrors the book title across every spine item.
 */
internal fun resolveIrSearchChapterAndSection(
    rawChapterTitle: String,
    rawSectionHeading: String,
    tocTitle: String?,
    bookTitle: String?,
): Pair<String, String> {
    val book = bookTitle?.trim().orEmpty()
    val toc = tocTitle?.trim().orEmpty()
    val rawChapter = rawChapterTitle.trim()
    val section = rawSectionHeading.trim()

    fun isBookTitle(candidate: String): Boolean = candidate.isNotEmpty() && book.isNotEmpty() && candidate.equals(book, ignoreCase = true)

    val chapter =
        when {
            toc.isNotEmpty() && !isBookTitle(toc) -> toc
            rawChapter.isNotEmpty() && !isBookTitle(rawChapter) -> rawChapter
            else -> ""
        }
    val distinctSection =
        if (section.isNotEmpty() && !section.equals(chapter, ignoreCase = true) && !isBookTitle(section)) {
            section
        } else {
            ""
        }
    return if (chapter.isEmpty() && distinctSection.isEmpty()) {
        rawChapter to ""
    } else {
        chapter to distinctSection
    }
}

/** Formats a search result header from resolved chapter and section labels. */
internal fun formatSearchLocationTitle(
    chapterTitle: String,
    sectionHeading: String,
): String {
    val chapter = chapterTitle.trim()
    val section = sectionHeading.trim()
    return when {
        chapter.isNotEmpty() && section.isNotEmpty() && !chapter.equals(section, ignoreCase = true) ->
            "$chapter › $section"
        chapter.isNotEmpty() -> chapter
        else -> section
    }
}

/** Aggregated response from [NativeBookIrSession.search]. */
data class IrSearchResponse(
    val hits: List<IrSearchHit> = emptyList(),
    val hasMore: Boolean = false,
    val totalVirtualPages: Int = 0,
    val chaptersSearched: Int = 0,
    val errorMessage: String? = null,
)

/** Incremental batch response from [NativeBookIrSession.startSearchCursor] and [NativeBookIrSession.fetchNextSearchBatch]. */
data class IrSearchBatchResponse(
    val searchId: Long = 0L,
    val hits: List<IrSearchHit> = emptyList(),
    val totalFound: Int = 0,
    val isComplete: Boolean = true,
    val hasMore: Boolean = false,
    val totalVirtualPages: Int = 0,
    val chaptersSearched: Int = 0,
    val loadMs: Long = 0L,
    val scanMs: Long = 0L,
    val cachedChapters: Int = 0,
    val errorMessage: String? = null,
)

private fun parseNativeHits(
    arr: JSONArray?,
    chapterStartLine: (Int) -> Int,
    chapterEndLineExclusive: (Int) -> Int,
    totalVirtualLines: Int,
): List<IrSearchHit> {
    if (arr == null) return emptyList()
    val denom = (totalVirtualLines - 1).coerceAtLeast(1).toDouble()
    return buildList(arr.length()) {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val chIdx = obj.optInt("ch", 0)
            val slot = obj.optInt("slot", 0)
            val slots = obj.optInt("slots", 1).coerceAtLeast(1)
            val startLine = chapterStartLine(chIdx)
            val endLine = chapterEndLineExclusive(chIdx)
            val span = (endLine - startLine).coerceAtLeast(1)
            val line =
                (startLine + ((slot.toLong() * span) / slots).toInt())
                    .coerceIn(startLine, (endLine - 1).coerceAtLeast(startLine))
            val progression =
                if (obj.has("prog")) {
                    obj.optDouble("prog", line.toDouble() / denom).coerceIn(0.0, 1.0)
                } else {
                    (line.toDouble() / denom).coerceIn(0.0, 1.0)
                }
            val hasSnippet = obj.has("snip")
            add(
                IrSearchHit(
                    chapterIndex = chIdx,
                    slotIndex = slot,
                    slotCount = slots,
                    lineIndex = line,
                    progression = progression,
                    charOffsetInLine = obj.optInt("off", 0),
                    matchLength = obj.optInt("len", 0),
                    chapterTitle = obj.optString("chTitle", ""),
                    sectionHeading = obj.optString("sec", ""),
                    snippet = obj.optString("snip", ""),
                    matchStartInSnippet = if (hasSnippet) obj.optInt("mStart", -1) else -1,
                    matchEndInSnippet = if (hasSnippet) obj.optInt("mEnd", -1) else -1,
                    blockKind = obj.optString("kind", ""),
                    virtualPage = obj.optInt("page", 0),
                ),
            )
        }
    }
}

internal fun parseNativeSearchResponse(
    json: String,
    chapterStartLine: (Int) -> Int,
    chapterEndLineExclusive: (Int) -> Int,
    totalVirtualLines: Int,
): IrSearchResponse {
    if (json.isBlank()) return IrSearchResponse()
    return runCatching {
        val root = JSONObject(json)
        val err = root.optString("error", "").takeIf { it.isNotBlank() }
        if (err != null) {
            return@runCatching IrSearchResponse(errorMessage = err)
        }
        val hits =
            parseNativeHits(
                arr = root.optJSONArray("hits"),
                chapterStartLine = chapterStartLine,
                chapterEndLineExclusive = chapterEndLineExclusive,
                totalVirtualLines = totalVirtualLines,
            )
        IrSearchResponse(
            hits = hits,
            hasMore = root.optBoolean("hasMore", false),
            totalVirtualPages = root.optInt("totalVirtualPages", 0),
            chaptersSearched = root.optInt("chaptersSearched", 0),
        )
    }.getOrElse { err ->
        IrSearchResponse(errorMessage = err.message ?: "Failed to parse search response")
    }
}

internal fun parseNativeSearchBatchResponse(
    json: String,
    chapterStartLine: (Int) -> Int,
    chapterEndLineExclusive: (Int) -> Int,
    totalVirtualLines: Int,
): IrSearchBatchResponse {
    if (json.isBlank()) return IrSearchBatchResponse()
    return runCatching {
        val root = JSONObject(json)
        val err = root.optString("error", "").takeIf { it.isNotBlank() }
        if (err != null) {
            return@runCatching IrSearchBatchResponse(errorMessage = err)
        }
        val hits =
            parseNativeHits(
                arr = root.optJSONArray("hits"),
                chapterStartLine = chapterStartLine,
                chapterEndLineExclusive = chapterEndLineExclusive,
                totalVirtualLines = totalVirtualLines,
            )
        IrSearchBatchResponse(
            searchId = root.optLong("searchId", 0L),
            hits = hits,
            totalFound = root.optInt("totalFound", hits.size),
            isComplete = root.optBoolean("isComplete", true),
            hasMore = root.optBoolean("hasMore", false),
            totalVirtualPages = root.optInt("totalVirtualPages", 0),
            chaptersSearched = root.optInt("chaptersSearched", 0),
            loadMs = root.optLong("loadMs", 0L),
            scanMs = root.optLong("scanMs", 0L),
            cachedChapters = root.optInt("cachedChapters", 0),
        )
    }.getOrElse { err ->
        IrSearchBatchResponse(errorMessage = err.message ?: "Failed to parse search batch response")
    }
}
