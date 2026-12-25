package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.LibraryCardDisplayMode
import com.linleon.reader.model.LibraryCardFrameMode
import com.linleon.reader.model.ReaderSettings
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private data class PreviewBookItem(
    val title: String,
    val author: String,
    val formatLabel: String,
    val statusLabel: String,
    val progress: Float,
    val readTime: String,
    val coverTop: Color,
    val coverBottom: Color,
)

/**
 * Layer-2 Library & Navigation settings page with a live bookshelf preview,
 * library display controls (Grid/List, Display mode, Custom fields, Card frame),
 * and home bottom-bar configuration.
 */
@Composable
fun LibrarySettingsScreen(
    settings: ReaderSettings,
    books: List<Book>,
    bookProgressMap: Map<String, Double>,
    onBack: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    var editingList by remember { mutableStateOf(false) }
    val activeDisplayMode = settings.effectiveLibraryDisplayMode(isList = editingList)
    val activeItems = settings.effectiveLibraryItems(isList = editingList)
    val activeFrameMode = settings.effectiveLibraryFrameMode(isList = editingList)

    val viewLabel =
        if (editingList) {
            stringResource(UiR.string.settings_library_list)
        } else {
            stringResource(UiR.string.settings_library_grid)
        }
    val displayLabel =
        when (activeDisplayMode) {
            LibraryCardDisplayMode.CUSTOM -> stringResource(UiR.string.settings_library_display_custom)
            LibraryCardDisplayMode.TITLE_ONLY -> stringResource(UiR.string.settings_library_display_title_only)
            LibraryCardDisplayMode.COVER_ONLY -> stringResource(UiR.string.settings_library_display_cover_only)
        }
    val frameLabel =
        when (activeFrameMode) {
            LibraryCardFrameMode.AUTO -> stringResource(UiR.string.settings_library_frame_auto)
            LibraryCardFrameMode.FRAMELESS -> stringResource(UiR.string.settings_library_frame_frameless)
            LibraryCardFrameMode.CARD -> stringResource(UiR.string.settings_library_frame_card)
        }

    val localStatusLabel = stringResource(UiR.string.source_state_local)
    val sample1Title = stringResource(UiR.string.library_preview_sample_1_title)
    val sample1Author = stringResource(UiR.string.library_preview_sample_1_author)
    val sample2Title = stringResource(UiR.string.library_preview_sample_2_title)
    val sample2Author = stringResource(UiR.string.library_preview_sample_2_author)
    val sample3Title = stringResource(UiR.string.library_preview_sample_3_title)
    val sample3Author = stringResource(UiR.string.library_preview_sample_3_author)

    val previewBooks =
        remember(books, bookProgressMap, localStatusLabel, sample1Title, sample2Title, sample3Title) {
            val coverGradients =
                listOf(
                    Color(0xFF2B3544) to Color(0xFF1D2430),
                    Color(0xFF3A3027) to Color(0xFF251E18),
                    Color(0xFF28362F) to Color(0xFF1B2420),
                )
            val fallback =
                listOf(
                    PreviewBookItem(
                        title = sample1Title,
                        author = sample1Author,
                        formatLabel = "EPUB",
                        statusLabel = localStatusLabel,
                        progress = 0.68f,
                        readTime = "4h 12m",
                        coverTop = coverGradients[0].first,
                        coverBottom = coverGradients[0].second,
                    ),
                    PreviewBookItem(
                        title = sample2Title,
                        author = sample2Author,
                        formatLabel = "TXT",
                        statusLabel = localStatusLabel,
                        progress = 0.34f,
                        readTime = "1h 45m",
                        coverTop = coverGradients[1].first,
                        coverBottom = coverGradients[1].second,
                    ),
                    PreviewBookItem(
                        title = sample3Title,
                        author = sample3Author,
                        formatLabel = "EPUB",
                        statusLabel = localStatusLabel,
                        progress = 0.92f,
                        readTime = "55m",
                        coverTop = coverGradients[2].first,
                        coverBottom = coverGradients[2].second,
                    ),
                )
            val realItems =
                books.take(3).mapIndexed { idx, book ->
                    val grad = coverGradients[idx % coverGradients.size]
                    PreviewBookItem(
                        title = book.effectiveTitle,
                        author = book.effectiveAuthor.ifBlank { fallback[idx].author },
                        formatLabel = if (book.format == BookFormat.MARKDOWN) "MD" else book.format.name,
                        statusLabel = localStatusLabel,
                        progress = (bookProgressMap[book.id.value]?.toFloat() ?: fallback[idx].progress).coerceIn(0f, 1f),
                        readTime = book.formattedReadingTime ?: fallback[idx].readTime,
                        coverTop = grad.first,
                        coverBottom = grad.second,
                    )
                }
            if (realItems.size >= 3) {
                realItems
            } else {
                realItems + fallback.drop(realItems.size)
            }
        }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_library_and_nav),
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
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(UiR.string.library_settings_live_preview),
                        style = MaterialTheme.typography.labelLarge,
                        color = chrome.inkMuted,
                    )
                    Text(
                        text = "$viewLabel · $displayLabel · $frameLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LiveBookshelfPreview(
                    books = previewBooks,
                    isList = editingList,
                    displayMode = activeDisplayMode,
                    items = activeItems,
                    frameMode = activeFrameMode,
                    chrome = chrome,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.library_settings_display_section), chrome)
            QuietGroupCard(chrome = chrome) {
                Text(
                    text = stringResource(UiR.string.library_settings_view_mode),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.settings_library_grid),
                            stringResource(UiR.string.settings_library_list),
                        ),
                    selectedIndex = if (editingList) 1 else 0,
                    onSelect = { idx -> editingList = idx == 1 },
                    chrome = chrome,
                )
                if (editingList && settings.libraryListDisplayMode == null && settings.libraryListItems == null) {
                    Text(
                        text = stringResource(UiR.string.settings_library_list_matching_grid),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                QuietHairlineDivider(chrome)
                Text(
                    text = stringResource(UiR.string.settings_library_display),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                val displayModes =
                    listOf(
                        LibraryCardDisplayMode.CUSTOM,
                        LibraryCardDisplayMode.TITLE_ONLY,
                        LibraryCardDisplayMode.COVER_ONLY,
                    )
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.settings_library_display_custom),
                            stringResource(UiR.string.settings_library_display_title_only),
                            stringResource(UiR.string.settings_library_display_cover_only),
                        ),
                    selectedIndex = displayModes.indexOf(activeDisplayMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        val nextMode = displayModes[idx]
                        onUpdateSettings { current ->
                            if (editingList) {
                                current.copy(libraryListDisplayMode = nextMode)
                            } else {
                                current.copy(
                                    libraryCardDisplayMode = nextMode,
                                    libraryTitleOnly = nextMode == LibraryCardDisplayMode.TITLE_ONLY,
                                )
                            }
                        }
                    },
                    chrome = chrome,
                )
                if (activeDisplayMode == LibraryCardDisplayMode.CUSTOM) {
                    QuietHairlineDivider(chrome)
                    Text(
                        text = stringResource(UiR.string.settings_library_show_on_cards),
                        style = MaterialTheme.typography.titleSmall,
                        color = chrome.ink,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val cardOptions =
                            listOf(
                                "title" to stringResource(UiR.string.settings_library_item_title),
                                "author" to stringResource(UiR.string.settings_library_item_author),
                                "format" to stringResource(UiR.string.settings_library_item_format),
                                "status" to stringResource(UiR.string.settings_library_item_status),
                                "progress" to stringResource(UiR.string.settings_library_item_progress),
                                "read_time" to stringResource(UiR.string.settings_library_item_read_time),
                            )
                        for ((key, label) in cardOptions) {
                            val selected = key in activeItems
                            QuietSettingsPill(
                                label = label,
                                selected = selected,
                                chrome = chrome,
                                onClick = {
                                    onUpdateSettings { current ->
                                        val base = current.effectiveLibraryItems(isList = editingList)
                                        val next = if (key in base) base - key else base + key
                                        if (editingList) {
                                            current.copy(libraryListItems = next)
                                        } else {
                                            current.copy(
                                                libraryCardItems = next,
                                                showLibraryReadProgress = "progress" in next,
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                QuietHairlineDivider(chrome)
                Text(
                    text = stringResource(UiR.string.settings_library_card_frame),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                val frameModes =
                    listOf(
                        LibraryCardFrameMode.AUTO,
                        LibraryCardFrameMode.FRAMELESS,
                        LibraryCardFrameMode.CARD,
                    )
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.settings_library_frame_auto),
                            stringResource(UiR.string.settings_library_frame_frameless),
                            stringResource(UiR.string.settings_library_frame_card),
                        ),
                    selectedIndex = frameModes.indexOf(activeFrameMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        val nextFrame = frameModes[idx]
                        onUpdateSettings { current ->
                            if (editingList) {
                                current.copy(libraryListFrameMode = nextFrame)
                            } else {
                                current.copy(libraryCardFrameMode = nextFrame)
                            }
                        }
                    },
                    chrome = chrome,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.library_settings_home_nav_section), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_front_bottom_bar),
                    subtitle = stringResource(UiR.string.settings_front_bottom_bar_sub),
                    checked = settings.showLibraryBottomBar,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(showLibraryBottomBar = enabled) } },
                    chrome = chrome,
                )
                if (settings.showLibraryBottomBar) {
                    QuietHairlineDivider(chrome)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val barOptions =
                            listOf(
                                "collections" to stringResource(UiR.string.nav_collections),
                                "sources" to stringResource(UiR.string.nav_sources),
                                "toolbox" to stringResource(UiR.string.nav_toolbox),
                                "settings" to stringResource(UiR.string.nav_settings),
                            )
                        for ((key, label) in barOptions) {
                            val active = key in settings.libraryBarItems
                            QuietSettingsPill(
                                label = label,
                                selected = active,
                                chrome = chrome,
                                onClick = {
                                    onUpdateSettings { current ->
                                        val next =
                                            if (key in current.libraryBarItems) {
                                                current.libraryBarItems - key
                                            } else {
                                                current.libraryBarItems + key
                                            }
                                        current.copy(libraryBarItems = next)
                                    }
                                },
                            )
                        }
                    }
                    Text(
                        text = stringResource(UiR.string.library_settings_bottom_bar_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
            }
            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun LiveBookshelfPreview(
    books: List<PreviewBookItem>,
    isList: Boolean,
    displayMode: LibraryCardDisplayMode,
    items: Set<String>,
    frameMode: LibraryCardFrameMode,
    chrome: QuietChromeTokens,
) {
    val showCardFrame =
        when (frameMode) {
            LibraryCardFrameMode.CARD -> true
            LibraryCardFrameMode.FRAMELESS -> false
            LibraryCardFrameMode.AUTO -> displayMode == LibraryCardDisplayMode.CUSTOM
        }
    val showTitle =
        displayMode == LibraryCardDisplayMode.TITLE_ONLY ||
            (displayMode == LibraryCardDisplayMode.CUSTOM && "title" in items)
    val showAuthor = displayMode == LibraryCardDisplayMode.CUSTOM && "author" in items
    val showFormat = displayMode == LibraryCardDisplayMode.CUSTOM && "format" in items
    val showStatus = displayMode == LibraryCardDisplayMode.CUSTOM && "status" in items
    val showProgress = displayMode == LibraryCardDisplayMode.CUSTOM && "progress" in items
    val showReadTime = displayMode == LibraryCardDisplayMode.CUSTOM && "read_time" in items

    if (!isList) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            books.forEach { book ->
                val containerShape = RoundedCornerShape(12.dp)
                val containerModifier =
                    if (showCardFrame) {
                        Modifier
                            .weight(1f)
                            .clip(containerShape)
                            .background(chrome.card)
                            .border(1.dp, chrome.borderSubtle, containerShape)
                            .padding(6.dp)
                    } else {
                        Modifier.weight(1f)
                    }
                Column(
                    modifier = containerModifier,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.72f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Brush.verticalGradient(listOf(book.coverTop, book.coverBottom)))
                                .border(0.75.dp, chrome.borderSubtle, RoundedCornerShape(8.dp))
                                .padding(7.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = book.title,
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 14.sp,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = book.author,
                                    color = Color.White.copy(alpha = 0.62f),
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.16f)),
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth(book.progress)
                                                .fillMaxHeight()
                                                .clip(CircleShape)
                                                .background(chrome.accent),
                                    )
                                }
                            }
                        }
                    }
                    if (showTitle) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (showAuthor) {
                        Text(
                            text = book.author,
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (showFormat || showStatus || showProgress || showReadTime) {
                        val meta =
                            buildList {
                                if (showFormat) add(book.formatLabel)
                                if (showStatus) add(book.statusLabel)
                                if (showProgress) add("${(book.progress * 100).roundToInt()}%")
                                if (showReadTime) add(book.readTime)
                            }.joinToString(" · ")
                        Text(
                            text = meta,
                            fontSize = 10.sp,
                            color = chrome.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            books.forEach { book ->
                val rowShape = RoundedCornerShape(12.dp)
                val rowModifier =
                    if (showCardFrame) {
                        Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(chrome.card)
                            .border(1.dp, chrome.borderSubtle, rowShape)
                            .padding(8.dp)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                    }
                Row(
                    modifier = rowModifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(width = 34.dp, height = 46.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Brush.verticalGradient(listOf(book.coverTop, book.coverBottom)))
                                .border(0.75.dp, chrome.borderSubtle, RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = book.title.take(1),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (showTitle || displayMode == LibraryCardDisplayMode.COVER_ONLY) {
                            Text(
                                text = book.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = chrome.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (showAuthor) {
                            Text(
                                text = book.author,
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (showFormat || showStatus || showReadTime) {
                            val badges =
                                buildList {
                                    if (showFormat) add(book.formatLabel)
                                    if (showStatus) add(book.statusLabel)
                                    if (showReadTime) add(book.readTime)
                                }.joinToString(" · ")
                            Text(
                                text = badges,
                                fontSize = 10.sp,
                                color = chrome.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (showProgress) {
                        Text(
                            text = "${(book.progress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.accent,
                        )
                    }
                }
            }
        }
    }
}
