package com.linleon.reader.feature.library

import android.graphics.BitmapFactory
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Cloud
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Library
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.ToolCase
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.BookFormatBadge
import com.linleon.reader.core.ui.components.EmptyStateView
import com.linleon.reader.core.ui.components.ErrorStateView
import com.linleon.reader.core.ui.components.LoadingStateView
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.SourceStateBadge
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverRenderMode
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.LibraryCardDisplayMode
import com.linleon.reader.model.LibraryCardFrameMode
import com.linleon.reader.model.LibraryProgressStyle
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.LibraryViewMode
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import com.linleon.reader.core.ui.R as UiR

/** Visibility and icon state for the Library top-right overflow menu. */
internal data class LibraryOverflowMenuState(
    val showCollections: Boolean,
    val showSources: Boolean,
    val showToolbox: Boolean,
    val showNotes: Boolean,
    val showStats: Boolean,
    val showNewCollection: Boolean,
    val showSettings: Boolean,
) {
    /** Shows `+` only when the menu contains solely scan, import book, import folder, and optionally remote sources. */
    val showPlusIcon: Boolean
        get() = !showCollections && !showToolbox && !showNotes && !showStats && !showNewCollection && !showSettings
}

internal fun computeLibraryOverflowMenuState(
    isTabMode: Boolean,
    showBottomBar: Boolean,
    barItems: Set<String>,
): LibraryOverflowMenuState {
    val activeBarItems = if (showBottomBar) barItems else emptySet()
    val showCollections = isTabMode && "collections" !in activeBarItems
    val showSources = "sources" !in activeBarItems
    val showToolbox = "toolbox" !in activeBarItems
    val showSettings = "settings" !in activeBarItems
    val showStats = "stats" !in activeBarItems && showSettings
    return LibraryOverflowMenuState(
        showCollections = showCollections,
        showSources = showSources,
        showToolbox = showToolbox,
        showNotes = showSettings,
        showStats = showStats,
        showNewCollection = showCollections,
        showSettings = showSettings,
    )
}

/** Callbacks exposed from LibraryScreen to the host activity / navigation layer. */
data class LibraryScreenCallbacks(
    val onOpenBook: (Book) -> Unit,
    val onPickFile: () -> Unit,
    val onPickFolder: () -> Unit,
    val onOpenFileScan: () -> Unit = {},
    val onOpenFolderRules: () -> Unit = {},
    val onSelectFolderConfig: (FolderScanConfig) -> Unit = {},
    val onPreviewFolderScan: (FolderScanConfig) -> Unit = {},
    val onSaveAndScanFolder: (FolderScanConfig) -> Unit = {},
    val onDeleteFolderConfig: (String) -> Unit = {},
    val onDismissFolderDialog: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onDismissAppSettings: () -> Unit = {},
    val onSelectAppLanguage: (String) -> Unit = {},
    val onToggleAutoCheckUpdates: (Boolean) -> Unit = {},
    val onCheckForUpdates: () -> Unit = {},
    val onOpenUpdateUrl: (String) -> Unit = {},
    val onOpenSources: () -> Unit,
    val onOpenToolbox: () -> Unit = {},
    val onOpenNotes: () -> Unit = {},
    val onOpenStats: () -> Unit = {},
    val onOpenBookDetail: (Book) -> Unit = {},
    val onOpenSearch: () -> Unit = {},
    val onSearchTextChanged: (String) -> Unit,
    val onSortOrderChanged: (LibrarySortOrder) -> Unit,
    val onCollectionSelected: (String?) -> Unit,
    val onToggleViewMode: () -> Unit,
    val onCreateCollection: (String) -> Unit,
    val onSaveMetadata: (BookId, String?, String?) -> Unit,
    val onSetCollections: (BookId, Set<String>) -> Unit,
    val onRefreshBook: (BookId) -> Unit,
    val onRemoveBook: (BookId) -> Unit,
    val onDownloadBook: (Book) -> Unit,
    val onDismissStatus: () -> Unit,
)

@Composable
fun LibraryScreen(
    state: LibraryUiState,
    callbacks: LibraryScreenCallbacks,
    modifier: Modifier = Modifier,
    isTabMode: Boolean = false,
    transitionHooks: LibraryTransitionHooks = LibraryTransitionHooks(),
    onRegisterLaunchAnchor: (BookLaunchAnchor) -> Unit = {},
    onMultiSelectChanged: (Boolean) -> Unit = {},
) {
    val spacing = LocalReaderSpacing.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showSearch by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var showCollectionsPickerDialog by remember { mutableStateOf(false) }
    var rootOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var selectionState by remember { mutableStateOf(LibrarySelectionState()) }
    var contextMenuAnchor by remember { mutableStateOf<BookContextMenuAnchor?>(null) }
    val contextMenuProgress = remember { Animatable(0f) }
    var collectionSheetBookIds by remember { mutableStateOf<List<String>?>(null) }
    var deleteConfirmBooks by remember { mutableStateOf<List<Book>?>(null) }

    LaunchedEffect(selectionState.isActive) {
        onMultiSelectChanged(selectionState.isActive)
    }
    DisposableEffect(Unit) {
        onDispose { onMultiSelectChanged(false) }
    }

    BackHandler(enabled = selectionState.isActive && contextMenuAnchor == null) {
        selectionState = LibrarySelectionState()
    }

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        callbacks.onDismissStatus()
    }

    fun openContextMenu(
        book: Book,
        mode: LibraryViewMode,
        coverBounds: Rect,
        rowBounds: Rect?,
        cornerRadiusDp: Float,
    ) {
        if (transitionHooks.activeBookId != null || contextMenuAnchor != null) return
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val anchor =
            BookContextMenuAnchor(
                book = book,
                mode = mode,
                coverBoundsInRoot = coverBounds,
                rowBoundsInRoot = rowBounds,
                cornerRadiusDp = cornerRadiusDp,
                bookmarkCount = state.bookmarkCounts[book.id.value] ?: 0,
                progress = state.bookProgressMap[book.id.value] ?: 0.0,
                showFormat = state.readerSettings.librarySpineShowFormat,
                showRibbons = state.readerSettings.librarySpineShowRibbons,
                coverStyle = state.readerSettings.coverStyleFor(book.id.value),
            )
        scope.launch {
            contextMenuProgress.snapTo(0f)
            contextMenuAnchor = anchor
        }
    }

    fun toggleSelection(book: Book) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        selectionState = toggleBookSelection(selectionState, book.id.value)
    }

    val visibleBookIds = remember(state.books) { state.books.map { it.id.value } }
    val allVisibleSelected =
        visibleBookIds.isNotEmpty() && visibleBookIds.all { it in selectionState.selectedIds }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    rootOriginInRoot = coords.boundsInRoot().topLeft
                },
    ) {
        Scaffold(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p =
                            if (contextMenuAnchor != null) {
                                contextMenuProgress.value.coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        if (p <= 0.0005f) {
                            scaleX = 1f
                            scaleY = 1f
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                renderEffect = null
                            }
                            return@graphicsLayer
                        }
                        val scale = 1f - 0.035f * p
                        scaleX = scale
                        scaleY = scale
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val radiusPx = with(density) { 10.dp.toPx() } * p
                            renderEffect =
                                if (radiusPx > 0.4f) {
                                    BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
                                } else {
                                    null
                                }
                        }
                    },
            snackbarHost = { QuietSnackbarHost(snackbarHostState) },
            topBar = {
                if (selectionState.isActive) {
                    LibraryMultiSelectTopBar(
                        selectedCount = selectionState.count,
                        allVisibleSelected = allVisibleSelected,
                        onExit = { selectionState = LibrarySelectionState() },
                        onToggleSelectAll = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            selectionState = toggleSelectAll(selectionState, visibleBookIds)
                        },
                    )
                } else {
                    ReaderTopBar(
                        title = stringResource(UiR.string.library_title),
                        actions = {
                            IconButton(onClick = callbacks.onOpenSearch) {
                                Icon(
                                    imageVector = Lucide.Search,
                                    contentDescription = stringResource(UiR.string.library_search_cd),
                                )
                            }
                            IconButton(onClick = callbacks.onToggleViewMode) {
                                Icon(
                                    imageVector =
                                        when (state.viewMode) {
                                            LibraryViewMode.GRID -> Lucide.List
                                            LibraryViewMode.LIST -> Lucide.Library
                                            LibraryViewMode.SPINE_SHELF -> Lucide.LayoutGrid
                                        },
                                    contentDescription = stringResource(UiR.string.library_switch_layout_cd),
                                )
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(
                                        Lucide.ArrowUpDown,
                                        contentDescription = stringResource(UiR.string.library_sort_books_cd),
                                    )
                                }
                                SortDropdownMenu(
                                    expanded = showSortMenu,
                                    current = state.query.sortOrder,
                                    onDismiss = { showSortMenu = false },
                                    onSelect = {
                                        showSortMenu = false
                                        callbacks.onSortOrderChanged(it)
                                    },
                                )
                            }
                            Box {
                                val overflowState =
                                    computeLibraryOverflowMenuState(
                                        isTabMode = isTabMode,
                                        showBottomBar = state.readerSettings.showLibraryBottomBar,
                                        barItems = state.readerSettings.libraryBarItems,
                                    )
                                val showPlusIcon = overflowState.showPlusIcon
                                IconButton(onClick = { showOverflowMenu = true }) {
                                    Icon(
                                        imageVector = if (showPlusIcon) Lucide.Plus else Lucide.EllipsisVertical,
                                        contentDescription =
                                            stringResource(
                                                if (showPlusIcon) {
                                                    UiR.string.library_add_book_or_folder_cd
                                                } else {
                                                    UiR.string.library_more_actions_cd
                                                },
                                            ),
                                    )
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
                                        text = { Text(stringResource(UiR.string.library_file_scan)) },
                                        leadingIcon = { Icon(Lucide.FolderOpen, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            callbacks.onOpenFileScan()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(UiR.string.import_book)) },
                                        leadingIcon = { Icon(Lucide.FilePlus, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            callbacks.onPickFile()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(UiR.string.import_folder)) },
                                        leadingIcon = { Icon(Lucide.FolderPlus, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            callbacks.onPickFolder()
                                        },
                                    )
                                    if (overflowState.showCollections) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(UiR.string.nav_collections)) },
                                            leadingIcon = { Icon(Lucide.FolderOpen, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                showCollectionsPickerDialog = true
                                            },
                                        )
                                    }
                                    if (overflowState.showSources) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(UiR.string.remote_sources)) },
                                            leadingIcon = { Icon(Lucide.Cloud, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                callbacks.onOpenSources()
                                            },
                                        )
                                    }
                                    if (overflowState.showToolbox) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(UiR.string.nav_toolbox)) },
                                            leadingIcon = { Icon(Lucide.ToolCase, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                callbacks.onOpenToolbox()
                                            },
                                        )
                                    }
                                    if (overflowState.showNotes) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(UiR.string.notes_title)) },
                                            leadingIcon = { Icon(Lucide.Pencil, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                callbacks.onOpenNotes()
                                            },
                                        )
                                    }
                                    if (overflowState.showStats) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(UiR.string.stats_title)) },
                                            leadingIcon = { Icon(Lucide.Clock, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                callbacks.onOpenStats()
                                            },
                                        )
                                    }
                                    if (overflowState.showNewCollection) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(UiR.string.new_collection)) },
                                            leadingIcon = { Icon(Lucide.Plus, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                showCreateCollectionDialog = true
                                            },
                                        )
                                    }
                                    if (overflowState.showSettings) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(UiR.string.settings_and_updates)) },
                                            leadingIcon = { Icon(Lucide.Settings, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                callbacks.onOpenAppSettings()
                                            },
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            },
            bottomBar = {
                if (selectionState.isActive) {
                    LibraryMultiSelectActionBar(
                        selection = selectionState,
                        onAddToCollection = {
                            collectionSheetBookIds = selectionState.selectedIds.toList()
                        },
                        onOpenDetails = {
                            val singleId =
                                selectionState.selectedIds.firstOrNull()
                                    ?: return@LibraryMultiSelectActionBar
                            val book =
                                state.books.firstOrNull { it.id.value == singleId }
                                    ?: return@LibraryMultiSelectActionBar
                            selectionState = LibrarySelectionState()
                            callbacks.onOpenBookDetail(book)
                        },
                        onRemove = {
                            val targets = state.books.filter { it.id.value in selectionState.selectedIds }
                            if (targets.isNotEmpty()) {
                                deleteConfirmBooks = targets
                            }
                        },
                    )
                } else if (!isTabMode && state.readerSettings.showLibraryBottomBar) {
                    LibraryBottomBar(
                        enabledItems = state.readerSettings.libraryBarItems,
                        activeKey = "library",
                        onLibrary = { callbacks.onCollectionSelected(null) },
                        onCollections = { showCollectionsPickerDialog = true },
                        onSources = callbacks.onOpenSources,
                        onToolbox = callbacks.onOpenToolbox,
                        onStats = callbacks.onOpenStats,
                        onSettings = callbacks.onOpenAppSettings,
                    )
                }
            },
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
            ) {
                if (state.isImporting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (showSearch && !selectionState.isActive) {
                    QuietSearchBox(
                        value = state.query.searchText,
                        onValueChange = callbacks.onSearchTextChanged,
                        placeholder = stringResource(UiR.string.library_search_placeholder),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.md, vertical = spacing.xs),
                    )
                }
                if (!selectionState.isActive) {
                    CollectionChipsBar(
                        collections = state.collections,
                        selectedId = state.query.selectedCollectionId,
                        onSelect = callbacks.onCollectionSelected,
                        onCreateClick = { showCreateCollectionDialog = true },
                    )
                }
                LibraryContentBody(
                    state = state,
                    transitionHooks = transitionHooks,
                    selectionMode = selectionState.isActive,
                    selectedIds = selectionState.selectedIds,
                    contextHiddenBookId = contextMenuAnchor?.book?.id?.value,
                    onRegisterLaunchAnchor = onRegisterLaunchAnchor,
                    onBookClick = { book ->
                        if (selectionState.isActive) {
                            toggleSelection(book)
                        } else if (book.isLocallyReadable) {
                            callbacks.onOpenBook(book)
                        } else if (book.isRemote) {
                            callbacks.onDownloadBook(book)
                        } else {
                            callbacks.onRefreshBook(book.id)
                        }
                    },
                    onBookLongPressWithBounds = { book, mode, coverBounds, rowBounds, cornerRadiusDp ->
                        if (selectionState.isActive) {
                            toggleSelection(book)
                        } else {
                            openContextMenu(book, mode, coverBounds, rowBounds, cornerRadiusDp)
                        }
                    },
                    onImportClick = callbacks.onPickFile,
                    onRetry = callbacks.onDismissStatus,
                )
            }
        }

        val activeAnchor = contextMenuAnchor
        if (activeAnchor != null) {
            LibraryBookContextMenuOverlay(
                anchor = activeAnchor,
                collections = state.collections,
                rootOriginInRoot = rootOriginInRoot,
                progress = contextMenuProgress,
                onDismissComplete = { contextMenuAnchor = null },
                onOpenDetails = { book -> callbacks.onOpenBookDetail(book) },
                onAddToCollection = { book -> collectionSheetBookIds = listOf(book.id.value) },
                onSelectMultiple = { book ->
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    selectionState = enterMultiSelectWith(book.id.value)
                },
                onRemove = { book -> deleteConfirmBooks = listOf(book) },
            )
        }
    }

    val activeCollectionIds = collectionSheetBookIds
    if (activeCollectionIds != null) {
        val targetBooks =
            remember(activeCollectionIds, state.books) {
                val idSet = activeCollectionIds.toSet()
                state.books.filter { it.id.value in idSet }
            }
        if (targetBooks.isNotEmpty()) {
            LibraryCollectionBottomSheet(
                targetBooks = targetBooks,
                collections = state.collections,
                onToggleCollection = { collectionId, assign ->
                    targetBooks.forEach { book ->
                        val next = computeBatchCollectionAssignment(book.collectionIds, collectionId, assign)
                        callbacks.onSetCollections(book.id, next)
                    }
                },
                onCreateCollection = callbacks.onCreateCollection,
                onDismiss = { collectionSheetBookIds = null },
            )
        } else {
            LaunchedEffect(activeCollectionIds) {
                collectionSheetBookIds = null
            }
        }
    }

    val pendingDeleteBooks = deleteConfirmBooks
    if (pendingDeleteBooks != null && pendingDeleteBooks.isNotEmpty()) {
        LibraryDeleteConfirmSheet(
            targetBooks = pendingDeleteBooks,
            onConfirm = {
                deleteConfirmBooks = null
                pendingDeleteBooks.forEach { book -> callbacks.onRemoveBook(book.id) }
                if (selectionState.isActive) {
                    selectionState = LibrarySelectionState()
                }
            },
            onDismiss = { deleteConfirmBooks = null },
        )
    }

    if (showCollectionsPickerDialog) {
        AlertDialog(
            onDismissRequest = { showCollectionsPickerDialog = false },
            title = { Text(stringResource(UiR.string.nav_collections)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ActionDialogRow(
                        icon = Lucide.Library,
                        label = stringResource(UiR.string.library_all_books),
                        onClick = {
                            callbacks.onCollectionSelected(null)
                            showCollectionsPickerDialog = false
                        },
                    )
                    for (collection in state.collections) {
                        ActionDialogRow(
                            icon = Lucide.FolderOpen,
                            label = collection.name,
                            onClick = {
                                callbacks.onCollectionSelected(collection.id)
                                showCollectionsPickerDialog = false
                            },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ActionDialogRow(
                        icon = Lucide.Plus,
                        label = stringResource(UiR.string.new_collection),
                        onClick = {
                            showCollectionsPickerDialog = false
                            showCreateCollectionDialog = true
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showCollectionsPickerDialog = false }) {
                    Text(stringResource(UiR.string.action_close))
                }
            },
        )
    }

    if (showCreateCollectionDialog) {
        CreateCollectionDialog(
            onDismiss = { showCreateCollectionDialog = false },
            onCreate = { name ->
                showCreateCollectionDialog = false
                callbacks.onCreateCollection(name)
            },
        )
    }

    val activeFolder = state.activeFolderConfig
    if (state.showFolderScanDialog && activeFolder != null) {
        FolderScanDialog(
            initialConfig = activeFolder,
            savedConfigs = state.folderScanConfigs,
            preview = state.folderScanPreview,
            onSelectSaved = callbacks.onSelectFolderConfig,
            onPreview = callbacks.onPreviewFolderScan,
            onSaveAndScan = callbacks.onSaveAndScanFolder,
            onDeleteConfig = callbacks.onDeleteFolderConfig,
            onAddFolder = callbacks.onPickFolder,
            onDismiss = callbacks.onDismissFolderDialog,
        )
    }

    if (state.showAppSettingsDialog) {
        AppSettingsDialog(
            selectedLanguageTag = state.appLanguageTag,
            updateState = state.updateState,
            onSelectLanguage = callbacks.onSelectAppLanguage,
            onToggleAutoCheckUpdates = callbacks.onToggleAutoCheckUpdates,
            onCheckForUpdates = callbacks.onCheckForUpdates,
            onOpenUpdateUrl = callbacks.onOpenUpdateUrl,
            onDismiss = callbacks.onDismissAppSettings,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryContentBody(
    state: LibraryUiState,
    transitionHooks: LibraryTransitionHooks,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    contextHiddenBookId: String?,
    onRegisterLaunchAnchor: (BookLaunchAnchor) -> Unit,
    onBookClick: (Book) -> Unit,
    onBookLongPressWithBounds: (Book, LibraryViewMode, Rect, Rect?, Float) -> Unit,
    onImportClick: () -> Unit,
    onRetry: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    // The reader's persisted last-opened timestamp can arrive after the lift starts.
    // Present the tapped book at its eventual sorted position immediately. Once storage
    // catches up, this list has the same IDs in the same order and does not move again.
    val liftingBookId =
        transitionHooks.activeBookId?.takeIf {
            state.readerSettings.animateBookOpenTransition &&
                state.query.sortOrder == LibrarySortOrder.LAST_OPENED
        }
    val presentedBooks =
        remember(state.books, liftingBookId) {
            val index = state.books.indexOfFirst { it.id.value == liftingBookId }
            if (index <= 0) {
                state.books
            } else {
                listOf(state.books[index]) + state.books.filterIndexed { i, _ -> i != index }
            }
        }
    when {
        state.isLoading -> LoadingStateView(stringResource(UiR.string.library_loading))
        state.errorMessage != null && state.books.isEmpty() ->
            ErrorStateView(
                message = state.errorMessage,
                retryLabel = stringResource(UiR.string.action_dismiss),
                onRetry = onRetry,
            )
        state.books.isEmpty() -> {
            val isFiltered = state.query.searchText.isNotBlank() || state.query.selectedCollectionId != null
            EmptyStateView(
                title =
                    if (isFiltered) {
                        stringResource(UiR.string.library_no_match)
                    } else {
                        stringResource(UiR.string.library_empty)
                    },
                actionLabel = if (isFiltered) null else stringResource(UiR.string.library_import_cta),
                onAction = if (isFiltered) null else onImportClick,
            )
        }
        state.viewMode == LibraryViewMode.GRID -> {
            val settings = state.readerSettings
            val visuals = resolveLibraryCardVisuals(settings, isList = false)
            val fixedCols = settings.sanitizedLibraryGridColumns
            val gridCells =
                if (fixedCols > 0) {
                    GridCells.Fixed(fixedCols)
                } else {
                    GridCells.Adaptive(minSize = 148.dp)
                }
            val gridGap = if (fixedCols >= 3) spacing.xs else spacing.sm
            val gridState = rememberLazyGridState()
            LaunchedEffect(liftingBookId) {
                if (liftingBookId != null && gridState.firstVisibleItemIndex == 0) {
                    gridState.requestScrollToItem(0, gridState.firstVisibleItemScrollOffset)
                }
            }
            LazyVerticalGrid(
                state = gridState,
                columns = gridCells,
                contentPadding = PaddingValues(spacing.md),
                horizontalArrangement = Arrangement.spacedBy(gridGap),
                verticalArrangement = Arrangement.spacedBy(gridGap),
            ) {
                items(presentedBooks, key = { it.id.value }) { book ->
                    val isTargetBook = transitionHooks.activeBookId == book.id.value
                    BookGridCard(
                        book = book,
                        visuals = visuals,
                        progress = if (visuals.showProgress) state.bookProgressMap[book.id.value] else null,
                        compactGrid = fixedCols >= 3,
                        modifier =
                            Modifier.animateItem(
                                fadeInSpec = null,
                                fadeOutSpec = null,
                                placementSpec =
                                    if (state.readerSettings.animateBookOpenTransition &&
                                        state.query.sortOrder == LibrarySortOrder.LAST_OPENED
                                    ) {
                                        tween(420)
                                    } else {
                                        null
                                    },
                            ),
                        hideCoverProvider = {
                            (isTargetBook && transitionHooks.hideTappedItemProvider()) ||
                                contextHiddenBookId == book.id.value
                        },
                        selectionMode = selectionMode,
                        selected = book.id.value in selectedIds,
                        onCoverBoundsChanged = { coords ->
                            onRegisterLaunchAnchor(
                                BookLaunchAnchor(
                                    bookId = book.id.value,
                                    mode = LibraryViewMode.GRID,
                                    boundsInRoot = coords.boundsInRoot(),
                                    slot = WeakReference(coords),
                                    cornerRadiusDp = book.faceRadius(visuals.coverRadiusDp.toFloat()),
                                    compact = fixedCols >= 3 && visuals.showTitle,
                                    progressOnCover = visuals.showProgress && visuals.progressStyle != LibraryProgressStyle.BADGE,
                                ),
                            )
                        },
                        coverStyle = state.readerSettings.coverStyleFor(book.id.value),
                        onClick = { onBookClick(book) },
                        onLongClick = {},
                        onLongClickWithBounds = { coverBounds ->
                            onBookLongPressWithBounds(
                                book,
                                LibraryViewMode.GRID,
                                coverBounds,
                                null,
                                book.faceRadius(visuals.coverRadiusDp.toFloat()),
                            )
                        },
                    )
                }
            }
        }
        state.viewMode == LibraryViewMode.SPINE_SHELF -> {
            val settings = state.readerSettings
            BookshelfSpineView(
                books = presentedBooks,
                bookProgressMap = state.bookProgressMap,
                bookmarkCounts = state.bookmarkCounts,
                onBookClick = onBookClick,
                onBookLongPress = {},
                onBookLongPressWithBounds = { book, spineBounds ->
                    onBookLongPressWithBounds(book, LibraryViewMode.SPINE_SHELF, spineBounds, null, 10f)
                },
                bookCoverStyles = settings.bookCoverStyles,
                spineWidth = settings.librarySpineWidth,
                showRibbons = settings.librarySpineShowRibbons,
                showFormat = settings.librarySpineShowFormat,
                showProgress = settings.librarySpineShowProgress,
                animateReordering =
                    settings.animateBookOpenTransition &&
                        state.query.sortOrder == LibrarySortOrder.LAST_OPENED,
                selectionMode = selectionMode,
                selectedIds = selectedIds,
                contextHiddenBookId = contextHiddenBookId,
                transitionHooks = transitionHooks,
                onRegisterLaunchAnchor = onRegisterLaunchAnchor,
            )
        }
        else -> {
            val visuals = resolveLibraryCardVisuals(state.readerSettings, isList = true)
            val thumbRadiusDp = (visuals.coverRadiusDp * 0.6f).toInt().coerceIn(2, 12).toFloat()
            val listState = rememberLazyListState()
            LaunchedEffect(liftingBookId) {
                if (liftingBookId != null && listState.firstVisibleItemIndex == 0) {
                    listState.requestScrollToItem(0, listState.firstVisibleItemScrollOffset)
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                items(presentedBooks, key = { it.id.value }) { book ->
                    val isTargetBook = transitionHooks.activeBookId == book.id.value
                    val isTargetListBook = isTargetBook && transitionHooks.activeMode == LibraryViewMode.LIST
                    BookListRow(
                        book = book,
                        visuals = visuals,
                        progress = if (visuals.showProgress) state.bookProgressMap[book.id.value] else null,
                        modifier =
                            Modifier.animateItem(
                                fadeInSpec = null,
                                fadeOutSpec = null,
                                placementSpec =
                                    if (state.readerSettings.animateBookOpenTransition &&
                                        state.query.sortOrder == LibrarySortOrder.LAST_OPENED
                                    ) {
                                        tween(420)
                                    } else {
                                        null
                                    },
                            ),
                        hideCoverProvider = { isTargetBook && transitionHooks.hideTappedItemProvider() },
                        hideRowProvider = { contextHiddenBookId == book.id.value },
                        selectionMode = selectionMode,
                        selected = book.id.value in selectedIds,
                        titleExitProgressProvider =
                            if (isTargetListBook) {
                                transitionHooks.listTitleExitProgressProvider
                            } else {
                                { 0f }
                            },
                        onCoverBoundsChanged = { coords ->
                            onRegisterLaunchAnchor(
                                BookLaunchAnchor(
                                    bookId = book.id.value,
                                    mode = LibraryViewMode.LIST,
                                    boundsInRoot = coords.boundsInRoot(),
                                    slot = WeakReference(coords),
                                    cornerRadiusDp = book.faceRadius(thumbRadiusDp),
                                    compact = true,
                                    progressOnCover = visuals.showProgress && visuals.progressStyle != LibraryProgressStyle.BADGE,
                                ),
                            )
                        },
                        coverStyle = state.readerSettings.coverStyleFor(book.id.value),
                        onClick = { onBookClick(book) },
                        onLongClick = {},
                        onLongClickWithBounds = { coverBounds, rowBounds ->
                            onBookLongPressWithBounds(
                                book,
                                LibraryViewMode.LIST,
                                coverBounds,
                                rowBounds,
                                book.faceRadius(thumbRadiusDp),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionChipsBar(
    collections: List<BookCollection>,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    onCreateClick: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        item(key = "all") {
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.95f else 1f,
                animationSpec = tween(durationMillis = 120, easing = CardPressEasing),
                label = "chipScaleAll",
            )
            QuietChoicePill(
                label = stringResource(UiR.string.library_all),
                selected = selectedId == null,
                onClick = { onSelect(null) },
                interactionSource = interaction,
                modifier =
                    Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
        items(collections, key = { it.id }) { collection ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.95f else 1f,
                animationSpec = tween(durationMillis = 120, easing = CardPressEasing),
                label = "chipScaleCol",
            )
            QuietChoicePill(
                label = "${collection.name} (${collection.bookCount})",
                selected = selectedId == collection.id,
                onClick = { onSelect(if (selectedId == collection.id) null else collection.id) },
                interactionSource = interaction,
                modifier =
                    Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
        item(key = "add_collection") {
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.95f else 1f,
                animationSpec = tween(durationMillis = 120, easing = CardPressEasing),
                label = "chipScaleAdd",
            )
            QuietChoicePill(
                label = stringResource(UiR.string.library_add_collection),
                selected = false,
                onClick = onCreateClick,
                interactionSource = interaction,
                modifier =
                    Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
    }
}

internal data class LibraryCardVisuals(
    val showTitle: Boolean,
    val showAuthor: Boolean,
    val showFormat: Boolean,
    val showStatus: Boolean,
    val showProgress: Boolean,
    val showReadTime: Boolean,
    val frameless: Boolean,
    val coverAspectRatio: Float,
    val coverRadiusDp: Int,
    val progressStyle: LibraryProgressStyle,
)

internal fun resolveLibraryCardVisuals(
    settings: ReaderSettings,
    isList: Boolean,
): LibraryCardVisuals {
    val displayMode = settings.effectiveLibraryDisplayMode(isList = isList)
    val items = settings.effectiveLibraryItems(isList = isList)
    val showTitle =
        displayMode == LibraryCardDisplayMode.TITLE_ONLY ||
            (displayMode == LibraryCardDisplayMode.CUSTOM && "title" in items)
    val showAuthor = displayMode == LibraryCardDisplayMode.CUSTOM && "author" in items
    val showFormat = displayMode == LibraryCardDisplayMode.CUSTOM && "format" in items
    val showStatus = displayMode == LibraryCardDisplayMode.CUSTOM && "status" in items
    val showProgress = displayMode == LibraryCardDisplayMode.CUSTOM && "progress" in items
    val showReadTime = displayMode == LibraryCardDisplayMode.CUSTOM && "read_time" in items
    val progressStyle = settings.libraryProgressStyle
    val showsBadgeInMetaRow =
        showFormat ||
            showStatus ||
            showReadTime ||
            (showProgress && progressStyle != LibraryProgressStyle.BAR)
    val lineCount =
        (if (showTitle) 1 else 0) +
            (if (showAuthor) 1 else 0) +
            (if (showsBadgeInMetaRow) 1 else 0)
    val frameless =
        when (settings.effectiveLibraryFrameMode(isList = isList)) {
            LibraryCardFrameMode.FRAMELESS -> true
            LibraryCardFrameMode.CARD -> false
            LibraryCardFrameMode.AUTO -> lineCount <= 1
        }
    return LibraryCardVisuals(
        showTitle = showTitle,
        showAuthor = showAuthor,
        showFormat = showFormat,
        showStatus = showStatus,
        showProgress = showProgress,
        showReadTime = showReadTime,
        frameless = frameless,
        coverAspectRatio = settings.libraryCoverRatio.ratio,
        coverRadiusDp = settings.sanitizedLibraryCoverRadiusDp,
        progressStyle = progressStyle,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookGridCard(
    book: Book,
    visuals: LibraryCardVisuals,
    progress: Double?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    compactGrid: Boolean = false,
    coverStyle: BookCoverStyle = BookCoverStyle(),
    selectionMode: Boolean = false,
    selected: Boolean = false,
    hideCoverProvider: () -> Boolean = { false },
    onCoverBoundsChanged: (LayoutCoordinates) -> Unit = {},
    onLongClickWithBounds: ((Rect) -> Unit)? = null,
) {
    val spacing = LocalReaderSpacing.current
    val readTimeLabel = if (visuals.showReadTime) book.formattedReadingTime else null
    val showProgressBadge = progress != null && visuals.progressStyle != LibraryProgressStyle.BAR
    val showProgressBar = progress != null && visuals.progressStyle != LibraryProgressStyle.BADGE
    val hasBadgeRow = visuals.showFormat || visuals.showStatus || showProgressBadge || readTimeLabel != null
    val hasAnyText = visuals.showTitle || visuals.showAuthor || hasBadgeRow
    val coverRadius = book.faceRadius(visuals.coverRadiusDp.toFloat()).dp
    val cardRadius = (visuals.coverRadiusDp + 4).coerceAtLeast(4).dp
    val cardShape = if (visuals.frameless) RectangleShape else RoundedCornerShape(cardRadius)
    val cardInteraction = remember { MutableInteractionSource() }
    val isCardPressed by cardInteraction.collectIsPressedAsState()
    var latestCoverBounds by remember { mutableStateOf(Rect.Zero) }
    val cardScale by animateFloatAsState(
        targetValue =
            when {
                isCardPressed -> 0.965f
                selectionMode && selected -> 0.965f
                else -> 1f
            },
        animationSpec = tween(durationMillis = 180, easing = CardPressEasing),
        label = "cardScale",
    )
    Surface(
        shape = cardShape,
        color = if (visuals.frameless) Color.Transparent else MaterialTheme.colorScheme.surface,
        border =
            when {
                !visuals.frameless && selectionMode && selected ->
                    BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                visuals.frameless -> null
                else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
        modifier =
            modifier
                .fillMaxWidth()
                .clip(cardShape)
                .combinedClickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = onClick,
                    onLongClick = {
                        if (onLongClickWithBounds != null) {
                            onLongClickWithBounds(latestCoverBounds)
                        } else {
                            onLongClick()
                        }
                    },
                ).graphicsLayer {
                    scaleX = cardScale
                    scaleY = cardScale
                }.semantics { contentDescription = book.effectiveTitle },
    ) {
        val contentPadding =
            when {
                visuals.frameless -> 0.dp
                compactGrid -> 6.dp
                else -> spacing.xs
            }
        Column(modifier = Modifier.padding(contentPadding)) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(visuals.coverAspectRatio),
            ) {
                BookCoverThumbnail(
                    book = book,
                    compact = compactGrid && visuals.showTitle,
                    cornerRadius = coverRadius,
                    progressBar = if (showProgressBar) progress.toFloat() else null,
                    coverStyle = coverStyle,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { coords ->
                                latestCoverBounds = coords.boundsInRoot()
                                if (!isCardPressed) onCoverBoundsChanged(coords)
                            }.graphicsLayer { alpha = if (hideCoverProvider()) 0f else 1f }
                            .clip(RoundedCornerShape(coverRadius))
                            .then(
                                if (visuals.frameless && selectionMode && selected) {
                                    Modifier.border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(coverRadius),
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                )
                if (selectionMode) {
                    LibrarySelectionBadge(
                        selected = selected,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp),
                    )
                }
            }
            if (hasAnyText) {
                Spacer(Modifier.height(if (compactGrid) 5.dp else spacing.xs))
            }
            if (visuals.showTitle) {
                Text(
                    text = book.effectiveTitle,
                    style = if (compactGrid) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    minLines = if (visuals.frameless || compactGrid) 1 else 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (visuals.showAuthor) {
                Text(
                    text = book.effectiveAuthor,
                    style = if (compactGrid) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    minLines = 1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (hasBadgeRow) {
                Spacer(Modifier.height(if (compactGrid) 4.dp else 6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        if (visuals.showFormat) BookFormatBadge(book.format)
                        if (visuals.showStatus) SourceStateBadge(book.downloadState, book.accessRevoked)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (readTimeLabel != null) {
                            Text(
                                text = readTimeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (showProgressBadge) {
                            ReadProgressBadge(progress)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookListRow(
    book: Book,
    visuals: LibraryCardVisuals,
    progress: Double?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverStyle: BookCoverStyle = BookCoverStyle(),
    selectionMode: Boolean = false,
    selected: Boolean = false,
    hideCoverProvider: () -> Boolean = { false },
    hideRowProvider: () -> Boolean = { false },
    titleExitProgressProvider: () -> Float = { 0f },
    onCoverBoundsChanged: (LayoutCoordinates) -> Unit = {},
    onLongClickWithBounds: ((Rect, Rect) -> Unit)? = null,
) {
    val spacing = LocalReaderSpacing.current
    val readTimeLabel = if (visuals.showReadTime) book.formattedReadingTime else null
    val showProgressBadge = progress != null && visuals.progressStyle != LibraryProgressStyle.BAR
    val showProgressBar = progress != null && visuals.progressStyle != LibraryProgressStyle.BADGE
    val hasBadgeRow = visuals.showFormat || visuals.showStatus || showProgressBadge || readTimeLabel != null
    val thumbRadius = book.faceRadius((visuals.coverRadiusDp * 0.6f).toInt().coerceIn(2, 12).toFloat()).dp
    val rowRadius = (visuals.coverRadiusDp + 2).coerceAtLeast(4).dp
    val rowShape =
        if (visuals.frameless && !(selectionMode && selected)) {
            RectangleShape
        } else {
            RoundedCornerShape(rowRadius)
        }
    val thumbHeight = 74.dp
    val thumbWidth = (74f * visuals.coverAspectRatio).coerceIn(44f, 64f).dp
    val rowInteraction = remember { MutableInteractionSource() }
    val isRowPressed by rowInteraction.collectIsPressedAsState()
    var latestCoverBounds by remember { mutableStateOf(Rect.Zero) }
    var latestRowBounds by remember { mutableStateOf(Rect.Zero) }
    val rowScale by animateFloatAsState(
        targetValue =
            when {
                isRowPressed -> 0.975f
                selectionMode && selected -> 0.985f
                else -> 1f
            },
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "rowScale",
    )
    Surface(
        shape = rowShape,
        color =
            when {
                selectionMode && selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                visuals.frameless -> Color.Transparent
                else -> MaterialTheme.colorScheme.surface
            },
        border =
            when {
                selectionMode && selected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                visuals.frameless -> null
                else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
        modifier =
            modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    latestRowBounds = coords.boundsInRoot()
                }.clip(rowShape)
                .combinedClickable(
                    interactionSource = rowInteraction,
                    indication = null,
                    onClick = onClick,
                    onLongClick = {
                        if (onLongClickWithBounds != null) {
                            onLongClickWithBounds(latestCoverBounds, latestRowBounds)
                        } else {
                            onLongClick()
                        }
                    },
                ).graphicsLayer {
                    scaleX = rowScale
                    scaleY = rowScale
                    alpha = if (hideRowProvider()) 0f else 1f
                },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(if (visuals.frameless) 2.dp else spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCoverThumbnail(
                book = book,
                compact = true,
                cornerRadius = thumbRadius,
                progressBar = if (showProgressBar) progress.toFloat() else null,
                coverStyle = coverStyle,
                modifier =
                    Modifier
                        .size(width = thumbWidth, height = thumbHeight)
                        .onGloballyPositioned { coords ->
                            latestCoverBounds = coords.boundsInRoot()
                            if (!isRowPressed) onCoverBoundsChanged(coords)
                        }.graphicsLayer { alpha = if (hideCoverProvider()) 0f else 1f }
                        .clip(RoundedCornerShape(thumbRadius)),
            )
            Spacer(Modifier.width(spacing.sm))
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .graphicsLayer {
                            val exit = titleExitProgressProvider().coerceIn(0f, 1f)
                            if (exit > 0.0001f) {
                                alpha = 1f - exit
                                translationX = 12.dp.toPx() * exit
                            }
                        },
            ) {
                if (visuals.showTitle) {
                    Text(
                        text = book.effectiveTitle,
                        style = MaterialTheme.typography.titleMedium,
                        minLines = 1,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (visuals.showAuthor) {
                    Text(
                        text = book.effectiveAuthor,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasBadgeRow) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                            if (visuals.showFormat) BookFormatBadge(book.format)
                            if (visuals.showStatus) SourceStateBadge(book.downloadState, book.accessRevoked)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (readTimeLabel != null) {
                                Text(
                                    text = readTimeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (showProgressBadge) {
                                ReadProgressBadge(progress)
                            }
                        }
                    }
                }
            }
            if (selectionMode) {
                Spacer(Modifier.width(spacing.xs))
                LibrarySelectionBadge(selected = selected)
            }
        }
    }
}

@Composable
private fun ReadProgressBadge(progress: Double) {
    val pct = (progress.coerceIn(0.0, 1.0) * 100.0).toInt()
    Text(
        text = "$pct%",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Medium,
    )
}

private object CoverBitmapCache {
    private val cache = android.util.LruCache<String, ImageBitmap>(48)

    fun get(path: String): ImageBitmap? = cache.get(path)

    fun put(
        path: String,
        bitmap: ImageBitmap,
    ) {
        cache.put(path, bitmap)
    }
}

private fun Book.faceRadius(radius: Float): Float = radius

@Composable
fun BookCoverThumbnail(
    book: Book,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    cornerRadius: Dp = if (compact) 6.dp else 10.dp,
    progressBar: Float? = null,
    coverStyle: BookCoverStyle = BookCoverStyle(),
) {
    val coverPath = book.effectiveCoverPath
    // Fast in-memory LRU hit avoids main-thread BitmapFactory stalls when returning to Library.
    var bitmap by remember(coverPath) {
        mutableStateOf(coverPath?.let(CoverBitmapCache::get))
    }
    LaunchedEffect(coverPath) {
        if (coverPath != null && bitmap == null) {
            val decoded =
                withContext(Dispatchers.IO) {
                    runCatching { BitmapFactory.decodeFile(coverPath)?.asImageBitmap() }.getOrNull()
                }
            if (decoded != null) {
                CoverBitmapCache.put(coverPath, decoded)
                bitmap = decoded
            }
        }
    }
    val loadedBitmap = bitmap
    val sheet = book.format == BookFormat.PDF
    val forceGenerated = coverStyle.renderMode == BookCoverRenderMode.GENERATED
    val showArtwork = !forceGenerated && (loadedBitmap != null || sheet)
    val paint = MaterialTheme.colorScheme
    Box(modifier = modifier.clip(RoundedCornerShape(cornerRadius))) {
        if (showArtwork) {
            // Keep all four page margins and any original jacket lettering. No foil over artwork.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(if (sheet) paint.surface else paint.surfaceContainerHigh)
                        .drawWithCache {
                            val crease = size.width * if (sheet) 0.025f else 0.075f
                            val depth =
                                Brush.horizontalGradient(
                                    0f to paint.scrim.copy(alpha = if (sheet) 0.14f else 0.30f),
                                    0.42f to Color.Transparent,
                                    0.68f to paint.scrim.copy(alpha = if (sheet) 0.04f else 0.19f),
                                    1f to Color.Transparent,
                                    endX = crease,
                                )
                            onDrawWithContent {
                                drawContent()
                                drawRect(depth, size = Size(crease, size.height))
                                drawRoundRect(
                                    color = paint.scrim,
                                    alpha = 0.15f,
                                    cornerRadius = CornerRadius(cornerRadius.toPx()),
                                    style = Stroke(1.dp.toPx()),
                                )
                            }
                        },
                contentAlignment = Alignment.Center,
            ) {
                if (loadedBitmap != null) {
                    Image(
                        bitmap = loadedBitmap,
                        contentDescription = book.effectiveTitle,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        book.effectiveTitle,
                        modifier = Modifier.padding(6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = paint.onSurface,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            val palette = LocalReaderSemanticColors.current.coverPalette
            val (defaultPaper, defaultInk) =
                if (palette.isEmpty()) {
                    paint.primaryContainer to paint.onPrimaryContainer
                } else {
                    palette[
                        book.id.value
                            .hashCode()
                            .mod(palette.size),
                    ]
                }
            val customHex = coverStyle.sanitizedColorHex
            val (paper, autoInk) =
                if (customHex != null) {
                    val customBg = QuietReaderPalettes.parseHexColor(customHex)
                    val customInk =
                        QuietReaderPalettes.parseHexColor(BookCoverColorPresets.contrastInkHex(customHex))
                    customBg to customInk
                } else {
                    defaultPaper to defaultInk
                }
            val ink = coverStyle.sanitizedTextColorHex?.let(QuietReaderPalettes::parseHexColor) ?: autoInk
            ClothboundGeneratedCover(
                book = book,
                bgColor = paper,
                fgColor = ink,
                compact = compact,
                material = coverStyle.material,
            )
        }
        if (progressBar != null) {
            val fraction = progressBar.coerceIn(0f, 1f)
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(if (compact) 3.dp else 4.dp)
                        .background(Color.Black.copy(alpha = 0.28f)),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

/** Public reusable bottom tab bar for both Library-only mode and the persistent MainTabShell. */
@Composable
fun LibraryBottomBar(
    enabledItems: Set<String>,
    onLibrary: () -> Unit,
    onCollections: () -> Unit,
    onSources: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    activeKey: String = "library",
    onToolbox: () -> Unit = {},
    onStats: () -> Unit = {},
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibraryBarItem(
                    icon = Lucide.Library,
                    label = stringResource(UiR.string.nav_library),
                    selected = activeKey == "library",
                    onClick = onLibrary,
                    modifier = Modifier.weight(1f),
                )
                if ("collections" in enabledItems) {
                    LibraryBarItem(
                        icon = Lucide.FolderOpen,
                        label = stringResource(UiR.string.nav_collections),
                        selected = activeKey == "collections",
                        onClick = onCollections,
                        modifier = Modifier.weight(1f),
                    )
                }
                if ("sources" in enabledItems) {
                    LibraryBarItem(
                        icon = Lucide.Cloud,
                        label = stringResource(UiR.string.nav_sources),
                        selected = activeKey == "sources",
                        onClick = onSources,
                        modifier = Modifier.weight(1f),
                    )
                }
                if ("toolbox" in enabledItems) {
                    LibraryBarItem(
                        icon = Lucide.ToolCase,
                        label = stringResource(UiR.string.nav_toolbox),
                        selected = activeKey == "toolbox",
                        onClick = onToolbox,
                        modifier = Modifier.weight(1f),
                    )
                }
                if ("stats" in enabledItems) {
                    LibraryBarItem(
                        icon = Lucide.Clock,
                        label = stringResource(UiR.string.nav_stats),
                        selected = activeKey == "stats",
                        onClick = onStats,
                        modifier = Modifier.weight(1f),
                    )
                }
                if ("settings" in enabledItems) {
                    LibraryBarItem(
                        icon = Lucide.Settings,
                        label = stringResource(UiR.string.nav_settings),
                        selected = activeKey == "settings",
                        onClick = onSettings,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** Full-screen Collections tab inside the persistent bottom-bar shell. */
@Composable
fun CollectionsTabScreen(
    collections: List<BookCollection>,
    books: List<Book>,
    onSelectCollection: (String?) -> Unit,
    onCreateCollection: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    var showCreate by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.nav_collections),
                actions = {
                    IconButton(onClick = { showCreate = true }) {
                        Icon(Lucide.Plus, contentDescription = stringResource(UiR.string.new_collection))
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            item {
                CollectionRowCard(
                    icon = Lucide.Library,
                    name = stringResource(UiR.string.library_all_books),
                    count = books.size,
                    onClick = { onSelectCollection(null) },
                )
            }
            items(collections, key = { it.id }) { collection ->
                val count = books.count { collection.id in it.collectionIds }
                CollectionRowCard(
                    icon = Lucide.FolderOpen,
                    name = collection.name,
                    count = count,
                    onClick = { onSelectCollection(collection.id) },
                )
            }
        }
    }
    if (showCreate) {
        CreateCollectionDialog(
            onDismiss = { showCreate = false },
            onCreate = { name ->
                showCreate = false
                onCreateCollection(name)
            },
        )
    }
}

@Composable
private fun CollectionRowCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    name: String,
    count: Int,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LibraryBarItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val rippleColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = rippleColor),
                    onClick = onClick,
                ).padding(vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

@Composable
private fun SortDropdownMenu(
    expanded: Boolean,
    current: LibrarySortOrder,
    onDismiss: () -> Unit,
    onSelect: (LibrarySortOrder) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(14.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        val options =
            listOf(
                LibrarySortOrder.LAST_OPENED to stringResource(UiR.string.library_sort_last_opened),
                LibrarySortOrder.TITLE_ASC to stringResource(UiR.string.library_sort_title_az),
                LibrarySortOrder.AUTHOR_ASC to stringResource(UiR.string.library_sort_author_az),
                LibrarySortOrder.RECENTLY_ADDED to stringResource(UiR.string.library_sort_recently_added),
            )
        for ((order, label) in options) {
            DropdownMenuItem(
                leadingIcon = {
                    if (order == current) {
                        Icon(Lucide.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    } else {
                        Spacer(Modifier.size(16.dp))
                    }
                },
                text = { Text(label) },
                onClick = { onSelect(order) },
            )
        }
    }
}

@Composable
private fun ActionDialogRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val iconTint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tint,
        )
    }
}

@Composable
private fun CreateCollectionDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.new_collection)) },
        text = {
            QuietTextInput(
                value = name,
                onValueChange = { name = it },
                label = stringResource(UiR.string.library_collection_name),
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onCreate(name) },
                enabled = name.isNotBlank(),
            ) {
                Text(stringResource(UiR.string.action_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) }
        },
    )
}

private const val COVER_ASPECT_RATIO = 0.68f
private val CardPressEasing = CubicBezierEasing(0.20f, 0.80f, 0.20f, 1.0f)
