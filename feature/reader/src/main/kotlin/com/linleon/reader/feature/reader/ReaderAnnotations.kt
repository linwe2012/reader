package com.linleon.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Highlighter
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Underline
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.TextBlock
import com.linleon.reader.core.ui.R as UiR

/** Distinguishes page bookmarks from inline text highlights and underlines stored in the bookmarks table. */
enum class AnnotationKind(
    val label: String,
    val labelResId: Int,
) {
    BOOKMARK("Bookmark", UiR.string.annotation_bookmark),
    HIGHLIGHT("Highlight", UiR.string.annotation_highlight),
    UNDERLINE("Underline", UiR.string.annotation_underline),
    ;

    @Composable
    fun localizedLabel(): String = stringResource(labelResId)
}

/** Deterministic metadata codec reusing the existing `bookmarks` table (zero DB migration required). */
object BookmarkAnnotationCodec {
    private const val HIGHLIGHT_PREFIX = "[highlight] "
    private const val UNDERLINE_PREFIX = "[underline] "

    fun kindOf(bookmark: Bookmark): AnnotationKind =
        when {
            bookmark.chapterTitle.startsWith(HIGHLIGHT_PREFIX) -> AnnotationKind.HIGHLIGHT
            bookmark.chapterTitle.startsWith(UNDERLINE_PREFIX) -> AnnotationKind.UNDERLINE
            else -> AnnotationKind.BOOKMARK
        }

    fun isPageBookmark(bookmark: Bookmark): Boolean = kindOf(bookmark) == AnnotationKind.BOOKMARK

    fun displayChapter(bookmark: Bookmark): String =
        bookmark.chapterTitle
            .removePrefix(HIGHLIGHT_PREFIX)
            .removePrefix(UNDERLINE_PREFIX)

    fun encodeChapterTitle(
        kind: AnnotationKind,
        chapterTitle: String,
    ): String {
        val clean =
            chapterTitle
                .removePrefix(HIGHLIGHT_PREFIX)
                .removePrefix(UNDERLINE_PREFIX)
        return when (kind) {
            AnnotationKind.BOOKMARK -> clean
            AnnotationKind.HIGHLIGHT -> HIGHLIGHT_PREFIX + clean
            AnnotationKind.UNDERLINE -> UNDERLINE_PREFIX + clean
        }
    }
}

/** Single inline annotation (highlight or underline) bound to a specific text snippet and line. */
data class TextInlineAnnotation(
    val bookmarkId: String,
    val kind: AnnotationKind,
    val lineIndex: Int,
    val text: String,
)

/** Search hit returned by [ReaderTextSearch]. */
data class TextSearchMatch(
    val lineIndex: Int,
    val snippet: String,
    val chapterTitle: String,
    val progression: Double,
)

object ReaderTextSearch {
    private const val MAX_RESULTS = 80
    private const val SNIPPET_RADIUS = 36

    fun search(
        analyzedBook: AnalyzedTextBook,
        query: String,
        totalLines: Int? = null,
    ): List<TextSearchMatch> {
        val needle = query.trim()
        if (needle.length < 2) return emptyList()
        val matches = mutableListOf<TextSearchMatch>()
        val denom = (totalLines ?: analyzedBook.blocks.lastOrNull()?.lineIndex ?: 1).coerceAtLeast(1)

        for (block in analyzedBook.blocks) {
            val raw = blockPlainText(block)
            if (raw.isEmpty()) continue
            var searchFrom = 0
            while (matches.size < MAX_RESULTS) {
                val idx = raw.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
                if (idx < 0) break
                val start = (idx - SNIPPET_RADIUS).coerceAtLeast(0)
                val end = (idx + needle.length + SNIPPET_RADIUS).coerceAtMost(raw.length)
                val prefix = if (start > 0) "…" else ""
                val suffix = if (end < raw.length) "…" else ""
                val snippet = prefix + raw.substring(start, end).replace('\n', ' ').trim() + suffix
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
                    )
                searchFrom = idx + needle.length.coerceAtLeast(1)
            }
            if (matches.size >= MAX_RESULTS) break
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
            is TextBlock.ThematicBreak -> ""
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

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = chrome.surface,
        title = { Text(stringResource(UiR.string.annotation_selection), color = chrome.ink) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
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
                    label = { Text(stringResource(UiR.string.annotation_drag_hint), color = chrome.inkMuted) },
                    maxLines = 5,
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
                    Text(stringResource(UiR.string.annotation_define), style = MaterialTheme.typography.labelSmall, color = chrome.inkMuted)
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
