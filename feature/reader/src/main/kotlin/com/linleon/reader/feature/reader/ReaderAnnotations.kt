package com.linleon.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Highlighter
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Underline
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalSheet
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkNoteCodec
import com.linleon.reader.model.BookmarkNoteKind
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBookSearchHit
import org.json.JSONObject
import com.linleon.reader.core.ui.R as UiR

internal fun LocatorData.hrefWithSection(): String {
    if ('#' in href) return href
    return savedSectionFragment()?.let { "$href#$it" } ?: href
}

private fun LocatorData.savedSectionFragment(): String? {
    val json = rawJson?.takeIf { "\"fragments\"" in it } ?: return null
    return runCatching {
        JSONObject(json).optJSONObject("locations")?.optJSONArray("fragments")?.opt(0) as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }
}

/** Distinguishes page bookmarks from inline highlights, underlines, and notes in the bookmarks table. */
enum class AnnotationKind(
    val label: String,
    val labelResId: Int,
) {
    BOOKMARK("Bookmark", UiR.string.annotation_bookmark),
    HIGHLIGHT("Highlight", UiR.string.annotation_highlight),
    UNDERLINE("Underline", UiR.string.annotation_underline),
    HIGHLIGHT_UNDERLINE("Highlight & underline", UiR.string.annotation_highlight_underline),
    NOTE("Note", UiR.string.annotation_note),
    ;

    val isHighlighted: Boolean
        get() = this == HIGHLIGHT || this == HIGHLIGHT_UNDERLINE

    val isUnderlined: Boolean
        get() = this == UNDERLINE || this == HIGHLIGHT_UNDERLINE

    fun toModelKind(): BookmarkNoteKind =
        when (this) {
            BOOKMARK -> BookmarkNoteKind.BOOKMARK
            HIGHLIGHT -> BookmarkNoteKind.HIGHLIGHT
            UNDERLINE -> BookmarkNoteKind.UNDERLINE
            HIGHLIGHT_UNDERLINE -> BookmarkNoteKind.HIGHLIGHT_UNDERLINE
            NOTE -> BookmarkNoteKind.NOTE
        }

    @Composable
    fun localizedLabel(): String = stringResource(labelResId)

    companion object {
        fun fromFlags(
            highlighted: Boolean,
            underlined: Boolean,
        ): AnnotationKind = fromModelKind(BookmarkNoteCodec.kindFromFlags(highlighted, underlined))

        fun fromModelKind(kind: BookmarkNoteKind): AnnotationKind =
            when (kind) {
                BookmarkNoteKind.BOOKMARK -> BOOKMARK
                BookmarkNoteKind.HIGHLIGHT -> HIGHLIGHT
                BookmarkNoteKind.UNDERLINE -> UNDERLINE
                BookmarkNoteKind.HIGHLIGHT_UNDERLINE -> HIGHLIGHT_UNDERLINE
                BookmarkNoteKind.NOTE -> NOTE
            }
    }
}

/** Reader-side wrapper delegating to pure-Kotlin [BookmarkNoteCodec]. */
object BookmarkAnnotationCodec {
    fun kindOf(bookmark: Bookmark): AnnotationKind = AnnotationKind.fromModelKind(BookmarkNoteCodec.kindOf(bookmark))

    fun isPageBookmark(bookmark: Bookmark): Boolean = BookmarkNoteCodec.isPageBookmark(bookmark)

    fun displayChapter(bookmark: Bookmark): String = BookmarkNoteCodec.displayChapter(bookmark)

    fun noteOf(bookmark: Bookmark): String = BookmarkNoteCodec.noteOf(bookmark)

    fun encodeChapterTitle(
        kind: AnnotationKind,
        chapterTitle: String,
        noteText: String = "",
    ): String = BookmarkNoteCodec.encodeChapterTitle(kind.toModelKind(), chapterTitle, noteText)
}

/** Draft payload driving [NoteEditorBottomSheet] for both creating and editing notes. */
data class NoteEditorDraft(
    val selectedText: String,
    val lineIndex: Int,
    val initialKind: AnnotationKind = AnnotationKind.HIGHLIGHT,
    val initialNote: String = "",
    val editingBookmark: Bookmark? = null,
)

/** Single inline annotation (highlight, underline, or note) bound to a specific text snippet and line. */
data class TextInlineAnnotation(
    val bookmarkId: String,
    val kind: AnnotationKind,
    val lineIndex: Int,
    val text: String,
    val note: String = "",
)

/** Bottom sheet drawer for toggling Highlight / Underline independently and saving a note on selected text. */
@Composable
internal fun NoteEditorBottomSheet(
    draft: NoteEditorDraft,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onSave: (kind: AnnotationKind, noteText: String) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var isHighlighted by remember(draft) { mutableStateOf(draft.initialKind.isHighlighted) }
    var isUnderlined by remember(draft) { mutableStateOf(draft.initialKind.isUnderlined) }
    var noteText by remember(draft) { mutableStateOf(draft.initialNote) }

    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    QuietModalSheet(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = sheetShape,
        showDragHandle = false,
    ) {
        val chrome = chrome.adaptedForQuietGlass()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 18.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (draft.selectedText.isNotBlank()) {
                val highlightBg = if (chrome.isDark) Color(0x4AD6A84A) else Color(0x55F2C94C)
                val previewText =
                    remember(draft.selectedText, isHighlighted, isUnderlined, highlightBg) {
                        buildAnnotatedString {
                            append(draft.selectedText)
                            if (isHighlighted || isUnderlined) {
                                addStyle(
                                    SpanStyle(
                                        background = if (isHighlighted) highlightBg else Color.Unspecified,
                                        textDecoration = if (isUnderlined) TextDecoration.Underline else null,
                                    ),
                                    start = 0,
                                    end = draft.selectedText.length,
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
                NoteStyleToggleChip(
                    label = stringResource(UiR.string.annotation_highlight),
                    icon = Lucide.Highlighter,
                    selected = isHighlighted,
                    chrome = chrome,
                    onClick = { isHighlighted = !isHighlighted },
                    modifier = Modifier.weight(1f),
                )
                NoteStyleToggleChip(
                    label = stringResource(UiR.string.annotation_underline),
                    icon = Lucide.Underline,
                    selected = isUnderlined,
                    chrome = chrome,
                    onClick = { isUnderlined = !isUnderlined },
                    modifier = Modifier.weight(1f),
                )
            }

            QuietTextInput(
                value = noteText,
                onValueChange = { noteText = it },
                placeholder = stringResource(UiR.string.notes_input_placeholder),
                singleLine = false,
                minLines = 3,
                maxLines = 7,
                chrome = chrome,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            Lucide.Trash2,
                            contentDescription = stringResource(UiR.string.annotation_remove),
                            tint = chrome.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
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
                        val kind = AnnotationKind.fromFlags(isHighlighted, isUnderlined)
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
private fun NoteStyleToggleChip(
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
                .background(if (selected) chrome.accentSoft else chrome.groupBg)
                .clickable(onClick = onClick)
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

/** Search hit returned by in-book search (whole-book TXT, Markdown, EPUB, PDF, or TOC fallback). */
data class TextSearchMatch(
    val lineIndex: Int,
    val snippet: String,
    val chapterTitle: String,
    val progression: Double,
    val locatorJson: String? = null,
    val tocHref: String? = null,
    val matchStart: Int = -1,
    val matchEnd: Int = -1,
    val charOffsetInLine: Int = 0,
    val sectionHeading: String = "",
)

internal fun TextBookSearchHit.toSearchMatch(): TextSearchMatch =
    TextSearchMatch(
        lineIndex = lineIndex,
        snippet = snippet,
        chapterTitle = chapterTitle,
        progression = progression,
        matchStart = matchStartInSnippet,
        matchEnd = matchEndInSnippet,
        charOffsetInLine = charOffsetInLine,
    )

internal fun com.linleon.reader.feature.reader.ir.IrSearchHit.toSearchMatch(
    tocTitle: String? = null,
    bookTitle: String? = null,
): TextSearchMatch {
    val (chapter, section) =
        com.linleon.reader.feature.reader.ir.resolveIrSearchChapterAndSection(
            rawChapterTitle = chapterTitle,
            rawSectionHeading = sectionHeading,
            tocTitle = tocTitle,
            bookTitle = bookTitle,
        )
    return TextSearchMatch(
        lineIndex = lineIndex,
        snippet = snippet,
        chapterTitle = chapter,
        progression = progression,
        matchStart = matchStartInSnippet,
        matchEnd = matchEndInSnippet,
        charOffsetInLine = charOffsetInLine,
        sectionHeading = section,
    )
}

/** Reading position captured before the user jumps to a search result. */
data class SearchReturnAnchor(
    val locator: LocatorData,
    val chapterTitle: String,
    val progression: Double,
)

/**
 * Tracks the pre-search reading origin so the user can always jump back to where they were
 * before searching — even after jumping between multiple hits or changing the search query.
 */
data class SearchReturnState(
    val anchor: SearchReturnAnchor? = null,
    val hasJumpedFromSearch: Boolean = false,
) {
    val canReturn: Boolean
        get() = anchor != null && hasJumpedFromSearch

    /** Captures the pre-search origin only if one is not already anchored. */
    fun captureOriginIfAbsent(
        locator: LocatorData?,
        chapterTitle: String,
        progression: Double,
    ): SearchReturnState {
        if (anchor != null || locator == null) return this
        return copy(
            anchor =
                SearchReturnAnchor(
                    locator = locator,
                    chapterTitle = chapterTitle,
                    progression = progression.coerceIn(0.0, 1.0),
                ),
        )
    }

    /** Marks that the user jumped to a search result, preserving the first pre-search origin. */
    fun onSearchJump(
        currentLocator: LocatorData?,
        currentChapterTitle: String,
        currentProgression: Double,
    ): SearchReturnState {
        val anchored = captureOriginIfAbsent(currentLocator, currentChapterTitle, currentProgression)
        return if (anchored.anchor != null) {
            anchored.copy(hasJumpedFromSearch = true)
        } else {
            anchored
        }
    }

    /** Clears an un-jumped origin when closing search, but keeps it if the user jumped. */
    fun onSearchClosed(): SearchReturnState = if (hasJumpedFromSearch) this else SearchReturnState()

    /** Clears the return anchor after jumping back or dismissing the pill. */
    fun clear(): SearchReturnState = SearchReturnState()
}

/** Distinguishes the source of a saved jump-back reading position. */
enum class JumpOriginKind {
    GENERAL,
    SEARCH,
}

/** A reading position saved before a non-linear jump (footnote, link, TOC, bookmark, search, or scrub). */
data class JumpHistoryEntry(
    val locator: LocatorData,
    val chapterTitle: String,
    val progression: Double,
    val pageNumber: Int? = null,
    val kind: JumpOriginKind = JumpOriginKind.GENERAL,
)

/**
 * Bounded stack of pre-jump reading positions so the user can step back to where they were
 * before following footnotes, internal links, TOC chapters, bookmarks, search matches, or scrubbing.
 */
data class JumpHistoryState(
    val entries: List<JumpHistoryEntry> = emptyList(),
) {
    val canGoBack: Boolean
        get() = entries.isNotEmpty()

    val latest: JumpHistoryEntry?
        get() = entries.lastOrNull()

    val depth: Int
        get() = entries.size

    fun push(
        locator: LocatorData?,
        chapterTitle: String,
        progression: Double,
        pageNumber: Int? = null,
        kind: JumpOriginKind = JumpOriginKind.GENERAL,
        maxEntries: Int = MAX_ENTRIES,
    ): JumpHistoryState {
        if (locator == null) return this
        val clampedProgression = progression.coerceIn(0.0, 1.0)
        val top = entries.lastOrNull()
        if (
            top != null &&
            top.locator.href == locator.href &&
            top.locator.position == locator.position &&
            kotlin.math.abs(top.progression - clampedProgression) < DEDUP_PROGRESSION_EPSILON
        ) {
            if (top.kind == JumpOriginKind.GENERAL && kind == JumpOriginKind.SEARCH) {
                val upgraded = top.copy(kind = JumpOriginKind.SEARCH, pageNumber = pageNumber ?: top.pageNumber)
                return copy(entries = entries.dropLast(1) + upgraded)
            }
            return this
        }
        val next =
            entries +
                JumpHistoryEntry(
                    locator = locator,
                    chapterTitle = chapterTitle,
                    progression = clampedProgression,
                    pageNumber = pageNumber,
                    kind = kind,
                )
        return copy(entries = next.takeLast(maxEntries))
    }

    fun pop(): Pair<JumpHistoryEntry?, JumpHistoryState> {
        val last = entries.lastOrNull() ?: return null to this
        return last to copy(entries = entries.dropLast(1))
    }

    /** Returns the entry at [index] and drops it along with any newer entries stacked above it. */
    fun popThrough(index: Int): Pair<JumpHistoryEntry?, JumpHistoryState> {
        val target = entries.getOrNull(index) ?: return null to this
        return target to copy(entries = entries.take(index))
    }

    /** Removes only the entry at [index], preserving older and newer entries. */
    fun removeAt(index: Int): JumpHistoryState {
        if (index !in entries.indices) return this
        return copy(entries = entries.filterIndexed { i, _ -> i != index })
    }

    fun clear(): JumpHistoryState = JumpHistoryState()

    companion object {
        const val MAX_ENTRIES = 10
        private const val DEDUP_PROGRESSION_EPSILON = 0.002
    }
}

object ReaderTextSearch {
    const val DEFAULT_MAX_RESULTS = 200
    private const val SNIPPET_RADIUS = 36

    /** CJK / non-ASCII queries are meaningful at 1 character; pure Latin/ASCII requires 2+. */
    fun isQueryReady(query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return false
        return needle.length >= 2 || needle.any { it.code > 0x7F }
    }

    fun search(
        analyzedBook: AnalyzedTextBook,
        query: String,
        totalLines: Int? = null,
        maxResults: Int = DEFAULT_MAX_RESULTS,
        isCancelled: () -> Boolean = { false },
    ): List<TextSearchMatch> {
        val needle = query.trim()
        if (!isQueryReady(needle) || maxResults <= 0 || isCancelled()) return emptyList()
        val matches = mutableListOf<TextSearchMatch>()
        val denom = (totalLines ?: analyzedBook.blocks.lastOrNull()?.lineIndex ?: 1).coerceAtLeast(1)

        var previousLine: Int? = null
        var nextOffset = 0
        var previousText = ""
        var unmatchedStart = 0
        for (block in analyzedBook.blocks) {
            if (isCancelled()) return emptyList()
            val text = blockPlainText(block)
            val sameLine = block.lineIndex == previousLine
            val offset = (block as? TextBlock.Paragraph)?.lineOffset ?: if (sameLine) nextOffset else 0
            // Only an unmatched suffix shorter than the query can span a display split.
            val raw =
                if (sameLine && offset == nextOffset && block is TextBlock.Paragraph && previousText.isNotEmpty()) {
                    var start = maxOf(unmatchedStart, previousText.length - (needle.length - 1))
                    if (start < previousText.length && previousText[start].isLowSurrogate()) start++
                    previousText.substring(start) + text
                } else {
                    text
                }
            previousLine = block.lineIndex
            nextOffset = offset + text.length
            val blockOffset = nextOffset - raw.length
            previousText = if (block is TextBlock.Paragraph) raw else ""
            unmatchedStart = 0
            if (raw.isEmpty()) continue
            var searchFrom = 0
            while (matches.size < maxResults) {
                val idx = raw.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
                if (isCancelled()) return emptyList()
                if (idx < 0) break
                var start = (idx - SNIPPET_RADIUS).coerceAtLeast(0)
                var end = (idx + needle.length + SNIPPET_RADIUS).coerceAtMost(raw.length)
                if (start > 0 && raw[start].isLowSurrogate()) start--
                if (end < raw.length && raw[end].isLowSurrogate()) end++
                val prefix = if (start > 0) "…" else ""
                val suffix = if (end < raw.length) "…" else ""
                val rawSlice = raw.substring(start, end).replace('\n', ' ')
                val leadingTrim = rawSlice.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                val body = rawSlice.trim()
                val snippet = prefix + body + suffix
                val matchStart = (prefix.length + (idx - start) - leadingTrim).coerceIn(0, snippet.length)
                val matchEnd = (matchStart + needle.length).coerceIn(matchStart, snippet.length)
                val chapter =
                    analyzedBook.headings
                        .lastOrNull { it.lineIndex <= block.lineIndex }
                        ?.text
                        .orEmpty()
                val prog = (block.lineIndex.toDouble() / denom).coerceIn(0.0, 1.0)
                matches +=
                    TextSearchMatch(
                        lineIndex = block.lineIndex,
                        snippet = snippet,
                        chapterTitle = chapter,
                        progression = prog,
                        charOffsetInLine = blockOffset + idx,
                        matchStart = matchStart,
                        matchEnd = matchEnd,
                    )
                searchFrom = idx + needle.length.coerceAtLeast(1)
            }
            if (matches.size >= maxResults) break
            unmatchedStart = searchFrom
        }
        return matches
    }

    fun blockPlainText(block: TextBlock): String =
        when (block) {
            is TextBlock.Heading -> block.text
            is TextBlock.Paragraph -> block.text
            is TextBlock.ListItem -> block.text
            is TextBlock.BlockQuote -> block.text
            is TextBlock.CodeBlock -> block.code
            is TextBlock.Image -> block.caption.ifBlank { block.alt }
            is TextBlock.Table -> block.rows.joinToString("\n") { it.joinToString(" | ") }
            is TextBlock.Svg -> block.alt
            is TextBlock.Math -> block.source
            is TextBlock.ThematicBreak, is TextBlock.PageBreak -> ""
        }
}

/**
 * Long-press selection dialog for TXT/Markdown paragraphs:
 * lets the reader select a word, sentence, or whole block, then Define, Highlight, or Underline it.
 */
@Composable
internal fun TextSelectionActionDialog(
    blockText: String,
    existingAnnotations: List<TextInlineAnnotation>,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onDefine: (String) -> Unit,
    onHighlight: (String) -> Unit,
    onUnderline: (String) -> Unit,
    onDeleteAnnotation: (String) -> Unit,
) {
    val cleanText = remember(blockText) { blockText.trim() }
    val sentences =
        remember(cleanText) {
            cleanText
                .split(Regex("(?<=[.!?。！？])\\s*"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(8)
        }
    var fieldValue by remember(cleanText) {
        mutableStateOf(
            TextFieldValue(
                text = cleanText,
                selection = TextRange(0, cleanText.length),
            ),
        )
    }
    val activeSelection =
        remember(fieldValue) {
            val start = minOf(fieldValue.selection.start, fieldValue.selection.end).coerceIn(0, fieldValue.text.length)
            val end = maxOf(fieldValue.selection.start, fieldValue.selection.end).coerceIn(0, fieldValue.text.length)
            if (end > start) {
                fieldValue.text.substring(start, end).trim()
            } else {
                fieldValue.text.trim()
            }
        }

    QuietAlertDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        title = {
            Text(stringResource(UiR.string.annotation_selection), color = chrome.ink)
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuietTextInput(
                    value = fieldValue,
                    onValueChange = { next ->
                        // Keep text read-only while letting the user drag selection handles freely.
                        fieldValue =
                            TextFieldValue(
                                text = cleanText,
                                selection =
                                    TextRange(
                                        next.selection.start.coerceIn(0, cleanText.length),
                                        next.selection.end.coerceIn(0, cleanText.length),
                                    ),
                            )
                    },
                    label = stringResource(UiR.string.annotation_drag_hint),
                    singleLine = false,
                    maxLines = 5,
                    chrome = chrome,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (sentences.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        sentences.forEachIndexed { idx, sentence ->
                            val start = cleanText.indexOf(sentence).coerceAtLeast(0)
                            val end = (start + sentence.length).coerceAtMost(cleanText.length)
                            val selected = fieldValue.selection.start == start && fieldValue.selection.end == end
                            Box(
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (selected) chrome.accentSoft else chrome.groupBg)
                                        .clickable {
                                            fieldValue = TextFieldValue(cleanText, TextRange(start, end))
                                        }.padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.annotation_sentence_n, idx + 1),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) chrome.accent else chrome.ink,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                        Box(
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(chrome.groupBg)
                                    .clickable {
                                        fieldValue = TextFieldValue(cleanText, TextRange(0, cleanText.length))
                                    }.padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.label_all),
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.ink,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onDefine(activeSelection) },
                        enabled = activeSelection.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Lucide.Languages, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    OutlinedButton(
                        onClick = { onHighlight(activeSelection) },
                        enabled = activeSelection.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Lucide.Highlighter, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    OutlinedButton(
                        onClick = { onUnderline(activeSelection) },
                        enabled = activeSelection.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Lucide.Underline, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    Text(
                        stringResource(UiR.string.annotation_define),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                    Text(
                        stringResource(UiR.string.annotation_highlight),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                    Text(
                        stringResource(UiR.string.annotation_underline),
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                    )
                }
                if (existingAnnotations.isNotEmpty()) {
                    Text(
                        text = stringResource(UiR.string.annotation_saved_paragraph),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.inkMuted,
                    )
                    existingAnnotations.take(4).forEach { ann ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(chrome.groupBg)
                                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${ann.kind.localizedLabel()}: ${ann.text}",
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onDeleteAnnotation(ann.bookmarkId) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    Lucide.Trash2,
                                    contentDescription = stringResource(UiR.string.annotation_remove),
                                    tint = chrome.inkMuted,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.action_close), color = chrome.accent)
            }
        },
    )
}
