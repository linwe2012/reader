package com.linleon.reader

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.linleon.reader.core.ui.theme.ReaderTheme
import com.linleon.reader.feature.library.LibraryScreen
import com.linleon.reader.feature.library.LibraryScreenCallbacks
import com.linleon.reader.feature.library.LibraryViewModel
import com.linleon.reader.feature.reader.ReaderNavigatorController
import com.linleon.reader.feature.reader.ReaderScreen
import com.linleon.reader.feature.reader.ReaderScreenCallbacks
import com.linleon.reader.feature.reader.ReaderViewModel
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.style.CustomFontImporter
import com.linleon.reader.feature.sources.SourcesScreen
import com.linleon.reader.feature.sources.SourcesScreenCallbacks
import com.linleon.reader.feature.sources.SourcesViewModel
import com.linleon.reader.feature.tts.TtsControlsSheet
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookImporter
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookmarkRepository
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.RemoteCatalogRepository
import com.linleon.reader.model.SourceProfileRepository
import com.linleon.reader.model.TtsController
import com.linleon.reader.model.TtsUiState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject
    lateinit var bookRepository: BookRepository

    @Inject
    lateinit var collectionRepository: CollectionRepository

    @Inject
    lateinit var bookmarkRepository: BookmarkRepository

    @Inject
    lateinit var progressRepository: ReadingProgressRepository

    @Inject
    lateinit var settingsRepository: ReaderSettingsRepository

    @Inject
    lateinit var bookImporter: BookImporter

    @Inject
    lateinit var sourceProfileRepository: SourceProfileRepository

    @Inject
    lateinit var remoteCatalogRepository: RemoteCatalogRepository

    @Inject
    lateinit var downloadManager: BookDownloadManager

    @Inject
    lateinit var publicationSession: ReadiumPublicationSession

    @Inject
    lateinit var customFontImporter: CustomFontImporter

    @Inject
    lateinit var ttsController: TtsController

    private var activeNavigatorController: ReaderNavigatorController? = null
    private var activeReaderViewModel: ReaderViewModel? = null
    private var volumeNavigationEnabled: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ReaderTheme {
                val navController = rememberNavController()
                val scope = rememberCoroutineScope()

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_LIBRARY,
                ) {
                    composable(ROUTE_LIBRARY) {
                        activeNavigatorController = null
                        activeReaderViewModel = null

                        val libraryViewModel: LibraryViewModel =
                            viewModel(
                                factory =
                                    simpleFactory {
                                        LibraryViewModel(
                                            bookRepository = bookRepository,
                                            collectionRepository = collectionRepository,
                                            bookImporter = bookImporter,
                                            downloadManager = downloadManager,
                                        )
                                    },
                            )
                        val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()

                        val filePicker =
                            rememberLauncherForActivityResult(
                                contract = ActivityResultContracts.OpenDocument(),
                            ) { uri ->
                                uri?.let { libraryViewModel.onImportDocument(it.toString()) }
                            }
                        val folderPicker =
                            rememberLauncherForActivityResult(
                                contract = ActivityResultContracts.OpenDocumentTree(),
                            ) { uri ->
                                uri?.let { libraryViewModel.onImportFolder(it.toString()) }
                            }

                        LibraryScreen(
                            state = uiState,
                            callbacks =
                                LibraryScreenCallbacks(
                                    onOpenBook = { book ->
                                        navController.navigate("reader/${book.id.value}")
                                    },
                                    onPickFile = {
                                        filePicker.launch(arrayOf("application/epub+zip", "application/pdf"))
                                    },
                                    onPickFolder = { folderPicker.launch(null) },
                                    onOpenSources = { navController.navigate(ROUTE_SOURCES) },
                                    onSearchTextChanged = libraryViewModel::onSearchTextChanged,
                                    onSortOrderChanged = libraryViewModel::onSortOrderChanged,
                                    onCollectionSelected = libraryViewModel::onCollectionSelected,
                                    onToggleViewMode = libraryViewModel::onToggleViewMode,
                                    onCreateCollection = libraryViewModel::onCreateCollection,
                                    onSaveMetadata = libraryViewModel::onSaveMetadataOverride,
                                    onSetCollections = libraryViewModel::onSetBookCollections,
                                    onRefreshBook = libraryViewModel::onRefreshBook,
                                    onRemoveBook = libraryViewModel::onRemoveFromLibrary,
                                    onDownloadBook = libraryViewModel::onDownloadBook,
                                    onDismissStatus = libraryViewModel::onDismissStatus,
                                ),
                        )
                    }

                    composable(
                        route = ROUTE_READER,
                        arguments = listOf(navArgument(ARG_BOOK_ID) { type = NavType.StringType }),
                    ) { entry ->
                        val rawBookId = entry.arguments?.getString(ARG_BOOK_ID) ?: return@composable
                        val bookId = remember(rawBookId) { BookId(rawBookId) }
                        val readerViewModel: ReaderViewModel =
                            viewModel(
                                key = "reader_$rawBookId",
                                factory =
                                    simpleFactory {
                                        ReaderViewModel(
                                            bookId = bookId,
                                            bookRepository = bookRepository,
                                            collectionRepository = collectionRepository,
                                            bookmarkRepository = bookmarkRepository,
                                            progressRepository = progressRepository,
                                            settingsRepository = settingsRepository,
                                            publicationSession = publicationSession,
                                            customFontImporter = customFontImporter,
                                            ttsController = ttsController,
                                            downloadManager = downloadManager,
                                        )
                                    },
                            )
                        val navigatorController = remember(rawBookId) { ReaderNavigatorController() }
                        val state by readerViewModel.uiState.collectAsStateWithLifecycle()
                        val openedPub by readerViewModel.openedPublication.collectAsStateWithLifecycle()
                        val ttsState by ttsController.state.collectAsStateWithLifecycle(initialValue = TtsUiState())
                        var showTtsSheet by remember { mutableStateOf(false) }

                        activeNavigatorController = navigatorController
                        activeReaderViewModel = readerViewModel
                        volumeNavigationEnabled = state.settings.volumeKeyNavigation

                        LaunchedEffect(state.settings.brightnessOverride) {
                            val attrs = window.attributes
                            attrs.screenBrightness = state.settings.brightnessOverride ?: -1f
                            window.attributes = attrs
                        }

                        LaunchedEffect(ttsState.currentSentence?.locator) {
                            val sentenceLocator = ttsState.currentSentence?.locator ?: return@LaunchedEffect
                            navigatorController.goToLocatorJson(sentenceLocator.toJson(), animated = true)
                        }

                        val fontPicker =
                            rememberLauncherForActivityResult(
                                contract = ActivityResultContracts.OpenDocument(),
                            ) { uri ->
                                uri?.let { readerViewModel.importCustomFont(it.toString()) }
                            }

                        Box(modifier = Modifier.fillMaxSize()) {
                            ReaderScreen(
                                state = state,
                                openedPublication = openedPub,
                                navigatorController = navigatorController,
                                callbacks =
                                    ReaderScreenCallbacks(
                                        onBack = {
                                            readerViewModel.flushProgressNow()
                                            navController.popBackStack()
                                        },
                                        onOpenTts = {
                                            showTtsSheet = true
                                            readerViewModel.startReadAloud()
                                        },
                                        onPickCustomFont = {
                                            fontPicker.launch(arrayOf("*/*"))
                                        },
                                        onLocatorChanged = readerViewModel::onLocatorChanged,
                                        onToggleOverlay = readerViewModel::toggleOverlay,
                                        onToggleBookmark = readerViewModel::toggleBookmarkAtCurrentPosition,
                                        onDeleteBookmark = readerViewModel::deleteBookmark,
                                        onSetTocVisible = readerViewModel::setTocSheetVisible,
                                        onSetSettingsVisible = readerViewModel::setSettingsSheetVisible,
                                        onSetCollectionsVisible = readerViewModel::setCollectionsDialogVisible,
                                        onSaveCollections = readerViewModel::setBookCollections,
                                        onUpdateSettings = readerViewModel::updateSettings,
                                        onDownloadBook = readerViewModel::downloadBook,
                                        onPauseDownload = readerViewModel::pauseDownload,
                                        onCancelDownload = readerViewModel::cancelDownload,
                                        onDismissZoomImage = { readerViewModel.setZoomedImageUrl(null) },
                                        onDismissStatus = readerViewModel::dismissStatus,
                                    ),
                            )

                            if (showTtsSheet) {
                                TtsControlsSheet(
                                    state = ttsState,
                                    onPlay = ttsController::play,
                                    onPause = ttsController::pause,
                                    onStop = ttsController::stop,
                                    onSkipPrevious = ttsController::skipPrevious,
                                    onSkipNext = ttsController::skipNext,
                                    onSetRate = ttsController::setSpeechRate,
                                    onSetPitch = ttsController::setPitch,
                                    onSetEngine = ttsController::setEngine,
                                    onSetSleepTimer = ttsController::setSleepTimerMinutes,
                                    onInstallPack = { packId ->
                                        scope.launch { ttsController.installVoicePack(packId) }
                                    },
                                    onDismiss = { showTtsSheet = false },
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                )
                            }
                        }
                    }

                    composable(ROUTE_SOURCES) {
                        val sourcesViewModel: SourcesViewModel =
                            viewModel(
                                factory =
                                    simpleFactory {
                                        SourcesViewModel(
                                            profileRepository = sourceProfileRepository,
                                            catalogRepository = remoteCatalogRepository,
                                            bookRepository = bookRepository,
                                            downloadManager = downloadManager,
                                        )
                                    },
                            )
                        val state by sourcesViewModel.uiState.collectAsStateWithLifecycle()

                        SourcesScreen(
                            state = state,
                            callbacks =
                                SourcesScreenCallbacks(
                                    onBack = {
                                        if (!sourcesViewModel.navigateUp()) {
                                            navController.popBackStack()
                                        }
                                    },
                                    onSaveProfile = { id, name, type, host, share, user, pass ->
                                        sourcesViewModel.saveProfile(
                                            id = id,
                                            name = name,
                                            type = type,
                                            hostOrUrl = host,
                                            shareName = share,
                                            username = user,
                                            password = pass,
                                        )
                                    },
                                    onDeleteProfile = sourcesViewModel::deleteProfile,
                                    onOpenProfile = sourcesViewModel::openProfile,
                                    onOpenEntry = sourcesViewModel::openEntry,
                                    onPauseDownload = sourcesViewModel::pauseDownload,
                                    onCancelDownload = sourcesViewModel::cancelDownload,
                                    onLoadNextPage = sourcesViewModel::loadNextPage,
                                    onSearchQueryChanged = sourcesViewModel::onSearchQueryChanged,
                                    onSubmitSearch = sourcesViewModel::submitSearch,
                                    onDismissStatus = sourcesViewModel::dismissStatus,
                                ),
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        activeReaderViewModel?.flushProgressNow()
        super.onPause()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        val nav = activeNavigatorController
        if (nav != null && volumeNavigationEnabled) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    nav.goForward(animated = true)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    nav.goBackward(animated = true)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private inline fun <reified VM : ViewModel> simpleFactory(crossinline creator: () -> VM): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = creator() as T
        }

    companion object {
        private const val ROUTE_LIBRARY = "library"
        private const val ROUTE_SOURCES = "sources"
        private const val ARG_BOOK_ID = "bookId"
        private const val ROUTE_READER = "reader/{$ARG_BOOK_ID}"
    }
}
