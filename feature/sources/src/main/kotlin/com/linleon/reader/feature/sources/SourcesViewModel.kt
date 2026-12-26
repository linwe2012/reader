package com.linleon.reader.feature.sources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookIdentity
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.DownloadRequest
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.PublicOpdsCatalog
import com.linleon.reader.model.PublicOpdsCatalogs
import com.linleon.reader.model.RemoteCatalogPage
import com.linleon.reader.model.RemoteCatalogRepository
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.RemoteEntryKind
import com.linleon.reader.model.SourceProfile
import com.linleon.reader.model.SourceProfileRepository
import com.linleon.reader.model.SourceType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/** Live download status for a remote catalog entry. */
data class EntryDownloadStatus(
    val bookId: BookId,
    val state: DownloadState,
    val progress: Float,
)

/** Immutable UI state for remote sources, SMB/WebDAV/OPDS browsing, search, and downloads. */
data class SourcesUiState(
    val profiles: List<SourceProfile> = emptyList(),
    val activeProfile: SourceProfile? = null,
    val currentPage: RemoteCatalogPage? = null,
    val navigationStack: List<String> = emptyList(),
    val searchQuery: String = "",
    val downloadStatuses: Map<BookId, EntryDownloadStatus> = emptyMap(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
)

class SourcesViewModel(
    private val profileRepository: SourceProfileRepository,
    private val catalogRepository: RemoteCatalogRepository,
    private val bookRepository: BookRepository,
    private val downloadManager: BookDownloadManager,
) : ViewModel() {
    private val _uiState = MutableStateFlow(SourcesUiState())
    val uiState: StateFlow<SourcesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            profileRepository.observeProfiles().collect { profiles ->
                _uiState.update { state ->
                    val updatedActive =
                        state.activeProfile?.let { active ->
                            profiles.firstOrNull { it.id == active.id } ?: active
                        }
                    state.copy(profiles = profiles, activeProfile = updatedActive)
                }
            }
        }
        viewModelScope.launch {
            bookRepository.observeBooks(LibraryQuery()).collect { books ->
                val map =
                    books.associate { book ->
                        book.id to EntryDownloadStatus(book.id, book.downloadState, book.downloadProgress)
                    }
                _uiState.update { it.copy(downloadStatuses = map) }
            }
        }
    }

    fun saveProfile(
        id: String? = null,
        name: String,
        type: SourceType,
        hostOrUrl: String,
        shareName: String? = null,
        basePath: String = "",
        username: String = "",
        domain: String = "",
        password: String? = null,
    ) {
        viewModelScope.launch {
            val existing = id?.let { profileRepository.getProfile(it) }
            val profile =
                SourceProfile(
                    id = id ?: UUID.randomUUID().toString(),
                    name = name.trim(),
                    type = type,
                    hostOrUrl = hostOrUrl.trim(),
                    shareName = shareName?.trim()?.takeIf { it.isNotEmpty() },
                    basePath = basePath.trim(),
                    username = username.trim(),
                    domain = domain.trim(),
                    hasStoredPassword = !password.isNullOrEmpty() || (existing?.hasStoredPassword == true && password == null),
                    createdAtEpochMs = existing?.createdAtEpochMs ?: System.currentTimeMillis(),
                )
            profileRepository.saveProfile(profile, password)
            val action = if (existing != null) "Updated" else "Saved"
            _uiState.update { it.copy(statusMessage = "$action source ${profile.name}") }
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            profileRepository.deleteProfile(profileId)
            _uiState.update { state ->
                if (state.activeProfile?.id == profileId) {
                    state.copy(activeProfile = null, currentPage = null, navigationStack = emptyList())
                } else {
                    state
                }
            }
        }
    }

    fun openProfile(profile: SourceProfile) {
        _uiState.update {
            it.copy(
                activeProfile = profile,
                navigationStack = emptyList(),
                searchQuery = "",
                errorMessage = null,
            )
        }
        browsePath(profile.id, null, pushToStack = false)
    }

    /** Adds a curated public OPDS catalog if missing and opens it for immediate browsing. */
    fun openPublicCatalog(catalog: PublicOpdsCatalog) {
        viewModelScope.launch {
            val existing = PublicOpdsCatalogs.findMatchingProfile(_uiState.value.profiles, catalog)
            if (existing != null) {
                openProfile(existing)
                return@launch
            }
            val profile = catalog.toSourceProfile()
            profileRepository.saveProfile(profile, password = null)
            openProfile(profile)
        }
    }

    fun openEntry(entry: RemoteEntry) {
        val profile = _uiState.value.activeProfile ?: return
        when (entry.kind) {
            RemoteEntryKind.DIRECTORY, RemoteEntryKind.OPDS_FEED -> {
                browsePath(profile.id, entry.pathOrUrl, pushToStack = true)
            }
            RemoteEntryKind.BOOK -> enqueueBookDownload(profile, entry)
        }
    }

    fun pauseDownload(bookId: BookId) {
        viewModelScope.launch {
            downloadManager.pauseDownload(bookId)
        }
    }

    fun cancelDownload(bookId: BookId) {
        viewModelScope.launch {
            downloadManager.cancelDownload(bookId)
        }
    }

    fun loadNextPage() {
        val profile = _uiState.value.activeProfile ?: return
        val nextUrl = _uiState.value.currentPage?.nextPageUrl ?: return
        browsePath(profile.id, nextUrl, pushToStack = true)
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun submitSearch() {
        val profile = _uiState.value.activeProfile ?: return
        val query = _uiState.value.searchQuery.trim()
        if (query.isEmpty()) {
            browsePath(profile.id, null, pushToStack = false)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { catalogRepository.search(profile.id, query) }
                .onSuccess { page ->
                    _uiState.update { it.copy(isLoading = false, currentPage = page) }
                }.onFailure { error ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = error.message ?: "Search failed") }
                }
        }
    }

    fun navigateUp(): Boolean {
        val state = _uiState.value
        val profile = state.activeProfile ?: return false
        if (state.navigationStack.isEmpty()) {
            _uiState.update { it.copy(activeProfile = null, currentPage = null, errorMessage = null) }
            return true
        }
        val popped = state.navigationStack.dropLast(1)
        _uiState.update { it.copy(navigationStack = popped) }
        browsePath(profile.id, popped.lastOrNull(), pushToStack = false)
        return true
    }

    fun navigateToBreadcrumb(index: Int) {
        val state = _uiState.value
        val profile = state.activeProfile ?: return
        val nextStack = if (index < 0) emptyList() else state.navigationStack.take(index + 1)
        _uiState.update { it.copy(navigationStack = nextStack, searchQuery = "") }
        browsePath(profile.id, nextStack.lastOrNull(), pushToStack = false)
    }

    fun dismissStatus() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun resolveBookId(
        profile: SourceProfile,
        entry: RemoteEntry,
    ): BookId =
        BookIdentity.generateId(
            sourceType = profile.type.toBookSourceType(),
            sourceUri = entry.pathOrUrl,
            remotePath = entry.pathOrUrl,
            sourceProfileId = profile.id,
        )

    private fun browsePath(
        profileId: String,
        pathOrUrl: String?,
        pushToStack: Boolean,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { catalogRepository.browse(profileId, pathOrUrl) }
                .onSuccess { page ->
                    _uiState.update { state ->
                        val nextStack =
                            if (pushToStack && pathOrUrl != null) {
                                state.navigationStack + pathOrUrl
                            } else {
                                state.navigationStack
                            }
                        state.copy(isLoading = false, currentPage = page, navigationStack = nextStack)
                    }
                }.onFailure { error ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = error.message ?: "Unable to browse source")
                    }
                }
        }
    }

    private fun enqueueBookDownload(
        profile: SourceProfile,
        entry: RemoteEntry,
    ) {
        val format = entry.format ?: return
        val sourceType = profile.type.toBookSourceType()
        val bookId = resolveBookId(profile, entry)
        viewModelScope.launch {
            bookRepository.upsertBookPreservingOverrides(
                Book(
                    id = bookId,
                    sourceType = sourceType,
                    sourceUri = entry.pathOrUrl,
                    remotePath = entry.pathOrUrl,
                    sourceProfileId = profile.id,
                    format = format,
                    title = entry.title,
                    author = entry.author,
                    downloadState = DownloadState.QUEUED,
                    downloadProgress = 0f,
                    fileSizeBytes = entry.sizeBytes,
                    checksumSha256 = entry.checksumSha256,
                    addedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            downloadManager.enqueueDownload(
                DownloadRequest(
                    bookId = bookId,
                    profileId = profile.id,
                    sourceType = sourceType,
                    remotePathOrUrl = entry.pathOrUrl,
                    format = format,
                    title = entry.title,
                    author = entry.author,
                    expectedSizeBytes = entry.sizeBytes,
                    expectedChecksumSha256 = entry.checksumSha256,
                ),
            )
            _uiState.update { it.copy(statusMessage = "Queued download: ${entry.title}") }
        }
    }
}
