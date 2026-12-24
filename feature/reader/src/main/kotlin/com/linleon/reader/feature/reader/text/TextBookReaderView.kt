package com.linleon.reader.feature.reader.text

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TapZone
import com.linleon.reader.model.TapZoneResolver
import com.linleon.reader.model.TextAlignment
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Controller allowing parent TOC, bookmarks, scrubber, and volume keys to navigate TXT/Markdown books. */
class TextReaderNavigatorController {
    internal var jumpToLine: ((Int) -> Unit)? = null
    internal var jumpToProgression: ((Double) -> Unit)? = null
    internal var stepPage: ((Int) -> Unit)? = null

    fun goToLine(lineIndex: Int) {
        jumpToLine?.invoke(lineIndex)
    }

    fun goToProgression(progression: Double) {
        jumpToProgression?.invoke(progression.coerceIn(0.0, 1.0))
    }

    fun goForward() {
        stepPage?.invoke(1)
    }

    fun goBackward() {
        stepPage?.invoke(-1)
    }
}

/**
 * Renders plain-text and Markdown books with distinct headings (kept with the following paragraph),
 * inline Markdown formatting, typography settings, bookmarks, progress tracking, and text selection.
 */
@Composable
fun TextBookReaderView(
    analyzedBook: AnalyzedTextBook,
    format: BookFormat,
    settings: ReaderSettings,
    initialLocator: LocatorData?,
    controller: TextReaderNavigatorController,
    onLocatorChanged: (LocatorData) -> Unit,
    onToggleOverlay: () -> Unit,
    onBrightnessDelta: (Float) -> Unit,
    onSelectionLookup: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = remember(settings) { ReaderThemeResolver.resolve(settings) }
    val selectedCustomFont = remember(settings) { settings.customFonts.firstOrNull { it.id == settings.customFontId } }
    val fontFamily =
        remember(settings.fontFamily, selectedCustomFont) {
            SystemFontCatalog.resolveComposeFontFamily(settings.fontFamily, selectedCustomFont)
        }
    val groups = remember(analyzedBook.blocks) { groupHeadingWithFollowingBlock(analyzedBook.blocks) }
    val initialGroupIndex =
        remember(groups, initialLocator?.href, initialLocator?.totalProgression) {
            resolveInitialGroupIndex(groups, initialLocator)
        }
    val uriHandler = LocalUriHandler.current
    val baseFontSizeSp = BASE_FONT_SIZE_SP * settings.sanitizedFontSizeScale
    val baseWeight = FontWeight(settings.sanitizedFontWeight.coerceIn(100, 900))
    val bodyStyle =
        TextStyle(
            color = palette.textColor,
            fontFamily = fontFamily,
            fontSize = baseFontSizeSp.sp,
            fontWeight = baseWeight,
            lineHeight = (baseFontSizeSp * settings.sanitizedLineHeight).sp,
            letterSpacing = settings.sanitizedLetterSpacingEm.em,
            textAlign =
                when (settings.textAlignment) {
                    TextAlignment.START -> TextAlign.Start
                    TextAlignment.JUSTIFIED -> TextAlign.Justify
                    TextAlignment.CENTER -> TextAlign.Center
                    TextAlignment.END -> TextAlign.End
                },
        )
    val scope = rememberCoroutineScope()

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(palette.backgroundColor)
                .pointerInput(settings.readingMode) {
                    detectTapGestures { offset ->
                        val normalizedX = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        when (TapZoneResolver.resolve(normalizedX)) {
                            TapZone.PREVIOUS -> controller.goBackward()
                            TapZone.NEXT -> controller.goForward()
                            TapZone.CENTER_OVERLAY -> onToggleOverlay()
                        }
                    }
                },
    ) {
        if (settings.readingMode == ReadingMode.PAGINATED_HORIZONTAL) {
            val pages = remember(groups) { chunkGroupsIntoPages(groups) }
            val startPage =
                remember(pages, initialGroupIndex) {
                    resolvePageForGroupIndex(pages, initialGroupIndex)
                }
            val pagerState =
                rememberPagerState(
                    initialPage = startPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)),
                    pageCount = { pages.size.coerceAtLeast(1) },
                )

            LaunchedEffect(controller, pages) {
                controller.jumpToLine = { line ->
                    val targetPage =
                        pages
                            .indexOfFirst { page ->
                                page.any { grp -> grp.any { it.lineIndex >= line } }
                            }.coerceAtLeast(0)
                    scope.launch { pagerState.scrollToPage(targetPage) }
                }
                controller.jumpToProgression = { prog ->
                    val targetPage = ((prog * (pages.size - 1)).toInt()).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                    scope.launch { pagerState.scrollToPage(targetPage) }
                }
                controller.stepPage = { delta ->
                    val target = (pagerState.currentPage + delta).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                    scope.launch {
                        if (settings.animatePageTurns) {
                            pagerState.animateScrollToPage(target)
                        } else {
                            pagerState.scrollToPage(target)
                        }
                    }
                }
            }

            LaunchedEffect(pagerState, pages) {
                snapshotFlow { pagerState.currentPage }
                    .distinctUntilChanged()
                    .collect { pageIdx ->
                        val pageGroups = pages.getOrNull(pageIdx) ?: return@collect
                        val firstBlock = pageGroups.firstOrNull()?.firstOrNull() ?: return@collect
                        val totalProg =
                            if (pages.size <= 1) {
                                0.0
                            } else {
                                pageIdx.toDouble() / (pages.size - 1)
                            }
                        val headingTitle =
                            analyzedBook.headings
                                .lastOrNull { it.lineIndex <= firstBlock.lineIndex }
                                ?.text
                        onLocatorChanged(
                            LocatorData(
                                href = "line:${firstBlock.lineIndex}",
                                type = format.mimeType,
                                title = headingTitle,
                                progression = firstBlock.progression,
                                totalProgression = totalProg,
                                highlightText = extractExcerpt(firstBlock),
                            ),
                        )
                    }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            ) { pageIdx ->
                val pageGroups = pages.getOrNull(pageIdx).orEmpty()
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(
                                horizontal = settings.sanitizedHorizontalMarginDp.dp,
                                vertical = settings.sanitizedVerticalMarginDp.dp,
                            ),
                    verticalArrangement = Arrangement.spacedBy((settings.sanitizedParagraphSpacingEm * 14f).dp),
                ) {
                    for (group in pageGroups) {
                        SelectionContainer {
                            BlockGroupItem(
                                group = group,
                                format = format,
                                bodyStyle = bodyStyle,
                                accentColor = palette.textColor.copy(alpha = 0.72f),
                                codeBg = palette.textColor.copy(alpha = 0.08f),
                                baseFontSizeSp = baseFontSizeSp,
                                paragraphGapDp = (settings.sanitizedParagraphSpacingEm * 14f).coerceAtLeast(4f),
                                onOpenLink = { url -> runCatching { uriHandler.openUri(url) } },
                                onLookupWord = onSelectionLookup,
                            )
                        }
                    }
                }
            }
        } else {
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialGroupIndex)

            LaunchedEffect(controller, groups) {
                controller.jumpToLine = { line ->
                    val targetIdx =
                        groups
                            .indexOfFirst { grp -> grp.any { it.lineIndex >= line } }
                            .coerceAtLeast(0)
                    scope.launch { listState.scrollToItem(targetIdx) }
                }
                controller.jumpToProgression = { prog ->
                    val targetIdx = ((prog * (groups.size - 1)).toInt()).coerceIn(0, (groups.size - 1).coerceAtLeast(0))
                    scope.launch { listState.scrollToItem(targetIdx) }
                }
                controller.stepPage = { delta ->
                    val target = (listState.firstVisibleItemIndex + delta * 3).coerceIn(0, (groups.size - 1).coerceAtLeast(0))
                    scope.launch {
                        if (settings.animatePageTurns) {
                            listState.animateScrollToItem(target)
                        } else {
                            listState.scrollToItem(target)
                        }
                    }
                }
            }

            LaunchedEffect(listState, groups) {
                snapshotFlow { listState.firstVisibleItemIndex }
                    .distinctUntilChanged()
                    .collect { idx ->
                        val group = groups.getOrNull(idx) ?: return@collect
                        val firstBlock = group.firstOrNull() ?: return@collect
                        val totalProg =
                            if (groups.size <= 1) {
                                0.0
                            } else {
                                idx.toDouble() / (groups.size - 1)
                            }
                        val headingTitle =
                            analyzedBook.headings
                                .lastOrNull { it.lineIndex <= firstBlock.lineIndex }
                                ?.text
                        onLocatorChanged(
                            LocatorData(
                                href = "line:${firstBlock.lineIndex}",
                                type = format.mimeType,
                                title = headingTitle,
                                progression = firstBlock.progression,
                                totalProgression = totalProg,
                                highlightText = extractExcerpt(firstBlock),
                            ),
                        )
                    }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                contentPadding =
                    PaddingValues(
                        horizontal = settings.sanitizedHorizontalMarginDp.dp,
                        vertical = settings.sanitizedVerticalMarginDp.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy((settings.sanitizedParagraphSpacingEm * 14f).dp),
            ) {
                itemsIndexed(groups, key = { idx, grp -> "${idx}_${grp.first().index}" }) { _, group ->
                    SelectionContainer {
                        BlockGroupItem(
                            group = group,
                            format = format,
                            bodyStyle = bodyStyle,
                            accentColor = palette.textColor.copy(alpha = 0.72f),
                            codeBg = palette.textColor.copy(alpha = 0.08f),
                            baseFontSizeSp = baseFontSizeSp,
                            paragraphGapDp = (settings.sanitizedParagraphSpacingEm * 14f).coerceAtLeast(4f),
                            onOpenLink = { url -> runCatching { uriHandler.openUri(url) } },
                            onLookupWord = onSelectionLookup,
                        )
                    }
                }
            }
        }

        // Left-edge vertical drag strip for live brightness adjustment.
        Box(
            modifier =
                Modifier
                    .align(Alignment.CenterStart)
                    .width(BRIGHTNESS_STRIP_DP.dp)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { _, dragAmount ->
                            onBrightnessDelta(-dragAmount / BRIGHTNESS_DRAG_DIVISOR)
                        }
                    },
        )
    }
}

@Composable
private fun BlockGroupItem(
    group: List<TextBlock>,
    format: BookFormat,
    bodyStyle: TextStyle,
    accentColor: Color,
    codeBg: Color,
    baseFontSizeSp: Float,
    paragraphGapDp: Float,
    onOpenLink: (String) -> Unit,
    onLookupWord: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(paragraphGapDp.dp),
    ) {
        for (block in group) {
            when (block) {
                is TextBlock.Heading -> {
                    val scale =
                        when (block.level) {
                            1 -> 1.55f
                            2 -> 1.32f
                            3 -> 1.18f
                            else -> 1.08f
                        }
                    Text(
                        text = block.text,
                        style =
                            bodyStyle.copy(
                                fontSize = (baseFontSizeSp * scale).sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = (baseFontSizeSp * scale * 1.25f).sp,
                            ),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 2.dp),
                    )
                }
                is TextBlock.Paragraph -> {
                    val parsed =
                        remember(block.text, format) {
                            if (format == BookFormat.MARKDOWN) {
                                parseInlineMarkdown(block.text, accentColor)
                            } else {
                                ParsedInlineText(AnnotatedString(block.text), emptyList())
                            }
                        }
                    Text(
                        text = parsed.annotated,
                        style = bodyStyle,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = parsed.links.isNotEmpty()) {
                                    parsed.links.firstOrNull()?.let(onOpenLink)
                                },
                    )
                }
                is TextBlock.ListItem -> {
                    val parsed = remember(block.text) { parseInlineMarkdown(block.text, accentColor) }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(text = block.marker, style = bodyStyle)
                        Text(text = parsed.annotated, style = bodyStyle, modifier = Modifier.weight(1f))
                    }
                }
                is TextBlock.CodeBlock -> {
                    Surface(
                        color = codeBg,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = block.code,
                            style =
                                bodyStyle.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = (baseFontSizeSp * 0.88f).sp,
                                    textAlign = TextAlign.Start,
                                ),
                            modifier =
                                Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                        )
                    }
                }
                is TextBlock.BlockQuote -> {
                    Row(modifier = Modifier.fillMaxWidth().padding(start = 6.dp)) {
                        Box(
                            modifier =
                                Modifier
                                    .width(3.dp)
                                    .padding(end = 8.dp)
                                    .background(accentColor),
                        )
                        Text(
                            text = block.text,
                            style = bodyStyle.copy(fontStyle = FontStyle.Italic, color = accentColor),
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .padding(start = 10.dp),
                        )
                    }
                }
                is TextBlock.ThematicBreak -> {
                    HorizontalDivider(
                        color = accentColor.copy(alpha = 0.35f),
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

private data class ParsedInlineText(
    val annotated: AnnotatedString,
    val links: List<String>,
)

private fun parseInlineMarkdown(
    raw: String,
    linkColor: Color,
): ParsedInlineText {
    val links = mutableListOf<String>()
    val tokenRegex = Regex("""(\*\*([^*]+)\*\*|\*([^*]+)\*|_([^_]+)_|`([^`]+)`|\[([^\]]+)]\(([^)]+)\))""")
    val annotated =
        buildAnnotatedString {
            var cursor = 0
            for (match in tokenRegex.findAll(raw)) {
                if (match.range.first > cursor) {
                    append(raw.substring(cursor, match.range.first))
                }
                val start = length
                when {
                    match.groupValues[2].isNotEmpty() -> {
                        append(match.groupValues[2])
                        addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                    }
                    match.groupValues[3].isNotEmpty() -> {
                        append(match.groupValues[3])
                        addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                    }
                    match.groupValues[4].isNotEmpty() -> {
                        append(match.groupValues[4])
                        addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                    }
                    match.groupValues[5].isNotEmpty() -> {
                        append(match.groupValues[5])
                        addStyle(SpanStyle(fontFamily = FontFamily.Monospace), start, length)
                    }
                    match.groupValues[6].isNotEmpty() -> {
                        val url = match.groupValues[7]
                        links += url
                        append(match.groupValues[6])
                        addStyle(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                            ),
                            start,
                            length,
                        )
                    }
                }
                cursor = match.range.last + 1
            }
            if (cursor < raw.length) {
                append(raw.substring(cursor))
            }
        }
    return ParsedInlineText(annotated, links)
}

/** Keeps each heading grouped with its immediately following paragraph whenever possible. */
internal fun groupHeadingWithFollowingBlock(blocks: List<TextBlock>): List<List<TextBlock>> {
    val groups = mutableListOf<List<TextBlock>>()
    var i = 0
    while (i < blocks.size) {
        val current = blocks[i]
        val next = blocks.getOrNull(i + 1)
        if (current is TextBlock.Heading && next != null && next !is TextBlock.Heading) {
            groups += listOf(current, next)
            i += 2
        } else {
            groups += listOf(current)
            i += 1
        }
    }
    return groups
}

private fun chunkGroupsIntoPages(
    groups: List<List<TextBlock>>,
    maxCharsPerPage: Int = MAX_CHARS_PER_PAGE,
): List<List<List<TextBlock>>> {
    if (groups.isEmpty()) return listOf(emptyList())
    val pages = mutableListOf<List<List<TextBlock>>>()
    val currentPage = mutableListOf<List<TextBlock>>()
    var chars = 0
    for (group in groups) {
        val groupChars =
            group.sumOf { block ->
                val rawLen =
                    when (block) {
                        is TextBlock.Heading -> block.text.length + 40
                        is TextBlock.Paragraph -> block.text.length + 28
                        is TextBlock.ListItem -> block.text.length + 24
                        is TextBlock.CodeBlock -> block.code.length + 60
                        is TextBlock.BlockQuote -> block.text.length + 24
                        is TextBlock.ThematicBreak -> 30
                    }
                // Count CJK characters wider visually so paginated pages stay balanced and fill the screen.
                val textSample =
                    when (block) {
                        is TextBlock.Heading -> block.text
                        is TextBlock.Paragraph -> block.text
                        is TextBlock.ListItem -> block.text
                        is TextBlock.CodeBlock -> block.code
                        is TextBlock.BlockQuote -> block.text
                        is TextBlock.ThematicBreak -> ""
                    }
                val cjkBonus = textSample.count { it.code in 0x2E80..0x9FFF }
                rawLen + cjkBonus
            }
        if (currentPage.isNotEmpty() && chars + groupChars > maxCharsPerPage) {
            pages += currentPage.toList()
            currentPage.clear()
            chars = 0
        }
        currentPage += group
        chars += groupChars
    }
    if (currentPage.isNotEmpty()) pages += currentPage.toList()
    return pages
}

private fun resolveInitialGroupIndex(
    groups: List<List<TextBlock>>,
    locator: LocatorData?,
): Int {
    if (groups.isEmpty() || locator == null) return 0
    if (locator.href.startsWith("line:")) {
        val line = locator.href.removePrefix("line:").toIntOrNull()
        if (line != null) {
            val found = groups.indexOfFirst { grp -> grp.any { it.lineIndex >= line } }
            if (found >= 0) return found
        }
    }
    val prog = locator.totalProgression ?: locator.progression ?: 0.0
    return (prog * (groups.size - 1)).toInt().coerceIn(0, groups.lastIndex)
}

private fun resolvePageForGroupIndex(
    pages: List<List<List<TextBlock>>>,
    groupIndex: Int,
): Int {
    var count = 0
    for ((pageIdx, page) in pages.withIndex()) {
        if (groupIndex < count + page.size) return pageIdx
        count += page.size
    }
    return 0
}

private fun extractExcerpt(block: TextBlock): String =
    when (block) {
        is TextBlock.Heading -> block.text
        is TextBlock.Paragraph -> block.text
        is TextBlock.ListItem -> block.text
        is TextBlock.BlockQuote -> block.text
        is TextBlock.CodeBlock -> block.code
        is TextBlock.ThematicBreak -> ""
    }.take(MAX_EXCERPT_LEN)

private const val BASE_FONT_SIZE_SP = 17f
private const val MAX_CHARS_PER_PAGE = 960
private const val MAX_EXCERPT_LEN = 80
private const val BRIGHTNESS_STRIP_DP = 28
private const val BRIGHTNESS_DRAG_DIVISOR = 600f
