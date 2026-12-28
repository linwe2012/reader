package com.linleon.reader.feature.library

import com.linleon.reader.model.AppUpdateChecker
import com.linleon.reader.model.AppUpdateInfo
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookFileDeleteResult
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookImporter
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.FolderScanPreview
import com.linleon.reader.model.ImportResult
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelSettingsTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun emptyOrFailedDeviceScanDoesNotCoverSelectedFolders() {
        val device = FolderScanConfig("mediastore://external", "Device", includeHiddenFolders = true)
        assertFalse(ImportResult().coversSelectedFolders(device))
        assertFalse(ImportResult(importedCount = 1, errors = listOf("Failed")).coversSelectedFolders(device))
        val success = ImportResult(importedCount = 1)
        assertFalse(success.coversSelectedFolders(device.copy(excludedPaths = setOf("Books"))))
        assertFalse(success.coversSelectedFolders(device.copy(excludedPatterns = listOf("Books/*"))))
        assertTrue(success.coversSelectedFolders(device))
        assertTrue(ImportResult(updatedCount = 1).coversSelectedFolders(device))
        assertTrue(ImportResult(skippedCount = 1).coversSelectedFolders(device))
    }

    @Test
    fun scanReportsPartialFailureAndDoesNotStartDuplicateWhileCancelling() =
        runTest(dispatcher) {
            var calls = 0
            val importer =
                object : BookImporter {
                    override suspend fun importDocumentUri(uriString: String) = ImportResult()

                    override suspend fun importFolderUri(treeUriString: String): ImportResult {
                        calls += 1
                        if (calls == 1) return ImportResult(importedCount = 2, errors = listOf("Unreadable"))
                        awaitCancellation()
                    }

                    override suspend fun refreshBookMetadata(bookId: BookId) = false
                }
            val vm = LibraryViewModel(NoopBookRepository, NoopCollectionRepository, importer)
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()
            val folder = FolderScanConfig(treeUri = "content://test/folder", displayName = "Test")
            vm.onRescanFolder(folder)
            advanceUntilIdle()
            assertEquals(
                ScanOutcome.PARTIAL,
                vm.uiState.value.scanFeedback
                    ?.outcome,
            )
            assertEquals(
                2,
                vm.uiState.value.scanFeedback
                    ?.result
                    ?.importedCount,
            )
            vm.onRescanFolder(folder)
            vm.onRescanFolder(folder)
            advanceUntilIdle()
            assertEquals(2, calls)
            vm.onCancelScan()
            advanceUntilIdle()
            assertEquals(
                ScanOutcome.CANCELLED,
                vm.uiState.value.scanFeedback
                    ?.outcome,
            )
            assertFalse(vm.uiState.value.isImporting)
            collectJob.cancel()
        }

    @Test
    fun pickerCanRetryAfterDenialAndImmediateCancellation() =
        runTest(dispatcher) {
            var attempts = 0
            val importer =
                object : BookImporter by NoopBookImporter {
                    override suspend fun importDocumentUri(uriString: String): ImportResult {
                        if (++attempts == 1) throw SecurityException()
                        return ImportResult(importedCount = 1)
                    }
                }
            val vm = LibraryViewModel(NoopBookRepository, NoopCollectionRepository, importer)
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()
            val uri = "content://test/document/book.md"
            vm.onImportDocument(uri)
            advanceUntilIdle()
            assertEquals(
                ScanOutcome.FAILED,
                vm.uiState.value.scanFeedback
                    ?.outcome,
            )
            assertFalse(vm.uiState.value.isImporting)

            vm.onImportDocument(uri)
            vm.onCancelScan()
            advanceUntilIdle()
            assertEquals(
                ScanOutcome.CANCELLED,
                vm.uiState.value.scanFeedback
                    ?.outcome,
            )
            assertFalse(vm.uiState.value.isImporting)

            vm.onImportDocument(uri)
            advanceUntilIdle()
            assertEquals(
                ScanOutcome.COMPLETE,
                vm.uiState.value.scanFeedback
                    ?.outcome,
            )
            assertEquals(2, attempts)
            collectJob.cancel()
        }

    @Test
    fun dismissedFolderDoesNotRegainLatePreview() =
        runTest(dispatcher) {
            val response = CompletableDeferred<FolderScanPreview>()
            val importer =
                object : BookImporter by NoopBookImporter {
                    override suspend fun previewFolderScan(config: FolderScanConfig) = response.await()
                }
            val vm = LibraryViewModel(NoopBookRepository, NoopCollectionRepository, importer)
            val collectJob = launch { vm.uiState.collect {} }
            val folder = FolderScanConfig("content://test/first", "First")
            vm.onSelectFolderConfig(folder)
            advanceUntilIdle()
            assertEquals(folder, vm.uiState.value.activeFolderConfig)
            vm.onDismissFolderDialog()
            response.complete(FolderScanPreview(emptyList()))
            advanceUntilIdle()
            assertFalse(vm.uiState.value.isImporting)
            assertEquals(null, vm.uiState.value.activeFolderConfig)
            assertEquals(null, vm.uiState.value.folderScanPreview)
            collectJob.cancel()
        }

    @Test
    fun failedPreviewClearsPreviousFolderResults() =
        runTest(dispatcher) {
            val first = FolderScanConfig("content://test/first", "First")
            val importer =
                object : BookImporter by NoopBookImporter {
                    override suspend fun previewFolderScan(config: FolderScanConfig): FolderScanPreview {
                        if (config != first) throw SecurityException()
                        return FolderScanPreview(emptyList())
                    }
                }
            val vm = LibraryViewModel(NoopBookRepository, NoopCollectionRepository, importer)
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()
            vm.onSelectFolderConfig(first)
            advanceUntilIdle()
            assertEquals(FolderScanPreview(emptyList()), vm.uiState.value.folderScanPreview)
            vm.onSelectFolderConfig(FolderScanConfig("content://test/second", "Second"))
            advanceUntilIdle()
            assertEquals(
                ScanOutcome.FAILED,
                vm.uiState.value.scanFeedback
                    ?.outcome,
            )
            assertEquals(null, vm.uiState.value.folderScanPreview)
            collectJob.cancel()
        }

    @Test
    fun scanReportsThrownFailure() =
        runTest(dispatcher) {
            val importer =
                object : BookImporter {
                    override suspend fun importDocumentUri(uriString: String) = ImportResult()

                    override suspend fun importFolderUri(treeUriString: String): ImportResult = error("Unavailable")

                    override suspend fun refreshBookMetadata(bookId: BookId) = false
                }
            val vm = LibraryViewModel(NoopBookRepository, NoopCollectionRepository, importer)
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()
            vm.onRescanFolder(FolderScanConfig(treeUri = "content://test/folder", displayName = "Test"))
            advanceUntilIdle()
            assertEquals(
                ScanOutcome.FAILED,
                vm.uiState.value.scanFeedback
                    ?.outcome,
            )
            assertFalse(vm.uiState.value.isImporting)
            collectJob.cancel()
        }

    @Test
    fun togglingToolboxOffAppliesTransformOnceAndPersists() =
        runTest(dispatcher) {
            val settingsRepo =
                FakeReaderSettingsRepository(
                    ReaderSettings(
                        showLibraryBottomBar = true,
                        libraryBarItems = setOf("collections", "sources", "toolbox", "settings"),
                    ),
                )
            val vm =
                LibraryViewModel(
                    bookRepository = NoopBookRepository,
                    collectionRepository = NoopCollectionRepository,
                    bookImporter = NoopBookImporter,
                    settingsRepository = settingsRepo,
                )
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()
            assertTrue("toolbox" in vm.uiState.value.readerSettings.libraryBarItems)

            var invocations = 0
            vm.onUpdateScanSettings { current ->
                invocations += 1
                val next =
                    if ("toolbox" in current.libraryBarItems) {
                        current.libraryBarItems - "toolbox"
                    } else {
                        current.libraryBarItems + "toolbox"
                    }
                current.copy(libraryBarItems = next)
            }
            advanceUntilIdle()

            assertEquals(1, invocations)
            assertFalse("toolbox" in settingsRepo.state.value.libraryBarItems)
            assertFalse("toolbox" in vm.uiState.value.readerSettings.libraryBarItems)
            collectJob.cancel()

            // Simulate app restart with a fresh ViewModel backed by the same persisted store.
            val restartedVm =
                LibraryViewModel(
                    bookRepository = NoopBookRepository,
                    collectionRepository = NoopCollectionRepository,
                    bookImporter = NoopBookImporter,
                    settingsRepository = settingsRepo,
                )
            val restartCollectJob = launch { restartedVm.uiState.collect {} }
            advanceUntilIdle()

            assertFalse("toolbox" in restartedVm.uiState.value.readerSettings.libraryBarItems)
            restartCollectJob.cancel()
        }

    @Test
    fun selectedCollectionPersistsAcrossRestartAndFallsBackWhenMissing() =
        runTest(dispatcher) {
            val collections = MutableStateFlow(listOf(BookCollection("col-1", "Sci-Fi")))
            val collectionRepo = FakeCollectionRepository(collections)
            val settingsRepo = FakeReaderSettingsRepository(ReaderSettings())
            val vm =
                LibraryViewModel(
                    bookRepository = NoopBookRepository,
                    collectionRepository = collectionRepo,
                    bookImporter = NoopBookImporter,
                    settingsRepository = settingsRepo,
                )
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()

            vm.onCollectionSelected("col-1")
            advanceUntilIdle()
            assertEquals("col-1", vm.uiState.value.query.selectedCollectionId)
            assertEquals("col-1", settingsRepo.state.value.lastLibraryCollectionId)
            collectJob.cancel()

            // Restarting with the collection still present restores it automatically.
            val restartedVm =
                LibraryViewModel(
                    bookRepository = NoopBookRepository,
                    collectionRepository = collectionRepo,
                    bookImporter = NoopBookImporter,
                    settingsRepository = settingsRepo,
                )
            val restartJob = launch { restartedVm.uiState.collect {} }
            advanceUntilIdle()
            assertEquals("col-1", restartedVm.uiState.value.query.selectedCollectionId)

            // Deleting the collection falls back to All (null) and clears persisted selection.
            collections.value = emptyList()
            advanceUntilIdle()
            assertEquals(null, restartedVm.uiState.value.query.selectedCollectionId)
            assertEquals(null, settingsRepo.state.value.lastLibraryCollectionId)
            restartJob.cancel()
        }

    @Test
    fun deleteFromDiskRemovesFromLibraryOnlyWhenFileDeletedOrMissing() =
        runTest(dispatcher) {
            val removedIds = mutableListOf<BookId>()
            var nextResult = BookFileDeleteResult.DELETED
            val repo =
                object : BookRepository by NoopBookRepository {
                    override suspend fun removeFromLibrary(bookId: BookId) {
                        removedIds += bookId
                    }
                }
            val importer =
                object : BookImporter {
                    override suspend fun importDocumentUri(uriString: String) = ImportResult()

                    override suspend fun importFolderUri(treeUriString: String) = ImportResult()

                    override suspend fun refreshBookMetadata(bookId: BookId) = false

                    override suspend fun deleteBookFile(book: Book): BookFileDeleteResult = nextResult
                }
            val book =
                Book(
                    id = BookId("b-disk"),
                    sourceType = BookSourceType.LOCAL_SAF,
                    sourceUri = "file:///tmp/sample.epub",
                    localFilePath = "/tmp/sample.epub",
                    format = BookFormat.EPUB,
                    title = "Sample",
                )
            val vm = LibraryViewModel(repo, NoopCollectionRepository, importer)
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()

            nextResult = BookFileDeleteResult.FAILED
            vm.onDeleteFromDisk(book)
            advanceUntilIdle()
            assertTrue(removedIds.isEmpty())

            nextResult = BookFileDeleteResult.NOT_FOUND
            vm.onDeleteFromDisk(book)
            advanceUntilIdle()
            assertEquals(listOf(book.id), removedIds)

            nextResult = BookFileDeleteResult.DELETED
            vm.onDeleteFromDisk(book)
            advanceUntilIdle()
            assertEquals(listOf(book.id, book.id), removedIds)
            collectJob.cancel()
        }

    @Test
    fun includeBetaUpdatesTogglePersistsAndControlsUpdateCheckerFlag() =
        runTest(dispatcher) {
            val observedFlags = mutableListOf<Boolean>()
            val betaUpdate =
                AppUpdateInfo(
                    tagName = "v0.2.106-beta.1",
                    version = "0.2.106",
                    title = "Reader v0.2.106-beta.1 (Beta)",
                    notes = "Beta build",
                    htmlUrl = "",
                    isPrerelease = true,
                    assets = emptyList(),
                )
            val checker =
                object : AppUpdateChecker {
                    override suspend fun checkForUpdate(
                        currentVersion: String,
                        includePrereleases: Boolean,
                    ): Result<AppUpdateInfo?> {
                        observedFlags += includePrereleases
                        return Result.success(if (includePrereleases) betaUpdate else null)
                    }
                }
            val settingsRepo = FakeReaderSettingsRepository(ReaderSettings())
            val vm =
                LibraryViewModel(
                    bookRepository = NoopBookRepository,
                    collectionRepository = NoopCollectionRepository,
                    bookImporter = NoopBookImporter,
                    settingsRepository = settingsRepo,
                    updateChecker = checker,
                    currentVersion = "0.2.105",
                )
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()

            assertFalse(vm.uiState.value.updateState.includeBetaUpdates)
            vm.onCheckForUpdates()
            advanceUntilIdle()
            assertEquals(listOf(false), observedFlags)
            assertEquals(null, vm.uiState.value.updateState.availableUpdate)

            vm.onToggleIncludeBetaUpdates(true)
            advanceUntilIdle()
            assertTrue(settingsRepo.state.value.includeBetaUpdates)
            assertTrue(vm.uiState.value.updateState.includeBetaUpdates)

            vm.onCheckForUpdates()
            advanceUntilIdle()
            assertEquals(listOf(false, true), observedFlags)
            assertEquals(
                "v0.2.106-beta.1",
                vm.uiState.value.updateState.availableUpdate
                    ?.tagName,
            )

            vm.onToggleIncludeBetaUpdates(false)
            advanceUntilIdle()
            assertFalse(settingsRepo.state.value.includeBetaUpdates)
            assertEquals(null, vm.uiState.value.updateState.availableUpdate)
            collectJob.cancel()
        }

    private class FakeReaderSettingsRepository(
        initial: ReaderSettings,
    ) : ReaderSettingsRepository {
        val state = MutableStateFlow(initial)
        override val settings: Flow<ReaderSettings> = state

        override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
            state.value = transform(state.value)
        }

        override suspend fun registerCustomFont(font: CustomFont) = Unit

        override suspend fun removeCustomFont(fontId: String) = Unit
    }

    private object NoopBookRepository : BookRepository {
        override fun observeBooks(query: LibraryQuery): Flow<List<Book>> = MutableStateFlow(emptyList())

        override fun observeBook(bookId: BookId): Flow<Book?> = emptyFlow()

        override suspend fun getBook(bookId: BookId): Book? = null

        override suspend fun upsertBookPreservingOverrides(book: Book): Boolean = false

        override suspend fun updateMetadataOverride(
            bookId: BookId,
            override: BookMetadataOverride,
        ) = Unit

        override suspend fun markOpened(
            bookId: BookId,
            openedAtEpochMs: Long,
        ) = Unit

        override suspend fun updateDownloadState(
            bookId: BookId,
            state: DownloadState,
            progress: Float,
            localFilePath: String?,
            fileSizeBytes: Long?,
            checksumSha256: String?,
        ) = Unit

        override suspend fun markAccessRevoked(
            bookId: BookId,
            revoked: Boolean,
        ) = Unit

        override suspend fun removeFromLibrary(bookId: BookId) = Unit
    }

    private class FakeCollectionRepository(
        private val collectionsFlow: MutableStateFlow<List<BookCollection>>,
    ) : CollectionRepository {
        override fun observeCollections(): Flow<List<BookCollection>> = collectionsFlow

        override suspend fun createCollection(name: String): BookCollection = BookCollection("id", name)

        override suspend fun renameCollection(
            collectionId: String,
            newName: String,
        ) = Unit

        override suspend fun deleteCollection(collectionId: String) = Unit

        override suspend fun setBookCollections(
            bookId: BookId,
            collectionIds: Set<String>,
        ) = Unit

        override suspend fun toggleBookInCollection(
            bookId: BookId,
            collectionId: String,
        ) = Unit
    }

    private object NoopCollectionRepository : CollectionRepository {
        override fun observeCollections(): Flow<List<BookCollection>> = MutableStateFlow(emptyList())

        override suspend fun createCollection(name: String): BookCollection = BookCollection("id", name)

        override suspend fun renameCollection(
            collectionId: String,
            newName: String,
        ) = Unit

        override suspend fun deleteCollection(collectionId: String) = Unit

        override suspend fun setBookCollections(
            bookId: BookId,
            collectionIds: Set<String>,
        ) = Unit

        override suspend fun toggleBookInCollection(
            bookId: BookId,
            collectionId: String,
        ) = Unit
    }

    private object NoopBookImporter : BookImporter {
        override suspend fun importDocumentUri(uriString: String): ImportResult = ImportResult(0, 0, 0)

        override suspend fun importFolderUri(treeUriString: String): ImportResult = ImportResult(0, 0, 0)

        override suspend fun refreshBookMetadata(bookId: BookId): Boolean = false
    }
}
