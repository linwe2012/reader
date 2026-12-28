package com.linleon.reader.feature.reader

import com.linleon.reader.feature.reader.text.TextPageRange
import com.linleon.reader.model.BookId
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.LocatorData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderUiStateBookmarkIdentityTest {
    @Test
    fun continuousLineStartAndLaterSliceHaveDistinctBookmarks() {
        val start = textLocator(0).copy(position = null, highlightText = "repeat")
        val later = start.copy(position = CHUNK_CHARACTERS)
        val firstBookmark = pageBookmark(null).copy(locatorJson = start.toJson())
        val laterBookmark = pageBookmark(CHUNK_CHARACTERS).copy(locatorJson = later.toJson())

        assertNull(singleLineState(later, firstBookmark).findPageBookmark())
        assertNull(singleLineState(start, laterBookmark).findPageBookmark())
        assertSame(firstBookmark, singleLineState(textLocator(0), firstBookmark).findPageBookmark())
        assertSame(laterBookmark, singleLineState(later, laterBookmark).findPageBookmark())
    }

    @Test
    fun differentKnownOffsetsOnSameLongLineAreNotTheSameBookmark() {
        val saved = pageBookmark(position = 5_800)
        val current = textLocator(2_000_000)

        assertTrue(current.position!! - 5_800 > CHUNK_CHARACTERS)
        assertTrue(current.position!! + CHUNK_CHARACTERS <= DOCUMENT_CHARACTERS)
        assertNull(singleLineState(current, saved).findPageBookmark())
    }

    @Test
    fun adjacentKnownOffsetsWithNearProgressionAreNotTheSameBookmark() {
        val saved = pageBookmark(position = 5_800)
        val current = textLocator(7_000)
        val progressionDifference = current.progression!! - textLocator(5_800).progression!!

        assertEquals(CHUNK_CHARACTERS, current.position!! - 5_800)
        assertTrue(progressionDifference > 0.0 && progressionDifference < 0.001)
        assertNull(singleLineState(current, saved).findPageBookmark())
    }

    @Test
    fun sameKnownOffsetStillMatchesForExactToggle() {
        val saved = pageBookmark(position = 2_000_000)

        assertSame(saved, singleLineState(textLocator(2_000_000), saved).findPageBookmark())
    }

    @Test
    fun bookmarkInsideFirstVisibleLineAfterReflowStillMatchesPage() {
        // A wider reflowed page starts partway through line 0 and continues to line 1.
        // A bookmark later on line 0 remains on this page even though its offset
        // differs from the page's starting offset.
        val saved = pageBookmark(position = 500, line = 0)
        val state =
            ReaderUiState(
                currentLocator = textLocator(position = 100, line = 0),
                bookmarks = listOf(saved),
                visibleStartLine = 0,
                visibleEndLine = 1,
                visibleTextPageRange = TextPageRange(0, 100, 1, 50),
            )

        assertSame(saved, state.findPageBookmark())
    }

    @Test
    fun bookmarkBeforeFirstVisibleCharacterIsNotOnReflowedPage() {
        val saved = pageBookmark(position = 50, line = 0)
        val state =
            ReaderUiState(
                currentLocator = textLocator(position = 100, line = 0),
                bookmarks = listOf(saved),
                visibleStartLine = 0,
                visibleEndLine = 1,
                visibleTextPageRange = TextPageRange(0, 100, 1, 50),
            )

        assertNull(state.findPageBookmark())
    }

    @Test
    fun sameLinePageEndIsExclusiveAndAdjacentBookmarksRemainIndependent() {
        val inside = pageBookmark(position = 199, line = 0)
        val atEnd = pageBookmark(position = 200, line = 0)
        val before = pageBookmark(position = 99, line = 0)
        val state =
            ReaderUiState(
                currentLocator = textLocator(position = 150, line = 0),
                bookmarks = listOf(before, atEnd, inside),
                visibleStartLine = 0,
                visibleEndLine = 0,
                visibleTextPageRange = TextPageRange(0, 100, 0, 200),
            )

        assertSame(inside, state.findPageBookmark())
        assertNull(state.copy(bookmarks = listOf(before, atEnd)).findPageBookmark())
    }

    @Test
    fun reflowedAnchorInsidePageMatchesBookmarkBeforeOrAfterAnchor() {
        val saved = pageBookmark(position = 120, line = 0)
        val state =
            ReaderUiState(
                currentLocator = textLocator(position = 150, line = 0),
                bookmarks = listOf(saved),
                visibleStartLine = 0,
                visibleEndLine = 0,
                visibleTextPageRange = TextPageRange(0, 100, 0, 200),
            )

        assertSame(saved, state.findPageBookmark())
    }

    @Test
    fun multilineVisibleRangeStillMatchesLegacyLineOnlyBookmark() {
        val legacy = pageBookmark(position = null, line = 2)
        val state =
            ReaderUiState(
                currentLocator = textLocator(position = 1_200, line = 1),
                bookmarks = listOf(legacy),
                visibleStartLine = 1,
                visibleEndLine = 3,
            )

        assertSame(legacy, state.findPageBookmark())
    }

    @Test
    fun nonTextBookmarkMatchingKeepsProgressionBehavior() {
        val saved =
            Bookmark(
                id = "epub-bookmark",
                bookId = BookId("bookmark-identity-test"),
                locatorJson =
                    LocatorData(
                        href = "chapter1.xhtml",
                        type = "application/xhtml+xml",
                        progression = 0.4,
                        position = 5_800,
                    ).toJson(),
            )
        val current =
            LocatorData(
                href = "chapter1.xhtml",
                type = "application/xhtml+xml",
                progression = 0.4005,
                position = 7_000,
            )

        assertSame(saved, ReaderUiState(currentLocator = current, bookmarks = listOf(saved)).findPageBookmark())
    }

    private fun singleLineState(
        current: LocatorData,
        saved: Bookmark,
    ): ReaderUiState =
        ReaderUiState(
            currentLocator = current,
            bookmarks = listOf(saved),
            visibleStartLine = 0,
            visibleEndLine = 0,
        )

    private fun pageBookmark(
        position: Int?,
        line: Int = 0,
    ): Bookmark =
        Bookmark(
            id = "bookmark-$line-$position",
            bookId = BookId("bookmark-identity-test"),
            locatorJson = textLocator(position ?: 0, line).copy(position = position).toJson(),
        )

    private fun textLocator(
        position: Int,
        line: Int = 0,
    ): LocatorData {
        val progression = position.toDouble() / DOCUMENT_CHARACTERS
        return LocatorData(
            href = "line:$line",
            type = "text/plain",
            progression = progression,
            totalProgression = progression,
            position = position,
        )
    }

    private companion object {
        const val CHUNK_CHARACTERS = 1_200
        const val DOCUMENT_CHARACTERS = 4 * 1024 * 1024
    }
}
