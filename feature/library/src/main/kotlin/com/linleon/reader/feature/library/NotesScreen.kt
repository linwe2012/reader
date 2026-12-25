package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Book
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.Highlighter
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Underline
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.EmptyStateView
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkNoteCodec
import com.linleon.reader.model.BookmarkNoteKind
import com.linleon.reader.core.ui.R as UiR

private enum class NotesFilter { ALL, NOTES, HIGHLIGHTS, UNDERLINES, BOOKMARKS }

/**
 * Dedicated Notes screen listing all saved notes, highlights, underlines, and bookmarks across the library.
 * Supports searching, filtering by kind, opening the source book at the saved locator, editing via a bottom
 * drawer, and deleting entries.
 */
@Composable
fun NotesScreen(
    bookmarks: List<Bookmark>,
    booksById: Map<String, com.linleon.reader.model.Book>,
    onBack: () -> Unit,
    onOpenBookmark: (Bookmark) -> Unit,
    onUpdateBookmark: (Bookmark, BookmarkNoteKind, String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(NotesFilter.ALL) }
    var editingBookmark by remember { mutableStateOf<Bookmark?>(null) }

    val counts =
        remember(bookmarks) {
            var notes = 0
            var highlights = 0
            var underlines = 0
            var pageMarks = 0
            for (bm in bookmarks) {
                val kind = BookmarkNoteCodec.kindOf(bm)
                val hasNote = BookmarkNoteCodec.noteOf(bm).isNotBlank()
                if (kind == BookmarkNoteKind.NOTE || hasNote) notes += 1
                if (BookmarkNoteCodec.isHighlighted(kind)) highlights += 1
                if (BookmarkNoteCodec.isUnderlined(kind)) underlines += 1
                if (kind == BookmarkNoteKind.BOOKMARK && !hasNote) pageMarks += 1
            }
            NotesCounts(bookmarks.size, notes, highlights, underlines, pageMarks)
        }

    val filtered =
        remember(bookmarks, booksById, searchQuery, activeFilter) {
            val needle = searchQuery.trim()
            bookmarks.filter { bm ->
                val kind = BookmarkNoteCodec.kindOf(bm)
                val noteBody = BookmarkNoteCodec.noteOf(bm)
                val matchesFilter =
                    when (activeFilter) {
                        NotesFilter.ALL -> true
                        NotesFilter.NOTES -> kind == BookmarkNoteKind.NOTE || noteBody.isNotBlank()
                        NotesFilter.HIGHLIGHTS -> BookmarkNoteCodec.isHighlighted(kind)
                        NotesFilter.UNDERLINES -> BookmarkNoteCodec.isUnderlined(kind)
                        NotesFilter.BOOKMARKS -> kind == BookmarkNoteKind.BOOKMARK && noteBody.isBlank()
                    }
                if (!matchesFilter) return@filter false
                if (needle.isEmpty()) return@filter true
                val bookTitle = booksById[bm.bookId.value]?.effectiveTitle.orEmpty()
                val chapter = BookmarkNoteCodec.displayChapter(bm)
                bm.excerpt.contains(needle, ignoreCase = true) ||
                    noteBody.contains(needle, ignoreCase = true) ||
                    chapter.contains(needle, ignoreCase = true) ||
                    bookTitle.contains(needle, ignoreCase = true)
            }
        }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.notes_title),
                onTitleClick = onBack,
                navigationIcon = {
                    ReaderBackButton(onClick = onBack) {
                        Icon(
                            Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.action_back),
                            tint = chrome.ink,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            searchExpanded = !searchExpanded
                            if (!searchExpanded) searchQuery = ""
                        },
                    ) {
                        Icon(
                            if (searchExpanded) Lucide.X else Lucide.Search,
                            contentDescription =
                                stringResource(
                                    if (searchExpanded) {
                                        UiR.string.action_close
                                    } else {
                                        UiR.string.reader_control_search
                                    },
                                ),
                            tint = chrome.ink,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            if (searchExpanded) {
                QuietSearchBox(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = stringResource(UiR.string.notes_search_placeholder),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.md, vertical = spacing.xs),
                )
            }

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NotesFilterChip(
                    label = "${stringResource(UiR.string.label_all)} (${counts.all})",
                    selected = activeFilter == NotesFilter.ALL,
                    chrome = chrome,
                    onClick = { activeFilter = NotesFilter.ALL },
                )
                NotesFilterChip(
                    label = "${stringResource(UiR.string.notes_filter_notes)} (${counts.notes})",
                    selected = activeFilter == NotesFilter.NOTES,
                    chrome = chrome,
                    onClick = { activeFilter = NotesFilter.NOTES },
                )
                NotesFilterChip(
                    label = "${stringResource(UiR.string.annotation_highlight)} (${counts.highlights})",
                    selected = activeFilter == NotesFilter.HIGHLIGHTS,
                    chrome = chrome,
                    onClick = { activeFilter = NotesFilter.HIGHLIGHTS },
                )
                NotesFilterChip(
                    label = "${stringResource(UiR.string.annotation_underline)} (${counts.underlines})",
                    selected = activeFilter == NotesFilter.UNDERLINES,
                    chrome = chrome,
                    onClick = { activeFilter = NotesFilter.UNDERLINES },
                )
                NotesFilterChip(
                    label = "${stringResource(UiR.string.annotation_bookmark)} (${counts.bookmarks})",
                    selected = activeFilter == NotesFilter.BOOKMARKS,
                    chrome = chrome,
                    onClick = { activeFilter = NotesFilter.BOOKMARKS },
                )
            }

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyStateView(
                        title =
                            stringResource(
                                if (bookmarks.isEmpty()) UiR.string.notes_empty else UiR.string.notes_no_match,
                            ),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.id }) { bm ->
                        val bookTitle =
                            booksById[bm.bookId.value]?.effectiveTitle
                                ?: stringResource(UiR.string.notes_unknown_book)
                        NoteListCard(
                            bookmark = bm,
                            bookTitle = bookTitle,
                            chrome = chrome,
                            onOpen = { onOpenBookmark(bm) },
                            onEdit = { editingBookmark = bm },
                            onDelete = { onDeleteBookmark(bm.id) },
                        )
                    }
                }
            }
        }
    }

    val editing = editingBookmark
    if (editing != null) {
        LibraryNoteEditSheet(
            bookmark = editing,
            chrome = chrome,
            onDismiss = { editingBookmark = null },
            onSave = { kind, noteText ->
                onUpdateBookmark(editing, kind, noteText)
                editingBookmark = null
            },
            onDelete = {
                onDeleteBookmark(editing.id)
                editingBookmark = null
            },
        )
    }
}

private data class NotesCounts(
    val all: Int,
    val notes: Int,
    val highlights: Int,
    val underlines: Int,
    val bookmarks: Int,
)

@Composable
private fun NotesFilterChip(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) chrome.accentSoft else chrome.groupBg)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) chrome.accent else chrome.inkMuted,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun NoteListCard(
    bookmark: Bookmark,
    bookTitle: String,
    chrome: QuietChromeTokens,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val kind = BookmarkNoteCodec.kindOf(bookmark)
    val noteBody = BookmarkNoteCodec.noteOf(bookmark)
    val chapter = BookmarkNoteCodec.displayChapter(bookmark)
    val badges =
        when (kind) {
            BookmarkNoteKind.HIGHLIGHT_UNDERLINE ->
                listOf(
                    Lucide.Highlighter to stringResource(UiR.string.annotation_highlight),
                    Lucide.Underline to stringResource(UiR.string.annotation_underline),
                )
            BookmarkNoteKind.HIGHLIGHT ->
                listOf(Lucide.Highlighter to stringResource(UiR.string.annotation_highlight))
            BookmarkNoteKind.UNDERLINE ->
                listOf(Lucide.Underline to stringResource(UiR.string.annotation_underline))
            BookmarkNoteKind.NOTE ->
                listOf(Lucide.Pencil to stringResource(UiR.string.annotation_note))
            BookmarkNoteKind.BOOKMARK ->
                listOf(Lucide.Bookmark to stringResource(UiR.string.annotation_bookmark))
        }
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(chrome.groupBg)
                .clickable(onClick = onOpen)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Lucide.Book,
                contentDescription = null,
                tint = chrome.inkMuted,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = bookTitle,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                badges.forEach { (badgeIcon, badgeLabel) ->
                    Row(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(chrome.accentSoft)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = chrome.accent,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.accent,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
        if (bookmark.excerpt.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier =
                        Modifier
                            .width(3.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(chrome.accent.copy(alpha = 0.7f)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = bookmark.excerpt,
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (noteBody.isNotBlank()) {
            Text(
                text = noteBody,
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.ink,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(chrome.card)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val pct = (bookmark.progression.coerceIn(0.0, 1.0) * 100.0).toInt()
            Text(
                text = if (chapter.isNotBlank()) "$chapter · $pct%" else "$pct%",
                style = MaterialTheme.typography.labelSmall,
                color = chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row {
                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Lucide.Pencil,
                        contentDescription = stringResource(UiR.string.notes_edit_title),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Lucide.Trash2,
                        contentDescription = stringResource(UiR.string.annotation_remove),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryNoteEditSheet(
    bookmark: Bookmark,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onSave: (BookmarkNoteKind, String) -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentKind = BookmarkNoteCodec.kindOf(bookmark)
    var isHighlighted by remember(bookmark.id) { mutableStateOf(BookmarkNoteCodec.isHighlighted(currentKind)) }
    var isUnderlined by remember(bookmark.id) { mutableStateOf(BookmarkNoteCodec.isUnderlined(currentKind)) }
    var noteText by remember(bookmark.id) { mutableStateOf(BookmarkNoteCodec.noteOf(bookmark)) }
    val inputContainerColor = if (chrome.isDark) chrome.bg else Color.White.copy(alpha = 0.94f)
    val inputUnfocusedBorder = chrome.inkMuted.copy(alpha = 0.36f)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = chrome.surface,
        contentColor = chrome.ink,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = chrome.inkMuted.copy(alpha = 0.35f))
        },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (bookmark.excerpt.isNotBlank()) {
                val highlightBg = if (chrome.isDark) Color(0x4AD6A84A) else Color(0x55F2C94C)
                val previewText =
                    remember(bookmark.excerpt, isHighlighted, isUnderlined, highlightBg, chrome.accent) {
                        buildAnnotatedString {
                            append(bookmark.excerpt)
                            if (isHighlighted || isUnderlined) {
                                addStyle(
                                    SpanStyle(
                                        background = if (isHighlighted) highlightBg else Color.Unspecified,
                                        textDecoration = if (isUnderlined) TextDecoration.Underline else null,
                                        color = if (isUnderlined) chrome.accent else Color.Unspecified,
                                    ),
                                    start = 0,
                                    end = bookmark.excerpt.length,
                                )
                            }
                        }
                    }
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(chrome.accent),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted.copy(alpha = 0.72f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryNoteStyleToggleChip(
                    label = stringResource(UiR.string.annotation_highlight),
                    icon = Lucide.Highlighter,
                    selected = isHighlighted,
                    chrome = chrome,
                    onClick = { isHighlighted = !isHighlighted },
                    modifier = Modifier.weight(1f),
                )
                LibraryNoteStyleToggleChip(
                    label = stringResource(UiR.string.annotation_underline),
                    icon = Lucide.Underline,
                    selected = isUnderlined,
                    chrome = chrome,
                    onClick = { isUnderlined = !isUnderlined },
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                placeholder = {
                    Text(
                        text = stringResource(UiR.string.notes_input_placeholder),
                        color = chrome.inkMuted.copy(alpha = 0.7f),
                    )
                },
                minLines = 3,
                maxLines = 7,
                shape = RoundedCornerShape(14.dp),
                colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = chrome.accent,
                        unfocusedBorderColor = inputUnfocusedBorder,
                        focusedTextColor = chrome.ink,
                        unfocusedTextColor = chrome.ink,
                        cursorColor = chrome.accent,
                        focusedContainerColor = inputContainerColor,
                        unfocusedContainerColor = inputContainerColor,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Lucide.Trash2,
                        contentDescription = stringResource(UiR.string.annotation_remove),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(UiR.string.action_cancel), color = chrome.ink)
                }
                Button(
                    onClick = {
                        val kind = BookmarkNoteCodec.kindFromFlags(isHighlighted, isUnderlined)
                        onSave(kind, noteText.trim())
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = chrome.accent,
                            contentColor = Color.White,
                        ),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(UiR.string.notes_save_action))
                }
            }
        }
    }
}

@Composable
private fun LibraryNoteStyleToggleChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier =
            modifier
                .clip(shape)
                .background(if (selected) chrome.accentSoft else Color.Transparent)
                .border(
                    width = 1.dp,
                    color = if (selected) chrome.accent else chrome.inkMuted.copy(alpha = 0.30f),
                    shape = shape,
                ).clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) chrome.accent else chrome.inkMuted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) chrome.accent else chrome.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
