package com.linleon.reader.feature.reader

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.BookmarkCheck
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Focus
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Heading
import com.composables.icons.lucide.Headphones
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.ErrorStateView
import com.linleon.reader.core.ui.components.LoadingStateView
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.lookup.TextLookupDialog
import com.linleon.reader.feature.reader.session.OpenedPublication
import com.linleon.reader.feature.reader.text.HeadingRulesSheet
import com.linleon.reader.feature.reader.text.TextBookReaderView
import com.linleon.reader.feature.reader.text.TextReaderNavigatorController
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TocItem
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/** Callbacks exposed by ReaderScreen. */
data class ReaderScreenCallbacks(
    val onBack: () -> Unit,
    val onOpenTts: () -> Unit,
    val onPickCustomFont: () -> Unit,
    val onDownloadBook: () -> Unit,
    val onPauseDownload: () -> Unit,
    val onCancelDownload: () -> Unit,
    val onLocatorChanged: (LocatorData) -> Unit,
    val onToggleOverlay: () -> Unit,
    val onToggleBookmark: () -> Unit,
    val onDeleteBookmark: (String) -> Unit,
    val onSetTocVisible: (Boolean) -> Unit,
    val onSetSettingsVisible: (Boolean) -> Unit,
    val onSetHeadingRulesVisible: (Boolean) -> Unit = {},
    val onApplyHeadingConfig: (HeadingRuleConfig) -> Unit = {},
    val onApplySuggestedTitle: (String) -> Unit = {},
    val onUndoHeadingConfig: () -> Unit = {},
    val onRunLocalLlm: (HeadingRuleConfig) -> Unit = {},
    val onExtendKeepScreenOn: () -> Unit = {},
    val onCancelKeepScreenOn: () -> Unit = {},
    val onOpenLookup: (String) -> Unit = {},
    val onDismissLookup: () -> Unit = {},
    val onSetCollectionsVisible: (Boolean) -> Unit,
    val onSaveCollections: (Set<String>) -> Unit,
    val onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    val onDismissZoomImage: () -> Unit,
    val onDismissStatus: () -> Unit,
    val onRequestWindowForLine: (Int) -> Unit = {},
    val onRequestWindowForProgression: (Double) -> Unit = {},
    val onRequestWindowShift: (direction: Int, anchorLine: Int) -> Unit = { _, _ -> },
    val onOpenSettings: () -> Unit = {},
    val onSetFocusMode: (Boolean) -> Unit = {},
)

@Composable
fun ReaderScreen(
    state: ReaderUiState,
    openedPublication: OpenedPublication?,
    navigatorController: ReaderNavigatorController,
    callbacks: ReaderScreenCallbacks,
    textNavigatorController: TextReaderNavigatorController = remember { TextReaderNavigatorController() },
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val isSystemDark = com.linleon.reader.core.ui.theme.LocalReaderIsDark.current
    val palette = remember(state.settings, isSystemDark) { ReaderThemeResolver.resolve(state.settings, systemIsDark = isSystemDark) }
    val snackbarHostState = remember { SnackbarHostState() }
    var showOverflowMenu by remember { mutableStateOf(false) }
    val book = state.book
    val analyzedTextBook = state.analyzedTextBook
    val headingRuleConfig = state.headingRuleConfig
    val isTextBook = analyzedTextBook != null && book?.format?.isPlainOrMarkdown == true
    val hasReadableContent = openedPublication != null || isTextBook

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        callbacks.onDismissStatus()
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(palette.backgroundColor),
    ) {
        when {
            state.isLoading -> LoadingStateView("Opening publication")
            state.book != null && state.book.downloadState != DownloadState.LOCAL -> {
                RemoteDownloadGateView(
                    book = state.book,
                    onBack = callbacks.onBack,
                    onDownload = callbacks.onDownloadBook,
                    onPause = callbacks.onPauseDownload,
                    onCancel = callbacks.onCancelDownload,
                )
            }
            state.errorMessage != null ->
                ErrorStateView(
                    message = state.errorMessage,
                    retryLabel = "Back to library",
                    onRetry = callbacks.onBack,
                )
            isTextBook -> {
                TextBookReaderView(
                    analyzedBook = analyzedTextBook,
                    format = book.format,
                    settings = state.settings,
                    initialLocator = state.currentLocator,
                    controller = textNavigatorController,
                    onLocatorChanged = callbacks.onLocatorChanged,
                    onToggleOverlay = callbacks.onToggleOverlay,
                    onBrightnessDelta = { delta ->
                        callbacks.onUpdateSettings { current ->
                            val base = current.brightnessOverride ?: DEFAULT_BRIGHTNESS
                            current.copy(brightnessOverride = (base + delta).coerceIn(MIN_BRIGHTNESS, 1f))
                        }
                    },
                    onSelectionLookup = callbacks.onOpenLookup,
                    textWindow = state.textWindow,
                    onRequestWindowForLine = callbacks.onRequestWindowForLine,
                    onRequestWindowForProgression = callbacks.onRequestWindowForProgression,
                    onRequestWindowShift = callbacks.onRequestWindowShift,
                    focusModeEnabled = state.focusModeEnabled,
                    onExitFocusMode = { callbacks.onSetFocusMode(false) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            openedPublication != null && book != null -> {
                ReaderNavigatorHost(
                    openedPublication = openedPublication,
                    format = book.format,
                    initialLocator = state.currentLocator,
                    settings = state.settings,
                    controller = navigatorController,
                    onLocatorChanged = callbacks.onLocatorChanged,
                    onToggleOverlay = callbacks.onToggleOverlay,
                    onBrightnessDelta = { delta ->
                        callbacks.onUpdateSettings { current ->
                            val base = current.brightnessOverride ?: DEFAULT_BRIGHTNESS
                            current.copy(brightnessOverride = (base + delta).coerceIn(MIN_BRIGHTNESS, 1f))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Center-tap top and bottom overlay bars (instant toggle, zero sluggish fade)
        if (state.showOverlay) {
            ReaderTopBar(
                modifier = Modifier.align(Alignment.TopCenter),
                title = state.book?.effectiveTitle ?: "Reader",
                navigationIcon = {
                    IconButton(onClick = callbacks.onBack) {
                        Icon(Lucide.ArrowLeft, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = callbacks.onToggleBookmark) {
                        Icon(
                            imageVector =
                                if (state.isCurrentPositionBookmarked) {
                                    Lucide.BookmarkCheck
                                } else {
                                    Lucide.Bookmark
                                },
                            contentDescription = "Toggle bookmark",
                        )
                    }
                    IconButton(onClick = { callbacks.onSetSettingsVisible(true) }) {
                        Icon(Lucide.SlidersHorizontal, contentDescription = "Display settings")
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Lucide.EllipsisVertical, contentDescription = "More reader options")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            shape = RoundedCornerShape(14.dp),
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            shadowElevation = 6.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            DropdownMenuItem(
                                text = { Text("Contents & bookmarks") },
                                leadingIcon = { Icon(Lucide.List, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    callbacks.onSetTocVisible(true)
                                },
                            )
                            if (isTextBook) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(UiR.string.titles_and_headings)) },
                                    leadingIcon = { Icon(Lucide.Heading, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        callbacks.onSetHeadingRulesVisible(true)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(UiR.string.dictionary_and_translate)) },
                                leadingIcon = { Icon(Lucide.Languages, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    callbacks.onOpenLookup("")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(UiR.string.read_aloud)) },
                                leadingIcon = { Icon(Lucide.Headphones, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    callbacks.onOpenTts()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Assign collections") },
                                leadingIcon = { Icon(Lucide.FolderPlus, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    callbacks.onSetCollectionsVisible(true)
                                },
                            )
                            if (state.book?.sourceProfileId != null) {
                                DropdownMenuItem(
                                    text = { Text("Re-download remote copy") },
                                    leadingIcon = { Icon(Lucide.Download, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        callbacks.onDownloadBook()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Focus mode") },
                                leadingIcon = { Icon(Lucide.Focus, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    callbacks.onSetFocusMode(true)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("More settings") },
                                leadingIcon = { Icon(Lucide.Settings, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    callbacks.onOpenSettings()
                                },
                            )
                        }
                    }
                },
            )
        }

        if (state.showOverlay && hasReadableContent) {
            // Solid surface + explicit contentColor fixes black-text fallback caused by .copy(alpha).
            Surface(
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 0.dp,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
            ) {
                Column(modifier = Modifier.navigationBarsPadding().padding(horizontal = spacing.md, vertical = spacing.xs)) {
                    val percent = (state.currentProgression * PERCENT_SCALE).roundToInt()
                    val chapterLabel =
                        state.currentLocator
                            ?.title
                            ?.takeIf { it.isNotBlank() }
                            ?: "Reading progress"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = chapterLabel,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.keepScreenOnRemainingSeconds > 0) {
                            Text(
                                text = "Awake ${formatCountdown(state.keepScreenOnRemainingSeconds)}  ",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = "$percent%",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Slider(
                        value = state.currentProgression.toFloat().coerceIn(0f, 1f),
                        onValueChange = { fraction ->
                            if (isTextBook) {
                                textNavigatorController.goToProgression(fraction.toDouble())
                            } else {
                                val pub = openedPublication ?: return@Slider
                                val order = pub.publication.readingOrder
                                if (order.isNotEmpty()) {
                                    val targetIndex = (fraction * (order.size - 1)).roundToInt().coerceIn(0, order.lastIndex)
                                    navigatorController.goToHref(
                                        href = order[targetIndex].href.toString(),
                                        publication = pub,
                                        animated = false,
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }

        if (state.showSettingsSheet) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(LocalReaderSemanticColors.current.scrim.copy(alpha = 0.35f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { callbacks.onSetSettingsVisible(false) },
            )
            ReaderSettingsSheet(
                settings = state.settings,
                isFixedLayout = state.isFixedLayout || state.book?.format == BookFormat.PDF,
                sampleText = state.samplePreviewText,
                keepScreenOnRemainingSeconds = state.keepScreenOnRemainingSeconds,
                onExtendKeepScreenOn = callbacks.onExtendKeepScreenOn,
                onCancelKeepScreenOn = callbacks.onCancelKeepScreenOn,
                onUpdateSettings = callbacks.onUpdateSettings,
                onPickCustomFont = callbacks.onPickCustomFont,
                onDismiss = { callbacks.onSetSettingsVisible(false) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (state.showHeadingRulesSheet && isTextBook && headingRuleConfig != null) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(LocalReaderSemanticColors.current.scrim.copy(alpha = 0.35f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { callbacks.onSetHeadingRulesVisible(false) },
            )
            HeadingRulesSheet(
                rawText = state.rawText,
                format = book.format,
                fallbackFileName = book.title,
                initialConfig = headingRuleConfig,
                hasManualTitleOverride = !book.titleOverride.isNullOrBlank(),
                llmResult = state.llmSuggestionResult,
                onApplyConfig = callbacks.onApplyHeadingConfig,
                onApplySuggestedTitle = callbacks.onApplySuggestedTitle,
                onUndo = callbacks.onUndoHeadingConfig,
                onRunLocalLlm = callbacks.onRunLocalLlm,
                onDismiss = { callbacks.onSetHeadingRulesVisible(false) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (state.showTocSheet && hasReadableContent) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(LocalReaderSemanticColors.current.scrim.copy(alpha = 0.35f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { callbacks.onSetTocVisible(false) },
            )
            TocAndBookmarksSheet(
                tocItems = state.tocItems,
                bookmarks = state.bookmarks,
                onSelectToc = { item ->
                    if (isTextBook) {
                        val line = item.href.removePrefix("line:").toIntOrNull() ?: 0
                        textNavigatorController.goToLine(line)
                    } else if (openedPublication != null) {
                        navigatorController.goToHref(item.href, openedPublication, state.settings.animatePageTurns)
                    }
                    callbacks.onSetTocVisible(false)
                },
                onSelectBookmark = { bookmark ->
                    if (isTextBook) {
                        val decoded = LocatorCodec.decode(bookmark.locatorJson)
                        val line = decoded?.href?.removePrefix("line:")?.toIntOrNull()
                        if (line != null) {
                            textNavigatorController.goToLine(line)
                        } else {
                            textNavigatorController.goToProgression(bookmark.progression)
                        }
                    } else {
                        navigatorController.goToLocatorJson(bookmark.locatorJson, state.settings.animatePageTurns)
                    }
                    callbacks.onSetTocVisible(false)
                },
                onDeleteBookmark = callbacks.onDeleteBookmark,
                onDismiss = { callbacks.onSetTocVisible(false) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (state.showCollectionsDialog && state.book != null) {
            QuickCollectionsDialog(
                currentIds = state.book.collectionIds,
                collections = state.collections,
                onDismiss = { callbacks.onSetCollectionsVisible(false) },
                onSave = callbacks.onSaveCollections,
            )
        }

        state.lookupText?.let { initial ->
            TextLookupDialog(
                initialText = initial,
                onDismiss = callbacks.onDismissLookup,
            )
        }

        state.zoomedImageUrl?.let { path ->
            ZoomableImageDialog(
                imagePath = path,
                onDismiss = callbacks.onDismissZoomImage,
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun RemoteDownloadGateView(
    book: Book,
    onBack: () -> Unit,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    val isActive = book.downloadState == DownloadState.DOWNLOADING || book.downloadState == DownloadState.QUEUED
    val percent = (book.downloadProgress * PERCENT_SCALE).roundToInt().coerceIn(0, PERCENT_SCALE.toInt())

    Column(modifier = Modifier.fillMaxSize()) {
        ReaderTopBar(
            title = book.effectiveTitle,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Lucide.ArrowLeft, contentDescription = "Back")
                }
            },
        )
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(spacing.lg),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.md),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text =
                        when (book.downloadState) {
                            DownloadState.QUEUED -> "Queued for offline download"
                            DownloadState.DOWNLOADING -> "Downloading ($percent%)"
                            DownloadState.FAILED -> "Download failed"
                            else -> "Download this remote book to read offline"
                        },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (isActive) {
                    LinearProgressIndicator(
                        progress = { book.downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        OutlinedButton(onClick = onPause) { Text("Pause") }
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                } else {
                    Button(onClick = onDownload) {
                        Text(if (book.downloadState == DownloadState.FAILED) "Retry download" else "Download now")
                    }
                }
            }
        }
    }
}

@Composable
private fun TocAndBookmarksSheet(
    tocItems: List<TocItem>,
    bookmarks: List<Bookmark>,
    onSelectToc: (TocItem) -> Unit,
    onSelectBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    var selectedTab by remember { mutableIntStateOf(0) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Contents") })
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Bookmarks (${bookmarks.size})") },
                )
            }
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(TOC_SHEET_HEIGHT_DP.dp)
                        .padding(spacing.sm),
            ) {
                if (selectedTab == 0) {
                    items(tocItems) { item ->
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectToc(item) }
                                    .padding(
                                        start = (item.level * TOC_INDENT_DP).dp,
                                        top = spacing.xs,
                                        bottom = spacing.xs,
                                    ),
                        )
                    }
                } else {
                    items(bookmarks, key = { it.id }) { bookmark ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectBookmark(bookmark) }
                                    .padding(vertical = spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bookmark.chapterTitle.ifBlank { "Bookmark" },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (bookmark.excerpt.isNotBlank()) {
                                    Text(
                                        text = bookmark.excerpt,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(onClick = { onDeleteBookmark(bookmark.id) }) {
                                Icon(Lucide.Trash2, contentDescription = "Delete bookmark")
                            }
                        }
                    }
                }
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    }
}

@Composable
private fun QuickCollectionsDialog(
    currentIds: Set<String>,
    collections: List<BookCollection>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    var selected by remember(currentIds) { mutableStateOf(currentIds) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign collections") },
        text = {
            if (collections.isEmpty()) {
                Text("No collections created yet.")
            } else {
                Column {
                    for (collection in collections) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = collection.id in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + collection.id else selected - collection.id
                                },
                            )
                            Text(collection.name)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selected) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ZoomableImageDialog(
    imagePath: String,
    onDismiss: () -> Unit,
) {
    val semantic = LocalReaderSemanticColors.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val bitmap =
        remember(imagePath) {
            runCatching { BitmapFactory.decodeFile(imagePath)?.asImageBitmap() }.getOrNull()
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(semantic.scrim)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, MAX_IMAGE_ZOOM)
                            offset = if (scale > 1f) offset + pan else Offset.Zero
                        }
                    },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Zoomed publication image",
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y,
                            ),
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp),
            ) {
                Icon(Lucide.X, contentDescription = "Close zoom")
            }
        }
    }
}

private const val DEFAULT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHTNESS = 0.01f
private const val OVERLAY_ALPHA = 0.94f
private const val PERCENT_SCALE = 100.0
private const val TOC_SHEET_HEIGHT_DP = 320
private const val TOC_INDENT_DP = 16
private const val MAX_IMAGE_ZOOM = 5f
