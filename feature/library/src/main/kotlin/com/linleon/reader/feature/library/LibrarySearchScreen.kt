package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.User
import com.composables.icons.lucide.X
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkNoteCodec
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private enum class SearchReadingStatus {
    ALL,
    READING,
    UNREAD,
    FINISHED,
}

private data class AuthorSummary(
    val name: String,
    val bookCount: Int,
)

private data class MatchedNoteItem(
    val bookmark: Bookmark,
    val book: Book,
    val displayChapter: String,
    val noteText: String,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibrarySearchScreen(
    books: List<Book>,
    bookmarks: List<Bookmark>,
    bookProgressMap: Map<String, Double>,
    recentSearches: List<String>,
    coverStyleFor: (String) -> BookCoverStyle,
    onBack: () -> Unit,
    onOpenBook: (Book) -> Unit,
    onOpenBookDetail: (Book) -> Unit,
    onOpenBookmark: (Bookmark) -> Unit,
    onRecordRecentSearch: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var query by rememberSaveable { mutableStateOf("") }
    var selectedAuthor by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFormatName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedStatusName by rememberSaveable { mutableStateOf(SearchReadingStatus.ALL.name) }

    val selectedFormat =
        remember(selectedFormatName) {
            selectedFormatName?.let { runCatching { BookFormat.valueOf(it) }.getOrNull() }
        }
    val selectedStatus =
        remember(selectedStatusName) {
            runCatching { SearchReadingStatus.valueOf(selectedStatusName) }.getOrDefault(SearchReadingStatus.ALL)
        }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val trimmedQuery = query.trim()
    val hasActiveFilters = selectedAuthor != null || selectedFormat != null || selectedStatus != SearchReadingStatus.ALL
    val isSearching = trimmedQuery.isNotEmpty() || hasActiveFilters

    val availableFormats =
        remember(books) {
            books.map { it.format }.distinct().sortedBy { it.ordinal }
        }

    val allAuthors =
        remember(books) {
            books
                .mapNotNull { it.author.trim().takeIf { a -> a.isNotEmpty() } }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
                .map { AuthorSummary(name = it.key, bookCount = it.value) }
        }

    val matchingAuthors =
        remember(allAuthors, trimmedQuery, selectedAuthor) {
            if (trimmedQuery.isEmpty() || selectedAuthor != null) {
                emptyList()
            } else {
                allAuthors.filter { it.name.contains(trimmedQuery, ignoreCase = true) }.take(MAX_MATCHING_AUTHORS)
            }
        }

    val filteredBooks =
        remember(books, bookProgressMap, trimmedQuery, selectedAuthor, selectedFormat, selectedStatus) {
            if (!isSearching) {
                emptyList()
            } else {
                books
                    .filter { book ->
                        val matchesAuthor =
                            selectedAuthor == null ||
                                book.author.trim().equals(selectedAuthor, ignoreCase = true)
                        val matchesFormat = selectedFormat == null || book.format == selectedFormat
                        val progress = (bookProgressMap[book.id.value] ?: 0.0).coerceIn(0.0, 1.0)
                        val matchesStatus =
                            when (selectedStatus) {
                                SearchReadingStatus.ALL -> true
                                SearchReadingStatus.UNREAD -> progress < 0.01 && book.lastOpenedAtEpochMs == null
                                SearchReadingStatus.FINISHED -> progress >= 0.99
                                SearchReadingStatus.READING -> (progress >= 0.01 || book.lastOpenedAtEpochMs != null) && progress < 0.99
                            }
                        val matchesQuery =
                            trimmedQuery.isEmpty() ||
                                book.title.contains(trimmedQuery, ignoreCase = true) ||
                                book.author.contains(trimmedQuery, ignoreCase = true)
                        matchesAuthor && matchesFormat && matchesStatus && matchesQuery
                    }.sortedWith(
                        compareByDescending<Book> {
                            trimmedQuery.isNotEmpty() && it.title.startsWith(trimmedQuery, ignoreCase = true)
                        }.thenByDescending {
                            trimmedQuery.isNotEmpty() && it.title.contains(trimmedQuery, ignoreCase = true)
                        }.thenByDescending {
                            it.lastOpenedAtEpochMs ?: 0L
                        }.thenBy {
                            it.title.lowercase()
                        },
                    )
            }
        }

    val booksById = remember(books) { books.associateBy { it.id.value } }
    val matchingNotes =
        remember(bookmarks, booksById, trimmedQuery, selectedAuthor, selectedFormat) {
            if (trimmedQuery.isEmpty() && selectedAuthor == null) {
                emptyList()
            } else {
                bookmarks
                    .mapNotNull { bm ->
                        val book = booksById[bm.bookId.value] ?: return@mapNotNull null
                        if (selectedAuthor != null && !book.author.trim().equals(selectedAuthor, ignoreCase = true)) {
                            return@mapNotNull null
                        }
                        if (selectedFormat != null && book.format != selectedFormat) {
                            return@mapNotNull null
                        }
                        val noteText = BookmarkNoteCodec.noteOf(bm)
                        val displayChapter = BookmarkNoteCodec.displayChapter(bm)
                        val matchesText =
                            trimmedQuery.isEmpty() ||
                                bm.excerpt.contains(trimmedQuery, ignoreCase = true) ||
                                noteText.contains(trimmedQuery, ignoreCase = true) ||
                                displayChapter.contains(trimmedQuery, ignoreCase = true)
                        if (!matchesText) return@mapNotNull null
                        MatchedNoteItem(
                            bookmark = bm,
                            book = book,
                            displayChapter = displayChapter,
                            noteText = noteText,
                        )
                    }.take(MAX_MATCHING_NOTES)
            }
        }

    fun submitQueryIfNeeded() {
        if (trimmedQuery.isNotEmpty()) {
            onRecordRecentSearch(trimmedQuery)
        }
    }

    fun resetFilters() {
        selectedAuthor = null
        selectedFormatName = null
        selectedStatusName = SearchReadingStatus.ALL.name
    }

    Scaffold(
        modifier = modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.search_back_cd),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Box(
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(UiR.string.search_placeholder),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle =
                                MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions =
                                KeyboardActions(
                                    onSearch = {
                                        submitQueryIfNeeded()
                                        keyboardController?.hide()
                                    },
                                ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Lucide.X,
                                contentDescription = stringResource(UiR.string.search_clear_all),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // Pinned filter chips strip (active author + status + format)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selectedAuthor != null) {
                        SearchFilterChip(
                            label = stringResource(UiR.string.search_author_chip_prefix, selectedAuthor!!),
                            selected = true,
                            showClear = true,
                            onClick = { selectedAuthor = null },
                        )
                    }
                    SearchStatusChip(
                        status = SearchReadingStatus.READING,
                        label = stringResource(UiR.string.search_filter_reading),
                        selectedStatus = selectedStatus,
                        onSelect = { selectedStatusName = it.name },
                    )
                    SearchStatusChip(
                        status = SearchReadingStatus.UNREAD,
                        label = stringResource(UiR.string.search_filter_unread),
                        selectedStatus = selectedStatus,
                        onSelect = { selectedStatusName = it.name },
                    )
                    SearchStatusChip(
                        status = SearchReadingStatus.FINISHED,
                        label = stringResource(UiR.string.search_filter_finished),
                        selectedStatus = selectedStatus,
                        onSelect = { selectedStatusName = it.name },
                    )
                    availableFormats.forEach { fmt ->
                        val isSelected = selectedFormat == fmt
                        SearchFilterChip(
                            label = fmt.shortLabel(),
                            selected = isSelected,
                            onClick = {
                                selectedFormatName = if (isSelected) null else fmt.name
                            },
                        )
                    }
                    if (hasActiveFilters) {
                        Text(
                            text = stringResource(UiR.string.search_reset_filters),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier =
                                Modifier
                                    .clickable { resetFilters() }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                        )
                    }
                }

                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            if (!isSearching) {
                // Empty state: Recent Searches + Browse by Author
                if (recentSearches.isNotEmpty()) {
                    item(key = "recent_header") {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(UiR.string.search_recent_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = onClearRecentSearches) {
                                Text(
                                    text = stringResource(UiR.string.search_clear_all),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                    items(recentSearches, key = { "recent_$it" }) { recent ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        query = recent
                                        onRecordRecentSearch(recent)
                                    }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Lucide.Clock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = recent,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onRemoveRecentSearch(recent) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Lucide.X,
                                    contentDescription = stringResource(UiR.string.search_remove_recent_cd),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }

                if (allAuthors.isNotEmpty()) {
                    item(key = "authors_browse") {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.search_authors_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                allAuthors.take(MAX_BROWSE_AUTHORS).forEach { author ->
                                    SearchFilterChip(
                                        label = "${author.name} · ${author.bookCount}",
                                        selected = false,
                                        onClick = {
                                            selectedAuthor = author.name
                                            keyboardController?.hide()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Active query / filtered state
                val hasAnyResult =
                    matchingAuthors.isNotEmpty() || filteredBooks.isNotEmpty() || matchingNotes.isNotEmpty()

                if (!hasAnyResult) {
                    item(key = "empty_results") {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 32.dp, vertical = 56.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(28.dp),
                            )
                            Text(
                                text =
                                    stringResource(
                                        if (hasActiveFilters) {
                                            UiR.string.search_no_results_filtered
                                        } else {
                                            UiR.string.search_no_results_title
                                        },
                                    ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (hasActiveFilters) {
                                TextButton(onClick = { resetFilters() }) {
                                    Text(stringResource(UiR.string.search_reset_filters))
                                }
                            }
                        }
                    }
                } else {
                    if (matchingAuthors.isNotEmpty()) {
                        item(key = "matching_authors_header") {
                            SearchSectionHeader(text = stringResource(UiR.string.search_section_authors))
                        }
                        items(matchingAuthors, key = { "author_${it.name}" }) { author ->
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            submitQueryIfNeeded()
                                            selectedAuthor = author.name
                                            query = ""
                                            keyboardController?.hide()
                                        }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Lucide.User,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = highlightQueryMatch(author.name, trimmedQuery, MaterialTheme.colorScheme.primary),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = stringResource(UiR.string.search_books_count, author.bookCount),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (filteredBooks.isNotEmpty()) {
                        item(key = "books_header") {
                            SearchSectionHeader(
                                text = "${stringResource(UiR.string.search_section_books)} (${filteredBooks.size})",
                            )
                        }
                        items(filteredBooks, key = { "book_${it.id.value}" }) { book ->
                            val progress = (bookProgressMap[book.id.value] ?: 0.0).coerceIn(0.0, 1.0)
                            SearchBookResultRow(
                                book = book,
                                progress = progress,
                                query = trimmedQuery,
                                coverStyle = coverStyleFor(book.id.value),
                                onOpen = {
                                    submitQueryIfNeeded()
                                    keyboardController?.hide()
                                    onOpenBook(book)
                                },
                                onOpenDetail = {
                                    submitQueryIfNeeded()
                                    keyboardController?.hide()
                                    onOpenBookDetail(book)
                                },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                    }

                    if (matchingNotes.isNotEmpty()) {
                        item(key = "notes_header") {
                            SearchSectionHeader(
                                text = "${stringResource(UiR.string.search_section_notes)} (${matchingNotes.size})",
                            )
                        }
                        items(matchingNotes, key = { "note_${it.bookmark.id}" }) { item ->
                            SearchNoteResultRow(
                                item = item,
                                query = trimmedQuery,
                                onClick = {
                                    submitQueryIfNeeded()
                                    keyboardController?.hide()
                                    onOpenBookmark(item.bookmark)
                                },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 46.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun SearchStatusChip(
    status: SearchReadingStatus,
    label: String,
    selectedStatus: SearchReadingStatus,
    onSelect: (SearchReadingStatus) -> Unit,
) {
    val isSelected = selectedStatus == status
    SearchFilterChip(
        label = label,
        selected = isSelected,
        onClick = {
            onSelect(if (isSelected) SearchReadingStatus.ALL else status)
        },
    )
}

@Composable
private fun SearchFilterChip(
    label: String,
    selected: Boolean,
    showClear: Boolean = false,
    onClick: () -> Unit,
) {
    val bgColor =
        if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        }
    val contentColor =
        if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showClear) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchBookResultRow(
    book: Book,
    progress: Double,
    query: String,
    coverStyle: BookCoverStyle,
    onOpen: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val percent = (progress * 100).roundToInt()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCoverThumbnail(
            book = book,
            compact = true,
            cornerRadius = 6.dp,
            coverStyle = coverStyle,
            modifier = Modifier.width(44.dp).height(62.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = highlightQueryMatch(book.title, query, accent),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val authorText = book.author.trim()
            if (authorText.isNotEmpty()) {
                Text(
                    text = highlightQueryMatch(authorText, query, accent),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val meta =
                buildString {
                    append(book.format.shortLabel())
                    if (percent > 0) {
                        append(" · ")
                        append("$percent%")
                    }
                }
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            )
        }
        IconButton(onClick = onOpenDetail) {
            Icon(
                imageVector = Lucide.Info,
                contentDescription = stringResource(UiR.string.search_book_details_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SearchNoteResultRow(
    item: MatchedNoteItem,
    query: String,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val primarySnippet = item.noteText.ifBlank { item.bookmark.excerpt }.trim()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Lucide.Bookmark,
            contentDescription = null,
            tint = accent.copy(alpha = 0.85f),
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (primarySnippet.isNotEmpty()) {
                Text(
                    text = highlightQueryMatch(primarySnippet, query, accent),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.noteText.isNotBlank() && item.bookmark.excerpt.isNotBlank()) {
                Text(
                    text = highlightQueryMatch(item.bookmark.excerpt.trim(), query, accent),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val sourceLabel =
                buildString {
                    append(item.book.title)
                    if (item.displayChapter.isNotBlank()) {
                        append(" · ")
                        append(item.displayChapter)
                    }
                }
            Text(
                text = sourceLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun highlightQueryMatch(
    text: String,
    query: String,
    highlightColor: Color,
): AnnotatedString {
    if (query.isBlank()) return AnnotatedString(text)
    val start = text.indexOf(query, ignoreCase = true)
    if (start < 0) return AnnotatedString(text)
    val end = (start + query.length).coerceAtMost(text.length)
    return buildAnnotatedString {
        append(text)
        addStyle(
            SpanStyle(
                color = highlightColor,
                fontWeight = FontWeight.SemiBold,
            ),
            start,
            end,
        )
    }
}

private fun BookFormat.shortLabel(): String =
    when (this) {
        BookFormat.EPUB -> "EPUB"
        BookFormat.PDF -> "PDF"
        BookFormat.TXT -> "TXT"
        BookFormat.MARKDOWN -> "MD"
        BookFormat.MOBI -> "MOBI"
        BookFormat.AZW3 -> "AZW3"
        BookFormat.CBZ -> "CBZ"
    }

private const val MAX_BROWSE_AUTHORS = 16
private const val MAX_MATCHING_AUTHORS = 4
private const val MAX_MATCHING_NOTES = 25
