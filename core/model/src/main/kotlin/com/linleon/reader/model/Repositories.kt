package com.linleon.reader.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Library persistence contract for books and user metadata overrides. */
interface BookRepository {
    fun observeBooks(query: LibraryQuery = LibraryQuery()): Flow<List<Book>>

    fun observeBook(bookId: BookId): Flow<Book?>

    suspend fun getBook(bookId: BookId): Book?

    suspend fun upsertBookPreservingOverrides(book: Book): Boolean

    suspend fun updateMetadataOverride(
        bookId: BookId,
        override: BookMetadataOverride,
    )

    suspend fun markOpened(
        bookId: BookId,
        openedAtEpochMs: Long,
    )

    suspend fun addReadingTime(
        bookId: BookId,
        deltaSeconds: Long,
    ) = Unit

    suspend fun updateDownloadState(
        bookId: BookId,
        state: DownloadState,
        progress: Float,
        localFilePath: String? = null,
        fileSizeBytes: Long? = null,
        checksumSha256: String? = null,
    )

    suspend fun markAccessRevoked(
        bookId: BookId,
        revoked: Boolean,
    )

    suspend fun removeFromLibrary(bookId: BookId)
}

/** Persistence contract for user-defined book collections. */
interface CollectionRepository {
    fun observeCollections(): Flow<List<BookCollection>>

    suspend fun createCollection(name: String): BookCollection

    suspend fun renameCollection(
        collectionId: String,
        newName: String,
    )

    suspend fun deleteCollection(collectionId: String)

    suspend fun setBookCollections(
        bookId: BookId,
        collectionIds: Set<String>,
    )

    suspend fun toggleBookInCollection(
        bookId: BookId,
        collectionId: String,
    )
}

/** Persistence contract for bookmarks anchored to Readium locators. */
interface BookmarkRepository {
    fun observeBookmarks(bookId: BookId): Flow<List<Bookmark>>

    fun observeAllBookmarks(): Flow<List<Bookmark>> = emptyFlow()

    fun observeBookmarkCounts(): Flow<Map<BookId, Int>> = emptyFlow()

    suspend fun addBookmark(bookmark: Bookmark)

    suspend fun deleteBookmark(bookmarkId: String)
}

/** Persistence contract for last-read locator positions. */
interface ReadingProgressRepository {
    fun observeProgress(bookId: BookId): Flow<ReadingProgress?>

    fun observeAllProgress(): Flow<List<ReadingProgress>> = emptyFlow()

    suspend fun getProgress(bookId: BookId): ReadingProgress?

    suspend fun saveProgress(progress: ReadingProgress)
}

/** Imports local SAF document URIs or folders into the library without modifying source files. */
interface BookImporter {
    suspend fun importDocumentUri(uriString: String): ImportResult

    suspend fun importFolderUri(treeUriString: String): ImportResult

    suspend fun previewFolderScan(config: FolderScanConfig): FolderScanPreview = FolderScanPreview(emptyList())

    suspend fun importFolderWithConfig(config: FolderScanConfig): ImportResult = importFolderUri(config.treeUri)

    suspend fun refreshBookMetadata(bookId: BookId): Boolean
}

/** Persists reader typography, theme, layout and navigation settings. */
interface ReaderSettingsRepository {
    val settings: Flow<ReaderSettings>

    suspend fun update(transform: (ReaderSettings) -> ReaderSettings)

    suspend fun registerCustomFont(font: CustomFont)

    suspend fun removeCustomFont(fontId: String)
}

/** Persists remote source profiles and encrypted credentials. */
interface SourceProfileRepository {
    fun observeProfiles(): Flow<List<SourceProfile>>

    suspend fun getProfile(profileId: String): SourceProfile?

    suspend fun saveProfile(
        profile: SourceProfile,
        password: String? = null,
    )

    suspend fun deleteProfile(profileId: String)

    suspend fun getDecryptedPassword(profileId: String): String?
}

/** Browses and searches remote SMB, OPDS and Calibre catalogs. */
interface RemoteCatalogRepository {
    suspend fun browse(
        profileId: String,
        pathOrUrl: String? = null,
    ): RemoteCatalogPage

    suspend fun search(
        profileId: String,
        query: String,
    ): RemoteCatalogPage
}

/** Coordinates resumable background downloads for remote books. */
interface BookDownloadManager {
    suspend fun enqueueDownload(request: DownloadRequest)

    suspend fun pauseDownload(bookId: BookId)

    suspend fun resumeDownload(bookId: BookId)

    suspend fun cancelDownload(bookId: BookId)
}

/** Controls read-aloud TTS playback across engines and background media sessions. */
interface TtsController {
    val state: Flow<TtsUiState>

    fun loadSentences(
        bookId: BookId,
        sentences: List<TtsSentence>,
        startIndex: Int = 0,
    )

    fun play()

    fun pause()

    fun stop()

    fun skipNext()

    fun skipPrevious()

    fun jumpToSentence(index: Int) = Unit

    fun jumpToTextMatch(
        lineIndex: Int?,
        href: String?,
        sentenceText: String,
    ): Boolean = false

    fun setSpeechRate(rate: Float)

    fun setPitch(pitch: Float)

    fun setVoice(voiceId: String)

    fun setLanguage(languageTag: String) = Unit

    fun setMultilingualMode(enabled: Boolean) = Unit

    fun setStripQuotesAndSymbols(enabled: Boolean) = Unit

    fun refreshVoices() = Unit

    fun previewVoice(sampleText: String) = Unit

    fun setEngine(engineType: TtsEngineType)

    fun setAndroidEngine(packageName: String?) = Unit

    fun setSleepTimerMinutes(minutes: Int?)

    suspend fun installVoicePack(packId: String): Result<TtsVoicePack>

    suspend fun removeVoicePack(packId: String)
}
