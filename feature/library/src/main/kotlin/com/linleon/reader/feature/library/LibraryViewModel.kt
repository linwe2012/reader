package com.linleon.reader.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookImporter
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.DownloadRequest
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.LibraryViewMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Immutable UI state for the Library screen. */
data class LibraryUiState(
    val isLoading: Boolean = true,
    val isImporting: Boolean = false,
    val books: List<Book> = emptyList(),
    val collections: List<BookCollection> = emptyList(),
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
) : ViewModel() {
    private val queryFlow = MutableStateFlow(LibraryQuery())
    private val viewModeFlow = MutableStateFlow(LibraryViewMode.GRID)
    private val isImportingFlow = MutableStateFlow(false)
    private val errorFlow = MutableStateFlow<String?>(null)
    private val statusFlow = MutableStateFlow<String?>(null)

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

    val uiState: StateFlow<LibraryUiState> =
        combine(
            booksFlow,
            collectionsFlow,
            queryFlow,
            viewModeFlow,
            combine(isImportingFlow, errorFlow, statusFlow, ::Triple),
        ) { books, collections, query, viewMode, flags ->
            LibraryUiState(
                isLoading = false,
                isImporting = flags.first,
                books = books,
                collections = collections,
                query = query,
                viewMode = viewMode,
                errorMessage = flags.second,
                statusMessage = flags.third,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = LibraryUiState(isLoading = true),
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
            if (viewModeFlow.value == LibraryViewMode.GRID) {
                LibraryViewMode.LIST
            } else {
                LibraryViewMode.GRID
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
            isImportingFlow.value = true
            errorFlow.value = null
            runCatching { bookImporter.importFolderUri(treeUriString) }
                .onSuccess { result ->
                    statusFlow.value =
                        "Imported ${result.importedCount}, updated ${result.updatedCount}, skipped ${result.skippedCount}"
                }.onFailure { error ->
                    errorFlow.value = error.message ?: "Failed to import folder"
                }
            isImportingFlow.value = false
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

    fun onDismissStatus() {
        statusFlow.value = null
        errorFlow.value = null
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
