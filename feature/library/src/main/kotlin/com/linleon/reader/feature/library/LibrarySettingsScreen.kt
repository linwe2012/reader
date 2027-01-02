package com.linleon.reader.feature.library

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedRow
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookAnimationSpeed
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookOpenRenderQuality
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.LibraryBookShadow
import com.linleon.reader.model.LibraryCardDisplayMode
import com.linleon.reader.model.LibraryCardFrameMode
import com.linleon.reader.model.LibraryCoverRatio
import com.linleon.reader.model.LibraryProgressStyle
import com.linleon.reader.model.LibrarySpineWidth
import com.linleon.reader.model.LibraryTitleBarMode
import com.linleon.reader.model.LibraryViewMode
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.launch
import com.linleon.reader.core.ui.R as UiR

private data class PreviewEntry(
    val book: Book,
    val progress: Double,
)

/**
 * Layer-2 Library & Navigation settings page with a real live bookshelf preview
 * (reusing the actual [BookGridCard] and [BookListRow] composables),
 * library display & cover appearance controls, and home bottom-bar configuration.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    val localDensity = LocalDensity.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    val viewModes = remember { listOf(LibraryViewMode.GRID, LibraryViewMode.LIST, LibraryViewMode.SPINE_SHELF) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { viewModes.size })
    val scope = rememberCoroutineScope()
    val previewViewMode = viewModes[pagerState.currentPage]
    val editingList = previewViewMode == LibraryViewMode.LIST
    val editingShelf = previewViewMode == LibraryViewMode.SPINE_SHELF
    val activeDisplayMode = settings.effectiveLibraryDisplayMode(isList = editingList)
    val activeFrameMode = settings.effectiveLibraryFrameMode(isList = editingList)
    val activeVisuals = resolveLibraryCardVisuals(settings, isList = editingList)
    val fixedCols = settings.sanitizedLibraryGridColumns
    val previewGridCols = if (fixedCols > 0) fixedCols else 2

    val viewLabel =
        when (previewViewMode) {
            LibraryViewMode.GRID -> stringResource(UiR.string.settings_library_grid)
            LibraryViewMode.LIST -> stringResource(UiR.string.settings_library_list)
            LibraryViewMode.SPINE_SHELF -> stringResource(UiR.string.settings_library_shelf)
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
    val spineWidthLabel =
        when (settings.librarySpineWidth) {
            LibrarySpineWidth.COMPACT -> stringResource(UiR.string.library_spine_width_compact)
            LibrarySpineWidth.MEDIUM -> stringResource(UiR.string.library_spine_width_medium)
            LibrarySpineWidth.WIDE -> stringResource(UiR.string.library_spine_width_wide)
        }
    val previewStatusSummary =
        if (editingShelf) {
            "$viewLabel · $spineWidthLabel"
        } else {
            "$viewLabel · $displayLabel · $frameLabel"
        }

    val littlePrinceTitle = stringResource(UiR.string.library_preview_sample_3_title)
    val littlePrinceAuthor = stringResource(UiR.string.library_preview_sample_3_author)
    val threeBodyTitle = stringResource(UiR.string.library_preview_sample_1_title)
    val threeBodyAuthor = stringResource(UiR.string.library_preview_sample_1_author)
    val toLiveTitle = stringResource(UiR.string.library_preview_sample_2_title)
    val toLiveAuthor = stringResource(UiR.string.library_preview_sample_2_author)
    val duneTitle = stringResource(UiR.string.library_preview_sample_4_title)
    val duneAuthor = stringResource(UiR.string.library_preview_sample_4_author)

    val previewEntries =
        remember(
            books,
            bookProgressMap,
            littlePrinceTitle,
            threeBodyTitle,
            toLiveTitle,
            duneTitle,
        ) {
            val samples =
                listOf(
                    PreviewEntry(
                        book =
                            Book(
                                id = BookId("preview-little-prince"),
                                sourceType = BookSourceType.LOCAL_SAF,
                                sourceUri = "preview://little-prince",
                                format = BookFormat.EPUB,
                                title = littlePrinceTitle,
                                author = littlePrinceAuthor,
                                downloadState = DownloadState.LOCAL,
                                totalReadingTimeSeconds = 3_300L,
                            ),
                        progress = 0.68,
                    ),
                    PreviewEntry(
                        book =
                            Book(
                                id = BookId("preview-three-body"),
                                sourceType = BookSourceType.LOCAL_SAF,
                                sourceUri = "preview://three-body",
                                format = BookFormat.EPUB,
                                title = threeBodyTitle,
                                author = threeBodyAuthor,
                                downloadState = DownloadState.LOCAL,
                                totalReadingTimeSeconds = 15_120L,
                            ),
                        progress = 0.34,
                    ),
                    PreviewEntry(
                        book =
                            Book(
                                id = BookId("preview-to-live"),
                                sourceType = BookSourceType.LOCAL_SAF,
                                sourceUri = "preview://to-live",
                                format = BookFormat.TXT,
                                title = toLiveTitle,
                                author = toLiveAuthor,
                                downloadState = DownloadState.LOCAL,
                                totalReadingTimeSeconds = 6_300L,
                            ),
                        progress = 0.92,
                    ),
                    PreviewEntry(
                        book =
                            Book(
                                id = BookId("preview-dune"),
                                sourceType = BookSourceType.LOCAL_SAF,
                                sourceUri = "preview://dune",
                                format = BookFormat.PDF,
                                title = duneTitle,
                                author = duneAuthor,
                                downloadState = DownloadState.LOCAL,
                                totalReadingTimeSeconds = 9_600L,
                            ),
                        progress = 0.15,
                    ),
                )
            val real =
                books.take(4).mapIndexed { idx, book ->
                    val fallbackProgress = samples[idx % samples.size].progress
                    val normalizedBook =
                        if (book.totalReadingTimeSeconds > 0L) {
                            book
                        } else {
                            book.copy(totalReadingTimeSeconds = samples[idx % samples.size].book.totalReadingTimeSeconds)
                        }
                    PreviewEntry(
                        book = normalizedBook,
                        progress = bookProgressMap[book.id.value] ?: fallbackProgress,
                    )
                }
            if (real.size >= 4) {
                real
            } else {
                real + samples.drop(real.size)
            }
        }

    val scrollState = rememberScrollState()
    val topBarHeightPx = with(localDensity) { LIBRARY_TOP_BAR_HEIGHT_DP.toPx() }
    val separatorThresholdPx = with(localDensity) { LIBRARY_SEPARATOR_REVEAL_SCROLL_DP.toPx() }
    val scrollPx = scrollState.value.toFloat()
    val titleScrollOffsetPx = scrollPx.coerceAtMost(topBarHeightPx)
    val dockFraction = (scrollPx / topBarHeightPx).coerceIn(0f, 1f)
    val titleAlpha = (1f - dockFraction * 1.35f).coerceIn(0f, 1f)
    val separatorAlpha = (scrollPx / separatorThresholdPx).coerceIn(0f, 1f)
    val topBarSpacerDp = with(localDensity) { (topBarHeightPx - titleScrollOffsetPx).coerceAtLeast(0f).toDp() }
    val previewHeight = lerp(LIBRARY_PREVIEW_EXPANDED_HEIGHT_DP, LIBRARY_PREVIEW_DOCKED_HEIGHT_DP, dockFraction)
    val defaultExpandedStagePx =
        with(localDensity) { (LIBRARY_PREVIEW_EXPANDED_HEIGHT_DP + spacing.sm * 2 + 28.dp).roundToPx() }
    var expandedStageHeightPx by remember { mutableIntStateOf(defaultExpandedStagePx) }
    val expandedStageHeightDp = with(localDensity) { expandedStageHeightPx.toDp() }

    CompositionLocalProvider(LocalContentColor provides chrome.ink) {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .background(chrome.bg),
        ) {
            // Layer 1: Scrollable controls gliding underneath the sticky preview stage
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                        .navigationBarsPadding()
                        .verticalScroll(scrollState)
                        .padding(horizontal = spacing.md),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.height(LIBRARY_TOP_BAR_HEIGHT_DP + expandedStageHeightDp))

                SettingsSectionLabel(stringResource(UiR.string.library_settings_display_section), chrome)
                QuietGroupCard(chrome = chrome) {
                    QuietUnderlineTabs(
                        labels =
                            listOf(
                                stringResource(UiR.string.settings_library_grid),
                                stringResource(UiR.string.settings_library_list),
                                stringResource(UiR.string.settings_library_shelf),
                            ),
                        selectedIndex = pagerState.currentPage,
                        onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
                        chrome = chrome,
                    )
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) { page ->
                        val pageMode = viewModes[page]
                        val pageEditingList = pageMode == LibraryViewMode.LIST
                        val pageEditingShelf = pageMode == LibraryViewMode.SPINE_SHELF
                        val pageDisplayMode = settings.effectiveLibraryDisplayMode(isList = pageEditingList)
                        val pageItems = settings.effectiveLibraryItems(isList = pageEditingList)
                        val pageFrameMode = settings.effectiveLibraryFrameMode(isList = pageEditingList)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (pageEditingShelf) {
                                val spineWidths =
                                    listOf(
                                        LibrarySpineWidth.COMPACT,
                                        LibrarySpineWidth.MEDIUM,
                                        LibrarySpineWidth.WIDE,
                                    )
                                QuietSegmentedRow(
                                    title = stringResource(UiR.string.library_settings_spine_width),
                                    items =
                                        listOf(
                                            stringResource(UiR.string.library_spine_width_compact),
                                            stringResource(UiR.string.library_spine_width_medium),
                                            stringResource(UiR.string.library_spine_width_wide),
                                        ),
                                    selectedIndex = spineWidths.indexOf(settings.librarySpineWidth).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        onUpdateSettings { it.copy(librarySpineWidth = spineWidths[idx]) }
                                    },
                                    chrome = chrome,
                                )
                                QuietHairlineDivider(chrome)
                                QuietSwitchRow(
                                    title = stringResource(UiR.string.library_settings_spine_ribbons),
                                    subtitle = stringResource(UiR.string.library_settings_spine_ribbons_sub),
                                    checked = settings.librarySpineShowRibbons,
                                    onCheckedChange = { enabled ->
                                        onUpdateSettings { it.copy(librarySpineShowRibbons = enabled) }
                                    },
                                    chrome = chrome,
                                )
                                QuietHairlineDivider(chrome)
                                QuietSwitchRow(
                                    title = stringResource(UiR.string.library_settings_spine_format),
                                    subtitle = stringResource(UiR.string.library_settings_spine_format_sub),
                                    checked = settings.librarySpineShowFormat,
                                    onCheckedChange = { enabled ->
                                        onUpdateSettings { it.copy(librarySpineShowFormat = enabled) }
                                    },
                                    chrome = chrome,
                                )
                                QuietHairlineDivider(chrome)
                                QuietSwitchRow(
                                    title = stringResource(UiR.string.library_settings_spine_progress),
                                    subtitle = stringResource(UiR.string.library_settings_spine_progress_sub),
                                    checked = settings.librarySpineShowProgress,
                                    onCheckedChange = { enabled ->
                                        onUpdateSettings { it.copy(librarySpineShowProgress = enabled) }
                                    },
                                    chrome = chrome,
                                )
                            } else {
                                val showListInheritHint =
                                    pageEditingList && settings.libraryListDisplayMode == null && settings.libraryListItems == null
                                if (showListInheritHint) {
                                    Text(
                                        text = stringResource(UiR.string.settings_library_list_matching_grid),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = chrome.inkMuted,
                                    )
                                }
                                if (!pageEditingList) {
                                    val colOptions = listOf(0, 2, 3, 4)
                                    QuietSegmentedRow(
                                        title = stringResource(UiR.string.library_settings_grid_columns),
                                        items =
                                            listOf(
                                                stringResource(UiR.string.label_auto),
                                                "2",
                                                "3",
                                                "4",
                                            ),
                                        selectedIndex = colOptions.indexOf(fixedCols).coerceAtLeast(0),
                                        onSelect = { idx ->
                                            val cols = colOptions[idx]
                                            onUpdateSettings { it.copy(libraryGridColumns = cols) }
                                        },
                                        chrome = chrome,
                                    )
                                }
                                if (!pageEditingList || showListInheritHint) {
                                    QuietHairlineDivider(chrome)
                                }
                                val displayModes =
                                    listOf(
                                        LibraryCardDisplayMode.CUSTOM,
                                        LibraryCardDisplayMode.TITLE_ONLY,
                                        LibraryCardDisplayMode.COVER_ONLY,
                                    )
                                QuietSegmentedRow(
                                    title = stringResource(UiR.string.settings_library_display),
                                    items =
                                        listOf(
                                            stringResource(UiR.string.settings_library_display_custom),
                                            stringResource(UiR.string.settings_library_display_title_only),
                                            stringResource(UiR.string.settings_library_display_cover_only),
                                        ),
                                    selectedIndex = displayModes.indexOf(pageDisplayMode).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        val nextMode = displayModes[idx]
                                        onUpdateSettings { current ->
                                            if (pageEditingList) {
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
                                if (pageDisplayMode == LibraryCardDisplayMode.CUSTOM) {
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
                                            val selected = key in pageItems
                                            QuietSettingsPill(
                                                label = label,
                                                selected = selected,
                                                chrome = chrome,
                                                onClick = {
                                                    onUpdateSettings { current ->
                                                        val base = current.effectiveLibraryItems(isList = pageEditingList)
                                                        val next = if (key in base) base - key else base + key
                                                        if (pageEditingList) {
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
                                    if ("progress" in pageItems) {
                                        QuietHairlineDivider(chrome)
                                        val progressStyles =
                                            listOf(
                                                LibraryProgressStyle.BADGE,
                                                LibraryProgressStyle.BAR,
                                                LibraryProgressStyle.BOTH,
                                            )
                                        QuietSegmentedRow(
                                            title = stringResource(UiR.string.library_settings_progress_style),
                                            items =
                                                listOf(
                                                    stringResource(UiR.string.library_progress_style_badge),
                                                    stringResource(UiR.string.library_progress_style_bar),
                                                    stringResource(UiR.string.library_progress_style_both),
                                                ),
                                            selectedIndex = progressStyles.indexOf(settings.libraryProgressStyle).coerceAtLeast(0),
                                            onSelect = { idx ->
                                                onUpdateSettings { it.copy(libraryProgressStyle = progressStyles[idx]) }
                                            },
                                            chrome = chrome,
                                        )
                                    }
                                }
                                QuietHairlineDivider(chrome)
                                val frameModes =
                                    listOf(
                                        LibraryCardFrameMode.AUTO,
                                        LibraryCardFrameMode.FRAMELESS,
                                        LibraryCardFrameMode.CARD,
                                    )
                                QuietSegmentedRow(
                                    title = stringResource(UiR.string.settings_library_card_frame),
                                    items =
                                        listOf(
                                            stringResource(UiR.string.settings_library_frame_auto),
                                            stringResource(UiR.string.settings_library_frame_frameless),
                                            stringResource(UiR.string.settings_library_frame_card),
                                        ),
                                    selectedIndex = frameModes.indexOf(pageFrameMode).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        val nextFrame = frameModes[idx]
                                        onUpdateSettings { current ->
                                            if (pageEditingList) {
                                                current.copy(libraryListFrameMode = nextFrame)
                                            } else {
                                                current.copy(libraryCardFrameMode = nextFrame)
                                            }
                                        }
                                    },
                                    chrome = chrome,
                                )
                                QuietHairlineDivider(chrome)
                                val ratios =
                                    listOf(
                                        LibraryCoverRatio.STANDARD,
                                        LibraryCoverRatio.TALL,
                                        LibraryCoverRatio.SQUARE,
                                    )
                                QuietSegmentedRow(
                                    title = stringResource(UiR.string.library_settings_cover_ratio),
                                    items =
                                        listOf(
                                            stringResource(UiR.string.library_cover_ratio_standard),
                                            stringResource(UiR.string.library_cover_ratio_tall),
                                            stringResource(UiR.string.library_cover_ratio_square),
                                        ),
                                    selectedIndex = ratios.indexOf(settings.libraryCoverRatio).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        onUpdateSettings { it.copy(libraryCoverRatio = ratios[idx]) }
                                    },
                                    chrome = chrome,
                                )
                                QuietHairlineDivider(chrome)
                                val cornerPresets = listOf(COVER_RADIUS_SHARP, COVER_RADIUS_SOFT, COVER_RADIUS_ROUNDED)
                                val selectedCornerIndex =
                                    when {
                                        settings.sanitizedLibraryCoverRadiusDp <= 4 -> 0
                                        settings.sanitizedLibraryCoverRadiusDp >= 14 -> 2
                                        else -> 1
                                    }
                                QuietSegmentedRow(
                                    title = stringResource(UiR.string.library_settings_cover_corners),
                                    items =
                                        listOf(
                                            stringResource(UiR.string.library_cover_corners_sharp),
                                            stringResource(UiR.string.library_cover_corners_soft),
                                            stringResource(UiR.string.library_cover_corners_rounded),
                                        ),
                                    selectedIndex = selectedCornerIndex,
                                    onSelect = { idx ->
                                        onUpdateSettings { it.copy(libraryCoverRadiusDp = cornerPresets[idx]) }
                                    },
                                    chrome = chrome,
                                )
                                QuietHairlineDivider(chrome)
                                val shadowModes =
                                    listOf(
                                        LibraryBookShadow.OFF,
                                        LibraryBookShadow.SUBTLE,
                                        LibraryBookShadow.MEDIUM,
                                        LibraryBookShadow.DEEP,
                                    )
                                QuietSegmentedRow(
                                    title = stringResource(UiR.string.library_settings_book_shadow),
                                    items =
                                        listOf(
                                            stringResource(UiR.string.library_book_shadow_off),
                                            stringResource(UiR.string.library_book_shadow_subtle),
                                            stringResource(UiR.string.library_book_shadow_medium),
                                            stringResource(UiR.string.library_book_shadow_deep),
                                        ),
                                    selectedIndex = shadowModes.indexOf(settings.libraryBookShadow).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        onUpdateSettings { it.copy(libraryBookShadow = shadowModes[idx]) }
                                    },
                                    chrome = chrome,
                                )
                            }
                        }
                    }
                }

                QuietGroupCard(chrome = chrome) {
                    val titleBarModes =
                        listOf(
                            LibraryTitleBarMode.TWO_ROW,
                            LibraryTitleBarMode.ONE_ROW,
                        )
                    QuietSegmentedRow(
                        title = stringResource(UiR.string.library_settings_title_bar),
                        items =
                            listOf(
                                stringResource(UiR.string.library_title_bar_two_row),
                                stringResource(UiR.string.library_title_bar_one_row),
                            ),
                        selectedIndex = titleBarModes.indexOf(settings.libraryTitleBarMode).coerceAtLeast(0),
                        onSelect = { idx ->
                            onUpdateSettings { it.copy(libraryTitleBarMode = titleBarModes[idx]) }
                        },
                        chrome = chrome,
                    )
                }

                SettingsSectionLabel(stringResource(UiR.string.library_settings_book_animation_section), chrome)
                QuietGroupCard(chrome = chrome) {
                    QuietSwitchRow(
                        title = stringResource(UiR.string.library_settings_book_open_anim),
                        subtitle = stringResource(UiR.string.library_settings_book_open_anim_sub),
                        checked = settings.animateBookOpenTransition,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(animateBookOpenTransition = enabled) }
                        },
                        chrome = chrome,
                    )
                    if (settings.animateBookOpenTransition) {
                        val speedMultiplier = settings.sanitizedBookAnimationSpeedMultiplier
                        val speedStops = ReaderSettings.BOOK_ANIMATION_SPEED_STOPS
                        val speedIndex = ReaderSettings.bookAnimationSpeedStopIndex(speedMultiplier)
                        val systemScale = rememberSystemAnimatorDurationScale()
                        val effectiveDurationMs = kotlin.math.round(settings.bookGridListDurationMs * systemScale).toInt()
                        val speedLabel =
                            if (kotlin.math.abs(speedMultiplier * 10f - kotlin.math.round(speedMultiplier * 10f)) < 0.001f) {
                                String.format(java.util.Locale.US, "%.1f×", speedMultiplier)
                            } else {
                                String.format(java.util.Locale.US, "%.2f×", speedMultiplier)
                            }
                        val formattedSpeed =
                            if (kotlin.math.abs(systemScale - 1f) < 0.001f) {
                                "$speedLabel · $effectiveDurationMs ms" // i18n-ignore
                            } else {
                                val scaleLabel = formatAnimatorScale(systemScale)
                                stringResource(
                                    UiR.string.library_settings_animation_speed_scaled,
                                    speedLabel,
                                    effectiveDurationMs,
                                    scaleLabel,
                                )
                            }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(UiR.string.library_settings_animation_speed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = chrome.ink,
                            )
                            Text(
                                text = formattedSpeed,
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.accent,
                            )
                        }
                        com.linleon.reader.core.ui.components.QuietThinSlider(
                            value = speedIndex.toFloat(),
                            onValueChange = { nextIndex ->
                                val clampedIndex =
                                    kotlin.math
                                        .round(nextIndex)
                                        .toInt()
                                        .coerceIn(0, speedStops.lastIndex)
                                val snapped = speedStops[clampedIndex]
                                onUpdateSettings {
                                    it.copy(
                                        bookAnimationSpeedMultiplier = snapped,
                                        bookAnimationSpeed = BookAnimationSpeed.forMultiplier(snapped),
                                    )
                                }
                            },
                            valueRange = 0f..speedStops.lastIndex.toFloat(),
                            steps = ReaderSettings.BOOK_ANIMATION_SPEED_STEPS,
                            defaultValue = ReaderSettings.BOOK_ANIMATION_SPEED_DEFAULT_INDEX.toFloat(),
                            chrome = chrome,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(UiR.string.library_settings_speed_slow),
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.inkMuted,
                            )
                            Text(
                                text = stringResource(UiR.string.library_settings_speed_default),
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.inkMuted,
                            )
                            Text(
                                text = stringResource(UiR.string.library_settings_speed_fast),
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.inkMuted,
                            )
                        }
                        QuietHairlineDivider(chrome)
                        QuietSwitchRow(
                            title = stringResource(UiR.string.library_settings_book_depth_blur),
                            subtitle = stringResource(UiR.string.library_settings_book_depth_blur_sub),
                            checked = settings.bookDepthEffectEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(bookDepthEffectEnabled = enabled) }
                            },
                            chrome = chrome,
                        )
                        QuietHairlineDivider(chrome)
                        val renderQualities =
                            listOf(
                                BookOpenRenderQuality.AUTO,
                                BookOpenRenderQuality.STANDARD,
                                BookOpenRenderQuality.HIGH,
                            )
                        QuietSegmentedRow(
                            title = stringResource(UiR.string.library_settings_book_open_quality),
                            items =
                                listOf(
                                    stringResource(UiR.string.library_settings_quality_auto),
                                    stringResource(UiR.string.library_settings_quality_standard),
                                    stringResource(UiR.string.library_settings_quality_high),
                                ),
                            selectedIndex = renderQualities.indexOf(settings.bookOpenRenderQuality).coerceAtLeast(0),
                            onSelect = { idx ->
                                onUpdateSettings { it.copy(bookOpenRenderQuality = renderQualities[idx]) }
                            },
                            chrome = chrome,
                        )
                        Text(
                            text = stringResource(UiR.string.library_settings_book_open_quality_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        QuietHairlineDivider(chrome)
                        QuietSwitchRow(
                            title = stringResource(UiR.string.library_settings_disable_anim_under_load),
                            subtitle = stringResource(UiR.string.library_settings_disable_anim_under_load_sub),
                            checked = settings.disableAnimationUnderSystemLoad,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(disableAnimationUnderSystemLoad = enabled) }
                            },
                            chrome = chrome,
                        )
                    }
                }
                Spacer(Modifier.height(spacing.lg))
            }

            // Layer 2: Sticky live preview stage that docks to the top as the title bar scrolls away
            Column(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsTopHeight(WindowInsets.statusBarsIgnoringVisibility)
                            .background(chrome.bg),
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(topBarSpacerDp)
                            .background(chrome.bg),
                )
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(chrome.bg)
                            .onSizeChanged { size ->
                                if (scrollState.value == 0 && size.height > 0) {
                                    expandedStageHeightPx = size.height
                                }
                            }.padding(
                                horizontal = spacing.md,
                                vertical = lerp(spacing.sm, spacing.xs, dockFraction),
                            ),
                ) {
                    RealBookshelfPreview(
                        entries = previewEntries,
                        viewMode = previewViewMode,
                        gridColumns = previewGridCols,
                        visuals = activeVisuals,
                        settings = settings,
                        chrome = chrome,
                        previewHeight = previewHeight,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(UiR.string.library_settings_live_preview),
                            style = MaterialTheme.typography.labelLarge,
                            color = chrome.inkMuted,
                        )
                        Text(
                            text = previewStatusSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors =
                                        listOf(
                                            chrome.bg.copy(alpha = 0.90f * separatorAlpha),
                                            chrome.bg.copy(alpha = 0f),
                                        ),
                                ),
                            ),
                )
            }

            // Layer 3: Top bar — title and back button scroll up & fade out as the preview docks
            if (titleAlpha > 0.01f) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                            .height(LIBRARY_TOP_BAR_HEIGHT_DP)
                            .graphicsLayer {
                                translationY = -titleScrollOffsetPx
                                alpha = titleAlpha
                            },
                ) {
                    ReaderBackButton(
                        onClick = onBack,
                        modifier = Modifier.align(Alignment.CenterStart),
                    ) {
                        Icon(
                            imageVector = Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.action_back),
                            tint = chrome.ink,
                        )
                    }
                    Text(
                        text = stringResource(UiR.string.settings_library_and_nav),
                        style = MaterialTheme.typography.titleLarge,
                        color = chrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 60.dp, end = 20.dp)
                                .clickable(
                                    enabled = titleAlpha > 0.05f,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onBack,
                                ).padding(vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RealBookshelfPreview(
    entries: List<PreviewEntry>,
    viewMode: LibraryViewMode,
    gridColumns: Int,
    visuals: LibraryCardVisuals,
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    previewHeight: Dp = LIBRARY_PREVIEW_EXPANDED_HEIGHT_DP,
) {
    val spacing = LocalReaderSpacing.current
    val shelfShape = RoundedCornerShape(14.dp)
    val contentScale = (previewHeight / LIBRARY_PREVIEW_EXPANDED_HEIGHT_DP).coerceIn(0.65f, 1f)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(previewHeight)
                .clip(shelfShape)
                .background(chrome.bg)
                .border(1.dp, chrome.border, shelfShape)
                .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .requiredHeight(LIBRARY_PREVIEW_EXPANDED_HEIGHT_DP - 20.dp)
                    .graphicsLayer {
                        scaleX = contentScale
                        scaleY = contentScale
                    },
            contentAlignment = Alignment.Center,
        ) {
            when (viewMode) {
                LibraryViewMode.GRID -> {
                    val visible = entries.take(gridColumns.coerceIn(2, 4))
                    val gap = if (gridColumns >= 3) spacing.xs else spacing.sm
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        visible.forEach { entry ->
                            BookGridCard(
                                book = entry.book,
                                visuals = visuals,
                                progress = if (visuals.showProgress) entry.progress else null,
                                compactGrid = gridColumns >= 3,
                                onClick = {},
                                onLongClick = {},
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                LibraryViewMode.LIST -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        entries.take(2).forEach { entry ->
                            BookListRow(
                                book = entry.book,
                                visuals = visuals,
                                progress = if (visuals.showProgress) entry.progress else null,
                                onClick = {},
                                onLongClick = {},
                            )
                        }
                    }
                }
                LibraryViewMode.SPINE_SHELF -> {
                    val progressMap = entries.associate { it.book.id.value to it.progress }
                    val sampleBookmarkCounts =
                        entries.withIndex().associate { (idx, entry) ->
                            entry.book.id.value to
                                when (idx) {
                                    0 -> 1
                                    1 -> 0
                                    2 -> 3
                                    else -> 2
                                }
                        }
                    BookshelfSpinePreviewRow(
                        books = entries.map { it.book },
                        bookProgressMap = progressMap,
                        bookmarkCounts = sampleBookmarkCounts,
                        spineWidth = settings.librarySpineWidth,
                        showRibbons = settings.librarySpineShowRibbons,
                        showFormat = settings.librarySpineShowFormat,
                        showProgress = settings.librarySpineShowProgress,
                    )
                }
            }
        }
    }
}

private const val COVER_RADIUS_SHARP = 2
private const val COVER_RADIUS_SOFT = 10
private const val COVER_RADIUS_ROUNDED = 16
private val LIBRARY_TOP_BAR_HEIGHT_DP = 56.dp
private val LIBRARY_PREVIEW_EXPANDED_HEIGHT_DP = 300.dp
private val LIBRARY_PREVIEW_DOCKED_HEIGHT_DP = 216.dp
private val LIBRARY_SEPARATOR_REVEAL_SCROLL_DP = 28.dp

@Composable
internal fun rememberSystemAnimatorDurationScale(): Float {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val readScale = {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f).coerceAtLeast(0f)
    }
    var scale by remember(context) { mutableFloatStateOf(readScale()) }
    DisposableEffect(lifecycleOwner, context) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    scale = readScale()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return scale
}

internal fun formatAnimatorScale(scale: Float): String {
    val rounded = kotlin.math.round(scale * 100f) / 100f
    return when {
        kotlin.math.abs(rounded - kotlin.math.round(rounded)) < 0.001f ->
            String.format(java.util.Locale.US, "%.0f", rounded)
        kotlin.math.abs(rounded * 10f - kotlin.math.round(rounded * 10f)) < 0.001f ->
            String.format(java.util.Locale.US, "%.1f", rounded)
        else ->
            String.format(java.util.Locale.US, "%.2f", rounded)
    }
}
