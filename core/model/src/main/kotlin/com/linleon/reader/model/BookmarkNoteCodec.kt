package com.linleon.reader.model

/** Shared annotation/note classification stored inside the existing `bookmarks` table (zero DB migration). */
enum class BookmarkNoteKind {
    BOOKMARK,
    HIGHLIGHT,
    UNDERLINE,
    HIGHLIGHT_UNDERLINE,
    NOTE,
}

/** Deterministic metadata codec encoding kind + optional attached note inside `Bookmark.chapterTitle`. */
object BookmarkNoteCodec {
    private const val HIGHLIGHT_PREFIX = "[highlight] "
    private const val UNDERLINE_PREFIX = "[underline] "
    private const val HIGHLIGHT_UNDERLINE_PREFIX = "[highlight+underline] "
    private const val NOTE_PREFIX = "[note] "
    private const val NOTE_BODY_DELIMITER = "\n[note]:"

    fun kindOf(bookmark: Bookmark): BookmarkNoteKind = kindOfChapterTitle(bookmark.chapterTitle)

    fun kindOfChapterTitle(chapterTitle: String): BookmarkNoteKind =
        when {
            chapterTitle.startsWith(HIGHLIGHT_UNDERLINE_PREFIX) -> BookmarkNoteKind.HIGHLIGHT_UNDERLINE
            chapterTitle.startsWith(HIGHLIGHT_PREFIX) -> BookmarkNoteKind.HIGHLIGHT
            chapterTitle.startsWith(UNDERLINE_PREFIX) -> BookmarkNoteKind.UNDERLINE
            chapterTitle.startsWith(NOTE_PREFIX) -> BookmarkNoteKind.NOTE
            else -> BookmarkNoteKind.BOOKMARK
        }

    fun isHighlighted(kind: BookmarkNoteKind): Boolean {
        val isSingle = kind == BookmarkNoteKind.HIGHLIGHT
        return isSingle || kind == BookmarkNoteKind.HIGHLIGHT_UNDERLINE
    }

    fun isUnderlined(kind: BookmarkNoteKind): Boolean {
        val isSingle = kind == BookmarkNoteKind.UNDERLINE
        return isSingle || kind == BookmarkNoteKind.HIGHLIGHT_UNDERLINE
    }

    fun kindFromFlags(
        highlighted: Boolean,
        underlined: Boolean,
    ): BookmarkNoteKind =
        when {
            highlighted && underlined -> BookmarkNoteKind.HIGHLIGHT_UNDERLINE
            highlighted -> BookmarkNoteKind.HIGHLIGHT
            underlined -> BookmarkNoteKind.UNDERLINE
            else -> BookmarkNoteKind.NOTE
        }

    fun isPageBookmark(bookmark: Bookmark): Boolean {
        val isPlain = kindOf(bookmark) == BookmarkNoteKind.BOOKMARK
        return isPlain && noteOf(bookmark).isBlank()
    }

    fun isNoteOrAnnotation(bookmark: Bookmark): Boolean = !isPageBookmark(bookmark)

    fun displayChapter(bookmark: Bookmark): String = displayChapterTitle(bookmark.chapterTitle)

    fun displayChapterTitle(chapterTitle: String): String =
        chapterTitle
            .substringBefore(NOTE_BODY_DELIMITER)
            .removePrefix(HIGHLIGHT_UNDERLINE_PREFIX)
            .removePrefix(HIGHLIGHT_PREFIX)
            .removePrefix(UNDERLINE_PREFIX)
            .removePrefix(NOTE_PREFIX)
            .trim()

    fun noteOf(bookmark: Bookmark): String = noteOfChapterTitle(bookmark.chapterTitle)

    fun noteOfChapterTitle(chapterTitle: String): String {
        val idx = chapterTitle.indexOf(NOTE_BODY_DELIMITER)
        if (idx < 0) return ""
        return chapterTitle.substring(idx + NOTE_BODY_DELIMITER.length).trim()
    }

    fun encodeChapterTitle(
        kind: BookmarkNoteKind,
        chapterTitle: String,
        noteText: String = "",
    ): String {
        val cleanChapter = displayChapterTitle(chapterTitle)
        val cleanNote = noteText.trim()
        val prefix =
            when (kind) {
                BookmarkNoteKind.BOOKMARK -> ""
                BookmarkNoteKind.HIGHLIGHT -> HIGHLIGHT_PREFIX
                BookmarkNoteKind.UNDERLINE -> UNDERLINE_PREFIX
                BookmarkNoteKind.HIGHLIGHT_UNDERLINE -> HIGHLIGHT_UNDERLINE_PREFIX
                BookmarkNoteKind.NOTE -> NOTE_PREFIX
            }
        val base = prefix + cleanChapter
        return if (cleanNote.isNotEmpty()) {
            "$base$NOTE_BODY_DELIMITER$cleanNote"
        } else {
            base
        }
    }
}
