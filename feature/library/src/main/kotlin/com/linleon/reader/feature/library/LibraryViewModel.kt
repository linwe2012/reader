package com.linleon.reader.feature.library

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linleon.reader.feature.library.importer.SafBookImporter
import com.linleon.reader.model.AppUpdateChecker
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookFileDeleteResult
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookImporter
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookmarkRepository
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.DownloadRequest
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.FolderScanPreview
import com.linleon.reader.model.FolderScanRepository
import com.linleon.reader.model.ImportResult
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.LibraryTitleBarMode
import com.linleon.reader.model.LibraryViewMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.ScanProgress
import com.linleon.reader.model.TextEncodingDetector
import com.linleon.reader.model.VersionComparator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Immutable UI state for the Library screen. */
data class LibraryUiState(
    val isLoading: Boolean = true,
    val isImporting: Boolean = false,
    val scanProgress: ScanProgress? = null,
    val books: List<Book> = emptyList(),
    val allBooks: List<Book> = emptyList(),
    val bookProgressMap: Map<String, Double> = emptyMap(),
    val bookmarkCounts: Map<String, Int> = emptyMap(),
    val collections: List<BookCollection> = emptyList(),
    val folderScanConfigs: List<FolderScanConfig> = emptyList(),
    val activeFolderConfig: FolderScanConfig? = null,
    val folderScanPreview: FolderScanPreview? = null,
    val showFolderScanDialog: Boolean = false,
    val showAppSettingsDialog: Boolean = false,
    val appLanguageTag: String = "",
    val readerSettings: ReaderSettings = ReaderSettings(),
    val updateState: UpdateCheckUiState = UpdateCheckUiState(),
    val query: LibraryQuery = LibraryQuery(),
    val viewMode: LibraryViewMode = LibraryViewMode.GRID,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val scanFeedback: ScanFeedback? = null,
)

data class ScanFeedback(
    val outcome: ScanOutcome,
    val result: ImportResult = ImportResult(),
)

enum class ScanOutcome { COMPLETE, PARTIAL, FAILED, CANCELLED }

internal fun ImportResult.coversSelectedFolders(config: FolderScanConfig): Boolean =
    // Device SQL omits system directories and evaluates exclusions from a different root.
    config.includeHiddenFolders &&
        config.excludedPaths.isEmpty() &&
        config.excludedPatterns.isEmpty() &&
        errors.isEmpty() &&
        (importedCount > 0 || updatedCount > 0 || skippedCount > 0)

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val bookRepository: BookRepository,
    private val collectionRepository: CollectionRepository,
    private val bookImporter: BookImporter,
    private val downloadManager: BookDownloadManager? = null,
    private val folderScanRepository: FolderScanRepository? = null,
    private val settingsRepository: ReaderSettingsRepository? = null,
    private val updateChecker: AppUpdateChecker? = null,
    private val currentVersion: String = "0.1.0",
    private val isDebugBuild: Boolean = false,
    private val progressRepository: ReadingProgressRepository? = null,
    private val bookmarkRepository: BookmarkRepository? = null,
) : ViewModel() {
    private val queryFlow = MutableStateFlow(LibraryQuery())
    private val viewModeFlow = MutableStateFlow(LibraryViewMode.GRID)
    private val isImportingFlow = MutableStateFlow(false)
    private val scanProgressFlow = MutableStateFlow<ScanProgress?>(null)
    private var activeScanJob: Job? = null
    private val scanFeedbackFlow = MutableStateFlow<ScanFeedback?>(null)
    private val errorFlow = MutableStateFlow<String?>(null)
    private val statusFlow = MutableStateFlow<String?>(null)
    private val folderDialogState = MutableStateFlow(FolderDialogState())
    private val appSettingsState =
        MutableStateFlow(
            AppSettingsState(
                updateState =
                    UpdateCheckUiState(
                        currentVersion = currentVersion,
                        isDebugBuild = isDebugBuild,
                    ),
            ),
        )
    private var startupUpdateCheckDone = false
    private var startupScanDone = false
    private var startupGarbledRepairDone = false
    private var startupCollectionRestored = false
    private var latestCollections: List<BookCollection>? = null
    private val settingsFlow = MutableStateFlow(ReaderSettings())

    private val allBooksFlow =
        queryFlow
            .map { it.copy(selectedCollectionId = null) }
            .distinctUntilChanged()
            .flatMapLatest { query ->
                bookRepository.observeBooks(query)
            }.catch { error ->
                errorFlow.value = error.message ?: "Unable to load library"
                emit(emptyList())
            }

    private val collectionsFlow =
        collectionRepository
            .observeCollections()
            .catch { emit(emptyList()) }

    private val folderConfigsFlow =
        folderScanRepository
            ?.observeConfigs()
            ?.catch { emit(emptyList()) }
            ?: MutableStateFlow(emptyList())

    private val progressMapFlow =
        progressRepository
            ?.observeAllProgress()
            ?.catch { emit(emptyList()) }
            ?: MutableStateFlow(emptyList())

    private val bookmarkCountsFlow =
        bookmarkRepository
            ?.observeBookmarkCounts()
            ?.catch { emit(emptyMap()) }
            ?: MutableStateFlow(emptyMap())

    init {
        viewModelScope.launch {
            allBooksFlow.collect { books ->
                if (!startupGarbledRepairDone && books.isNotEmpty()) {
                    startupGarbledRepairDone = true
                    repairGarbledTitles(books)
                }
            }
        }
        viewModelScope.launch {
            collectionsFlow.collect { collections ->
                latestCollections = collections
                if (startupCollectionRestored) {
                    val selectedId = queryFlow.value.selectedCollectionId
                    if (selectedId != null && collections.none { it.id == selectedId }) {
                        queryFlow.update { it.copy(selectedCollectionId = null) }
                        settingsRepository?.update { it.copy(lastLibraryCollectionId = null) }
                    }
                }
            }
        }
        settingsRepository?.let { repo ->
            viewModelScope.launch {
                repo.settings.collect { settings ->
                    settingsFlow.value = settings
                    if (!startupCollectionRestored) {
                        startupCollectionRestored = true
                        val savedId = settings.lastLibraryCollectionId?.takeIf { it.isNotBlank() }
                        if (savedId != null && queryFlow.value.selectedCollectionId == null) {
                            val knownCollections = latestCollections
                            if (knownCollections != null && knownCollections.none { it.id == savedId }) {
                                repo.update { it.copy(lastLibraryCollectionId = null) }
                            } else {
                                queryFlow.update { it.copy(selectedCollectionId = savedId) }
                            }
                        }
                    }
                    appSettingsState.update { current ->
                        current.copy(
                            languageTag = settings.appLanguageTag,
                            updateState =
                                current.updateState.copy(
                                    autoCheckEnabled = settings.autoCheckUpdates,
                                    includeBetaUpdates = settings.includeBetaUpdates,
                                ),
                        )
                    }
                    if (settings.autoCheckUpdates && !startupUpdateCheckDone) {
                        startupUpdateCheckDone = true
                        onCheckForUpdates(silentIfUpToDate = true)
                    }
                    if (settings.scanAutostart && !startupScanDone) {
                        startupScanDone = true
                        onStartDeltaScan()
                    }
                }
            }
        }
    }

    val uiState: StateFlow<LibraryUiState> =
        combine(
            combine(allBooksFlow, collectionsFlow, queryFlow, viewModeFlow) { allBooks, cols, q, mode ->
                val selectedId = q.selectedCollectionId
                val filteredBooks =
                    if (selectedId == null) {
                        allBooks
                    } else {
                        allBooks.filter { selectedId in it.collectionIds }
                    }
                LibraryCoreSlice(filteredBooks, allBooks, cols, q, mode)
            },
            combine(
                isImportingFlow,
                scanProgressFlow,
                errorFlow,
                statusFlow,
                scanFeedbackFlow,
            ) { importing, scanProg, err, status, feedback ->
                LibraryScanFlagsSlice(importing, scanProg, err, status, feedback)
            },
            combine(folderConfigsFlow, progressMapFlow, bookmarkCountsFlow, ::Triple),
            folderDialogState,
            combine(appSettingsState, settingsFlow, ::Pair),
        ) { core, flags, foldersProgressBookmarks, folderUi, appAndSettings ->
            val (folderConfigs, progressList, bmCounts) = foldersProgressBookmarks
            val (appUi, settings) = appAndSettings
            LibraryUiState(
                isLoading = false,
                isImporting = flags.isImporting,
                scanProgress = flags.scanProgress,
                books = core.books,
                allBooks = core.allBooks,
                bookProgressMap = progressList.associate { it.bookId.value to it.progression },
                bookmarkCounts = bmCounts.entries.associate { (k, v) -> k.value to v },
                collections = core.collections,
                folderScanConfigs = folderConfigs,
                activeFolderConfig = folderUi.activeConfig,
                folderScanPreview = folderUi.preview,
                showFolderScanDialog = folderUi.showDialog,
                showAppSettingsDialog = appUi.showDialog,
                appLanguageTag = appUi.languageTag,
                readerSettings = settings,
                updateState = appUi.updateState,
                query = core.query,
                viewMode = core.viewMode,
                errorMessage = flags.errorMessage,
                statusMessage = flags.statusMessage,
                scanFeedback = flags.scanFeedback,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue =
                LibraryUiState(
                    isLoading = true,
                    updateState =
                        UpdateCheckUiState(
                            currentVersion = currentVersion,
                            isDebugBuild = isDebugBuild,
                        ),
                ),
        )

    fun onSearchTextChanged(text: String) {
        queryFlow.value = queryFlow.value.copy(searchText = text)
    }

    fun onSortOrderChanged(order: LibrarySortOrder) {
        queryFlow.value = queryFlow.value.copy(sortOrder = order)
    }

    fun onCollectionSelected(collectionId: String?) {
        val normalized = collectionId?.takeIf { it.isNotBlank() }
        startupCollectionRestored = true
        queryFlow.update { it.copy(selectedCollectionId = normalized) }
        settingsRepository?.let { repo ->
            viewModelScope.launch {
                repo.update { it.copy(lastLibraryCollectionId = normalized) }
            }
        }
    }

    fun onToggleViewMode() {
        viewModeFlow.value =
            when (viewModeFlow.value) {
                LibraryViewMode.GRID -> LibraryViewMode.LIST
                LibraryViewMode.LIST -> LibraryViewMode.SPINE_SHELF
                LibraryViewMode.SPINE_SHELF -> LibraryViewMode.GRID
            }
    }

    fun onImportDocument(uriString: String) {
        startScan { bookImporter.importDocumentUri(uriString) }
    }

    fun onImportFolder(treeUriString: String) {
        startScan {
            val saved = folderScanRepository?.getConfig(treeUriString)
            val resolvedName =
                (bookImporter as? SafBookImporter)?.resolveTreeDisplayName(treeUriString)
                    ?: treeUriString
                        .substringAfterLast("%3A")
                        .substringAfterLast('/')
                        .ifBlank { "Selected folder" }
            val currentSettings = settingsFlow.value
            val config =
                saved?.copy(displayName = resolvedName) ?: FolderScanConfig(
                    treeUri = treeUriString,
                    displayName = resolvedName,
                    enabledFormats = currentSettings.scanEnabledFormats,
                    discoverTxt = currentSettings.scanDiscoverTxt,
                    minTxtSizeBytes = currentSettings.scanMinTxtSizeBytes,
                    includeHiddenFiles = currentSettings.scanIncludeHidden,
                    includeHiddenFolders = currentSettings.scanIncludeHidden,
                    excludedPaths = currentSettings.scanExcludedPaths,
                    excludedPatterns = currentSettings.scanExcludedPatterns,
                )
            if (saved == null) folderScanRepository?.saveConfig(config)
            scanFolder(config)
        }
    }

    private fun repairGarbledTitles(books: List<Book>) {
        val garbled = books.filter { TextEncodingDetector.looksGarbled(it.title) }
        if (garbled.isEmpty()) return
        viewModelScope.launch {
            var fixed = 0
            for (book in garbled) {
                if (runCatching { bookImporter.refreshBookMetadata(book.id) }.getOrDefault(false)) {
                    fixed += 1
                }
            }
            if (fixed > 0) {
                statusFlow.value = "Fixed text encoding for $fixed book${if (fixed == 1) "" else "s"}"
            }
        }
    }

    fun onCancelScan() {
        val job = activeScanJob ?: return
        job.cancel()
        // A scan cancelled before its first dispatch never enters the finally block.
        if (activeScanJob === job && !isImportingFlow.value) {
            activeScanJob = null
            scanFeedbackFlow.value = ScanFeedback(ScanOutcome.CANCELLED)
        }
    }

    private fun startScan(
        reportResult: Boolean = true,
        block: suspend () -> ImportResult,
    ) {
        if (activeScanJob != null || isImportingFlow.value) return
        val job =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                isImportingFlow.value = true
                scanProgressFlow.value = ScanProgress()
                errorFlow.value = null
                statusFlow.value = null
                scanFeedbackFlow.value = null
                try {
                    val result = block()
                    if (reportResult) {
                        val outcome =
                            when {
                                result.errors.isEmpty() -> ScanOutcome.COMPLETE
                                result.importedCount + result.updatedCount + result.skippedCount > 0 -> ScanOutcome.PARTIAL
                                else -> ScanOutcome.FAILED
                            }
                        scanFeedbackFlow.value = ScanFeedback(outcome, result)
                    }
                } catch (cancelled: CancellationException) {
                    scanFeedbackFlow.value = ScanFeedback(ScanOutcome.CANCELLED)
                    throw cancelled
                } catch (error: Exception) {
                    scanFeedbackFlow.value = ScanFeedback(ScanOutcome.FAILED)
                } finally {
                    scanProgressFlow.value = null
                    isImportingFlow.value = false
                    activeScanJob = null
                }
            }
        activeScanJob = job
        job.start()
    }

    private fun effectiveScanConfig(config: FolderScanConfig): FolderScanConfig {
        val settings = settingsFlow.value
        return config.copy(
            enabledFormats = settings.scanEnabledFormats,
            discoverTxt = settings.scanDiscoverTxt,
            minTxtSizeBytes = settings.scanMinTxtSizeBytes,
            includeHiddenFiles = settings.scanIncludeHidden,
            includeHiddenFolders = settings.scanIncludeHidden,
            excludedPaths = settings.scanExcludedPaths,
            excludedPatterns = settings.scanExcludedPatterns,
        )
    }

    private suspend fun scanFolder(
        config: FolderScanConfig,
        importer: BookImporter = bookImporter,
    ): ImportResult {
        val effective = effectiveScanConfig(config)
        val result =
            importer.importFolderWithConfig(effective) { progress ->
                scanProgressFlow.value = progress
            }
        if (result.errors.isEmpty()) {
            folderScanRepository?.markScanned(config.treeUri, System.currentTimeMillis())
        }
        return result
    }

    fun onRescanFolder(config: FolderScanConfig) {
        startScan { scanFolder(config) }
    }

    fun onStartDeltaScan() {
        startScan {
            val settings = settingsFlow.value
            val baseConfig = effectiveScanConfig(FolderScanConfig(treeUri = "mediastore://external", displayName = "Device"))
            var result = ImportResult()

            suspend fun scanSource(source: suspend () -> ImportResult): Boolean {
                val next =
                    try {
                        source()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        ImportResult(errors = listOf("Scan failed"))
                    }
                result =
                    ImportResult(
                        importedCount = result.importedCount + next.importedCount,
                        updatedCount = result.updatedCount + next.updatedCount,
                        skippedCount = result.skippedCount + next.skippedCount,
                        errors = result.errors + next.errors,
                    )
                return next.coversSelectedFolders(baseConfig)
            }
            val safImporter = (bookImporter as? SafBookImporter)?.forDeltaScan()
            var fullDeviceCovered = false
            if (safImporter != null && SafBookImporter.hasAllFilesAccess() &&
                (settings.scanEverywhereOnDevice || settings.scanInDownloads)
            ) {
                val deviceSucceeded =
                    scanSource {
                        safImporter.scanMediaStore(
                            downloadsOnly = !settings.scanEverywhereOnDevice,
                            config = baseConfig,
                            onProgress = { progress -> scanProgressFlow.value = progress },
                        )
                    }
                fullDeviceCovered = deviceSucceeded && settings.scanEverywhereOnDevice
            } else if (settings.scanEverywhereOnDevice || settings.scanInDownloads) {
                result = result.copy(errors = listOf("Device access unavailable"))
            }
            if (settings.scanInSelectedFolders) {
                val folders =
                    uiState.value.folderScanConfigs.filter { folder ->
                        folder.isEnabled &&
                            !(
                                fullDeviceCovered &&
                                    com.linleon.reader.feature.library.importer.MediaStoreQueryBuilder
                                        .resolvePrimaryRelativePath(folder.treeUri) != null
                            )
                    }
                for (folder in folders) scanSource { scanFolder(folder, safImporter ?: bookImporter) }
            }
            result
        }
    }

    fun onToggleFolderEnabled(
        treeUri: String,
        enabled: Boolean,
    ) {
        viewModelScope.launch {
            folderScanRepository?.setEnabled(treeUri, enabled)
        }
    }

    fun onUpdateScanSettings(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch {
            val repo = settingsRepository
            if (repo != null) {
                repo.update(transform)
            } else {
                settingsFlow.update(transform)
            }
        }
    }

    fun onSetLibraryTitleBarMode(mode: LibraryTitleBarMode) {
        onUpdateScanSettings { it.copy(libraryTitleBarMode = mode) }
    }

    fun onOpenFolderRulesDialog() {
        val configs = uiState.value.folderScanConfigs
        val first = configs.firstOrNull() ?: return
        folderDialogState.value = FolderDialogState(activeConfig = first, showDialog = true)
        onPreviewFolderScan(first)
    }

    fun onSelectFolderConfig(config: FolderScanConfig) {
        if (activeScanJob != null || isImportingFlow.value) return
        onPreviewFolderScan(config)
    }

    fun onPreviewFolderScan(config: FolderScanConfig) {
        startScan(reportResult = false) {
            folderDialogState.update { it.copy(activeConfig = config, preview = null) }
            val preview = bookImporter.previewFolderScan(config)
            folderDialogState.update { current ->
                if (current.activeConfig == config) current.copy(preview = preview) else current
            }
            ImportResult()
        }
    }

    fun onSaveAndScanFolder(config: FolderScanConfig) {
        startScan {
            folderScanRepository?.saveConfig(config)
            val result = bookImporter.importFolderWithConfig(config) { progress -> scanProgressFlow.value = progress }
            if (result.errors.isEmpty()) {
                folderScanRepository?.markScanned(config.treeUri, System.currentTimeMillis())
            }
            if (result.errors.isEmpty()) folderDialogState.value = FolderDialogState()
            result
        }
    }

    fun onDeleteFolderConfig(treeUri: String) {
        viewModelScope.launch {
            folderScanRepository?.deleteConfig(treeUri)
            folderDialogState.value = FolderDialogState()
            statusFlow.value = "Removed saved folder rule (books and files kept)"
        }
    }

    fun onDismissFolderDialog() {
        folderDialogState.value = FolderDialogState()
    }

    fun onOpenAppSettings() {
        appSettingsState.update { it.copy(showDialog = true) }
    }

    fun onDismissAppSettings() {
        appSettingsState.update { it.copy(showDialog = false) }
    }

    fun onSelectAppLanguage(languageTag: String) {
        viewModelScope.launch {
            settingsRepository?.update { it.copy(appLanguageTag = languageTag) }
            appSettingsState.update { it.copy(languageTag = languageTag) }
        }
    }

    fun onToggleAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository?.update { it.copy(autoCheckUpdates = enabled) }
            appSettingsState.update {
                it.copy(updateState = it.updateState.copy(autoCheckEnabled = enabled))
            }
        }
    }

    fun onToggleIncludeBetaUpdates(enabled: Boolean) {
        viewModelScope.launch {
            if (settingsRepository != null) {
                settingsRepository.update { it.copy(includeBetaUpdates = enabled) }
            } else {
                settingsFlow.update { it.copy(includeBetaUpdates = enabled) }
            }
            appSettingsState.update { state ->
                val current = state.updateState
                val clearBetaUpdate = !enabled && current.availableUpdate?.isPrerelease == true
                state.copy(
                    updateState =
                        current.copy(
                            includeBetaUpdates = enabled,
                            availableUpdate = if (clearBetaUpdate) null else current.availableUpdate,
                            recommendedAsset = if (clearBetaUpdate) null else current.recommendedAsset,
                            statusMessage = if (clearBetaUpdate) null else current.statusMessage,
                        ),
                )
            }
        }
    }

    fun onCheckForUpdates(silentIfUpToDate: Boolean = false) {
        val checker = updateChecker
        if (checker == null) {
            appSettingsState.update {
                it.copy(
                    updateState =
                        it.updateState.copy(
                            statusMessage = "Update checker is not configured.",
                        ),
                )
            }
            return
        }
        viewModelScope.launch {
            appSettingsState.update {
                it.copy(
                    updateState = it.updateState.copy(isChecking = true, statusMessage = null),
                )
            }
            val includeBeta = appSettingsState.value.updateState.includeBetaUpdates
            checker
                .checkForUpdate(currentVersion = currentVersion, includePrereleases = includeBeta)
                .onSuccess { info ->
                    if (info == null) {
                        appSettingsState.update {
                            it.copy(
                                updateState =
                                    it.updateState.copy(
                                        isChecking = false,
                                        availableUpdate = null,
                                        recommendedAsset = null,
                                        statusMessage = if (silentIfUpToDate) null else "You're up to date (v$currentVersion).",
                                    ),
                            )
                        }
                    } else {
                        val abis = runCatching { Build.SUPPORTED_ABIS.toList() }.getOrDefault(emptyList())
                        val best = VersionComparator.selectBestApkAsset(info.assets, abis)
                        appSettingsState.update {
                            it.copy(
                                updateState =
                                    it.updateState.copy(
                                        isChecking = false,
                                        availableUpdate = info,
                                        recommendedAsset = best,
                                        statusMessage = "Update available: ${info.title}",
                                    ),
                            )
                        }
                        if (silentIfUpToDate) {
                            statusFlow.value = "Update available: v${info.displayVersion}"
                        }
                    }
                }.onFailure { error ->
                    appSettingsState.update {
                        it.copy(
                            updateState =
                                it.updateState.copy(
                                    isChecking = false,
                                    statusMessage = if (silentIfUpToDate) null else (error.message ?: "Unable to check updates"),
                                ),
                        )
                    }
                }
        }
    }

    fun onSaveMetadataOverride(
        bookId: BookId,
        title: String?,
        author: String?,
    ) {
        viewModelScope.launch {
            bookRepository.updateMetadataOverride(
                bookId = bookId,
                override = BookMetadataOverride(title = title, author = author),
            )
            statusFlow.value = "Updated book details"
        }
    }

    fun onCreateCollection(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { collectionRepository.createCollection(trimmed) }
                .onSuccess { statusFlow.value = "Created collection ${it.name}" }
                .onFailure { errorFlow.value = it.message ?: "Unable to create collection" }
        }
    }

    fun onSetBookCollections(
        bookId: BookId,
        collectionIds: Set<String>,
    ) {
        viewModelScope.launch {
            collectionRepository.setBookCollections(bookId, collectionIds)
        }
    }

    fun onRefreshBook(bookId: BookId) {
        viewModelScope.launch {
            val ok = bookImporter.refreshBookMetadata(bookId)
            statusFlow.value = if (ok) "Refreshed metadata" else "Original file access was revoked"
        }
    }

    fun onRemoveFromLibrary(bookId: BookId) {
        viewModelScope.launch {
            bookRepository.removeFromLibrary(bookId)
            statusFlow.value = "Removed from library (source file kept)"
        }
    }

    fun onDeleteFromDisk(book: Book) {
        viewModelScope.launch {
            when (bookImporter.deleteBookFile(book)) {
                BookFileDeleteResult.DELETED -> {
                    bookRepository.removeFromLibrary(book.id)
                    statusFlow.value = "Deleted from library and disk"
                }
                BookFileDeleteResult.NOT_FOUND -> {
                    bookRepository.removeFromLibrary(book.id)
                    statusFlow.value = "Removed from library (file was not found on disk)"
                }
                BookFileDeleteResult.FAILED -> {
                    statusFlow.value = "Could not delete file from disk (permission denied or read-only)"
                }
            }
        }
    }

    fun onDownloadBook(book: Book) {
        val manager = downloadManager ?: return
        val profileId = book.sourceProfileId ?: return
        val remotePath = book.remotePath ?: book.sourceUri
        viewModelScope.launch {
            manager.enqueueDownload(
                DownloadRequest(
                    bookId = book.id,
                    profileId = profileId,
                    sourceType = book.sourceType,
                    remotePathOrUrl = remotePath,
                    format = book.format,
                    title = book.effectiveTitle,
                    author = book.effectiveAuthor,
                    expectedSizeBytes = book.fileSizeBytes,
                    expectedChecksumSha256 = book.checksumSha256,
                ),
            )
            statusFlow.value = "Queued download for ${book.effectiveTitle}"
        }
    }

    fun onUpdateAccentColor(hex: String?) {
        val repo = settingsRepository ?: return
        val normalized =
            hex
                ?.trim()
                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                ?.uppercase()
        viewModelScope.launch {
            repo.update { it.copy(accentColorHex = normalized) }
        }
    }

    fun onDismissStatus() {
        statusFlow.value = null
        errorFlow.value = null
        scanFeedbackFlow.value = null
    }

    private data class LibraryCoreSlice(
        val books: List<Book>,
        val allBooks: List<Book>,
        val collections: List<BookCollection>,
        val query: LibraryQuery,
        val viewMode: LibraryViewMode,
    )

    private data class LibraryScanFlagsSlice(
        val isImporting: Boolean,
        val scanProgress: ScanProgress?,
        val errorMessage: String?,
        val statusMessage: String?,
        val scanFeedback: ScanFeedback?,
    )

    private data class FolderDialogState(
        val activeConfig: FolderScanConfig? = null,
        val preview: FolderScanPreview? = null,
        val showDialog: Boolean = false,
    )

    private data class AppSettingsState(
        val showDialog: Boolean = false,
        val languageTag: String = "",
        val updateState: UpdateCheckUiState = UpdateCheckUiState(),
    )

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
