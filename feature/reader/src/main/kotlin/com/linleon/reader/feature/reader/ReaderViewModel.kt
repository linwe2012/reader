package com.linleon.reader.feature.reader

import android.content.Context
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linleon.reader.feature.reader.session.OpenedPublication
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.style.CustomFontImporter
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkRepository
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.DownloadRequest
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.LlmSuggestionResult
import com.linleon.reader.model.LocalLlmAdvisor
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.ReadingProgress
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.TextAlignment
import com.linleon.reader.model.TextBookAnalyzer
import com.linleon.reader.model.TextEncodingDetector
import com.linleon.reader.model.TextStructureRepository
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.TtsController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Immutable UI state for the active Reader screen. */
data class ReaderUiState(
    val book: Book? = null,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val isFixedLayout: Boolean = false,
    val tocItems: List<TocItem> = emptyList(),
    val currentLocator: LocatorData? = null,
    val currentProgression: Double = 0.0,
    val bookmarks: List<Bookmark> = emptyList(),
    val collections: List<BookCollection> = emptyList(),
    val settings: ReaderSettings = ReaderSettings(),
    val showOverlay: Boolean = false,
    val showTocSheet: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val showHeadingRulesSheet: Boolean = false,
    val showCollectionsDialog: Boolean = false,
    val zoomedImageUrl: String? = null,
    val lookupText: String? = null,
    val keepScreenOnRemainingSeconds: Int = 0,
    val rawText: String = "",
    val analyzedTextBook: AnalyzedTextBook? = null,
    val headingRuleConfig: HeadingRuleConfig? = null,
    val llmSuggestionResult: LlmSuggestionResult? = null,
    val statusMessage: String? = null,
) {
    val isCurrentPositionBookmarked: Boolean
        get() {
            val current = currentLocator ?: return false
            return bookmarks.any { bm ->
                val decoded = LocatorCodec.decode(bm.locatorJson)
                decoded != null &&
                    decoded.href == current.href &&
                    kotlin.math.abs((decoded.progression ?: 0.0) - (current.progression ?: 0.0)) < BOOKMARK_EPSILON
            }
        }

    val samplePreviewText: String
        get() =
            currentLocator?.highlightText?.takeIf { it.isNotBlank() }
                ?: analyzedTextBook
                    ?.blocks
                    ?.firstOrNull()
                    ?.let { block ->
                        when (block) {
                            is com.linleon.reader.model.TextBlock.Heading -> block.text
                            is com.linleon.reader.model.TextBlock.Paragraph -> block.text
                            else -> ""
                        }
                    }?.take(SAMPLE_TEXT_MAX_CHARS)
                ?: book?.effectiveTitle.orEmpty()

    companion object {
        private const val BOOKMARK_EPSILON = 0.015
        private const val SAMPLE_TEXT_MAX_CHARS = 120
    }
}

class ReaderViewModel(
    private val bookId: BookId,
    private val bookRepository: BookRepository,
    private val collectionRepository: CollectionRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val progressRepository: ReadingProgressRepository,
    private val settingsRepository: ReaderSettingsRepository,
    private val publicationSession: ReadiumPublicationSession,
    private val customFontImporter: CustomFontImporter,
    private val ttsController: TtsController? = null,
    private val downloadManager: BookDownloadManager? = null,
    private val textStructureRepository: TextStructureRepository? = null,
    private val localLlmAdvisor: LocalLlmAdvisor? = null,
    private val appContext: Context? = null,
    private val debounceDelayMs: Long = DEFAULT_DEBOUNCE_MS,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ReaderUiState(isLoading = true))
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private val _openedPublication = MutableStateFlow<OpenedPublication?>(null)
    val openedPublication: StateFlow<OpenedPublication?> = _openedPublication.asStateFlow()

    private var debounceJob: Job? = null
    private var keepAwakeJob: Job? = null
    private var pendingLocator: LocatorData? = null
    private var openedLocalPath: String? = null

    init {
        observeSettings()
        observeBookmarks()
        observeCollections()
        observeBookState()
        loadBook()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
    }

    private fun observeBookmarks() {
        viewModelScope.launch {
            bookmarkRepository.observeBookmarks(bookId).collect { bookmarks ->
                _uiState.update { it.copy(bookmarks = bookmarks) }
            }
        }
    }

    private fun observeCollections() {
        viewModelScope.launch {
            collectionRepository.observeCollections().collect { collections ->
                _uiState.update { it.copy(collections = collections) }
            }
        }
    }

    private fun observeBookState() {
        viewModelScope.launch {
            bookRepository.observeBooks(LibraryQuery()).collect { books ->
                val updated = books.firstOrNull { it.id == bookId } ?: return@collect
                val previous = _uiState.value.book
                _uiState.update { it.copy(book = updated) }
                if (updated.downloadState == DownloadState.LOCAL &&
                    _openedPublication.value == null &&
                    _uiState.value.analyzedTextBook == null &&
                    (previous == null || previous.downloadState != DownloadState.LOCAL || openedLocalPath != updated.localFilePath)
                ) {
                    openLocalPublication(updated)
                }
            }
        }
    }

    private fun loadBook() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val book = bookRepository.getBook(bookId)
            if (book == null) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Book not found") }
                return@launch
            }
            bookRepository.markOpened(bookId, System.currentTimeMillis())
            if (book.downloadState != DownloadState.LOCAL) {
                _uiState.update { it.copy(book = book, isLoading = false, errorMessage = null) }
                return@launch
            }
            openLocalPublication(book)
        }
    }

    private suspend fun openLocalPublication(book: Book) {
        _uiState.update { it.copy(book = book, isLoading = true, errorMessage = null) }
        val savedProgress = progressRepository.getProgress(bookId)
        val restoredLocator = savedProgress?.locatorJson?.let(LocatorCodec::decode)

        if (book.format.isPlainOrMarkdown) {
            openPlainOrMarkdownBook(book, savedProgress, restoredLocator)
            return
        }

        publicationSession
            .openBook(book)
            .onSuccess { opened ->
                openedLocalPath = book.localFilePath
                _openedPublication.value?.close()
                _openedPublication.value = opened
                _uiState.update {
                    it.copy(
                        book = book,
                        isLoading = false,
                        isFixedLayout = opened.isFixedLayout,
                        tocItems = opened.tocItems,
                        currentLocator = restoredLocator,
                        currentProgression = savedProgress?.progression ?: 0.0,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        book = book,
                        isLoading = false,
                        errorMessage = error.message ?: "Unable to open publication",
                    )
                }
            }
    }

    private suspend fun openPlainOrMarkdownBook(
        book: Book,
        savedProgress: ReadingProgress?,
        restoredLocator: LocatorData?,
    ) {
        val textResult = readBookText(book)
        textResult
            .onSuccess { rawText ->
                openedLocalPath = book.localFilePath
                val defaultPreset =
                    if (book.format == BookFormat.MARKDOWN) {
                        HeadingPreset.OFF
                    } else {
                        HeadingPreset.ENGLISH_CHAPTER
                    }
                val savedConfig =
                    textStructureRepository?.getRuleConfig(book.id)
                        ?: HeadingRuleConfig(bookId = book.id, preset = defaultPreset)
                val analyzed =
                    withContext(Dispatchers.Default) {
                        TextBookAnalyzer.analyze(
                            rawText = rawText,
                            format = book.format,
                            fallbackFileName = book.title,
                            config = savedConfig,
                        )
                    }
                _uiState.update {
                    it.copy(
                        book = book,
                        isLoading = false,
                        isFixedLayout = false,
                        rawText = rawText,
                        analyzedTextBook = analyzed,
                        headingRuleConfig = savedConfig,
                        tocItems = analyzed.tocItems,
                        currentLocator = restoredLocator,
                        currentProgression = savedProgress?.progression ?: 0.0,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        book = book,
                        isLoading = false,
                        errorMessage = error.message ?: "Unable to read text book",
                    )
                }
            }
    }

    private suspend fun readBookText(book: Book): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes =
                    readBoundedBytes(book)
                        ?: error("Original file could not be opened")
                val decoded = TextEncodingDetector.decode(bytes)
                if (decoded.isBinary) {
                    error("This file appears to be binary rather than plain text.")
                }
                decoded.text
            }
        }

    private fun readBoundedBytes(book: Book): ByteArray? {
        val localPath = book.localFilePath?.takeIf { it.isNotBlank() }
        val stream =
            if (localPath != null) {
                val file = File(localPath)
                if (file.exists()) file.inputStream() else null
            } else {
                null
            } ?: appContext?.contentResolver?.openInputStream(book.sourceUri.toUri())
                ?: return null

        return stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(READ_BUFFER_BYTES)
            var total = 0
            while (total < MAX_TEXT_FILE_BYTES) {
                val toRead = minOf(buf.size, MAX_TEXT_FILE_BYTES - total)
                val read = input.read(buf, 0, toRead)
                if (read < 0) break
                out.write(buf, 0, read)
                total += read
            }
            out.toByteArray()
        }
    }

    fun applyHeadingRuleConfig(config: HeadingRuleConfig) {
        val state = _uiState.value
        val book = state.book ?: return
        if (!book.format.isPlainOrMarkdown) return
        val llmCandidates = state.llmSuggestionResult?.suggestedHeadings.orEmpty()
        viewModelScope.launch {
            textStructureRepository?.saveRuleConfig(config)
            val updatedConfig = textStructureRepository?.getRuleConfig(book.id) ?: config
            val analyzed =
                TextBookAnalyzer.analyze(
                    rawText = state.rawText,
                    format = book.format,
                    fallbackFileName = book.title,
                    config = updatedConfig,
                    llmAcceptedHeadings = llmCandidates,
                )
            _uiState.update {
                it.copy(
                    headingRuleConfig = updatedConfig,
                    analyzedTextBook = analyzed,
                    tocItems = analyzed.tocItems,
                    showHeadingRulesSheet = false,
                    statusMessage = "Updated chapters (${analyzed.headings.size} found)",
                )
            }
        }
    }

    fun undoHeadingRuleConfig() {
        val state = _uiState.value
        val book = state.book ?: return
        val repo = textStructureRepository ?: return
        viewModelScope.launch {
            val restored = repo.undoLastRuleConfig(book.id) ?: return@launch
            val analyzed =
                TextBookAnalyzer.analyze(
                    rawText = state.rawText,
                    format = book.format,
                    fallbackFileName = book.title,
                    config = restored,
                )
            _uiState.update {
                it.copy(
                    headingRuleConfig = restored,
                    analyzedTextBook = analyzed,
                    tocItems = analyzed.tocItems,
                    statusMessage = "Restored previous heading rule",
                )
            }
        }
    }

    fun applySuggestedTitle(suggestedTitle: String) {
        val book = _uiState.value.book ?: return
        if (!book.titleOverride.isNullOrBlank()) {
            _uiState.update { it.copy(statusMessage = "Manual title preserved") }
            return
        }
        viewModelScope.launch {
            bookRepository.updateMetadataOverride(
                bookId = book.id,
                override = BookMetadataOverride(title = suggestedTitle, author = book.authorOverride),
            )
            _uiState.update {
                it.copy(
                    book = book.copy(titleOverride = suggestedTitle),
                    statusMessage = "Updated library title",
                )
            }
        }
    }

    fun runLocalLlmReview(config: HeadingRuleConfig) {
        val state = _uiState.value
        val book = state.book ?: return
        val advisor = localLlmAdvisor
        if (advisor == null) {
            _uiState.update {
                it.copy(
                    llmSuggestionResult =
                        LlmSuggestionResult(
                            available = false,
                            statusMessage = "No compatible on-device model installed. Using offline pattern detection.",
                        ),
                )
            }
            return
        }
        viewModelScope.launch {
            val existing =
                TextBookAnalyzer
                    .preview(state.rawText, book.format, book.title, config)
                    .headings
            val result = advisor.suggestStructure(book.title, state.rawText.take(LLM_SAMPLE_LIMIT), existing)
            _uiState.update { it.copy(llmSuggestionResult = result) }
        }
    }

    fun extendKeepScreenOn(minutes: Int = KEEP_AWAKE_STEP_MINUTES) {
        val addSeconds = minutes * SECONDS_PER_MINUTE
        val next = (_uiState.value.keepScreenOnRemainingSeconds + addSeconds).coerceAtMost(MAX_KEEP_AWAKE_SECONDS)
        _uiState.update {
            it.copy(
                keepScreenOnRemainingSeconds = next,
                statusMessage = "Keeping screen on for ${formatCountdown(next)}",
            )
        }
        startKeepAwakeLoopIfNeeded()
    }

    fun cancelKeepScreenOn() {
        keepAwakeJob?.cancel()
        keepAwakeJob = null
        _uiState.update { it.copy(keepScreenOnRemainingSeconds = 0, statusMessage = "Screen timeout restored") }
    }

    private fun startKeepAwakeLoopIfNeeded() {
        if (keepAwakeJob?.isActive == true) return
        keepAwakeJob =
            viewModelScope.launch {
                while (_uiState.value.keepScreenOnRemainingSeconds > 0) {
                    delay(ONE_SECOND_MS)
                    _uiState.update { state ->
                        state.copy(keepScreenOnRemainingSeconds = (state.keepScreenOnRemainingSeconds - 1).coerceAtLeast(0))
                    }
                }
            }
    }

    fun downloadBook() {
        val manager = downloadManager ?: return
        val book = _uiState.value.book ?: return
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
            _uiState.update { it.copy(statusMessage = "Downloading ${book.effectiveTitle}") }
        }
    }

    fun pauseDownload() {
        val manager = downloadManager ?: return
        viewModelScope.launch {
            manager.pauseDownload(bookId)
        }
    }

    fun cancelDownload() {
        val manager = downloadManager ?: return
        viewModelScope.launch {
            manager.cancelDownload(bookId)
        }
    }

    fun onLocatorChanged(locator: LocatorData) {
        pendingLocator = locator
        val progression = locator.totalProgression ?: locator.progression ?: 0.0
        _uiState.update {
            it.copy(
                currentLocator = locator,
                currentProgression = progression.coerceIn(0.0, 1.0),
            )
        }
        debounceJob?.cancel()
        debounceJob =
            viewModelScope.launch {
                delay(debounceDelayMs)
                persistLocator(locator)
            }
    }

    /** Flushes the latest pending reading position immediately (called on onPause / close). */
    fun flushProgressNow() {
        debounceJob?.cancel()
        val locator = pendingLocator ?: _uiState.value.currentLocator ?: return
        viewModelScope.launch {
            persistLocator(locator)
        }
    }

    private suspend fun persistLocator(locator: LocatorData) {
        val progression = (locator.totalProgression ?: locator.progression ?: 0.0).coerceIn(0.0, 1.0)
        progressRepository.saveProgress(
            ReadingProgress(
                bookId = bookId,
                locatorJson = locator.toJson(),
                progression = progression,
                updatedAtEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    fun toggleOverlay() {
        _uiState.update { it.copy(showOverlay = !it.showOverlay) }
    }

    fun setTocSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showTocSheet = visible, showOverlay = if (visible) false else it.showOverlay) }
    }

    fun setSettingsSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showSettingsSheet = visible, showOverlay = if (visible) false else it.showOverlay) }
    }

    fun setHeadingRulesSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showHeadingRulesSheet = visible, showOverlay = if (visible) false else it.showOverlay) }
    }

    fun setCollectionsDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showCollectionsDialog = visible) }
    }

    fun openLookup(initialText: String = "") {
        val seed =
            initialText.ifBlank {
                _uiState.value.currentLocator
                    ?.highlightText
                    .orEmpty()
            }
        _uiState.update { it.copy(lookupText = seed, showOverlay = false) }
    }

    fun dismissLookup() {
        _uiState.update { it.copy(lookupText = null) }
    }

    fun setZoomedImageUrl(url: String?) {
        _uiState.update { it.copy(zoomedImageUrl = url) }
    }

    fun toggleBookmarkAtCurrentPosition() {
        val current = _uiState.value.currentLocator ?: return
        viewModelScope.launch {
            val existing =
                _uiState.value.bookmarks.firstOrNull { bm ->
                    val decoded = LocatorCodec.decode(bm.locatorJson)
                    decoded != null &&
                        decoded.href == current.href &&
                        kotlin.math.abs((decoded.progression ?: 0.0) - (current.progression ?: 0.0)) < BOOKMARK_MATCH_TOLERANCE
                }
            if (existing != null) {
                bookmarkRepository.deleteBookmark(existing.id)
                _uiState.update { it.copy(statusMessage = "Bookmark removed") }
            } else {
                val bookmark =
                    Bookmark(
                        id = UUID.randomUUID().toString(),
                        bookId = bookId,
                        locatorJson = current.toJson(),
                        chapterTitle = current.title.orEmpty().ifBlank { current.href },
                        excerpt = current.highlightText.orEmpty(),
                        progression = current.totalProgression ?: current.progression ?: 0.0,
                        createdAtEpochMs = System.currentTimeMillis(),
                    )
                bookmarkRepository.addBookmark(bookmark)
                _uiState.update { it.copy(statusMessage = "Bookmark added") }
            }
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        viewModelScope.launch {
            bookmarkRepository.deleteBookmark(bookmarkId)
        }
    }

    fun setBookCollections(collectionIds: Set<String>) {
        viewModelScope.launch {
            collectionRepository.setBookCollections(bookId, collectionIds)
            val refreshed = bookRepository.getBook(bookId)
            _uiState.update { it.copy(book = refreshed, showCollectionsDialog = false) }
        }
    }

    fun startReadAloud() {
        val controller = ttsController ?: return
        val analyzed = _uiState.value.analyzedTextBook
        val book = _uiState.value.book
        if (analyzed != null && book != null) {
            val sentences = TextBookAnalyzer.toTtsSentences(analyzed, book.format)
            if (sentences.isEmpty()) {
                _uiState.update { it.copy(statusMessage = "No readable text found for speech") }
                return
            }
            controller.loadSentences(bookId, sentences, startIndex = 0)
            controller.play()
            return
        }
        val opened = _openedPublication.value ?: return
        viewModelScope.launch {
            val sentences = publicationSession.extractTtsSentences(opened.publication)
            if (sentences.isEmpty()) {
                _uiState.update { it.copy(statusMessage = "No readable text found for speech") }
                return@launch
            }
            controller.loadSentences(bookId, sentences, startIndex = 0)
            controller.play()
        }
    }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
        }
    }

    fun setThemePreset(preset: ReaderThemePreset) = updateSettings { it.copy(themePreset = preset) }

    fun setCustomColors(
        backgroundHex: String,
        textHex: String,
    ) = updateSettings {
        it.copy(
            themePreset = ReaderThemePreset.CUSTOM,
            customBackgroundHex = ReaderSettings.normalizeHexColor(backgroundHex, it.customBackgroundHex),
            customTextHex = ReaderSettings.normalizeHexColor(textHex, it.customTextHex),
        )
    }

    fun setBrightnessOverride(brightness: Float?) =
        updateSettings {
            it.copy(brightnessOverride = brightness?.coerceIn(MIN_BRIGHTNESS, 1f))
        }

    fun setReadingMode(mode: ReadingMode) = updateSettings { it.copy(readingMode = mode) }

    fun setTextAlignment(alignment: TextAlignment) =
        updateSettings {
            it.copy(textAlignment = alignment, publisherStyles = false)
        }

    fun setColumnMode(mode: ColumnMode) = updateSettings { it.copy(columnMode = mode) }

    fun importCustomFont(uriString: String) {
        viewModelScope.launch {
            customFontImporter
                .importFontUri(uriString)
                .onSuccess { font ->
                    settingsRepository.registerCustomFont(font)
                    _uiState.update { it.copy(statusMessage = "Imported font ${font.displayName}") }
                }.onFailure { error ->
                    _uiState.update { it.copy(statusMessage = error.message ?: "Unable to import font") }
                }
        }
    }

    fun dismissStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        keepAwakeJob?.cancel()
        flushProgressNow()
        _openedPublication.value?.close()
        _openedPublication.value = null
        super.onCleared()
    }

    companion object {
        private const val DEFAULT_DEBOUNCE_MS = 500L
        private const val BOOKMARK_MATCH_TOLERANCE = 0.015
        private const val MIN_BRIGHTNESS = 0.05f
        private const val KEEP_AWAKE_STEP_MINUTES = 10
        private const val SECONDS_PER_MINUTE = 60
        private const val MAX_KEEP_AWAKE_SECONDS = 3 * 60 * 60
        private const val ONE_SECOND_MS = 1_000L
        private const val LLM_SAMPLE_LIMIT = 8_000
        private const val READ_BUFFER_BYTES = 32 * 1024
        private const val MAX_TEXT_FILE_BYTES = 24 * 1024 * 1024
    }
}
