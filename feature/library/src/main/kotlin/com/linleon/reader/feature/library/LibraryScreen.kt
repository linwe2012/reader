package com.linleon.reader.feature.library

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Cloud
import com.composables.icons.lucide.Download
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
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.ToolCase
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.BookFormatBadge
import com.linleon.reader.core.ui.components.EmptyStateView
import com.linleon.reader.core.ui.components.ErrorStateView
import com.linleon.reader.core.ui.components.LoadingStateView
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.SourceStateBadge
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.LibraryCardDisplayMode
import com.linleon.reader.model.LibraryCardFrameMode
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.LibraryViewMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import com.linleon.reader.core.ui.R as UiR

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
) {
    val spacing = LocalReaderSpacing.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showSearch by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var showCollectionsPickerDialog by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var actionMenuBook by remember { mutableStateOf<Book?>(null) }
    var editMetadataBook by remember { mutableStateOf<Book?>(null) }
    var assignCollectionsBook by remember { mutableStateOf<Book?>(null) }
    var confirmRemoveBook by remember { mutableStateOf<Book?>(null) }

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        callbacks.onDismissStatus()
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.library_title),
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(
                            imageVector = if (showSearch) Lucide.X else Lucide.Search,
                            contentDescription =
                                stringResource(
                                    if (showSearch) UiR.string.library_close_search else UiR.string.library_search_cd,
                                ),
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
                            Icon(Lucide.ArrowUpDown, contentDescription = stringResource(UiR.string.library_sort_books_cd))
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
                        val activeBarItems =
                            if (state.readerSettings.showLibraryBottomBar) {
                                state.readerSettings.libraryBarItems
                            } else {
                                emptySet()
                            }
                        val showPlusIcon = isTabMode && "settings" in activeBarItems
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(
                                imageVector = if (showPlusIcon) Lucide.Plus else Lucide.EllipsisVertical,
                                contentDescription =
                                    stringResource(
                                        if (showPlusIcon) UiR.string.library_add_book_or_folder_cd else UiR.string.library_more_actions_cd,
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
                            if (isTabMode && "collections" !in activeBarItems) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(UiR.string.nav_collections)) },
                                    leadingIcon = { Icon(Lucide.FolderOpen, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showCollectionsPickerDialog = true
                                    },
                                )
                            }
                            if ("sources" !in activeBarItems) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(UiR.string.remote_sources)) },
                                    leadingIcon = { Icon(Lucide.Cloud, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        callbacks.onOpenSources()
                                    },
                                )
                            }
                            if ("toolbox" !in activeBarItems) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(UiR.string.nav_toolbox)) },
                                    leadingIcon = { Icon(Lucide.ToolCase, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        callbacks.onOpenToolbox()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(UiR.string.new_collection)) },
                                leadingIcon = { Icon(Lucide.Plus, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showCreateCollectionDialog = true
                                },
                            )
                            if ("settings" !in activeBarItems) {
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
        },
        bottomBar = {
            if (!isTabMode && state.readerSettings.showLibraryBottomBar) {
                LibraryBottomBar(
                    enabledItems = state.readerSettings.libraryBarItems,
                    activeKey = "library",
                    onLibrary = { callbacks.onCollectionSelected(null) },
                    onCollections = { showCollectionsPickerDialog = true },
                    onSources = callbacks.onOpenSources,
                    onToolbox = callbacks.onOpenToolbox,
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
            if (showSearch) {
                val searchBg =
                    if (searchFocused) {
                        MaterialTheme.colorScheme.surface
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                val searchBorder =
                    if (searchFocused) {
                        MaterialTheme.colorScheme.outline
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = searchBg,
                    border = BorderStroke(1.dp, searchBorder),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.md, vertical = spacing.xs),
                ) {
                    TextField(
                        value = state.query.searchText,
                        onValueChange = callbacks.onSearchTextChanged,
                        placeholder = { Text(stringResource(UiR.string.library_search_placeholder)) },
                        leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon =
                            if (state.query.searchText.isNotEmpty()) {
                                {
                                    IconButton(onClick = { callbacks.onSearchTextChanged("") }) {
                                        Icon(
                                            Lucide.X,
                                            contentDescription = stringResource(UiR.string.library_clear_search_cd),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                        singleLine = true,
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .onFocusChanged { searchFocused = it.isFocused },
                    )
                }
            }
            CollectionChipsBar(
                collections = state.collections,
                selectedId = state.query.selectedCollectionId,
                onSelect = callbacks.onCollectionSelected,
                onCreateClick = { showCreateCollectionDialog = true },
            )
            LibraryContentBody(
                state = state,
                onBookClick = { book ->
                    if (book.isLocallyReadable) {
                        callbacks.onOpenBook(book)
                    } else if (book.isRemote) {
                        callbacks.onDownloadBook(book)
                    } else {
                        callbacks.onRefreshBook(book.id)
                    }
                },
                onBookLongPress = { actionMenuBook = it },
                onImportClick = callbacks.onPickFile,
                onRetry = callbacks.onDismissStatus,
            )
        }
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

    actionMenuBook?.let { rawBook ->
        val book = state.books.firstOrNull { it.id == rawBook.id } ?: rawBook
        BookActionsDialog(
            book = book,
            collections = state.collections,
            onDismiss = { actionMenuBook = null },
            onToggleCollection = { collectionId ->
                val next =
                    if (collectionId in book.collectionIds) {
                        book.collectionIds - collectionId
                    } else {
                        book.collectionIds + collectionId
                    }
                callbacks.onSetCollections(book.id, next)
            },
            onCreateCollection = {
                actionMenuBook = null
                showCreateCollectionDialog = true
            },
            onEdit = {
                actionMenuBook = null
                editMetadataBook = book
            },
            onAssignCollections = {
                actionMenuBook = null
                assignCollectionsBook = book
            },
            onRefresh = {
                actionMenuBook = null
                callbacks.onRefreshBook(book.id)
            },
            onDownload = {
                actionMenuBook = null
                callbacks.onDownloadBook(book)
            },
            onRemove = {
                actionMenuBook = null
                confirmRemoveBook = book
            },
        )
    }

    editMetadataBook?.let { book ->
        EditMetadataDialog(
            book = book,
            onDismiss = { editMetadataBook = null },
            onSave = { title, author ->
                editMetadataBook = null
                callbacks.onSaveMetadata(book.id, title, author)
            },
        )
    }

    assignCollectionsBook?.let { book ->
        AssignCollectionsDialog(
            book = book,
            collections = state.collections,
            onDismiss = { assignCollectionsBook = null },
            onSave = { ids ->
                assignCollectionsBook = null
                callbacks.onSetCollections(book.id, ids)
            },
        )
    }

    confirmRemoveBook?.let { book ->
        AlertDialog(
            onDismissRequest = { confirmRemoveBook = null },
            title = { Text(stringResource(UiR.string.library_remove_confirm_title)) },
            text = { Text(stringResource(UiR.string.library_remove_confirm_body, book.effectiveTitle)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemoveBook = null
                        callbacks.onRemoveBook(book.id)
                    },
                ) {
                    Text(stringResource(UiR.string.action_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveBook = null }) {
                    Text(stringResource(UiR.string.action_cancel))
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

@Composable
private fun LibraryContentBody(
    state: LibraryUiState,
    onBookClick: (Book) -> Unit,
    onBookLongPress: (Book) -> Unit,
    onImportClick: () -> Unit,
    onRetry: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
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
        state.viewMode == LibraryViewMode.SPINE_SHELF -> {
            BookshelfSpineView(
                books = state.books,
                bookProgressMap = state.bookProgressMap,
                bookmarkCounts = state.bookmarkCounts,
                onBookClick = onBookClick,
                onBookLongPress = onBookLongPress,
            )
        }
        state.viewMode == LibraryViewMode.GRID -> {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 148.dp),
                contentPadding = PaddingValues(spacing.md),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                items(state.books, key = { it.id.value }) { book ->
                    val settings = state.readerSettings
                    val displayMode = settings.effectiveLibraryDisplayMode(isList = false)
                    val items = settings.effectiveLibraryItems(isList = false)
                    val showTitle =
                        displayMode == LibraryCardDisplayMode.TITLE_ONLY ||
                            (displayMode == LibraryCardDisplayMode.CUSTOM && "title" in items)
                    val showAuthor = displayMode == LibraryCardDisplayMode.CUSTOM && "author" in items
                    val showFormat = displayMode == LibraryCardDisplayMode.CUSTOM && "format" in items
                    val showStatus = displayMode == LibraryCardDisplayMode.CUSTOM && "status" in items
                    val showProgress = displayMode == LibraryCardDisplayMode.CUSTOM && "progress" in items
                    val showReadTime = displayMode == LibraryCardDisplayMode.CUSTOM && "read_time" in items
                    val lineCount =
                        (if (showTitle) 1 else 0) +
                            (if (showAuthor) 1 else 0) +
                            (if (showFormat || showStatus || showProgress || showReadTime) 1 else 0)
                    val frameless =
                        when (settings.effectiveLibraryFrameMode(isList = false)) {
                            LibraryCardFrameMode.FRAMELESS -> true
                            LibraryCardFrameMode.CARD -> false
                            LibraryCardFrameMode.AUTO -> lineCount <= 1
                        }
                    BookGridCard(
                        book = book,
                        showTitle = showTitle,
                        showAuthor = showAuthor,
                        showFormat = showFormat,
                        showStatus = showStatus,
                        showReadTime = showReadTime,
                        frameless = frameless,
                        progress = if (showProgress) state.bookProgressMap[book.id.value] else null,
                        onClick = { onBookClick(book) },
                        onLongClick = { onBookLongPress(book) },
                    )
                }
            }
        }
        else -> {
            LazyColumn(
                contentPadding = PaddingValues(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                items(state.books, key = { it.id.value }) { book ->
                    val settings = state.readerSettings
                    val displayMode = settings.effectiveLibraryDisplayMode(isList = true)
                    val items = settings.effectiveLibraryItems(isList = true)
                    val showTitle =
                        displayMode == LibraryCardDisplayMode.TITLE_ONLY ||
                            (displayMode == LibraryCardDisplayMode.CUSTOM && "title" in items)
                    val showAuthor = displayMode == LibraryCardDisplayMode.CUSTOM && "author" in items
                    val showFormat = displayMode == LibraryCardDisplayMode.CUSTOM && "format" in items
                    val showStatus = displayMode == LibraryCardDisplayMode.CUSTOM && "status" in items
                    val showProgress = displayMode == LibraryCardDisplayMode.CUSTOM && "progress" in items
                    val showReadTime = displayMode == LibraryCardDisplayMode.CUSTOM && "read_time" in items
                    val lineCount =
                        (if (showTitle) 1 else 0) +
                            (if (showAuthor) 1 else 0) +
                            (if (showFormat || showStatus || showProgress || showReadTime) 1 else 0)
                    val frameless =
                        when (settings.effectiveLibraryFrameMode(isList = true)) {
                            LibraryCardFrameMode.FRAMELESS -> true
                            LibraryCardFrameMode.CARD -> false
                            LibraryCardFrameMode.AUTO -> lineCount <= 1
                        }
                    BookListRow(
                        book = book,
                        showTitle = showTitle,
                        showAuthor = showAuthor,
                        showFormat = showFormat,
                        showStatus = showStatus,
                        showReadTime = showReadTime,
                        frameless = frameless,
                        progress = if (showProgress) state.bookProgressMap[book.id.value] else null,
                        onClick = { onBookClick(book) },
                        onLongClick = { onBookLongPress(book) },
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
            FilterChip(
                selected = selectedId == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(UiR.string.library_all)) },
            )
        }
        items(collections, key = { it.id }) { collection ->
            FilterChip(
                selected = selectedId == collection.id,
                onClick = { onSelect(if (selectedId == collection.id) null else collection.id) },
                label = { Text("${collection.name} (${collection.bookCount})") },
            )
        }
        item(key = "add_collection") {
            FilterChip(
                selected = false,
                onClick = onCreateClick,
                label = { Text(stringResource(UiR.string.library_add_collection)) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridCard(
    book: Book,
    showTitle: Boolean,
    showAuthor: Boolean,
    showFormat: Boolean,
    showStatus: Boolean,
    showReadTime: Boolean,
    frameless: Boolean,
    progress: Double?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    val readTimeLabel = if (showReadTime) book.formattedReadingTime else null
    val hasBadgeRow = showFormat || showStatus || progress != null || readTimeLabel != null
    val hasAnyText = showTitle || showAuthor || hasBadgeRow
    val cardShape = if (frameless) RectangleShape else RoundedCornerShape(14.dp)
    Surface(
        shape = cardShape,
        color = if (frameless) Color.Transparent else MaterialTheme.colorScheme.surface,
        border = if (frameless) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .semantics { contentDescription = book.effectiveTitle },
    ) {
        Column(modifier = Modifier.padding(if (frameless) 0.dp else spacing.xs)) {
            BookCoverThumbnail(
                book = book,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(COVER_ASPECT_RATIO)
                        .clip(RoundedCornerShape(10.dp)),
            )
            if (hasAnyText) {
                Spacer(Modifier.height(spacing.xs))
            }
            if (showTitle) {
                Text(
                    text = book.effectiveTitle,
                    style = MaterialTheme.typography.titleMedium,
                    minLines = if (frameless) 1 else 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showAuthor) {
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
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        if (showFormat) BookFormatBadge(book.format)
                        if (showStatus) SourceStateBadge(book.downloadState, book.accessRevoked)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (readTimeLabel != null) {
                            Text(
                                text = readTimeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (progress != null) {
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
private fun BookListRow(
    book: Book,
    showTitle: Boolean,
    showAuthor: Boolean,
    showFormat: Boolean,
    showStatus: Boolean,
    showReadTime: Boolean,
    frameless: Boolean,
    progress: Double?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    val readTimeLabel = if (showReadTime) book.formattedReadingTime else null
    val hasBadgeRow = showFormat || showStatus || progress != null || readTimeLabel != null
    val rowShape = if (frameless) RectangleShape else RoundedCornerShape(12.dp)
    Surface(
        shape = rowShape,
        color = if (frameless) Color.Transparent else MaterialTheme.colorScheme.surface,
        border = if (frameless) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(if (frameless) 2.dp else spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCoverThumbnail(
                book = book,
                compact = true,
                modifier =
                    Modifier
                        .size(width = 52.dp, height = 74.dp)
                        .clip(RoundedCornerShape(6.dp)),
            )
            Spacer(Modifier.width(spacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                if (showTitle) {
                    Text(
                        text = book.effectiveTitle,
                        style = MaterialTheme.typography.titleMedium,
                        minLines = 1,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showAuthor) {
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
                            if (showFormat) BookFormatBadge(book.format)
                            if (showStatus) SourceStateBadge(book.downloadState, book.accessRevoked)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (readTimeLabel != null) {
                                Text(
                                    text = readTimeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (progress != null) {
                                ReadProgressBadge(progress)
                            }
                        }
                    }
                }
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

@Composable
private fun BookCoverThumbnail(
    book: Book,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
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
    if (loadedBitmap != null) {
        Image(
            bitmap = loadedBitmap,
            contentDescription = book.effectiveTitle,
            contentScale = ContentScale.Crop,
            modifier =
                modifier.border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(if (compact) 6.dp else 10.dp),
                ),
        )
    } else {
        // Editorial typographic hardcover placeholder using semantic theme tokens.
        val palette = LocalReaderSemanticColors.current.coverPalette
        val (bgColor, fgColor) =
            if (palette.isNotEmpty()) {
                palette[abs(book.id.value.hashCode()) % palette.size]
            } else {
                MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
            }
        Box(
            modifier =
                modifier
                    .background(bgColor)
                    .border(
                        width = 1.dp,
                        color = fgColor.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(if (compact) 6.dp else 10.dp),
                    ),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .width(if (compact) 4.dp else 8.dp)
                        .background(fgColor.copy(alpha = 0.16f)),
            )
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(
                            start = if (compact) 8.dp else 16.dp,
                            end = if (compact) 6.dp else 12.dp,
                            top = if (compact) 6.dp else 14.dp,
                            bottom = if (compact) 6.dp else 12.dp,
                        ),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (book.format == BookFormat.MARKDOWN) "MD" else book.format.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = fgColor.copy(alpha = 0.65f),
                    maxLines = 1,
                )
                if (!compact) {
                    Text(
                        text = book.effectiveTitle,
                        style =
                            MaterialTheme.typography.titleSmall.copy(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        color = fgColor,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = book.effectiveAuthor,
                        style = MaterialTheme.typography.labelSmall,
                        color = fgColor.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
private fun BookActionsDialog(
    book: Book,
    collections: List<BookCollection>,
    onDismiss: () -> Unit,
    onToggleCollection: (String) -> Unit,
    onCreateCollection: () -> Unit,
    onEdit: () -> Unit,
    onAssignCollections: () -> Unit,
    onRefresh: () -> Unit,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BookCoverThumbnail(
                    book = book,
                    compact = true,
                    modifier =
                        Modifier
                            .size(width = 40.dp, height = 56.dp)
                            .clip(RoundedCornerShape(6.dp)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.effectiveTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (book.effectiveAuthor.isNotBlank()) {
                        Text(
                            text = book.effectiveAuthor,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BookFormatBadge(book.format)
                        book.formattedReadingTime?.let { duration ->
                            Text(
                                text = stringResource(UiR.string.library_duration_read, duration),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (collections.isNotEmpty()) {
                    Text(
                        text = stringResource(UiR.string.nav_collections),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    ) {
                        for (collection in collections) {
                            val selected = collection.id in book.collectionIds
                            FilterChip(
                                selected = selected,
                                onClick = { onToggleCollection(collection.id) },
                                leadingIcon =
                                    if (selected) {
                                        { Icon(Lucide.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else {
                                        null
                                    },
                                label = { Text(collection.name, maxLines = 1) },
                            )
                        }
                        FilterChip(
                            selected = false,
                            onClick = onCreateCollection,
                            leadingIcon = { Icon(Lucide.Plus, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(stringResource(UiR.string.action_new)) },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                ActionDialogRow(
                    icon = Lucide.Pencil,
                    label = stringResource(UiR.string.library_edit_metadata),
                    onClick = onEdit,
                )
                ActionDialogRow(
                    icon = Lucide.FolderPlus,
                    label =
                        stringResource(
                            if (collections.isEmpty()) {
                                UiR.string.library_create_assign_collections
                            } else {
                                UiR.string.library_manage_collections
                            },
                        ),
                    onClick = onAssignCollections,
                )
                if (book.isRemote && !book.isLocallyReadable) {
                    ActionDialogRow(
                        icon = Lucide.Download,
                        label = stringResource(UiR.string.library_download_local_copy),
                        onClick = onDownload,
                    )
                } else {
                    ActionDialogRow(
                        icon = Lucide.RefreshCw,
                        label = stringResource(UiR.string.library_refresh_metadata),
                        onClick = onRefresh,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ActionDialogRow(
                    icon = Lucide.Trash2,
                    label = stringResource(UiR.string.library_remove_from_library),
                    isDestructive = true,
                    onClick = onRemove,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_close)) }
        },
    )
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
private fun EditMetadataDialog(
    book: Book,
    onDismiss: () -> Unit,
    onSave: (String?, String?) -> Unit,
) {
    var title by remember(book) { mutableStateOf(book.effectiveTitle) }
    var author by remember(book) { mutableStateOf(book.effectiveAuthor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.library_edit_metadata)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(UiR.string.settings_library_item_title)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text(stringResource(UiR.string.settings_library_item_author)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, author) }) { Text(stringResource(UiR.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) }
        },
    )
}

@Composable
private fun AssignCollectionsDialog(
    book: Book,
    collections: List<BookCollection>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    var selected by remember(book) { mutableStateOf(book.collectionIds) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.nav_collections)) },
        text = {
            if (collections.isEmpty()) {
                Text(stringResource(UiR.string.library_assign_collections_empty))
            } else {
                Column {
                    for (collection in collections) {
                        val checked = collection.id in selected
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selected = if (isChecked) selected + collection.id else selected - collection.id
                                },
                            )
                            Text(collection.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selected) }) { Text(stringResource(UiR.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) }
        },
    )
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
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(UiR.string.library_collection_name)) },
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
