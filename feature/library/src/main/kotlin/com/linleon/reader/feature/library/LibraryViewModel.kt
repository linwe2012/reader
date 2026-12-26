package com.linleon.reader.feature.library

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linleon.reader.feature.library.importer.SafBookImporter
import com.linleon.reader.model.AppUpdateChecker
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookDownloadManager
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
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.LibraryViewMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.TextEncodingDetector
import com.linleon.reader.model.VersionComparator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Immutable UI state for the Library screen. */
data class LibraryUiState(
    val isLoading: Boolean = true,
    val isImporting: Boolean = false,
    val books: List<Book> = emptyList(),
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
)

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
    private val settingsFlow = MutableStateFlow(ReaderSettings())

    private val booksFlow =
        queryFlow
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
            booksFlow.collect { books ->
                if (!startupGarbledRepairDone && books.isNotEmpty()) {
                    startupGarbledRepairDone = true
                    repairGarbledTitles(books)
                }
            }
        }
        settingsRepository?.let { repo ->
            viewModelScope.launch {
                repo.settings.collect { settings ->
                    settingsFlow.value = settings
                    appSettingsState.update { current ->
                        current.copy(
                            languageTag = settings.appLanguageTag,
                            updateState = current.updateState.copy(autoCheckEnabled = settings.autoCheckUpdates),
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
            combine(booksFlow, collectionsFlow, queryFlow, viewModeFlow) { books, cols, q, mode ->
                LibraryCoreSlice(books, cols, q, mode)
            },
            combine(isImportingFlow, errorFlow, statusFlow, ::Triple),
            combine(folderConfigsFlow, progressMapFlow, bookmarkCountsFlow, ::Triple),
            folderDialogState,
            combine(appSettingsState, settingsFlow, ::Pair),
        ) { core, flags, foldersProgressBookmarks, folderUi, appAndSettings ->
            val (folderConfigs, progressList, bmCounts) = foldersProgressBookmarks
            val (appUi, settings) = appAndSettings
            LibraryUiState(
                isLoading = false,
                isImporting = flags.first,
                books = core.books,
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
                errorMessage = flags.second,
                statusMessage = flags.third,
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
        queryFlow.value = queryFlow.value.copy(selectedCollectionId = collectionId)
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
        viewModelScope.launch {
            isImportingFlow.value = true
            errorFlow.value = null
            runCatching { bookImporter.importDocumentUri(uriString) }
                .onSuccess { result ->
                    statusFlow.value =
                        when {
                            result.importedCount > 0 -> "Imported ${result.importedCount} book"
                            result.updatedCount > 0 -> "Updated existing book metadata"
                            result.errors.isNotEmpty() -> result.errors.first()
                            else -> "No supported books found"
                        }
                }.onFailure { error ->
                    errorFlow.value = error.message ?: "Failed to import book"
                }
            isImportingFlow.value = false
        }
    }

    fun onImportFolder(treeUriString: String) {
        viewModelScope.launch {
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
            folderScanRepository?.saveConfig(config)
            onRescanFolder(config)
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

    fun onRescanFolder(config: FolderScanConfig) {
        viewModelScope.launch {
            isImportingFlow.value = true
            errorFlow.value = null
            val currentSettings = settingsFlow.value
            val effective =
                config.copy(
                    enabledFormats = currentSettings.scanEnabledFormats,
                    discoverTxt = currentSettings.scanDiscoverTxt,
                    minTxtSizeBytes = currentSettings.scanMinTxtSizeBytes,
                    includeHiddenFiles = currentSettings.scanIncludeHidden,
                    includeHiddenFolders = currentSettings.scanIncludeHidden,
                    excludedPaths = currentSettings.scanExcludedPaths,
                    excludedPatterns = currentSettings.scanExcludedPatterns,
                    lastScannedAtEpochMs = System.currentTimeMillis(),
                )
            folderScanRepository?.saveConfig(effective)
            runCatching { bookImporter.importFolderWithConfig(effective) }
                .onSuccess { result ->
                    statusFlow.value =
                        "Scan done: +${result.importedCount} new, ${result.updatedCount} updated, ${result.skippedCount} unchanged"
                }.onFailure { error ->
                    errorFlow.value = error.message ?: "Failed to scan folder"
                }
            isImportingFlow.value = false
        }
    }

    fun onStartDeltaScan() {
        viewModelScope.launch {
            if (isImportingFlow.value) return@launch
            isImportingFlow.value = true
            errorFlow.value = null
            val currentSettings = settingsFlow.value
            val baseConfig =
                FolderScanConfig(
                    treeUri = "mediastore://external",
                    displayName = "Device",
                    enabledFormats = currentSettings.scanEnabledFormats,
                    discoverTxt = currentSettings.scanDiscoverTxt,
                    minTxtSizeBytes = currentSettings.scanMinTxtSizeBytes,
                    includeHiddenFiles = currentSettings.scanIncludeHidden,
                    includeHiddenFolders = currentSettings.scanIncludeHidden,
                    excludedPaths = currentSettings.scanExcludedPaths,
                    excludedPatterns = currentSettings.scanExcludedPatterns,
                )
            var totalImported = 0
            var totalUpdated = 0
            var totalSkipped = 0

            val safImporter = bookImporter as? SafBookImporter
            if (
                safImporter != null &&
                SafBookImporter.hasAllFilesAccess() &&
                (currentSettings.scanEverywhereOnDevice || currentSettings.scanInDownloads)
            ) {
                val res =
                    safImporter.scanMediaStore(
                        downloadsOnly = !currentSettings.scanEverywhereOnDevice,
                        config = baseConfig,
                    )
                totalImported += res.importedCount
                totalUpdated += res.updatedCount
                totalSkipped += res.skippedCount
            }

            if (currentSettings.scanInSelectedFolders) {
                val savedFolders = uiState.value.folderScanConfigs.filter { it.isEnabled }
                for (folder in savedFolders) {
                    val effective =
                        folder.copy(
                            enabledFormats = currentSettings.scanEnabledFormats,
                            discoverTxt = currentSettings.scanDiscoverTxt,
                            minTxtSizeBytes = currentSettings.scanMinTxtSizeBytes,
                            includeHiddenFiles = currentSettings.scanIncludeHidden,
                            includeHiddenFolders = currentSettings.scanIncludeHidden,
                            excludedPaths = currentSettings.scanExcludedPaths,
                            excludedPatterns = currentSettings.scanExcludedPatterns,
                            lastScannedAtEpochMs = System.currentTimeMillis(),
                        )
                    folderScanRepository?.saveConfig(effective)
                    runCatching { bookImporter.importFolderWithConfig(effective) }.onSuccess { res ->
                        totalImported += res.importedCount
                        totalUpdated += res.updatedCount
                        totalSkipped += res.skippedCount
                    }
                }
            }
            statusFlow.value =
                "Scan complete: +$totalImported new, $totalUpdated updated, $totalSkipped unchanged"
            isImportingFlow.value = false
        }
    }

    fun onToggleFolderEnabled(
        treeUri: String,
        enabled: Boolean,
    ) {
        viewModelScope.launch {
            val current =
                folderScanRepository?.getConfig(treeUri)
                    ?: uiState.value.folderScanConfigs.firstOrNull { it.treeUri == treeUri }
                    ?: return@launch
            folderScanRepository?.saveConfig(current.copy(isEnabled = enabled))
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

    fun onOpenFolderRulesDialog() {
        val configs = uiState.value.folderScanConfigs
        val first = configs.firstOrNull() ?: return
        folderDialogState.value = FolderDialogState(activeConfig = first, showDialog = true)
        onPreviewFolderScan(first)
    }

    fun onSelectFolderConfig(config: FolderScanConfig) {
        folderDialogState.value = folderDialogState.value.copy(activeConfig = config)
        onPreviewFolderScan(config)
    }

    fun onPreviewFolderScan(config: FolderScanConfig) {
        viewModelScope.launch {
            isImportingFlow.value = true
            runCatching { bookImporter.previewFolderScan(config) }
                .onSuccess { preview ->
                    folderDialogState.update { it.copy(activeConfig = config, preview = preview) }
                }.onFailure { error ->
                    errorFlow.value = error.message ?: "Unable to preview folder"
                }
            isImportingFlow.value = false
        }
    }

    fun onSaveAndScanFolder(config: FolderScanConfig) {
        viewModelScope.launch {
            isImportingFlow.value = true
            errorFlow.value = null
            val stamped = config.copy(lastScannedAtEpochMs = System.currentTimeMillis())
            folderScanRepository?.saveConfig(stamped)
            runCatching { bookImporter.importFolderWithConfig(stamped) }
                .onSuccess { result ->
                    folderDialogState.value = FolderDialogState()
                    statusFlow.value =
                        "Imported ${result.importedCount}, updated ${result.updatedCount}, skipped ${result.skippedCount}"
                }.onFailure { error ->
                    errorFlow.value = error.message ?: "Failed to scan folder"
                }
            isImportingFlow.value = false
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
            checker
                .checkForUpdate(currentVersion = currentVersion, includePrereleases = true)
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
                            statusFlow.value = "Update available: v${info.version}"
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
    }

    private data class LibraryCoreSlice(
        val books: List<Book>,
        val collections: List<BookCollection>,
        val query: LibraryQuery,
        val viewMode: LibraryViewMode,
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
