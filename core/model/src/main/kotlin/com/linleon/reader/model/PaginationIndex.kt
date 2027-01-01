package com.linleon.reader.model

/** Durable, layout-independent start anchor of a measured page within a chapter. */
data class PageStartAnchor(
    val chapterIndex: Int,
    val blockIndex: Int,
    val charOffset: Int = 0,
) {
    /** Returns `true` if this anchor strictly precedes or equals [other] in reading order. */
    fun isAtOrBefore(other: PageStartAnchor): Boolean =
        when {
            chapterIndex != other.chapterIndex -> chapterIndex < other.chapterIndex
            blockIndex != other.blockIndex -> blockIndex < other.blockIndex
            else -> charOffset <= other.charOffset
        }
}

/** Completed exact pagination summary for a single independent chapter. */
data class ChapterPageSummary(
    val chapterIndex: Int,
    val pageCount: Int,
    val pageStarts: List<PageStartAnchor> = emptyList(),
) {
    fun isValid(totalChapters: Int): Boolean {
        if (chapterIndex !in 0 until totalChapters || pageCount <= 0) return false
        if (pageStarts.isEmpty()) return true
        if (pageStarts.size != pageCount) return false
        for (i in pageStarts.indices) {
            val anchor = pageStarts[i]
            if (anchor.chapterIndex != chapterIndex || anchor.blockIndex < 0 || anchor.charOffset < 0) return false
            if (i > 0 && !pageStarts[i - 1].isAtOrBefore(anchor)) return false
        }
        return true
    }
}

/**
 * Canonical layout dependency key for persisted chapter page indexes.
 * Includes only geometry/typography fields that affect pagination; excludes purely visual
 * preferences such as paper color, texture, brightness, and transient overlays.
 */
data class PaginationLayoutKey(
    val bookRevision: String,
    val algorithmVersion: Int = CURRENT_ALGORITHM_VERSION,
    val widthPx: Int,
    val heightPx: Int,
    val fontFamily: String,
    val fontSizeScaleX100: Int,
    val fontWeight: Int,
    val lineHeightX100: Int,
    val paragraphSpacingX100: Int,
    val letterSpacingX100: Int,
    val headingSizeScaleX100: Int,
    val headingBold: Boolean,
    val publisherStyles: Boolean,
    val densityX100: Int,
    val fontScaleX100: Int,
    val localeTag: String,
    val chineseScriptMode: String,
    val textAlignment: String,
    val hyphenation: Boolean,
    val wrapCodeBlocks: Boolean,
) {
    fun toCanonicalKey(): String =
        buildString {
            append("v").append(algorithmVersion)
            append("|b=").append(bookRevision)
            append("|w=").append(widthPx).append('x').append(heightPx)
            append("|ff=").append(fontFamily)
            append("|fs=").append(fontSizeScaleX100)
            append("|fw=").append(fontWeight)
            append("|lh=").append(lineHeightX100)
            append("|ps=").append(paragraphSpacingX100)
            append("|ls=").append(letterSpacingX100)
            append("|hs=").append(headingSizeScaleX100)
            append("|hb=").append(if (headingBold) 1 else 0)
            append("|pub=").append(if (publisherStyles) 1 else 0)
            append("|d=").append(densityX100)
            append("|fsc=").append(fontScaleX100)
            append("|loc=").append(localeTag)
            append("|zh=").append(chineseScriptMode)
            append("|al=").append(textAlignment)
            append("|hy=").append(if (hyphenation) 1 else 0)
            append("|wc=").append(if (wrapCodeBlocks) 1 else 0)
        }

    companion object {
        const val CURRENT_ALGORITHM_VERSION = 1
    }
}

/**
 * Immutable snapshot of per-chapter pagination progress for an open book.
 * Never extrapolates missing chapters: global page numbers and totals are returned only
 * when every required preceding chapter (or the entire book) has finished indexing.
 */
data class BookPageIndexState(
    val layoutKey: String,
    val totalChapters: Int,
    val chapters: Map<Int, ChapterPageSummary> = emptyMap(),
) {
    val completedChapters: Int
        get() = chapters.size

    val isComplete: Boolean
        get() = totalChapters > 0 && chapters.size >= totalChapters

    val progressFraction: Float
        get() =
            if (totalChapters <= 0) {
                0f
            } else {
                (chapters.size.toFloat() / totalChapters.toFloat()).coerceIn(0f, 1f)
            }

    /** Exact page count for [chapterIndex], or `null` if that chapter has not finished indexing. */
    fun chapterPageCount(chapterIndex: Int): Int? = chapters[chapterIndex]?.pageCount

    /**
     * Exact 1-based global page number for `(chapterIndex, localPageIndex)` if and only if
     * every preceding chapter `0 until chapterIndex` is complete; returns `null` otherwise.
     */
    fun globalPageOf(
        chapterIndex: Int,
        localPageIndex: Int,
    ): Int? {
        if (chapterIndex !in 0 until totalChapters || localPageIndex < 0) return null
        var precedingPages = 0
        for (idx in 0 until chapterIndex) {
            val summary = chapters[idx] ?: return null
            precedingPages += summary.pageCount
        }
        val currentSummary = chapters[chapterIndex]
        val clampedLocal =
            if (currentSummary != null) {
                localPageIndex.coerceIn(0, (currentSummary.pageCount - 1).coerceAtLeast(0))
            } else {
                localPageIndex
            }
        return precedingPages + clampedLocal + 1
    }

    /** Exact total pages for the entire book if and only if [isComplete] is `true`; otherwise `null`. */
    fun totalPagesIfComplete(): Int? {
        if (!isComplete) return null
        var total = 0
        for (idx in 0 until totalChapters) {
            total += chapters[idx]?.pageCount ?: return null
        }
        return total.coerceAtLeast(1)
    }

    /** Resolves a 1-based global page number to `(chapterIndex, localPageIndex)` if cumulative prefix is known. */
    fun resolveGlobalPage(globalPageOneBased: Int): Pair<Int, Int>? {
        if (globalPageOneBased < 1 || totalChapters <= 0) return null
        var remaining = globalPageOneBased - 1
        for (idx in 0 until totalChapters) {
            val summary = chapters[idx] ?: return null
            if (remaining < summary.pageCount) {
                return idx to remaining
            }
            remaining -= summary.pageCount
        }
        return null
    }

    /**
     * Chooses the next unindexed chapter using Phase 4 priority order:
     * 0. [currentChapter]
     * 1. Adjacent chapters (`currentChapter + 1`, `currentChapter - 1`)
     * 2. Earlier missing chapters (`0 until currentChapter`) to unlock exact global page numbers
     * 3. Remaining later chapters (`(currentChapter + 2) until totalChapters`)
     */
    fun nextChapterToIndex(
        currentChapter: Int,
        excludedChapters: Set<Int> = emptySet(),
    ): Int? {
        if (totalChapters <= 0 || isComplete) return null
        val safeCurrent = currentChapter.coerceIn(0, totalChapters - 1)
        if (safeCurrent !in chapters && safeCurrent !in excludedChapters) return safeCurrent
        val next = safeCurrent + 1
        if (next < totalChapters && next !in chapters && next !in excludedChapters) return next
        val prev = safeCurrent - 1
        if (prev >= 0 && prev !in chapters && prev !in excludedChapters) return prev
        for (idx in 0 until safeCurrent) {
            if (idx !in chapters && idx !in excludedChapters) return idx
        }
        for (idx in (safeCurrent + 2) until totalChapters) {
            if (idx !in chapters && idx !in excludedChapters) return idx
        }
        return null
    }

    /** Returns an updated snapshot including [summary] if valid, otherwise returns `this`. */
    fun withChapter(summary: ChapterPageSummary): BookPageIndexState {
        if (!summary.isValid(totalChapters)) return this
        val next = LinkedHashMap<Int, ChapterPageSummary>(chapters.size + 1)
        next.putAll(chapters)
        next[summary.chapterIndex] = summary
        return copy(chapters = next)
    }

    companion object {
        fun empty(
            layoutKey: String,
            totalChapters: Int,
        ): BookPageIndexState =
            BookPageIndexState(
                layoutKey = layoutKey,
                totalChapters = totalChapters.coerceAtLeast(0),
                chapters = emptyMap(),
            )
    }
}

/** Live snapshot of background pagination engine activity shown when tapping the footer progress ring. */
data class PaginationLiveProgress(
    val activeChapterIndex: Int = -1,
    val completedChapters: Int = 0,
    val totalChapters: Int = 0,
    val cachedChaptersOnStart: Int = 0,
    val skippedChapters: Int = 0,
    val activeChapterBlocksDone: Int = 0,
    val activeChapterBlocksTotal: Int = 0,
    val activeChapterPagesSoFar: Int = 0,
    val isRunning: Boolean = false,
    val isYielded: Boolean = false,
    val isComplete: Boolean = false,
    val indexedPagesTotal: Int = 0,
    val lastChapterMs: Long = 0L,
) {
    val overallFraction: Float
        get() =
            if (totalChapters <= 0) {
                0f
            } else {
                (completedChapters.toFloat() / totalChapters.toFloat()).coerceIn(0f, 1f)
            }

    val activeChapterFraction: Float
        get() =
            if (activeChapterBlocksTotal <= 0) {
                0f
            } else {
                (activeChapterBlocksDone.toFloat() / activeChapterBlocksTotal.toFloat()).coerceIn(0f, 1f)
            }
}
