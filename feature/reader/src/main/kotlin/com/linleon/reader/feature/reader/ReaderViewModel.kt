package com.linleon.reader.feature.reader

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.text.TextUtils
import android.view.View
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.ir.BookNarrationController
import com.linleon.reader.feature.reader.ir.BookNarrationState
import com.linleon.reader.feature.reader.ir.IrFootnotePreview
import com.linleon.reader.feature.reader.ir.IrSearchFields
import com.linleon.reader.feature.reader.ir.IrSearchMode
import com.linleon.reader.feature.reader.ir.IrSearchQuery
import com.linleon.reader.feature.reader.ir.IrSearchScope
import com.linleon.reader.feature.reader.ir.NativeBookIrBridge
import com.linleon.reader.feature.reader.ir.NativeBookIrSession
import com.linleon.reader.feature.reader.ir.NativeIrOpenOutcome
import com.linleon.reader.feature.reader.pagination.BackgroundChapterPaginator
import com.linleon.reader.feature.reader.pagination.ChapterPageIndexCache
import com.linleon.reader.feature.reader.pagination.PaginationGeometry
import com.linleon.reader.feature.reader.pagination.extractForegroundChapterSummaries
import com.linleon.reader.feature.reader.session.OpenedPublication
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.style.CustomFontImporter
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.feature.reader.text.BASE_FONT_SIZE_SP
import com.linleon.reader.feature.reader.text.PageMetrics
import com.linleon.reader.feature.reader.text.ParagraphTextMeasurer
import com.linleon.reader.feature.reader.text.ReaderPublisherColorConfig
import com.linleon.reader.feature.reader.text.TextPageRange
import com.linleon.reader.feature.reader.text.exactTextPageMaxHeightPx
import com.linleon.reader.feature.reader.text.paginateChapterForIndex
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.BookRenderEngineMode
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkRepository
import com.linleon.reader.model.CharsetCandidate
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.ComicArchiveExtractor
import com.linleon.reader.model.DownloadRequest
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.FileChannelSeekableTextSource
import com.linleon.reader.model.FileSeekableTextSource
import com.linleon.reader.model.GazeCalibrationProfile
import com.linleon.reader.model.GazeProfileRepository
import com.linleon.reader.model.GazeProfileSelectionPolicy
import com.linleon.reader.model.GazeProfileStoreState
import com.linleon.reader.model.HeadingDetectionMode
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.IndexedTextBookSession
import com.linleon.reader.model.IrFallbackReason
import com.linleon.reader.model.IrMathFormat
import com.linleon.reader.model.LlmSuggestionResult
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiTranslationResult
import com.linleon.reader.model.LocalLlmAdvisor
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.PaginationLayoutKey
import com.linleon.reader.model.PaginationLiveProgress
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.ReadingProgress
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.SeekableTextSource
import com.linleon.reader.model.TextAlignment
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBookAnalyzer
import com.linleon.reader.model.TextBookAnalyzer.isSpeechBoundary
import com.linleon.reader.model.TextBookIndexer
import com.linleon.reader.model.TextBookWindow
import com.linleon.reader.model.TextEncodingConverter
import com.linleon.reader.model.TextEncodingDetector
import com.linleon.reader.model.TextStructureRepository
import com.linleon.reader.model.TocHealthReport
import com.linleon.reader.model.TocIssueKind
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.TtsController
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.TxtTocHealthChecker
import com.linleon.reader.model.TxtTocOverrides
import com.linleon.reader.model.applyTxtTocOverrides
import com.linleon.reader.model.normalizeSpeechMatch
import com.linleon.reader.model.speechChapterIndices
import com.linleon.reader.model.textLineForProgression
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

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
    val ghostUnbookmarked: Bookmark? = null,
    val visibleStartLine: Int? = null,
    val visibleEndLine: Int? = null,
    val visibleTextPageRange: TextPageRange? = null,
    val collections: List<BookCollection> = emptyList(),
    val settings: ReaderSettings = ReaderSettings(),
    val gazeProfileState: GazeProfileStoreState = GazeProfileStoreState(),
    val showOverlay: Boolean = false,
    val focusModeEnabled: Boolean = false,
    val showTocSheet: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val showHeadingRulesSheet: Boolean = false,
    val showNoChaptersPrompt: Boolean = false,
    val showChaptersFixBanner: Boolean = false,
    val showCollectionsDialog: Boolean = false,
    val zoomedImageUrl: String? = null,
    val lookupText: String? = null,
    val keepScreenOnRemainingSeconds: Int = 0,
    val rawText: String = "",
    val detectedTextCharset: String? = null,
    val isConvertingToUtf8: Boolean = false,
    val analyzedTextBook: AnalyzedTextBook? = null,
    val textWindow: TextBookWindow? = null,
    val pageIndexState: BookPageIndexState? = null,
    val isBackgroundPaginationRunning: Boolean = false,
    val paginationLiveProgress: PaginationLiveProgress = PaginationLiveProgress(),
    val unsupportedLayoutFlags: Int = 0,
    val currentChapterIndex: Int = 0,
    val currentChapterStartLine: Int = -1,
    val comicArchivePath: String? = null,
    val comicPages: List<String> = emptyList(),
    val comicLoadFailed: Boolean = false,
    val headingRuleConfig: HeadingRuleConfig? = null,
    val llmSuggestionResult: LlmSuggestionResult? = null,
    val aiAvailability: LocalAiAvailability? = null,
    val aiPatternStatus: String? = null,
    val aiTitleSuggestion: String? = null,
    val isTxtBackgroundIndexing: Boolean = false,
    val txtTocHealthReport: TocHealthReport? = null,
    val isScanningMissingChapters: Boolean = false,
    val txtEncodingCandidates: List<CharsetCandidate> = emptyList(),
    val searchQuery: String = "",
    val searchMatches: List<TextSearchMatch> = emptyList(),
    val isSearching: Boolean = false,
    val searchHasMore: Boolean = false,
    val searchExactTotal: Int? = null,
    val searchIsLoadingMore: Boolean = false,
    val searchRegexEnabled: Boolean = false,
    val searchCaseSensitive: Boolean = false,
    val searchWholeWord: Boolean = false,
    val searchScopeMask: Int = IrSearchScope.ALL_TEXT,
    val searchErrorMessage: String? = null,
    val isUsingNativeIrEngine: Boolean = false,
    val rustRenderBookHandle: Long = 0L,
    val rustRenderChapterCount: Int = 0,
    val rustRenderChapterIndex: Int = 0,
    val irEmbeddedFonts: Map<String, FontFamily> = emptyMap(),
    val hasBookNarration: Boolean = false,
    val useBookNarration: Boolean = true,
    val bookNarrationState: BookNarrationState = BookNarrationState(),
    val activeRenderEngineMode: BookRenderEngineMode = BookRenderEngineMode.AUTO,
    val renderEngineFallbackReason: IrFallbackReason = IrFallbackReason.NONE,
    val renderEngineFallbackDetail: String? = null,
    val statusMessage: String? = null,
) {
    internal fun withSearchQuery(query: String): ReaderUiState =
        copy(
            searchQuery = query,
            searchMatches = emptyList(),
            isSearching = (searchRegexEnabled && query.trim().isNotEmpty()) || ReaderTextSearch.isQueryReady(query),
            searchHasMore = false,
            searchExactTotal = null,
            searchIsLoadingMore = false,
            searchErrorMessage = null,
        )

    val isCurrentPositionBookmarked: Boolean
        get() = findPageBookmark() != null

    val needsUtf8Conversion: Boolean
        get() {
            val charset = detectedTextCharset?.takeIf { it.isNotBlank() } ?: return false
            return book?.format?.isPlainOrMarkdown == true && !TextEncodingConverter.isUtf8Charset(charset)
        }

    /** Returns the page-level bookmark matching the currently visible page range (ignoring highlights/underlines). */
    fun findPageBookmark(): Bookmark? {
        val current = currentLocator ?: return null
        val pageBookmarks = bookmarks.filter(BookmarkAnnotationCodec::isPageBookmark)

        fun hasDifferentKnownTextOffset(locator: LocatorData): Boolean =
            current.href.startsWith("line:") &&
                locator.href == current.href &&
                // Continuous locators omit zero, just as bookmark navigation assumes.
                (visibleTextPageRange == null || (current.position != null && locator.position != null)) &&
                (current.position ?: 0) != (locator.position ?: 0)

        val textRange = visibleTextPageRange
        if (current.href.startsWith("line:") && textRange != null) {
            val currentLine = current.href.removePrefix("line:").toIntOrNull()
            // A preserved anchor can be inside the reflowed page rather than at its start.
            // Ignore a stale range while a new page's locator is being delivered.
            val currentOffset = current.position
            if (currentLine != null && currentOffset != null && textRange.contains(currentLine, currentOffset)) {
                return pageBookmarks.firstOrNull { bookmark ->
                    val locator = LocatorCodec.decode(bookmark.locatorJson) ?: return@firstOrNull false
                    val line =
                        locator.href
                            .takeIf { it.startsWith("line:") }
                            ?.removePrefix("line:")
                            ?.toIntOrNull()
                    val offset = locator.position
                    if (line != null && offset != null) {
                        textRange.contains(line, offset)
                    } else {
                        line != null && visibleEndLine != null && line in textRange.startLine..visibleEndLine
                    }
                }
            }
        }
        val start = visibleStartLine
        val end = visibleEndLine
        if (start != null && end != null) {
            val lineHit =
                pageBookmarks.firstOrNull { bm ->
                    val decoded = LocatorCodec.decode(bm.locatorJson)
                    val line =
                        decoded
                            ?.href
                            ?.takeIf { it.startsWith("line:") }
                            ?.removePrefix("line:")
                            ?.toIntOrNull()
                    line != null && line in start..end && !hasDifferentKnownTextOffset(decoded)
                }
            if (lineHit != null) return lineHit
        }
        val currentHref = current.hrefWithSection()
        return pageBookmarks.firstOrNull { bm ->
            val decoded = LocatorCodec.decode(bm.locatorJson)
            decoded != null &&
                !hasDifferentKnownTextOffset(decoded) &&
                decoded.hrefWithSection() == currentHref &&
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
        private const val LINE_HREF_PREFIX = "line:"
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
    private val readingStatsRepository: com.linleon.reader.model.ReadingStatsRepository =
        com.linleon.reader.model.ReadingStatsRepository.NoOp,
    private val gazeProfileRepository: GazeProfileRepository = GazeProfileRepository.NoOp,
    private val initialBook: Book? = null,
    private val initialSettings: ReaderSettings? = null,
) : ViewModel() {
    private val _uiState =
        MutableStateFlow(
            ReaderUiState(
                book = initialBook,
                settings = initialSettings ?: ReaderSettings(),
                isLoading = true,
            ),
        )
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private val _openedPublication = MutableStateFlow<OpenedPublication?>(null)
    val openedPublication: StateFlow<OpenedPublication?> = _openedPublication.asStateFlow()

    private var debounceJob: Job? = null
    private var keepAwakeJob: Job? = null
    private var readingTimerJob: Job? = null
    private var windowJob: Job? = null
    private var pendingWindowShift: Pair<Int, Int>? = null
    private var searchJob: Job? = null
    private var loadMoreSearchJob: Job? = null
    private var activeSearchCursorId: Long = 0L
    private var activeTextSession: IndexedTextBookSession? = null
    private var activeNativeIrSession: NativeBookIrSession? = null
    private val pageIndexCache: ChapterPageIndexCache? by lazy {
        appContext?.cacheDir?.let { ChapterPageIndexCache(java.io.File(it, "page_index")) }
    }
    private val paginationYieldFlag =
        java.util.concurrent.atomic
            .AtomicBoolean(false)
    private var chapterPaginator: BackgroundChapterPaginator? = null

    @Volatile
    private var latestPaginationLayoutKey: String? = null
    private var pageIndexCollectJob: Job? = null
    private var pageIndexRunningJob: Job? = null
    private var pageIndexLiveJob: Job? = null

    @Volatile
    private var latestPaginationGeometry: PaginationGeometry? = null

    @Volatile
    private var latestBackgroundMetrics: PageMetrics? = null

    @Volatile
    private var latestBackgroundMaxHeightPx: Float? = null

    @Volatile
    private var latestBackgroundMeasurerConfig: BackgroundMeasurerConfig? = null

    private data class BackgroundMeasurerConfig(
        val layoutKey: String,
        val settings: ReaderSettings,
        val geometry: PaginationGeometry,
        val embeddedFonts: Map<String, FontFamily>,
        val bookId: String,
    )

    private fun buildBackgroundParagraphMeasurer(config: BackgroundMeasurerConfig): ParagraphTextMeasurer? {
        val context = appContext ?: return null
        val settings = config.settings
        val geometry = config.geometry
        val systemIsDark =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val palette = ReaderThemeResolver.resolve(settings, systemIsDark = systemIsDark)
        val selectedCustomFont = settings.customFonts.firstOrNull { it.id == settings.customFontId }
        val fontFamily = SystemFontCatalog.resolveComposeFontFamily(settings.fontFamily, selectedCustomFont)
        val baseFontSizeSp = geometry.baseFontSizeSp.takeIf { it > 0f } ?: (BASE_FONT_SIZE_SP * settings.sanitizedFontSizeScale)
        val lineHeightSp = baseFontSizeSp * settings.sanitizedLineHeight
        val baseWeight = FontWeight(settings.sanitizedFontWeight.coerceIn(100, 900))
        val bodyStyle =
            TextStyle(
                color = palette.textColor,
                fontFamily = fontFamily,
                fontSize = baseFontSizeSp.sp,
                fontWeight = baseWeight,
                lineHeight = lineHeightSp.sp,
                letterSpacing = settings.sanitizedLetterSpacingEm.em,
                hyphens = if (settings.hyphenation) Hyphens.Auto else Hyphens.None,
                textDirection = TextDirection.Content,
                lineBreak = LineBreak.Paragraph,
                textAlign =
                    when (settings.textAlignment) {
                        TextAlignment.START -> TextAlign.Start
                        TextAlignment.JUSTIFIED -> TextAlign.Justify
                        TextAlignment.CENTER -> TextAlign.Center
                        TextAlignment.END -> TextAlign.End
                    },
            )
        val publisherColorConfig =
            ReaderPublisherColorConfig(
                mode = settings.publisherColorMode,
                backgroundColor = palette.backgroundColor,
                defaultTextColor = palette.textColor,
                isDarkTheme = palette.isDark,
            )
        val accentColor = palette.textColor.copy(alpha = 0.72f)
        val codeBg = palette.textColor.copy(alpha = 0.08f)
        val layoutDirection =
            if (geometry.localeTag.isNotBlank() &&
                TextUtils.getLayoutDirectionFromLocale(Locale.forLanguageTag(geometry.localeTag)) == View.LAYOUT_DIRECTION_RTL
            ) {
                LayoutDirection.Rtl
            } else {
                LayoutDirection.Ltr
            }
        val replacementRules = settings.activeReplacementRulesForBook(config.bookId)
        val isolatedTextMeasurer =
            TextMeasurer(
                defaultFontFamilyResolver = createFontFamilyResolver(context),
                defaultDensity = Density(density = geometry.density, fontScale = geometry.fontScale),
                defaultLayoutDirection = layoutDirection,
                cacheSize = 32,
            )
        return ParagraphTextMeasurer(
            textMeasurer = isolatedTextMeasurer,
            bodyStyle = bodyStyle,
            baseFontSizeSp = baseFontSizeSp,
            contentWidthPx = geometry.widthPx.coerceAtLeast(1),
            respectPublisherStyles = geometry.respectPublisherStyles,
            headingBold = settings.headingBold,
            headingSizeScale = geometry.headingSizeScale,
            chapterTitleTopMarginLines = geometry.chapterTitleTopMarginLines,
            chapterTitleBottomMarginLines = geometry.chapterTitleBottomMarginLines,
            embeddedFonts = config.embeddedFonts,
            chineseScriptMode = settings.chineseScriptMode,
            textReplacementRules = replacementRules,
            textColor = palette.textColor,
            accentColor = accentColor,
            codeBg = codeBg,
            densityFactor = geometry.density,
            publisherColorConfig = publisherColorConfig,
            wrapCodeBlocks = settings.wrapCodeBlocks,
        )
    }

    private var embeddedFontsJob: Job? = null
    private var mediaOverlaysJob: Job? = null
    private var bookNarrationStateJob: Job? = null
    private var bookNarrationController: BookNarrationController? = null
    private var unsupportedFlagsJob: Job? = null
    private var backgroundTxtIndexJob: Job? = null
    private val progressWriteMutex = Mutex()
    private val headingChangeMutex = Mutex()
    private var lastFlushedLocator: LocatorData? = null
    private var pendingLocator: LocatorData? = null
    private var ghostAnchorLine: Int? = null
    private var ghostAnchor: LocatorData? = null

    // Both staged and cold TXT snapshots can become obsolete while progress or the index loads.
    private val firstBookObservation = CompletableDeferred<Unit>()
    private var openedLocalPath: String? = null
    private var isOpeningLocalPublication: Boolean = false
    private var lastActivityEpochMs: Long = System.currentTimeMillis()
    private var lastTimeTickEpochMs: Long = System.currentTimeMillis()
    private var isReaderForeground: Boolean = false
    private var pendingCharsRead: Long = 0L
    private var pendingLinesRead: Long = 0L
    private var pendingChaptersRead: Int = 0
    private var pendingPagesTurned: Int = 0
    private var lastStatsLine: Int? = null
    private var lastStatsChapter: String? = null
    private var lastStatsProgression: Double? = null
    private var lastAppliedKeepScreenOnMinutes: Int? = null

    init {
        observeSettings()
        observeGazeProfiles()
        observeBookmarks()
        observeCollections()
        observeBookState()
        loadBook()
    }

    private fun observeGazeProfiles() {
        viewModelScope.launch {
            gazeProfileRepository.state.collect { profileState ->
                _uiState.update { it.copy(gazeProfileState = profileState) }
            }
        }
    }

    fun saveGazeProfile(
        profile: GazeCalibrationProfile,
        selectAsLocked: Boolean = false,
    ) {
        viewModelScope.launch {
            gazeProfileRepository.upsertProfile(profile = profile, selectAsLocked = selectAsLocked)
        }
    }

    fun renameGazeProfile(
        profileId: String,
        newLabel: String,
    ) {
        viewModelScope.launch {
            gazeProfileRepository.renameProfile(profileId = profileId, newLabel = newLabel)
        }
    }

    fun deleteGazeProfile(profileId: String) {
        viewModelScope.launch {
            gazeProfileRepository.deleteProfile(profileId = profileId)
        }
    }

    fun setGazeProfilePolicy(
        policy: GazeProfileSelectionPolicy,
        lockedProfileId: String? = null,
    ) {
        viewModelScope.launch {
            gazeProfileRepository.setSelectionPolicy(policy = policy, lockedProfileId = lockedProfileId)
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                val configuredMinutes = settings.sanitizedKeepScreenOnMinutes
                val prevConfigured = lastAppliedKeepScreenOnMinutes
                lastAppliedKeepScreenOnMinutes = configuredMinutes
                _uiState.update { it.copy(settings = settings) }
                if (prevConfigured != configuredMinutes) {
                    if (configuredMinutes > 0 && !settings.keepScreenOnWhileReading) {
                        val seconds = configuredMinutes * SECONDS_PER_MINUTE
                        _uiState.update { it.copy(keepScreenOnRemainingSeconds = seconds) }
                        startKeepAwakeLoopIfNeeded()
                    } else if (configuredMinutes == 0 && prevConfigured != null && prevConfigured > 0) {
                        cancelKeepScreenOn(silent = true)
                    }
                }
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
            bookRepository.observeBook(bookId).collect { updated ->
                val previous = _uiState.value.book
                val loadingText =
                    _uiState.value.isLoading && (previous?.format?.isPlainOrMarkdown == true || updated?.format?.isPlainOrMarkdown == true)
                if (updated != null || loadingText) _uiState.update { it.copy(book = updated) }
                firstBookObservation.complete(Unit)
                if (loadingText || updated == null) return@collect
                // Initial local book opening is handled by loadBook(); only reopen here if a remote
                // book finishes downloading or its local file path changes after initial load.
                if (!isOpeningLocalPublication &&
                    previous != null &&
                    updated.downloadState == DownloadState.LOCAL &&
                    _openedPublication.value == null &&
                    _uiState.value.analyzedTextBook == null &&
                    _uiState.value.comicArchivePath == null &&
                    !_uiState.value.comicLoadFailed &&
                    (previous.downloadState != DownloadState.LOCAL || openedLocalPath != updated.localFilePath)
                ) {
                    openLocalPublication(updated)
                }
            }
        }
    }

    private suspend fun readProgress(id: BookId): ReadingProgress? {
        pendingFlushes[id]?.await()
        return progressRepository.getProgress(id)
    }

    private fun loadBook() {
        viewModelScope.launch {
            val preloadedBook = initialBook?.takeIf { it.id == bookId }
            ColdLaunchPerf.mark("vm_loadBook_start", "preloaded=${preloadedBook != null}")
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val bookDeferred = if (preloadedBook == null) async(Dispatchers.IO) { bookRepository.getBook(bookId) } else null
            val progressDeferred = async(Dispatchers.IO) { readProgress(bookId) }
            val snapshot = preloadedBook ?: bookDeferred?.await()
            val book =
                if (snapshot?.format?.isPlainOrMarkdown == true) {
                    firstBookObservation.await()
                    // A move or removal can arrive while the progress query is pending.
                    if (_uiState.value.book?.downloadState == DownloadState.LOCAL) progressDeferred.join()
                    _uiState.value.book
                } else {
                    snapshot
                }
            if (book == null) {
                progressDeferred.cancel()
                _uiState.update { it.copy(isLoading = false, errorMessage = "Book not found") }
                return@launch
            }
            // Persist last-opened timestamp off the critical path so it never delays first-page render.
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { bookRepository.markOpened(bookId, System.currentTimeMillis()) }
            }
            if (book.downloadState != DownloadState.LOCAL) {
                progressDeferred.cancel()
                _uiState.update { it.copy(book = book, isLoading = false, errorMessage = null) }
                return@launch
            }
            val preloadedProgress = progressDeferred.await()
            ColdLaunchPerf.mark("vm_book_progress_ready", "format=${book.format}")
            openLocalPublication(book, preloadedProgress = preloadedProgress)
        }
    }

    private suspend fun openLocalPublication(
        book: Book,
        preloadedProgress: ReadingProgress?,
    ) = openLocalPublication(book) { preloadedProgress }

    private suspend fun openLocalPublication(
        book: Book,
        loadProgress: suspend () -> ReadingProgress? = { readProgress(bookId) },
    ) {
        if (isOpeningLocalPublication) return
        isOpeningLocalPublication = true
        try {
            _uiState.update { it.copy(book = book, isLoading = true, errorMessage = null) }
            val savedProgress = loadProgress()
            val restoredLocator = savedProgress?.locatorJson?.let(LocatorCodec::decode)

            val effectiveMode = _uiState.value.settings.renderEngineModeFor(book.id.value)
            val rustRenderRequested =
                effectiveMode == BookRenderEngineMode.RUST_RENDER &&
                    _uiState.value.settings.rustRenderEngineEnabled &&
                    NativeBookIrBridge.isAvailable

            if (book.format == BookFormat.TXT && !rustRenderRequested) {
                var source = book
                while (true) {
                    source = openPlainOrMarkdownBook(source, savedProgress, restoredLocator) ?: return
                }
            }
            if (book.format.isComic) {
                openComicBook(book, savedProgress, restoredLocator)
                return
            }

            val isIrEligible =
                book.format == BookFormat.EPUB ||
                    book.format == BookFormat.AZW3 ||
                    book.format == BookFormat.MOBI ||
                    book.format == BookFormat.MARKDOWN ||
                    (book.format == BookFormat.TXT && rustRenderRequested)
            var fallbackReason = IrFallbackReason.NONE
            var fallbackDetail: String? = null

            if (isIrEligible && effectiveMode != BookRenderEngineMode.COMPATIBILITY_WEBVIEW && NativeBookIrBridge.isAvailable) {
                val tResolve = ColdLaunchPerf.nowMs()
                val irFileResult = withContext(Dispatchers.IO) { resolveIrSourceFile(book) }
                ColdLaunchPerf.mark("ir_resolve_file", "ms=${ColdLaunchPerf.nowMs() - tResolve}")
                val irFile = irFileResult.getOrNull()
                if (irFile != null) {
                    val nativeMathEnabled = _uiState.value.settings.irNativeMathEnabled
                    val initialLine =
                        restoredLocator
                            ?.href
                            ?.takeIf { it.startsWith(LINE_HREF_PREFIX) }
                            ?.removePrefix(LINE_HREF_PREFIX)
                            ?.toIntOrNull()
                    val initialChapterIndex = restoredLocator?.chapterIndex?.takeIf { it >= 0 }
                    val initialProgression = savedProgress?.progression ?: 0.0
                    val tIrOpen = ColdLaunchPerf.nowMs()
                    val outcome =
                        NativeBookIrSession.open(
                            filePath = irFile.absolutePath,
                            format = book.format,
                            mode = effectiveMode,
                            supportsSvg = true,
                            supportsMath = nativeMathEnabled,
                            cacheDir = appContext?.cacheDir,
                            initialLine = initialLine,
                            initialProgression = initialProgression,
                            initialChapterIndex = initialChapterIndex,
                        )
                    ColdLaunchPerf.mark(
                        "ir_open_done",
                        "ms=${ColdLaunchPerf.nowMs() - tIrOpen} ready=${outcome is NativeIrOpenOutcome.Ready}",
                    )
                    when (outcome) {
                        is NativeIrOpenOutcome.Ready -> {
                            embeddedFontsJob?.cancel()
                            clearBookNarration()
                            unsupportedFlagsJob?.cancel()
                            stopBackgroundPaginator()
                            activeNativeIrSession?.close()
                            activeNativeIrSession = outcome.session
                            unsupportedFlagsJob =
                                viewModelScope.launch {
                                    outcome.session.unsupportedLayoutFlagsFlow.collect { flags ->
                                        _uiState.update { it.copy(unsupportedLayoutFlags = flags) }
                                    }
                                }
                            activeTextSession?.close()
                            activeTextSession = null
                            _openedPublication.value = null
                            openedLocalPath = book.localFilePath
                            val openedSession = outcome.session
                            val resolvedDurable =
                                if (restoredLocator != null &&
                                    (restoredLocator.hasDurableAnchor || !restoredLocator.highlightText.isNullOrBlank())
                                ) {
                                    withContext(Dispatchers.IO) {
                                        openedSession.resolveDurableAnchor(restoredLocator)
                                    }
                                } else {
                                    null
                                }
                            val effectiveLocator =
                                when {
                                    resolvedDurable != null && restoredLocator != null ->
                                        restoredLocator.copy(
                                            href = "$LINE_HREF_PREFIX${resolvedDurable.virtualLineIndex}",
                                            rawJson = null,
                                            chapterIndex = resolvedDurable.chapterIndex,
                                            blockId = resolvedDurable.blockId.takeIf { it.isNotBlank() },
                                            blockIndex = resolvedDurable.blockIndex,
                                            utf16Offset = resolvedDurable.utf16Offset,
                                            anchorVersion = LocatorData.CURRENT_ANCHOR_VERSION,
                                        )
                                    initialLine != null &&
                                        !openedSession.isLineConsistentWithProgression(initialLine, initialProgression) ->
                                        null
                                    else -> restoredLocator
                                }
                            val effectiveWindow =
                                if (resolvedDurable != null) {
                                    val resolvedManifestIdx =
                                        openedSession.manifest.chapters
                                            .indexOfFirst { it.index == resolvedDurable.chapterIndex }
                                            .takeIf { it >= 0 }
                                            ?: openedSession.findChapterForLine(resolvedDurable.virtualLineIndex)
                                    val curWin = outcome.initialWindow
                                    if (curWin == null || resolvedManifestIdx !in curWin.startChunk..curWin.endChunkInclusive) {
                                        withContext(Dispatchers.IO) {
                                            openedSession.openWindowForChapter(resolvedManifestIdx)
                                        }
                                    } else {
                                        curWin
                                    }
                                } else {
                                    outcome.initialWindow
                                }
                            val effectiveAnalyzedBook = effectiveWindow?.analyzedBook ?: outcome.analyzedBook
                            val fontsDeferred =
                                viewModelScope.async {
                                    openedSession.loadEmbeddedFontFamilies()
                                }
                            val initialFonts =
                                withTimeoutOrNull(EMBEDDED_FONT_FAST_AWAIT_MS) {
                                    fontsDeferred.await()
                                }
                            val initChapter =
                                effectiveLocator?.chapterIndex?.let { ch ->
                                    openedSession.manifest.chapters
                                        .indexOfFirst { it.index == ch }
                                        .takeIf { it >= 0 }
                                        ?: ch.takeIf { it in openedSession.manifest.chapters.indices }
                                }
                                    ?: parseLineIndex(effectiveLocator?.href.orEmpty())?.let { openedSession.findChapterForLine(it) }
                                    ?: effectiveWindow?.startChunk
                                    ?: 0
                            val initStartLine = openedSession.chapterStartLine(initChapter)
                            val isRustRender =
                                effectiveMode == BookRenderEngineMode.RUST_RENDER &&
                                    _uiState.value.settings.rustRenderEngineEnabled
                            _uiState.update {
                                it.copy(
                                    book = book,
                                    isLoading = false,
                                    isFixedLayout = false,
                                    analyzedTextBook = effectiveAnalyzedBook,
                                    textWindow = effectiveWindow,
                                    currentChapterIndex = initChapter,
                                    currentChapterStartLine = initStartLine,
                                    tocItems = effectiveAnalyzedBook.tocItems,
                                    currentLocator = effectiveLocator,
                                    currentProgression = initialProgression,
                                    isUsingNativeIrEngine = true,
                                    rustRenderBookHandle = if (isRustRender) openedSession.bookHandle else 0L,
                                    rustRenderChapterCount = if (isRustRender) openedSession.chapterCount else 0,
                                    rustRenderChapterIndex = if (isRustRender) initChapter else 0,
                                    irEmbeddedFonts = initialFonts.orEmpty(),
                                    activeRenderEngineMode = effectiveMode,
                                    renderEngineFallbackReason = IrFallbackReason.NONE,
                                    renderEngineFallbackDetail = null,
                                )
                            }
                            syncBackgroundPaginator(openedSession)
                            if (initialFonts == null) {
                                embeddedFontsJob =
                                    viewModelScope.launch {
                                        try {
                                            val fonts = fontsDeferred.await()
                                            if (activeNativeIrSession === openedSession && fonts.isNotEmpty()) {
                                                _uiState.update { it.copy(irEmbeddedFonts = fonts) }
                                            }
                                        } finally {
                                            fontsDeferred.cancel()
                                        }
                                    }
                            }
                            mediaOverlaysJob =
                                viewModelScope.launch {
                                    val points = openedSession.loadMediaOverlays()
                                    if (activeNativeIrSession === openedSession && points.isNotEmpty()) {
                                        val controller =
                                            BookNarrationController(
                                                scope = viewModelScope,
                                                syncPoints = points,
                                                extractAudio = openedSession::extractMediaToCache,
                                            )
                                        bookNarrationController = controller
                                        _uiState.update {
                                            it.copy(
                                                hasBookNarration = true,
                                                useBookNarration = true,
                                                bookNarrationState = controller.state.value,
                                            )
                                        }
                                        bookNarrationStateJob?.cancel()
                                        bookNarrationStateJob =
                                            viewModelScope.launch {
                                                controller.state.collect { ns ->
                                                    if (bookNarrationController === controller) {
                                                        _uiState.update { it.copy(bookNarrationState = ns) }
                                                    }
                                                }
                                            }
                                    }
                                }
                            ColdLaunchPerf.mark("vm_isLoading_false", "engine=ir blocks=${outcome.analyzedBook.blocks.size}")
                            return
                        }
                        is NativeIrOpenOutcome.FallbackToWebView -> {
                            fallbackReason = outcome.reason
                            fallbackDetail = outcome.detail
                        }
                    }
                } else {
                    fallbackReason = IrFallbackReason.PARSE_ERROR
                    fallbackDetail = irFileResult.exceptionOrNull()?.message
                }
            }

            if (book.format == BookFormat.MARKDOWN || book.format == BookFormat.TXT) {
                var source = book
                while (true) {
                    source = openPlainOrMarkdownBook(source, savedProgress, restoredLocator) ?: return
                }
            }

            val tReadium = ColdLaunchPerf.nowMs()
            publicationSession
                .openBook(book)
                .onSuccess { opened ->
                    ColdLaunchPerf.mark("readium_open_done", "ms=${ColdLaunchPerf.nowMs() - tReadium}")
                    embeddedFontsJob?.cancel()
                    stopBackgroundPaginator()
                    activeNativeIrSession?.close()
                    activeNativeIrSession = null
                    openedLocalPath = book.localFilePath
                    _openedPublication.value = opened
                    _uiState.update {
                        it.copy(
                            book = book,
                            isLoading = false,
                            isFixedLayout = opened.isFixedLayout,
                            analyzedTextBook = null,
                            textWindow = null,
                            tocItems = opened.tocItems,
                            currentLocator = restoredLocator,
                            currentProgression = savedProgress?.progression ?: 0.0,
                            isUsingNativeIrEngine = false,
                            rustRenderBookHandle = 0L,
                            rustRenderChapterCount = 0,
                            rustRenderChapterIndex = 0,
                            irEmbeddedFonts = emptyMap(),
                            activeRenderEngineMode = effectiveMode,
                            renderEngineFallbackReason = fallbackReason,
                            renderEngineFallbackDetail = fallbackDetail,
                        )
                    }
                    ColdLaunchPerf.mark("vm_isLoading_false", "engine=readium")
                }.onFailure { error ->
                    _uiState.update {
                        it.copy(
                            book = book,
                            isLoading = false,
                            errorMessage = error.message ?: "Unable to open publication",
                        )
                    }
                }
        } finally {
            isOpeningLocalPublication = false
        }
    }

    private suspend fun openComicBook(
        book: Book,
        savedProgress: ReadingProgress?,
        restoredLocator: LocatorData?,
    ) {
        val archiveResult =
            withContext(Dispatchers.IO) {
                resolveComicArchiveFile(book).mapCatching { file ->
                    val pages = ComicArchiveExtractor.listPages(file).getOrThrow()
                    file to pages
                }
            }
        archiveResult
            .onSuccess { (file, pages) ->
                openedLocalPath = book.localFilePath
                val initialPageIndex =
                    restoredLocator
                        ?.href
                        ?.takeIf { it.startsWith(PAGE_HREF_PREFIX) }
                        ?.removePrefix(PAGE_HREF_PREFIX)
                        ?.toIntOrNull()
                        ?.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                        ?: if (pages.size > 1 && (savedProgress?.progression ?: 0.0) > 0.0) {
                            ((savedProgress?.progression ?: 0.0) * (pages.size - 1))
                                .toInt()
                                .coerceIn(0, pages.lastIndex)
                        } else {
                            0
                        }
                val initialProgression =
                    if (pages.size > 1) {
                        initialPageIndex.toDouble() / (pages.size - 1).toDouble()
                    } else {
                        0.0
                    }
                val initialLocator =
                    if (pages.isNotEmpty()) {
                        LocatorData(
                            href = "$PAGE_HREF_PREFIX$initialPageIndex",
                            type = book.format.mimeType,
                            progression = initialProgression,
                            totalProgression = initialProgression,
                            position = initialPageIndex + 1,
                        )
                    } else {
                        restoredLocator
                    }
                _uiState.update {
                    it.copy(
                        book = book,
                        isLoading = false,
                        isFixedLayout = true,
                        comicArchivePath = file.absolutePath,
                        comicPages = pages,
                        comicLoadFailed = false,
                        tocItems = emptyList(),
                        currentLocator = initialLocator,
                        currentProgression = initialProgression,
                    )
                }
            }.onFailure {
                openedLocalPath = book.localFilePath
                _uiState.update {
                    it.copy(
                        book = book,
                        isLoading = false,
                        isFixedLayout = true,
                        comicArchivePath = null,
                        comicPages = emptyList(),
                        comicLoadFailed = true,
                        tocItems = emptyList(),
                    )
                }
            }
    }

    private fun resolveComicArchiveFile(book: Book): Result<File> =
        runCatching {
            val localPath = book.localFilePath?.takeIf { it.isNotBlank() }
            if (localPath != null) {
                val localFile = File(localPath)
                if (localFile.isFile && localFile.canRead()) return@runCatching localFile
            }
            val context = appContext ?: error("Missing application context")
            val uri = book.sourceUri.toUri()
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val file = File(requireNotNull(uri.path))
                if (file.isFile && file.canRead()) return@runCatching file
            }
            val cacheDir = File(context.cacheDir, COMIC_CACHE_DIR_NAME).apply { mkdirs() }
            val targetFile = File(cacheDir, "${book.id.value}.cbz")
            if (targetFile.isFile && book.fileSizeBytes > 0L && targetFile.length() == book.fileSizeBytes) {
                return@runCatching targetFile
            }
            val tempFile = File(cacheDir, ".${book.id.value}.cbz.tmp")
            val input =
                context.contentResolver.openInputStream(uri)
                    ?: error("Original comic archive could not be opened")
            var completed = false
            try {
                input.use { inp ->
                    tempFile.outputStream().use { out -> inp.copyTo(out) }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                completed = true
            } finally {
                if (!completed) tempFile.delete()
            }
            targetFile
        }

    private suspend fun openPlainOrMarkdownBook(
        book: Book,
        savedProgress: ReadingProgress?,
        restoredLocator: LocatorData?,
    ): Book? {
        // Keep metadata edits observed while reading or indexing.
        val keepObservedBook = _uiState.value.isLoading
        val defaultPreset =
            if (book.format == BookFormat.MARKDOWN) {
                HeadingPreset.OFF
            } else {
                HeadingPreset.AUTO
            }
        val defaultMode =
            if (book.format == BookFormat.MARKDOWN) {
                HeadingDetectionMode.OFF
            } else {
                HeadingDetectionMode.AUTO
            }
        pendingHeadingWrites[book.id]?.await()
        val persistedConfig = textStructureRepository?.getRuleConfig(book.id)
        val savedConfig =
            persistedConfig
                ?: HeadingRuleConfig(
                    bookId = book.id,
                    detectChaptersEnabled = defaultMode != HeadingDetectionMode.OFF,
                    preset = defaultPreset,
                    detectionMode = defaultMode,
                )

        // Fast path for TXT: persistent byte-offset index cache + bounded sliding window streaming.
        // Works for both local files and seekable SAF/MediaStore URIs with no 24 MB ceiling.
        if (book.format == BookFormat.TXT) {
            backgroundTxtIndexJob?.cancel()
            val forcedCharset = _uiState.value.settings.txtCharsetOverrideFor(book.id.value)
            val indexedResult = openIndexedTxtBook(book, savedConfig, savedProgress, restoredLocator, forcedCharset)
            if (isStaleTextSource(book)) {
                indexedResult?.getOrNull()?.session?.close()
                return replacementTextSource()
            }
            if (indexedResult != null) {
                indexedResult
                    .onSuccess { (session, window, isBootstrap) ->
                        stopBackgroundPaginator()
                        activeNativeIrSession?.close()
                        activeNativeIrSession = null
                        activeTextSession?.close()
                        activeTextSession = session
                        openedLocalPath = book.localFilePath
                        val locator = session.resolveTextLocator(window, restoredLocator, session.progressLine(savedProgress))
                        val corrected = locator !== restoredLocator
                        val tocOverrides = currentTxtTocOverrides(book.id.value)
                        val tocItems = session.index.toTocItems(tocOverrides)
                        val initLine =
                            locator
                                ?.href
                                ?.takeIf { it.startsWith(LINE_HREF_PREFIX) }
                                ?.removePrefix(LINE_HREF_PREFIX)
                                ?.toIntOrNull()
                                ?: session.progressLine(savedProgress)
                        val initChunk = session.index.findChunkForLine(initLine)
                        val initChunkStartLine = session.index.chunkStartLines.getOrElse(initChunk) { 0 }
                        val autoTocOverrides = currentTxtTocOverrides(book.id.value)
                        val autoHealthReport =
                            if (!isBootstrap && !autoTocOverrides.hideHealthWarnings) {
                                TxtTocHealthChecker
                                    .analyze(session.index.effectiveHeadings(autoTocOverrides), session.index.totalLines)
                                    .takeIf { !it.isHealthy }
                            } else {
                                null
                            }
                        _uiState.update {
                            it.copy(
                                book = if (keepObservedBook) it.book else book,
                                isLoading = false,
                                isFixedLayout = false,
                                rawText = "",
                                detectedTextCharset = session.index.charsetName,
                                analyzedTextBook = window.analyzedBook,
                                textWindow = window,
                                rustRenderBookHandle = 0L,
                                rustRenderChapterCount = 0,
                                rustRenderChapterIndex = 0,
                                currentChapterIndex = initChunk,
                                currentChapterStartLine = initChunkStartLine,
                                headingRuleConfig = savedConfig,
                                tocItems = tocItems,
                                isTxtBackgroundIndexing = isBootstrap,
                                txtTocHealthReport = autoHealthReport,
                                showNoChaptersPrompt = false,
                                showChaptersFixBanner = !isBootstrap && persistedConfig == null,
                                currentLocator = locator,
                                currentProgression = (if (corrected) locator?.progression else savedProgress?.progression) ?: 0.0,
                            )
                        }
                        if (isBootstrap) {
                            launchBackgroundTxtIndex(
                                book = book,
                                config = savedConfig,
                                forcedCharsetName = forcedCharset,
                                persistedConfigMissing = persistedConfig == null,
                            )
                        } else {
                            syncBackgroundPaginatorForText(session)
                            if (persistedConfig == null && savedConfig.detectionMode == HeadingDetectionMode.AUTO) {
                                launchAutoAiPatternExtraction(book, savedConfig)
                            }
                        }
                    }.onFailure { error ->
                        _uiState.update {
                            it.copy(
                                book = if (keepObservedBook) it.book else book,
                                isLoading = false,
                                errorMessage = error.message ?: "Unable to read text book",
                            )
                        }
                    }
                return null
            }
        }

        activeTextSession?.close()
        activeTextSession = null
        val textResult = readBookText(book)
        if (isStaleTextSource(book)) return replacementTextSource()
        textResult
            .onSuccess { (rawText, charsetName) ->
                val analyzed =
                    withContext(Dispatchers.Default) {
                        TextBookAnalyzer.analyze(
                            rawText = rawText,
                            format = book.format,
                            fallbackFileName = book.title,
                            config = savedConfig,
                        )
                    }
                if (isStaleTextSource(book)) return replacementTextSource()
                val blocks = analyzed.blocks
                val locator =
                    if (restoredLocator == null && blocks.isNotEmpty()) {
                        // Unindexed continuous navigation maps percentages to visible blocks.
                        val fraction = savedProgress?.progression?.coerceIn(0.0, 1.0) ?: 0.0
                        blocks[(fraction * blocks.lastIndex).toInt()].toTextLocator(book.format, fraction)
                    } else {
                        resolveTextLocator(blocks, restoredLocator, null, book.format) { it.progression }
                    }
                openedLocalPath = book.localFilePath
                _uiState.update {
                    it.copy(
                        book = if (keepObservedBook) it.book else book,
                        isLoading = false,
                        isFixedLayout = false,
                        rawText = rawText,
                        detectedTextCharset = charsetName,
                        analyzedTextBook = analyzed,
                        textWindow = null,
                        rustRenderBookHandle = 0L,
                        rustRenderChapterCount = 0,
                        rustRenderChapterIndex = 0,
                        headingRuleConfig = savedConfig,
                        tocItems = analyzed.tocItems,
                        showNoChaptersPrompt = false,
                        showChaptersFixBanner = persistedConfig == null && book.format == BookFormat.TXT,
                        currentLocator = locator,
                        currentProgression = (if (locator === restoredLocator) savedProgress?.progression else locator?.progression) ?: 0.0,
                    )
                }
                if (persistedConfig == null && savedConfig.detectionMode == HeadingDetectionMode.AUTO && book.format == BookFormat.TXT) {
                    launchAutoAiPatternExtraction(book, savedConfig)
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        book = if (keepObservedBook) it.book else book,
                        isLoading = false,
                        errorMessage = error.message ?: "Unable to read text book",
                    )
                }
            }
        return null
    }

    private fun isStaleTextSource(book: Book): Boolean {
        if (!_uiState.value.isLoading) return false
        val latest = _uiState.value.book ?: return true
        return latest.downloadState != DownloadState.LOCAL ||
            latest.sourceUri != book.sourceUri ||
            latest.localFilePath != book.localFilePath ||
            latest.fileSizeBytes != book.fileSizeBytes
    }

    // Retry only a changed local source. Metadata-only emissions must not restart indexing.
    private fun replacementTextSource(): Book? {
        val latest = _uiState.value.book
        if (latest?.downloadState == DownloadState.LOCAL) return latest
        _uiState.update { it.copy(isLoading = false, errorMessage = if (latest == null) "Book not found" else null) }
        return null
    }

    // Continuous TXT navigation measures progress in lines, even when line byte lengths vary.
    private fun IndexedTextBookSession.progressLine(progress: ReadingProgress?): Int =
        textLineForProgression(progress?.progression ?: 0.0, index.totalLines)

    // Blank lines produce no blocks. Search adjacent windows only when the target has no visible successor.
    private suspend fun IndexedTextBookSession.restoreWindowForLine(line: Int): TextBookWindow {
        val initial = openWindowForLine(line)
        var window = initial
        while (window.hasMoreAfter) {
            val last = window.analyzedBook.blocks.lastOrNull()
            if (last != null && last.lineIndex >= line) break
            currentCoroutineContext().ensureActive()
            window = openWindowForChunk(window.endChunkInclusive + 1)
        }
        if (window.analyzedBook.blocks.isNotEmpty()) return window

        window = initial
        while (window.analyzedBook.blocks.isEmpty() && window.hasMoreBefore) {
            currentCoroutineContext().ensureActive()
            window = openWindowForChunk(window.startChunk - 1)
        }
        return window
    }

    private fun IndexedTextBookSession.resolveTextLocator(
        window: TextBookWindow,
        restoredLocator: LocatorData?,
        targetLine: Int,
    ): LocatorData? =
        resolveTextLocator(window.analyzedBook.blocks, restoredLocator, targetLine, BookFormat.TXT) {
            index.lineToProgression(it.lineIndex)
        }

    private fun resolveTextLocator(
        blocks: List<TextBlock>,
        restoredLocator: LocatorData?,
        targetLine: Int?,
        format: BookFormat,
        progressionFor: (TextBlock) -> Double,
    ): LocatorData? {
        val savedLine = restoredLocator?.href?.let(::parseLineIndex)
        val offset = restoredLocator?.position
        val last = blocks.lastOrNull()
        val pastEnd = savedLine != null && savedLine > (last?.lineIndex ?: -1)
        // Continuous reading skips blank lines and starts at the next visible block.
        val blockIndex = savedLine?.let { line -> blocks.binarySearchBy(line) { it.lineIndex } }
        val fallback =
            when {
                pastEnd -> last
                savedLine == null && targetLine == null -> return restoredLocator
                savedLine == null && targetLine != null -> blocks.firstOrNull { it.lineIndex >= targetLine } ?: last
                blockIndex != null && blockIndex < 0 ->
                    blocks.getOrNull(blockIndex.inv())
                offset != null && offset > 0 -> {
                    // A shortened line can lose its later blocks while keeping the same line number.
                    val tail = blocks.lastOrNull { it.lineIndex == savedLine } as? TextBlock.Paragraph
                    tail?.takeIf { offset >= (it.lineOffset ?: 0) + it.text.length }
                }
                else -> null
            }
        if (fallback == null) return restoredLocator.takeUnless { pastEnd }
        return fallback.toTextLocator(format, progressionFor(fallback))
    }

    private fun TextBlock.toTextLocator(
        format: BookFormat,
        progression: Double,
    ): LocatorData =
        LocatorData(
            href = "$LINE_HREF_PREFIX$lineIndex",
            type = format.mimeType,
            position = (this as? TextBlock.Paragraph)?.lineOffset?.takeIf { it > 0 },
            progression = progression,
            totalProgression = progression,
        )

    // Cancellation can discard a successful IO result before it reaches the reader.
    private suspend fun <T> loadIndexedSource(
        book: Book,
        load: suspend (SeekableTextSource) -> T,
    ): Result<T>? {
        var pending: SeekableTextSource? = null
        try {
            val result =
                withContext(Dispatchers.IO) {
                    val source =
                        try {
                            openSeekableTxtSource(book) ?: cacheStreamedTxt(book) ?: return@withContext null
                        } catch (error: Exception) {
                            currentCoroutineContext().ensureActive()
                            return@withContext Result.failure<T>(error)
                        }
                    pending = source
                    currentCoroutineContext().ensureActive()
                    runCatching { load(source) }
                }
            if (result?.isSuccess == true) pending = null
            return result
        } finally {
            runCatching { pending?.close() }
        }
    }

    private data class OpenedTxtResult(
        val session: IndexedTextBookSession,
        val window: TextBookWindow,
        val isBootstrap: Boolean,
    )

    private suspend fun openIndexedTxtBook(
        book: Book,
        config: HeadingRuleConfig,
        savedProgress: ReadingProgress?,
        restoredLocator: LocatorData?,
        forcedCharsetName: String? = null,
    ): Result<OpenedTxtResult>? =
        loadIndexedSource(book) { source ->
            val cacheFile = indexCacheFileFor(book.id)
            val tIdx = ColdLaunchPerf.nowMs()
            val cached =
                TextBookIndexer.readCachedIndexIfValid(
                    source = source,
                    cacheFile = cacheFile,
                    config = config,
                    forcedCharsetName = forcedCharsetName,
                )
            val wantsBootstrap =
                cached == null &&
                    source.length > TXT_BOOTSTRAP_THRESHOLD_BYTES &&
                    (restoredLocator == null || (restoredLocator.progression ?: 0.0) <= 0.01) &&
                    (savedProgress == null || savedProgress.progression <= 0.01)
            val index =
                cached
                    ?: if (wantsBootstrap) {
                        TextBookIndexer.buildQuickBootstrapIndex(
                            source = source,
                            fallbackFileName = book.title,
                            config = config,
                            forcedCharsetName = forcedCharsetName,
                        )
                    } else {
                        TextBookIndexer.loadOrBuildIndex(
                            source = source,
                            cacheFile = cacheFile,
                            fallbackFileName = book.title,
                            config = config,
                            forcedCharsetName = forcedCharsetName,
                        )
                    }
            ColdLaunchPerf.mark("txt_index_done", "ms=${ColdLaunchPerf.nowMs() - tIdx} bootstrap=$wantsBootstrap")
            val session = IndexedTextBookSession(source = source, index = index, format = book.format)
            val restoredLine = restoredLocator?.href?.let(::parseLineIndex) ?: session.progressLine(savedProgress)
            val tWin = ColdLaunchPerf.nowMs()
            val window = session.restoreWindowForLine(restoredLine)
            ColdLaunchPerf.mark("txt_window_done", "ms=${ColdLaunchPerf.nowMs() - tWin}")
            OpenedTxtResult(session = session, window = window, isBootstrap = wantsBootstrap)
        }

    private fun launchBackgroundTxtIndex(
        book: Book,
        config: HeadingRuleConfig,
        forcedCharsetName: String?,
        persistedConfigMissing: Boolean,
    ) {
        backgroundTxtIndexJob?.cancel()
        backgroundTxtIndexJob =
            viewModelScope.launch {
                val built =
                    loadIndexedSource(book) { source ->
                        val cacheFile = indexCacheFileFor(book.id)
                        val index =
                            TextBookIndexer.loadOrBuildIndex(
                                source = source,
                                cacheFile = cacheFile,
                                fallbackFileName = book.title,
                                config = config,
                                forcedCharsetName = forcedCharsetName,
                            )
                        IndexedTextBookSession(source = source, index = index, format = book.format)
                    }?.getOrNull()
                if (built == null) {
                    _uiState.update { it.copy(isTxtBackgroundIndexing = false) }
                    return@launch
                }
                if (_uiState.value.book?.id != book.id) {
                    built.close()
                    return@launch
                }
                val currentLine =
                    _uiState.value.currentLocator
                        ?.href
                        ?.let(::parseLineIndex)
                        ?: _uiState.value.textWindow?.startLineIndex
                        ?: 0
                val newWindow =
                    try {
                        withContext(Dispatchers.IO) { built.restoreWindowForLine(currentLine) }
                    } catch (error: Exception) {
                        built.close()
                        currentCoroutineContext().ensureActive()
                        _uiState.update { it.copy(isTxtBackgroundIndexing = false) }
                        return@launch
                    }
                val tocOverrides = currentTxtTocOverrides(book.id.value)
                activeTextSession?.close()
                activeTextSession = built
                val previous = _uiState.value.currentLocator
                val locator = built.resolveTextLocator(newWindow, previous, currentLine)
                _uiState.update {
                    it.copy(
                        detectedTextCharset = built.index.charsetName,
                        analyzedTextBook = newWindow.analyzedBook,
                        textWindow = newWindow,
                        tocItems = built.index.toTocItems(tocOverrides),
                        isTxtBackgroundIndexing = false,
                        showChaptersFixBanner = persistedConfigMissing,
                        currentLocator = locator,
                        currentProgression = locator?.progression ?: it.currentProgression,
                    )
                }
                syncBackgroundPaginatorForText(built)
                if (persistedConfigMissing && config.detectionMode == HeadingDetectionMode.AUTO) {
                    launchAutoAiPatternExtraction(book, config)
                }
            }
    }

    private suspend fun ensureIndexedSampleLoaded(): String {
        val existing = _uiState.value.rawText
        if (existing.isNotEmpty()) return existing
        val session = activeTextSession ?: return ""
        val sample =
            withContext(Dispatchers.IO) {
                runCatching { session.readSampleText(maxBytes = INDEX_PREVIEW_SAMPLE_BYTES) }.getOrDefault("")
            }
        if (sample.isNotEmpty()) {
            _uiState.update { cur -> if (cur.rawText.isEmpty()) cur.copy(rawText = sample) else cur }
        }
        return sample
    }

    // A pipe cannot seek. Keep its complete contents available through an open descriptor
    // without retaining a named copy or passing the book through the Markdown memory limit.
    private suspend fun cacheStreamedTxt(book: Book): SeekableTextSource? {
        val context = appContext ?: return null
        val temp = File.createTempFile("reader-stream-", ".txt", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(book.sourceUri.toUri()) ?: return null
            input.use {
                temp.outputStream().use { output ->
                    val buffer = ByteArray(READ_BUFFER_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            val stream = temp.inputStream()
            return FileChannelSeekableTextSource(stream.channel, temp.length(), 0L, stream)
        } finally {
            temp.delete()
        }
    }

    private fun openSeekableTxtSource(book: Book): SeekableTextSource? {
        val localPath = book.localFilePath?.takeIf { it.isNotBlank() }
        if (localPath != null) {
            val file = File(localPath)
            if (file.isFile && file.canRead() && file.length() > 0L) {
                return runCatching { FileSeekableTextSource(file) }.getOrNull()
            }
        }
        val resolver = appContext?.contentResolver ?: return null
        val uri = book.sourceUri.toUri()
        return runCatching {
            val pfd = resolver.openFileDescriptor(uri, "r") ?: return null
            probeTextSource(pfd) { queryUriLastModified(resolver, uri) }
        }.getOrNull()
    }

    private fun queryUriLastModified(
        resolver: android.content.ContentResolver,
        uri: android.net.Uri,
    ): Long =
        runCatching {
            val media = uri.authority == android.provider.MediaStore.AUTHORITY
            val column =
                if (media) {
                    android.provider.MediaStore.MediaColumns.DATE_MODIFIED
                } else {
                    android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED
                }
            val modified =
                resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
                } ?: 0L
            if (media) TimeUnit.SECONDS.toMillis(modified) else modified
        }.getOrDefault(0L)

    private fun indexCacheFileFor(bookId: BookId): File? {
        val dir = appContext?.cacheDir?.let { File(it, "txt_index") } ?: return null
        val safeKey =
            java.security.MessageDigest
                .getInstance("SHA-256")
                .digest(bookId.value.toByteArray(Charsets.UTF_8))
                .take(12)
                .joinToString("") { "%02x".format(it) }
        return File(dir, "$safeKey.idx")
    }

    private suspend fun IndexedTextBookSession.navigationWindowForLine(line: Int): TextBookWindow {
        val result = restoreWindowForLine(line)
        return if (result.coversProgressionTarget(line)) result else result.copy(resolvedForLine = line)
    }

    fun requestTextWindowForLine(lineIndex: Int) {
        val textSession = activeTextSession
        val irSession = activeNativeIrSession
        if (textSession == null && irSession == null) return
        val current = _uiState.value.textWindow
        if (current?.coversProgressionTarget(lineIndex) == true) return
        windowJob?.cancel()
        pendingWindowShift = null
        windowJob =
            viewModelScope.launch {
                val window =
                    withContext(Dispatchers.IO) {
                        textSession?.navigationWindowForLine(lineIndex)
                            ?: irSession?.openWindowForLine(lineIndex)
                    } ?: return@launch
                if (irSession != null && irSession.lateFallbackReason.requiresFallback) {
                    fallbackToReadiumPreservingPosition(
                        reason = irSession.lateFallbackReason,
                        detail = irSession.lateFallbackDetail,
                    )
                    return@launch
                }
                _uiState.update { it.copy(textWindow = window, analyzedTextBook = window.analyzedBook) }
            }
    }

    fun requestTextWindowForProgression(progression: Double) {
        val textSession = activeTextSession
        val irSession = activeNativeIrSession
        if (textSession == null && irSession == null) return
        windowJob?.cancel()
        pendingWindowShift = null
        windowJob =
            viewModelScope.launch {
                val window =
                    withContext(Dispatchers.IO) {
                        if (textSession != null && textSession.index.totalLines > 1) {
                            val line = textLineForProgression(progression, textSession.index.totalLines)
                            textSession.navigationWindowForLine(line)
                        } else {
                            textSession?.openWindowForProgression(progression)
                                ?: irSession?.openWindowForProgression(progression)
                        }
                    } ?: return@launch
                if (irSession != null && irSession.lateFallbackReason.requiresFallback) {
                    fallbackToReadiumPreservingPosition(
                        reason = irSession.lateFallbackReason,
                        detail = irSession.lateFallbackDetail,
                        targetProgressionOverride = progression,
                    )
                    return@launch
                }
                _uiState.update { it.copy(textWindow = window, analyzedTextBook = window.analyzedBook) }
            }
    }

    fun requestTextWindowShift(
        direction: Int,
        anchorLine: Int,
    ) {
        val textSession = activeTextSession
        val irSession = activeNativeIrSession
        if (textSession == null && irSession == null) return
        val current = _uiState.value.textWindow ?: return
        if (direction > 0 && !current.hasMoreAfter) return
        if (direction < 0 && !current.hasMoreBefore) return
        if (windowJob?.isActive == true) {
            // Coalesce instead of dropping so a compensating shift emitted while the previous
            // shift is finishing (e.g. across tiny front-matter chapters) is never lost.
            pendingWindowShift = direction to anchorLine
            return
        }
        pendingWindowShift = null
        windowJob =
            viewModelScope.launch {
                try {
                    val shifted =
                        withContext(Dispatchers.IO) {
                            textSession?.shiftWindow(current, direction, anchorLine)
                                ?: irSession?.shiftWindow(current, direction, anchorLine)
                        } ?: return@launch
                    if (irSession != null && irSession.lateFallbackReason.requiresFallback) {
                        pendingWindowShift = null
                        fallbackToReadiumPreservingPosition(
                            reason = irSession.lateFallbackReason,
                            detail = irSession.lateFallbackDetail,
                        )
                        return@launch
                    }
                    if (shifted.startChunk != current.startChunk || shifted.endChunkInclusive != current.endChunkInclusive) {
                        _uiState.update { it.copy(textWindow = shifted, analyzedTextBook = shifted.analyzedBook) }
                    }
                } finally {
                    val queued = pendingWindowShift
                    pendingWindowShift = null
                    if (queued != null && currentCoroutineContext().isActive) {
                        val (qDir, qAnchor) = queued
                        val latest = _uiState.value.textWindow
                        if (latest != null &&
                            ((qDir > 0 && latest.hasMoreAfter) || (qDir < 0 && latest.hasMoreBefore)) &&
                            (
                                latest.startChunk != current.startChunk || latest.endChunkInclusive != current.endChunkInclusive ||
                                    qDir != direction
                            )
                        ) {
                            viewModelScope.launch { requestTextWindowShift(qDir, qAnchor) }
                        }
                    }
                }
            }
    }

    private suspend fun fallbackToReadiumPreservingPosition(
        reason: IrFallbackReason,
        detail: String?,
        targetProgressionOverride: Double? = null,
    ) {
        if (_uiState.value.activeRenderEngineMode != BookRenderEngineMode.AUTO) return
        val book = _uiState.value.book ?: return
        if (book.format == BookFormat.MARKDOWN || book.format == BookFormat.TXT) return
        val preservedProgression = (targetProgressionOverride ?: _uiState.value.currentProgression).coerceIn(0.0, 1.0)
        val currentLoc = _uiState.value.currentLocator
        val irSession = activeNativeIrSession
        val restoredLocator =
            if (currentLoc != null && currentLoc.href.startsWith(LINE_HREF_PREFIX) && irSession != null) {
                val lineIdx = currentLoc.href.removePrefix(LINE_HREF_PREFIX).toIntOrNull()
                if (lineIdx != null) {
                    val chIdx = irSession.findChapterForLine(lineIdx)
                    val chRef = irSession.manifest.chapters.getOrNull(chIdx)
                    if (chRef != null && chRef.href.isNotBlank()) {
                        val startLine = irSession.chapterStartLine(chIdx)
                        val endLine = irSession.chapterEndLineExclusive(chIdx)
                        val span = (endLine - startLine).coerceAtLeast(1)
                        val chapterProg = ((lineIdx - startLine).toDouble() / span.toDouble()).coerceIn(0.0, 1.0)
                        LocatorData(
                            href = chRef.href,
                            type = book.format.mimeType,
                            title = chRef.title.ifBlank { currentLoc.title },
                            progression = chapterProg,
                            totalProgression = preservedProgression,
                            highlightText = currentLoc.highlightText,
                            textBefore = currentLoc.textBefore,
                            textAfter = currentLoc.textAfter,
                            chapterIndex = currentLoc.chapterIndex ?: chIdx,
                            blockId = currentLoc.blockId,
                            blockIndex = currentLoc.blockIndex,
                            utf16Offset = currentLoc.utf16Offset,
                            anchorVersion = currentLoc.anchorVersion,
                        )
                    } else {
                        null
                    }
                } else {
                    null
                }
            } else {
                currentLoc?.takeUnless { it.href.startsWith(LINE_HREF_PREFIX) }
            }
        embeddedFontsJob?.cancel()
        stopBackgroundPaginator()
        activeNativeIrSession?.close()
        activeNativeIrSession = null
        _uiState.update {
            it.copy(
                analyzedTextBook = null,
                textWindow = null,
                irEmbeddedFonts = emptyMap(),
            )
        }
        publicationSession
            .openBook(book)
            .onSuccess { opened ->
                _openedPublication.value = opened
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isUsingNativeIrEngine = false,
                        rustRenderBookHandle = 0L,
                        rustRenderChapterCount = 0,
                        rustRenderChapterIndex = 0,
                        isFixedLayout = opened.isFixedLayout,
                        tocItems = opened.tocItems,
                        currentLocator = restoredLocator,
                        currentProgression = preservedProgression,
                        renderEngineFallbackReason = reason,
                        renderEngineFallbackDetail = detail,
                    )
                }
            }
    }

    private suspend fun readBookText(book: Book): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes =
                    readBoundedBytes(book)
                        ?: error("Original file could not be opened")
                val decoded = TextEncodingDetector.decode(bytes)
                if (decoded.isBinary) {
                    error("This file appears to be binary rather than plain text.")
                }
                decoded.text to decoded.charsetName
            }
        }

    /**
     * Converts the currently open non-UTF-8 TXT/Markdown book to a clean UTF-8 copy stored
     * inside app storage (preserving the original external file), updates the database record,
     * rebuilds its index, and reloads in place while preserving the reader's position.
     */
    fun convertCurrentBookToUtf8() {
        val currentBook = _uiState.value.book ?: return
        val context = appContext ?: return
        if (!currentBook.format.isPlainOrMarkdown || _uiState.value.isConvertingToUtf8) return

        _uiState.update { it.copy(isConvertingToUtf8 = true) }
        viewModelScope.launch {
            val outcome =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val targetDir = File(context.filesDir, "utf8_books").apply { mkdirs() }
                        val targetFile = File(targetDir, "${currentBook.id.value}.${currentBook.format.extension}")
                        val tempFile = File(targetDir, ".${currentBook.id.value}.utf8.tmp")
                        val existingLocal =
                            currentBook.localFilePath
                                ?.takeIf { it.isNotBlank() }
                                ?.let(::File)
                        val input =
                            when {
                                existingLocal != null && existingLocal.exists() -> existingLocal.inputStream()
                                else ->
                                    context.contentResolver.openInputStream(currentBook.sourceUri.toUri())
                                        ?: error("Could not open source file for conversion")
                            }
                        val conv =
                            try {
                                input.use { inp ->
                                    tempFile.outputStream().use { out ->
                                        TextEncodingConverter.convertStreamToUtf8(inp, out)
                                    }
                                }
                            } catch (err: Exception) {
                                tempFile.delete()
                                throw err
                            }
                        if (targetFile.exists() && !targetFile.delete()) {
                            tempFile.copyTo(targetFile, overwrite = true)
                            tempFile.delete()
                        } else if (!tempFile.renameTo(targetFile)) {
                            tempFile.copyTo(targetFile, overwrite = true)
                            tempFile.delete()
                        }
                        runCatching { indexCacheFileFor(currentBook.id)?.delete() }
                        targetFile to conv
                    }
                }

            outcome
                .onSuccess { (targetFile, conv) ->
                    bookRepository.updateDownloadState(
                        bookId = currentBook.id,
                        state = DownloadState.LOCAL,
                        progress = 1f,
                        localFilePath = targetFile.absolutePath,
                        fileSizeBytes = conv.bytesWritten,
                    )
                    val updatedBook =
                        currentBook.copy(
                            localFilePath = targetFile.absolutePath,
                            fileSizeBytes = conv.bytesWritten,
                        )
                    val savedProgress = readProgress(currentBook.id)
                    val restoredLocator = savedProgress?.locatorJson?.let(LocatorCodec::decode)
                    openPlainOrMarkdownBook(updatedBook, savedProgress, restoredLocator)
                    val suffix =
                        if (conv.replacementCount > 0) {
                            " (${conv.replacementCount} invalid byte(s) replaced)"
                        } else {
                            ""
                        }
                    _uiState.update {
                        it.copy(
                            isConvertingToUtf8 = false,
                            detectedTextCharset = Charsets.UTF_8.name(),
                            statusMessage = "Converted to UTF-8$suffix",
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isConvertingToUtf8 = false,
                            statusMessage = err.message ?: "Failed to convert novel to UTF-8",
                        )
                    }
                }
        }
    }

    private suspend fun readBoundedBytes(book: Book): ByteArray? {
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
                currentCoroutineContext().ensureActive()
                val toRead = minOf(buf.size, MAX_TEXT_FILE_BYTES - total)
                val read = input.read(buf, 0, toRead)
                if (read < 0) break
                out.write(buf, 0, read)
                total += read
            }
            currentCoroutineContext().ensureActive()
            if (total == MAX_TEXT_FILE_BYTES && input.read() != -1) {
                throw java.io.IOException(appContext?.getString(com.linleon.reader.core.ui.R.string.reader_text_too_large))
            }
            out.toByteArray()
        }
    }

    // Only persistence survives Back. A reopened reader waits for the write, never the old index build.
    private fun launchHeadingChange(
        save: suspend () -> HeadingRuleConfig?,
        rebuild: suspend (HeadingRuleConfig) -> Unit,
    ) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val config = orderedBookWrite(pendingHeadingWrites, save) ?: return@launch
            currentCoroutineContext().ensureActive()
            headingChangeMutex.withLock { rebuild(config) }
        }
    }

    fun applyHeadingRuleConfig(config: HeadingRuleConfig) {
        val state = _uiState.value
        val book = state.book ?: return
        if (!book.format.isPlainOrMarkdown) return
        val llmCandidates = state.llmSuggestionResult?.suggestedHeadings.orEmpty()
        launchHeadingChange(
            save = {
                textStructureRepository?.saveRuleConfig(config, initialConfig = state.headingRuleConfig)
                textStructureRepository?.getRuleConfig(book.id) ?: config
            },
        ) { updatedConfig ->
            if (activeTextSession != null) {
                rebuildIndexedTxtHeadings(book, updatedConfig, "Updated chapters")
                return@launchHeadingChange
            }
            val analyzed =
                withContext(Dispatchers.Default) {
                    TextBookAnalyzer.analyze(
                        rawText = state.rawText,
                        format = book.format,
                        fallbackFileName = book.title,
                        config = updatedConfig,
                        llmAcceptedHeadings = llmCandidates,
                    )
                }
            _uiState.update {
                it.copy(
                    headingRuleConfig = updatedConfig,
                    analyzedTextBook = analyzed,
                    tocItems = analyzed.tocItems,
                    showHeadingRulesSheet = false,
                    showNoChaptersPrompt = false,
                    showChaptersFixBanner = false,
                    statusMessage = "Updated chapters (${analyzed.headings.size} found)",
                )
            }
        }
    }

    fun undoHeadingRuleConfig() {
        val state = _uiState.value
        val book = state.book ?: return
        val repo = textStructureRepository ?: return
        launchHeadingChange(save = { repo.undoLastRuleConfig(book.id) }) { restored ->
            if (activeTextSession != null) {
                rebuildIndexedTxtHeadings(book, restored, "Restored previous heading rule")
                return@launchHeadingChange
            }
            val analyzed =
                withContext(Dispatchers.Default) {
                    TextBookAnalyzer.analyze(
                        rawText = state.rawText,
                        format = book.format,
                        fallbackFileName = book.title,
                        config = restored,
                    )
                }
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

    private suspend fun rebuildIndexedTxtHeadings(
        book: Book,
        config: HeadingRuleConfig,
        prefixMessage: String?,
        closeSheet: Boolean = true,
        clearFixBanner: Boolean = true,
    ) {
        fun currentLine(): Int {
            val state = _uiState.value
            return state.currentLocator?.href?.let(::parseLineIndex) ?: state.textWindow?.startLineIndex ?: 0
        }

        val forcedCharset = _uiState.value.settings.txtCharsetOverrideFor(book.id.value)
        val newSession =
            loadIndexedSource(book) { source ->
                val index =
                    TextBookIndexer.loadOrBuildIndex(
                        source = source,
                        cacheFile = indexCacheFileFor(book.id),
                        fallbackFileName = book.title,
                        config = config,
                        forcedCharsetName = forcedCharset,
                    )
                IndexedTextBookSession(source = source, index = index, format = book.format)
            }?.getOrNull() ?: return
        // The reader may have moved while indexing or loading a distant window.
        val newWindow =
            try {
                var line = currentLine()
                var window = withContext(Dispatchers.IO) { newSession.restoreWindowForLine(line) }
                while (line != currentLine() && !window.coversProgressionTarget(currentLine())) {
                    line = currentLine()
                    window = withContext(Dispatchers.IO) { newSession.restoreWindowForLine(line) }
                }
                window
            } catch (error: Exception) {
                newSession.close()
                currentCoroutineContext().ensureActive()
                return
            }
        windowJob?.cancel()
        activeTextSession?.close()
        activeTextSession = newSession
        val previous = _uiState.value.currentLocator
        val locator = newSession.resolveTextLocator(newWindow, previous, currentLine())
        if (locator !== previous) {
            scheduleProgressSave(locator)
        }
        _uiState.update {
            it.copy(
                currentLocator = locator,
                currentProgression = if (locator === it.currentLocator) it.currentProgression else locator?.progression ?: 0.0,
                headingRuleConfig = config,
                textWindow = newWindow,
                analyzedTextBook = newWindow.analyzedBook,
                detectedTextCharset = newSession.index.charsetName,
                tocItems = newSession.index.toTocItems(currentTxtTocOverrides(book.id.value)),
                txtTocHealthReport = null,
                showHeadingRulesSheet = if (closeSheet) false else it.showHeadingRulesSheet,
                showNoChaptersPrompt = false,
                showChaptersFixBanner = if (clearFixBanner) false else it.showChaptersFixBanner,
                statusMessage =
                    if (prefixMessage != null) {
                        "$prefixMessage (${newSession.index.headings.size} found)"
                    } else {
                        it.statusMessage
                    },
            )
        }
    }

    fun applySuggestedTitle(suggestedTitle: String) {
        val book = _uiState.value.book ?: return
        viewModelScope.launch {
            bookRepository.updateMetadataOverride(
                bookId = book.id,
                override = BookMetadataOverride(title = suggestedTitle, author = book.authorOverride),
            )
            _uiState.update {
                it.copy(
                    book = book.copy(titleOverride = suggestedTitle),
                    aiTitleSuggestion = null,
                    statusMessage = "Updated library title",
                )
            }
        }
    }

    private fun launchAutoAiPatternExtraction(
        book: Book,
        baseConfig: HeadingRuleConfig,
    ) {
        val advisor = localLlmAdvisor ?: return
        viewModelScope.launch {
            val status = advisor.availability()
            if (!status.isAvailable) return@launch
            val sample = ensureIndexedSampleLoaded().take(baseConfig.aiSampleChars.coerceAtLeast(1_000))
            if (sample.isBlank()) return@launch
            val result = advisor.suggestPattern(book.effectiveTitle, sample)
            val pattern = result.pattern?.trim().orEmpty()
            if (!result.available || pattern.isBlank()) return@launch
            if (_uiState.value.book?.id != book.id) return@launch
            if (_uiState.value.headingRuleConfig != baseConfig) return@launch
            val candidateConfig =
                baseConfig.copy(
                    detectionMode = HeadingDetectionMode.AUTO,
                    detectChaptersEnabled = true,
                    customRegex = pattern,
                )
            val preview =
                withContext(Dispatchers.Default) {
                    TextBookAnalyzer.preview(sample, book.format, book.title, candidateConfig)
                }
            if (!preview.isValid || preview.headings.isEmpty()) return@launch
            if (activeTextSession != null) {
                headingChangeMutex.withLock {
                    if (_uiState.value.book?.id != book.id || _uiState.value.headingRuleConfig != baseConfig) {
                        return@withLock
                    }
                    rebuildIndexedTxtHeadings(
                        book = book,
                        config = candidateConfig,
                        prefixMessage = null,
                        closeSheet = false,
                        clearFixBanner = false,
                    )
                    _uiState.update { it.copy(aiPatternStatus = result.statusMessage) }
                }
            } else {
                val raw = _uiState.value.rawText
                if (raw.isBlank()) return@launch
                val analyzed =
                    withContext(Dispatchers.Default) {
                        TextBookAnalyzer.analyze(
                            rawText = raw,
                            format = book.format,
                            fallbackFileName = book.title,
                            config = candidateConfig,
                        )
                    }
                if (_uiState.value.book?.id != book.id) return@launch
                _uiState.update {
                    it.copy(
                        headingRuleConfig = candidateConfig,
                        analyzedTextBook = analyzed,
                        tocItems = analyzed.tocItems,
                        aiPatternStatus = result.statusMessage,
                    )
                }
            }
        }
    }

    fun runAiPatternDiscovery(
        config: HeadingRuleConfig,
        onResult: (String?) -> Unit,
    ) {
        val state = _uiState.value
        val book = state.book ?: return
        val advisor = localLlmAdvisor
        if (advisor == null) {
            _uiState.update { it.copy(aiPatternStatus = "No local AI model installed. Using heuristics.") }
            onResult(null)
            return
        }
        viewModelScope.launch {
            val fullSample = ensureIndexedSampleLoaded()
            val sample = fullSample.take(config.aiSampleChars.coerceAtLeast(1_000))
            val result = advisor.suggestPattern(book.title, sample)
            _uiState.update { it.copy(aiPatternStatus = result.statusMessage) }
            onResult(result.pattern)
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
                            statusMessage = "No compatible local AI model installed. Using offline pattern detection.",
                        ),
                )
            }
            return
        }
        viewModelScope.launch {
            val fullSample = ensureIndexedSampleLoaded()
            val existing =
                TextBookAnalyzer
                    .preview(fullSample, book.format, book.title, config)
                    .headings
            val result = advisor.suggestStructure(book.title, fullSample.take(LLM_SAMPLE_LIMIT), existing)
            _uiState.update { it.copy(llmSuggestionResult = result) }
        }
    }

    private fun currentTxtTocOverrides(bookId: String): TxtTocOverrides =
        TxtTocOverrides.fromJsonString(_uiState.value.settings.txtTocOverrides[bookId])

    private fun persistTxtTocOverrides(
        bookId: String,
        overrides: TxtTocOverrides,
    ) {
        updateSettings { current ->
            val updatedMap =
                if (overrides.isEmpty) {
                    current.txtTocOverrides - bookId
                } else {
                    current.txtTocOverrides + (bookId to overrides.toJsonString())
                }
            current.copy(txtTocOverrides = updatedMap)
        }
        val session = activeTextSession
        val updatedToc =
            if (session != null) {
                session.index.toTocItems(overrides)
            } else {
                val rawHeadings =
                    _uiState.value.analyzedTextBook?.headings.orEmpty().map {
                        com.linleon.reader.model.TextHeading(
                            lineIndex = it.lineIndex,
                            title = it.text,
                            level = it.level,
                            progression = 0.0,
                        )
                    }
                applyTxtTocOverrides(rawHeadings, overrides).map {
                    TocItem(href = "$LINE_HREF_PREFIX${it.lineIndex}", title = it.title, level = (it.level - 1).coerceAtLeast(0))
                }
            }
        _uiState.update { state ->
            val updatedReport =
                if (state.txtTocHealthReport != null && session != null) {
                    TxtTocHealthChecker.analyze(session.index.effectiveHeadings(overrides), session.index.totalLines)
                } else {
                    state.txtTocHealthReport
                }
            state.copy(tocItems = updatedToc, txtTocHealthReport = updatedReport)
        }
    }

    fun renameTxtHeading(
        lineIndex: Int,
        newTitle: String,
    ) {
        val book = _uiState.value.book ?: return
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val next = currentTxtTocOverrides(book.id.value).rename(lineIndex, clean)
        persistTxtTocOverrides(book.id.value, next)
        _uiState.update { it.copy(statusMessage = "Renamed chapter heading") }
    }

    fun deleteTxtHeading(lineIndex: Int) {
        val book = _uiState.value.book ?: return
        val next = currentTxtTocOverrides(book.id.value).delete(lineIndex)
        persistTxtTocOverrides(book.id.value, next)
        _uiState.update { it.copy(statusMessage = "Removed chapter heading") }
    }

    fun mergeTxtHeadingWithPrevious(lineIndex: Int) {
        val book = _uiState.value.book ?: return
        val next = currentTxtTocOverrides(book.id.value).mergeIntoPrevious(lineIndex)
        persistTxtTocOverrides(book.id.value, next)
        _uiState.update { it.copy(statusMessage = "Merged chapter with previous") }
    }

    fun markLineAsTxtChapter(
        lineIndex: Int,
        title: String,
    ) {
        val book = _uiState.value.book ?: return
        val clean = title.trim().take(120)
        if (clean.isEmpty()) return
        val next = currentTxtTocOverrides(book.id.value).add(lineIndex, clean)
        persistTxtTocOverrides(book.id.value, next)
        _uiState.update { it.copy(statusMessage = "Marked line as chapter") }
    }

    fun loadTxtEncodingCandidates() {
        val session = activeTextSession ?: return
        viewModelScope.launch {
            val candidates =
                withContext(Dispatchers.IO) {
                    val sample = session.readRawSample(maxBytes = 64 * 1024)
                    val hasMore = session.hasMoreBytesAfterSample(maxBytes = 64 * 1024)
                    TextEncodingDetector.rankCharsets(sample, hasMoreBytes = hasMore, previewChars = 64)
                }
            _uiState.update { it.copy(txtEncodingCandidates = candidates) }
        }
    }

    fun applyTxtCharsetOverride(charsetName: String?) {
        val book = _uiState.value.book ?: return
        val config = _uiState.value.headingRuleConfig ?: return
        updateSettings { it.withTxtCharsetOverride(book.id.value, charsetName) }
        viewModelScope.launch {
            headingChangeMutex.withLock {
                rebuildIndexedTxtHeadings(
                    book = book,
                    config = config,
                    prefixMessage =
                        if (charsetName.isNullOrBlank()) {
                            "Using auto encoding"
                        } else {
                            "Switched encoding to $charsetName"
                        },
                    closeSheet = false,
                    clearFixBanner = false,
                )
            }
        }
    }

    fun checkTxtTocHealth() {
        val book = _uiState.value.book ?: return
        val session = activeTextSession ?: return
        val overrides = currentTxtTocOverrides(book.id.value)
        val report = TxtTocHealthChecker.analyze(session.index.effectiveHeadings(overrides), session.index.totalLines)
        _uiState.update { it.copy(txtTocHealthReport = report) }
    }

    fun dismissTxtTocHealthReport() {
        val bookId =
            _uiState.value.book
                ?.id
                ?.value
        if (!bookId.isNullOrBlank()) {
            val current = currentTxtTocOverrides(bookId)
            if (!current.hideHealthWarnings) {
                viewModelScope.launch {
                    persistTxtTocOverrides(bookId, current.copy(hideHealthWarnings = true))
                }
            }
        }
        _uiState.update { it.copy(txtTocHealthReport = null) }
    }

    fun findMissingTxtChaptersWithAi() {
        val state = _uiState.value
        val book = state.book ?: return
        val session = activeTextSession ?: return
        val advisor = localLlmAdvisor
        if (advisor == null) {
            _uiState.update { it.copy(statusMessage = "No local AI model installed.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningMissingChapters = true) }
            try {
                val availability = advisor.availability()
                if (!availability.isAvailable) {
                    _uiState.update {
                        it.copy(
                            isScanningMissingChapters = false,
                            statusMessage = availability.detail.ifBlank { "Local AI model not ready." },
                        )
                    }
                    return@launch
                }
                var overrides = currentTxtTocOverrides(book.id.value)
                val effective = session.index.effectiveHeadings(overrides)
                val report = TxtTocHealthChecker.analyze(effective, session.index.totalLines)
                val missingGaps = report.issues.filter { it.kind == TocIssueKind.MISSING_RANGE }.take(6)
                var addedCount = 0
                for (gap in missingGaps) {
                    val existingInGap =
                        effective
                            .filter { it.lineIndex in gap.startLine..gap.endLine }
                            .map {
                                com.linleon.reader.model.DetectedHeading(
                                    lineIndex = it.lineIndex,
                                    level = it.level,
                                    text = it.title,
                                )
                            }
                    val snippet =
                        withContext(Dispatchers.IO) {
                            session.readLineRange(gap.startLine, gap.endLine, maxChars = LLM_SAMPLE_LIMIT)
                        }
                    if (snippet.isBlank()) continue
                    val result = advisor.suggestStructure(book.effectiveTitle, snippet, existingInGap)
                    for (candidate in result.suggestedHeadings) {
                        if (candidate.lineIndex in (gap.startLine + 1) until gap.endLine && candidate.text.isNotBlank()) {
                            val clean = candidate.text.trim().take(120)
                            if (clean.isNotEmpty() && candidate.lineIndex !in overrides.addedHeadings) {
                                overrides = overrides.add(candidate.lineIndex, clean)
                                addedCount++
                            }
                        }
                    }
                }
                if (addedCount > 0) {
                    persistTxtTocOverrides(book.id.value, overrides)
                    _uiState.update {
                        it.copy(
                            isScanningMissingChapters = false,
                            statusMessage = "AI added $addedCount missing chapter(s)",
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isScanningMissingChapters = false,
                            txtTocHealthReport = report,
                            statusMessage =
                                if (missingGaps.isEmpty()) {
                                    "No missing chapter gaps found"
                                } else {
                                    "AI did not find additional headings in checked gaps"
                                },
                        )
                    }
                }
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                _uiState.update {
                    it.copy(
                        isScanningMissingChapters = false,
                        statusMessage = error.message ?: "AI chapter scan failed",
                    )
                }
            }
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

    fun setKeepScreenOnMinutes(minutes: Int) {
        val clampedMinutes = minutes.coerceIn(1, MAX_KEEP_AWAKE_MINUTES)
        val seconds = clampedMinutes * SECONDS_PER_MINUTE
        _uiState.update {
            it.copy(
                keepScreenOnRemainingSeconds = seconds,
                statusMessage = "Keeping screen on for ${formatCountdown(seconds)}",
            )
        }
        startKeepAwakeLoopIfNeeded()
    }

    fun cancelKeepScreenOn(silent: Boolean = false) {
        val hadTimer = _uiState.value.keepScreenOnRemainingSeconds > 0
        keepAwakeJob?.cancel()
        keepAwakeJob = null
        _uiState.update {
            it.copy(
                keepScreenOnRemainingSeconds = 0,
                statusMessage = if (!silent && hadTimer) "Screen timeout restored" else it.statusMessage,
            )
        }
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
        onReaderActivity()
        val progression = locator.totalProgression ?: locator.progression ?: 0.0
        recordLocatorStatsDelta(locator, progression)
        val activeGhost = _uiState.value.ghostUnbookmarked
        val shouldClearGhost =
            if (activeGhost == null) {
                false
            } else {
                val newLine = parseLineIndex(locator.href)
                val anchorLine = ghostAnchorLine
                if (newLine != null && anchorLine != null) {
                    kotlin.math.abs(newLine - anchorLine) >= GHOST_BOOKMARK_SCROLL_LINES
                } else {
                    locator.hrefWithSection() != ghostAnchor?.hrefWithSection() ||
                        kotlin.math.abs((locator.progression ?: 0.0) - (ghostAnchor?.progression ?: 0.0)) >= BOOKMARK_MATCH_TOLERANCE
                }
            }
        if (shouldClearGhost) {
            clearGhostBookmark()
        }
        _uiState.update {
            it.copy(
                currentLocator = locator,
                currentProgression = progression.coerceIn(0.0, 1.0),
                ghostUnbookmarked = if (shouldClearGhost) null else it.ghostUnbookmarked,
            )
        }
        scheduleProgressSave(locator)
    }

    private fun scheduleProgressSave(locator: LocatorData?) {
        lastFlushedLocator = null
        pendingLocator = locator
        debounceJob?.cancel()
        if (locator == null) return
        debounceJob =
            viewModelScope.launch {
                delay(debounceDelayMs)
                persistLocator(locator)
            }
    }

    /** Records user scroll/page-turn activity so idle sessions stop counting after the configured timeout. */
    fun onReaderActivity(nowEpochMs: Long = System.currentTimeMillis()) {
        val idleTimeoutMs = _uiState.value.settings.sanitizedReadingStatsIdleTimeoutMs
        val wasIdle = (nowEpochMs - lastActivityEpochMs) > idleTimeoutMs
        if (wasIdle) {
            lastTimeTickEpochMs = nowEpochMs
        }
        lastActivityEpochMs = nowEpochMs
        refreshConfiguredKeepScreenOn()
    }

    /** Tracks foreground/background state and owns the idle-aware reading timer loop. */
    fun setForegroundActive(active: Boolean) {
        if (!active && isReaderForeground) {
            flushReadingTimeNow()
            readingTimerJob?.cancel()
            readingTimerJob = null
        } else if (active && !isReaderForeground) {
            val now = System.currentTimeMillis()
            lastTimeTickEpochMs = now
            lastActivityEpochMs = now
            startReadingTimeLoop()
            refreshConfiguredKeepScreenOn()
        }
        isReaderForeground = active
    }

    private fun refreshConfiguredKeepScreenOn() {
        val settings = _uiState.value.settings
        val configuredMinutes = settings.sanitizedKeepScreenOnMinutes
        if (configuredMinutes > 0 && !settings.keepScreenOnWhileReading) {
            val seconds = configuredMinutes * SECONDS_PER_MINUTE
            if (_uiState.value.keepScreenOnRemainingSeconds < seconds) {
                _uiState.update { it.copy(keepScreenOnRemainingSeconds = seconds) }
            }
            startKeepAwakeLoopIfNeeded()
        }
    }

    private fun startReadingTimeLoop() {
        readingTimerJob?.cancel()
        readingTimerJob =
            viewModelScope.launch {
                val nowInit = System.currentTimeMillis()
                lastActivityEpochMs = nowInit
                lastTimeTickEpochMs = nowInit
                while (true) {
                    delay(READING_TICK_INTERVAL_MS)
                    flushReadingTimeNow()
                }
            }
    }

    internal fun flushReadingTimeNow(nowEpochMs: Long = System.currentTimeMillis()) {
        if (!isReaderForeground) return
        if (!_uiState.value.settings.trackReadingStats) {
            lastTimeTickEpochMs = nowEpochMs
            pendingCharsRead = 0L
            pendingLinesRead = 0L
            pendingChaptersRead = 0
            pendingPagesTurned = 0
            return
        }
        val idleTimeoutMs = _uiState.value.settings.sanitizedReadingStatsIdleTimeoutMs
        val idleMs = nowEpochMs - lastActivityEpochMs
        if (idleMs > idleTimeoutMs) {
            // Do not count time after the configured idle timeout without scroll or page-turn activity.
            lastTimeTickEpochMs = nowEpochMs
            return
        }
        val elapsedMs = (nowEpochMs - lastTimeTickEpochMs).coerceIn(0L, idleTimeoutMs)
        val deltaSeconds = elapsedMs / ONE_SECOND_MS
        if (deltaSeconds <= 0L) return
        lastTimeTickEpochMs = nowEpochMs
        val charsDelta = pendingCharsRead
        val linesDelta = pendingLinesRead
        val chaptersDelta = pendingChaptersRead
        val pagesDelta = pendingPagesTurned
        pendingCharsRead = 0L
        pendingLinesRead = 0L
        pendingChaptersRead = 0
        pendingPagesTurned = 0
        val cal =
            java.util.Calendar
                .getInstance()
                .apply { timeInMillis = nowEpochMs }
        val offsetMs = cal.timeZone.getOffset(nowEpochMs)
        val epochDay = (nowEpochMs + offsetMs) / 86_400_000L
        val timeOfDay =
            com.linleon.reader.model.ReadingTimeOfDay.fromHour(
                cal.get(java.util.Calendar.HOUR_OF_DAY),
            )
        viewModelScope.launch {
            bookRepository.addReadingTime(bookId, deltaSeconds)
            readingStatsRepository.recordDelta(
                dateEpochDay = epochDay,
                bookId = bookId,
                deltaSeconds = deltaSeconds,
                deltaChars = charsDelta,
                deltaLines = linesDelta,
                deltaChapters = chaptersDelta,
                deltaPages = pagesDelta,
                timeOfDay = timeOfDay,
                updatedAtEpochMs = nowEpochMs,
            )
        }
    }

    private fun recordLocatorStatsDelta(
        locator: LocatorData,
        progression: Double,
    ) {
        if (!_uiState.value.settings.trackReadingStats) {
            parseLineIndex(locator.href)?.let { lastStatsLine = it }
            locator.title
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { lastStatsChapter = it }
            lastStatsProgression = progression
            return
        }
        val newLine = parseLineIndex(locator.href)
        val prevLine = lastStatsLine
        val prevProg = lastStatsProgression
        val newChapter = locator.title?.trim()?.takeIf { it.isNotEmpty() }
        val prevChapter = lastStatsChapter
        if (newChapter != null && prevChapter != null && newChapter != prevChapter && prevProg != null && progression > prevProg) {
            pendingChaptersRead += 1
        }
        if (newLine != null) {
            if (prevLine != null) {
                val deltaLines = newLine - prevLine
                if (deltaLines in 1..120) {
                    pendingLinesRead += deltaLines.toLong()
                    pendingPagesTurned += 1
                    val window = _uiState.value.textWindow
                    val measuredChars =
                        window
                            ?.analyzedBook
                            ?.blocks
                            ?.asSequence()
                            ?.filter { it.lineIndex in prevLine until newLine }
                            ?.sumOf { block ->
                                when (block) {
                                    is com.linleon.reader.model.TextBlock.Paragraph -> block.text.length.toLong()
                                    is com.linleon.reader.model.TextBlock.Heading -> block.text.length.toLong()
                                    is com.linleon.reader.model.TextBlock.ListItem -> block.text.length.toLong()
                                    is com.linleon.reader.model.TextBlock.BlockQuote -> block.text.length.toLong()
                                    else -> 0L
                                }
                            } ?: 0L
                    pendingCharsRead += if (measuredChars > 0L) measuredChars else deltaLines * 36L
                }
            }
            lastStatsLine = newLine
        } else if (prevProg != null) {
            val deltaProg = progression - prevProg
            if (deltaProg in 0.0002..0.05) {
                pendingPagesTurned += 1
                val estBookChars =
                    (_uiState.value.book?.fileSizeBytes ?: 0L)
                        .let { bytes -> if (bytes > 0L) (bytes * 0.35).toLong().coerceIn(5_000L, 4_000_000L) else 180_000L }
                val estChars = (estBookChars * deltaProg).toLong().coerceIn(120L, 4_500L)
                pendingCharsRead += estChars
                pendingLinesRead += (estChars / 36L).coerceAtLeast(1L)
            }
        }
        if (newChapter != null) lastStatsChapter = newChapter
        lastStatsProgression = progression
    }

    /** Flushes the latest pending reading position immediately (called on onPause / close). */
    fun flushProgressNow() {
        flushReadingTimeNow()
        debounceJob?.cancel()
        val locator = pendingLocator ?: _uiState.value.currentLocator ?: return
        if (locator == lastFlushedLocator) return
        lastFlushedLocator = locator
        // Back can clear the ViewModel before dispatch or while Room is suspended.
        enqueueBookWrite(pendingFlushes) { persistLocator(locator) }
    }

    private fun enqueueBookWrite(
        pending: ConcurrentHashMap<BookId, CompletableDeferred<Unit>>,
        write: suspend () -> Unit,
    ) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            orderedBookWrite(pending, write)
        }
    }

    private suspend fun <T> orderedBookWrite(
        pending: ConcurrentHashMap<BookId, CompletableDeferred<Unit>>,
        write: suspend () -> T,
    ): T =
        withContext(NonCancellable) {
            val completed = CompletableDeferred<Unit>()
            val previous = pending.put(bookId, completed)
            try {
                previous?.await()
                write()
            } finally {
                pending.remove(bookId, completed)
                completed.complete(Unit)
            }
        }

    private suspend fun persistLocator(locator: LocatorData) {
        // A suspended pause save must finish before a subsequent close save.
        progressWriteMutex.withLock {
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
    }

    fun toggleOverlay() {
        _uiState.update {
            if (it.focusModeEnabled) {
                it
            } else {
                it.copy(showOverlay = !it.showOverlay)
            }
        }
    }

    fun setFocusMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                focusModeEnabled = enabled,
                showOverlay = false,
                showSettingsSheet = false,
                showTocSheet = false,
                showHeadingRulesSheet = false,
                showNoChaptersPrompt = false,
                statusMessage =
                    if (enabled) {
                        "Focus mode on · Two-finger double-tap or Back to exit"
                    } else {
                        "Focus mode off"
                    },
            )
        }
    }

    fun setTocSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showTocSheet = visible, showOverlay = if (visible) false else it.showOverlay) }
    }

    fun setSettingsSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showSettingsSheet = visible, showOverlay = if (visible) false else it.showOverlay) }
    }

    fun setHeadingRulesSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showHeadingRulesSheet = visible, showOverlay = if (visible) false else it.showOverlay) }
        if (visible) {
            viewModelScope.launch {
                val sample = ensureIndexedSampleLoaded()
                val status = localLlmAdvisor?.availability()
                _uiState.update { it.copy(aiAvailability = status, aiTitleSuggestion = null) }
                val book = _uiState.value.book
                if (status?.isAvailable == true && book != null) {
                    val titleResult = localLlmAdvisor?.suggestBookTitle(book.effectiveTitle, sample)
                    if (titleResult?.shouldChange == true && !titleResult.suggestedTitle.isNullOrBlank()) {
                        _uiState.update { it.copy(aiTitleSuggestion = titleResult.suggestedTitle) }
                    }
                }
            }
        }
    }

    fun openHeadingRulesFromNoChaptersPrompt() {
        _uiState.update { it.copy(showNoChaptersPrompt = false) }
        setHeadingRulesSheetVisible(true)
    }

    fun dismissNoChaptersPrompt() {
        val state = _uiState.value
        val book = state.book
        val config = state.headingRuleConfig
        _uiState.update { it.copy(showNoChaptersPrompt = false) }
        if (book != null && book.format.isPlainOrMarkdown && config != null) {
            launchHeadingChange(
                save = {
                    textStructureRepository?.saveRuleConfig(config, initialConfig = config)
                    config
                },
            ) {}
        }
    }

    fun confirmAutoDetectedChapters() {
        val state = _uiState.value
        val book = state.book
        val config = state.headingRuleConfig
        _uiState.update { it.copy(showChaptersFixBanner = false) }
        if (book != null && book.format.isPlainOrMarkdown && config != null) {
            launchHeadingChange(
                save = {
                    textStructureRepository?.saveRuleConfig(config, initialConfig = config)
                    config
                },
            ) {}
        }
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
        viewModelScope.launch {
            val status = localLlmAdvisor?.availability()
            if (status != null) {
                _uiState.update { it.copy(aiAvailability = status) }
            }
        }
    }

    fun dismissLookup() {
        _uiState.update { it.copy(lookupText = null) }
    }

    suspend fun translateWithLocalAi(
        text: String,
        targetLanguageName: String,
        targetLanguageCode: String,
    ): LocalAiTranslationResult {
        val advisor =
            localLlmAdvisor
                ?: return LocalAiTranslationResult(
                    success = false,
                    errorMessage = "No local AI model installed.",
                    needsSetup = true,
                )
        val result = advisor.translateText(text, targetLanguageName, targetLanguageCode)
        val refreshed = advisor.availability()
        _uiState.update { it.copy(aiAvailability = refreshed) }
        return result
    }

    fun setZoomedImageUrl(url: String?) {
        _uiState.update { it.copy(zoomedImageUrl = url) }
    }

    fun onVisibleTextPageRangeChanged(range: TextPageRange?) {
        _uiState.update { cur ->
            if (cur.visibleTextPageRange == range) cur else cur.copy(visibleTextPageRange = range)
        }
    }

    fun updateBackgroundPaginationGeometry(geometry: PaginationGeometry) {
        val prev = latestPaginationGeometry
        latestPaginationGeometry = geometry
        if (prev == geometry && chapterPaginator != null) return
        activeNativeIrSession?.let {
            syncBackgroundPaginator(it)
            return
        }
        activeTextSession?.let {
            syncBackgroundPaginatorForText(it)
        }
    }

    fun setBackgroundPaginationYield(yielding: Boolean) {
        paginationYieldFlag.set(yielding)
    }

    private fun stopBackgroundPaginator() {
        pageIndexCollectJob?.cancel()
        pageIndexCollectJob = null
        pageIndexRunningJob?.cancel()
        pageIndexRunningJob = null
        pageIndexLiveJob?.cancel()
        pageIndexLiveJob = null
        chapterPaginator?.close()
        chapterPaginator = null
        latestPaginationLayoutKey = null
        latestBackgroundMaxHeightPx = null
        latestBackgroundMeasurerConfig = null
        activeNativeIrSession?.releasePaginationHandle()
    }

    private fun syncBackgroundPaginator(session: NativeBookIrSession) {
        syncBackgroundPaginatorCore(
            totalChapters = session.chapterCount,
            loadUnitBlocks = { chIdx ->
                val currentSession = activeNativeIrSession ?: return@syncBackgroundPaginatorCore null
                if (currentSession !== session) return@syncBackgroundPaginatorCore null
                currentSession.loadSingleChapterForPagination(chIdx)
            },
            onIdleOrComplete = { session.releasePaginationHandle() },
        )
    }

    private fun syncBackgroundPaginatorForText(session: IndexedTextBookSession) {
        syncBackgroundPaginatorCore(
            totalChapters = session.index.chunkCount,
            loadUnitBlocks = { chunkIdx ->
                val currentSession = activeTextSession ?: return@syncBackgroundPaginatorCore null
                if (currentSession !== session) return@syncBackgroundPaginatorCore null
                currentSession.readSingleChunkBlocks(chunkIdx)
            },
        )
    }

    private fun syncBackgroundPaginatorCore(
        totalChapters: Int,
        loadUnitBlocks: suspend (Int) -> List<TextBlock>?,
        onIdleOrComplete: (() -> Unit)? = null,
    ) {
        val geometry = latestPaginationGeometry ?: return
        val book = _uiState.value.book ?: return
        val settings = _uiState.value.settings
        if (totalChapters <= 0 || settings.readingMode != ReadingMode.PAGINATED_HORIZONTAL) {
            stopBackgroundPaginator()
            _uiState.update { it.copy(pageIndexState = null) }
            return
        }
        val revision =
            buildString {
                append(book.id.value)
                append(':')
                append(book.checksumSha256 ?: book.fileSizeBytes)
                append(':')
                append(book.addedAtEpochMs)
            }
        val key =
            PaginationLayoutKey(
                bookRevision = revision,
                widthPx = geometry.widthPx,
                heightPx = geometry.heightPx,
                fontFamily = settings.customFontId ?: settings.fontFamily,
                fontSizeScaleX100 = kotlin.math.round(settings.sanitizedFontSizeScale * 100f).toInt(),
                fontWeight = settings.sanitizedFontWeight,
                lineHeightX100 = kotlin.math.round(settings.sanitizedLineHeight * 100f).toInt(),
                paragraphSpacingX100 = kotlin.math.round(settings.sanitizedParagraphSpacingEm * 100f).toInt(),
                letterSpacingX100 = kotlin.math.round(settings.sanitizedLetterSpacingEm * 100f).toInt(),
                headingSizeScaleX100 = kotlin.math.round(settings.sanitizedHeadingSizeScale * 100f).toInt(),
                headingBold = settings.headingBold,
                publisherStyles = settings.publisherStyles,
                densityX100 = kotlin.math.round(geometry.density * 100f).toInt(),
                fontScaleX100 = kotlin.math.round(geometry.fontScale * 100f).toInt(),
                localeTag = geometry.localeTag,
                chineseScriptMode = settings.chineseScriptMode.name,
                textAlignment = settings.textAlignment.name,
                hyphenation = settings.hyphenation,
                wrapCodeBlocks = settings.wrapCodeBlocks,
            ).toCanonicalKey()
        val metrics =
            PageMetrics(
                widthUnitsPerLine = geometry.widthUnitsPerLine,
                usableHeightPx = geometry.usableHeightPx,
                lineHeightPx = geometry.lineHeightPx,
                paragraphGapPx = geometry.paragraphGapPx,
                headingSizeScale = geometry.headingSizeScale,
                chapterTitleTopMarginLines = geometry.chapterTitleTopMarginLines,
                chapterTitleBottomMarginLines = geometry.chapterTitleBottomMarginLines,
                baseFontSizeSp = geometry.baseFontSizeSp,
                contentWidthPx = geometry.widthPx.toFloat(),
                density = geometry.density,
                respectPublisherStyles = geometry.respectPublisherStyles,
            )
        val exactMaxHeightPx =
            exactTextPageMaxHeightPx(
                usableHeightPx = geometry.usableHeightPx,
                lineHeightPx = geometry.lineHeightPx,
                density = geometry.density,
                footerVisible = settings.showFooterBar && !_uiState.value.focusModeEnabled,
            )
        latestBackgroundMetrics = metrics
        latestBackgroundMaxHeightPx = exactMaxHeightPx
        latestBackgroundMeasurerConfig =
            BackgroundMeasurerConfig(
                layoutKey = key,
                settings = settings,
                geometry = geometry,
                embeddedFonts = _uiState.value.irEmbeddedFonts,
                bookId = book.id.value,
            )
        latestPaginationLayoutKey = key
        val priorityChapter = _uiState.value.currentChapterIndex.coerceIn(0, (totalChapters - 1).coerceAtLeast(0))
        val existing = chapterPaginator
        val paginator =
            if (existing != null) {
                existing
            } else {
                // Single-threaded measurer owned exclusively by BackgroundChapterPaginator's worker
                // coroutine so there is zero TextMeasurer cache contention with foreground rendering.
                var workerMeasurerConfig: BackgroundMeasurerConfig? = null
                var workerMeasurer: ParagraphTextMeasurer? = null
                val created =
                    BackgroundChapterPaginator(
                        cache = pageIndexCache,
                        paginateChapter = { chIdx, onChapterProgress ->
                            val activeMetrics = latestBackgroundMetrics ?: return@BackgroundChapterPaginator null
                            val activeMaxHeightPx = latestBackgroundMaxHeightPx ?: activeMetrics.usableHeightPx
                            val measurerCfg = latestBackgroundMeasurerConfig
                            if (measurerCfg != null && measurerCfg != workerMeasurerConfig) {
                                workerMeasurer = runCatching { buildBackgroundParagraphMeasurer(measurerCfg) }.getOrNull()
                                workerMeasurerConfig = measurerCfg
                            }
                            val blocks = loadUnitBlocks(chIdx) ?: return@BackgroundChapterPaginator null
                            paginateChapterForIndex(
                                chapterIndex = chIdx,
                                blocks = blocks,
                                metrics = activeMetrics,
                                onProgress = onChapterProgress,
                                paragraphMeasurer = workerMeasurer,
                                maxHeightPx = activeMaxHeightPx,
                            )
                        },
                        isYieldRequested = { paginationYieldFlag.get() },
                        onLog = { msg -> android.util.Log.i("BgPagination", msg) },
                        onIdleOrComplete = onIdleOrComplete,
                    )
                chapterPaginator = created
                pageIndexCollectJob?.cancel()
                pageIndexCollectJob =
                    viewModelScope.launch {
                        created.state.collect { idxState ->
                            if (chapterPaginator === created) {
                                _uiState.update { cur ->
                                    if (cur.pageIndexState == idxState) cur else cur.copy(pageIndexState = idxState)
                                }
                            }
                        }
                    }
                pageIndexRunningJob?.cancel()
                pageIndexRunningJob =
                    viewModelScope.launch {
                        created.isRunning.collect { running ->
                            if (chapterPaginator === created) {
                                _uiState.update { cur ->
                                    if (cur.isBackgroundPaginationRunning == running) {
                                        cur
                                    } else {
                                        cur.copy(isBackgroundPaginationRunning = running)
                                    }
                                }
                            }
                        }
                    }
                pageIndexLiveJob?.cancel()
                pageIndexLiveJob =
                    viewModelScope.launch {
                        created.liveProgress.collect { live ->
                            if (chapterPaginator === created) {
                                _uiState.update { cur ->
                                    if (cur.paginationLiveProgress == live) {
                                        cur
                                    } else {
                                        cur.copy(paginationLiveProgress = live)
                                    }
                                }
                            }
                        }
                    }
                created
            }
        paginator.configure(key, totalChapters, priorityChapter)
    }

    fun onForegroundPagesReady(
        windowStartLine: Int,
        windowEndLineExclusive: Int,
        pageStarts: List<Pair<Int, Int>>,
    ) {
        val paginator = chapterPaginator ?: return
        val layoutKey = latestPaginationLayoutKey ?: return
        val irSession = activeNativeIrSession
        val txtSession = activeTextSession
        val summaries =
            when {
                irSession != null ->
                    extractForegroundChapterSummaries(
                        windowStartLine = windowStartLine,
                        windowEndLineExclusive = windowEndLineExclusive,
                        pageStarts = pageStarts,
                        totalChapters = irSession.chapterCount,
                        totalLines = irSession.totalVirtualLines,
                        chapterStartLine = irSession::chapterStartLine,
                    )
                txtSession != null ->
                    extractForegroundChapterSummaries(
                        windowStartLine = windowStartLine,
                        windowEndLineExclusive = windowEndLineExclusive,
                        pageStarts = pageStarts,
                        totalChapters = txtSession.index.chunkCount,
                        totalLines = txtSession.index.totalLines,
                        chapterStartLine = { idx -> txtSession.index.chunkStartLines.getOrElse(idx) { 0 } },
                    )
                else -> emptyList()
            }
        for (summary in summaries) {
            paginator.recordChapterResult(layoutKey, summary)
        }
    }

    fun onVisibleLineRangeChanged(
        startLine: Int,
        endLine: Int,
    ) {
        val safeStart = minOf(startLine, endLine)
        val safeEnd = maxOf(startLine, endLine)
        val irSession = activeNativeIrSession
        val txtSession = activeTextSession
        val resolvedChapter =
            irSession?.findChapterForLine(safeStart)
                ?: txtSession?.index?.findChunkForLine(safeStart)
        val resolvedStartLine =
            when {
                irSession != null && resolvedChapter != null -> irSession.chapterStartLine(resolvedChapter)
                txtSession != null && resolvedChapter != null ->
                    txtSession.index.chunkStartLines.getOrElse(resolvedChapter) { 0 }
                else -> null
            }
        if (resolvedChapter != null) {
            chapterPaginator?.setPriorityChapter(resolvedChapter)
        }
        _uiState.update { cur ->
            val nextChapter = resolvedChapter ?: cur.currentChapterIndex
            val nextChStart = resolvedStartLine ?: cur.currentChapterStartLine
            if (cur.visibleStartLine == safeStart &&
                cur.visibleEndLine == safeEnd &&
                cur.currentChapterIndex == nextChapter &&
                cur.currentChapterStartLine == nextChStart
            ) {
                cur
            } else {
                cur.copy(
                    visibleStartLine = safeStart,
                    visibleEndLine = safeEnd,
                    currentChapterIndex = nextChapter,
                    currentChapterStartLine = nextChStart,
                )
            }
        }
    }

    fun addTextAnnotation(
        kind: AnnotationKind,
        lineIndex: Int,
        selectedText: String,
        noteText: String = "",
    ) {
        val clean = selectedText.trim()
        if (clean.isEmpty()) return
        val current = _uiState.value.currentLocator
        val analyzed = _uiState.value.analyzedTextBook
        val totalLines =
            _uiState.value.textWindow?.totalLines
                ?: analyzed
                    ?.blocks
                    ?.lastOrNull()
                    ?.lineIndex
                ?: 1
        val chapterTitle =
            analyzed
                ?.headings
                ?.lastOrNull { it.lineIndex <= lineIndex }
                ?.text
                ?: current?.title.orEmpty()
        val progression =
            activeTextSession?.index?.lineToProgression(lineIndex)
                ?: (lineIndex.toDouble() / totalLines.coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val locator =
            LocatorData(
                href = "$LINE_HREF_PREFIX$lineIndex",
                type = current?.type ?: "text/plain",
                title = chapterTitle.ifBlank { null },
                progression = progression,
                totalProgression = progression,
                highlightText = clean,
            )
        if (noteText.isBlank() && (kind == AnnotationKind.HIGHLIGHT || kind == AnnotationKind.UNDERLINE)) {
            persistBookmarkChange {
                val saved = bookmarkRepository.observeBookmarks(bookId).first()
                val existing = findMatchingTextAnnotation(saved, lineIndex, clean)
                if (existing != null) {
                    applyAnnotationToggle(existing, kind)
                    return@persistBookmarkChange
                }
                val bookmark =
                    Bookmark(
                        id = UUID.randomUUID().toString(),
                        bookId = bookId,
                        locatorJson = locator.toJson(),
                        chapterTitle =
                            BookmarkAnnotationCodec.encodeChapterTitle(
                                kind = kind,
                                chapterTitle = chapterTitle.ifBlank { "Line ${lineIndex + 1}" },
                                noteText = noteText,
                            ),
                        excerpt = clean,
                        progression = progression,
                        createdAtEpochMs = System.currentTimeMillis(),
                    )
                bookmarkRepository.addBookmark(bookmark)
            }
            return
        }
        val bookmark =
            Bookmark(
                id = UUID.randomUUID().toString(),
                bookId = bookId,
                locatorJson = locator.toJson(),
                chapterTitle =
                    BookmarkAnnotationCodec.encodeChapterTitle(
                        kind = kind,
                        chapterTitle = chapterTitle.ifBlank { "Line ${lineIndex + 1}" },
                        noteText = noteText,
                    ),
                excerpt = clean,
                progression = progression,
                createdAtEpochMs = System.currentTimeMillis(),
            )
        persistBookmarkChange { bookmarkRepository.addBookmark(bookmark) }
    }

    /** Saves an EPUB highlight, underline, or note anchored to its exact Readium [LocatorData]. */
    fun addReadiumAnnotation(
        kind: AnnotationKind,
        locator: LocatorData,
        selectedText: String,
        noteText: String = "",
    ) {
        val clean = selectedText.trim()
        if (clean.isEmpty()) return
        val effectiveLocator = locator.copy(highlightText = clean, rawJson = null)
        val rawLocatorJson = locator.rawJson?.takeIf { it.isNotBlank() } ?: effectiveLocator.toJson()
        val chapterTitle =
            locator.title
                ?.takeIf { it.isNotBlank() }
                ?: _uiState.value.currentLocator
                    ?.title
                    ?.takeIf { it.isNotBlank() }
                ?: locator.href
        val progression =
            (locator.totalProgression ?: locator.progression ?: _uiState.value.currentProgression)
                .coerceIn(0.0, 1.0)
        if (noteText.isBlank() && (kind == AnnotationKind.HIGHLIGHT || kind == AnnotationKind.UNDERLINE)) {
            persistBookmarkChange {
                val saved = bookmarkRepository.observeBookmarks(bookId).first()
                val existing = findMatchingReadiumAnnotation(saved, locator.href, clean)
                if (existing != null) {
                    applyAnnotationToggle(existing, kind)
                    return@persistBookmarkChange
                }
                val bookmark =
                    Bookmark(
                        id = UUID.randomUUID().toString(),
                        bookId = bookId,
                        locatorJson = rawLocatorJson,
                        chapterTitle =
                            BookmarkAnnotationCodec.encodeChapterTitle(
                                kind = kind,
                                chapterTitle = chapterTitle,
                                noteText = noteText,
                            ),
                        excerpt = clean,
                        progression = progression,
                        createdAtEpochMs = System.currentTimeMillis(),
                    )
                bookmarkRepository.addBookmark(bookmark)
            }
            return
        }
        val bookmark =
            Bookmark(
                id = UUID.randomUUID().toString(),
                bookId = bookId,
                locatorJson = rawLocatorJson,
                chapterTitle =
                    BookmarkAnnotationCodec.encodeChapterTitle(
                        kind = kind,
                        chapterTitle = chapterTitle,
                        noteText = noteText,
                    ),
                excerpt = clean,
                progression = progression,
                createdAtEpochMs = System.currentTimeMillis(),
            )
        persistBookmarkChange { bookmarkRepository.addBookmark(bookmark) }
    }

    private fun findMatchingTextAnnotation(
        bookmarks: List<Bookmark>,
        lineIndex: Int,
        selectedText: String,
    ): Bookmark? {
        val needle = selectedText.trim()
        return bookmarks.firstOrNull { bm ->
            val kind = BookmarkAnnotationCodec.kindOf(bm)
            if (kind == AnnotationKind.BOOKMARK) return@firstOrNull false
            val loc = LocatorCodec.decode(bm.locatorJson)
            val bmLine = loc?.href?.removePrefix(LINE_HREF_PREFIX)?.toIntOrNull()
            if (bmLine != null && kotlin.math.abs(bmLine - lineIndex) > 2) return@firstOrNull false
            val bmText = bm.excerpt.trim()
            bmText.isNotEmpty() && (bmText == needle || bmText.contains(needle) || needle.contains(bmText))
        }
    }

    private fun findMatchingReadiumAnnotation(
        bookmarks: List<Bookmark>,
        href: String,
        selectedText: String,
    ): Bookmark? {
        val needle = selectedText.trim()
        return bookmarks.firstOrNull { bm ->
            val kind = BookmarkAnnotationCodec.kindOf(bm)
            if (kind == AnnotationKind.BOOKMARK) return@firstOrNull false
            val loc = LocatorCodec.decode(bm.locatorJson)
            if (loc != null && href.isNotBlank() && loc.href.isNotBlank() && loc.href != href) {
                return@firstOrNull false
            }
            val bmText = bm.excerpt.trim()
            bmText.isNotEmpty() && (bmText == needle || bmText.contains(needle) || needle.contains(bmText))
        }
    }

    private suspend fun applyAnnotationToggle(
        existing: Bookmark,
        toggledKind: AnnotationKind,
    ) {
        val currentKind = BookmarkAnnotationCodec.kindOf(existing)
        val hasHighlight = currentKind.isHighlighted
        val hasUnderline = currentKind.isUnderlined
        val nextHighlight = if (toggledKind == AnnotationKind.HIGHLIGHT) !hasHighlight else hasHighlight
        val nextUnderline = if (toggledKind == AnnotationKind.UNDERLINE) !hasUnderline else hasUnderline
        val existingNote = BookmarkAnnotationCodec.noteOf(existing)
        val nextKind =
            when {
                nextHighlight && nextUnderline -> AnnotationKind.HIGHLIGHT_UNDERLINE
                nextHighlight -> AnnotationKind.HIGHLIGHT
                nextUnderline -> AnnotationKind.UNDERLINE
                existingNote.isNotBlank() -> AnnotationKind.NOTE
                else -> null
            }
        if (nextKind == null) {
            bookmarkRepository.deleteBookmark(existing.id)
        } else {
            val updated =
                existing.copy(
                    chapterTitle =
                        BookmarkAnnotationCodec.encodeChapterTitle(
                            kind = nextKind,
                            chapterTitle = BookmarkAnnotationCodec.displayChapter(existing),
                            noteText = existingNote,
                        ),
                )
            bookmarkRepository.addBookmark(updated)
        }
    }

    fun updateAnnotation(
        bookmark: Bookmark,
        kind: AnnotationKind,
        noteText: String,
    ) {
        val updated =
            bookmark.copy(
                chapterTitle =
                    BookmarkAnnotationCodec.encodeChapterTitle(
                        kind = kind,
                        chapterTitle = BookmarkAnnotationCodec.displayChapter(bookmark),
                        noteText = noteText,
                    ),
            )
        persistBookmarkChange { bookmarkRepository.addBookmark(updated) }
    }

    // A delayed upsert must finish before a deletion, even after reopening the book.
    private fun persistBookmarkChange(write: suspend () -> Unit) {
        enqueueBookWrite(pendingBookmarkWrites, write)
    }

    fun toggleBookmarkAtCurrentPosition() {
        val tapped = _uiState.value
        val current = tapped.currentLocator ?: return
        persistBookmarkChange {
            // The observer can still show the state before the preceding queued write.
            val saved = bookmarkRepository.observeBookmarks(bookId).first()
            val existing = tapped.copy(bookmarks = saved).findPageBookmark()
            if (existing != null) {
                bookmarkRepository.deleteBookmark(existing.id)
            } else {
                // A second tap can precede both the deletion notification and navigation away.
                val ghost =
                    tapped.findPageBookmark()
                        ?: tapped.ghostUnbookmarked
                        ?: _uiState.value.takeIf { it.currentLocator == current }?.ghostUnbookmarked
                val bookmark =
                    ghost ?: Bookmark(
                        id = UUID.randomUUID().toString(),
                        bookId = bookId,
                        locatorJson = current.toJson(),
                        chapterTitle = current.title.orEmpty().ifBlank { current.href },
                        excerpt = current.highlightText.orEmpty(),
                        progression = current.totalProgression ?: current.progression ?: 0.0,
                        createdAtEpochMs = System.currentTimeMillis(),
                    )
                bookmarkRepository.addBookmark(bookmark)
            }
            if (_uiState.value.currentLocator == current) {
                ghostAnchorLine = existing?.let { parseLineIndex(current.href) }
                ghostAnchor = existing?.let { current }
                _uiState.update { it.copy(ghostUnbookmarked = existing) }
            }
        }
    }

    private fun clearGhostBookmark() {
        ghostAnchorLine = null
        ghostAnchor = null
    }

    private fun parseLineIndex(href: String): Int? =
        if (href.startsWith(LINE_HREF_PREFIX)) {
            href.removePrefix(LINE_HREF_PREFIX).toIntOrNull()
        } else {
            null
        }

    fun deleteBookmark(bookmarkId: String) {
        persistBookmarkChange { bookmarkRepository.deleteBookmark(bookmarkId) }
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
        android.util.Log.i(
            "ReaderTts",
            "startReadAloud: format=${book?.format} analyzed=${analyzed != null} " +
                "opened=${_openedPublication.value != null} visibleStart=${_uiState.value.visibleStartLine}",
        )
        if (analyzed != null && book != null) {
            val pageRange = _uiState.value.visibleTextPageRange
            val currentLine =
                pageRange?.startLine
                    ?: _uiState.value.visibleStartLine
                    ?: _uiState.value.currentLocator
                        ?.href
                        ?.takeIf { it.startsWith("line:") }
                        ?.removePrefix("line:")
                        ?.toIntOrNull()
                    ?: 0
            val pageStartLocator =
                if (pageRange != null) {
                    LocatorData(href = "line:${pageRange.startLine}", type = book.format.mimeType, position = pageRange.startOffset)
                } else {
                    _uiState.value.currentLocator
                }
            val targetOffset =
                pageStartLocator
                    ?.takeIf { it.href == "line:$currentLine" }
                    ?.position ?: 0
            val sourceAnalyzed =
                _uiState.value.textWindow
                    ?.takeIf { currentLine in it.startLineIndex until it.endLineIndexExclusive }
                    ?.analyzedBook
                    ?: analyzed
            val sentences =
                TextBookAnalyzer.toTtsSentences(
                    sourceAnalyzed,
                    book.format,
                    startLineIndex = (currentLine - 30).coerceAtLeast(0),
                    targetLine = currentLine,
                    targetOffset = targetOffset,
                )
            val startIndex = pageSpeechStartIndex(sentences, currentLine, pageStartLocator, pageRange)
            android.util.Log.i("ReaderTts", "startReadAloud(TXT): line=$currentLine startIdx=$startIndex sentences=${sentences.size}")
            if (sentences.isEmpty()) {
                controller.loadSentences(bookId, emptyList(), startIndex = 0)
                controller.play()
                _uiState.update { it.copy(statusMessage = "No readable text found for speech") }
                return
            }
            controller.loadSentences(bookId, sentences, startIndex = startIndex)
            controller.play()
            return
        }
        val opened = _openedPublication.value
        if (opened == null) {
            controller.loadSentences(bookId, emptyList(), startIndex = 0)
            controller.play()
            return
        }
        val startLocator =
            _uiState.value.currentLocator
                ?.toJson()
                ?.let(ReadiumPublicationSession::fromLocatorJson)
        viewModelScope.launch {
            controller.loadAndPlay(bookId) {
                val sentences =
                    runCatching {
                        publicationSession
                            .extractTtsSentences(opened.publication, startLocator = startLocator)
                            .ifEmpty { publicationSession.extractTtsSentences(opened.publication, startLocator = null) }
                    }.getOrDefault(emptyList())
                currentCoroutineContext().ensureActive()
                android.util.Log.i("ReaderTts", "startReadAloud(PUB): sentences=${sentences.size}")
                if (sentences.isEmpty()) {
                    _uiState.update { it.copy(statusMessage = "No readable text found for speech") }
                }
                sentences to 0
            }
        }
    }

    /** Jumps active TTS playback to the tapped sentence in player mode. */
    fun jumpToTtsSentence(
        lineIndex: Int?,
        href: String?,
        sentenceText: String,
    ) {
        val controller = ttsController ?: return
        val currentState =
            (controller.state as? StateFlow<com.linleon.reader.model.TtsUiState>)?.value?.playbackState
        if (currentState == com.linleon.reader.model.TtsPlaybackState.IDLE ||
            currentState == com.linleon.reader.model.TtsPlaybackState.ERROR
        ) {
            return
        }
        // Only the full reading order can disambiguate relative paths in a partial queue.
        val publication = _openedPublication.value?.publication
        val chapter =
            if (lineIndex == null && !href.isNullOrBlank() && publication != null) {
                val order = publication.readingOrder
                val index = order.speechChapterIndices(href) { it.href.toString() }.firstOrNull() ?: return
                order[index]
            } else {
                null
            }
        val targetHref = chapter?.href?.toString() ?: href
        if (controller.jumpToTextMatch(lineIndex, targetHref, sentenceText)) {
            return
        }
        val analyzed = _uiState.value.analyzedTextBook
        val book = _uiState.value.book
        if (analyzed != null && book != null && lineIndex != null) {
            val sourceAnalyzed =
                _uiState.value.textWindow
                    ?.takeIf { lineIndex in it.startLineIndex until it.endLineIndexExclusive }
                    ?.analyzedBook
                    ?: analyzed
            val (sentences, matchIdx) = speechQueueForTap(sourceAnalyzed, book.format, lineIndex, sentenceText)
            if (sentences.isEmpty()) return
            controller.loadSentences(bookId, sentences, startIndex = matchIdx)
            controller.play()
            return
        }
        publication ?: return
        val targetLocator =
            if (chapter != null) {
                publication.locatorFromLink(chapter) ?: return
            } else {
                _uiState.value.currentLocator
                    ?.toJson()
                    ?.let(ReadiumPublicationSession::fromLocatorJson)
            }
        viewModelScope.launch {
            controller.loadAndPlay(bookId) {
                val sentences =
                    runCatching {
                        publicationSession.extractTtsSentences(publication, startLocator = targetLocator)
                    }.getOrDefault(emptyList())
                val index = chapterSpeechIndex(sentences, targetHref, sentenceText) ?: return@loadAndPlay null
                sentences to index
            }
        }
    }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
        }
    }

    fun setThemePreset(preset: ReaderThemePreset) = updateSettings { it.copy(themePreset = preset, followSystemTheme = false) }

    fun setCustomColors(
        backgroundHex: String,
        textHex: String,
    ) = updateSettings {
        it.copy(
            themePreset = ReaderThemePreset.CUSTOM,
            followSystemTheme = false,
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
            val activeBook = _uiState.value.book
            it.copy(textAlignment = alignment).withPublisherStylesForBook(
                bookId = activeBook?.id?.value,
                format = activeBook?.format,
                enabled = false,
            )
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

    private fun isSearchQueryReady(
        query: String,
        regexEnabled: Boolean,
    ): Boolean = (regexEnabled && query.trim().isNotEmpty()) || ReaderTextSearch.isQueryReady(query)

    fun toggleSearchRegex() {
        _uiState.update { it.copy(searchRegexEnabled = !it.searchRegexEnabled) }
        val q = _uiState.value.searchQuery
        if (q.isNotBlank()) onSearchQueryChanged(q)
    }

    fun toggleSearchCaseSensitive() {
        _uiState.update { it.copy(searchCaseSensitive = !it.searchCaseSensitive) }
        val q = _uiState.value.searchQuery
        if (q.isNotBlank()) onSearchQueryChanged(q)
    }

    fun toggleSearchWholeWord() {
        _uiState.update { it.copy(searchWholeWord = !it.searchWholeWord) }
        val q = _uiState.value.searchQuery
        if (q.isNotBlank()) onSearchQueryChanged(q)
    }

    fun setSearchScopeMask(scopeMask: Int) {
        if (_uiState.value.searchScopeMask == scopeMask) return
        _uiState.update { it.copy(searchScopeMask = scopeMask) }
        val q = _uiState.value.searchQuery
        if (q.isNotBlank()) onSearchQueryChanged(q)
    }

    fun onSearchQueryChanged(query: String) {
        val needle = query.trim()
        searchJob?.cancel()
        loadMoreSearchJob?.cancel()
        loadMoreSearchJob = null
        activeSearchCursorId = 0L
        _uiState.update { it.withSearchQuery(query) }
        val stateSnap = _uiState.value
        if (!isSearchQueryReady(needle, stateSnap.searchRegexEnabled)) {
            activeNativeIrSession?.clearSearchCursor()
            return
        }
        searchJob =
            viewModelScope.launch {
                delay(SEARCH_DEBOUNCE_MS)
                val limitPlusOne = MAX_SEARCH_RESULTS + 1
                val session = activeTextSession
                val irSession = activeNativeIrSession
                if (irSession != null) {
                    val req =
                        IrSearchQuery(
                            query = needle,
                            mode = if (stateSnap.searchRegexEnabled) IrSearchMode.REGEX else IrSearchMode.LITERAL,
                            caseSensitive = stateSnap.searchCaseSensitive,
                            wholeWord = stateSnap.searchWholeWord,
                            scopeMask = stateSnap.searchScopeMask,
                            includeFields = IrSearchFields.DEFAULT_UI,
                        )
                    val firstBatch =
                        withContext(Dispatchers.IO) {
                            irSession.startSearchCursor(req, SEARCH_BATCH_SIZE)
                        }
                    if (!isActive) return@launch
                    if (firstBatch.errorMessage != null) {
                        _uiState.update { cur ->
                            if (cur.searchQuery.trim() != needle) {
                                cur
                            } else {
                                cur.copy(
                                    searchMatches = emptyList(),
                                    isSearching = false,
                                    searchHasMore = false,
                                    searchExactTotal = null,
                                    searchIsLoadingMore = false,
                                    searchErrorMessage = firstBatch.errorMessage,
                                )
                            }
                        }
                        return@launch
                    }
                    val bookTitle =
                        irSession.manifest.title.ifBlank {
                            _uiState.value.book
                                ?.title
                                .orEmpty()
                        }
                    val accumulated =
                        firstBatch.hits
                            .map { hit ->
                                hit.toSearchMatch(
                                    tocTitle = irSession.resolveTocTitleForChapter(hit.chapterIndex),
                                    bookTitle = bookTitle,
                                )
                            }.toMutableList()
                    var cursorId = if (firstBatch.hasMore) firstBatch.searchId else 0L
                    var hasMore = firstBatch.hasMore
                    activeSearchCursorId = cursorId
                    _uiState.update { cur ->
                        if (cur.searchQuery.trim() != needle) {
                            cur
                        } else {
                            cur.copy(
                                searchMatches = accumulated.toList(),
                                isSearching = false,
                                searchHasMore = hasMore,
                                searchExactTotal = if (hasMore) null else accumulated.size,
                                searchIsLoadingMore = false,
                                searchErrorMessage = null,
                            )
                        }
                    }
                    var batches = 1
                    while (isActive && hasMore && cursorId != 0L && batches < INITIAL_PREFETCH_BATCHES) {
                        val nextBatch =
                            withContext(Dispatchers.IO) {
                                irSession.fetchNextSearchBatch(cursorId, SEARCH_BATCH_SIZE)
                            }
                        if (!isActive) return@launch
                        if (nextBatch.hits.isNotEmpty()) {
                            accumulated.addAll(
                                nextBatch.hits.map { hit ->
                                    hit.toSearchMatch(
                                        tocTitle = irSession.resolveTocTitleForChapter(hit.chapterIndex),
                                        bookTitle = bookTitle,
                                    )
                                },
                            )
                        }
                        hasMore = nextBatch.hasMore && !nextBatch.isComplete
                        if (!hasMore) {
                            cursorId = 0L
                            activeSearchCursorId = 0L
                        }
                        _uiState.update { cur ->
                            if (cur.searchQuery.trim() != needle) {
                                cur
                            } else {
                                cur.copy(
                                    searchMatches = accumulated.toList(),
                                    isSearching = false,
                                    searchHasMore = hasMore,
                                    searchExactTotal = if (hasMore) cur.searchExactTotal else accumulated.size,
                                )
                            }
                        }
                        batches++
                    }
                    if (isActive && hasMore) {
                        val exactCount =
                            withContext(Dispatchers.IO) {
                                irSession.countSearchMatches(req)
                            }
                        if (isActive && exactCount != null) {
                            _uiState.update { cur ->
                                if (cur.searchQuery.trim() != needle) {
                                    cur
                                } else {
                                    cur.copy(searchExactTotal = exactCount)
                                }
                            }
                        }
                    }
                    return@launch
                }
                val analyzed = _uiState.value.analyzedTextBook
                val opened = _openedPublication.value
                val rawMatches: List<TextSearchMatch> =
                    when {
                        session != null -> {
                            withContext(Dispatchers.IO) {
                                session
                                    .searchAll(
                                        query = needle,
                                        maxResults = limitPlusOne,
                                        isCancelled = { !isActive },
                                    ).map { it.toSearchMatch() }
                            }
                        }
                        analyzed != null -> {
                            withContext(Dispatchers.Default) {
                                ReaderTextSearch.search(
                                    analyzedBook = analyzed,
                                    query = needle,
                                    totalLines = _uiState.value.textWindow?.totalLines,
                                    maxResults = limitPlusOne,
                                    isCancelled = { !isActive },
                                )
                            }
                        }
                        opened != null -> {
                            val locators =
                                runCatching {
                                    publicationSession.searchPublication(
                                        publication = opened.publication,
                                        query = needle,
                                        maxResults = limitPlusOne,
                                    )
                                }.getOrNull()
                            if (locators != null) {
                                locators.map { loc -> buildReadiumSearchMatch(loc, needle) }
                            } else {
                                _uiState.value.tocItems
                                    .filter { it.title.contains(needle, ignoreCase = true) }
                                    .take(limitPlusOne)
                                    .map { item ->
                                        val start = item.title.indexOf(needle, ignoreCase = true)
                                        TextSearchMatch(
                                            lineIndex = -1,
                                            snippet = item.title,
                                            chapterTitle = "",
                                            progression = 0.0,
                                            tocHref = item.href,
                                            matchStart = start,
                                            matchEnd = if (start >= 0) start + needle.length else -1,
                                        )
                                    }
                            }
                        }
                        else -> emptyList()
                    }
                if (!isActive) return@launch
                val hasMore = rawMatches.size > MAX_SEARCH_RESULTS
                val trimmed = if (hasMore) rawMatches.take(MAX_SEARCH_RESULTS) else rawMatches
                _uiState.update { cur ->
                    if (cur.searchQuery.trim() != needle) {
                        cur
                    } else {
                        cur.copy(
                            searchMatches = trimmed,
                            isSearching = false,
                            searchHasMore = hasMore,
                        )
                    }
                }
            }
    }

    fun loadMoreSearchResults() {
        val irSession = activeNativeIrSession ?: return
        val cursorId = activeSearchCursorId
        if (cursorId == 0L) return
        val curState = _uiState.value
        if (!curState.searchHasMore || curState.searchIsLoadingMore) return
        if (loadMoreSearchJob?.isActive == true) return
        _uiState.update { it.copy(searchIsLoadingMore = true) }
        loadMoreSearchJob =
            viewModelScope.launch {
                val batch =
                    withContext(Dispatchers.IO) {
                        irSession.fetchNextSearchBatch(cursorId, SEARCH_BATCH_SIZE)
                    }
                if (!isActive || activeSearchCursorId != cursorId) return@launch
                val bookTitle =
                    irSession.manifest.title.ifBlank {
                        _uiState.value.book
                            ?.title
                            .orEmpty()
                    }
                val newHits =
                    batch.hits.map { hit ->
                        hit.toSearchMatch(
                            tocTitle = irSession.resolveTocTitleForChapter(hit.chapterIndex),
                            bookTitle = bookTitle,
                        )
                    }
                val hasMore = batch.hasMore && !batch.isComplete
                if (!hasMore) {
                    activeSearchCursorId = 0L
                }
                _uiState.update { cur ->
                    cur.copy(
                        searchMatches = if (newHits.isNotEmpty()) cur.searchMatches + newHits else cur.searchMatches,
                        searchHasMore = hasMore,
                        searchIsLoadingMore = false,
                    )
                }
            }
    }

    fun clearBookSearch() {
        searchJob?.cancel()
        searchJob = null
        loadMoreSearchJob?.cancel()
        loadMoreSearchJob = null
        activeSearchCursorId = 0L
        activeNativeIrSession?.clearSearchCursor()
        _uiState.update { it.withSearchQuery("") }
    }

    private fun buildReadiumSearchMatch(
        locator: LocatorData,
        needle: String,
    ): TextSearchMatch {
        val before =
            locator.textBefore
                .orEmpty()
                .replace('\n', ' ')
                .trimStart()
        val highlight = locator.highlightText.orEmpty().replace('\n', ' ')
        val after =
            locator.textAfter
                .orEmpty()
                .replace('\n', ' ')
                .trimEnd()
        val combined =
            if (highlight.isNotEmpty()) {
                before + highlight + after
            } else {
                (before + after).ifBlank { locator.title.orEmpty() }
            }
        val matchStart: Int
        val matchEnd: Int
        if (highlight.isNotEmpty()) {
            matchStart = before.length.coerceIn(0, combined.length)
            matchEnd = (matchStart + highlight.length).coerceIn(matchStart, combined.length)
        } else {
            val idx = combined.indexOf(needle, ignoreCase = true)
            matchStart = idx
            matchEnd = if (idx >= 0) (idx + needle.length).coerceAtMost(combined.length) else -1
        }
        val progression = (locator.totalProgression ?: locator.progression ?: 0.0).coerceIn(0.0, 1.0)
        return TextSearchMatch(
            lineIndex = -1,
            snippet = combined.ifBlank { needle },
            chapterTitle = locator.title.orEmpty(),
            progression = progression,
            locatorJson = locator.toJson(),
            matchStart = matchStart,
            matchEnd = matchEnd,
        )
    }

    fun dismissStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun clearBookNarration() {
        mediaOverlaysJob?.cancel()
        mediaOverlaysJob = null
        bookNarrationStateJob?.cancel()
        bookNarrationStateJob = null
        bookNarrationController?.stop()
        bookNarrationController = null
    }

    fun toggleBookNarrationPlayback() {
        val controller = bookNarrationController ?: return
        val locator = _uiState.value.currentLocator
        val anchorId =
            locator?.blockId?.takeIf { it.isNotBlank() }
                ?: locator?.href?.substringAfter('#', missingDelimiterValue = "")
        controller.startOrToggle(
            chapterHref = locator?.href,
            anchorId = anchorId?.takeIf { it.isNotBlank() },
        )
    }

    fun skipBookNarration(delta: Int) {
        bookNarrationController?.skip(delta)
    }

    fun stopBookNarration() {
        bookNarrationController?.stop()
    }

    fun setUseBookNarration(useBook: Boolean) {
        if (!useBook) {
            bookNarrationController?.stop()
        }
        _uiState.update { it.copy(useBookNarration = useBook) }
    }

    override fun onCleared() {
        readingTimerJob?.cancel()
        keepAwakeJob?.cancel()
        windowJob?.cancel()
        searchJob?.cancel()
        loadMoreSearchJob?.cancel()
        activeSearchCursorId = 0L
        embeddedFontsJob?.cancel()
        clearBookNarration()
        backgroundTxtIndexJob?.cancel()
        flushProgressNow()
        activeTextSession?.close()
        activeTextSession = null
        stopBackgroundPaginator()
        activeNativeIrSession?.clearSearchCursor()
        activeNativeIrSession?.close()
        activeNativeIrSession = null
        _openedPublication.value = null
        super.onCleared()
    }

    fun getCachedIrImage(resourcePath: String): Bitmap? = activeNativeIrSession?.getCachedBitmap(resourcePath)

    fun getCachedIrSvg(
        svgXml: String,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): Bitmap? = activeNativeIrSession?.getCachedSvgBitmap(svgXml, maxWidthPx, inkColorArgb)

    fun getCachedIrMath(
        source: String,
        format: IrMathFormat,
        display: Boolean,
        fontSizePx: Float,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): Bitmap? =
        activeNativeIrSession?.getCachedMathBitmap(
            source = source,
            format = format,
            display = display,
            fontSizePx = fontSizePx,
            maxWidthPx = maxWidthPx,
            inkColorArgb = inkColorArgb,
        )

    suspend fun loadIrImage(resourcePath: String): Bitmap? = activeNativeIrSession?.loadBitmap(resourcePath)

    suspend fun loadIrOriginalImage(resourcePath: String): Bitmap? = activeNativeIrSession?.loadOriginalBitmap(resourcePath)

    suspend fun renderIrSvg(
        svgXml: String,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): Bitmap? = activeNativeIrSession?.renderSvgBitmap(svgXml, maxWidthPx, inkColorArgb)

    suspend fun renderIrMath(
        source: String,
        format: IrMathFormat,
        display: Boolean,
        fontSizePx: Float,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): Bitmap? =
        activeNativeIrSession?.renderMathBitmap(
            source = source,
            format = format,
            display = display,
            fontSizePx = fontSizePx,
            maxWidthPx = maxWidthPx,
            inkColorArgb = inkColorArgb,
        )

    suspend fun resolveIrInternalLink(
        chapterIndex: Int,
        anchorId: String,
    ): Int? =
        withContext(Dispatchers.IO) {
            activeNativeIrSession?.resolveInternalLink(chapterIndex, anchorId)
        }

    suspend fun resolveIrFootnotePreview(
        chapterIndex: Int,
        anchorId: String,
    ): IrFootnotePreview? =
        withContext(Dispatchers.IO) {
            activeNativeIrSession?.resolveFootnotePreview(chapterIndex, anchorId)
        }

    suspend fun extractIrMedia(resourcePath: String): java.io.File? =
        withContext(Dispatchers.IO) {
            activeNativeIrSession?.extractMediaToCache(resourcePath)
        }

    fun toggleIrNativeMath() {
        viewModelScope.launch {
            val nextEnabled = !_uiState.value.settings.irNativeMathEnabled
            settingsRepository.update { it.copy(irNativeMathEnabled = nextEnabled) }
            val book = _uiState.value.book ?: return@launch
            val isIrEligible =
                book.format == BookFormat.EPUB ||
                    book.format == BookFormat.AZW3 ||
                    book.format == BookFormat.MOBI ||
                    book.format == BookFormat.MARKDOWN
            if (!isIrEligible) return@launch
            val currentProg = _uiState.value.currentProgression
            val currentLoc = _uiState.value.currentLocator
            stopBackgroundPaginator()
            activeNativeIrSession?.close()
            activeNativeIrSession = null
            _openedPublication.value = null
            _uiState.update {
                it.copy(
                    analyzedTextBook = null,
                    textWindow = null,
                )
            }
            openLocalPublication(
                book = book,
                preloadedProgress =
                    ReadingProgress(
                        bookId = bookId,
                        locatorJson = currentLoc?.toJson().orEmpty(),
                        progression = currentProg,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
            )
        }
    }

    fun switchRenderEngineMode(mode: BookRenderEngineMode) {
        viewModelScope.launch {
            val book = _uiState.value.book ?: return@launch
            val effectiveMode =
                if (mode == BookRenderEngineMode.RUST_RENDER && !_uiState.value.settings.rustRenderEngineEnabled) {
                    BookRenderEngineMode.AUTO
                } else {
                    mode
                }
            settingsRepository.update {
                it.copy(bookRenderEngineModes = it.bookRenderEngineModes + (bookId.value to effectiveMode))
            }
            val currentProg = _uiState.value.currentProgression
            val currentLoc = _uiState.value.currentLocator
            stopBackgroundPaginator()
            activeNativeIrSession?.close()
            activeNativeIrSession = null
            activeTextSession?.close()
            activeTextSession = null
            _openedPublication.value = null
            _uiState.update {
                it.copy(
                    analyzedTextBook = null,
                    textWindow = null,
                    rustRenderBookHandle = 0L,
                    rustRenderChapterCount = 0,
                    rustRenderChapterIndex = 0,
                    activeRenderEngineMode = effectiveMode,
                )
            }
            openLocalPublication(
                book = book,
                preloadedProgress =
                    ReadingProgress(
                        bookId = bookId,
                        locatorJson = currentLoc?.toJson().orEmpty(),
                        progression = currentProg,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
            )
        }
    }

    private fun resolveIrSourceFile(book: Book): Result<File> =
        runCatching {
            val localPath = book.localFilePath?.takeIf { it.isNotBlank() }
            if (localPath != null) {
                val localFile = File(localPath)
                if (localFile.isFile && localFile.canRead()) return@runCatching localFile
            }
            val context = appContext ?: error("Missing application context")
            val uri = book.sourceUri.toUri()
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val file = File(requireNotNull(uri.path))
                if (file.isFile && file.canRead()) return@runCatching file
            }
            val cacheDir = File(context.cacheDir, IR_CACHE_DIR_NAME).apply { mkdirs() }
            val ext = book.format.name.lowercase()
            val targetFile = File(cacheDir, "${book.id.value}.$ext")
            if (targetFile.isFile && book.fileSizeBytes > 0L && targetFile.length() == book.fileSizeBytes) {
                return@runCatching targetFile
            }
            val tempFile = File(cacheDir, ".${book.id.value}.$ext.tmp")
            val input =
                context.contentResolver.openInputStream(uri)
                    ?: error("Source book file could not be opened")
            var completed = false
            try {
                input.use { inp ->
                    tempFile.outputStream().use { out -> inp.copyTo(out) }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                completed = true
            } finally {
                if (!completed) tempFile.delete()
            }
            targetFile
        }

    companion object {
        // A close save can outlive its ViewModel and overlap an immediate reopen.
        private val pendingFlushes = ConcurrentHashMap<BookId, CompletableDeferred<Unit>>()
        private val pendingHeadingWrites = ConcurrentHashMap<BookId, CompletableDeferred<Unit>>()
        private val pendingBookmarkWrites = ConcurrentHashMap<BookId, CompletableDeferred<Unit>>()
        private const val DEFAULT_DEBOUNCE_MS = 500L
        private const val EMBEDDED_FONT_FAST_AWAIT_MS = 150L
        private const val SEARCH_DEBOUNCE_MS = 100L
        private const val MAX_SEARCH_RESULTS = 200
        private const val SEARCH_BATCH_SIZE = 50
        private const val INITIAL_PREFETCH_BATCHES = 4
        private const val BOOKMARK_MATCH_TOLERANCE = 0.015
        private const val GHOST_BOOKMARK_SCROLL_LINES = 5
        private const val LINE_HREF_PREFIX = "line:"
        private const val PAGE_HREF_PREFIX = "page:"
        private const val COMIC_CACHE_DIR_NAME = "cbz_open"
        private const val IR_CACHE_DIR_NAME = "ir_open"
        private const val MIN_BRIGHTNESS = 0.01f
        private const val KEEP_AWAKE_STEP_MINUTES = 10
        private const val SECONDS_PER_MINUTE = 60
        private const val MAX_KEEP_AWAKE_MINUTES = 720
        private const val MAX_KEEP_AWAKE_SECONDS = MAX_KEEP_AWAKE_MINUTES * SECONDS_PER_MINUTE
        private const val ONE_SECOND_MS = 1_000L
        private const val READING_TICK_INTERVAL_MS = 15_000L
        private const val LLM_SAMPLE_LIMIT = 8_000
        private const val READ_BUFFER_BYTES = 32 * 1024
        private const val MAX_TEXT_FILE_BYTES = 24 * 1024 * 1024
        private const val INDEX_PREVIEW_SAMPLE_BYTES = 128 * 1024
        private const val TXT_BOOTSTRAP_THRESHOLD_BYTES = 256 * 1024L
    }
}

// Match collapsed display whitespace without changing the source coordinates used by speech.
private fun String.speechMatchEnd(
    start: Int,
    needle: String,
): Int? {
    var cursor = start
    for (char in needle) {
        if (cursor == length) return null
        if (char == ' ' && this[cursor].isWhitespace()) {
            while (cursor < length && this[cursor].isWhitespace()) cursor++
        } else if (this[cursor] == char) {
            cursor++
        } else {
            return null
        }
    }
    return cursor
}

private fun List<TextBlock>.tappedSentenceOffset(
    lineIndex: Int,
    needle: String,
): Int? {
    val first = binarySearch { if (it.lineIndex < lineIndex) -1 else 1 }.inv()
    val firstWord = needle.substringBefore(' ')
    var fallback: Int? = null
    var nextBlockOffset = 0
    for (index in first until size) {
        val block = this[index]
        if (block.lineIndex != lineIndex) break
        if (block !is TextBlock.Paragraph) continue
        val text = block.text
        val blockOffset = block.lineOffset ?: nextBlockOffset
        nextBlockOffset = blockOffset + text.length
        var start = text.indexOf(firstWord)
        while (start >= 0) {
            var before = start - 1
            while (before >= 0 && text[before].isWhitespace()) before--
            val sentenceStart = before < 0 || text.isSpeechBoundary(before)
            if (sentenceStart || text[before] in "；;") {
                val end = text.speechMatchEnd(start, needle)
                if (end != null) {
                    val offset = blockOffset + start
                    val sentenceEnd = text.isSpeechBoundary(end - 1) || (end until text.length).all { text[it].isWhitespace() }
                    if (sentenceStart && sentenceEnd) return offset
                    if (fallback == null) fallback = offset
                }
            }
            start = text.indexOf(firstWord, start + 1)
        }
    }
    return fallback
}

internal fun speechQueueForTap(
    book: AnalyzedTextBook,
    format: BookFormat,
    lineIndex: Int,
    sentenceText: String,
): Pair<List<TtsSentence>, Int> {
    val needle = normalizeSpeechMatch(sentenceText)
    // A single line can span more than one speech queue. Search only its rendered splits.
    val offset =
        if ((format == BookFormat.TXT || format == BookFormat.MARKDOWN) && needle.isNotEmpty()) {
            book.blocks.tappedSentenceOffset(lineIndex, needle)
        } else {
            null
        }
    val sentences =
        TextBookAnalyzer.toTtsSentences(
            book,
            format,
            startLineIndex = (lineIndex - 30).coerceAtLeast(0),
            targetLine = lineIndex,
            targetOffset = offset ?: 0,
        )
    val href = "line:$lineIndex"
    if (offset != null) {
        return sentences to speechStartIndex(sentences, lineIndex, LocatorData(href = href, position = offset))
    }
    val match =
        sentences.indexOfFirst { it.locator.href == href && normalizeSpeechMatch(it.text) == needle }.takeIf { it >= 0 }
            ?: sentences.indices.firstOrNull {
                val sentence = sentences[it]
                if (sentence.locator.href != href) return@firstOrNull false
                val text = normalizeSpeechMatch(sentence.text)
                text.contains(needle) || needle.contains(text)
            }
            ?: if (needle.isEmpty()) speechStartIndex(sentences, lineIndex, null) else return emptyList<TtsSentence>() to 0
    return sentences to match
}

/**
 * Resolves the starting TTS sentence when the user presses Play on a page: if the page begins
 * mid-sentence (cut off from the previous page), skips that partial sentence and starts at the
 * first full sentence visible on the current page instead of jumping back to the previous page.
 * Falls back to [speechStartIndex] if no new sentence starts within [pageRange].
 */
internal fun pageSpeechStartIndex(
    sentences: List<TtsSentence>,
    currentLine: Int,
    locator: LocatorData?,
    pageRange: TextPageRange? = null,
): Int {
    val href = "line:$currentLine"
    val offset = pageRange?.startOffset ?: locator?.takeIf { it.href == href }?.position ?: 0
    if (offset <= 0 && pageRange == null) return speechStartIndex(sentences, currentLine, locator)
    for ((index, sentence) in sentences.withIndex()) {
        val line =
            sentence.locator.href
                .removePrefix("line:")
                .toIntOrNull() ?: continue
        if (line < currentLine) continue
        if (pageRange != null) {
            val pastEndLine = line > pageRange.endLine
            val pastEndOffset = line == pageRange.endLine && (sentence.locator.position ?: 0) >= pageRange.endOffset
            if (pastEndLine || pastEndOffset) break
        }
        if (line > currentLine) return index
        val start = sentence.locator.position ?: return index
        if (start >= offset) return index
    }
    return speechStartIndex(sentences, currentLine, locator)
}

internal fun speechStartIndex(
    sentences: List<TtsSentence>,
    currentLine: Int,
    locator: LocatorData?,
): Int {
    val href = "line:$currentLine"
    val offset = locator?.takeIf { it.href == href }?.position ?: 0
    var lastOnLine = -1
    for ((index, sentence) in sentences.withIndex()) {
        val line =
            sentence.locator.href
                .removePrefix("line:")
                .toIntOrNull() ?: continue
        if (line < currentLine) continue
        if (line > currentLine) return if (lastOnLine >= 0) lastOnLine else index
        val start = sentence.locator.position ?: return index
        if (start + sentence.text.length > offset) return index
        lastOnLine = index
    }
    return lastOnLine.coerceAtLeast(0)
}

internal fun chapterSpeechIndex(
    sentences: List<TtsSentence>,
    targetHref: String?,
    sentenceText: String,
): Int? {
    val needle = normalizeSpeechMatch(sentenceText)
    val pool =
        if (!targetHref.isNullOrBlank()) {
            sentences.speechChapterIndices(targetHref, allowRelative = false) { it.locator.href }
        } else {
            sentences.indices.toList()
        }
    if (needle.isEmpty()) return pool.firstOrNull()
    return pool.firstOrNull { normalizeSpeechMatch(sentences[it].text) == needle }
        ?: pool.firstOrNull { normalizeSpeechMatch(sentences[it].text).equals(needle, ignoreCase = true) }
        ?: pool.firstOrNull {
            val text = normalizeSpeechMatch(sentences[it].text)
            text.isNotEmpty() && (text.contains(needle, ignoreCase = true) || needle.contains(text, ignoreCase = true))
        }
}

internal fun probeTextSource(
    pfd: android.os.ParcelFileDescriptor,
    modifiedTime: () -> Long,
): SeekableTextSource? {
    var owner: java.io.Closeable = pfd
    val source =
        runCatching {
            val input = android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd)
            owner = input
            val channel = input.channel
            val size = channel.size()
            if (size <= 0L) return@runCatching null
            FileChannelSeekableTextSource(
                channel = channel,
                length = size,
                lastModifiedEpochMs = modifiedTime(),
                closer = input,
            )
        }.getOrNull()
    if (source == null) runCatching { owner.close() }
    return source
}
