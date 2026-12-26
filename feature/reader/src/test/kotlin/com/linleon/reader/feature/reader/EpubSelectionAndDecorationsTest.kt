package com.linleon.reader.feature.reader

import android.content.Context
import android.view.Menu
import android.view.View
import android.widget.PopupMenu
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.model.BookId
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkNoteCodec
import com.linleon.reader.model.BookmarkNoteKind
import com.linleon.reader.model.LocatorData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.Decoration
import org.readium.r2.shared.ExperimentalReadiumApi
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.linleon.reader.core.ui.R as UiR

@OptIn(ExperimentalReadiumApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EpubSelectionAndDecorationsTest {
    private val bookId = BookId("epub-selection-test")

    @Test
    fun buildEpubDecorationsMapsSupportedKindsAndColorsForLightAndDarkModes() {
        val locatorJson =
            LocatorData(
                href = "chapter1.xhtml",
                title = "Chapter 1",
                progression = 0.4,
                totalProgression = 0.2,
                highlightText = "Selected passage",
                textBefore = "Before ",
                textAfter = " after",
            ).toJson()
        val bookmarks =
            listOf(
                bookmark("bm-page", BookmarkNoteKind.BOOKMARK, locatorJson),
                bookmark("bm-hl", BookmarkNoteKind.HIGHLIGHT, locatorJson),
                bookmark("bm-ul", BookmarkNoteKind.UNDERLINE, locatorJson),
                bookmark("bm-both", BookmarkNoteKind.HIGHLIGHT_UNDERLINE, locatorJson),
                bookmark("bm-note", BookmarkNoteKind.NOTE, locatorJson, noteText = "Remember this"),
            )

        val light = buildEpubDecorations(bookmarks, isDark = false)
        assertEquals(5, light.size)
        assertEquals("bm-hl:hl", light[0].id)
        assertEquals(Decoration.Style.Highlight(tint = EPUB_HIGHLIGHT_LIGHT_ARGB), light[0].style)
        assertEquals("chapter1.xhtml", light[0].locator.href.toString())
        assertEquals("Selected passage", light[0].locator.text.highlight)
        assertEquals(0.4, light[0].locator.locations.progression ?: -1.0, 0.0001)

        assertEquals("bm-ul:ul", light[1].id)
        assertEquals(Decoration.Style.Underline(tint = EPUB_UNDERLINE_LIGHT_ARGB), light[1].style)

        assertEquals("bm-both:hl", light[2].id)
        assertEquals(Decoration.Style.Highlight(tint = EPUB_HIGHLIGHT_LIGHT_ARGB), light[2].style)
        assertEquals("bm-both:ul", light[3].id)
        assertEquals(Decoration.Style.Underline(tint = EPUB_UNDERLINE_LIGHT_ARGB), light[3].style)

        assertEquals("bm-note:note", light[4].id)
        assertEquals(Decoration.Style.Underline(tint = EPUB_UNDERLINE_LIGHT_ARGB), light[4].style)

        val dark = buildEpubDecorations(bookmarks, isDark = true)
        assertEquals(5, dark.size)
        assertEquals(Decoration.Style.Highlight(tint = EPUB_HIGHLIGHT_DARK_ARGB), dark[0].style)
        assertEquals(Decoration.Style.Underline(tint = EPUB_UNDERLINE_DARK_ARGB), dark[1].style)
        assertEquals(Decoration.Style.Highlight(tint = EPUB_HIGHLIGHT_DARK_ARGB), dark[2].style)
        assertEquals(Decoration.Style.Underline(tint = EPUB_UNDERLINE_DARK_ARGB), dark[3].style)
        assertEquals(Decoration.Style.Underline(tint = EPUB_UNDERLINE_DARK_ARGB), dark[4].style)
    }

    @Test
    fun buildEpubDecorationsSkipsLineLocatorsBlankAndInvalidJson() {
        val lineLocator =
            LocatorData(
                href = "line:42",
                type = "text/plain",
                progression = 0.5,
                highlightText = "Plain text line",
            ).toJson()
        val bookmarks =
            listOf(
                bookmark("bm-line", BookmarkNoteKind.HIGHLIGHT, lineLocator),
                bookmark("bm-empty", BookmarkNoteKind.UNDERLINE, ""),
                bookmark("bm-bad", BookmarkNoteKind.NOTE, "{not-valid-json"),
                bookmark("bm-no-href", BookmarkNoteKind.HIGHLIGHT, """{"type":"application/xhtml+xml"}"""),
            )

        assertTrue(buildEpubDecorations(bookmarks, isDark = false).isEmpty())
        assertNull(parseEpubAnnotationLocator(lineLocator))
        assertNull(parseEpubAnnotationLocator(""))
        assertNull(parseEpubAnnotationLocator("{not-valid-json"))
    }

    @Test
    fun selectionActionModeAddsLocalizedActionsIdempotentlyAndHandlesClicks() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val menu = PopupMenu(context, View(context)).menu
            val callback =
                EpubSelectionActionModeCallback(
                    context = context,
                    scope = this,
                    navigatorProvider = { null },
                    callbacksProvider = {
                        EpubSelectionCallbacks(
                            onDefine = {},
                            onHighlight = { _, _ -> },
                            onUnderline = { _, _ -> },
                            onNote = { _, _ -> },
                        )
                    },
                )

            assertFalse(callback.onCreateActionMode(mode = null, menu = null))
            assertTrue(callback.onCreateActionMode(mode = null, menu = menu))
            assertEquals(4, menu.size())
            assertEquals(
                context.getString(UiR.string.annotation_define),
                menu.findItem(EpubSelectionActionModeCallback.ACTION_DEFINE_ID)?.title?.toString(),
            )
            assertEquals(
                context.getString(UiR.string.annotation_highlight),
                menu.findItem(EpubSelectionActionModeCallback.ACTION_HIGHLIGHT_ID)?.title?.toString(),
            )
            assertEquals(
                context.getString(UiR.string.annotation_underline),
                menu.findItem(EpubSelectionActionModeCallback.ACTION_UNDERLINE_ID)?.title?.toString(),
            )
            assertEquals(
                context.getString(UiR.string.annotation_note),
                menu.findItem(EpubSelectionActionModeCallback.ACTION_NOTE_ID)?.title?.toString(),
            )

            // Re-creating against the same menu must not duplicate items.
            assertTrue(callback.onCreateActionMode(mode = null, menu = menu))
            assertEquals(4, menu.size())
            assertFalse(callback.onPrepareActionMode(mode = null, menu = menu))

            val otherItem = menu.add(Menu.NONE, OTHER_ITEM_ID, OTHER_ITEM_ORDER, "Copy")
            assertFalse(callback.onActionItemClicked(mode = null, item = otherItem))
            val highlightItem = menu.findItem(EpubSelectionActionModeCallback.ACTION_HIGHLIGHT_ID)
            assertNotNull(highlightItem)
            assertTrue(callback.onActionItemClicked(mode = null, item = highlightItem))
        }

    private fun bookmark(
        id: String,
        kind: BookmarkNoteKind,
        locatorJson: String,
        noteText: String = "",
    ): Bookmark =
        Bookmark(
            id = id,
            bookId = bookId,
            locatorJson = locatorJson,
            chapterTitle = BookmarkNoteCodec.encodeChapterTitle(kind, "Chapter 1", noteText),
            excerpt = "Selected passage",
            progression = 0.2,
            createdAtEpochMs = 1_000L,
        )

    private companion object {
        const val OTHER_ITEM_ID = 9999
        const val OTHER_ITEM_ORDER = 10
    }
}
