package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkNoteCodecTest {
    @Test
    fun plainBookmarkRoundTripsAndCountsAsPageBookmark() {
        val bookmark = sampleBookmark("Chapter 1")

        assertEquals(BookmarkNoteKind.BOOKMARK, BookmarkNoteCodec.kindOf(bookmark))
        assertTrue(BookmarkNoteCodec.isPageBookmark(bookmark))
        assertFalse(BookmarkNoteCodec.isNoteOrAnnotation(bookmark))
        assertEquals("Chapter 1", BookmarkNoteCodec.displayChapter(bookmark))
        assertEquals("", BookmarkNoteCodec.noteOf(bookmark))

        val encoded = BookmarkNoteCodec.encodeChapterTitle(BookmarkNoteKind.BOOKMARK, "Chapter 1", "")
        assertEquals("Chapter 1", encoded)
    }

    @Test
    fun highlightUnderlineAndNoteWithAttachedMultilineNote() {
        val highlightEncoded =
            BookmarkNoteCodec.encodeChapterTitle(
                kind = BookmarkNoteKind.HIGHLIGHT,
                chapterTitle = "Ch 2",
                noteText = "  Key idea\nSecond line  ",
            )
        val highlight = sampleBookmark(highlightEncoded)
        assertEquals(BookmarkNoteKind.HIGHLIGHT, BookmarkNoteCodec.kindOf(highlight))
        assertFalse(BookmarkNoteCodec.isPageBookmark(highlight))
        assertTrue(BookmarkNoteCodec.isNoteOrAnnotation(highlight))
        assertEquals("Ch 2", BookmarkNoteCodec.displayChapter(highlight))
        assertEquals("Key idea\nSecond line", BookmarkNoteCodec.noteOf(highlight))

        val underlineEncoded =
            BookmarkNoteCodec.encodeChapterTitle(
                kind = BookmarkNoteKind.UNDERLINE,
                chapterTitle = highlightEncoded,
                noteText = "Updated note",
            )
        val underline = sampleBookmark(underlineEncoded)
        assertEquals(BookmarkNoteKind.UNDERLINE, BookmarkNoteCodec.kindOf(underline))
        assertEquals("Ch 2", BookmarkNoteCodec.displayChapter(underline))
        assertEquals("Updated note", BookmarkNoteCodec.noteOf(underline))

        val noteEncoded =
            BookmarkNoteCodec.encodeChapterTitle(
                kind = BookmarkNoteKind.NOTE,
                chapterTitle = underlineEncoded,
                noteText = "Standalone thought",
            )
        val note = sampleBookmark(noteEncoded)
        assertEquals(BookmarkNoteKind.NOTE, BookmarkNoteCodec.kindOf(note))
        assertEquals("Ch 2", BookmarkNoteCodec.displayChapter(note))
        assertEquals("Standalone thought", BookmarkNoteCodec.noteOf(note))
    }

    @Test
    fun plainBookmarkWithAttachedNoteIsClassifiedAsAnnotation() {
        val encoded =
            BookmarkNoteCodec.encodeChapterTitle(
                kind = BookmarkNoteKind.BOOKMARK,
                chapterTitle = "Prologue",
                noteText = "Check back here",
            )
        val bookmark = sampleBookmark(encoded)
        assertEquals(BookmarkNoteKind.BOOKMARK, BookmarkNoteCodec.kindOf(bookmark))
        assertFalse(BookmarkNoteCodec.isPageBookmark(bookmark))
        assertTrue(BookmarkNoteCodec.isNoteOrAnnotation(bookmark))
        assertEquals("Prologue", BookmarkNoteCodec.displayChapter(bookmark))
        assertEquals("Check back here", BookmarkNoteCodec.noteOf(bookmark))
    }

    private fun sampleBookmark(chapterTitle: String): Bookmark =
        Bookmark(
            id = "bm-1",
            bookId = BookId("book-1"),
            locatorJson = "{}",
            chapterTitle = chapterTitle,
            excerpt = "Sample quote",
            progression = 0.25,
            createdAtEpochMs = 1L,
        )
}
