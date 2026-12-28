package com.linleon.reader.feature.reader

import com.linleon.reader.model.BookId
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TocItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ChaptersDrawerBookmarksTest {
    private val toc =
        listOf(
            TocItem(href = "line:0", title = "Chapter 1"),
            TocItem(href = "line:100", title = "Chapter 2"),
            TocItem(href = "line:200", title = "Chapter 3"),
            TocItem(href = "line:300", title = "Chapter 4"),
        )

    private fun bookmark(
        id: String,
        line: Int,
        progression: Double,
        createdAt: Long,
        chapterTitle: String = "",
    ): Bookmark =
        Bookmark(
            id = id,
            bookId = BookId("book-1"),
            locatorJson = LocatorCodec.encode(LocatorData(href = "line:$line", progression = progression)),
            chapterTitle = chapterTitle,
            progression = progression,
            createdAtEpochMs = createdAt,
        )

    @Test
    fun sortBookmarksByTimeOrdersNewestFirst() {
        val list =
            listOf(
                bookmark(id = "old", line = 10, progression = 0.05, createdAt = 1_000L),
                bookmark(id = "newest", line = 250, progression = 0.70, createdAt = 3_000L),
                bookmark(id = "mid", line = 120, progression = 0.35, createdAt = 2_000L),
            )

        val sorted = sortBookmarks(list, toc, BookmarkSortOrder.TIME)
        assertEquals(listOf("newest", "mid", "old"), sorted.map { it.id })
    }

    @Test
    fun chapterOrderUsesOffsetsForTiedLineProgression() {
        val later =
            bookmark("later", 42, 0.4, 1000L).copy(
                locatorJson = LocatorData(href = "line:42", position = 1200, progression = 0.4).toJson(),
            )
        val start = bookmark("start", 42, 0.4, 2000L)

        assertEquals(listOf(start, later), sortBookmarks(listOf(later, start), toc, BookmarkSortOrder.CHAPTER))
    }

    @Test
    fun nearestBookmarkUsesCurrentOffsetWhenProgressIsTied() {
        val current = LocatorData(href = "line:42", position = 1200, progression = 0.4)
        val start = bookmark("start", 42, 0.4, 2000L)
        val later = bookmark("later", 42, 0.4, 1000L).copy(locatorJson = current.toJson())
        val sorted = listOf(start, later)

        assertEquals(1, findNearestBookmarkIndex(sorted, toc, 0, 0.4, current))
        assertEquals(1, findNearestBookmarkIndex(sorted, toc, 0, 0.4, current.copy(position = 1100)))
        assertEquals(0, findNearestBookmarkIndex(sorted, toc, 0, 0.4, current.copy(position = null)))
    }

    @Test
    fun bookmarkPrefersExactSectionBeforeDocumentFallback() {
        val sections =
            listOf(
                TocItem(href = "chapter.xhtml#intro", title = "Intro"),
                TocItem(href = "chapter.xhtml#details", title = "Details"),
            )

        fun sectionIndex(fragment: String): Int {
            val locator = LocatorData(href = "chapter.xhtml#$fragment", progression = 0.4)
            val saved = bookmark("section", 0, 0.4, 1000L).copy(locatorJson = locator.toJson())
            return resolveBookmarkChapterIndex(saved, sections)
        }

        assertEquals(1, sectionIndex("details"))
        assertEquals(0, sectionIndex("unknown"))
    }

    @Test
    fun sortBookmarksByChapterOrdersByTocThenProgression() {
        val list =
            listOf(
                bookmark(id = "ch4", line = 320, progression = 0.85, createdAt = 1_000L),
                bookmark(id = "ch2-late", line = 180, progression = 0.48, createdAt = 2_000L),
                bookmark(id = "ch2-early", line = 110, progression = 0.30, createdAt = 4_000L),
                bookmark(id = "ch1", line = 20, progression = 0.06, createdAt = 3_000L),
            )

        val sorted = sortBookmarks(list, toc, BookmarkSortOrder.CHAPTER)
        assertEquals(listOf("ch1", "ch2-early", "ch2-late", "ch4"), sorted.map { it.id })
    }

    @Test
    fun findNearestBookmarkIndexPicksBookmarkClosestToCurrentChapter() {
        val sorted =
            sortBookmarks(
                listOf(
                    bookmark(id = "ch1", line = 20, progression = 0.06, createdAt = 1_000L),
                    bookmark(id = "ch3", line = 220, progression = 0.60, createdAt = 2_000L),
                    bookmark(id = "ch4", line = 340, progression = 0.90, createdAt = 3_000L),
                ),
                toc,
                BookmarkSortOrder.CHAPTER,
            )

        // Reading Chapter 2 (index 1, progression 0.45): equidistant between ch1 (idx 0) and ch3 (idx 2),
        // progression 0.60 is closer to 0.45 than 0.06 is -> picks ch3 (index 1 in sorted list).
        assertEquals(1, findNearestBookmarkIndex(sorted, toc, activeChapterIndex = 1, currentProgression = 0.45))

        // Reading Chapter 4 (index 3, progression 0.88): exact match on ch4 (index 2 in sorted list).
        assertEquals(2, findNearestBookmarkIndex(sorted, toc, activeChapterIndex = 3, currentProgression = 0.88))

        // Empty bookmarks -> -1.
        assertEquals(-1, findNearestBookmarkIndex(emptyList(), toc, activeChapterIndex = 1, currentProgression = 0.5))
    }

    @Test
    fun displayChapterOrderReversesItemsWhilePreservingOriginalIndices() {
        val normal = displayChapterOrder(toc, ChapterSortOrder.NORMAL)
        assertEquals(listOf(0, 1, 2, 3), normal.map { it.first })
        assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 3", "Chapter 4"), normal.map { it.second.title })

        val reversed = displayChapterOrder(toc, ChapterSortOrder.REVERSE)
        assertEquals(listOf(3, 2, 1, 0), reversed.map { it.first })
        assertEquals(listOf("Chapter 4", "Chapter 3", "Chapter 2", "Chapter 1"), reversed.map { it.second.title })
    }

    @Test
    fun displayedChapterListIndexMapsActiveChapterForNormalAndReverse() {
        assertEquals(1, displayedChapterListIndex(activeChapterIndex = 1, totalCount = 4, ChapterSortOrder.NORMAL))
        assertEquals(2, displayedChapterListIndex(activeChapterIndex = 1, totalCount = 4, ChapterSortOrder.REVERSE))
        assertEquals(0, displayedChapterListIndex(activeChapterIndex = 3, totalCount = 4, ChapterSortOrder.REVERSE))
        assertEquals(-1, displayedChapterListIndex(activeChapterIndex = -1, totalCount = 4, ChapterSortOrder.REVERSE))
        assertEquals(-1, displayedChapterListIndex(activeChapterIndex = 5, totalCount = 4, ChapterSortOrder.NORMAL))
    }
}
