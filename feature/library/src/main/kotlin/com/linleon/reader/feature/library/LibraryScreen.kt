package com.linleon.reader.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Layers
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
import com.linleon.reader.core.ui.components.ImageEdgeAnalysisCache
import com.linleon.reader.core.ui.components.LoadingStateView
import com.linleon.reader.core.ui.components.LocalFloatingBottomBarClearance
import com.linleon.reader.core.ui.components.LocalQuietGlassBackdrop
import com.linleon.reader.core.ui.components.LocalQuietGlassConfig
import com.linleon.reader.core.ui.components.LocalQuietGlassContentColor
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassEnvironment
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietGlassBackdropState
import com.linleon.reader.core.ui.components.QuietGlassConsumerRequest
import com.linleon.reader.core.ui.components.QuietGlassEnvironment
import com.linleon.reader.core.ui.components.QuietGlassHostKind
import com.linleon.reader.core.ui.components.QuietGlassLensPill
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietPopupMenu
import com.linleon.reader.core.ui.components.QuietPopupMenuItem
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.SmartFitImage
import com.linleon.reader.core.ui.components.SourceStateBadge
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.captureQuietGlassBackdrop
import com.linleon.reader.core.ui.components.captureQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.combineQuietGlassDemand
import com.linleon.reader.core.ui.components.rememberMaterialQuietChrome
import com.linleon.reader.core.ui.components.rememberQuietGlassBackdropState
import com.linleon.reader.core.ui.components.rememberQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.resolveAdaptiveGlassAccent
import com.linleon.reader.core.ui.components.resolveQuietGlassDecision
import com.linleon.reader.core.ui.components.resolveQuietGlassStyleMode
import com.linleon.reader.core.ui.components.toQuietGlassCapability
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverRenderMode
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.LibraryBookShadow
import com.linleon.reader.model.LibraryCardDisplayMode
import com.linleon.reader.model.LibraryCardFrameMode
import com.linleon.reader.model.LibraryProgressStyle
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.LibraryViewMode
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import androidx.compose.ui.unit.lerp as lerpDp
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

/** Visibility and Liquid Glass state for the Library collections bar during header scroll-collapse. */
internal data class LibraryCollectionsBarCollapseState(
    val hasMultipleCollections: Boolean,
    val barAlpha: Float,
    val showBar: Boolean,
    val addButtonAlpha: Float,
    val showAddButton: Boolean,
    val glassPillProgress: Float,
    val showGlassPill: Boolean,
)

internal fun computeLibraryCollectionsBarCollapseState(
    customCollectionCount: Int,
    headerCollapseProgress: Float,
    useLiquidHeader: Boolean,
): LibraryCollectionsBarCollapseState {
    val collapse = headerCollapseProgress.coerceIn(0f, 1f)
    val hasMultipleCollections = customCollectionCount > 0
    val fadeOutAlpha = (1f - collapse * 1.55f).coerceIn(0f, 1f)
    val barAlpha = if (hasMultipleCollections) 1f else fadeOutAlpha
    val showBar = barAlpha > 0.01f
    val addButtonAlpha = fadeOutAlpha
    val showAddButton = showBar && addButtonAlpha > 0.01f
    val rawGlassProgress =
        if (useLiquidHeader) {
            ((collapse - 0.12f) / 0.88f).coerceIn(0f, 1f)
        } else {
            0f
        }
    val glassPillProgress = if (hasMultipleCollections) rawGlassProgress else 0f
    val showGlassPill = useLiquidHeader && hasMultipleCollections && glassPillProgress > 0.01f
    return LibraryCollectionsBarCollapseState(
        hasMultipleCollections = hasMultipleCollections,
        barAlpha = barAlpha,
        showBar = showBar,
        addButtonAlpha = addButtonAlpha,
        showAddButton = showAddButton,
        glassPillProgress = glassPillProgress,
        showGlassPill = showGlassPill,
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
    val onToggleIncludeBetaUpdates: (Boolean) -> Unit = {},
    val onCheckForUpdates: () -> Unit = {},
    val onOpenUpdateUrl: (String) -> Unit = {},
    val onOpenSources: () -> Unit,
    val onOpenToolbox: () -> Unit = {},
    val onOpenNotes: () -> Unit = {},
    val onOpenStats: () -> Unit = {},
    val onOpenBookDetail: (Book) -> Unit = {},
    val onOpenBookDetailWithHero: ((Book, Rect?) -> Unit)? = null,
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
    val onDeleteBookFromDisk: (Book) -> Unit = {},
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
    val selectedBooks =
        if (selectionState.isActive) {
            remember(state.allBooks, selectionState.selectedIds) {
                resolveSelectedLibraryBooks(state, selectionState.selectedIds)
            }
        } else {
            emptyList()
        }
    val currentSelection =
        if (selectionState.isActive) {
            remember(selectionState, selectedBooks) {
                selectionState.copy(selectedIds = selectedBooks.mapTo(mutableSetOf()) { it.id.value })
            }
        } else {
            selectionState
        }
    LaunchedEffect(selectionState, currentSelection, state.isLoading) {
        if (!state.isLoading && selectionState != currentSelection) {
            selectionState = currentSelection
        }
    }
    var contextMenuAnchor by remember { mutableStateOf<BookContextMenuAnchor?>(null) }
    val contextMenuProgress = remember { Animatable(0f) }
    val glassEnabled = LocalQuietGlassEnabled.current
    val liquidGlass = LocalQuietGlassLiquid.current
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val useClearGlassContextMenu = glassEnabled && liquidGlass && glassPolicy.allowLiveRefraction
    val contextMenuLensBackdrop = rememberQuietGlassLensBackdrop()
    val libraryPopupBackdrop = rememberQuietGlassBackdropState()
    var collectionSheetBookIds by remember { mutableStateOf<List<String>?>(null) }
    var deleteConfirmBooks by remember { mutableStateOf<List<Book>?>(null) }
    var deleteFromDiskConfirmBook by remember { mutableStateOf<Book?>(null) }

    LaunchedEffect(selectionState.isActive, contextMenuAnchor) {
        onMultiSelectChanged(selectionState.isActive || contextMenuAnchor != null)
    }
    DisposableEffect(Unit) {
        onDispose { onMultiSelectChanged(false) }
    }

    BackHandler(enabled = selectionState.isActive && contextMenuAnchor == null) {
        selectionState = LibrarySelectionState()
    }

    val scanMessage = scanFeedbackText(state.scanFeedback)
    LaunchedEffect(state.statusMessage, scanMessage) {
        val message = scanMessage ?: state.statusMessage ?: return@LaunchedEffect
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

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    rootOriginInRoot = coords.boundsInRoot().topLeft
                },
    ) {
        val anyLibraryOverlayOpen =
            showSortMenu ||
                showOverflowMenu ||
                collectionSheetBookIds != null ||
                deleteConfirmBooks != null ||
                deleteFromDiskConfirmBook != null ||
                showCollectionsPickerDialog ||
                showCreateCollectionDialog ||
                state.showFolderScanDialog ||
                state.showAppSettingsDialog
        val isBookTransitionActive = transitionHooks.activeBookId != null
        val libraryGlassStyle = resolveQuietGlassStyleMode(glassEnabled, liquidGlass)
        val libraryCapability = glassPolicy.toQuietGlassCapability()
        val popupGlassDecision =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.FLOATING_MENU,
                        style = libraryGlassStyle,
                        hostKind = QuietGlassHostKind.SAME_WINDOW_OVERLAY,
                        visible = anyLibraryOverlayOpen,
                        transitionFrozen = false,
                    ),
                capability = libraryCapability,
            )
        val libraryGlassEnvironment =
            remember(libraryCapability, libraryGlassStyle, libraryPopupBackdrop, popupGlassDecision) {
                QuietGlassEnvironment(
                    windowKey = "library_screen",
                    capability = libraryCapability,
                    style = libraryGlassStyle,
                    contentBackdrop = libraryPopupBackdrop,
                    demand = combineQuietGlassDemand(listOf(popupGlassDecision)),
                    isMotionFrozen = false,
                )
            }
        CompositionLocalProvider(LocalQuietGlassEnvironment provides libraryGlassEnvironment) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .captureQuietGlassBackdrop(
                            state = libraryPopupBackdrop,
                            enabled = popupGlassDecision.needsVitroCapture,
                            captureVitro = true,
                            captureFrosted = false,
                            freezeSampling = false,
                        ).captureQuietGlassLensBackdrop(
                            state = contextMenuLensBackdrop,
                            enabled = useClearGlassContextMenu && contextMenuAnchor != null && !isBookTransitionActive,
                        ).background(MaterialTheme.colorScheme.background),
            ) {
                val collectionPageIds =
                    remember(state.collections) {
                        listOf<String?>(null) + state.collections.map { it.id }
                    }
                val selectedPageIndex =
                    remember(collectionPageIds, state.query.selectedCollectionId) {
                        collectionPageIds.indexOf(state.query.selectedCollectionId).coerceAtLeast(0)
                    }
                val pagerState =
                    rememberPagerState(
                        initialPage = selectedPageIndex,
                        pageCount = { collectionPageIds.size },
                    )
                val latestSelectedId by rememberUpdatedState(state.query.selectedCollectionId)
                val latestCollectionPageIds by rememberUpdatedState(collectionPageIds)
                val latestOnCollectionSelected by rememberUpdatedState(callbacks.onCollectionSelected)
                var hasSyncedInitialPage by remember { mutableStateOf(false) }

                LaunchedEffect(selectedPageIndex, collectionPageIds.size) {
                    if (pagerState.currentPage != selectedPageIndex) {
                        if (!hasSyncedInitialPage || transitionHooks.activeBookId != null) {
                            pagerState.scrollToPage(selectedPageIndex)
                        } else {
                            pagerState.animateScrollToPage(selectedPageIndex)
                        }
                    }
                    if (collectionPageIds.size > 1 || !state.isLoading) {
                        hasSyncedInitialPage = true
                    }
                }

                LaunchedEffect(pagerState) {
                    snapshotFlow { pagerState.isScrollInProgress to pagerState.currentPage }
                        .collect { (inProgress, page) ->
                            if (!inProgress && hasSyncedInitialPage) {
                                val targetId = latestCollectionPageIds.getOrNull(page)
                                if (targetId != latestSelectedId) {
                                    latestOnCollectionSelected(targetId)
                                }
                            }
                        }
                }

                val headerDensity = LocalDensity.current
                var isHeaderCollapsed by remember { mutableStateOf(false) }
                val forceHeaderExpanded =
                    selectionState.isActive || showSearch || state.isLoading || state.books.isEmpty()
                LaunchedEffect(forceHeaderExpanded) {
                    if (forceHeaderExpanded) {
                        isHeaderCollapsed = false
                    }
                }
                val latestForceExpanded by rememberUpdatedState(forceHeaderExpanded)
                val headerScrollConnection =
                    remember(headerDensity) {
                        val collapseThresholdPx = with(headerDensity) { 32.dp.toPx() }
                        val expandThresholdPx = with(headerDensity) { 22.dp.toPx() }
                        var downAccum = 0f
                        var upAccum = 0f
                        object : NestedScrollConnection {
                            override fun onPostScroll(
                                consumed: Offset,
                                available: Offset,
                                source: NestedScrollSource,
                            ): Offset {
                                if (latestForceExpanded) {
                                    downAccum = 0f
                                    upAccum = 0f
                                    isHeaderCollapsed = false
                                    return Offset.Zero
                                }
                                val dy = consumed.y
                                when {
                                    dy < -0.5f -> {
                                        upAccum = 0f
                                        downAccum += -dy
                                        if (downAccum >= collapseThresholdPx && !isHeaderCollapsed) {
                                            isHeaderCollapsed = true
                                            downAccum = 0f
                                        }
                                    }
                                    dy > 0.5f -> {
                                        downAccum = 0f
                                        upAccum += dy
                                        if (upAccum >= expandThresholdPx && isHeaderCollapsed) {
                                            isHeaderCollapsed = false
                                            upAccum = 0f
                                        }
                                    }
                                    available.y > 4f && isHeaderCollapsed -> {
                                        downAccum = 0f
                                        upAccum = 0f
                                        isHeaderCollapsed = false
                                    }
                                }
                                return Offset.Zero
                            }
                        }
                    }
                val headerCollapseProgress by animateFloatAsState(
                    targetValue = if (isHeaderCollapsed && !forceHeaderExpanded) 1f else 0f,
                    animationSpec =
                        spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    label = "library_header_collapse",
                )
                val useLiquidHeader = LocalQuietGlassEnabled.current && LocalQuietGlassLiquid.current
                val libraryHeaderBackdrop = rememberQuietGlassBackdropState()
                val headerChrome = rememberMaterialQuietChrome()
                var lensAdaptiveInk by remember(headerChrome.isDark) { mutableStateOf(headerChrome.ink) }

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
                    bottomBar = {
                        if (selectionState.isActive) {
                            LibraryMultiSelectActionBar(
                                selection = currentSelection,
                                onAddToCollection = {
                                    collectionSheetBookIds = currentSelection.selectedIds.toList()
                                },
                                onOpenDetails = {
                                    val book = selectedBooks.singleOrNull() ?: return@LibraryMultiSelectActionBar
                                    selectionState = LibrarySelectionState()
                                    callbacks.onOpenBookDetail(book)
                                },
                                onRemove = {
                                    if (selectedBooks.isNotEmpty()) {
                                        deleteConfirmBooks = selectedBooks
                                    }
                                },
                            )
                        } else if (!isTabMode && state.readerSettings.showLibraryBottomBar) {
                            LibraryBottomBar(
                                enabledItems = state.readerSettings.libraryBarItems,
                                activeKey = "library",
                                floatingPill = state.readerSettings.floatingLibraryBottomBar,
                                onLibrary = { callbacks.onCollectionSelected(null) },
                                onCollections = { showCollectionsPickerDialog = true },
                                onSources = callbacks.onOpenSources,
                                onScan = callbacks.onOpenFileScan,
                                onToolbox = callbacks.onOpenToolbox,
                                onStats = callbacks.onOpenStats,
                                onSettings = callbacks.onOpenAppSettings,
                            )
                        }
                    },
                ) { innerPadding ->
                    val headerBg = MaterialTheme.colorScheme.background
                    val topRowHeight = 56.dp
                    val chipsRowHeight = 48.dp
                    val expandedHeaderHeight = topRowHeight + chipsRowHeight
                    val statusBarTopPadding = TopAppBarDefaults.windowInsets.asPaddingValues().calculateTopPadding()
                    val headerHeight = lerpDp(expandedHeaderHeight, chipsRowHeight, headerCollapseProgress)
                    val hasTopBanner = state.isImporting || showSearch || selectionState.isActive
                    val contentTopClearance = statusBarTopPadding + expandedHeaderHeight

                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .nestedScroll(headerScrollConnection),
                    ) {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .captureQuietGlassBackdrop(
                                        state = libraryHeaderBackdrop,
                                        enabled =
                                            resolveQuietGlassDecision(
                                                request =
                                                    QuietGlassConsumerRequest(
                                                        role = QuietMaterialRole.CHROME_BAR,
                                                        style = libraryGlassStyle,
                                                        hostKind = QuietGlassHostKind.COMPOSE_SCENE,
                                                        visible = headerCollapseProgress > 0.01f,
                                                        transitionFrozen = false,
                                                    ),
                                                capability = libraryCapability,
                                            ).needsVitroCapture,
                                        captureVitro = true,
                                        captureFrosted = false,
                                        freezeSampling = false,
                                    ).padding(bottom = innerPadding.calculateBottomPadding()),
                        ) {
                            if (hasTopBanner) {
                                Box(modifier = Modifier.height(contentTopClearance))
                            }
                            if (state.isImporting) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            if (showSearch) {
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
                            if (selectionState.isActive) {
                                LibraryMultiSelectTopBar(
                                    selectedCount = currentSelection.count,
                                    allVisibleSelected =
                                        state.books.isNotEmpty() && state.books.all { it.id.value in currentSelection.selectedIds },
                                    onExit = { selectionState = LibrarySelectionState() },
                                    onToggleSelectAll = {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        selectionState = toggleSelectAll(currentSelection, state.books.map { it.id.value })
                                    },
                                )
                            }
                            when {
                                state.isLoading ->
                                    Box(modifier = Modifier.fillMaxSize().padding(top = if (hasTopBanner) 0.dp else contentTopClearance)) {
                                        DeferredLibraryLoading(stringResource(UiR.string.library_loading))
                                    }
                                state.errorMessage != null && state.books.isEmpty() ->
                                    Box(modifier = Modifier.fillMaxSize().padding(top = if (hasTopBanner) 0.dp else contentTopClearance)) {
                                        ErrorStateView(
                                            message = state.errorMessage,
                                            retryLabel = stringResource(UiR.string.action_dismiss),
                                            onRetry = callbacks.onDismissStatus,
                                        )
                                    }
                                else -> {
                                    val swipeEnabled =
                                        collectionPageIds.size > 1 &&
                                            !selectionState.isActive &&
                                            contextMenuAnchor == null &&
                                            transitionHooks.activeBookId == null
                                    HorizontalPager(
                                        state = pagerState,
                                        userScrollEnabled = swipeEnabled,
                                        beyondViewportPageCount = 0,
                                        key = { idx -> collectionPageIds.getOrNull(idx) ?: ALL_COLLECTION_PAGE_KEY },
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                    ) { pageIndex ->
                                        val pageCollectionId = collectionPageIds.getOrNull(pageIndex)
                                        val pageBooks =
                                            remember(state.allBooks, state.books, pageCollectionId) {
                                                booksForCollectionPage(
                                                    allBooks = state.allBooks,
                                                    fallbackBooks = state.books,
                                                    collectionId = pageCollectionId,
                                                )
                                            }
                                        val isActivePage = pageIndex == pagerState.currentPage
                                        Box(modifier = Modifier.fillMaxSize()) {
                                            LibraryContentBody(
                                                state = state,
                                                books = pageBooks,
                                                pageCollectionId = pageCollectionId,
                                                isActivePage = isActivePage,
                                                topContentPadding = if (hasTopBanner) 0.dp else contentTopClearance,
                                                transitionHooks =
                                                    if (isActivePage) transitionHooks else LibraryTransitionHooks(),
                                                selectionMode = selectionState.isActive,
                                                selectedIds = selectionState.selectedIds,
                                                contextHiddenBookId =
                                                    if (isActivePage) contextMenuAnchor?.book?.id?.value else null,
                                                onRegisterLaunchAnchor = { anchor ->
                                                    if (isActivePage) onRegisterLaunchAnchor(anchor)
                                                },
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
                                }
                            }
                        }

                        val titleAlpha = (1f - headerCollapseProgress * 1.45f).coerceIn(0f, 1f)
                        val foldAlpha = (1f - headerCollapseProgress * 1.55f).coerceIn(0f, 1f)
                        val foldScale = 1f - 0.42f * headerCollapseProgress
                        val glassPillProgress =
                            if (useLiquidHeader) {
                                ((headerCollapseProgress - 0.12f) / 0.88f).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        val headerSurfaceAlpha =
                            if (useLiquidHeader) {
                                (1f - headerCollapseProgress * 1.35f).coerceIn(0f, 1f)
                            } else {
                                1f
                            }
                        val slotPx = with(headerDensity) { 48.dp.toPx() }
                        val actionTopOffsetPx = with(headerDensity) { lerpDp(4.dp, 0.dp, headerCollapseProgress).toPx() }
                        val titleLiftPx = with(headerDensity) { 22.dp.toPx() }
                        val viewModeIcon =
                            when (state.viewMode) {
                                LibraryViewMode.GRID -> Lucide.List
                                LibraryViewMode.LIST -> Lucide.Library
                                LibraryViewMode.SPINE_SHELF -> Lucide.LayoutGrid
                            }
                        val overflowState =
                            computeLibraryOverflowMenuState(
                                isTabMode = isTabMode,
                                showBottomBar = state.readerSettings.showLibraryBottomBar,
                                barItems = state.readerSettings.libraryBarItems,
                            )
                        val showPlusIcon = overflowState.showPlusIcon && !isHeaderCollapsed
                        val chrome = headerChrome
                        val actionIconTint = lerp(chrome.ink, lensAdaptiveInk, glassPillProgress)
                        val useThemeCollectionsAppearance =
                            !LocalQuietGlassConfig.current.shouldNavBarUseAdaptiveAppearance()

                        Surface(
                            color = headerBg.copy(alpha = headerSurfaceAlpha),
                            contentColor = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                        ) {
                            CompositionLocalProvider(
                                LocalQuietGlassBackdrop provides
                                    if (useLiquidHeader) libraryHeaderBackdrop else LocalQuietGlassBackdrop.current,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                                            .height(headerHeight),
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .align(Alignment.TopStart)
                                                .height(topRowHeight)
                                                .padding(start = 16.dp, end = 196.dp)
                                                .graphicsLayer {
                                                    alpha = titleAlpha
                                                    translationY = -headerCollapseProgress * titleLiftPx
                                                    val s = 1f - 0.08f * headerCollapseProgress
                                                    scaleX = s
                                                    scaleY = s
                                                },
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Text(
                                            text = stringResource(UiR.string.library_title),
                                            style = MaterialTheme.typography.titleLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    val collectionsBarState =
                                        computeLibraryCollectionsBarCollapseState(
                                            customCollectionCount = state.collections.size,
                                            headerCollapseProgress = headerCollapseProgress,
                                            useLiquidHeader = useLiquidHeader,
                                        )
                                    val chipsGlassProgress = collectionsBarState.glassPillProgress
                                    val chipsStartPad = lerpDp(0.dp, 12.dp, chipsGlassProgress)
                                    val chipsEndPad = lerpDp(0.dp, 112.dp, chipsGlassProgress)
                                    val chipsBottomPad = lerpDp(0.dp, 2.dp, chipsGlassProgress)
                                    val chipsContainerHeight = lerpDp(chipsRowHeight, 44.dp, chipsGlassProgress)
                                    if (collectionsBarState.showBar) {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .align(Alignment.BottomStart)
                                                    .fillMaxWidth()
                                                    .padding(
                                                        start = chipsStartPad,
                                                        end = chipsEndPad,
                                                        bottom = chipsBottomPad,
                                                    ).height(chipsContainerHeight)
                                                    .graphicsLayer {
                                                        alpha = collectionsBarState.barAlpha
                                                    },
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            if (collectionsBarState.showGlassPill) {
                                                QuietGlassSurface(
                                                    chrome = chrome,
                                                    shape = CircleShape,
                                                    color = chrome.surface,
                                                    contentColor = chrome.ink,
                                                    border = BorderStroke(0.5.dp, chrome.borderSubtle),
                                                    shadowElevation = 12.dp * chipsGlassProgress,
                                                    surfaceAlphaMultiplier = chipsGlassProgress,
                                                    useThemeAppearance = useThemeCollectionsAppearance,
                                                    modifier = Modifier.fillMaxSize(),
                                                ) {
                                                    Box(
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentAlignment = Alignment.CenterStart,
                                                    ) {
                                                        CollectionChipsBar(
                                                            collections = state.collections,
                                                            selectedId = state.query.selectedCollectionId,
                                                            pagerPositionProvider = {
                                                                pagerState.currentPage + pagerState.currentPageOffsetFraction
                                                            },
                                                            targetPageProvider = { pagerState.targetPage },
                                                            onSelect = callbacks.onCollectionSelected,
                                                            onCreateClick = { showCreateCollectionDialog = true },
                                                            showAddButton = collectionsBarState.showAddButton,
                                                            addButtonAlpha = collectionsBarState.addButtonAlpha,
                                                            trailingReserve = 0.dp,
                                                            fadeEndFraction = 0f,
                                                            backgroundColor = Color.Transparent,
                                                            isGlassPill = true,
                                                        )
                                                    }
                                                }
                                            } else {
                                                CollectionChipsBar(
                                                    collections = state.collections,
                                                    selectedId = state.query.selectedCollectionId,
                                                    pagerPositionProvider = {
                                                        pagerState.currentPage + pagerState.currentPageOffsetFraction
                                                    },
                                                    targetPageProvider = { pagerState.targetPage },
                                                    onSelect = callbacks.onCollectionSelected,
                                                    onCreateClick = { showCreateCollectionDialog = true },
                                                    showAddButton = collectionsBarState.showAddButton,
                                                    addButtonAlpha = collectionsBarState.addButtonAlpha,
                                                    trailingReserve = lerpDp(0.dp, 100.dp, headerCollapseProgress),
                                                    fadeEndFraction = headerCollapseProgress,
                                                    backgroundColor = headerBg,
                                                    isGlassPill = false,
                                                )
                                            }
                                        }
                                    }

                                    if (useLiquidHeader && glassPillProgress > 0.01f) {
                                        QuietGlassSurface(
                                            chrome = chrome,
                                            shape = CircleShape,
                                            color = chrome.surface,
                                            contentColor = chrome.ink,
                                            border = BorderStroke(0.5.dp, chrome.borderSubtle),
                                            shadowElevation = 12.dp * glassPillProgress,
                                            surfaceAlphaMultiplier = glassPillProgress,
                                            useThemeAppearance = useThemeCollectionsAppearance,
                                            modifier =
                                                Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(end = 8.dp, bottom = 2.dp)
                                                    .size(width = 96.dp, height = 44.dp),
                                        ) {
                                            val currentInk = LocalQuietGlassContentColor.current
                                            LaunchedEffect(currentInk) {
                                                if (currentInk != null) {
                                                    lensAdaptiveInk = currentInk
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier =
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(end = lerpDp(4.dp, 8.dp, glassPillProgress)),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(
                                            onClick = callbacks.onOpenSearch,
                                            modifier =
                                                Modifier
                                                    .zIndex(1f)
                                                    .graphicsLayer {
                                                        translationX = headerCollapseProgress * slotPx * 2f
                                                        translationY = actionTopOffsetPx
                                                    },
                                        ) {
                                            Icon(
                                                imageVector = Lucide.Search,
                                                contentDescription = stringResource(UiR.string.library_search_cd),
                                                tint = actionIconTint,
                                            )
                                        }
                                        IconButton(
                                            onClick = callbacks.onToggleViewMode,
                                            enabled = headerCollapseProgress < 0.5f,
                                            modifier =
                                                Modifier
                                                    .zIndex(0f)
                                                    .graphicsLayer {
                                                        translationX = headerCollapseProgress * slotPx * 2f
                                                        translationY = actionTopOffsetPx
                                                        scaleX = foldScale
                                                        scaleY = foldScale
                                                        alpha = foldAlpha
                                                    },
                                        ) {
                                            Icon(
                                                imageVector = viewModeIcon,
                                                contentDescription = stringResource(UiR.string.library_switch_layout_cd),
                                            )
                                        }
                                        Box(
                                            modifier =
                                                Modifier
                                                    .zIndex(0f)
                                                    .graphicsLayer {
                                                        translationX = headerCollapseProgress * slotPx
                                                        translationY = actionTopOffsetPx
                                                        scaleX = foldScale
                                                        scaleY = foldScale
                                                        alpha = foldAlpha
                                                    },
                                        ) {
                                            IconButton(
                                                onClick = { showSortMenu = true },
                                                enabled = headerCollapseProgress < 0.5f,
                                            ) {
                                                Icon(
                                                    Lucide.ArrowUpDown,
                                                    contentDescription = stringResource(UiR.string.library_sort_books_cd),
                                                )
                                            }
                                            if (!isHeaderCollapsed) {
                                                CompositionLocalProvider(
                                                    LocalQuietGlassBackdrop provides
                                                        if (useClearGlassContextMenu) libraryPopupBackdrop else null,
                                                ) {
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
                                            }
                                        }
                                        Box(
                                            modifier =
                                                Modifier
                                                    .zIndex(2f)
                                                    .graphicsLayer {
                                                        translationY = actionTopOffsetPx
                                                    },
                                        ) {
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
                                                    tint = actionIconTint,
                                                )
                                            }
                                            CompositionLocalProvider(
                                                LocalQuietGlassBackdrop provides
                                                    if (useClearGlassContextMenu) libraryPopupBackdrop else null,
                                            ) {
                                                if (isHeaderCollapsed) {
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
                                                QuietPopupMenu(
                                                    expanded = showOverflowMenu,
                                                    onDismissRequest = { showOverflowMenu = false },
                                                    chrome = chrome,
                                                ) {
                                                    val menuChrome = chrome.adaptedForQuietGlass()
                                                    if (isHeaderCollapsed) {
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.library_switch_layout_cd),
                                                            icon = viewModeIcon,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                callbacks.onToggleViewMode()
                                                            },
                                                        )
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.library_sort_books_cd),
                                                            icon = Lucide.ArrowUpDown,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                showSortMenu = true
                                                            },
                                                        )
                                                    }
                                                    QuietPopupMenuItem(
                                                        text = stringResource(UiR.string.library_file_scan),
                                                        icon = Lucide.FolderOpen,
                                                        chrome = chrome,
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            callbacks.onOpenFileScan()
                                                        },
                                                    )
                                                    QuietPopupMenuItem(
                                                        text = stringResource(UiR.string.import_book),
                                                        subtitle = stringResource(UiR.string.import_book_formats),
                                                        subtitleColor = menuChrome.inkMuted,
                                                        subtitleMaxLines = 2,
                                                        icon = Lucide.FilePlus,
                                                        chrome = menuChrome,
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            callbacks.onPickFile()
                                                        },
                                                    )
                                                    QuietPopupMenuItem(
                                                        text = stringResource(UiR.string.import_folder),
                                                        icon = Lucide.FolderPlus,
                                                        chrome = chrome,
                                                        onClick = {
                                                            showOverflowMenu = false
                                                            callbacks.onPickFolder()
                                                        },
                                                    )
                                                    if (overflowState.showCollections) {
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.nav_collections),
                                                            icon = Lucide.Layers,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                showCollectionsPickerDialog = true
                                                            },
                                                        )
                                                    }
                                                    if (overflowState.showSources) {
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.remote_sources),
                                                            icon = Lucide.FolderOpen,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                callbacks.onOpenSources()
                                                            },
                                                        )
                                                    }
                                                    if (overflowState.showToolbox) {
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.nav_toolbox),
                                                            icon = Lucide.ToolCase,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                callbacks.onOpenToolbox()
                                                            },
                                                        )
                                                    }
                                                    if (overflowState.showNotes) {
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.notes_title),
                                                            icon = Lucide.Pencil,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                callbacks.onOpenNotes()
                                                            },
                                                        )
                                                    }
                                                    if (overflowState.showStats) {
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.stats_title),
                                                            icon = Lucide.Clock,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                callbacks.onOpenStats()
                                                            },
                                                        )
                                                    }
                                                    if (overflowState.showNewCollection) {
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.new_collection),
                                                            icon = Lucide.Plus,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                showCreateCollectionDialog = true
                                                            },
                                                        )
                                                    }
                                                    if (overflowState.showSettings) {
                                                        QuietPopupMenuItem(
                                                            text = stringResource(UiR.string.settings_and_updates),
                                                            icon = Lucide.Settings,
                                                            chrome = chrome,
                                                            onClick = {
                                                                showOverflowMenu = false
                                                                callbacks.onOpenAppSettings()
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (useClearGlassContextMenu && contextMenuAnchor != null) {
                    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val scrimColor =
                        if (isDarkTheme) {
                            Color.Black.copy(alpha = 0.64f)
                        } else {
                            Color(0xFF1E1A16).copy(alpha = 0.42f)
                        }
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = contextMenuProgress.value.coerceIn(0f, 1f) }
                                .background(scrimColor),
                    )
                }
            }
        }

        val activeAnchor = contextMenuAnchor
        if (activeAnchor != null) {
            val liveCollectionIds =
                state.allBooks
                    .firstOrNull { it.id == activeAnchor.book.id }
                    ?.collectionIds
                    ?: activeAnchor.book.collectionIds
            LibraryBookContextMenuOverlay(
                anchor = activeAnchor,
                collections = state.collections,
                currentCollectionIds = liveCollectionIds,
                rootOriginInRoot = rootOriginInRoot,
                progress = contextMenuProgress,
                onDismissComplete = { contextMenuAnchor = null },
                onOpenDetails = { book, coverBounds ->
                    callbacks.onOpenBookDetailWithHero?.invoke(book, coverBounds)
                        ?: callbacks.onOpenBookDetail(book)
                },
                onAddToCollection = { book -> collectionSheetBookIds = listOf(book.id.value) },
                onToggleCollection = { book, collectionId, assign ->
                    val latestBook = state.allBooks.firstOrNull { it.id == book.id } ?: book
                    val next = computeBatchCollectionAssignment(latestBook.collectionIds, collectionId, assign)
                    callbacks.onSetCollections(latestBook.id, next)
                },
                onCreateCollection = callbacks.onCreateCollection,
                onSelectMultiple = { book ->
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    selectionState = enterMultiSelectWith(book.id.value)
                },
                onRemove = { book -> deleteConfirmBooks = listOf(book) },
                onDeleteFromDisk = { book -> deleteFromDiskConfirmBook = book },
                glassBackdrop = if (useClearGlassContextMenu) contextMenuLensBackdrop else null,
            )
        }
    }

    val anyLibraryModalBackdrop =
        if (
            useClearGlassContextMenu &&
            (
                collectionSheetBookIds != null ||
                    deleteConfirmBooks != null ||
                    deleteFromDiskConfirmBook != null ||
                    showCollectionsPickerDialog ||
                    showCreateCollectionDialog ||
                    state.showFolderScanDialog ||
                    state.showAppSettingsDialog
            )
        ) {
            libraryPopupBackdrop
        } else {
            null
        }
    CompositionLocalProvider(LocalQuietGlassBackdrop provides anyLibraryModalBackdrop) {
        val activeCollectionIds = collectionSheetBookIds
        if (activeCollectionIds != null) {
            val targetBooks =
                remember(activeCollectionIds, state.allBooks) {
                    val idSet = activeCollectionIds.toSet()
                    resolveSelectedLibraryBooks(state, idSet)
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

        val pendingDeleteBooks =
            deleteConfirmBooks?.let { requested ->
                remember(requested, state.allBooks) {
                    resolveSelectedLibraryBooks(state, requested.mapTo(mutableSetOf()) { it.id.value })
                }
            }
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
        } else if (pendingDeleteBooks != null && !state.isLoading) {
            LaunchedEffect(pendingDeleteBooks) { deleteConfirmBooks = null }
        }

        val pendingDiskDeleteBook = deleteFromDiskConfirmBook
        if (pendingDiskDeleteBook != null) {
            LibraryDeleteConfirmSheet(
                targetBooks = listOf(pendingDiskDeleteBook),
                deleteFromDisk = true,
                onConfirm = {
                    deleteFromDiskConfirmBook = null
                    callbacks.onDeleteBookFromDisk(pendingDiskDeleteBook)
                },
                onDismiss = { deleteFromDiskConfirmBook = null },
            )
        }

        if (showCollectionsPickerDialog) {
            QuietAlertDialog(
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
                                icon = Lucide.Layers,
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
                onToggleIncludeBetaUpdates = callbacks.onToggleIncludeBetaUpdates,
                onCheckForUpdates = callbacks.onCheckForUpdates,
                onOpenUpdateUrl = callbacks.onOpenUpdateUrl,
                onDismiss = callbacks.onDismissAppSettings,
            )
        }
    }
}

private const val ALL_COLLECTION_PAGE_KEY = "__all__"

internal fun booksForCollectionPage(
    allBooks: List<Book>,
    fallbackBooks: List<Book>,
    collectionId: String?,
): List<Book> {
    val source = if (allBooks.isNotEmpty() || fallbackBooks.isEmpty()) allBooks else fallbackBooks
    return if (collectionId == null) {
        source
    } else {
        source.filter { collectionId in it.collectionIds }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryContentBody(
    state: LibraryUiState,
    books: List<Book>,
    pageCollectionId: String?,
    transitionHooks: LibraryTransitionHooks,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    contextHiddenBookId: String?,
    onRegisterLaunchAnchor: (BookLaunchAnchor) -> Unit,
    onBookClick: (Book) -> Unit,
    onBookLongPressWithBounds: (Book, LibraryViewMode, Rect, Rect?, Float) -> Unit,
    onImportClick: () -> Unit,
    onRetry: () -> Unit,
    isActivePage: Boolean = true,
    topContentPadding: Dp = 0.dp,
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
        remember(books, liftingBookId) {
            if (liftingBookId == null) return@remember books
            val index = books.indexOfFirst { it.id.value == liftingBookId }
            if (index <= 0) {
                books
            } else {
                listOf(books[index]) + books.filterIndexed { i, _ -> i != index }
            }
        }
    when {
        state.isLoading -> DeferredLibraryLoading(stringResource(UiR.string.library_loading))
        state.errorMessage != null && books.isEmpty() ->
            ErrorStateView(
                message = state.errorMessage,
                retryLabel = stringResource(UiR.string.action_dismiss),
                onRetry = onRetry,
            )
        books.isEmpty() -> {
            val isFiltered = state.query.searchText.isNotBlank() || pageCollectionId != null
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
            val compactGrid = fixedCols >= 3
            val gridCoverMaxDimPx =
                if (compactGrid) COMPACT_GRID_COVER_MAX_DIM_PX else GRID_COVER_MAX_DIM_PX
            val cardInnerPadDp =
                when {
                    visuals.frameless -> 0.dp
                    compactGrid -> 6.dp
                    else -> spacing.xs
                }
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val availPx = with(density) { (maxWidth - spacing.md * 2).roundToPx().coerceAtLeast(1) }
                val gapPx = with(density) { gridGap.roundToPx() }
                val minColPx = with(density) { 148.dp.roundToPx() }
                val colCount = if (fixedCols > 0) fixedCols else maxOf(1, (availPx + gapPx) / (minColPx + gapPx))
                val innerPadPx = with(density) { cardInnerPadDp.roundToPx() }
                val prefetchCoverWidthPx =
                    (((availPx - gapPx * (colCount - 1)) / colCount) - innerPadPx * 2).coerceAtLeast(1)
                val prefetchCoverHeightPx =
                    (prefetchCoverWidthPx / visuals.coverAspectRatio).roundToInt().coerceAtLeast(1)
                PrefetchLibraryCovers(
                    books = presentedBooks,
                    maxDimPx = gridCoverMaxDimPx,
                    targetWidthPx = prefetchCoverWidthPx,
                    targetHeightPx = prefetchCoverHeightPx,
                    enabled = isActivePage,
                    firstVisibleIndexProvider = { gridState.firstVisibleItemIndex },
                    lastVisibleIndexProvider = {
                        gridState.layoutInfo.visibleItemsInfo
                            .lastOrNull()
                            ?.index ?: gridState.firstVisibleItemIndex
                    },
                )
                LaunchedEffect(liftingBookId) {
                    if (liftingBookId != null && gridState.firstVisibleItemIndex == 0) {
                        gridState.requestScrollToItem(0, gridState.firstVisibleItemScrollOffset)
                    }
                }
                val floatingBarClearance = LocalFloatingBottomBarClearance.current
                LazyVerticalGrid(
                    state = gridState,
                    columns = gridCells,
                    contentPadding =
                        PaddingValues(
                            start = spacing.md,
                            top = spacing.md + topContentPadding,
                            end = spacing.md,
                            bottom = spacing.md + floatingBarClearance,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(gridGap),
                    verticalArrangement = Arrangement.spacedBy(gridGap),
                ) {
                    items(presentedBooks, key = { it.id.value }, contentType = { it.format }) { book ->
                        val isTargetBook = transitionHooks.activeBookId == book.id.value
                        BookGridCard(
                            book = book,
                            visuals = visuals,
                            progress = if (visuals.showProgress) state.bookProgressMap[book.id.value] else null,
                            compactGrid = compactGrid,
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
                            trackCoverBounds = isTargetBook,
                            onCoverBoundsChanged = { coords ->
                                onRegisterLaunchAnchor(
                                    BookLaunchAnchor(
                                        bookId = book.id.value,
                                        mode = LibraryViewMode.GRID,
                                        boundsInRoot = coords.boundsInRoot(),
                                        slot = WeakReference(coords),
                                        cornerRadiusDp = book.faceRadius(visuals.coverRadiusDp.toFloat()),
                                        compact = compactGrid && visuals.showTitle,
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
                topContentPadding = topContentPadding,
            )
        }
        else -> {
            val visuals = resolveLibraryCardVisuals(state.readerSettings, isList = true)
            val thumbRadiusDp = (visuals.coverRadiusDp * 0.6f).toInt().coerceIn(2, 12).toFloat()
            val listState = rememberLazyListState()
            val listThumbHeightPx = with(LocalDensity.current) { 74.dp.roundToPx() }
            val listThumbWidthPx = with(LocalDensity.current) { (74f * visuals.coverAspectRatio).coerceIn(44f, 64f).dp.roundToPx() }
            PrefetchLibraryCovers(
                books = presentedBooks,
                maxDimPx = COMPACT_COVER_MAX_DIM_PX,
                targetWidthPx = listThumbWidthPx,
                targetHeightPx = listThumbHeightPx,
                enabled = isActivePage,
                firstVisibleIndexProvider = { listState.firstVisibleItemIndex },
                lastVisibleIndexProvider = {
                    listState.layoutInfo.visibleItemsInfo
                        .lastOrNull()
                        ?.index ?: listState.firstVisibleItemIndex
                },
            )
            LaunchedEffect(liftingBookId) {
                if (liftingBookId != null && listState.firstVisibleItemIndex == 0) {
                    listState.requestScrollToItem(0, listState.firstVisibleItemScrollOffset)
                }
            }
            val floatingBarClearance = LocalFloatingBottomBarClearance.current
            LazyColumn(
                state = listState,
                contentPadding =
                    PaddingValues(
                        start = spacing.md,
                        top = spacing.md + topContentPadding,
                        end = spacing.md,
                        bottom = spacing.md + floatingBarClearance,
                    ),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                items(presentedBooks, key = { it.id.value }, contentType = { it.format }) { book ->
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
                        trackCoverBounds = isTargetBook,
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

internal fun interpolateSlidingPillBounds(
    pagerPosition: Float,
    chipLeftsPx: List<Int>,
    chipWidthsPx: List<Int>,
): Pair<Float, Float>? {
    val count = minOf(chipLeftsPx.size, chipWidthsPx.size)
    if (count <= 0) return null
    val lastIndex = count - 1
    val clamped = pagerPosition.coerceIn(0f, lastIndex.toFloat())
    val lower = floor(clamped).toInt().coerceIn(0, lastIndex)
    val upper = ceil(clamped).toInt().coerceIn(0, lastIndex)
    val lowerWidth = chipWidthsPx[lower]
    val upperWidth = chipWidthsPx[upper]
    if (lowerWidth <= 0 || upperWidth <= 0) return null
    val fraction = (clamped - lower).coerceIn(0f, 1f)
    val left = chipLeftsPx[lower] + (chipLeftsPx[upper] - chipLeftsPx[lower]) * fraction
    val width = lowerWidth + (upperWidth - lowerWidth) * fraction
    return left to width
}

internal fun chipActiveFraction(
    pagerPosition: Float,
    chipIndex: Int,
): Float = (1f - abs(pagerPosition - chipIndex)).coerceIn(0f, 1f)

@Composable
private fun CollectionChipsBar(
    collections: List<BookCollection>,
    selectedId: String?,
    pagerPositionProvider: () -> Float,
    targetPageProvider: () -> Int,
    onSelect: (String?) -> Unit,
    onCreateClick: () -> Unit,
    showAddButton: Boolean = true,
    addButtonAlpha: Float = 1f,
    trailingReserve: Dp = 0.dp,
    fadeEndFraction: Float = 0f,
    backgroundColor: Color = Color.Transparent,
    isGlassPill: Boolean = false,
) {
    val spacing = LocalReaderSpacing.current
    val density = LocalDensity.current
    val tokens = rememberMaterialQuietChrome()
    val adaptiveInk = if (isGlassPill) LocalQuietGlassContentColor.current else null
    val chipActiveColor =
        if (adaptiveInk != null) {
            resolveAdaptiveGlassAccent(tokens.accent, adaptiveInk, fallbackDark = tokens.isDark)
        } else {
            tokens.accent
        }
    val chipInactiveColor = adaptiveInk?.copy(alpha = 0.86f) ?: tokens.inkMuted
    val scrollState = rememberScrollState()
    val chipCount = 1 + collections.size
    val chipLeftsPx = remember(chipCount) { mutableStateListOf<Int>().apply { repeat(chipCount) { add(0) } } }
    val chipWidthsPx = remember(chipCount) { mutableStateListOf<Int>().apply { repeat(chipCount) { add(0) } } }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var rowHeightPx by remember { mutableIntStateOf(0) }
    val horizontalPad = if (isGlassPill) 8.dp else spacing.md
    val horizontalPadPx = with(density) { horizontalPad.roundToPx() }
    val trailingReservePx = with(density) { trailingReserve.roundToPx() }
    val activePillColor = if (adaptiveInk != null) chipActiveColor.copy(alpha = 0.20f) else tokens.accentSoft

    LaunchedEffect(scrollState, chipCount, trailingReservePx) {
        snapshotFlow {
            val pos = pagerPositionProvider()
            val target = targetPageProvider().coerceIn(0, (chipCount - 1).coerceAtLeast(0))
            val edgeIdx =
                when {
                    pos - target > 0.08f -> (target + 1).coerceAtMost(chipCount - 1)
                    target - pos > 0.08f -> (target - 1).coerceAtLeast(0)
                    else -> target
                }
            Triple(target, edgeIdx, viewportWidthPx)
        }.collect { (target, edgeIdx, viewport) ->
            if (viewport <= 0) return@collect
            val focusIdx = if (edgeIdx != target) edgeIdx else target
            val left = chipLeftsPx.getOrElse(focusIdx) { 0 }
            val width = chipWidthsPx.getOrElse(focusIdx) { 0 }
            if (width <= 0) return@collect
            val itemStart = left + horizontalPadPx
            val itemEnd = itemStart + width
            val visibleStart = scrollState.value + horizontalPadPx
            val visibleEnd = scrollState.value + (viewport - trailingReservePx).coerceAtLeast(horizontalPadPx) - horizontalPadPx
            val desiredScroll =
                when {
                    itemStart < visibleStart -> (itemStart - horizontalPadPx).coerceAtLeast(0)
                    itemEnd > visibleEnd -> (itemEnd - (viewport - trailingReservePx) + horizontalPadPx).coerceAtLeast(0)
                    else -> null
                }
            if (desiredScroll != null && desiredScroll != scrollState.value) {
                scrollState.animateScrollTo(desiredScroll)
            }
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .onSizeChanged { viewportWidthPx = it.width },
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(
                        start = horizontalPad,
                        end = horizontalPad + trailingReserve,
                        top = if (isGlassPill) 4.dp else spacing.xs,
                        bottom = if (isGlassPill) 4.dp else spacing.xs,
                    ),
        ) {
            val activePillBounds =
                if (isGlassPill) {
                    interpolateSlidingPillBounds(
                        pagerPosition = pagerPositionProvider(),
                        chipLeftsPx = chipLeftsPx,
                        chipWidthsPx = chipWidthsPx,
                    )
                } else {
                    null
                }
            if (isGlassPill && activePillBounds != null && rowHeightPx > 0) {
                val (leftPx, widthPx) = activePillBounds
                val isBackdropDark = (adaptiveInk ?: tokens.ink).luminance() > 0.5f
                QuietGlassLensPill(
                    isBackdropDark = isBackdropDark,
                    expandProgress = 0f,
                    accentColor = chipActiveColor,
                    modifier =
                        Modifier
                            .offset { IntOffset(leftPx.roundToInt(), 0) }
                            .width(with(density) { widthPx.toDp() })
                            .height(with(density) { rowHeightPx.toDp() }),
                )
            }
            Row(
                modifier =
                    Modifier
                        .onSizeChanged { rowHeightPx = it.height }
                        .drawBehind {
                            if (isGlassPill) return@drawBehind
                            val bounds =
                                interpolateSlidingPillBounds(
                                    pagerPosition = pagerPositionProvider(),
                                    chipLeftsPx = chipLeftsPx,
                                    chipWidthsPx = chipWidthsPx,
                                ) ?: return@drawBehind
                            val (leftPx, widthPx) = bounds
                            val radius = size.height / 2f
                            drawRoundRect(
                                color = activePillColor,
                                topLeft = Offset(leftPx, 0f),
                                size = Size(widthPx, size.height),
                                cornerRadius = CornerRadius(radius, radius),
                            )
                        },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SlidingCollectionChip(
                    label = stringResource(UiR.string.library_all),
                    activeFraction = chipActiveFraction(pagerPositionProvider(), 0),
                    activeColor = chipActiveColor,
                    inactiveColor = chipInactiveColor,
                    onClick = { onSelect(null) },
                    modifier =
                        Modifier.onPlaced { coords ->
                            if (chipLeftsPx.isNotEmpty()) {
                                chipLeftsPx[0] = coords.positionInParent().x.roundToInt()
                                chipWidthsPx[0] = coords.size.width
                            }
                        },
                )
                collections.forEachIndexed { idx, collection ->
                    val chipIndex = idx + 1
                    SlidingCollectionChip(
                        label = "${collection.name} (${collection.bookCount})",
                        activeFraction = chipActiveFraction(pagerPositionProvider(), chipIndex),
                        activeColor = chipActiveColor,
                        inactiveColor = chipInactiveColor,
                        onClick = { onSelect(if (selectedId == collection.id) null else collection.id) },
                        modifier =
                            Modifier.onPlaced { coords ->
                                if (chipIndex < chipLeftsPx.size) {
                                    chipLeftsPx[chipIndex] = coords.positionInParent().x.roundToInt()
                                    chipWidthsPx[chipIndex] = coords.size.width
                                }
                            },
                    )
                }
                if (showAddButton && addButtonAlpha > 0.01f) {
                    SlidingCollectionChip(
                        label = stringResource(UiR.string.library_add_collection),
                        activeFraction = 0f,
                        activeColor = chipActiveColor,
                        inactiveColor = chipInactiveColor,
                        enabled = addButtonAlpha > 0.5f,
                        onClick = onCreateClick,
                        modifier =
                            Modifier.graphicsLayer {
                                alpha = addButtonAlpha
                                val s = 0.85f + 0.15f * addButtonAlpha
                                scaleX = s
                                scaleY = s
                            },
                    )
                }
            }
        }
        if (!isGlassPill && fadeEndFraction > 0.02f && backgroundColor != Color.Transparent) {
            val fadeAlpha = fadeEndFraction.coerceIn(0f, 1f)
            val scrimWidth = trailingReserve + 28.dp
            Box(
                modifier =
                    Modifier
                        .align(Alignment.CenterEnd)
                        .width(scrimWidth)
                        .height(48.dp)
                        .background(
                            Brush.horizontalGradient(
                                0f to Color.Transparent,
                                0.24f to backgroundColor.copy(alpha = fadeAlpha),
                                1f to backgroundColor.copy(alpha = fadeAlpha),
                            ),
                        ),
            )
        }
    }
}

@Composable
private fun SlidingCollectionChip(
    label: String,
    activeFraction: Float,
    activeColor: Color,
    inactiveColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = tween(durationMillis = 120, easing = CardPressEasing),
        label = "collectionChipScale",
    )
    val shape = RoundedCornerShape(999.dp)
    val textColor = lerp(inactiveColor, activeColor, activeFraction.coerceIn(0f, 1f))
    Box(
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }.clip(shape)
                .clickable(
                    enabled = enabled,
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                ).padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (activeFraction >= 0.5f) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
    val bookShadow: LibraryBookShadow = LibraryBookShadow.MEDIUM,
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
        bookShadow = settings.libraryBookShadow,
        progressStyle = progressStyle,
    )
}

@Composable
private fun LibraryItemContainer(
    unclippedFrameless: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    color: Color,
    border: BorderStroke?,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    if (unclippedFrameless) {
        Box(modifier = modifier) { content() }
    } else {
        Surface(
            shape = shape,
            color = color,
            border = border,
            modifier = modifier.clip(shape),
            content = content,
        )
    }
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
    trackCoverBounds: Boolean = false,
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
    val coverCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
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
    val isDarkSurface = MaterialTheme.colorScheme.background.red < 0.5f
    val coverShape = RoundedCornerShape(coverRadius)
    LibraryItemContainer(
        unclippedFrameless = visuals.frameless,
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
                .combinedClickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {
                        coverCoordsRef[0]?.takeIf { it.isAttached }?.let(onCoverBoundsChanged)
                        onClick()
                    },
                    onLongClick = {
                        if (onLongClickWithBounds != null) {
                            val bounds = coverCoordsRef[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
                            onLongClickWithBounds(bounds)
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
            BoxWithConstraints(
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
                    maxDimPxOverride = if (compactGrid) COMPACT_GRID_COVER_MAX_DIM_PX else GRID_COVER_MAX_DIM_PX,
                    targetWidthPx = constraints.maxWidth,
                    targetHeightPx = constraints.maxHeight,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .onPlaced { coords ->
                                coverCoordsRef[0] = coords
                                if (trackCoverBounds && !isCardPressed) onCoverBoundsChanged(coords)
                            }.graphicsLayer {
                                val hidden = hideCoverProvider()
                                alpha = if (hidden) 0f else 1f
                                shape = coverShape
                                clip = true
                                if (!hidden && visuals.bookShadow != LibraryBookShadow.OFF) {
                                    val darkBoost = if (isDarkSurface) 1.35f else 1f
                                    val elevation = visuals.bookShadow.elevationDp.dp
                                    shadowElevation = elevation.toPx()
                                    ambientShadowColor =
                                        Color.Black.copy(
                                            alpha = (visuals.bookShadow.ambientAlpha * darkBoost).coerceAtMost(0.95f),
                                        )
                                    spotShadowColor =
                                        Color.Black.copy(
                                            alpha = (visuals.bookShadow.spotAlpha * darkBoost).coerceAtMost(0.98f),
                                        )
                                }
                            }.then(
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
    trackCoverBounds: Boolean = false,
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
    val coverCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val rowCoordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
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
    val isDarkSurface = MaterialTheme.colorScheme.background.red < 0.5f
    val thumbShape = RoundedCornerShape(thumbRadius)
    LibraryItemContainer(
        unclippedFrameless = visuals.frameless && !(selectionMode && selected),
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
                .onPlaced { coords ->
                    rowCoordsRef[0] = coords
                }.combinedClickable(
                    interactionSource = rowInteraction,
                    indication = null,
                    onClick = {
                        coverCoordsRef[0]?.takeIf { it.isAttached }?.let(onCoverBoundsChanged)
                        onClick()
                    },
                    onLongClick = {
                        if (onLongClickWithBounds != null) {
                            val coverBounds = coverCoordsRef[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
                            val rowBounds = rowCoordsRef[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
                            onLongClickWithBounds(coverBounds, rowBounds)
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
            val thumbDensity = LocalDensity.current
            val thumbWidthPx = with(thumbDensity) { thumbWidth.roundToPx() }
            val thumbHeightPx = with(thumbDensity) { thumbHeight.roundToPx() }
            BookCoverThumbnail(
                book = book,
                compact = true,
                cornerRadius = thumbRadius,
                progressBar = if (showProgressBar) progress.toFloat() else null,
                coverStyle = coverStyle,
                targetWidthPx = thumbWidthPx,
                targetHeightPx = thumbHeightPx,
                modifier =
                    Modifier
                        .size(width = thumbWidth, height = thumbHeight)
                        .onPlaced { coords ->
                            coverCoordsRef[0] = coords
                            if (trackCoverBounds && !isRowPressed) onCoverBoundsChanged(coords)
                        }.graphicsLayer {
                            val hidden = hideCoverProvider()
                            alpha = if (hidden) 0f else 1f
                            shape = thumbShape
                            clip = true
                            if (!hidden && visuals.bookShadow != LibraryBookShadow.OFF) {
                                val darkBoost = if (isDarkSurface) 1.35f else 1f
                                shadowElevation = (visuals.bookShadow.elevationDp * 0.7f).dp.toPx()
                                ambientShadowColor =
                                    Color.Black.copy(
                                        alpha = (visuals.bookShadow.ambientAlpha * darkBoost).coerceAtMost(0.95f),
                                    )
                                spotShadowColor =
                                    Color.Black.copy(
                                        alpha = (visuals.bookShadow.spotAlpha * darkBoost).coerceAtMost(0.98f),
                                    )
                            }
                        },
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

private const val LIBRARY_LOADING_SPINNER_DELAY_MS = 250L

/**
 * Delays showing the Library loading spinner so fast Room emits (~10 ms on cold start) never
 * flash a transient loading screen before the grid renders.
 */
@Composable
private fun DeferredLibraryLoading(message: String) {
    var showSpinner by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LIBRARY_LOADING_SPINNER_DELAY_MS)
        showSpinner = true
    }
    if (showSpinner) {
        LoadingStateView(message)
    } else {
        Box(modifier = Modifier.fillMaxSize())
    }
}

private const val COMPACT_COVER_MAX_DIM_PX = 240
private const val COMPACT_GRID_COVER_MAX_DIM_PX = 720
private const val GRID_COVER_MAX_DIM_PX = 1080
internal const val DETAIL_COVER_MAX_DIM_PX = 1080
private const val COVER_CACHE_MIN_KB = 48 * 1024
private const val COVER_CACHE_MAX_KB = 128 * 1024
private const val COVER_PREFETCH_AHEAD = 36
private const val COVER_PREFETCH_BEHIND = 8
private const val COVER_PREFETCH_INITIAL = 16
private const val COVER_DECODE_CONCURRENCY = 8
private const val COVER_PREFETCH_CONCURRENCY = 4
private const val COVER_PREWARM_MAX_COUNT = 16
private const val COVER_WARMUP_MAX_COUNT = 500
private const val COVER_WARMUP_FILL_FRACTION = 0.85f
private const val COVER_WARMUP_CONCURRENCY = 2
private const val COVER_WARMUP_DELAY_MS = 450L

internal fun computeCoverCacheBudgetKb(maxHeapBytes: Long): Int {
    val heapKb = (maxHeapBytes / 1024L).coerceAtLeast(0L)
    return (heapKb / 5L).toInt().coerceIn(COVER_CACHE_MIN_KB, COVER_CACHE_MAX_KB)
}

internal fun computeFitTargetCoverSize(
    srcWidth: Int,
    srcHeight: Int,
    targetWidthPx: Int,
    targetHeightPx: Int,
): Pair<Int, Int> {
    if (srcWidth <= 0 || srcHeight <= 0 || targetWidthPx <= 0 || targetHeightPx <= 0) {
        return srcWidth to srcHeight
    }
    val scale =
        minOf(
            targetWidthPx.toFloat() / srcWidth.toFloat(),
            targetHeightPx.toFloat() / srcHeight.toFloat(),
            1f,
        )
    if (scale >= 1f) return srcWidth to srcHeight
    val targetW = (srcWidth * scale).roundToInt().coerceAtLeast(1)
    val targetH = (srcHeight * scale).roundToInt().coerceAtLeast(1)
    return targetW to targetH
}

internal fun snapCoverTargetPx(px: Int): Int = ((px.coerceAtLeast(1) + 2) and 3.inv()).coerceAtLeast(4)

internal fun computeTargetCoverSize(
    srcWidth: Int,
    srcHeight: Int,
    maxDimPx: Int,
): Pair<Int, Int> {
    if (srcWidth <= 0 || srcHeight <= 0 || maxDimPx <= 0) return srcWidth to srcHeight
    val longest = maxOf(srcWidth, srcHeight)
    if (longest <= maxDimPx) return srcWidth to srcHeight
    val scale = maxDimPx.toFloat() / longest.toFloat()
    val targetW = (srcWidth * scale).roundToInt().coerceAtLeast(1)
    val targetH = (srcHeight * scale).roundToInt().coerceAtLeast(1)
    return targetW to targetH
}

internal fun computeCoverPrefetchIndices(
    totalCount: Int,
    firstVisible: Int,
    lastVisible: Int,
    scrollingForward: Boolean,
    aheadCount: Int = COVER_PREFETCH_AHEAD,
    behindCount: Int = COVER_PREFETCH_BEHIND,
): List<Int> {
    if (totalCount <= 0) return emptyList()
    val clampedFirst = firstVisible.coerceIn(0, totalCount - 1)
    val clampedLast = lastVisible.coerceIn(clampedFirst, totalCount - 1)
    val result = ArrayList<Int>(aheadCount + behindCount)
    if (scrollingForward) {
        val forwardEnd = (clampedLast + aheadCount).coerceAtMost(totalCount - 1)
        for (i in (clampedLast + 1)..forwardEnd) result.add(i)
        val backwardStart = (clampedFirst - behindCount).coerceAtLeast(0)
        for (i in (clampedFirst - 1) downTo backwardStart) result.add(i)
    } else {
        val backwardStart = (clampedFirst - aheadCount).coerceAtLeast(0)
        for (i in (clampedFirst - 1) downTo backwardStart) result.add(i)
        val forwardEnd = (clampedLast + behindCount).coerceAtMost(totalCount - 1)
        for (i in (clampedLast + 1)..forwardEnd) result.add(i)
    }
    return result
}

private object CoverBitmapCache {
    private val cacheBudgetKb = computeCoverCacheBudgetKb(Runtime.getRuntime().maxMemory())
    private val decodeSemaphore = Semaphore(COVER_DECODE_CONCURRENCY)
    private val prefetchSemaphore = Semaphore(COVER_PREFETCH_CONCURRENCY)

    private val cache =
        object : android.util.LruCache<String, ImageBitmap>(cacheBudgetKb) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ): Int {
                val bytesPerPixel = if (value.config == ImageBitmapConfig.Rgb565) 2L else 4L
                return ((value.width.toLong() * value.height.toLong() * bytesPerPixel) / 1024L).toInt().coerceAtLeast(1)
            }
        }

    fun isWarmupFull(): Boolean = cache.size() >= (cacheBudgetKb * COVER_WARMUP_FILL_FRACTION).toInt()

    fun clear() {
        cache.evictAll()
    }

    fun get(
        path: String,
        maxDimPx: Int,
    ): ImageBitmap? = cache.get("$path@$maxDimPx")

    fun getForTarget(
        path: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): ImageBitmap? = cache.get("$path@${snapCoverTargetPx(targetWidthPx)}x${snapCoverTargetPx(targetHeightPx)}")

    fun put(
        path: String,
        maxDimPx: Int,
        bitmap: ImageBitmap,
    ) {
        cache.put("$path@$maxDimPx", bitmap)
    }

    fun putForTarget(
        path: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
        bitmap: ImageBitmap,
    ) {
        cache.put("$path@${snapCoverTargetPx(targetWidthPx)}x${snapCoverTargetPx(targetHeightPx)}", bitmap)
    }

    suspend fun getOrDecode(
        path: String,
        maxDimPx: Int,
        isPrefetch: Boolean = false,
    ): ImageBitmap? {
        get(path, maxDimPx)?.let { return it }
        val sem = if (isPrefetch) prefetchSemaphore else decodeSemaphore
        return sem.withPermit {
            get(path, maxDimPx)?.let { return@withPermit it }
            val decoded =
                withContext(Dispatchers.IO) {
                    CoverThumbnailDiskCache.read(path, maxDimPx, maxDimPx)?.let { (bmp, edge) ->
                        if (edge != null) {
                            ImageEdgeAnalysisCache.put(path, edge)
                        } else {
                            ImageEdgeAnalysisCache.precompute(path, bmp)
                        }
                        return@withContext bmp
                    }
                    runCatching { decodeSampled(path, maxDimPx) }
                        .getOrNull()
                        ?.also { bmp ->
                            val edge = ImageEdgeAnalysisCache.precompute(path, bmp)
                            CoverThumbnailDiskCache.write(path, maxDimPx, maxDimPx, bmp, edge)
                        }
                }
            if (decoded != null) {
                put(path, maxDimPx, decoded)
            }
            decoded
        }
    }

    suspend fun getOrDecodeForTarget(
        path: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
        isPrefetch: Boolean = false,
    ): ImageBitmap? {
        val snapW = snapCoverTargetPx(targetWidthPx)
        val snapH = snapCoverTargetPx(targetHeightPx)
        getForTarget(path, snapW, snapH)?.let { return it }
        val sem = if (isPrefetch) prefetchSemaphore else decodeSemaphore
        return sem.withPermit {
            getForTarget(path, snapW, snapH)?.let { return@withPermit it }
            val decoded =
                withContext(Dispatchers.IO) {
                    CoverThumbnailDiskCache.read(path, snapW, snapH)?.let { (bmp, edge) ->
                        if (edge != null) {
                            ImageEdgeAnalysisCache.put(path, edge)
                        } else {
                            ImageEdgeAnalysisCache.precompute(path, bmp)
                        }
                        return@withContext bmp
                    }
                    runCatching { decodeSampledForTarget(path, snapW, snapH) }
                        .getOrNull()
                        ?.also { bmp ->
                            val edge = ImageEdgeAnalysisCache.precompute(path, bmp)
                            CoverThumbnailDiskCache.write(path, snapW, snapH, bmp, edge)
                        }
                }
            if (decoded != null) {
                putForTarget(path, snapW, snapH, decoded)
            }
            decoded
        }
    }

    fun decodeSampledForTarget(
        path: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val (fitW, fitH) = computeFitTargetCoverSize(bounds.outWidth, bounds.outHeight, targetWidthPx, targetHeightPx)
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= fitW && bounds.outHeight / (sampleSize * 2) >= fitH) {
            sampleSize *= 2
        }
        val opts =
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
        val finalBitmap =
            if (fitW >= decoded.width && fitH >= decoded.height) {
                decoded
            } else {
                Bitmap.createScaledBitmap(decoded, fitW, fitH, true).also { scaled ->
                    if (scaled !== decoded) {
                        decoded.recycle()
                    }
                }
            }
        // Pixel-matched thumbnails skip mipmaps to prevent mip-level softening of fine text.
        finalBitmap.setHasMipMap(false)
        return finalBitmap.asImageBitmap()
    }

    fun decodeSampled(
        path: String,
        maxDimPx: Int,
    ): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= maxDimPx || bounds.outHeight / (sampleSize * 2) >= maxDimPx) {
            sampleSize *= 2
        }
        val opts =
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
        val (targetW, targetH) = computeTargetCoverSize(decoded.width, decoded.height, maxDimPx)
        val finalBitmap =
            if (targetW >= decoded.width && targetH >= decoded.height) {
                decoded
            } else {
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also { scaled ->
                    if (scaled !== decoded) {
                        decoded.recycle()
                    }
                }
            }
        finalBitmap.setHasMipMap(true)
        return finalBitmap.asImageBitmap()
    }
}

/** Initializes the persistent disk cache for pre-sized Library cover thumbnails. */
fun initLibraryCoverDiskCache(cacheDir: File) {
    CoverThumbnailDiskCache.init(cacheDir)
}

/**
 * Pre-decodes the first screenful of Library covers into memory during cold start so visible
 * tiles hit RAM on frame 1 instead of popping in one by one after the grid mounts.
 */
suspend fun prewarmLibraryCovers(
    context: Context,
    books: List<Book>,
    settings: ReaderSettings,
    displayWidthPx: Int,
    displayDensity: Float,
    maxCount: Int = COVER_PREWARM_MAX_COUNT,
): Int {
    var customWarmed = 0
    val artworkJob =
        if (books.isEmpty() || displayWidthPx <= 0 || displayDensity <= 0f) {
            null
        } else {
            val visuals = resolveLibraryCardVisuals(settings, isList = false)
            val fixedCols = settings.sanitizedLibraryGridColumns
            val compactGrid = fixedCols >= 3
            val outerPadPx = (16f * displayDensity).roundToInt()
            val availPx = (displayWidthPx - outerPadPx * 2).coerceAtLeast(1)
            val gapPx = ((if (compactGrid) 8f else 12f) * displayDensity).roundToInt()
            val minColPx = (148f * displayDensity).roundToInt()
            val colCount = if (fixedCols > 0) fixedCols else maxOf(1, (availPx + gapPx) / (minColPx + gapPx))
            val innerPadDp =
                when {
                    visuals.frameless -> 0f
                    compactGrid -> 6f
                    else -> 8f
                }
            val innerPadPx = (innerPadDp * displayDensity).roundToInt()
            val targetW = (((availPx - gapPx * (colCount - 1)) / colCount) - innerPadPx * 2).coerceAtLeast(1)
            val targetH = (targetW / visuals.coverAspectRatio).roundToInt().coerceAtLeast(1)
            val paths =
                books
                    .asSequence()
                    .mapNotNull { it.effectiveCoverPath }
                    .distinct()
                    .take(maxCount)
                    .toList()
            paths.takeIf { it.isNotEmpty() }?.let { Triple(it, targetW, targetH) }
        }
    coroutineScope {
        launch(Dispatchers.IO) {
            customWarmed = GeneratedCoverCache.prewarmRecent(context, maxCount = maxCount)
        }
        if (artworkJob != null) {
            val (paths, targetW, targetH) = artworkJob
            val nextIndex = AtomicInteger(0)
            val workerCount = minOf(COVER_DECODE_CONCURRENCY, paths.size)
            repeat(workerCount) {
                launch(Dispatchers.IO) {
                    while (true) {
                        val idx = nextIndex.getAndIncrement()
                        if (idx >= paths.size) break
                        CoverBitmapCache.getOrDecodeForTarget(paths[idx], targetW, targetH, isPrefetch = false)
                    }
                }
            }
        }
    }
    return (artworkJob?.first?.size ?: 0) + customWarmed
}

/** Clears decoded cover thumbnails, generated cover bitmaps, and PBR cover caches (memory + disk). */
fun clearLibraryCoverCaches(context: Context) {
    CoverBitmapCache.clear()
    CoverThumbnailDiskCache.clear(context)
    GeneratedCoverCache.clearAll(context)
}

@Composable
private fun PrefetchLibraryCovers(
    books: List<Book>,
    maxDimPx: Int,
    enabled: Boolean,
    firstVisibleIndexProvider: () -> Int,
    lastVisibleIndexProvider: () -> Int,
    targetWidthPx: Int? = null,
    targetHeightPx: Int? = null,
) {
    val useExactTarget = targetWidthPx != null && targetHeightPx != null && targetWidthPx > 0 && targetHeightPx > 0
    val snapW =
        if (targetWidthPx != null && targetWidthPx > 0 && targetHeightPx != null &&
            targetHeightPx > 0
        ) {
            snapCoverTargetPx(targetWidthPx)
        } else {
            0
        }
    val snapH =
        if (targetWidthPx != null && targetWidthPx > 0 && targetHeightPx != null &&
            targetHeightPx > 0
        ) {
            snapCoverTargetPx(targetHeightPx)
        } else {
            0
        }
    LaunchedEffect(books, maxDimPx, snapW, snapH, enabled) {
        if (!enabled || books.isEmpty()) return@LaunchedEffect
        var previousFirst = firstVisibleIndexProvider()
        var warmedInitial = false
        snapshotFlow { firstVisibleIndexProvider() to lastVisibleIndexProvider() }
            .distinctUntilChanged()
            .collectLatest { (firstVisible, lastVisible) ->
                val scrollingForward = firstVisible >= previousFirst
                previousFirst = firstVisible
                val candidateIndices =
                    if (!warmedInitial) {
                        warmedInitial = true
                        val initialEnd = (COVER_PREFETCH_INITIAL - 1).coerceAtMost(books.lastIndex)
                        (0..initialEnd).toList()
                    } else {
                        computeCoverPrefetchIndices(
                            totalCount = books.size,
                            firstVisible = firstVisible,
                            lastVisible = lastVisible,
                            scrollingForward = scrollingForward,
                        )
                    }
                val missingPaths =
                    candidateIndices.mapNotNull { idx ->
                        val path = books.getOrNull(idx)?.effectiveCoverPath ?: return@mapNotNull null
                        val hit =
                            if (useExactTarget) {
                                CoverBitmapCache.getForTarget(path, snapW, snapH)
                            } else {
                                CoverBitmapCache.get(path, maxDimPx)
                            }
                        if (hit != null) null else path
                    }
                if (missingPaths.isEmpty()) return@collectLatest
                val nextIndex = AtomicInteger(0)
                val workerCount = minOf(COVER_PREFETCH_CONCURRENCY, missingPaths.size)
                coroutineScope {
                    repeat(workerCount) {
                        launch(Dispatchers.IO) {
                            while (true) {
                                val idx = nextIndex.getAndIncrement()
                                if (idx >= missingPaths.size) break
                                if (useExactTarget) {
                                    CoverBitmapCache.getOrDecodeForTarget(
                                        missingPaths[idx],
                                        snapW,
                                        snapH,
                                        isPrefetch = true,
                                    )
                                } else {
                                    CoverBitmapCache.getOrDecode(missingPaths[idx], maxDimPx, isPrefetch = true)
                                }
                            }
                        }
                    }
                }
            }
    }
    LaunchedEffect(books, maxDimPx, snapW, snapH, enabled) {
        if (!enabled || books.isEmpty()) return@LaunchedEffect
        delay(COVER_WARMUP_DELAY_MS)
        val warmupPaths =
            books
                .asSequence()
                .mapNotNull { it.effectiveCoverPath }
                .distinct()
                .take(COVER_WARMUP_MAX_COUNT)
                .toList()
        if (warmupPaths.isEmpty()) return@LaunchedEffect
        val nextIndex = AtomicInteger(0)
        val workerCount = minOf(COVER_WARMUP_CONCURRENCY, warmupPaths.size)
        coroutineScope {
            repeat(workerCount) {
                launch(Dispatchers.IO) {
                    while (!CoverBitmapCache.isWarmupFull()) {
                        val idx = nextIndex.getAndIncrement()
                        if (idx >= warmupPaths.size) break
                        val path = warmupPaths[idx]
                        if (useExactTarget) {
                            if (CoverBitmapCache.getForTarget(path, snapW, snapH) == null) {
                                CoverBitmapCache.getOrDecodeForTarget(path, snapW, snapH, isPrefetch = true)
                            }
                        } else if (CoverBitmapCache.get(path, maxDimPx) == null) {
                            CoverBitmapCache.getOrDecode(path, maxDimPx, isPrefetch = true)
                        }
                    }
                }
            }
        }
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
    maxDimPxOverride: Int? = null,
    targetWidthPx: Int? = null,
    targetHeightPx: Int? = null,
) {
    val coverPath = book.effectiveCoverPath
    val useExactTarget = targetWidthPx != null && targetHeightPx != null && targetWidthPx > 0 && targetHeightPx > 0
    val snapW =
        if (targetWidthPx != null && targetWidthPx > 0 && targetHeightPx != null &&
            targetHeightPx > 0
        ) {
            snapCoverTargetPx(targetWidthPx)
        } else {
            0
        }
    val snapH =
        if (targetWidthPx != null && targetWidthPx > 0 && targetHeightPx != null &&
            targetHeightPx > 0
        ) {
            snapCoverTargetPx(targetHeightPx)
        } else {
            0
        }
    val maxDimPx = maxDimPxOverride ?: if (compact) COMPACT_COVER_MAX_DIM_PX else GRID_COVER_MAX_DIM_PX
    // Fast in-memory LRU hit avoids main-thread BitmapFactory stalls when returning to Library.
    // When decoding an exact-pixel or higher-res stage cover, seed frame 0 with any cached thumbnail to avoid flashes.
    var bitmap by remember(coverPath, maxDimPx, snapW, snapH) {
        mutableStateOf(
            coverPath?.let { path ->
                val exact =
                    if (useExactTarget) {
                        CoverBitmapCache.getForTarget(path, snapW, snapH)
                    } else {
                        CoverBitmapCache.get(path, maxDimPx)
                    }
                exact
                    ?: CoverBitmapCache.get(path, maxDimPx)
                    ?: CoverBitmapCache.get(path, GRID_COVER_MAX_DIM_PX)
                    ?: CoverBitmapCache.get(path, COMPACT_COVER_MAX_DIM_PX)
            },
        )
    }
    var hasExactBitmap by remember(coverPath, maxDimPx, snapW, snapH) {
        mutableStateOf(
            coverPath != null &&
                (
                    if (useExactTarget) {
                        CoverBitmapCache.getForTarget(coverPath, snapW, snapH) != null
                    } else {
                        CoverBitmapCache.get(coverPath, maxDimPx) != null
                    }
                ),
        )
    }
    var decodeFailed by remember(coverPath, maxDimPx, snapW, snapH) { mutableStateOf(false) }
    LaunchedEffect(coverPath, maxDimPx, snapW, snapH) {
        if (coverPath != null && !hasExactBitmap) {
            val decoded =
                if (useExactTarget) {
                    CoverBitmapCache.getOrDecodeForTarget(coverPath, snapW, snapH)
                } else {
                    CoverBitmapCache.getOrDecode(coverPath, maxDimPx)
                }
            if (decoded != null) {
                bitmap = decoded
                hasExactBitmap = true
            } else if (bitmap == null) {
                decodeFailed = true
            }
        }
    }
    val loadedBitmap = bitmap
    val sheet = book.format == BookFormat.PDF
    val forceGenerated = coverStyle.renderMode == BookCoverRenderMode.GENERATED
    val isPendingCover = !forceGenerated && coverPath != null && loadedBitmap == null && !decodeFailed
    val showArtwork = !forceGenerated && (loadedBitmap != null || sheet)
    val paint = MaterialTheme.colorScheme
    Box(modifier = modifier.clip(RoundedCornerShape(cornerRadius))) {
        if (isPendingCover) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(if (sheet) paint.surface else paint.surfaceContainerHigh),
            )
        } else if (showArtwork) {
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
                    SmartFitImage(
                        bitmap = loadedBitmap,
                        contentDescription = book.effectiveTitle,
                        fitMode = coverStyle.artworkFitMode,
                        fallbackBackgroundColor = if (sheet) paint.surface else paint.surfaceContainerHigh,
                        blurFallbackOnBusyEdges = !compact,
                        edgeCacheKey = coverPath,
                        filterQuality = FilterQuality.Medium,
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
                coverStyle = coverStyle,
                targetWidthPx = if (useExactTarget) snapW else null,
                targetHeightPx = if (useExactTarget) snapH else null,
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

private data class LibraryTabSpec(
    val key: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String,
    val onClick: () -> Unit,
)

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
    floatingPill: Boolean = false,
    applyNavigationBarsPadding: Boolean = true,
    chrome: QuietChromeTokens? = null,
    onScan: () -> Unit = {},
    onToolbox: () -> Unit = {},
    onStats: () -> Unit = {},
) {
    val navLibraryLabel = stringResource(UiR.string.nav_library)
    val navCollectionsLabel = stringResource(UiR.string.nav_collections)
    val navSourcesLabel = stringResource(UiR.string.nav_sources)
    val navScanLabel = stringResource(UiR.string.nav_scan)
    val navToolboxLabel = stringResource(UiR.string.nav_toolbox)
    val navStatsLabel = stringResource(UiR.string.nav_stats)
    val navSettingsLabel = stringResource(UiR.string.nav_settings)
    val tabs =
        buildList {
            add(LibraryTabSpec("library", Lucide.Library, navLibraryLabel, onLibrary))
            if ("collections" in enabledItems) {
                add(LibraryTabSpec("collections", Lucide.Layers, navCollectionsLabel, onCollections))
            }
            if ("sources" in enabledItems) {
                add(LibraryTabSpec("sources", Lucide.FolderOpen, navSourcesLabel, onSources))
            }
            if ("scan" in enabledItems) {
                add(LibraryTabSpec("scan", Lucide.FolderOpen, navScanLabel, onScan))
            }
            if ("toolbox" in enabledItems) {
                add(LibraryTabSpec("toolbox", Lucide.ToolCase, navToolboxLabel, onToolbox))
            }
            if ("stats" in enabledItems) {
                add(LibraryTabSpec("stats", Lucide.Clock, navStatsLabel, onStats))
            }
            if ("settings" in enabledItems) {
                add(LibraryTabSpec("settings", Lucide.Settings, navSettingsLabel, onSettings))
            }
        }
    val selectedIndex = tabs.indexOfFirst { it.key == activeKey }.coerceAtLeast(0)
    val barChrome = chrome ?: rememberMaterialQuietChrome()

    if (floatingPill) {
        val chrome = barChrome
        val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
        val density = LocalDensity.current
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(if (applyNavigationBarsPadding) Modifier.navigationBarsPadding() else Modifier)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                val latestSelectedIndex by rememberUpdatedState(selectedIndex)
                val latestTabs by rememberUpdatedState(tabs)
                val wiggle = LocalQuietGlassConfig.current.liquidWiggle.coerceIn(0f, 1f)
                var isBarPressed by remember { mutableStateOf(false) }
                var dragIndex by remember { mutableStateOf<Float?>(null) }
                var dragSpeedSlotsPerSec by remember { mutableFloatStateOf(0f) }
                var dragEventSeq by remember { mutableIntStateOf(0) }
                val isDragging = dragIndex != null
                val indexDamping =
                    if (isDragging) {
                        0.84f - 0.08f * wiggle
                    } else {
                        (0.76f - 0.24f * wiggle).coerceIn(0.48f, 0.85f)
                    }
                val expandDamping = (0.78f - 0.18f * wiggle).coerceIn(0.58f, 0.82f)
                val targetIndex = dragIndex ?: selectedIndex.toFloat()
                val indexStiffness =
                    if (isDragging) {
                        (380f - 160f * wiggle).coerceAtLeast(200f)
                    } else {
                        290f
                    }
                val animatedIndex by animateFloatAsState(
                    targetValue = targetIndex,
                    animationSpec =
                        if (glassPolicy.reduceMotion) {
                            snap()
                        } else {
                            spring(
                                dampingRatio = indexDamping,
                                stiffness = indexStiffness,
                            )
                        },
                    label = "floating_pill_tab_lens",
                )
                // Decay live drag velocity back to zero quickly whenever the finger pauses mid-drag.
                LaunchedEffect(isDragging, dragEventSeq) {
                    if (isDragging && dragSpeedSlotsPerSec > 0.01f) {
                        delay(48L)
                        dragSpeedSlotsPerSec = 0f
                    }
                }
                // Damped elastic settle bounce triggered right as the pill arrives and stops at its target tab.
                val settleWiggle = remember { Animatable(0f) }
                var wasDragging by remember { mutableStateOf(false) }
                var prevSelectedIndex by remember { mutableIntStateOf(selectedIndex) }
                LaunchedEffect(isDragging, selectedIndex, glassPolicy.reduceMotion, wiggle) {
                    val dragEnded = wasDragging && !isDragging
                    val tabChanged = selectedIndex != prevSelectedIndex
                    wasDragging = isDragging
                    prevSelectedIndex = selectedIndex
                    if (isDragging) {
                        settleWiggle.snapTo(0f)
                    } else if (!glassPolicy.reduceMotion && wiggle > 0.01f && (dragEnded || tabChanged)) {
                        val destIndex = selectedIndex.toFloat()
                        snapshotFlow { kotlin.math.abs(animatedIndex - destIndex) }.first { it < 0.14f }
                        val impulse = (0.06f + 0.10f * wiggle).coerceAtMost(0.16f)
                        val bounceDamping = (0.42f - 0.12f * wiggle).coerceIn(0.28f, 0.45f)
                        settleWiggle.snapTo(-impulse)
                        settleWiggle.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = bounceDamping, stiffness = 240f),
                        )
                    }
                }
                val travelDistance = kotlin.math.abs(animatedIndex - targetIndex)
                val isLensActive = isBarPressed || isDragging || travelDistance > 0.04f
                val lensExpand by animateFloatAsState(
                    targetValue = if (isLensActive) 1f else 0f,
                    animationSpec =
                        if (glassPolicy.reduceMotion) {
                            snap()
                        } else {
                            spring(
                                dampingRatio = expandDamping,
                                stiffness = 300f,
                            )
                        },
                    label = "floating_pill_lens_expand",
                )
                val rawMotionSpeed =
                    maxOf(
                        (dragSpeedSlotsPerSec / 5.2f).coerceIn(0f, 1f),
                        (travelDistance * 1.45f).coerceIn(0f, 1f),
                    )
                val velocityStretch by animateFloatAsState(
                    targetValue = if (wiggle <= 0.01f) 0f else rawMotionSpeed,
                    animationSpec =
                        if (glassPolicy.reduceMotion) {
                            snap()
                        } else {
                            spring(dampingRatio = 0.78f, stiffness = 380f)
                        },
                    label = "floating_pill_velocity_stretch",
                )
                val motionStretchX = (velocityStretch * (0.24f + 0.20f * wiggle)).coerceIn(0f, 0.42f)
                val settlePulse = if (glassPolicy.reduceMotion) 0f else settleWiggle.value
                // Incompressible water-drop area conservation: scaleX * scaleY == targetArea.
                // Active Liquid Glass droplet inflates generously taller & rounder so it protrudes clearly past the bar.
                val targetArea = 1f + 0.48f * lensExpand
                val lensScaleX =
                    if (glassPolicy.reduceMotion) {
                        1f
                    } else {
                        (1f + 0.02f * lensExpand + motionStretchX + settlePulse).coerceIn(0.88f, 1.46f)
                    }
                val lensScaleY =
                    if (glassPolicy.reduceMotion) {
                        1f
                    } else {
                        val minScaleY = 0.84f + 0.36f * lensExpand
                        (targetArea / lensScaleX).coerceIn(minScaleY, 1.50f)
                    }
                var resolvedAdaptiveInk by remember { mutableStateOf<Color?>(null) }
                val isBackdropDark = resolvedAdaptiveInk?.let { it.luminance() > 0.5f } ?: chrome.isDark
                val selectedColor = resolveAdaptiveGlassAccent(chrome.accent, resolvedAdaptiveInk, chrome.isDark)
                val unselectedColor = resolvedAdaptiveInk?.copy(alpha = 0.86f) ?: chrome.inkMuted
                val glassEnabled = LocalQuietGlassEnabled.current
                val liquidGlass = LocalQuietGlassLiquid.current
                val useTopLens = glassEnabled && liquidGlass && glassPolicy.allowLiveRefraction
                val barLensBackdrop = rememberQuietGlassLensBackdrop()

                BoxWithConstraints(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp),
                ) {
                    val tabCount = tabs.size.coerceAtLeast(1)
                    val innerMaxWidth = (maxWidth - 8.dp).coerceAtLeast(0.dp)
                    val slotWidth = innerMaxWidth / tabCount
                    val slotWidthPx = with(density) { slotWidth.toPx() }
                    val restPillAlpha = if (useTopLens) (1f - lensExpand).coerceIn(0f, 1f) else 1f

                    // Base floating glass bar + flat rest pill + tab icons/labels captured for the active lens overlay
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .captureQuietGlassLensBackdrop(
                                    barLensBackdrop,
                                    enabled = useTopLens && (isLensActive || lensExpand > 0.01f),
                                ),
                    ) {
                        val useThemeNavAppearance = !LocalQuietGlassConfig.current.shouldNavBarUseAdaptiveAppearance()
                        QuietGlassSurface(
                            chrome = chrome,
                            shape = CircleShape,
                            color = chrome.surface,
                            contentColor = chrome.ink,
                            border = BorderStroke(0.5.dp, chrome.borderSubtle),
                            shadowElevation = 14.dp,
                            useThemeAppearance = useThemeNavAppearance,
                            modifier = Modifier.matchParentSize(),
                        ) {
                            val currentInk = LocalQuietGlassContentColor.current
                            LaunchedEffect(currentInk) {
                                resolvedAdaptiveInk = currentInk
                            }
                        }

                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(4.dp)
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                isBarPressed = event.changes.any { it.pressed }
                                            }
                                        }
                                    }.pointerInput(tabs.size, tabs.map { it.key }) {
                                        detectHorizontalDragGestures(
                                            onDragStart = { offset ->
                                                val count = latestTabs.size.coerceAtLeast(1)
                                                dragSpeedSlotsPerSec = 0f
                                                if (size.width > 0) {
                                                    val slotW = size.width.toFloat() / count
                                                    dragIndex = ((offset.x / slotW) - 0.5f).coerceIn(0f, (count - 1).toFloat())
                                                }
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                val count = latestTabs.size.coerceAtLeast(1)
                                                if (size.width > 0) {
                                                    val slotW = size.width.toFloat() / count
                                                    val dtSec =
                                                        ((change.uptimeMillis - change.previousUptimeMillis).coerceAtLeast(8L)) / 1000f
                                                    val instSpeed = (kotlin.math.abs(dragAmount) / slotW / dtSec).coerceIn(0f, 14f)
                                                    dragSpeedSlotsPerSec = dragSpeedSlotsPerSec * 0.45f + instSpeed * 0.55f
                                                    dragEventSeq += 1
                                                    dragIndex =
                                                        ((change.position.x / slotW) - 0.5f)
                                                            .coerceIn(0f, (count - 1).toFloat())
                                                }
                                            },
                                            onDragCancel = {
                                                dragIndex = null
                                                dragSpeedSlotsPerSec = 0f
                                            },
                                            onDragEnd = {
                                                val currentTabs = latestTabs
                                                val finalIdx =
                                                    dragIndex
                                                        ?.let { kotlin.math.round(it).toInt() }
                                                        ?.coerceIn(0, currentTabs.lastIndex)
                                                dragIndex = null
                                                dragSpeedSlotsPerSec = 0f
                                                if (finalIdx != null && finalIdx != latestSelectedIndex) {
                                                    currentTabs[finalIdx].onClick()
                                                }
                                            },
                                        )
                                    },
                        ) {
                            // High-contrast translucent inset pill behind the active tab at rest
                            QuietGlassLensPill(
                                isBackdropDark = isBackdropDark,
                                expandProgress = 0f,
                                accentColor = selectedColor,
                                modifier =
                                    Modifier
                                        .offset { IntOffset(kotlin.math.round(animatedIndex * slotWidthPx).toInt(), 0) }
                                        .width(slotWidth)
                                        .height(48.dp)
                                        .graphicsLayer {
                                            val restScaleX = (1f + settlePulse).coerceIn(0.84f, 1.18f)
                                            scaleX = restScaleX
                                            scaleY = 1f / restScaleX
                                            alpha = restPillAlpha
                                        },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                tabs.forEachIndexed { idx, tab ->
                                    val isActive = if (isDragging) kotlin.math.round(targetIndex).toInt() == idx else idx == selectedIndex
                                    LibraryBarItem(
                                        icon = tab.icon,
                                        label = tab.label,
                                        selected = isActive,
                                        selectedColor = selectedColor,
                                        unselectedColor = unselectedColor,
                                        floatingPill = true,
                                        isBackdropDark = isBackdropDark,
                                        reduceMotion = glassPolicy.reduceMotion,
                                        onClick = tab.onClick,
                                        modifier =
                                            Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                    )
                                }
                            }
                        }
                    }

                    // Active clear Liquid Glass lens floating ABOVE the captured bar & icons during press/drag/slide.
                    // Sized via requiredSize (never graphicsLayer scale) so the captured backdrop stays 1:1 unstretched.
                    if (useTopLens && lensExpand > 0.01f) {
                        val lensHeight = 48.dp * lensScaleY
                        val lensWidth = maxOf(slotWidth * lensScaleX, lensHeight)
                        Box(
                            modifier =
                                Modifier
                                    .padding(4.dp)
                                    .offset { IntOffset(kotlin.math.round(animatedIndex * slotWidthPx).toInt(), 0) }
                                    .width(slotWidth)
                                    .height(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            QuietGlassLensPill(
                                isBackdropDark = isBackdropDark,
                                expandProgress = lensExpand,
                                lensBackdrop = barLensBackdrop,
                                modifier = Modifier.requiredSize(width = lensWidth, height = lensHeight),
                            )
                        }
                    }
                }
            }
        }
    } else {
        Surface(
            color = barChrome.surface,
            contentColor = barChrome.ink,
            tonalElevation = 0.dp,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(modifier = if (applyNavigationBarsPadding) Modifier.navigationBarsPadding() else Modifier) {
                HorizontalDivider(color = barChrome.border)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (tab in tabs) {
                        LibraryBarItem(
                            icon = tab.icon,
                            label = tab.label,
                            selected = tab.key == activeKey,
                            selectedColor = barChrome.accent,
                            unselectedColor = barChrome.inkMuted,
                            floatingPill = false,
                            onClick = tab.onClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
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
        val floatingBarClearance = LocalFloatingBottomBarClearance.current
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding =
                PaddingValues(
                    start = spacing.md,
                    top = spacing.xs,
                    end = spacing.md,
                    bottom = spacing.xs + floatingBarClearance,
                ),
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
                    icon = Lucide.Layers,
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
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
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
    selectedColor: Color = MaterialTheme.colorScheme.primary,
    unselectedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    floatingPill: Boolean = false,
    isBackdropDark: Boolean = false,
    reduceMotion: Boolean = false,
) {
    val color = if (selected) selectedColor else unselectedColor
    val rippleColor = selectedColor.copy(alpha = 0.08f)
    val density = LocalDensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && floatingPill && !reduceMotion) 0.92f else 1f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "library_bar_item_scale",
    )
    val haloColor =
        if (isBackdropDark) {
            Color.Black.copy(alpha = 0.52f)
        } else {
            Color.White.copy(alpha = 0.62f)
        }
    val labelStyle =
        if (floatingPill) {
            MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                shadow =
                    Shadow(
                        color = haloColor,
                        offset = Offset(0f, with(density) { 0.5.dp.toPx() }),
                        blurRadius = with(density) { 3.dp.toPx() },
                    ),
            )
        } else {
            MaterialTheme.typography.labelSmall
        }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }.then(if (floatingPill) Modifier.clip(CircleShape) else Modifier)
                .clickable(
                    interactionSource = interactionSource,
                    indication = if (floatingPill) null else ripple(bounded = true, color = rippleColor),
                    onClick = onClick,
                ).padding(vertical = if (floatingPill) 6.dp else 10.dp),
    ) {
        if (floatingPill) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = haloColor.copy(alpha = 0.36f),
                    modifier = Modifier.offset(y = 0.75.dp).size(20.dp),
                )
                Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
            }
        } else {
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(text = label, style = labelStyle, color = color, maxLines = 1)
    }
}

@Composable
private fun SortDropdownMenu(
    expanded: Boolean,
    current: LibrarySortOrder,
    onDismiss: () -> Unit,
    onSelect: (LibrarySortOrder) -> Unit,
) {
    val chrome = rememberMaterialQuietChrome()
    QuietPopupMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        chrome = chrome,
        minWidth = 160.dp,
        maxWidth = 220.dp,
    ) {
        val options =
            listOf(
                LibrarySortOrder.LAST_OPENED to stringResource(UiR.string.library_sort_last_opened),
                LibrarySortOrder.TITLE_ASC to stringResource(UiR.string.library_sort_title_az),
                LibrarySortOrder.AUTHOR_ASC to stringResource(UiR.string.library_sort_author_az),
                LibrarySortOrder.RECENTLY_ADDED to stringResource(UiR.string.library_sort_recently_added),
            )
        for ((order, label) in options) {
            QuietPopupMenuItem(
                text = label,
                leadingIcon = {
                    if (order == current) {
                        Icon(Lucide.Check, contentDescription = null, tint = chrome.accent, modifier = Modifier.size(16.dp))
                    } else {
                        Spacer(Modifier.size(16.dp))
                    }
                },
                chrome = chrome,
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
    QuietAlertDialog(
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
