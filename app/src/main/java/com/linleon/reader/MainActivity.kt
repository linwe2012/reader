package com.linleon.reader

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.linleon.reader.core.ui.components.LocalFloatingBottomBarClearance
import com.linleon.reader.core.ui.components.LocalQuietGlassBackdrop
import com.linleon.reader.core.ui.components.LocalQuietGlassConfig
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassEnvironment
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QuietGlassEnvironment
import com.linleon.reader.core.ui.components.QuietGlassStyleConfig
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.captureQuietGlassBackdrop
import com.linleon.reader.core.ui.components.isThemeGlassTint
import com.linleon.reader.core.ui.components.parseGlassTintHex
import com.linleon.reader.core.ui.components.rememberQuietGlassBackdropState
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.resolveQuietGlassStyleMode
import com.linleon.reader.core.ui.components.toQuietGlassCapability
import com.linleon.reader.core.ui.theme.CustomTextureStore
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderTheme
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.library.AboutScreen
import com.linleon.reader.feature.library.BackupRestoreScreen
import com.linleon.reader.feature.library.BookDetailHeroFlight
import com.linleon.reader.feature.library.BookDetailHeroFlightOverlay
import com.linleon.reader.feature.library.BookDetailScreen
import com.linleon.reader.feature.library.DeveloperOptionsScreen
import com.linleon.reader.feature.library.FileScanScreen
import com.linleon.reader.feature.library.FileScanScreenCallbacks
import com.linleon.reader.feature.library.FileScanUiState
import com.linleon.reader.feature.library.LibraryScreen
import com.linleon.reader.feature.library.LibraryScreenCallbacks
import com.linleon.reader.feature.library.LibrarySettingsScreen
import com.linleon.reader.feature.library.LibraryViewModel
import com.linleon.reader.feature.library.LocalAiSettingsScreen
import com.linleon.reader.feature.library.LocalCoverLightConfig
import com.linleon.reader.feature.library.NotesScreen
import com.linleon.reader.feature.library.OverlayGlassSettingsScreen
import com.linleon.reader.feature.library.SettingsScreen
import com.linleon.reader.feature.library.StorageCacheSettingsScreen
import com.linleon.reader.feature.library.ThemeStudioScreen
import com.linleon.reader.feature.library.TxtSettingsScreen
import com.linleon.reader.feature.library.importer.SafBookImporter
import com.linleon.reader.feature.library.initLibraryCoverDiskCache
import com.linleon.reader.feature.library.prewarmAppIconVariant
import com.linleon.reader.feature.library.prewarmLibraryCovers
import com.linleon.reader.feature.library.prewarmPbrCover
import com.linleon.reader.feature.library.prewarmPbrCoverShader
import com.linleon.reader.feature.reader.ColdLaunchPerf
import com.linleon.reader.feature.reader.EpubPageSnapshotCache
import com.linleon.reader.feature.reader.GestureStudioScreen
import com.linleon.reader.feature.reader.PageSnapshotSignature
import com.linleon.reader.feature.reader.ReaderDefaultsStudioScreen
import com.linleon.reader.feature.reader.ReaderLayoutStudioScreen
import com.linleon.reader.feature.reader.ReaderNavigatorController
import com.linleon.reader.feature.reader.ReaderScreen
import com.linleon.reader.feature.reader.ReaderScreenCallbacks
import com.linleon.reader.feature.reader.ReaderViewModel
import com.linleon.reader.feature.reader.WarmEpubFragmentPool
import com.linleon.reader.feature.reader.clearCustomFontUriCache
import com.linleon.reader.feature.reader.comic.ComicReaderNavigatorController
import com.linleon.reader.feature.reader.lookup.custom.CustomDictionaryStore
import com.linleon.reader.feature.reader.lookup.custom.DictionarySettingsScreen
import com.linleon.reader.feature.reader.lookup.mdict.ExternalDictionaryStore
import com.linleon.reader.feature.reader.pageturn.prewarmPageTurnShader
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.style.CustomFontImporter
import com.linleon.reader.feature.reader.style.ReaderStyleMapper
import com.linleon.reader.feature.reader.style.clearTextureCaches
import com.linleon.reader.feature.reader.style.initTextureDiskCache
import com.linleon.reader.feature.reader.text.TextReaderNavigatorController
import com.linleon.reader.feature.sources.SourcesScreen
import com.linleon.reader.feature.sources.SourcesScreenCallbacks
import com.linleon.reader.feature.sources.SourcesViewModel
import com.linleon.reader.feature.tts.TtsBookCastSummary
import com.linleon.reader.feature.tts.TtsControlsSheet
import com.linleon.reader.feature.tts.TtsDrawerContent
import com.linleon.reader.feature.tts.TtsSettingsScreen
import com.linleon.reader.model.AppDataBackupManager
import com.linleon.reader.model.AppUpdateChecker
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverColorPresets
import com.linleon.reader.model.BookCoverRenderMode
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookImporter
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookThemeOverride
import com.linleon.reader.model.BookmarkNoteCodec
import com.linleon.reader.model.BookmarkRepository
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.FolderScanRepository
import com.linleon.reader.model.GazeProfileRepository
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiModelManager
import com.linleon.reader.model.LocalAiModelSpec
import com.linleon.reader.model.LocalAiModelState
import com.linleon.reader.model.LocalLlmAdvisor
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReadingProgress
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.RemoteCatalogRepository
import com.linleon.reader.model.SourceProfileRepository
import com.linleon.reader.model.TextStructureRepository
import com.linleon.reader.model.TtsController
import com.linleon.reader.model.TtsPlayerGlassStyle
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.VolumeKeyAction
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import com.linleon.reader.core.ui.R as UiR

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
    lateinit var readingStatsRepository: com.linleon.reader.model.ReadingStatsRepository

    @Inject
    lateinit var settingsRepository: ReaderSettingsRepository

    @Inject
    lateinit var gazeProfileRepository: GazeProfileRepository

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

    @Inject
    lateinit var folderScanRepository: FolderScanRepository

    @Inject
    lateinit var textStructureRepository: TextStructureRepository

    @Inject
    lateinit var appUpdateChecker: AppUpdateChecker

    @Inject
    lateinit var localLlmAdvisor: LocalLlmAdvisor

    @Inject
    lateinit var localAiModelManager: LocalAiModelManager

    @Inject
    lateinit var backupManager: AppDataBackupManager

    @Inject
    lateinit var credentialVault: com.linleon.reader.core.network.crypto.CredentialVault

    private var activeNavigatorController: ReaderNavigatorController? = null
    private var activeTextNavigatorController: TextReaderNavigatorController? = null
    private var activeComicNavigatorController: ComicReaderNavigatorController? = null
    private var activeReaderViewModel: ReaderViewModel? = null
    private var volumeKeyAction: VolumeKeyAction = VolumeKeyAction.PAGE_TURN
    private var invertVolumeKeys: Boolean = false
    private var isTtsAudioActive: Boolean = false
    private val warmEpubPool = WarmEpubFragmentPool()
    private val pageSnapshotCache by lazy { EpubPageSnapshotCache(applicationContext) }

    private fun captureActiveEpubSnapshot() {
        val vm = activeReaderViewModel ?: return
        val ui = vm.uiState.value
        val book = ui.book ?: return
        if (!ui.settings.epubLastPageSnapshotEnabled) return
        if (ui.analyzedTextBook != null) {
            activeTextNavigatorController?.capturePageSnapshot()
            return
        }
        val isEpub =
            book.format == BookFormat.EPUB ||
                book.format == BookFormat.MOBI ||
                book.format == BookFormat.AZW3
        if (!isEpub) return
        val webView = activeNavigatorController?.findActiveWebView() ?: return
        if (webView.width <= 0 || webView.height <= 0) return
        val isAppDark =
            when (ui.settings.appThemeMode) {
                com.linleon.reader.model.AppThemeMode.SYSTEM ->
                    (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                com.linleon.reader.model.AppThemeMode.LIGHT -> false
                com.linleon.reader.model.AppThemeMode.DARK -> true
            }
        val effectiveSettings = ui.settings.effectiveSettingsForBook(book.id.value, book.format)
        val palette = ReaderThemeResolver.resolve(effectiveSettings, systemIsDark = isAppDark)
        val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val sig =
            PageSnapshotSignature.from(
                settings = effectiveSettings,
                isDark = palette.isDark,
                isLandscape = isLandscape,
                locator = ui.currentLocator,
            )
        pageSnapshotCache.captureAndSave(book.id.value, webView, sig)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ColdLaunchPerf.markLaunchStart()
        initTextureDiskCache(File(cacheDir, "texture_cache_v1"))
        initLibraryCoverDiskCache(File(cacheDir, "cover_thumbnails_v1"))
        // Kick off cold-launch settings, last-book lookup, and snapshot prewarm immediately on IO
        // in parallel with Compose's initial tree setup instead of waiting for first-frame LaunchedEffect.
        val coldLaunchPrefetch =
            lifecycleScope.async(Dispatchers.IO) {
                val settingsJob = async { settingsRepository.settings.first() }
                val lastBookJob = async { bookRepository.getLastOpenedLocalBook() }
                val initialSettings = settingsJob.await()
                ColdLaunchPerf.mark("settings_first")
                val lastBook = lastBookJob.await()
                ColdLaunchPerf.mark("getLastOpenedLocalBook", "format=${lastBook?.format}")
                if (
                    initialSettings.openLastBookOnLaunch &&
                    lastBook != null &&
                    initialSettings.epubLastPageSnapshotEnabled &&
                    lastBook.format in
                    setOf(BookFormat.EPUB, BookFormat.MOBI, BookFormat.AZW3, BookFormat.TXT, BookFormat.MARKDOWN)
                ) {
                    val uiNightMask =
                        resources.configuration.uiMode and
                            android.content.res.Configuration.UI_MODE_NIGHT_MASK
                    val isAppDarkNow =
                        when (initialSettings.appThemeMode) {
                            com.linleon.reader.model.AppThemeMode.SYSTEM ->
                                uiNightMask ==
                                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                            com.linleon.reader.model.AppThemeMode.LIGHT -> false
                            com.linleon.reader.model.AppThemeMode.DARK -> true
                        }
                    val effectiveSettings = initialSettings.effectiveSettingsForBook(lastBook.id.value, lastBook.format)
                    val palette = ReaderThemeResolver.resolve(effectiveSettings, systemIsDark = isAppDarkNow)
                    val isLandscapeNow =
                        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    val sig =
                        PageSnapshotSignature.from(
                            settings = effectiveSettings,
                            isDark = palette.isDark,
                            isLandscape = isLandscapeNow,
                            locator = null,
                        )
                    val prewarmed = pageSnapshotCache.load(lastBook.id.value, sig)
                    ColdLaunchPerf.mark("prewarm_snapshot", "hit=${prewarmed != null}")
                } else if (!(initialSettings.openLastBookOnLaunch && lastBook != null)) {
                    lifecycleScope.launch(Dispatchers.IO) {
                        val topBooks =
                            runCatching {
                                bookRepository.observeBooks().first()
                            }.getOrDefault(emptyList())
                        val warmed =
                            prewarmLibraryCovers(
                                context = applicationContext,
                                books = topBooks,
                                settings = initialSettings,
                                displayWidthPx = resources.displayMetrics.widthPixels,
                                displayDensity = resources.displayMetrics.density,
                            )
                        ColdLaunchPerf.mark("prewarm_covers", "count=$warmed")
                    }
                }
                initialSettings to lastBook
            }
        enableEdgeToEdge()
        setContent {
            val appSettings by settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue =
                    com.linleon.reader.model
                        .ReaderSettings(),
            )
            val isAppDark =
                when (appSettings.appThemeMode) {
                    com.linleon.reader.model.AppThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                    com.linleon.reader.model.AppThemeMode.LIGHT -> false
                    com.linleon.reader.model.AppThemeMode.DARK -> true
                }
            var geminiTtsApiKey by remember { mutableStateOf("") }
            var openAiTtsApiKey by remember { mutableStateOf("") }
            var cloudKeysLoaded by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                val initial = settingsRepository.settings.first()
                val loadedKeys =
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        val gKey = runCatching { credentialVault.getSecret(TTS_GEMINI_KEY_ID) }.getOrNull().orEmpty()
                        val oKey = runCatching { credentialVault.getSecret(TTS_OPENAI_KEY_ID) }.getOrNull().orEmpty()
                        gKey to oKey
                    }
                geminiTtsApiKey = loadedKeys.first
                openAiTtsApiKey = loadedKeys.second
                cloudKeysLoaded = true
                ttsController.setCloudConfig(
                    com.linleon.reader.model.TtsCloudConfig(
                        geminiApiKey = loadedKeys.first,
                        geminiModel = initial.ttsGeminiModel,
                        geminiStylePrompt = initial.ttsGeminiStylePrompt,
                        geminiAutoFallbackModel = initial.ttsGeminiAutoFallbackModel,
                        geminiAutoFallbackOffline = initial.ttsGeminiAutoFallbackOffline,
                        openAiBaseUrl = initial.ttsOpenAiBaseUrl,
                        openAiApiKey = loadedKeys.second,
                        openAiModel = initial.ttsOpenAiModel,
                        openAiCustomVoice = initial.ttsOpenAiCustomVoice,
                    ),
                )
                ttsController.setAndroidEngine(initial.ttsEnginePackage)
                ttsController.setEngine(initial.ttsEngineType)
                ttsController.setMultilingualMode(initial.ttsMultilingualMode)
                ttsController.setStripQuotesAndSymbols(initial.ttsStripQuotesAndSymbols)
                ttsController.setLanguage(initial.ttsLanguageTag)
                ttsController.setVoice(initial.ttsVoiceId.orEmpty())
                ttsController.setSpeechRate(initial.ttsSpeechRate)
                ttsController.setPitch(initial.ttsPitch)
            }
            LaunchedEffect(
                cloudKeysLoaded,
                geminiTtsApiKey,
                openAiTtsApiKey,
                appSettings.ttsGeminiModel,
                appSettings.ttsGeminiStylePrompt,
                appSettings.ttsGeminiAutoFallbackModel,
                appSettings.ttsGeminiAutoFallbackOffline,
                appSettings.ttsOpenAiBaseUrl,
                appSettings.ttsOpenAiModel,
                appSettings.ttsOpenAiCustomVoice,
            ) {
                if (cloudKeysLoaded) {
                    ttsController.setCloudConfig(
                        com.linleon.reader.model.TtsCloudConfig(
                            geminiApiKey = geminiTtsApiKey,
                            geminiModel = appSettings.ttsGeminiModel,
                            geminiStylePrompt = appSettings.ttsGeminiStylePrompt,
                            geminiAutoFallbackModel = appSettings.ttsGeminiAutoFallbackModel,
                            geminiAutoFallbackOffline = appSettings.ttsGeminiAutoFallbackOffline,
                            openAiBaseUrl = appSettings.ttsOpenAiBaseUrl,
                            openAiApiKey = openAiTtsApiKey,
                            openAiModel = appSettings.ttsOpenAiModel,
                            openAiCustomVoice = appSettings.ttsOpenAiCustomVoice,
                        ),
                    )
                }
            }
            LaunchedEffect(appSettings.disabledDictionaryPackIds) {
                CustomDictionaryStore.setDisabledPackIds(appSettings.disabledDictionaryPackIds)
                ExternalDictionaryStore.setDisabledIds(appSettings.disabledDictionaryPackIds)
            }
            LaunchedEffect(
                appSettings.ttsAiDialogueEnabled,
                appSettings.ttsAiToneModulationEnabled,
                appSettings.ttsAiBackend,
                appSettings.ttsAiModelId,
                appSettings.ttsVoiceMale1Id,
                appSettings.ttsVoiceMale2Id,
                appSettings.ttsVoiceFemale1Id,
                appSettings.ttsVoiceFemale2Id,
            ) {
                ttsController.setDialogueConfig(appSettings.toTtsDialogueConfig())
            }
            LaunchedEffect(appSettings.epubBackgroundPreloadEnabled) {
                if (!appSettings.epubBackgroundPreloadEnabled) {
                    warmEpubPool.clear(this@MainActivity)
                }
            }
            ReaderTheme(
                darkTheme = isAppDark,
                oledBlack = appSettings.oledPureBlack,
                accentColorHex = appSettings.accentColorHex,
                extraDimAlpha = if (appSettings.extraDimEnabled) appSettings.sanitizedExtraDimLevel else 0f,
                nightWarmthLevel = if (appSettings.nightWarmthEnabled) appSettings.sanitizedNightWarmthLevel else 0f,
            ) {
                val appGlassConfig =
                    remember(appSettings) {
                        QuietGlassStyleConfig(
                            frostedBlurRadiusDp = appSettings.sanitizedOverlayFrostedBlurRadiusDp,
                            frostedDimLevel = appSettings.sanitizedOverlayFrostedDimLevel,
                            frostedTransparency = appSettings.sanitizedOverlayFrostedTransparency,
                            liquidBlurRadiusDp = appSettings.sanitizedOverlayLiquidBlurRadiusDp,
                            liquidDimLevel = appSettings.sanitizedOverlayLiquidDimLevel,
                            liquidTransparency = appSettings.sanitizedOverlayLiquidTransparency,
                            liquidRefractionHeightDp = appSettings.sanitizedOverlayLiquidRefractionHeightDp,
                            liquidRefraction = appSettings.sanitizedOverlayLiquidRefraction,
                            liquidDispersion = appSettings.sanitizedOverlayLiquidDispersion,
                            liquidHighlight = appSettings.sanitizedOverlayLiquidHighlight,
                            liquidLensRefractionHeightDp = appSettings.sanitizedOverlayLiquidLensRefractionHeightDp,
                            liquidLensRefraction = appSettings.sanitizedOverlayLiquidLensRefraction,
                            liquidLensDispersion = appSettings.sanitizedOverlayLiquidLensDispersion,
                            liquidLensHighlight = appSettings.sanitizedOverlayLiquidLensHighlight,
                            liquidWiggle = appSettings.sanitizedOverlayLiquidWiggle,
                            liquidCornerRadiusDp = appSettings.sanitizedOverlayLiquidCornerRadiusDp,
                            liquidLargeBlurRadiusDp = appSettings.sanitizedOverlayLiquidLargeBlurRadiusDp,
                            liquidLargeDimLevel = appSettings.sanitizedOverlayLiquidLargeDimLevel,
                            liquidLargeTransparency = appSettings.sanitizedOverlayLiquidLargeTransparency,
                            liquidLargeRefractionHeightDp = appSettings.sanitizedOverlayLiquidLargeRefractionHeightDp,
                            liquidLargeRefraction = appSettings.sanitizedOverlayLiquidLargeRefraction,
                            liquidLargeDispersion = appSettings.sanitizedOverlayLiquidLargeDispersion,
                            liquidLargeHighlight = appSettings.sanitizedOverlayLiquidLargeHighlight,
                            liquidLargeCornerRadiusDp = appSettings.sanitizedOverlayLiquidLargeCornerRadiusDp,
                            liquidPopupBlurRadiusDp = appSettings.sanitizedOverlayLiquidPopupBlurRadiusDp,
                            liquidPopupTintStrength = appSettings.sanitizedOverlayLiquidPopupTintStrength,
                            liquidPopupDimLevel = appSettings.sanitizedOverlayLiquidPopupDimLevel,
                            liquidPopupRefractionHeightDp = appSettings.sanitizedOverlayLiquidPopupRefractionHeightDp,
                            liquidPopupRefraction = appSettings.sanitizedOverlayLiquidPopupRefraction,
                            liquidPopupDispersion = appSettings.sanitizedOverlayLiquidPopupDispersion,
                            liquidPopupHighlight = appSettings.sanitizedOverlayLiquidPopupHighlight,
                            liquidPopupCornerRadiusDp = appSettings.sanitizedOverlayLiquidPopupCornerRadiusDp,
                            popupTintColor = parseGlassTintHex(appSettings.overlayLiquidPopupTintHex),
                            tintColor = parseGlassTintHex(appSettings.overlayGlassTintHex),
                            popupTintUseTheme = isThemeGlassTint(appSettings.overlayLiquidPopupTintHex),
                            tintUseTheme = isThemeGlassTint(appSettings.overlayGlassTintHex),
                        )
                    }
                val quietPopupOverlayState =
                    remember {
                        com.linleon.reader.core.ui.components
                            .QuietPopupOverlayState()
                    }
                val navHostBackdropState = rememberQuietGlassBackdropState()
                CompositionLocalProvider(
                    LocalCoverLightConfig provides appSettings.coverLightConfig,
                    LocalQuietGlassConfig provides appGlassConfig,
                    LocalQuietGlassEnabled provides
                        (appSettings.effectiveReaderOverlayGlassStyle != TtsPlayerGlassStyle.SOLID),
                    LocalQuietGlassLiquid provides
                        (appSettings.effectiveReaderOverlayGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS),
                    LocalQuietGlassBackdrop provides navHostBackdropState,
                    com.linleon.reader.core.ui.components.LocalQuietPopupOverlay provides quietPopupOverlayState,
                ) {
                    val navController = rememberNavController()
                    val scope = rememberCoroutineScope()
                    val appSnackbarHostState = remember { SnackbarHostState() }
                    val coldLaunchPrefs =
                        remember {
                            getSharedPreferences("cold_launch_hints", MODE_PRIVATE)
                        }
                    val cachedOpenLastBook =
                        remember {
                            coldLaunchPrefs.getBoolean("open_last_book_on_launch", false)
                        }
                    var autoOpenedLastBook by rememberSaveable { mutableStateOf(savedInstanceState != null) }
                    var readerFirstLoadDone by rememberSaveable { mutableStateOf(false) }
                    var mountLibraryHost by rememberSaveable {
                        mutableStateOf(savedInstanceState != null || !cachedOpenLastBook)
                    }
                    val exportBackupLauncher =
                        rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.CreateDocument("application/json"),
                        ) { uri ->
                            if (uri != null) {
                                scope.launch {
                                    val message =
                                        runCatching {
                                            val json = backupManager.exportToJson(BuildConfig.VERSION_NAME)
                                            withContext(Dispatchers.IO) {
                                                contentResolver.openOutputStream(uri)?.use { out ->
                                                    out.write(json.toByteArray(Charsets.UTF_8))
                                                } ?: error(getString(UiR.string.backup_open_dest_failed))
                                            }
                                            getString(UiR.string.backup_exported_json)
                                        }.getOrElse { err ->
                                            getString(UiR.string.backup_export_failed, err.message ?: "unknown error")
                                        }
                                    appSnackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
                                }
                            }
                        }
                    val importBackupLauncher =
                        rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.OpenDocument(),
                        ) { uri ->
                            if (uri != null) {
                                scope.launch {
                                    val message =
                                        runCatching {
                                            val json =
                                                withContext(Dispatchers.IO) {
                                                    contentResolver.openInputStream(uri)?.use { input ->
                                                        input.bufferedReader(Charsets.UTF_8).readText()
                                                    } ?: error(getString(UiR.string.backup_read_failed))
                                                }
                                            val msg = backupManager.importFromJson(json).toUserMessage()
                                            withContext(Dispatchers.IO) { pageSnapshotCache.clearAll() }
                                            warmEpubPool.clear(this@MainActivity)
                                            msg
                                        }.getOrElse { err ->
                                            getString(UiR.string.backup_import_failed, err.message ?: "invalid backup file")
                                        }
                                    appSnackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
                                }
                            }
                        }
                    val launchExportBackup: () -> Unit = {
                        exportBackupLauncher.launch("reader-backup-${LocalDate.now()}.json")
                    }
                    val launchImportBackup: () -> Unit = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                    var cacheSnapshotBytes by remember { mutableStateOf(0L) }
                    var cacheConvertedEpubBytes by remember { mutableStateOf(0L) }
                    var preloadedAiModelStates by remember { mutableStateOf<Map<String, LocalAiModelState>>(emptyMap()) }
                    var preloadedAiImportedModels by remember { mutableStateOf<List<LocalAiModelSpec>>(emptyList()) }
                    var preloadedLocalAiAvailability by remember { mutableStateOf<LocalAiAvailability?>(null) }
                    var preloadedLocalAiKey by remember { mutableStateOf<Pair<LocalAiBackend, String?>?>(null) }
                    val refreshCacheStats: () -> Unit = {
                        scope.launch(Dispatchers.IO) {
                            val snap = pageSnapshotCache.diskUsageBytes()
                            val conv = publicationSession.convertedEpubsCacheBytes()
                            withContext(Dispatchers.Main) {
                                cacheSnapshotBytes = snap
                                cacheConvertedEpubBytes = conv
                            }
                        }
                    }
                    val handleClearCache: () -> Unit = {
                        warmEpubPool.clear(this@MainActivity)
                        clearCustomFontUriCache()
                        clearTextureCaches()
                        scope.launch(Dispatchers.IO) {
                            com.linleon.reader.feature.library
                                .clearLibraryCoverCaches(this@MainActivity)
                            pageSnapshotCache.clearAll()
                            publicationSession.clearPublicationCache()
                            publicationSession.clearConvertedEpubsCache()
                            val snap = pageSnapshotCache.diskUsageBytes()
                            val conv = publicationSession.convertedEpubsCacheBytes()
                            withContext(Dispatchers.Main) {
                                cacheSnapshotBytes = snap
                                cacheConvertedEpubBytes = conv
                                appSnackbarHostState.showSnackbar(
                                    getString(UiR.string.settings_cache_cleared_feedback),
                                )
                            }
                        }
                    }
                    // Keep active tab above NavHost so opening/closing Settings sub-pages or books returns to the same tab.
                    var activeTab by rememberSaveable { mutableStateOf("library") }
                    var bookSourcesTab by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(BOOK_SOURCES_TAB_LOCAL) }
                    val coverBoundsRegistry = remember { BookCoverBoundsRegistry() }
                    val bookStageController = remember { BookStageController() }
                    var detailHeroFlight by remember { mutableStateOf<BookDetailHeroFlight?>(null) }
                    var detailHeroTargetBounds by remember { mutableStateOf<Rect?>(null) }
                    var pendingCloseToBookDetailId by remember { mutableStateOf<String?>(null) }
                    var reopenBookOnDetailExitId by remember { mutableStateOf<String?>(null) }
                    var reopenBookOnDetailExitHostRoute by remember { mutableStateOf(ROUTE_LIBRARY) }
                    var stageRootOrigin by remember { mutableStateOf(Offset.Zero) }
                    var stageRootSize by remember { mutableStateOf(IntSize.Zero) }
                    val currentBackStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = currentBackStackEntry?.destination?.route
                    var stageHostRoute by rememberSaveable { mutableStateOf(ROUTE_LIBRARY) }
                    var stageHostTab by rememberSaveable { mutableStateOf("library") }
                    val isStageOnTop =
                        isBookStageOnTop(
                            isBookMounted = bookStageController.isBookMounted,
                            currentRoute = currentRoute ?: ROUTE_LIBRARY,
                            stageHostRoute = stageHostRoute,
                            activeTab = activeTab,
                            stageHostTab = stageHostTab,
                            libraryRoute = ROUTE_LIBRARY,
                        ) ||
                            (bookStageController.isBookMounted && pendingCloseToBookDetailId != null)
                    val keepStageUnderNav =
                        shouldKeepBookStageVisibleUnderNav(
                            isBookMounted = bookStageController.isBookMounted,
                            isStageOnTop = isStageOnTop,
                            currentRoute = currentRoute,
                            stageHostRoute = stageHostRoute,
                            pendingCloseToBookDetail = pendingCloseToBookDetailId != null,
                        )
                    val switchTab: (String) -> Unit = { nextTab ->
                        if (nextTab != activeTab) {
                            if (bookStageController.phase == BookStagePhase.CLOSING) {
                                bookStageController.finishClosingImmediately(scope)
                            }
                            activeTab = nextTab
                        }
                    }
                    LaunchedEffect(currentRoute, activeTab, bookStageController.phase) {
                        if (bookStageController.phase == BookStagePhase.CLOSING && !isStageOnTop) {
                            bookStageController.finishClosingImmediately(scope)
                        }
                    }
                    LaunchedEffect(currentRoute, activeTab, appSettings.localAiBackend, appSettings.selectedLocalAiModelId) {
                        if (currentRoute == ROUTE_STORAGE_CACHE) {
                            refreshCacheStats()
                        } else if (
                            currentRoute == ROUTE_SETTINGS ||
                            (currentRoute == ROUTE_LIBRARY && activeTab == "settings")
                        ) {
                            delay(80L)
                            refreshCacheStats()
                            launch(Dispatchers.IO) { CustomDictionaryStore.preload(applicationContext) }
                            launch(Dispatchers.IO) { ExternalDictionaryStore.preload(applicationContext) }
                            launch(Dispatchers.IO) { prewarmAppIconVariant(applicationContext) }
                            launch(Dispatchers.IO) { ttsController.refreshVoices() }
                            launch(Dispatchers.IO) {
                                val backend = appSettings.localAiBackend
                                val modelId = appSettings.selectedLocalAiModelId
                                val states = localAiModelManager.modelStates.first()
                                val imported = localAiModelManager.importedModels.first()
                                val avail =
                                    localAiModelManager.availability(
                                        preferredBackend = backend,
                                        selectedModelId = modelId,
                                    )
                                withContext(Dispatchers.Main) {
                                    preloadedAiModelStates = states
                                    preloadedAiImportedModels = imported
                                    preloadedLocalAiAvailability = avail
                                    preloadedLocalAiKey = backend to modelId
                                }
                            }
                            val textures = appSettings.customBackgroundTextures
                            if (textures.isNotEmpty()) {
                                launch(Dispatchers.IO) {
                                    textures.forEach { tex ->
                                        CustomTextureStore.loadThumbnail(tex.lightFilePath)
                                        CustomTextureStore.loadThumbnail(tex.darkFilePath)
                                    }
                                }
                            }
                        }
                    }
                    var prefetchedSettings by remember { mutableStateOf<com.linleon.reader.model.ReaderSettings?>(null) }
                    // Optionally auto-open the most recently read local book directly on cold launch
                    // without flashing the Library screen or playing the book-open animation.
                    LaunchedEffect(Unit) {
                        if (!autoOpenedLastBook) {
                            val (initialSettings, lastBook) = coldLaunchPrefetch.await()
                            prefetchedSettings = initialSettings
                            coldLaunchPrefs.edit {
                                putBoolean("open_last_book_on_launch", initialSettings.openLastBookOnLaunch)
                            }
                            var openedDirectly = false
                            if (initialSettings.openLastBookOnLaunch && !bookStageController.isBookMounted && lastBook != null) {
                                stageHostRoute = ROUTE_LIBRARY
                                stageHostTab = "library"
                                scope.launch(Dispatchers.IO) {
                                    bookRepository.markOpened(lastBook.id, System.currentTimeMillis())
                                }
                                bookStageController.openImmediately(
                                    book = lastBook,
                                    speed = initialSettings.bookAnimationSpeed,
                                    scope = scope,
                                )
                                ColdLaunchPerf.mark("openImmediately")
                                openedDirectly = true
                            }
                            if (!openedDirectly) {
                                mountLibraryHost = true
                            }
                            autoOpenedLastBook = true
                        }
                    }
                    LaunchedEffect(prefetchedSettings != null, appSettings.openLastBookOnLaunch) {
                        if (prefetchedSettings != null) {
                            coldLaunchPrefs.edit {
                                putBoolean("open_last_book_on_launch", appSettings.openLastBookOnLaunch)
                            }
                        }
                    }
                    // Mount LibraryScreen quietly in the background after the auto-opened book finishes its first load.
                    LaunchedEffect(autoOpenedLastBook, readerFirstLoadDone, bookStageController.isBookMounted) {
                        if (autoOpenedLastBook && !mountLibraryHost) {
                            if (!bookStageController.isBookMounted) {
                                mountLibraryHost = true
                            } else if (readerFirstLoadDone) {
                                delay(150L)
                                ColdLaunchPerf.mark("mountLibraryHost")
                                mountLibraryHost = true
                            }
                        }
                    }
                    val hostView = LocalView.current
                    val stageDensity = androidx.compose.ui.platform.LocalDensity.current.density
                    var latestBookProgressMap by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
                    var latestBookmarkCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
                    // Accept new anchors while reading if the recents order changes under the reader.
                    coverBoundsRegistry.freezeUpdates = bookStageController.isTransitioning
                    val systemAnimatorDurationScale: () -> Float = {
                        runCatching {
                            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                        }.getOrDefault(1f).coerceAtLeast(0f)
                    }
                    val shouldReduceMotion: () -> Boolean = {
                        !appSettings.animateBookOpenTransition ||
                            systemAnimatorDurationScale() == 0f ||
                            (
                                appSettings.disableAnimationUnderSystemLoad &&
                                    readDeviceLoadTier(this@MainActivity) == com.linleon.reader.model.DeviceLoadTier.SEVERE
                            )
                    }
                    // Defer Room lastOpenedAt writes until the open animation settles at OPEN so
                    // the Library grid never re-sorts or recomposes underneath the opening cover.
                    var pendingMarkOpenedBookId by remember { mutableStateOf<com.linleon.reader.model.BookId?>(null) }
                    LaunchedEffect(bookStageController.phase, pendingMarkOpenedBookId) {
                        val bookId = pendingMarkOpenedBookId ?: return@LaunchedEffect
                        if (bookStageController.phase == BookStagePhase.OPEN) {
                            pendingMarkOpenedBookId = null
                            bookRepository.markOpened(bookId, System.currentTimeMillis())
                        } else if (bookStageController.phase == BookStagePhase.CLOSED) {
                            pendingMarkOpenedBookId = null
                        }
                    }
                    val openBookOnStage: (Book, String) -> Unit = { book, hostRoute ->
                        val canOpen =
                            !bookStageController.isTransitioning ||
                                bookStageController.phase == BookStagePhase.CLOSING
                        if (canOpen) {
                            stageHostRoute = hostRoute
                            stageHostTab = activeTab
                            val origin =
                                if (bookStageController.phase == BookStagePhase.CLOSING &&
                                    bookStageController.activeBook?.id == book.id
                                ) {
                                    bookStageController.activeOrigin
                                } else {
                                    coverBoundsRegistry.resolveOriginOrNull(
                                        bookId = book.id.value,
                                        stageRootOrigin = stageRootOrigin,
                                        stageWidthPx = stageRootSize.width.toFloat(),
                                        stageHeightPx = stageRootSize.height.toFloat(),
                                        density = stageDensity,
                                    )
                                }
                            hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            pendingMarkOpenedBookId = book.id
                            bookStageController.open(
                                book = book,
                                origin = origin,
                                speed = appSettings.bookAnimationSpeed,
                                reduceMotion = shouldReduceMotion(),
                                scope = scope,
                                baseDurationMs = appSettings.bookGridListDurationMs,
                            )
                        }
                    }
                    val beginScrubOpenBookOnStage: (Book, String) -> Unit = { book, hostRoute ->
                        val canOpen =
                            !bookStageController.isTransitioning ||
                                bookStageController.phase == BookStagePhase.CLOSING
                        if (canOpen) {
                            stageHostRoute = hostRoute
                            stageHostTab = activeTab
                            val origin =
                                coverBoundsRegistry.resolveOriginOrNull(
                                    bookId = book.id.value,
                                    stageRootOrigin = stageRootOrigin,
                                    stageWidthPx = stageRootSize.width.toFloat(),
                                    stageHeightPx = stageRootSize.height.toFloat(),
                                    density = stageDensity,
                                )
                            hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            bookStageController.beginInteractiveOpen(
                                book = book,
                                origin = origin,
                                speed = appSettings.bookAnimationSpeed,
                                reduceMotion = shouldReduceMotion(),
                                scope = scope,
                            )
                        }
                    }
                    val updateScrubOpenBookOnStage: (Float) -> Unit = { progress ->
                        bookStageController.updateInteractiveOpen(progress = progress, scope = scope)
                    }
                    val finishScrubOpenBookOnStage: (Book, Boolean) -> Unit = { book, commit ->
                        if (commit) {
                            pendingMarkOpenedBookId = book.id
                        }
                        bookStageController.finishInteractiveOpen(
                            commit = commit,
                            speed = appSettings.bookAnimationSpeed,
                            reduceMotion = shouldReduceMotion(),
                            scope = scope,
                            baseDurationMs = appSettings.bookGridListDurationMs,
                        )
                    }
                    val openBookWithStage: (Book) -> Unit = { book ->
                        val hostRoute =
                            if (bookStageController.phase == BookStagePhase.CLOSING) {
                                stageHostRoute
                            } else {
                                ROUTE_LIBRARY
                            }
                        openBookOnStage(book, hostRoute)
                    }
                    val closeBookWithStage: () -> Unit = {
                        mountLibraryHost = true
                        val closingBook = bookStageController.activeBook
                        val canClose =
                            closingBook != null &&
                                bookStageController.phase != BookStagePhase.CLOSING &&
                                bookStageController.phase != BookStagePhase.CLOSED
                        if (canClose) {
                            val latestOrigin =
                                if (bookStageController.phase == BookStagePhase.OPENING ||
                                    bookStageController.phase == BookStagePhase.SCRUBBING
                                ) {
                                    bookStageController.activeOrigin
                                } else {
                                    coverBoundsRegistry.resolveOriginOrNull(
                                        bookId = closingBook.id.value,
                                        stageRootOrigin = stageRootOrigin,
                                        stageWidthPx = stageRootSize.width.toFloat(),
                                        stageHeightPx = stageRootSize.height.toFloat(),
                                        density = stageDensity,
                                    )
                                }
                            captureActiveEpubSnapshot()
                            bookStageController.close(
                                latestOrigin = latestOrigin,
                                speed = appSettings.bookAnimationSpeed,
                                reduceMotion = shouldReduceMotion(),
                                scope = scope,
                                baseDurationMs = appSettings.bookGridListDurationMs,
                            )
                        }
                    }
                    val closeBookToBookDetail: (String) -> Unit = { targetBookId ->
                        val activeRoute = navController.currentBackStackEntry?.destination?.route
                        val activeDetailBookId = navController.currentBackStackEntry?.arguments?.getString(ARG_BOOK_ID)
                        if (activeRoute == ROUTE_BOOK_DETAIL && activeDetailBookId == targetBookId) {
                            reopenBookOnDetailExitId = null
                            closeBookWithStage()
                        } else {
                            mountLibraryHost = true
                            reopenBookOnDetailExitId = targetBookId
                            reopenBookOnDetailExitHostRoute = stageHostRoute
                            pendingCloseToBookDetailId = targetBookId
                            stageHostRoute = ROUTE_BOOK_DETAIL
                            navController.navigate("book_detail/$targetBookId")
                        }
                    }
                    LaunchedEffect(pendingCloseToBookDetailId) {
                        val pendingId = pendingCloseToBookDetailId ?: return@LaunchedEffect
                        delay(220L)
                        if (pendingCloseToBookDetailId == pendingId) {
                            pendingCloseToBookDetailId = null
                            closeBookWithStage()
                        }
                    }
                    LaunchedEffect(currentRoute, pendingCloseToBookDetailId) {
                        if (currentRoute != ROUTE_BOOK_DETAIL && pendingCloseToBookDetailId == null) {
                            reopenBookOnDetailExitId = null
                        }
                    }

                    val appGlassStyle = appSettings.effectiveReaderOverlayGlassStyle
                    val appGlassEnabled = appGlassStyle != TtsPlayerGlassStyle.SOLID
                    val appLiquidGlass = appGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS
                    val appGlassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
                    val tabBackdropState = rememberQuietGlassBackdropState()
                    var isLibraryMultiSelectActive by remember { mutableStateOf(false) }
                    val appGlassEnvironment =
                        remember(appGlassPolicy, appGlassEnabled, appLiquidGlass, navHostBackdropState) {
                            QuietGlassEnvironment(
                                windowKey = "main_activity",
                                capability = appGlassPolicy.toQuietGlassCapability(),
                                style = resolveQuietGlassStyleMode(appGlassEnabled, appLiquidGlass),
                                contentBackdrop = navHostBackdropState,
                                isMotionFrozen = false,
                            )
                        }

                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { coords ->
                                    stageRootOrigin = coords.boundsInRoot().topLeft
                                    stageRootSize = coords.size
                                },
                    ) {
                        // Dark backdrop behind the receding 0.935x library so no bright window frame leaks around edges.
                        if (isStageOnTop && appSettings.bookDepthEffectEnabled) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            alpha = if (bookStageController.shelfRecedeProgress() > 0.001f) 1f else 0f
                                        }.background(Color.Black),
                            )
                        }
                        if (mountLibraryHost) {
                            NavHost(
                                navController = navController,
                                startDestination = ROUTE_LIBRARY,
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .zIndex(if (keepStageUnderNav) 1f else 0f)
                                        .captureQuietGlassBackdrop(
                                            state = navHostBackdropState,
                                            enabled = appGlassEnabled,
                                            captureVitro = appLiquidGlass,
                                            captureFrosted = false,
                                            freezeSampling = false,
                                        ).bookshelfRecedeEffect(
                                            recedeProgressProvider = {
                                                if (isStageOnTop) bookStageController.shelfRecedeProgress() else 0f
                                            },
                                            depthEnabled = appSettings.bookDepthEffectEnabled,
                                            densityPx = stageDensity,
                                        ).drawWithContent {
                                            drawContent()
                                            if (isStageOnTop && appSettings.bookDepthEffectEnabled) {
                                                val scrimAlpha =
                                                    bookStageController.shelfRecedeProgress().coerceIn(0f, 1f) * 0.32f
                                                if (scrimAlpha > 0.001f) {
                                                    drawRect(color = Color.Black, alpha = scrimAlpha)
                                                }
                                            }
                                        },
                                enterTransition = {
                                    if (targetState.destination.route == ROUTE_BOOK_DETAIL && pendingCloseToBookDetailId != null) {
                                        EnterTransition.None
                                    } else if (targetState.destination.route == ROUTE_BOOK_DETAIL && detailHeroFlight != null) {
                                        fadeIn(animationSpec = tween(220))
                                    } else if (isPushAnimatedRoute(targetState.destination.route)) {
                                        slideInHorizontally(
                                            animationSpec = tween(PUSH_ANIM_MS, easing = PushAnimEasing),
                                            initialOffsetX = { it },
                                        )
                                    } else {
                                        EnterTransition.None
                                    }
                                },
                                exitTransition = {
                                    if (targetState.destination.route == ROUTE_BOOK_DETAIL && pendingCloseToBookDetailId != null) {
                                        ExitTransition.None
                                    } else if (targetState.destination.route == ROUTE_BOOK_DETAIL && detailHeroFlight != null) {
                                        fadeOut(animationSpec = tween(durationMillis = 220, delayMillis = 120))
                                    } else if (isPushAnimatedRoute(targetState.destination.route)) {
                                        if (keepStageUnderNav && initialState.destination.route == stageHostRoute) {
                                            ExitTransition.None
                                        } else {
                                            slideOutHorizontally(
                                                animationSpec = tween(PUSH_ANIM_MS, easing = PushAnimEasing),
                                                targetOffsetX = { -(it * PUSH_PARALLAX_FRACTION).toInt() },
                                            ) + fadeOut(animationSpec = tween(PUSH_FADE_MS), targetAlpha = PUSH_UNDERLAY_ALPHA)
                                        }
                                    } else {
                                        ExitTransition.None
                                    }
                                },
                                popEnterTransition = {
                                    if (isPushAnimatedRoute(initialState.destination.route)) {
                                        slideInHorizontally(
                                            animationSpec = tween(PUSH_ANIM_MS, easing = PushAnimEasing),
                                            initialOffsetX = { -(it * PUSH_PARALLAX_FRACTION).toInt() },
                                        ) + fadeIn(animationSpec = tween(PUSH_FADE_MS), initialAlpha = PUSH_UNDERLAY_ALPHA)
                                    } else {
                                        EnterTransition.None
                                    }
                                },
                                popExitTransition = {
                                    if (isPushAnimatedRoute(initialState.destination.route)) {
                                        slideOutHorizontally(
                                            animationSpec = tween(PUSH_ANIM_MS, easing = PushAnimEasing),
                                            targetOffsetX = { it },
                                        )
                                    } else {
                                        ExitTransition.None
                                    }
                                },
                            ) {
                                composable(ROUTE_LIBRARY) {
                                    LaunchedEffect(bookStageController.isBookMounted) {
                                        if (!bookStageController.isBookMounted) {
                                            activeNavigatorController = null
                                            activeTextNavigatorController = null
                                            activeComicNavigatorController = null
                                            activeReaderViewModel = null
                                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                            window.attributes =
                                                window.attributes.apply {
                                                    screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                                }
                                        }
                                    }

                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
                                    val tabMode = uiState.readerSettings.showLibraryBottomBar

                                    // If the user disables the current tab shortcut, bounce cleanly back to Library.
                                    LaunchedEffect(uiState.isLoading, tabMode, uiState.readerSettings.libraryBarItems) {
                                        if (!uiState.isLoading) {
                                            if (!tabMode) {
                                                activeTab = "library"
                                            } else if (activeTab != "library" && activeTab !in uiState.readerSettings.libraryBarItems) {
                                                activeTab = "library"
                                            }
                                        }
                                    }

                                    // Pre-warm AGSL shaders and the top visible Library books' standard-res PBR maps
                                    // once Library settles so opening a book from Library hits RAM on frame 0.
                                    val libraryContext = LocalContext.current
                                    val libraryCoverPalette = LocalReaderSemanticColors.current.coverPalette
                                    val libraryFallbackColors =
                                        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                                    val libraryLightConfig = LocalCoverLightConfig.current
                                    val prewarmCandidates =
                                        remember(uiState.books, uiState.isLoading) {
                                            if (uiState.isLoading) emptyList() else uiState.books.take(6)
                                        }
                                    LaunchedEffect(
                                        prewarmCandidates,
                                        uiState.readerSettings.bookCoverStyles,
                                        uiState.readerSettings.pageTurnStyle,
                                        libraryLightConfig,
                                        libraryCoverPalette,
                                        stageDensity,
                                    ) {
                                        if (prewarmCandidates.isEmpty()) return@LaunchedEffect
                                        delay(200L)
                                        withContext(Dispatchers.Default) {
                                            prewarmPbrCoverShader()
                                            prewarmPageLightingShader()
                                            prewarmPageTurnShader(uiState.readerSettings.pageTurnStyle)
                                        }
                                        for (candidate in prewarmCandidates) {
                                            if (bookStageController.isTransitioning) break
                                            val style = uiState.readerSettings.coverStyleFor(candidate.id.value)
                                            val needsPbr =
                                                candidate.format != BookFormat.PDF &&
                                                    (
                                                        style.renderMode == BookCoverRenderMode.GENERATED ||
                                                            candidate.effectiveCoverPath == null
                                                    )
                                            if (!needsPbr) continue
                                            val defaultPair =
                                                if (libraryCoverPalette.isEmpty()) {
                                                    libraryFallbackColors
                                                } else {
                                                    libraryCoverPalette[
                                                        candidate.id.value
                                                            .hashCode()
                                                            .mod(libraryCoverPalette.size),
                                                    ]
                                                }
                                            val customHex = style.sanitizedColorHex
                                            val paperColor =
                                                if (customHex != null) {
                                                    QuietReaderPalettes.parseHexColor(customHex)
                                                } else {
                                                    defaultPair.first
                                                }
                                            val autoInk =
                                                if (customHex != null) {
                                                    val inkHex = BookCoverColorPresets.contrastInkHex(customHex)
                                                    QuietReaderPalettes.parseHexColor(inkHex)
                                                } else {
                                                    defaultPair.second
                                                }
                                            val inkColor =
                                                style.sanitizedTextColorHex?.let {
                                                    QuietReaderPalettes.parseHexColor(it)
                                                } ?: autoInk
                                            prewarmPbrCover(
                                                context = libraryContext,
                                                book = candidate,
                                                bgColor = paperColor,
                                                fgColor = inkColor,
                                                coverStyle = style,
                                                density = stageDensity,
                                                lightConfig = libraryLightConfig,
                                                highRes = false,
                                            )
                                        }
                                    }

                                    androidx.activity.compose.BackHandler(
                                        enabled =
                                            currentRoute == ROUTE_LIBRARY &&
                                                !isStageOnTop &&
                                                activeTab != "library",
                                    ) {
                                        switchTab("library")
                                    }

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

                                    val libraryCallbacks =
                                        LibraryScreenCallbacks(
                                            onOpenBook = { book ->
                                                openBookWithStage(book)
                                            },
                                            onPickFile = {
                                                filePicker.launch(
                                                    arrayOf(
                                                        "application/epub+zip",
                                                        "application/pdf",
                                                        "application/vnd.comicbook+zip",
                                                        "application/x-cbz",
                                                        "text/plain",
                                                        "text/markdown",
                                                        "application/x-mobipocket-ebook",
                                                        "application/vnd.amazon.ebook",
                                                        "*/*",
                                                    ),
                                                )
                                            },
                                            onPickFolder = { folderPicker.launch(null) },
                                            onOpenFileScan = {
                                                bookSourcesTab = BOOK_SOURCES_TAB_LOCAL
                                                if (tabMode && "sources" in uiState.readerSettings.libraryBarItems) {
                                                    switchTab("sources")
                                                } else if (tabMode && "scan" in uiState.readerSettings.libraryBarItems) {
                                                    switchTab("scan")
                                                } else {
                                                    navController.navigate(ROUTE_SOURCES)
                                                }
                                            },
                                            onOpenFolderRules = {
                                                bookSourcesTab = BOOK_SOURCES_TAB_LOCAL
                                                navController.navigate(ROUTE_SOURCES)
                                            },
                                            onSelectFolderConfig = libraryViewModel::onSelectFolderConfig,
                                            onPreviewFolderScan = libraryViewModel::onPreviewFolderScan,
                                            onSaveAndScanFolder = libraryViewModel::onSaveAndScanFolder,
                                            onDeleteFolderConfig = libraryViewModel::onDeleteFolderConfig,
                                            onDismissFolderDialog = libraryViewModel::onDismissFolderDialog,
                                            onOpenAppSettings = {
                                                if (tabMode && "settings" in uiState.readerSettings.libraryBarItems) {
                                                    switchTab("settings")
                                                } else {
                                                    navController.navigate(ROUTE_SETTINGS)
                                                }
                                            },
                                            onDismissAppSettings = libraryViewModel::onDismissAppSettings,
                                            onSelectAppLanguage = { tag ->
                                                libraryViewModel.onSelectAppLanguage(tag)
                                                val locales =
                                                    if (tag.isBlank()) {
                                                        LocaleListCompat.getEmptyLocaleList()
                                                    } else {
                                                        LocaleListCompat.forLanguageTags(tag)
                                                    }
                                                AppCompatDelegate.setApplicationLocales(locales)
                                            },
                                            onToggleAutoCheckUpdates = libraryViewModel::onToggleAutoCheckUpdates,
                                            onToggleIncludeBetaUpdates = libraryViewModel::onToggleIncludeBetaUpdates,
                                            onCheckForUpdates = { libraryViewModel.onCheckForUpdates(silentIfUpToDate = false) },
                                            onOpenUpdateUrl = { url ->
                                                runCatching {
                                                    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                                                }
                                            },
                                            onOpenSources = {
                                                if (tabMode && "sources" in uiState.readerSettings.libraryBarItems) {
                                                    switchTab("sources")
                                                } else {
                                                    navController.navigate(ROUTE_SOURCES)
                                                }
                                            },
                                            onOpenToolbox = {
                                                if (tabMode && "toolbox" in uiState.readerSettings.libraryBarItems) {
                                                    switchTab("toolbox")
                                                } else {
                                                    navController.navigate(ROUTE_TOOLBOX)
                                                }
                                            },
                                            onOpenNotes = {
                                                navController.navigate(ROUTE_NOTES)
                                            },
                                            onOpenStats = {
                                                if (tabMode && "stats" in uiState.readerSettings.libraryBarItems) {
                                                    switchTab("stats")
                                                } else {
                                                    navController.navigate(ROUTE_STATS)
                                                }
                                            },
                                            onOpenSearch = {
                                                navController.navigate(ROUTE_SEARCH)
                                            },
                                            onOpenBookDetail = { book ->
                                                detailHeroFlight = null
                                                detailHeroTargetBounds = null
                                                navController.navigate("book_detail/${book.id.value}")
                                            },
                                            onOpenBookDetailWithHero = { book, sourceCoverBounds ->
                                                if (sourceCoverBounds != null && !shouldReduceMotion()) {
                                                    detailHeroTargetBounds = null
                                                    detailHeroFlight =
                                                        BookDetailHeroFlight(
                                                            book = book,
                                                            coverStyle = appSettings.coverStyleFor(book.id.value),
                                                            sourceBoundsInRoot = sourceCoverBounds,
                                                        )
                                                } else {
                                                    detailHeroFlight = null
                                                    detailHeroTargetBounds = null
                                                }
                                                navController.navigate("book_detail/${book.id.value}")
                                            },
                                            onSearchTextChanged = { text ->
                                                if (!bookStageController.isTransitioning) {
                                                    libraryViewModel.onSearchTextChanged(text)
                                                }
                                            },
                                            onSortOrderChanged = { order ->
                                                if (!bookStageController.isTransitioning) {
                                                    libraryViewModel.onSortOrderChanged(order)
                                                }
                                            },
                                            onCollectionSelected = { id ->
                                                if (!bookStageController.isTransitioning) {
                                                    libraryViewModel.onCollectionSelected(id)
                                                }
                                            },
                                            onToggleViewMode = {
                                                if (!bookStageController.isTransitioning) {
                                                    libraryViewModel.onToggleViewMode()
                                                }
                                            },
                                            onSetTitleBarMode = libraryViewModel::onSetLibraryTitleBarMode,
                                            onCreateCollection = libraryViewModel::onCreateCollection,
                                            onSaveMetadata = libraryViewModel::onSaveMetadataOverride,
                                            onSetCollections = libraryViewModel::onSetBookCollections,
                                            onRefreshBook = libraryViewModel::onRefreshBook,
                                            onRemoveBook = libraryViewModel::onRemoveFromLibrary,
                                            onDeleteBookFromDisk = libraryViewModel::onDeleteFromDisk,
                                            onDownloadBook = libraryViewModel::onDownloadBook,
                                            onDismissStatus = libraryViewModel::onDismissStatus,
                                        )
                                    LaunchedEffect(uiState.bookProgressMap, uiState.bookmarkCounts) {
                                        latestBookProgressMap = uiState.bookProgressMap
                                        latestBookmarkCounts = uiState.bookmarkCounts
                                    }
                                    val libraryTransitionHooks = bookStageController.buildLibraryTransitionHooks()
                                    val requestAllFilesAccess: () -> Unit = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                            runCatching {
                                                val action = Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
                                                val intent =
                                                    Intent(action).apply {
                                                        data = "package:$packageName".toUri()
                                                    }
                                                startActivity(intent)
                                            }.onFailure {
                                                runCatching {
                                                    startActivity(
                                                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    alpha = if (keepStageUnderNav && stageHostRoute == ROUTE_LIBRARY) 0f else 1f
                                                },
                                    ) {
                                        if (!tabMode) {
                                            LibraryScreen(
                                                modifier = Modifier.onPlaced { coverBoundsRegistry.shelfRoot = it },
                                                state = uiState,
                                                callbacks = libraryCallbacks,
                                                isTabMode = false,
                                                transitionHooks = libraryTransitionHooks,
                                                onRegisterLaunchAnchor = coverBoundsRegistry::register,
                                                onMultiSelectChanged = { isLibraryMultiSelectActive = it },
                                            )
                                        } else {
                                            val tabStateHolder = rememberSaveableStateHolder()
                                            val tabContentKey = "$ROUTE_LIBRARY:$activeTab"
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
                                            val sourcesState by sourcesViewModel.uiState.collectAsStateWithLifecycle()

                                            val isFloatingBar = uiState.readerSettings.floatingLibraryBottomBar
                                            val showBottomNav = !isLibraryMultiSelectActive || activeTab != "library"
                                            val renderTabContent: @Composable () -> Unit = {
                                                tabStateHolder.SaveableStateProvider(tabContentKey) {
                                                    when (activeTab) {
                                                        "collections" -> {
                                                            com.linleon.reader.feature.library.CollectionsTabScreen(
                                                                collections = uiState.collections,
                                                                books = uiState.books,
                                                                onSelectCollection = { id ->
                                                                    libraryViewModel.onCollectionSelected(id)
                                                                    switchTab("library")
                                                                },
                                                                onCreateCollection = libraryViewModel::onCreateCollection,
                                                            )
                                                        }
                                                        "sources", "scan" -> {
                                                            LaunchedEffect(activeTab) {
                                                                if (activeTab == "scan") {
                                                                    bookSourcesTab = BOOK_SOURCES_TAB_LOCAL
                                                                }
                                                            }
                                                            var allFilesGranted by remember {
                                                                mutableStateOf(SafBookImporter.hasAllFilesAccess())
                                                            }
                                                            val lifecycleOwner = LocalLifecycleOwner.current
                                                            DisposableEffect(lifecycleOwner) {
                                                                val observer =
                                                                    LifecycleEventObserver { _, event ->
                                                                        if (event == Lifecycle.Event.ON_RESUME) {
                                                                            allFilesGranted = SafBookImporter.hasAllFilesAccess()
                                                                        }
                                                                    }
                                                                lifecycleOwner.lifecycle.addObserver(observer)
                                                                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                                                            }
                                                            val authorCount =
                                                                remember(uiState.books) {
                                                                    uiState.books
                                                                        .map { book -> book.effectiveAuthor.trim() }
                                                                        .filter { name -> name.isNotEmpty() }
                                                                        .distinct()
                                                                        .size
                                                                }
                                                            BookSourcesScreen(
                                                                fileScanState =
                                                                    FileScanUiState(
                                                                        settings = uiState.readerSettings,
                                                                        folders = uiState.folderScanConfigs,
                                                                        totalDocuments = uiState.books.size,
                                                                        totalAuthors = authorCount,
                                                                        activeScanTasks = if (uiState.isImporting) 1 else 0,
                                                                        scanProgress = uiState.scanProgress,
                                                                        hasAllFilesAccess = allFilesGranted,
                                                                        statusMessage = uiState.statusMessage ?: uiState.errorMessage,
                                                                        scanFeedback = uiState.scanFeedback,
                                                                    ),
                                                                fileScanCallbacks =
                                                                    FileScanScreenCallbacks(
                                                                        onBack = { switchTab("library") },
                                                                        onStartScan = libraryViewModel::onStartDeltaScan,
                                                                        onCancelScan = libraryViewModel::onCancelScan,
                                                                        onAddFolder = { folderPicker.launch(null) },
                                                                        onRescanFolder = libraryViewModel::onRescanFolder,
                                                                        onToggleFolderEnabled = libraryViewModel::onToggleFolderEnabled,
                                                                        onRemoveFolder = libraryViewModel::onDeleteFolderConfig,
                                                                        onRequestAllFilesAccess = requestAllFilesAccess,
                                                                        onUpdateSettings = libraryViewModel::onUpdateScanSettings,
                                                                        onDismissStatus = libraryViewModel::onDismissStatus,
                                                                    ),
                                                                sourcesState = sourcesState,
                                                                sourcesCallbacks =
                                                                    SourcesScreenCallbacks(
                                                                        onBack = {
                                                                            if (!sourcesViewModel.navigateUp()) {
                                                                                switchTab("library")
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
                                                                        onOpenPublicCatalog = sourcesViewModel::openPublicCatalog,
                                                                        onOpenEntry = sourcesViewModel::openEntry,
                                                                        onPauseDownload = sourcesViewModel::pauseDownload,
                                                                        onCancelDownload = sourcesViewModel::cancelDownload,
                                                                        onLoadNextPage = sourcesViewModel::loadNextPage,
                                                                        onSearchQueryChanged = sourcesViewModel::onSearchQueryChanged,
                                                                        onSubmitSearch = sourcesViewModel::submitSearch,
                                                                        onDismissStatus = sourcesViewModel::dismissStatus,
                                                                        onNavigateToBreadcrumb = sourcesViewModel::navigateToBreadcrumb,
                                                                    ),
                                                                selectedTab = bookSourcesTab,
                                                                onSelectTab = { bookSourcesTab = it },
                                                                onBack = { switchTab("library") },
                                                                showBackButton = false,
                                                            )
                                                        }
                                                        "toolbox" -> {
                                                            com.linleon.reader.feature.library.ToolboxScreen(
                                                                books = uiState.books,
                                                                showBackButton = false,
                                                                bookProgressMap = uiState.bookProgressMap,
                                                                onBack = { switchTab("library") },
                                                                onBookConverted = { bookId, path, size ->
                                                                    bookRepository.updateDownloadState(
                                                                        bookId = bookId,
                                                                        state = com.linleon.reader.model.DownloadState.LOCAL,
                                                                        progress = 1f,
                                                                        localFilePath = path,
                                                                        fileSizeBytes = size,
                                                                    )
                                                                },
                                                                onImportConvertedEpub = { book ->
                                                                    bookRepository.upsertBookPreservingOverrides(book)
                                                                },
                                                                onRemoveDuplicateBook = { bookId ->
                                                                    bookRepository.removeFromLibrary(bookId)
                                                                },
                                                            )
                                                        }
                                                        "stats" -> {
                                                            val allBookmarks by bookmarkRepository
                                                                .observeAllBookmarks()
                                                                .collectAsStateWithLifecycle(
                                                                    initialValue = emptyList(),
                                                                )
                                                            val allDailyStats by readingStatsRepository
                                                                .observeAllDailyStats()
                                                                .collectAsStateWithLifecycle(
                                                                    initialValue = emptyList(),
                                                                )
                                                            com.linleon.reader.feature.library.ReadingStatsScreen(
                                                                books = uiState.books,
                                                                bookmarks = allBookmarks,
                                                                bookProgressMap = uiState.bookProgressMap,
                                                                dailyStats = allDailyStats,
                                                                coverStyleFor = uiState.readerSettings::coverStyleFor,
                                                                showBackButton = false,
                                                                trackingEnabled = uiState.readerSettings.trackReadingStats,
                                                                onToggleTracking = { enabled ->
                                                                    libraryViewModel.onUpdateScanSettings {
                                                                        it.copy(
                                                                            trackReadingStats = enabled,
                                                                        )
                                                                    }
                                                                },
                                                                idleTimeoutMinutes =
                                                                    uiState.readerSettings.sanitizedReadingStatsIdleTimeoutMinutes,
                                                                onSelectIdleTimeoutMinutes = { minutes ->
                                                                    libraryViewModel.onUpdateScanSettings {
                                                                        it.copy(readingStatsIdleTimeoutMinutes = minutes)
                                                                    }
                                                                },
                                                                onBack = { switchTab("library") },
                                                                onOpenBook = { book ->
                                                                    openBookWithStage(book)
                                                                },
                                                            )
                                                        }
                                                        "settings" -> {
                                                            SettingsScreen(
                                                                showBackButton = false,
                                                                selectedLanguageTag = uiState.appLanguageTag,
                                                                bookCount = uiState.books.size,
                                                                folderCount = uiState.folderScanConfigs.size,
                                                                updateState = uiState.updateState,
                                                                onBack = { switchTab("library") },
                                                                onOpenFileScan = {
                                                                    if ("sources" in uiState.readerSettings.libraryBarItems) {
                                                                        switchTab("sources")
                                                                    } else if ("scan" in uiState.readerSettings.libraryBarItems) {
                                                                        switchTab("scan")
                                                                    } else {
                                                                        navController.navigate(ROUTE_SOURCES)
                                                                    }
                                                                },
                                                                onSelectLanguage = { tag ->
                                                                    libraryViewModel.onSelectAppLanguage(tag)
                                                                    val locales =
                                                                        if (tag.isBlank()) {
                                                                            LocaleListCompat.getEmptyLocaleList()
                                                                        } else {
                                                                            LocaleListCompat.forLanguageTags(tag)
                                                                        }
                                                                    AppCompatDelegate.setApplicationLocales(locales)
                                                                },
                                                                onToggleAutoCheckUpdates = libraryViewModel::onToggleAutoCheckUpdates,
                                                                onCheckForUpdates = {
                                                                    libraryViewModel.onCheckForUpdates(
                                                                        silentIfUpToDate = false,
                                                                    )
                                                                },
                                                                onOpenUpdateUrl = { url ->
                                                                    runCatching {
                                                                        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                                                                    }
                                                                },
                                                                accentColorHex = uiState.readerSettings.accentColorHex,
                                                                onUpdateAccentColor = libraryViewModel::onUpdateAccentColor,
                                                                settings = uiState.readerSettings,
                                                                onUpdateSettings = libraryViewModel::onUpdateScanSettings,
                                                                onOpenTtsSettings = {
                                                                    navController.navigate(ROUTE_TTS_SETTINGS)
                                                                },
                                                                onOpenLocalAiSettings = {
                                                                    navController.navigate(ROUTE_LOCAL_AI_SETTINGS)
                                                                },
                                                                onOpenThemeStudio = {
                                                                    navController.navigate(ROUTE_THEME_STUDIO)
                                                                },
                                                                onOpenLibrarySettings = {
                                                                    navController.navigate(ROUTE_LIBRARY_SETTINGS)
                                                                },
                                                                onOpenGlassSettings = {
                                                                    navController.navigate(ROUTE_OVERLAY_GLASS_SETTINGS)
                                                                },
                                                                onOpenBackupRestore = {
                                                                    navController.navigate(ROUTE_BACKUP_RESTORE)
                                                                },
                                                                onOpenReaderDefaults = {
                                                                    navController.navigate(ROUTE_READER_DEFAULTS)
                                                                },
                                                                onOpenReaderLayoutStudio = {
                                                                    navController.navigate(ROUTE_READER_LAYOUT_STUDIO)
                                                                },
                                                                onOpenTxtSettings = {
                                                                    navController.navigate(ROUTE_TXT_SETTINGS)
                                                                },
                                                                onOpenGestureStudio = {
                                                                    navController.navigate(ROUTE_GESTURE_STUDIO)
                                                                },
                                                                onOpenDictionarySettings = {
                                                                    navController.navigate(ROUTE_DICTIONARY_SETTINGS)
                                                                },
                                                                onOpenNotes = {
                                                                    navController.navigate(ROUTE_NOTES)
                                                                },
                                                                onOpenReadingStats = {
                                                                    navController.navigate(ROUTE_STATS)
                                                                },
                                                                onOpenToolbox = {
                                                                    navController.navigate(ROUTE_TOOLBOX)
                                                                },
                                                                onOpenStorageCache = {
                                                                    navController.navigate(ROUTE_STORAGE_CACHE)
                                                                },
                                                                onOpenAbout = {
                                                                    navController.navigate(ROUTE_ABOUT)
                                                                },
                                                                onOpenDeveloperOptions = {
                                                                    navController.navigate(ROUTE_DEVELOPER_OPTIONS)
                                                                },
                                                                onExportBackup = launchExportBackup,
                                                                onImportBackup = launchImportBackup,
                                                                cacheSnapshotBytes = cacheSnapshotBytes,
                                                                cacheConvertedEpubBytes = cacheConvertedEpubBytes,
                                                                onClearCache = handleClearCache,
                                                                localAiAvailability =
                                                                    preloadedLocalAiAvailability?.takeIf {
                                                                        preloadedLocalAiKey ==
                                                                            (
                                                                                uiState.readerSettings.localAiBackend to
                                                                                    uiState.readerSettings.selectedLocalAiModelId
                                                                            )
                                                                    },
                                                            )
                                                        }
                                                        else -> {
                                                            LibraryScreen(
                                                                modifier = Modifier.onPlaced { coverBoundsRegistry.shelfRoot = it },
                                                                state = uiState,
                                                                callbacks = libraryCallbacks,
                                                                isTabMode = true,
                                                                transitionHooks = libraryTransitionHooks,
                                                                onRegisterLaunchAnchor = coverBoundsRegistry::register,
                                                                onMultiSelectChanged = { isLibraryMultiSelectActive = it },
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            if (isFloatingBar) {
                                                var floatingBarHeightPx by remember { mutableStateOf(0) }
                                                val barSnapshotLayer = rememberGraphicsLayer()
                                                val barSnapshotRecorded = remember { booleanArrayOf(false) }
                                                val barSnapshotSize = remember { arrayOf(IntSize.Zero) }
                                                val shouldFreezeGlassBarState = rememberUpdatedState(isStageOnTop && appGlassEnabled)
                                                val floatingBarClearance =
                                                    if (showBottomNav) {
                                                        if (floatingBarHeightPx > 0) {
                                                            with(androidx.compose.ui.platform.LocalDensity.current) {
                                                                floatingBarHeightPx.toDp()
                                                            }
                                                        } else {
                                                            FLOATING_BOTTOM_BAR_FALLBACK_CLEARANCE_DP.dp
                                                        }
                                                    } else {
                                                        0.dp
                                                    }
                                                Box(modifier = Modifier.fillMaxSize()) {
                                                    Box(
                                                        modifier =
                                                            Modifier
                                                                .fillMaxSize()
                                                                .captureQuietGlassBackdrop(
                                                                    state = tabBackdropState,
                                                                    enabled = appGlassEnabled && showBottomNav,
                                                                    captureVitro = appLiquidGlass && showBottomNav,
                                                                    captureFrosted = appGlassEnabled && !appLiquidGlass && showBottomNav,
                                                                    freezeSampling = false,
                                                                ).background(
                                                                    androidx.compose.material3.MaterialTheme.colorScheme.background,
                                                                ),
                                                    ) {
                                                        CompositionLocalProvider(
                                                            LocalFloatingBottomBarClearance provides floatingBarClearance,
                                                            LocalQuietGlassEnvironment provides appGlassEnvironment,
                                                        ) {
                                                            renderTabContent()
                                                        }
                                                    }
                                                    if (showBottomNav) {
                                                        // Keep LibraryBottomBar mounted across book open/close transitions so Vitro's
                                                        // GlassNode, AppearanceFollower (whose darkness animatable defaults to 0f / light),
                                                        // BackdropNode, and resolved adaptive ink are never torn down and re-sampled.
                                                        // Only the draw phase replays the recorded GPU RenderNode while a book is on top.
                                                        CompositionLocalProvider(
                                                            LocalQuietGlassBackdrop provides tabBackdropState,
                                                            LocalQuietGlassEnabled provides appGlassEnabled,
                                                            LocalQuietGlassLiquid provides appLiquidGlass,
                                                            LocalQuietGlassEnvironment provides appGlassEnvironment,
                                                        ) {
                                                            com.linleon.reader.feature.library.LibraryBottomBar(
                                                                enabledItems = uiState.readerSettings.libraryBarItems,
                                                                activeKey = activeTab,
                                                                floatingPill = true,
                                                                onLibrary = { switchTab("library") },
                                                                onCollections = { switchTab("collections") },
                                                                onSources = { switchTab("sources") },
                                                                onScan = { switchTab("scan") },
                                                                onToolbox = { switchTab("toolbox") },
                                                                onStats = { switchTab("stats") },
                                                                onSettings = { switchTab("settings") },
                                                                modifier =
                                                                    Modifier
                                                                        .align(Alignment.BottomCenter)
                                                                        .onSizeChanged { size ->
                                                                            floatingBarHeightPx = size.height
                                                                        }.drawWithContent {
                                                                            if (appGlassEnabled && size.width > 0f && size.height > 0f) {
                                                                                val currentSize =
                                                                                    IntSize(
                                                                                        kotlin.math.round(size.width).toInt(),
                                                                                        kotlin.math.round(size.height).toInt(),
                                                                                    )
                                                                                if (
                                                                                    shouldFreezeGlassBarState.value &&
                                                                                    barSnapshotRecorded[0] &&
                                                                                    barSnapshotSize[0] == currentSize
                                                                                ) {
                                                                                    drawLayer(barSnapshotLayer)
                                                                                } else {
                                                                                    barSnapshotLayer.record {
                                                                                        this@drawWithContent.drawContent()
                                                                                    }
                                                                                    barSnapshotRecorded[0] = true
                                                                                    barSnapshotSize[0] = currentSize
                                                                                    drawLayer(barSnapshotLayer)
                                                                                }
                                                                            } else {
                                                                                barSnapshotRecorded[0] = false
                                                                                barSnapshotSize[0] = IntSize.Zero
                                                                                drawContent()
                                                                            }
                                                                        },
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
                                                androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxSize()) {
                                                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                                        renderTabContent()
                                                    }
                                                    if (showBottomNav) {
                                                        com.linleon.reader.feature.library.LibraryBottomBar(
                                                            enabledItems = uiState.readerSettings.libraryBarItems,
                                                            activeKey = activeTab,
                                                            floatingPill = false,
                                                            onLibrary = { switchTab("library") },
                                                            onCollections = { switchTab("collections") },
                                                            onSources = { switchTab("sources") },
                                                            onScan = { switchTab("scan") },
                                                            onToolbox = { switchTab("toolbox") },
                                                            onStats = { switchTab("stats") },
                                                            onSettings = { switchTab("settings") },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                composable(ROUTE_SETTINGS) {
                                    val parentEntry =
                                        remember(it) {
                                            navController.getBackStackEntry(ROUTE_LIBRARY)
                                        }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()

                                    SettingsScreen(
                                        selectedLanguageTag = uiState.appLanguageTag,
                                        bookCount = uiState.books.size,
                                        folderCount = uiState.folderScanConfigs.size,
                                        updateState = uiState.updateState,
                                        onBack = { navController.popBackStack() },
                                        onOpenFileScan = { navController.navigate(ROUTE_SOURCES) },
                                        onSelectLanguage = { tag ->
                                            libraryViewModel.onSelectAppLanguage(tag)
                                            val locales =
                                                if (tag.isBlank()) {
                                                    LocaleListCompat.getEmptyLocaleList()
                                                } else {
                                                    LocaleListCompat.forLanguageTags(tag)
                                                }
                                            AppCompatDelegate.setApplicationLocales(locales)
                                        },
                                        onToggleAutoCheckUpdates = libraryViewModel::onToggleAutoCheckUpdates,
                                        onCheckForUpdates = { libraryViewModel.onCheckForUpdates(silentIfUpToDate = false) },
                                        onOpenUpdateUrl = { url ->
                                            runCatching {
                                                startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                                            }
                                        },
                                        accentColorHex = uiState.readerSettings.accentColorHex,
                                        onUpdateAccentColor = libraryViewModel::onUpdateAccentColor,
                                        settings = uiState.readerSettings,
                                        onUpdateSettings = libraryViewModel::onUpdateScanSettings,
                                        onOpenTtsSettings = {
                                            navController.navigate(ROUTE_TTS_SETTINGS)
                                        },
                                        onOpenLocalAiSettings = {
                                            navController.navigate(ROUTE_LOCAL_AI_SETTINGS)
                                        },
                                        onOpenThemeStudio = {
                                            navController.navigate(ROUTE_THEME_STUDIO)
                                        },
                                        onOpenLibrarySettings = {
                                            navController.navigate(ROUTE_LIBRARY_SETTINGS)
                                        },
                                        onOpenGlassSettings = {
                                            navController.navigate(ROUTE_OVERLAY_GLASS_SETTINGS)
                                        },
                                        onOpenBackupRestore = {
                                            navController.navigate(ROUTE_BACKUP_RESTORE)
                                        },
                                        onOpenReaderDefaults = {
                                            navController.navigate(ROUTE_READER_DEFAULTS)
                                        },
                                        onOpenReaderLayoutStudio = {
                                            navController.navigate(ROUTE_READER_LAYOUT_STUDIO)
                                        },
                                        onOpenTxtSettings = {
                                            navController.navigate(ROUTE_TXT_SETTINGS)
                                        },
                                        onOpenGestureStudio = {
                                            navController.navigate(ROUTE_GESTURE_STUDIO)
                                        },
                                        onOpenDictionarySettings = {
                                            navController.navigate(ROUTE_DICTIONARY_SETTINGS)
                                        },
                                        onOpenNotes = {
                                            navController.navigate(ROUTE_NOTES)
                                        },
                                        onOpenReadingStats = {
                                            navController.navigate(ROUTE_STATS)
                                        },
                                        onOpenToolbox = {
                                            navController.navigate(ROUTE_TOOLBOX)
                                        },
                                        onOpenStorageCache = {
                                            navController.navigate(ROUTE_STORAGE_CACHE)
                                        },
                                        onOpenAbout = {
                                            navController.navigate(ROUTE_ABOUT)
                                        },
                                        onOpenDeveloperOptions = {
                                            navController.navigate(ROUTE_DEVELOPER_OPTIONS)
                                        },
                                        onExportBackup = launchExportBackup,
                                        onImportBackup = launchImportBackup,
                                        cacheSnapshotBytes = cacheSnapshotBytes,
                                        cacheConvertedEpubBytes = cacheConvertedEpubBytes,
                                        onClearCache = handleClearCache,
                                        localAiAvailability =
                                            preloadedLocalAiAvailability?.takeIf {
                                                preloadedLocalAiKey ==
                                                    (uiState.readerSettings.localAiBackend to uiState.readerSettings.selectedLocalAiModelId)
                                            },
                                    )
                                }

                                composable(ROUTE_NOTES) {
                                    val allBookmarks by bookmarkRepository.observeAllBookmarks().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val allBooks by bookRepository.observeBooks().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val booksById = remember(allBooks) { allBooks.associateBy { it.id.value } }
                                    NotesScreen(
                                        bookmarks = allBookmarks,
                                        booksById = booksById,
                                        onBack = { navController.popBackStack() },
                                        onOpenBookmark = { bm ->
                                            scope.launch {
                                                val prog = LocatorCodec.decode(bm.locatorJson)?.totalProgression ?: bm.progression
                                                progressRepository.saveProgress(
                                                    ReadingProgress(
                                                        bookId = bm.bookId,
                                                        locatorJson = bm.locatorJson,
                                                        progression = prog,
                                                        updatedAtEpochMs = System.currentTimeMillis(),
                                                    ),
                                                )
                                                pageSnapshotCache.invalidate(bm.bookId.value)
                                                bookRepository.getBook(bm.bookId)?.let { targetBook ->
                                                    navController.popBackStack(ROUTE_LIBRARY, inclusive = false)
                                                    openBookWithStage(targetBook)
                                                }
                                            }
                                        },
                                        onUpdateBookmark = { bm, kind, noteText ->
                                            scope.launch {
                                                bookmarkRepository.addBookmark(
                                                    bm.copy(
                                                        chapterTitle =
                                                            BookmarkNoteCodec.encodeChapterTitle(
                                                                kind = kind,
                                                                chapterTitle = BookmarkNoteCodec.displayChapter(bm),
                                                                noteText = noteText,
                                                            ),
                                                    ),
                                                )
                                            }
                                        },
                                        onDeleteBookmark = { id ->
                                            scope.launch {
                                                bookmarkRepository.deleteBookmark(id)
                                            }
                                        },
                                    )
                                }

                                composable(ROUTE_SEARCH) {
                                    val allBooks by bookRepository.observeBooks().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val allBookmarks by bookmarkRepository.observeAllBookmarks().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val allProgress by progressRepository.observeAllProgress().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val progressMap =
                                        remember(allProgress) {
                                            allProgress.associate { it.bookId.value to it.progression }
                                        }
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    alpha = if (keepStageUnderNav && stageHostRoute == ROUTE_SEARCH) 0f else 1f
                                                },
                                    ) {
                                        com.linleon.reader.feature.library.LibrarySearchScreen(
                                            books = allBooks,
                                            bookmarks = allBookmarks,
                                            bookProgressMap = progressMap,
                                            recentSearches = appSettings.recentSearches,
                                            coverStyleFor = appSettings::coverStyleFor,
                                            onBack = { navController.popBackStack() },
                                            onOpenBook = { book ->
                                                openBookOnStage(book, ROUTE_SEARCH)
                                            },
                                            onOpenBookDetail = { book ->
                                                navController.navigate("book_detail/${book.id.value}")
                                            },
                                            onOpenBookmark = { bm ->
                                                scope.launch {
                                                    val prog = LocatorCodec.decode(bm.locatorJson)?.totalProgression ?: bm.progression
                                                    progressRepository.saveProgress(
                                                        ReadingProgress(
                                                            bookId = bm.bookId,
                                                            locatorJson = bm.locatorJson,
                                                            progression = prog,
                                                            updatedAtEpochMs = System.currentTimeMillis(),
                                                        ),
                                                    )
                                                    pageSnapshotCache.invalidate(bm.bookId.value)
                                                    bookRepository.getBook(bm.bookId)?.let { targetBook ->
                                                        openBookOnStage(targetBook, ROUTE_SEARCH)
                                                    }
                                                }
                                            },
                                            onRecordRecentSearch = { rawQuery ->
                                                val cleaned = rawQuery.trim()
                                                if (cleaned.isNotEmpty()) {
                                                    scope.launch {
                                                        settingsRepository.update { cur ->
                                                            val next =
                                                                (
                                                                    listOf(cleaned) +
                                                                        cur.recentSearches.filterNot {
                                                                            it.equals(
                                                                                cleaned,
                                                                                ignoreCase = true,
                                                                            )
                                                                        }
                                                                ).take(8)
                                                            cur.copy(recentSearches = next)
                                                        }
                                                    }
                                                }
                                            },
                                            onRemoveRecentSearch = { target ->
                                                scope.launch {
                                                    settingsRepository.update { cur ->
                                                        cur.copy(recentSearches = cur.recentSearches.filterNot { it == target })
                                                    }
                                                }
                                            },
                                            onClearRecentSearches = {
                                                scope.launch {
                                                    settingsRepository.update { cur ->
                                                        cur.copy(recentSearches = emptyList())
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }

                                composable(ROUTE_STATS) {
                                    val allBooks by bookRepository.observeBooks().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val allBookmarks by bookmarkRepository.observeAllBookmarks().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val allProgress by progressRepository.observeAllProgress().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val allDailyStats by readingStatsRepository.observeAllDailyStats().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    val progressMap =
                                        remember(allProgress) {
                                            allProgress.associate { it.bookId.value to it.progression }
                                        }
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    alpha = if (keepStageUnderNav && stageHostRoute == ROUTE_STATS) 0f else 1f
                                                },
                                    ) {
                                        com.linleon.reader.feature.library.ReadingStatsScreen(
                                            books = allBooks,
                                            bookmarks = allBookmarks,
                                            bookProgressMap = progressMap,
                                            dailyStats = allDailyStats,
                                            coverStyleFor = appSettings::coverStyleFor,
                                            trackingEnabled = appSettings.trackReadingStats,
                                            onToggleTracking = { enabled ->
                                                scope.launch {
                                                    settingsRepository.update { it.copy(trackReadingStats = enabled) }
                                                }
                                            },
                                            idleTimeoutMinutes = appSettings.sanitizedReadingStatsIdleTimeoutMinutes,
                                            onSelectIdleTimeoutMinutes = { minutes ->
                                                scope.launch {
                                                    settingsRepository.update { it.copy(readingStatsIdleTimeoutMinutes = minutes) }
                                                }
                                            },
                                            onBack = { navController.popBackStack() },
                                            onOpenBook = { book ->
                                                openBookOnStage(book, ROUTE_STATS)
                                            },
                                        )
                                    }
                                }

                                composable(
                                    route = ROUTE_BOOK_DETAIL,
                                    arguments = listOf(navArgument(ARG_BOOK_ID) { type = NavType.StringType }),
                                ) { entry ->
                                    val targetBookId = entry.arguments?.getString(ARG_BOOK_ID)
                                    val parentEntry = remember(entry) { navController.getBackStackEntry(ROUTE_LIBRARY) }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
                                    val targetBook = uiState.books.firstOrNull { it.id.value == targetBookId }
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    alpha = if (keepStageUnderNav && stageHostRoute == ROUTE_BOOK_DETAIL) 0f else 1f
                                                },
                                    ) {
                                        if (targetBook != null) {
                                            val handleDetailExit: () -> Unit = {
                                                if (reopenBookOnDetailExitId == targetBook.id.value) {
                                                    val returnHostRoute = reopenBookOnDetailExitHostRoute
                                                    reopenBookOnDetailExitId = null
                                                    pendingCloseToBookDetailId = null
                                                    openBookOnStage(targetBook, returnHostRoute)
                                                    navController.popBackStack()
                                                } else {
                                                    navController.popBackStack()
                                                }
                                            }
                                            androidx.activity.compose.BackHandler(
                                                enabled =
                                                    reopenBookOnDetailExitId == targetBook.id.value &&
                                                        !bookStageController.isBookMounted,
                                                onBack = handleDetailExit,
                                            )
                                            BookDetailScreen(
                                                book = targetBook,
                                                collections = uiState.collections,
                                                coverStyle = uiState.readerSettings.coverStyleFor(targetBook.id.value),
                                                onBack = handleDetailExit,
                                                onOpenBook = { book ->
                                                    reopenBookOnDetailExitId = null
                                                    openBookOnStage(book, ROUTE_BOOK_DETAIL)
                                                },
                                                onDownloadBook = libraryViewModel::onDownloadBook,
                                                onUpdateCoverStyle = { style ->
                                                    libraryViewModel.onUpdateScanSettings { cur ->
                                                        val next =
                                                            if (style.isDefault) {
                                                                cur.bookCoverStyles - targetBook.id.value
                                                            } else {
                                                                cur.bookCoverStyles + (targetBook.id.value to style)
                                                            }
                                                        cur.copy(bookCoverStyles = next)
                                                    }
                                                },
                                                onSaveMetadata = libraryViewModel::onSaveMetadataOverride,
                                                onSetCollections = libraryViewModel::onSetBookCollections,
                                                onCreateCollection = libraryViewModel::onCreateCollection,
                                                onRefreshBook = libraryViewModel::onRefreshBook,
                                                onRemoveBook = { bookId ->
                                                    if (reopenBookOnDetailExitId == bookId.value) {
                                                        reopenBookOnDetailExitId = null
                                                    }
                                                    libraryViewModel.onRemoveFromLibrary(bookId)
                                                },
                                                onDeleteBookFromDisk = { book ->
                                                    if (reopenBookOnDetailExitId == book.id.value) {
                                                        reopenBookOnDetailExitId = null
                                                    }
                                                    libraryViewModel.onDeleteFromDisk(book)
                                                },
                                                bookmarkCount = uiState.bookmarkCounts[targetBook.id.value] ?: 0,
                                                bookProgress = uiState.bookProgressMap[targetBook.id.value] ?: 0.0,
                                                spineShowFormat = uiState.readerSettings.librarySpineShowFormat,
                                                spineShowRibbons = uiState.readerSettings.librarySpineShowRibbons,
                                                modifier = Modifier.onPlaced { coverBoundsRegistry.shelfRoot = it },
                                                developerOptionsEnabled = uiState.readerSettings.developerOptionsEnabled,
                                                showPbrVisuals = uiState.readerSettings.developerPbrVisualsEnabled,
                                                pomEnabled = uiState.readerSettings.pbrPomEnabled,
                                                isHeroHidden =
                                                    detailHeroFlight?.book?.id == targetBook.id ||
                                                        (
                                                            isStageOnTop &&
                                                                bookStageController.activeBook?.id == targetBook.id &&
                                                                !bookStageController.useFallbackAnimation
                                                        ),
                                                onRegisterLaunchAnchor = { anchor ->
                                                    coverBoundsRegistry.register(anchor)
                                                    if (detailHeroFlight?.book?.id?.value == anchor.bookId &&
                                                        anchor.boundsInRoot.width > 0f &&
                                                        anchor.boundsInRoot.height > 0f
                                                    ) {
                                                        detailHeroTargetBounds = anchor.boundsInRoot
                                                    }
                                                    if (pendingCloseToBookDetailId == anchor.bookId &&
                                                        anchor.boundsInRoot.width > 0f &&
                                                        anchor.boundsInRoot.height > 0f
                                                    ) {
                                                        pendingCloseToBookDetailId = null
                                                        closeBookWithStage()
                                                    }
                                                },
                                                onBeginScrubOpen = { book ->
                                                    beginScrubOpenBookOnStage(book, ROUTE_BOOK_DETAIL)
                                                },
                                                onUpdateScrubOpen = updateScrubOpenBookOnStage,
                                                onEndScrubOpen = { commit ->
                                                    finishScrubOpenBookOnStage(targetBook, commit)
                                                },
                                                lightConfig = uiState.readerSettings.coverLightConfig,
                                                onUpdateLightConfig = { cfg ->
                                                    libraryViewModel.onUpdateScanSettings {
                                                        it.copy(
                                                            coverLightX = cfg.x,
                                                            coverLightY = cfg.y,
                                                            coverLightZ = cfg.z,
                                                            coverLightIntensity = cfg.intensity,
                                                            coverLightWarmth = cfg.warmth,
                                                        )
                                                    }
                                                },
                                            )
                                        } else {
                                            LaunchedEffect(targetBookId) {
                                                navController.popBackStack()
                                            }
                                        }
                                    }
                                }

                                composable(ROUTE_DICTIONARY_SETTINGS) {
                                    DictionarySettingsScreen(
                                        languageTag = appSettings.appLanguageTag,
                                        disabledPackIds = appSettings.disabledDictionaryPackIds,
                                        onTogglePackEnabled = { packId, enabled ->
                                            scope.launch {
                                                settingsRepository.update { cur ->
                                                    val next =
                                                        if (enabled) {
                                                            cur.disabledDictionaryPackIds - packId
                                                        } else {
                                                            cur.disabledDictionaryPackIds + packId
                                                        }
                                                    cur.copy(disabledDictionaryPackIds = next)
                                                }
                                            }
                                        },
                                        pinnedExternalAppIds = appSettings.pinnedExternalDictionaryAppIds,
                                        externalAppsConfigured = appSettings.externalDictionaryAppsConfigured,
                                        externalAppPlacements = appSettings.externalDictionaryAppPlacements,
                                        onToggleExternalAppPinned = { appId, enabled, currentEffectiveIds ->
                                            scope.launch {
                                                settingsRepository.update { cur ->
                                                    val base =
                                                        if (cur.externalDictionaryAppsConfigured) {
                                                            cur.pinnedExternalDictionaryAppIds
                                                        } else {
                                                            currentEffectiveIds
                                                        }
                                                    val next = if (enabled) base + appId else base - appId
                                                    cur.copy(
                                                        pinnedExternalDictionaryAppIds = next,
                                                        externalDictionaryAppsConfigured = true,
                                                    )
                                                }
                                            }
                                        },
                                        onSetExternalAppPlacement = { appId, placement ->
                                            scope.launch {
                                                settingsRepository.update { cur ->
                                                    val nextPlacements =
                                                        if (placement == com.linleon.reader.model.ExternalDictionaryPlacement.BOTH) {
                                                            cur.externalDictionaryAppPlacements - appId
                                                        } else {
                                                            cur.externalDictionaryAppPlacements + (appId to placement)
                                                        }
                                                    cur.copy(externalDictionaryAppPlacements = nextPlacements)
                                                }
                                            }
                                        },
                                        preferredDefinitionLanguage = appSettings.preferredDefinitionLanguage,
                                        onSetPreferredDefinitionLanguage = { langCode ->
                                            scope.launch {
                                                settingsRepository.update { cur ->
                                                    cur.copy(preferredDefinitionLanguage = langCode)
                                                }
                                            }
                                        },
                                        dictionaryPackLanguages = appSettings.dictionaryPackLanguages,
                                        onSetDictionaryPackLanguage = { packId, langCode ->
                                            scope.launch {
                                                settingsRepository.update { cur ->
                                                    val updated = cur.dictionaryPackLanguages.toMutableMap()
                                                    if (langCode.isBlank()) {
                                                        updated.remove(packId)
                                                    } else {
                                                        updated[packId] = langCode
                                                    }
                                                    cur.copy(dictionaryPackLanguages = updated)
                                                }
                                            }
                                        },
                                        onBack = { navController.popBackStack() },
                                    )
                                }

                                composable(ROUTE_OVERLAY_GLASS_SETTINGS) {
                                    OverlayGlassSettingsScreen(
                                        settings = appSettings,
                                        onUpdateSettings = { transform ->
                                            scope.launch {
                                                settingsRepository.update(transform)
                                            }
                                        },
                                        onBack = { navController.popBackStack() },
                                    )
                                }

                                composable(ROUTE_LIBRARY_SETTINGS) {
                                    val parentEntry =
                                        remember(it) {
                                            navController.getBackStackEntry(ROUTE_LIBRARY)
                                        }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()

                                    LibrarySettingsScreen(
                                        settings = uiState.readerSettings,
                                        books = uiState.books,
                                        bookProgressMap = uiState.bookProgressMap,
                                        onBack = { navController.popBackStack() },
                                        onUpdateSettings = libraryViewModel::onUpdateScanSettings,
                                    )
                                }

                                composable(ROUTE_BACKUP_RESTORE) {
                                    val parentEntry =
                                        remember(it) {
                                            navController.getBackStackEntry(ROUTE_LIBRARY)
                                        }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()

                                    BackupRestoreScreen(
                                        bookCount = uiState.books.size,
                                        folderCount = uiState.folderScanConfigs.size,
                                        savedThemeCount = uiState.readerSettings.savedThemePresets.size,
                                        onBack = { navController.popBackStack() },
                                        onExportBackup = launchExportBackup,
                                        onImportBackup = launchImportBackup,
                                    )
                                }

                                composable(ROUTE_ABOUT) {
                                    val parentEntry =
                                        remember(it) {
                                            navController.getBackStackEntry(ROUTE_LIBRARY)
                                        }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()

                                    AboutScreen(
                                        updateState = uiState.updateState,
                                        onBack = { navController.popBackStack() },
                                        onToggleAutoCheckUpdates = libraryViewModel::onToggleAutoCheckUpdates,
                                        onToggleIncludeBetaUpdates = libraryViewModel::onToggleIncludeBetaUpdates,
                                        onCheckForUpdates = { libraryViewModel.onCheckForUpdates(silentIfUpToDate = false) },
                                        onOpenUpdateUrl = { url ->
                                            runCatching {
                                                startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                                            }
                                        },
                                        developerOptionsEnabled = uiState.readerSettings.developerOptionsEnabled,
                                        onToggleDeveloperOptions = { enabled ->
                                            libraryViewModel.onUpdateScanSettings { cur ->
                                                cur.copy(developerOptionsEnabled = enabled)
                                            }
                                        },
                                        appIconPreview = { aliasSuffix, tileModifier ->
                                            AppIconPreviewTile(
                                                aliasSuffix = aliasSuffix,
                                                modifier = tileModifier,
                                                splitAutoPreview = false,
                                            )
                                        },
                                    )
                                }

                                composable(ROUTE_TOOLBOX) {
                                    val parentEntry =
                                        remember(it) {
                                            navController.getBackStackEntry(ROUTE_LIBRARY)
                                        }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
                                    com.linleon.reader.feature.library.ToolboxScreen(
                                        books = uiState.books,
                                        showBackButton = true,
                                        bookProgressMap = uiState.bookProgressMap,
                                        onBack = { navController.popBackStack() },
                                        onBookConverted = { bookId, path, size ->
                                            bookRepository.updateDownloadState(
                                                bookId = bookId,
                                                state = com.linleon.reader.model.DownloadState.LOCAL,
                                                progress = 1f,
                                                localFilePath = path,
                                                fileSizeBytes = size,
                                            )
                                        },
                                        onImportConvertedEpub = { book ->
                                            bookRepository.upsertBookPreservingOverrides(book)
                                        },
                                        onRemoveDuplicateBook = { bookId ->
                                            bookRepository.removeFromLibrary(bookId)
                                        },
                                    )
                                }

                                composable(ROUTE_READER_DEFAULTS) {
                                    ReaderDefaultsStudioScreen(
                                        settings = appSettings,
                                        onBack = { navController.popBackStack() },
                                        onUpdateSettings = { transform ->
                                            scope.launch { settingsRepository.update(transform) }
                                        },
                                        onOpenThemeStudio = {
                                            navController.navigate(ROUTE_THEME_STUDIO)
                                        },
                                        onOpenGestureStudio = {
                                            navController.navigate(ROUTE_GESTURE_STUDIO)
                                        },
                                        onOpenLayoutStudio = {
                                            navController.navigate(ROUTE_READER_LAYOUT_STUDIO)
                                        },
                                    )
                                }

                                composable(ROUTE_READER_LAYOUT_STUDIO) {
                                    ReaderLayoutStudioScreen(
                                        settings = appSettings,
                                        onBack = { navController.popBackStack() },
                                        onUpdateSettings = { transform ->
                                            scope.launch { settingsRepository.update(transform) }
                                        },
                                        onOpenGestureStudio = {
                                            navController.navigate(ROUTE_GESTURE_STUDIO)
                                        },
                                    )
                                }

                                composable(ROUTE_TXT_SETTINGS) {
                                    TxtSettingsScreen(
                                        settings = appSettings,
                                        onBack = { navController.popBackStack() },
                                        onUpdateSettings = { transform ->
                                            scope.launch { settingsRepository.update(transform) }
                                        },
                                    )
                                }

                                composable(ROUTE_GESTURE_STUDIO) {
                                    GestureStudioScreen(
                                        settings = appSettings,
                                        onBack = { navController.popBackStack() },
                                        onUpdateSettings = { transform ->
                                            scope.launch { settingsRepository.update(transform) }
                                        },
                                    )
                                }

                                composable(
                                    route = ROUTE_THEME_STUDIO_PATTERN,
                                    arguments =
                                        listOf(
                                            navArgument(ARG_BOOK_ID) {
                                                type = NavType.StringType
                                                nullable = true
                                                defaultValue = null
                                            },
                                        ),
                                ) {
                                    val targetBookId =
                                        it.arguments?.getString(ARG_BOOK_ID)?.takeIf { id -> id.isNotBlank() }
                                    val parentEntry =
                                        remember(it) {
                                            navController.getBackStackEntry(ROUTE_LIBRARY)
                                        }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
                                    val effectiveSettings =
                                        remember(uiState.readerSettings, targetBookId) {
                                            uiState.readerSettings.effectiveThemeForBook(targetBookId)
                                        }

                                    ThemeStudioScreen(
                                        settings = effectiveSettings,
                                        accentColorHex = effectiveSettings.accentColorHex,
                                        onBack = { navController.popBackStack() },
                                        onUpdateAccentColor = { hex ->
                                            if (targetBookId != null) {
                                                libraryViewModel.onUpdateScanSettings { current ->
                                                    val updated =
                                                        current
                                                            .effectiveThemeForBook(targetBookId)
                                                            .copy(accentColorHex = hex)
                                                    current.withBookThemeOverride(
                                                        targetBookId,
                                                        BookThemeOverride.fromSettings(updated),
                                                    )
                                                }
                                            } else {
                                                libraryViewModel.onUpdateAccentColor(hex)
                                            }
                                        },
                                        onUpdateSettings = { transform ->
                                            if (targetBookId != null) {
                                                libraryViewModel.onUpdateScanSettings { current ->
                                                    val updated = transform(current.effectiveThemeForBook(targetBookId))
                                                    current
                                                        .copy(
                                                            readerThemeMode = updated.readerThemeMode,
                                                            followSystemTheme = updated.followSystemTheme,
                                                            appThemeMode = updated.appThemeMode,
                                                            extraDimEnabled = updated.extraDimEnabled,
                                                            extraDimLevel = updated.extraDimLevel,
                                                            nightWarmthEnabled = updated.nightWarmthEnabled,
                                                            nightWarmthLevel = updated.nightWarmthLevel,
                                                            savedThemePresets = updated.savedThemePresets,
                                                            customBackgroundTextures = updated.customBackgroundTextures,
                                                        ).withBookThemeOverride(
                                                            targetBookId,
                                                            BookThemeOverride.fromSettings(updated),
                                                        )
                                                }
                                            } else {
                                                libraryViewModel.onUpdateScanSettings(transform)
                                            }
                                        },
                                        appIconPreview = { aliasSuffix, tileModifier ->
                                            AppIconPreviewTile(aliasSuffix = aliasSuffix, modifier = tileModifier)
                                        },
                                    )
                                }

                                composable(ROUTE_LOCAL_AI_SETTINGS) {
                                    val modelStates by localAiModelManager.modelStates.collectAsStateWithLifecycle(
                                        initialValue = preloadedAiModelStates,
                                    )
                                    val importedModels by localAiModelManager.importedModels.collectAsStateWithLifecycle(
                                        initialValue = preloadedAiImportedModels,
                                    )
                                    var aiCloudApiKey by remember { mutableStateOf("") }
                                    var aiCloudApiKeyLoaded by remember { mutableStateOf(false) }
                                    LaunchedEffect(Unit) {
                                        aiCloudApiKey =
                                            withContext(Dispatchers.IO) {
                                                runCatching {
                                                    credentialVault.getSecret(
                                                        com.linleon.reader.ai.LocalAiModelStore.AI_CLOUD_API_KEY_ID,
                                                    )
                                                }.getOrNull().orEmpty()
                                            }
                                        aiCloudApiKeyLoaded = true
                                    }
                                    val checkingLabel = stringResource(UiR.string.about_checking)
                                    val currentAiKey = appSettings.localAiBackend to appSettings.selectedLocalAiModelId
                                    var availability by remember {
                                        mutableStateOf(
                                            if (preloadedLocalAiKey == currentAiKey && preloadedLocalAiAvailability != null) {
                                                preloadedLocalAiAvailability!!
                                            } else {
                                                LocalAiAvailability(
                                                    isAvailable = false,
                                                    activeLabel = checkingLabel,
                                                    isChecking = true,
                                                )
                                            },
                                        )
                                    }
                                    LaunchedEffect(
                                        appSettings.localAiBackend,
                                        appSettings.selectedLocalAiModelId,
                                        modelStates,
                                        importedModels,
                                        aiCloudApiKeyLoaded,
                                        aiCloudApiKey,
                                    ) {
                                        val resolved =
                                            localAiModelManager.availability(
                                                preferredBackend = appSettings.localAiBackend,
                                                selectedModelId = appSettings.selectedLocalAiModelId,
                                            )
                                        availability = resolved
                                        preloadedLocalAiAvailability = resolved
                                        preloadedLocalAiKey = appSettings.localAiBackend to appSettings.selectedLocalAiModelId
                                    }
                                    val modelPicker =
                                        rememberLauncherForActivityResult(
                                            contract = ActivityResultContracts.OpenDocument(),
                                        ) { uri ->
                                            uri?.let {
                                                scope.launch {
                                                    val result = localAiModelManager.importLocalModel(it.toString())
                                                    result.onSuccess { spec ->
                                                        settingsRepository.update { cur ->
                                                            cur.copy(selectedLocalAiModelId = spec.id)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    LocalAiSettingsScreen(
                                        selectedBackend = appSettings.localAiBackend,
                                        selectedModelId = appSettings.selectedLocalAiModelId,
                                        availability = availability,
                                        modelStates = modelStates,
                                        importedModels = importedModels,
                                        aiApiBaseUrl = appSettings.aiApiBaseUrl,
                                        aiApiModel = appSettings.aiApiModel,
                                        aiCloudApiKey = aiCloudApiKey,
                                        onBack = { navController.popBackStack() },
                                        onSelectBackend = { backend ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(localAiBackend = backend) }
                                            }
                                        },
                                        onSelectModel = { modelId ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(selectedLocalAiModelId = modelId) }
                                            }
                                        },
                                        onDownloadModel = { spec ->
                                            scope.launch {
                                                localAiModelManager.downloadModel(spec).onSuccess {
                                                    settingsRepository.update { cur ->
                                                        cur.copy(selectedLocalAiModelId = spec.id)
                                                    }
                                                }
                                            }
                                        },
                                        onCancelDownload = { modelId ->
                                            localAiModelManager.cancelDownload(modelId)
                                        },
                                        onDeleteModel = { modelId ->
                                            scope.launch {
                                                localAiModelManager.deleteModel(modelId)
                                                if (appSettings.selectedLocalAiModelId == modelId) {
                                                    settingsRepository.update { cur ->
                                                        cur.copy(selectedLocalAiModelId = null)
                                                    }
                                                }
                                            }
                                        },
                                        onImportModelFile = {
                                            modelPicker.launch(arrayOf("*/*"))
                                        },
                                        onSaveAiApiKey = { key ->
                                            val trimmed = key.trim()
                                            scope.launch {
                                                withContext(Dispatchers.IO) {
                                                    runCatching {
                                                        if (trimmed.isBlank()) {
                                                            credentialVault.deleteSecret(
                                                                com.linleon.reader.ai.LocalAiModelStore.AI_CLOUD_API_KEY_ID,
                                                            )
                                                        } else {
                                                            credentialVault.saveSecret(
                                                                com.linleon.reader.ai.LocalAiModelStore.AI_CLOUD_API_KEY_ID,
                                                                trimmed,
                                                            )
                                                        }
                                                    }
                                                }
                                                aiCloudApiKey = trimmed
                                            }
                                        },
                                        onChangeAiApiBaseUrl = { url ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(aiApiBaseUrl = url.trim()) }
                                            }
                                        },
                                        onChangeAiApiModel = { model ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(aiApiModel = model.trim()) }
                                            }
                                        },
                                    )
                                }

                                composable(ROUTE_TTS_SETTINGS) {
                                    val ttsState by ttsController.state.collectAsStateWithLifecycle(initialValue = TtsUiState())
                                    val allBooks by bookRepository.observeBooks().collectAsStateWithLifecycle(
                                        initialValue = emptyList(),
                                    )
                                    var castRevision by remember { androidx.compose.runtime.mutableIntStateOf(0) }
                                    var bookCasts by remember { mutableStateOf<List<TtsBookCastSummary>>(emptyList()) }
                                    LaunchedEffect(allBooks, castRevision, ttsState.bookCast) {
                                        bookCasts =
                                            withContext(Dispatchers.IO) {
                                                allBooks.mapNotNull { book ->
                                                    val cast = ttsController.getBookCast(book.id)
                                                    if (cast.isNotEmpty()) {
                                                        TtsBookCastSummary(
                                                            bookId = book.id,
                                                            bookTitle = book.effectiveTitle,
                                                            cast = cast,
                                                        )
                                                    } else {
                                                        null
                                                    }
                                                }
                                            }
                                    }
                                    val modelStates by localAiModelManager.modelStates.collectAsStateWithLifecycle(
                                        initialValue = preloadedAiModelStates,
                                    )
                                    val importedModels by localAiModelManager.importedModels.collectAsStateWithLifecycle(
                                        initialValue = preloadedAiImportedModels,
                                    )
                                    val installedAiModels =
                                        remember(modelStates, importedModels) {
                                            (com.linleon.reader.model.LocalAiCatalog.models + importedModels).filter {
                                                modelStates[it.id]?.isInstalled == true
                                            }
                                        }
                                    val lifecycleOwner = LocalLifecycleOwner.current
                                    LaunchedEffect(Unit) {
                                        withContext(Dispatchers.IO) {
                                            ttsController.refreshVoices()
                                        }
                                    }
                                    DisposableEffect(lifecycleOwner) {
                                        val observer =
                                            LifecycleEventObserver { _, event ->
                                                if (event == Lifecycle.Event.ON_RESUME) {
                                                    scope.launch(Dispatchers.IO) {
                                                        ttsController.refreshVoices()
                                                    }
                                                }
                                            }
                                        lifecycleOwner.lifecycle.addObserver(observer)
                                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                                    }
                                    TtsSettingsScreen(
                                        state = ttsState,
                                        onBack = { navController.popBackStack() },
                                        onSetLanguage = { tag ->
                                            ttsController.setLanguage(tag)
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsLanguageTag = tag, ttsVoiceId = null) }
                                            }
                                        },
                                        onSetVoice = { voiceId ->
                                            ttsController.setVoice(voiceId)
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsVoiceId = voiceId.ifBlank { null }) }
                                            }
                                        },
                                        onSetMultilingualMode = { enabled ->
                                            ttsController.setMultilingualMode(enabled)
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsMultilingualMode = enabled) }
                                            }
                                        },
                                        onSetStripQuotesAndSymbols = { enabled ->
                                            ttsController.setStripQuotesAndSymbols(enabled)
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsStripQuotesAndSymbols = enabled) }
                                            }
                                        },
                                        doubleTapToJumpSentence = appSettings.ttsDoubleTapToJumpSentence,
                                        onSetDoubleTapToJumpSentence = { enabled ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsDoubleTapToJumpSentence = enabled) }
                                            }
                                        },
                                        ttsOverlayBlurEnabled = appSettings.ttsOverlayBlurEnabled,
                                        onSetTtsOverlayBlurEnabled = { enabled ->
                                            scope.launch {
                                                settingsRepository.update {
                                                    it.copy(
                                                        ttsOverlayBlurEnabled = enabled,
                                                        ttsPlayerGlassStyle =
                                                            if (enabled) TtsPlayerGlassStyle.FROSTED else TtsPlayerGlassStyle.SOLID,
                                                    )
                                                }
                                            }
                                        },
                                        ttsPlayerGlassStyle = appSettings.effectiveTtsPlayerGlassStyle,
                                        developerOptionsEnabled = appSettings.developerOptionsEnabled,
                                        onSetTtsPlayerGlassStyle = { style ->
                                            scope.launch {
                                                settingsRepository.update {
                                                    it.copy(
                                                        ttsPlayerGlassStyle = style,
                                                        ttsOverlayBlurEnabled = style != TtsPlayerGlassStyle.SOLID,
                                                    )
                                                }
                                            }
                                        },
                                        ttsPlayerDimLevel = appSettings.sanitizedTtsPlayerDimLevel,
                                        onSetTtsPlayerDimLevel = { dim ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsPlayerDimLevel = dim) }
                                            }
                                        },
                                        ttsLiquidGlassDimLevel = appSettings.sanitizedTtsLiquidGlassDimLevel,
                                        onSetTtsLiquidGlassDimLevel = { dim ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsLiquidGlassDimLevel = dim) }
                                            }
                                        },
                                        ttsLiquidGlassCornerRadiusDp = appSettings.sanitizedTtsLiquidGlassCornerRadiusDp,
                                        onSetTtsLiquidGlassCornerRadiusDp = { radius ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsLiquidGlassCornerRadiusDp = radius) }
                                            }
                                        },
                                        ttsPlayerTransparency = appSettings.sanitizedTtsPlayerTransparency,
                                        onSetTtsPlayerTransparency = { transparency ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsPlayerTransparency = transparency) }
                                            }
                                        },
                                        ttsPlayerBlurRadiusDp = appSettings.sanitizedTtsPlayerBlurRadiusDp,
                                        onSetTtsPlayerBlurRadiusDp = { blur ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsPlayerBlurRadiusDp = blur) }
                                            }
                                        },
                                        ttsPlayerDepth = appSettings.sanitizedTtsPlayerDepth,
                                        onSetTtsPlayerDepth = { depth ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsPlayerDepth = depth) }
                                            }
                                        },
                                        ttsPlayerShadow = appSettings.sanitizedTtsPlayerShadow,
                                        onSetTtsPlayerShadow = { shadow ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsPlayerShadow = shadow) }
                                            }
                                        },
                                        onSetRate = { rate ->
                                            ttsController.setSpeechRate(rate)
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsSpeechRate = rate) }
                                            }
                                        },
                                        onSetPitch = { pitch ->
                                            ttsController.setPitch(pitch)
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsPitch = pitch) }
                                            }
                                        },
                                        onSetSleepTimer = ttsController::setSleepTimerMinutes,
                                        onPreviewVoice = ttsController::previewVoice,
                                        onStopPreview = ttsController::stop,
                                        onRefreshVoices = { scope.launch(Dispatchers.IO) { ttsController.refreshVoices() } },
                                        onSetAndroidEngine = { pkg ->
                                            ttsController.setAndroidEngine(pkg)
                                            scope.launch {
                                                settingsRepository.update {
                                                    it.copy(ttsEnginePackage = pkg?.ifBlank { null }, ttsVoiceId = null)
                                                }
                                            }
                                        },
                                        onSetEngine = { engine ->
                                            ttsController.setEngine(engine)
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsEngineType = engine) }
                                            }
                                        },
                                        onInstallVoicePack = { packId ->
                                            scope.launch { ttsController.installVoicePack(packId) }
                                        },
                                        onRemoveVoicePack = { packId ->
                                            scope.launch { ttsController.removeVoicePack(packId) }
                                        },
                                        cloudConfig =
                                            com.linleon.reader.model.TtsCloudConfig(
                                                geminiApiKey = geminiTtsApiKey,
                                                geminiModel = appSettings.ttsGeminiModel,
                                                geminiStylePrompt = appSettings.ttsGeminiStylePrompt,
                                                geminiAutoFallbackModel = appSettings.ttsGeminiAutoFallbackModel,
                                                geminiAutoFallbackOffline = appSettings.ttsGeminiAutoFallbackOffline,
                                                openAiBaseUrl = appSettings.ttsOpenAiBaseUrl,
                                                openAiApiKey = openAiTtsApiKey,
                                                openAiModel = appSettings.ttsOpenAiModel,
                                                openAiCustomVoice = appSettings.ttsOpenAiCustomVoice,
                                            ),
                                        onSaveGeminiApiKey = { key ->
                                            val trimmed = key.trim()
                                            geminiTtsApiKey = trimmed
                                            scope.launch(Dispatchers.IO) {
                                                runCatching {
                                                    if (trimmed.isBlank()) {
                                                        credentialVault.deleteSecret(TTS_GEMINI_KEY_ID)
                                                    } else {
                                                        credentialVault.saveSecret(TTS_GEMINI_KEY_ID, trimmed)
                                                    }
                                                }
                                            }
                                        },
                                        onSelectGeminiModel = { model ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsGeminiModel = model.trim()) }
                                            }
                                        },
                                        onChangeGeminiStylePrompt = { prompt ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsGeminiStylePrompt = prompt) }
                                            }
                                        },
                                        onToggleGeminiAutoFallbackModel = { enabled ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsGeminiAutoFallbackModel = enabled) }
                                            }
                                        },
                                        onToggleGeminiAutoFallbackOffline = { enabled ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsGeminiAutoFallbackOffline = enabled) }
                                            }
                                        },
                                        onSaveOpenAiApiKey = { key ->
                                            val trimmed = key.trim()
                                            openAiTtsApiKey = trimmed
                                            scope.launch(Dispatchers.IO) {
                                                runCatching {
                                                    if (trimmed.isBlank()) {
                                                        credentialVault.deleteSecret(TTS_OPENAI_KEY_ID)
                                                    } else {
                                                        credentialVault.saveSecret(TTS_OPENAI_KEY_ID, trimmed)
                                                    }
                                                }
                                            }
                                        },
                                        onChangeOpenAiBaseUrl = { url ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsOpenAiBaseUrl = url.trim()) }
                                            }
                                        },
                                        onChangeOpenAiModel = { model ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsOpenAiModel = model.trim()) }
                                            }
                                        },
                                        onChangeOpenAiCustomVoice = { voice ->
                                            scope.launch {
                                                settingsRepository.update { it.copy(ttsOpenAiCustomVoice = voice.trim()) }
                                            }
                                        },
                                        onClearCloudAudioCache = { ttsController.clearCloudAudioCache() },
                                        dialogueConfig = appSettings.toTtsDialogueConfig(),
                                        installedAiModels = installedAiModels,
                                        onUpdateDialogueConfig = { next ->
                                            ttsController.setDialogueConfig(next)
                                            scope.launch {
                                                settingsRepository.update {
                                                    it.copy(
                                                        ttsAiDialogueEnabled = next.enabled,
                                                        ttsAiToneModulationEnabled = next.toneModulationEnabled,
                                                        ttsAiBackend = next.backend,
                                                        ttsAiModelId = next.modelId,
                                                        ttsVoiceMale1Id = next.male1VoiceId,
                                                        ttsVoiceMale2Id = next.male2VoiceId,
                                                        ttsVoiceFemale1Id = next.female1VoiceId,
                                                        ttsVoiceFemale2Id = next.female2VoiceId,
                                                    )
                                                }
                                            }
                                        },
                                        onClearDialogueCache = {
                                            ttsController.clearBookDialogueCache(null)
                                            castRevision++
                                        },
                                        bookCasts = bookCasts,
                                        onUpdateBookCharacter = { targetBookId, character ->
                                            ttsController.updateBookCharacter(targetBookId, character)
                                            castRevision++
                                        },
                                        onRemoveBookCharacter = { targetBookId, canonicalName ->
                                            ttsController.removeBookCharacter(targetBookId, canonicalName)
                                            castRevision++
                                        },
                                        onClearBookCast = { targetBookId ->
                                            ttsController.clearBookDialogueCache(targetBookId)
                                            castRevision++
                                        },
                                        onOpenLocalAiSettings = { navController.navigate(ROUTE_LOCAL_AI_SETTINGS) },
                                        onOpenSystemTtsSettings = {
                                            runCatching {
                                                startActivity(
                                                    Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                )
                                            }
                                        },
                                    )
                                }

                                composable(ROUTE_FILE_SCAN) {
                                    LaunchedEffect(Unit) {
                                        bookSourcesTab = BOOK_SOURCES_TAB_LOCAL
                                    }
                                    val parentEntry =
                                        remember(it) {
                                            navController.getBackStackEntry(ROUTE_LIBRARY)
                                        }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val sourcesViewModel: SourcesViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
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
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
                                    val sourcesState by sourcesViewModel.uiState.collectAsStateWithLifecycle()
                                    val folderPicker =
                                        rememberLauncherForActivityResult(
                                            contract = ActivityResultContracts.OpenDocumentTree(),
                                        ) { uri ->
                                            uri?.let { libraryViewModel.onImportFolder(it.toString()) }
                                        }
                                    var allFilesGranted by remember { mutableStateOf(SafBookImporter.hasAllFilesAccess()) }
                                    val lifecycleOwner = LocalLifecycleOwner.current
                                    DisposableEffect(lifecycleOwner) {
                                        val observer =
                                            LifecycleEventObserver { _, event ->
                                                if (event == Lifecycle.Event.ON_RESUME) {
                                                    allFilesGranted = SafBookImporter.hasAllFilesAccess()
                                                }
                                            }
                                        lifecycleOwner.lifecycle.addObserver(observer)
                                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                                    }
                                    val authorCount =
                                        remember(uiState.books) {
                                            uiState.books
                                                .map { book -> book.effectiveAuthor.trim() }
                                                .filter { name -> name.isNotEmpty() }
                                                .distinct()
                                                .size
                                        }

                                    BookSourcesScreen(
                                        fileScanState =
                                            FileScanUiState(
                                                settings = uiState.readerSettings,
                                                folders = uiState.folderScanConfigs,
                                                totalDocuments = uiState.books.size,
                                                totalAuthors = authorCount,
                                                activeScanTasks = if (uiState.isImporting) 1 else 0,
                                                scanProgress = uiState.scanProgress,
                                                hasAllFilesAccess = allFilesGranted,
                                                statusMessage = uiState.statusMessage ?: uiState.errorMessage,
                                                scanFeedback = uiState.scanFeedback,
                                            ),
                                        fileScanCallbacks =
                                            FileScanScreenCallbacks(
                                                onBack = { navController.popBackStack() },
                                                onStartScan = libraryViewModel::onStartDeltaScan,
                                                onCancelScan = libraryViewModel::onCancelScan,
                                                onAddFolder = { folderPicker.launch(null) },
                                                onRescanFolder = libraryViewModel::onRescanFolder,
                                                onToggleFolderEnabled = libraryViewModel::onToggleFolderEnabled,
                                                onRemoveFolder = libraryViewModel::onDeleteFolderConfig,
                                                onRequestAllFilesAccess = {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                        runCatching {
                                                            val intent =
                                                                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                                                    data = "package:$packageName".toUri()
                                                                }
                                                            startActivity(intent)
                                                        }.onFailure {
                                                            runCatching {
                                                                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                                            }
                                                        }
                                                    }
                                                },
                                                onUpdateSettings = libraryViewModel::onUpdateScanSettings,
                                                onDismissStatus = libraryViewModel::onDismissStatus,
                                            ),
                                        sourcesState = sourcesState,
                                        sourcesCallbacks =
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
                                                onOpenPublicCatalog = sourcesViewModel::openPublicCatalog,
                                                onOpenEntry = sourcesViewModel::openEntry,
                                                onPauseDownload = sourcesViewModel::pauseDownload,
                                                onCancelDownload = sourcesViewModel::cancelDownload,
                                                onLoadNextPage = sourcesViewModel::loadNextPage,
                                                onSearchQueryChanged = sourcesViewModel::onSearchQueryChanged,
                                                onSubmitSearch = sourcesViewModel::submitSearch,
                                                onDismissStatus = sourcesViewModel::dismissStatus,
                                                onNavigateToBreadcrumb = sourcesViewModel::navigateToBreadcrumb,
                                            ),
                                        selectedTab = bookSourcesTab,
                                        onSelectTab = { bookSourcesTab = it },
                                        onBack = { navController.popBackStack() },
                                    )
                                }

                                composable(ROUTE_STORAGE_CACHE) {
                                    StorageCacheSettingsScreen(
                                        settings = appSettings,
                                        cacheSnapshotBytes = cacheSnapshotBytes,
                                        cacheConvertedEpubBytes = cacheConvertedEpubBytes,
                                        onBack = { navController.popBackStack() },
                                        onUpdateSettings = { transform ->
                                            scope.launch { settingsRepository.update(transform) }
                                        },
                                        onClearCache = handleClearCache,
                                    )
                                }

                                composable(ROUTE_DEVELOPER_OPTIONS) {
                                    DeveloperOptionsScreen(
                                        settings = appSettings,
                                        onBack = { navController.popBackStack() },
                                        onUpdateSettings = { transform ->
                                            scope.launch { settingsRepository.update(transform) }
                                        },
                                        onOpenGlassSettings = {
                                            navController.navigate(ROUTE_OVERLAY_GLASS_SETTINGS)
                                        },
                                        onOpenTtsSettings = {
                                            navController.navigate(ROUTE_TTS_SETTINGS)
                                        },
                                    )
                                }

                                composable(
                                    route = ROUTE_READER,
                                    arguments = listOf(navArgument(ARG_BOOK_ID) { type = NavType.StringType }),
                                ) { entry ->
                                    val rawBookId = entry.arguments?.getString(ARG_BOOK_ID) ?: return@composable
                                    ReaderOverlayHost(
                                        rawBookId = rawBookId,
                                        isAppDark = isAppDark,
                                        isForegroundOnTop = true,
                                        navController = navController,
                                        onExitReader = { navController.popBackStack() },
                                    )
                                }

                                composable(ROUTE_SOURCES) {
                                    val parentEntry =
                                        remember(it) {
                                            navController.getBackStackEntry(ROUTE_LIBRARY)
                                        }
                                    val libraryViewModel: LibraryViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
                                            factory =
                                                simpleFactory {
                                                    LibraryViewModel(
                                                        bookRepository = bookRepository,
                                                        collectionRepository = collectionRepository,
                                                        bookImporter = bookImporter,
                                                        downloadManager = downloadManager,
                                                        folderScanRepository = folderScanRepository,
                                                        settingsRepository = settingsRepository,
                                                        updateChecker = appUpdateChecker,
                                                        currentVersion = BuildConfig.VERSION_NAME,
                                                        isDebugBuild = BuildConfig.DEBUG,
                                                        progressRepository = progressRepository,
                                                        bookmarkRepository = bookmarkRepository,
                                                    )
                                                },
                                        )
                                    val sourcesViewModel: SourcesViewModel =
                                        viewModel(
                                            viewModelStoreOwner = parentEntry,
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
                                    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
                                    val sourcesState by sourcesViewModel.uiState.collectAsStateWithLifecycle()
                                    val folderPicker =
                                        rememberLauncherForActivityResult(
                                            contract = ActivityResultContracts.OpenDocumentTree(),
                                        ) { uri ->
                                            uri?.let { libraryViewModel.onImportFolder(it.toString()) }
                                        }
                                    var allFilesGranted by remember { mutableStateOf(SafBookImporter.hasAllFilesAccess()) }
                                    val lifecycleOwner = LocalLifecycleOwner.current
                                    DisposableEffect(lifecycleOwner) {
                                        val observer =
                                            LifecycleEventObserver { _, event ->
                                                if (event == Lifecycle.Event.ON_RESUME) {
                                                    allFilesGranted = SafBookImporter.hasAllFilesAccess()
                                                }
                                            }
                                        lifecycleOwner.lifecycle.addObserver(observer)
                                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                                    }
                                    val authorCount =
                                        remember(uiState.books) {
                                            uiState.books
                                                .map { book -> book.effectiveAuthor.trim() }
                                                .filter { name -> name.isNotEmpty() }
                                                .distinct()
                                                .size
                                        }

                                    BookSourcesScreen(
                                        fileScanState =
                                            FileScanUiState(
                                                settings = uiState.readerSettings,
                                                folders = uiState.folderScanConfigs,
                                                totalDocuments = uiState.books.size,
                                                totalAuthors = authorCount,
                                                activeScanTasks = if (uiState.isImporting) 1 else 0,
                                                scanProgress = uiState.scanProgress,
                                                hasAllFilesAccess = allFilesGranted,
                                                statusMessage = uiState.statusMessage ?: uiState.errorMessage,
                                                scanFeedback = uiState.scanFeedback,
                                            ),
                                        fileScanCallbacks =
                                            FileScanScreenCallbacks(
                                                onBack = { navController.popBackStack() },
                                                onStartScan = libraryViewModel::onStartDeltaScan,
                                                onCancelScan = libraryViewModel::onCancelScan,
                                                onAddFolder = { folderPicker.launch(null) },
                                                onRescanFolder = libraryViewModel::onRescanFolder,
                                                onToggleFolderEnabled = libraryViewModel::onToggleFolderEnabled,
                                                onRemoveFolder = libraryViewModel::onDeleteFolderConfig,
                                                onRequestAllFilesAccess = {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                        runCatching {
                                                            val intent =
                                                                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                                                    data = "package:$packageName".toUri()
                                                                }
                                                            startActivity(intent)
                                                        }.onFailure {
                                                            runCatching {
                                                                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                                            }
                                                        }
                                                    }
                                                },
                                                onUpdateSettings = libraryViewModel::onUpdateScanSettings,
                                                onDismissStatus = libraryViewModel::onDismissStatus,
                                            ),
                                        sourcesState = sourcesState,
                                        sourcesCallbacks =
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
                                                onOpenPublicCatalog = sourcesViewModel::openPublicCatalog,
                                                onOpenEntry = sourcesViewModel::openEntry,
                                                onPauseDownload = sourcesViewModel::pauseDownload,
                                                onCancelDownload = sourcesViewModel::cancelDownload,
                                                onLoadNextPage = sourcesViewModel::loadNextPage,
                                                onSearchQueryChanged = sourcesViewModel::onSearchQueryChanged,
                                                onSubmitSearch = sourcesViewModel::submitSearch,
                                                onDismissStatus = sourcesViewModel::dismissStatus,
                                                onNavigateToBreadcrumb = sourcesViewModel::navigateToBreadcrumb,
                                            ),
                                        selectedTab = bookSourcesTab,
                                        onSelectTab = { bookSourcesTab = it },
                                        onBack = { navController.popBackStack() },
                                    )
                                }
                            }
                        }

                        if (bookStageController.isBookMounted) {
                            val stagedBookId = bookStageController.activeBook?.id?.value
                            val stagedSettings =
                                remember(appSettings, stagedBookId) {
                                    appSettings.effectiveThemeForBook(stagedBookId)
                                }
                            val readerPalette =
                                remember(stagedSettings, isAppDark) {
                                    ReaderThemeResolver.resolve(stagedSettings, systemIsDark = isAppDark)
                                }
                            // Pressing Back mid-open reverses smoothly back onto the shelf.
                            androidx.activity.compose.BackHandler(
                                enabled = isStageOnTop && bookStageController.phase == BookStagePhase.OPENING,
                            ) {
                                closeBookWithStage()
                            }
                            // Absorb system Back while already closing.
                            androidx.activity.compose.BackHandler(
                                enabled = isStageOnTop && bookStageController.phase == BookStagePhase.CLOSING,
                            ) {}
                            // Predictive Back scrubbing (Android 14+): peels the book into a ready-to-close pose
                            // as the user edge-swipes, committing smoothly into close() or springing back on cancel.
                            androidx.activity.compose.PredictiveBackHandler(
                                enabled =
                                    isStageOnTop &&
                                        (
                                            bookStageController.phase == BookStagePhase.OPEN ||
                                                bookStageController.phase == BookStagePhase.SCRUBBING
                                        ),
                            ) { progress ->
                                val closingBook = bookStageController.activeBook
                                val reduceMotion = shouldReduceMotion()
                                if (closingBook != null && !reduceMotion) {
                                    val latestOrigin =
                                        coverBoundsRegistry.resolveOriginOrNull(
                                            bookId = closingBook.id.value,
                                            stageRootOrigin = stageRootOrigin,
                                            stageWidthPx = stageRootSize.width.toFloat(),
                                            stageHeightPx = stageRootSize.height.toFloat(),
                                            density = stageDensity,
                                        )
                                    bookStageController.beginPredictiveBack(latestOrigin, reduceMotion)
                                }
                                try {
                                    progress.collect { backEvent ->
                                        if (!reduceMotion) {
                                            bookStageController.updatePredictiveBack(backEvent.progress)
                                        }
                                    }
                                    activeReaderViewModel?.flushProgressNow()
                                    closeBookWithStage()
                                } catch (_: kotlinx.coroutines.CancellationException) {
                                    bookStageController.cancelPredictiveBack(scope)
                                }
                            }
                            val openLoadTier =
                                remember(
                                    appSettings.disableAnimationUnderSystemLoad,
                                    bookStageController.activeBook?.id,
                                    bookStageController.phase == BookStagePhase.OPENING,
                                    bookStageController.phase == BookStagePhase.CLOSING,
                                ) {
                                    if (appSettings.disableAnimationUnderSystemLoad) {
                                        readDeviceLoadTier(this@MainActivity)
                                    } else {
                                        com.linleon.reader.model.DeviceLoadTier.NORMAL
                                    }
                                }
                            val effectiveOpenDurationMs =
                                (appSettings.bookGridListDurationMs * systemAnimatorDurationScale()).toInt()
                            val openEffects =
                                appSettings.resolveBookOpenEffects(
                                    fromDetailPage = stageHostRoute == ROUTE_BOOK_DETAIL,
                                    effectiveDurationMs = effectiveOpenDurationMs,
                                    loadTier = openLoadTier,
                                )
                            BookOpenStage(
                                controller = bookStageController,
                                readerBackgroundColor = readerPalette.backgroundColor,
                                readerInkColor = readerPalette.textColor,
                                appIsDark = isAppDark,
                                spineShowFormat = appSettings.librarySpineShowFormat,
                                spineShowProgress = appSettings.librarySpineShowProgress,
                                spineShowRibbons = appSettings.librarySpineShowRibbons,
                                bookmarkCount =
                                    bookStageController.activeBook?.let { latestBookmarkCounts[it.id.value] } ?: 0,
                                bookProgress =
                                    bookStageController.activeBook?.let { latestBookProgressMap[it.id.value] } ?: 0.0,
                                reduceMotion = shouldReduceMotion(),
                                backgroundTexture = stagedSettings.backgroundTexture,
                                backgroundTextureIntensity = stagedSettings.sanitizedTextureIntensity,
                                backgroundTextureScale = stagedSettings.sanitizedTextureScale,
                                customBackgroundTexture = stagedSettings.activeCustomTexture,
                                readerIsDark = readerPalette.isDark,
                                coverStyle =
                                    bookStageController.activeBook
                                        ?.id
                                        ?.value
                                        ?.let(appSettings::coverStyleFor)
                                        ?: com.linleon.reader.model
                                            .BookCoverStyle(),
                                useHighResCover =
                                    stageHostRoute == ROUTE_BOOK_DETAIL ||
                                        (
                                            openLoadTier == com.linleon.reader.model.DeviceLoadTier.NORMAL &&
                                                appSettings.bookOpenRenderQuality.useHighResCover(effectiveOpenDurationMs)
                                        ),
                                enableLiveCoverPbr = openEffects.liveCoverPbr,
                                enableCoverPom = openEffects.coverPom,
                                enablePageLightingOverlay = openEffects.pageLightingOverlay,
                                maxCoverRenderHeightPx = openEffects.maxCoverRenderHeightPx,
                                onSeatDownHaptic = {
                                    hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                },
                                onCatchClosingBook = openBookWithStage,
                                modifier =
                                    when {
                                        isStageOnTop -> Modifier.fillMaxSize().zIndex(2f)
                                        keepStageUnderNav -> Modifier.fillMaxSize().zIndex(0f)
                                        else -> Modifier.fillMaxSize().zIndex(-1f).graphicsLayer { alpha = 0f }
                                    },
                            ) { stagedBook ->
                                key(stagedBook.id.value) {
                                    ReaderOverlayHost(
                                        rawBookId = stagedBook.id.value,
                                        initialBook = stagedBook,
                                        initialSettings = prefetchedSettings ?: appSettings,
                                        isAppDark = isAppDark,
                                        isForegroundOnTop = isStageOnTop,
                                        isOpeningTransition =
                                            bookStageController.phase == BookStagePhase.OPENING &&
                                                !bookStageController.isOpeningReadyForInteraction,
                                        applyImmersiveSystemBars = isStageOnTop,
                                        isStageSettled = bookStageController.phase == BookStagePhase.OPEN,
                                        navController = navController,
                                        onExitReader = closeBookWithStage,
                                        onOpenBookDetail = closeBookToBookDetail,
                                        onFirstLoadFinished = { readerFirstLoadDone = true },
                                    )
                                }
                            }
                        }
                        val activeDetailFlight = detailHeroFlight
                        if (activeDetailFlight != null) {
                            BookDetailHeroFlightOverlay(
                                flight = activeDetailFlight,
                                targetBoundsInRoot = detailHeroTargetBounds,
                                rootOriginInRoot = stageRootOrigin,
                                onFlightComplete = {
                                    detailHeroFlight = null
                                    detailHeroTargetBounds = null
                                },
                                modifier = Modifier.fillMaxSize().zIndex(2.5f),
                            )
                        }
                        if (!autoOpenedLastBook) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .zIndex(3f)
                                        .background(androidx.compose.material3.MaterialTheme.colorScheme.background),
                            )
                        }
                        val snackbarBackdrop =
                            if (
                                !isStageOnTop &&
                                currentRoute == ROUTE_LIBRARY &&
                                appSettings.showLibraryBottomBar &&
                                appSettings.floatingLibraryBottomBar &&
                                (!isLibraryMultiSelectActive || activeTab != "library")
                            ) {
                                tabBackdropState
                            } else {
                                null
                            }
                        CompositionLocalProvider(
                            LocalQuietGlassBackdrop provides snackbarBackdrop,
                            LocalQuietGlassEnabled provides appGlassEnabled,
                            LocalQuietGlassLiquid provides appLiquidGlass,
                        ) {
                            QuietSnackbarHost(
                                hostState = appSnackbarHostState,
                                modifier =
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .navigationBarsPadding()
                                        .zIndex(10f),
                            )
                        }
                        com.linleon.reader.core.ui.components.QuietPopupOverlayHost(
                            state = quietPopupOverlayState,
                            modifier = Modifier.fillMaxSize().zIndex(20f),
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun ReaderOverlayHost(
        rawBookId: String,
        isAppDark: Boolean,
        isForegroundOnTop: Boolean,
        navController: NavHostController,
        onExitReader: () -> Unit,
        onOpenBookDetail: ((String) -> Unit)? = null,
        initialBook: Book? = null,
        initialSettings: com.linleon.reader.model.ReaderSettings? = null,
        isOpeningTransition: Boolean = false,
        applyImmersiveSystemBars: Boolean = isForegroundOnTop,
        isStageSettled: Boolean = true,
        onFirstLoadFinished: () -> Unit = {},
    ) {
        val scope = rememberCoroutineScope()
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
                            textStructureRepository = textStructureRepository,
                            localLlmAdvisor = localLlmAdvisor,
                            appContext = applicationContext,
                            readingStatsRepository = readingStatsRepository,
                            gazeProfileRepository = gazeProfileRepository,
                            initialBook = initialBook,
                            initialSettings = initialSettings,
                        )
                    },
            )
        val navigatorController = remember(rawBookId) { ReaderNavigatorController() }
        val textNavigatorController = remember(rawBookId) { TextReaderNavigatorController() }
        val comicNavigatorController = remember(rawBookId) { ComicReaderNavigatorController() }
        val state by readerViewModel.uiState.collectAsStateWithLifecycle()
        LaunchedEffect(state.isLoading) {
            if (!state.isLoading) {
                onFirstLoadFinished()
            }
        }
        val openedPub by readerViewModel.openedPublication.collectAsStateWithLifecycle()
        val ttsState by ttsController.state.collectAsStateWithLifecycle(initialValue = TtsUiState())
        var showTtsSheet by remember { mutableStateOf(false) }
        var readerCastRevision by remember(bookId) { androidx.compose.runtime.mutableIntStateOf(0) }
        var readerBookCast by remember(bookId) {
            mutableStateOf<List<com.linleon.reader.model.BookCharacterVoice>>(emptyList())
        }
        LaunchedEffect(bookId, readerCastRevision, ttsState.bookId, ttsState.bookCast) {
            readerBookCast =
                if (ttsState.bookId == bookId) {
                    ttsState.bookCast
                } else {
                    withContext(Dispatchers.IO) {
                        ttsController.getBookCast(bookId)
                    }
                }
        }

        activeNavigatorController = navigatorController
        activeTextNavigatorController = textNavigatorController
        activeComicNavigatorController = comicNavigatorController
        activeReaderViewModel = readerViewModel
        volumeKeyAction = state.settings.gestureConfig.volumeKeyAction
        invertVolumeKeys = state.settings.gestureConfig.invertVolumeKeys
        isTtsAudioActive =
            ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.PLAYING ||
            ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.PAUSED ||
            ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.BUFFERING

        DisposableEffect(rawBookId) {
            warmEpubPool.setActiveBookId(rawBookId)
            onDispose {
                warmEpubPool.setActiveBookId(null)
            }
        }

        val readerLifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(readerLifecycleOwner, readerViewModel) {
            readerViewModel.setForegroundActive(true)
            val observer =
                LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> readerViewModel.setForegroundActive(true)
                        Lifecycle.Event.ON_PAUSE -> readerViewModel.setForegroundActive(false)
                        else -> Unit
                    }
                }
            readerLifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                readerLifecycleOwner.lifecycle.removeObserver(observer)
                readerViewModel.setForegroundActive(false)
            }
        }

        // System Back closes any active reader modal sheet, dialog, or Focus mode before exiting the book.
        // The main control overlay (state.showOverlay) does not block Back so pressing/swiping Back
        // while the reader HUD is open closes the book directly.
        val hasOpenPopupOrOverlay =
            showTtsSheet ||
                state.zoomedImageUrl != null ||
                state.lookupText != null ||
                state.showCollectionsDialog ||
                state.showSettingsSheet ||
                state.showHeadingRulesSheet ||
                state.showNoChaptersPrompt ||
                state.showTocSheet ||
                state.focusModeEnabled
        androidx.activity.compose.BackHandler(enabled = isForegroundOnTop && hasOpenPopupOrOverlay) {
            when {
                showTtsSheet -> showTtsSheet = false
                state.zoomedImageUrl != null -> readerViewModel.setZoomedImageUrl(null)
                state.lookupText != null -> readerViewModel.dismissLookup()
                state.showCollectionsDialog -> readerViewModel.setCollectionsDialogVisible(false)
                state.showSettingsSheet -> readerViewModel.setSettingsSheetVisible(false)
                state.showHeadingRulesSheet -> readerViewModel.setHeadingRulesSheetVisible(false)
                state.showNoChaptersPrompt -> readerViewModel.dismissNoChaptersPrompt()
                state.showTocSheet -> readerViewModel.setTocSheetVisible(false)
                state.focusModeEnabled -> readerViewModel.setFocusMode(false)
            }
        }

        LaunchedEffect(state.settings.brightnessOverride, isForegroundOnTop) {
            val attrs = window.attributes
            attrs.screenBrightness =
                if (isForegroundOnTop) {
                    state.settings.brightnessOverride ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                } else {
                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
            window.attributes = attrs
        }
        DisposableEffect(Unit) {
            onDispose {
                window.attributes =
                    window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
            }
        }

        // Keep screen on while reading if enabled in Settings OR via the active countdown timer.
        LaunchedEffect(state.keepScreenOnRemainingSeconds, state.settings.keepScreenOnWhileReading, isForegroundOnTop) {
            if (isForegroundOnTop && (state.keepScreenOnRemainingSeconds > 0 || state.settings.keepScreenOnWhileReading)) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        // Keep immersive insets stable across opening, scrubbing and closing.
        // Only reveal overlay status bars once the reader has settled.
        LaunchedEffect(
            applyImmersiveSystemBars,
            isStageSettled,
            rawBookId,
            state.settings.hideReaderStatusBar,
            state.settings.hideReaderNavigationBar,
            state.focusModeEnabled,
            state.showOverlay,
            state.settings.themePreset,
            state.settings.readerThemeMode,
            state.settings.followSystemTheme,
            state.settings.oledPureBlack,
            state.settings.customBackgroundHex,
            state.settings.bookThemeOverrides,
            isAppDark,
        ) {
            val controller =
                androidx.core.view.WindowCompat
                    .getInsetsController(window, window.decorView)
            if (!applyImmersiveSystemBars) {
                controller.isAppearanceLightStatusBars = !isAppDark
                controller.isAppearanceLightNavigationBars = !isAppDark
                controller.show(
                    androidx.core.view.WindowInsetsCompat.Type
                        .systemBars(),
                )
                return@LaunchedEffect
            }
            val hideStatusBar = !state.showOverlay && (state.focusModeEnabled || state.settings.hideReaderStatusBar)
            val hideNavBar = state.focusModeEnabled || state.settings.hideReaderNavigationBar
            val immersive = state.focusModeEnabled || state.settings.hideReaderStatusBar || state.settings.hideReaderNavigationBar
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val cutoutMode =
                    if (immersive) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        } else {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                    }
                window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = cutoutMode }
            }
            val readerPalette =
                ReaderThemeResolver
                    .resolve(state.settings.effectiveThemeForBook(rawBookId), systemIsDark = isAppDark)
            val readerBg =
                com.linleon.reader.core.ui.theme.QuietReaderPalettes
                    .parseHexColor(readerPalette.backgroundHex)
            val bgLuma = 0.299f * readerBg.red + 0.587f * readerBg.green + 0.114f * readerBg.blue
            controller.isAppearanceLightStatusBars = bgLuma > 0.5f
            controller.isAppearanceLightNavigationBars = bgLuma > 0.5f
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isStageSettled || state.showOverlay) {
                if (hideStatusBar) {
                    controller.hide(
                        androidx.core.view.WindowInsetsCompat.Type
                            .statusBars(),
                    )
                } else {
                    controller.show(
                        androidx.core.view.WindowInsetsCompat.Type
                            .statusBars(),
                    )
                }
                if (hideNavBar) {
                    controller.hide(
                        androidx.core.view.WindowInsetsCompat.Type
                            .navigationBars(),
                    )
                } else {
                    controller.show(
                        androidx.core.view.WindowInsetsCompat.Type
                            .navigationBars(),
                    )
                }
            } else {
                // Keep the status bar visible until the book finishes opening to avoid layout jumps and flicker.
            }
        }
        DisposableEffect(Unit) {
            onDispose {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes =
                        window.attributes.apply {
                            layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                        }
                }
                val controller =
                    androidx.core.view.WindowCompat
                        .getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isAppDark
                controller.isAppearanceLightNavigationBars = !isAppDark
                controller.show(
                    androidx.core.view.WindowInsetsCompat.Type
                        .systemBars(),
                )
            }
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
                textNavigatorController = textNavigatorController,
                comicNavigatorController = comicNavigatorController,
                ttsState = ttsState,
                isOpeningTransition = isOpeningTransition,
                isStageSettled = isStageSettled,
                isForegroundOnTop = isForegroundOnTop,
                bookId = rawBookId,
                pageSnapshotCache = pageSnapshotCache,
                warmEpubPool = warmEpubPool,
                voiceDrawerContent = { chrome ->
                    TtsDrawerContent(
                        state = ttsState,
                        chrome = chrome,
                        chapterTitle = state.currentLocator?.title.orEmpty(),
                        onPlay = {
                            if (
                                ttsState.currentSentence == null ||
                                ttsState.bookId != bookId ||
                                ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.IDLE ||
                                ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.ERROR
                            ) {
                                readerViewModel.startReadAloud()
                            } else {
                                ttsController.play()
                            }
                        },
                        onPause = ttsController::pause,
                        onStop = ttsController::stop,
                        onSkipPrevious = ttsController::skipPrevious,
                        onSkipNext = ttsController::skipNext,
                        onSetRate = { rate ->
                            ttsController.setSpeechRate(rate)
                            readerViewModel.updateSettings { it.copy(ttsSpeechRate = rate) }
                        },
                        onSetPitch = { pitch ->
                            ttsController.setPitch(pitch)
                            readerViewModel.updateSettings { it.copy(ttsPitch = pitch) }
                        },
                        onSetSleepTimer = ttsController::setSleepTimerMinutes,
                        onSetLanguage = { tag ->
                            ttsController.setLanguage(tag)
                            readerViewModel.updateSettings { it.copy(ttsLanguageTag = tag, ttsVoiceId = null) }
                        },
                        onSetVoice = { voiceId ->
                            ttsController.setVoice(voiceId)
                            readerViewModel.updateSettings { it.copy(ttsVoiceId = voiceId.ifBlank { null }) }
                        },
                        onSetMultilingualMode = { enabled ->
                            ttsController.setMultilingualMode(enabled)
                            readerViewModel.updateSettings { it.copy(ttsMultilingualMode = enabled) }
                        },
                        onSetStripQuotesAndSymbols = { enabled ->
                            ttsController.setStripQuotesAndSymbols(enabled)
                            readerViewModel.updateSettings { it.copy(ttsStripQuotesAndSymbols = enabled) }
                        },
                        ttsOverlayBlurEnabled = state.settings.ttsOverlayBlurEnabled,
                        onSetTtsOverlayBlurEnabled = { enabled ->
                            readerViewModel.updateSettings {
                                it.copy(
                                    ttsOverlayBlurEnabled = enabled,
                                    ttsPlayerGlassStyle =
                                        if (enabled) TtsPlayerGlassStyle.FROSTED else TtsPlayerGlassStyle.SOLID,
                                )
                            }
                        },
                        ttsPlayerGlassStyle = state.settings.effectiveTtsPlayerGlassStyle,
                        developerOptionsEnabled = state.settings.developerOptionsEnabled,
                        onSetTtsPlayerGlassStyle = { style ->
                            readerViewModel.updateSettings {
                                it.copy(
                                    ttsPlayerGlassStyle = style,
                                    ttsOverlayBlurEnabled = style != TtsPlayerGlassStyle.SOLID,
                                )
                            }
                        },
                        ttsPlayerDimLevel = state.settings.sanitizedTtsPlayerDimLevel,
                        onSetTtsPlayerDimLevel = { dim ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerDimLevel = dim) }
                        },
                        ttsLiquidGlassDimLevel = state.settings.sanitizedTtsLiquidGlassDimLevel,
                        onSetTtsLiquidGlassDimLevel = { dim ->
                            readerViewModel.updateSettings { it.copy(ttsLiquidGlassDimLevel = dim) }
                        },
                        ttsLiquidGlassCornerRadiusDp = state.settings.sanitizedTtsLiquidGlassCornerRadiusDp,
                        onSetTtsLiquidGlassCornerRadiusDp = { radius ->
                            readerViewModel.updateSettings { it.copy(ttsLiquidGlassCornerRadiusDp = radius) }
                        },
                        ttsPlayerTransparency = state.settings.sanitizedTtsPlayerTransparency,
                        onSetTtsPlayerTransparency = { transparency ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerTransparency = transparency) }
                        },
                        ttsPlayerBlurRadiusDp = state.settings.sanitizedTtsPlayerBlurRadiusDp,
                        onSetTtsPlayerBlurRadiusDp = { blur ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerBlurRadiusDp = blur) }
                        },
                        ttsPlayerDepth = state.settings.sanitizedTtsPlayerDepth,
                        onSetTtsPlayerDepth = { depth ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerDepth = depth) }
                        },
                        ttsPlayerShadow = state.settings.sanitizedTtsPlayerShadow,
                        onSetTtsPlayerShadow = { shadow ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerShadow = shadow) }
                        },
                        onSetAndroidEngine = { pkg ->
                            ttsController.setAndroidEngine(pkg)
                            readerViewModel.updateSettings {
                                it.copy(ttsEnginePackage = pkg?.ifBlank { null }, ttsVoiceId = null)
                            }
                        },
                        aiDialogueEnabled = state.settings.ttsAiDialogueEnabled,
                        onSetAiDialogueEnabled = { enabled ->
                            readerViewModel.updateSettings { it.copy(ttsAiDialogueEnabled = enabled) }
                        },
                        bookCast = readerBookCast,
                        isScanningCast = ttsState.bookId == bookId && ttsState.isScanningCast,
                        dialogueConfig = state.settings.toTtsDialogueConfig(),
                        onUpdateBookCharacter = { character ->
                            ttsController.updateBookCharacter(bookId, character)
                            readerCastRevision++
                        },
                        onRemoveBookCharacter = { canonicalName ->
                            ttsController.removeBookCharacter(bookId, canonicalName)
                            readerCastRevision++
                        },
                        onRescanBookCast = {
                            ttsController.rescanBookCast()
                        },
                        onClearBookCast = {
                            ttsController.clearBookDialogueCache(bookId)
                            readerCastRevision++
                        },
                        onOpenTtsSettings = {
                            navController.navigate(ROUTE_TTS_SETTINGS)
                        },
                        onPreviewVoice = ttsController::previewVoice,
                        onStopPreview = ttsController::stop,
                    )
                },
                callbacks =
                    ReaderScreenCallbacks(
                        onBack = {
                            readerViewModel.flushProgressNow()
                            onExitReader()
                        },
                        onOpenTts = {
                            if (state.hasBookNarration && state.useBookNarration) {
                                readerViewModel.toggleBookNarrationPlayback()
                            } else {
                                showTtsSheet = true
                                readerViewModel.startReadAloud()
                            }
                        },
                        onPickCustomFont = {
                            fontPicker.launch(arrayOf("*/*"))
                        },
                        onLocatorChanged = readerViewModel::onLocatorChanged,
                        onVisibleLineRangeChanged = readerViewModel::onVisibleLineRangeChanged,
                        onVisibleTextPageRangeChanged = readerViewModel::onVisibleTextPageRangeChanged,
                        onForegroundPagesReady = readerViewModel::onForegroundPagesReady,
                        onAddTextAnnotation = readerViewModel::addTextAnnotation,
                        onAddReadiumAnnotation = readerViewModel::addReadiumAnnotation,
                        onUpdateAnnotation = readerViewModel::updateAnnotation,
                        onToggleOverlay = readerViewModel::toggleOverlay,
                        onToggleBookmark = readerViewModel::toggleBookmarkAtCurrentPosition,
                        onDeleteBookmark = readerViewModel::deleteBookmark,
                        onSetTocVisible = readerViewModel::setTocSheetVisible,
                        onSetSettingsVisible = readerViewModel::setSettingsSheetVisible,
                        onSetHeadingRulesVisible = readerViewModel::setHeadingRulesSheetVisible,
                        onDismissNoChaptersPrompt = readerViewModel::dismissNoChaptersPrompt,
                        onDetectChaptersFromPrompt = readerViewModel::openHeadingRulesFromNoChaptersPrompt,
                        onConfirmChapters = readerViewModel::confirmAutoDetectedChapters,
                        onApplyHeadingConfig = readerViewModel::applyHeadingRuleConfig,
                        onApplySuggestedTitle = readerViewModel::applySuggestedTitle,
                        onUndoHeadingConfig = readerViewModel::undoHeadingRuleConfig,
                        onRunLocalLlm = readerViewModel::runLocalLlmReview,
                        onRunAiPattern = readerViewModel::runAiPatternDiscovery,
                        onOpenLocalAiSettings = { navController.navigate(ROUTE_LOCAL_AI_SETTINGS) },
                        onOpenDictionarySettings = { navController.navigate(ROUTE_DICTIONARY_SETTINGS) },
                        onTranslateWithLocalAi = readerViewModel::translateWithLocalAi,
                        onExtendKeepScreenOn = { readerViewModel.extendKeepScreenOn() },
                        onSetKeepScreenOnMinutes = readerViewModel::setKeepScreenOnMinutes,
                        onCancelKeepScreenOn = { silent -> readerViewModel.cancelKeepScreenOn(silent) },
                        onOpenLookup = readerViewModel::openLookup,
                        onDismissLookup = readerViewModel::dismissLookup,
                        onSetCollectionsVisible = readerViewModel::setCollectionsDialogVisible,
                        onSaveCollections = readerViewModel::setBookCollections,
                        onUpdateSettings = readerViewModel::updateSettings,
                        onDownloadBook = readerViewModel::downloadBook,
                        onPauseDownload = readerViewModel::pauseDownload,
                        onCancelDownload = readerViewModel::cancelDownload,
                        onDismissZoomImage = { readerViewModel.setZoomedImageUrl(null) },
                        onDismissStatus = readerViewModel::dismissStatus,
                        onRequestWindowForLine = readerViewModel::requestTextWindowForLine,
                        onRequestWindowForProgression = readerViewModel::requestTextWindowForProgression,
                        onRequestWindowShift = readerViewModel::requestTextWindowShift,
                        onBackgroundPaginationGeometryChanged = readerViewModel::updateBackgroundPaginationGeometry,
                        onSetBackgroundPaginationYield = readerViewModel::setBackgroundPaginationYield,
                        onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                        onOpenThemeStudio = { targetBookId ->
                            val route =
                                if (targetBookId.isNullOrBlank()) {
                                    ROUTE_THEME_STUDIO
                                } else {
                                    "$ROUTE_THEME_STUDIO?$ARG_BOOK_ID=${android.net.Uri.encode(targetBookId)}"
                                }
                            navController.navigate(route)
                        },
                        onOpenGestureStudio = { navController.navigate(ROUTE_GESTURE_STUDIO) },
                        onOpenTxtSettings = { navController.navigate(ROUTE_TXT_SETTINGS) },
                        onLoadTxtEncodingCandidates = readerViewModel::loadTxtEncodingCandidates,
                        onApplyTxtCharsetOverride = readerViewModel::applyTxtCharsetOverride,
                        onRenameTxtHeading = readerViewModel::renameTxtHeading,
                        onDeleteTxtHeading = readerViewModel::deleteTxtHeading,
                        onMergeTxtHeadingWithPrevious = readerViewModel::mergeTxtHeadingWithPrevious,
                        onMarkLineAsTxtChapter = readerViewModel::markLineAsTxtChapter,
                        onCheckTxtTocHealth = readerViewModel::checkTxtTocHealth,
                        onDismissTxtTocHealthReport = readerViewModel::dismissTxtTocHealthReport,
                        onFindMissingTxtChaptersWithAi = readerViewModel::findMissingTxtChaptersWithAi,
                        onOpenNotes = { navController.navigate(ROUTE_NOTES) },
                        onOpenBookDetail = {
                            readerViewModel.flushProgressNow()
                            val handler = onOpenBookDetail
                            if (handler != null) {
                                handler(bookId.value)
                            } else {
                                val activeRoute = navController.currentBackStackEntry?.destination?.route
                                if (activeRoute == ROUTE_BOOK_DETAIL) {
                                    onExitReader()
                                } else {
                                    navController.navigate("book_detail/${bookId.value}")
                                }
                            }
                        },
                        onConvertToUtf8 = readerViewModel::convertCurrentBookToUtf8,
                        onSetFocusMode = readerViewModel::setFocusMode,
                        onSaveGazeProfile = readerViewModel::saveGazeProfile,
                        onRenameGazeProfile = readerViewModel::renameGazeProfile,
                        onDeleteGazeProfile = readerViewModel::deleteGazeProfile,
                        onSetGazeProfilePolicy = readerViewModel::setGazeProfilePolicy,
                        onTtsPlayPause = {
                            if (ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.PLAYING) {
                                ttsController.pause()
                            } else if (
                                ttsState.currentSentence == null ||
                                ttsState.bookId != bookId ||
                                ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.IDLE ||
                                ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.ERROR
                            ) {
                                readerViewModel.startReadAloud()
                            } else {
                                ttsController.play()
                            }
                        },
                        onTtsSkipPrevious = ttsController::skipPrevious,
                        onTtsSkipNext = ttsController::skipNext,
                        onTtsStop = ttsController::stop,
                        onTtsTapSentence = readerViewModel::jumpToTtsSentence,
                        onBookNarrationPlayPause = readerViewModel::toggleBookNarrationPlayback,
                        onBookNarrationSkipPrevious = { readerViewModel.skipBookNarration(-1) },
                        onBookNarrationSkipNext = { readerViewModel.skipBookNarration(1) },
                        onBookNarrationStop = readerViewModel::stopBookNarration,
                        onSetUseBookNarration = readerViewModel::setUseBookNarration,
                        onSearchQueryChanged = readerViewModel::onSearchQueryChanged,
                        onClearSearch = readerViewModel::clearBookSearch,
                        onToggleSearchRegex = readerViewModel::toggleSearchRegex,
                        onToggleSearchCaseSensitive = readerViewModel::toggleSearchCaseSensitive,
                        onToggleSearchWholeWord = readerViewModel::toggleSearchWholeWord,
                        onSetSearchScopeMask = readerViewModel::setSearchScopeMask,
                        onLoadMoreSearchResults = readerViewModel::loadMoreSearchResults,
                        onSwitchRenderEngineMode = readerViewModel::switchRenderEngineMode,
                        onToggleIrNativeMath = readerViewModel::toggleIrNativeMath,
                        onGetCachedIrImage = readerViewModel::getCachedIrImage,
                        onGetCachedIrSvg = readerViewModel::getCachedIrSvg,
                        onGetCachedIrMath = readerViewModel::getCachedIrMath,
                        onLoadIrImage = readerViewModel::loadIrImage,
                        onLoadIrOriginalImage = readerViewModel::loadIrOriginalImage,
                        onRenderIrSvg = readerViewModel::renderIrSvg,
                        onRenderIrMath = readerViewModel::renderIrMath,
                        onResolveIrInternalLink = readerViewModel::resolveIrInternalLink,
                        onResolveIrFootnotePreview = readerViewModel::resolveIrFootnotePreview,
                        onExtractIrMedia = readerViewModel::extractIrMedia,
                    ),
            )

            if (showTtsSheet) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(
                                com.linleon.reader.core.ui.theme.LocalReaderSemanticColors.current.scrim
                                    .copy(alpha = 0.35f),
                            ).clickable(
                                interactionSource =
                                    remember {
                                        androidx.compose.foundation.interaction
                                            .MutableInteractionSource()
                                    },
                                indication = null,
                            ) { showTtsSheet = false },
                )
                val effectiveTtsGlassStyle = state.settings.effectiveTtsPlayerGlassStyle
                CompositionLocalProvider(
                    LocalQuietGlassEnabled provides
                        (effectiveTtsGlassStyle != TtsPlayerGlassStyle.SOLID),
                    LocalQuietGlassLiquid provides
                        (effectiveTtsGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS),
                ) {
                    TtsControlsSheet(
                        state = ttsState,
                        onPlay = {
                            if (
                                ttsState.currentSentence == null ||
                                ttsState.bookId != bookId ||
                                ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.IDLE ||
                                ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.ERROR
                            ) {
                                readerViewModel.startReadAloud()
                            } else {
                                ttsController.play()
                            }
                        },
                        onPause = ttsController::pause,
                        onStop = ttsController::stop,
                        onSkipPrevious = ttsController::skipPrevious,
                        onSkipNext = ttsController::skipNext,
                        onSetRate = { rate ->
                            ttsController.setSpeechRate(rate)
                            readerViewModel.updateSettings { it.copy(ttsSpeechRate = rate) }
                        },
                        onSetPitch = { pitch ->
                            ttsController.setPitch(pitch)
                            readerViewModel.updateSettings { it.copy(ttsPitch = pitch) }
                        },
                        onSetEngine = ttsController::setEngine,
                        onSetSleepTimer = ttsController::setSleepTimerMinutes,
                        onInstallPack = { packId ->
                            scope.launch { ttsController.installVoicePack(packId) }
                        },
                        onSetLanguage = { tag ->
                            ttsController.setLanguage(tag)
                            readerViewModel.updateSettings { it.copy(ttsLanguageTag = tag, ttsVoiceId = null) }
                        },
                        onSetVoice = { voiceId ->
                            ttsController.setVoice(voiceId)
                            readerViewModel.updateSettings { it.copy(ttsVoiceId = voiceId.ifBlank { null }) }
                        },
                        onSetMultilingualMode = { enabled ->
                            ttsController.setMultilingualMode(enabled)
                            readerViewModel.updateSettings { it.copy(ttsMultilingualMode = enabled) }
                        },
                        onSetStripQuotesAndSymbols = { enabled ->
                            ttsController.setStripQuotesAndSymbols(enabled)
                            readerViewModel.updateSettings { it.copy(ttsStripQuotesAndSymbols = enabled) }
                        },
                        ttsOverlayBlurEnabled = state.settings.ttsOverlayBlurEnabled,
                        onSetTtsOverlayBlurEnabled = { enabled ->
                            readerViewModel.updateSettings {
                                it.copy(
                                    ttsOverlayBlurEnabled = enabled,
                                    ttsPlayerGlassStyle =
                                        if (enabled) TtsPlayerGlassStyle.FROSTED else TtsPlayerGlassStyle.SOLID,
                                )
                            }
                        },
                        ttsPlayerGlassStyle = state.settings.ttsPlayerGlassStyle,
                        globalOverlayGlassStyle = state.settings.effectiveReaderOverlayGlassStyle,
                        developerOptionsEnabled = state.settings.developerOptionsEnabled,
                        onSetTtsPlayerGlassStyle = { style ->
                            readerViewModel.updateSettings {
                                it.copy(
                                    ttsPlayerGlassStyle = style,
                                    ttsOverlayBlurEnabled = style != TtsPlayerGlassStyle.SOLID,
                                )
                            }
                        },
                        ttsPlayerDimLevel = state.settings.sanitizedTtsPlayerDimLevel,
                        onSetTtsPlayerDimLevel = { dim ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerDimLevel = dim) }
                        },
                        ttsLiquidGlassDimLevel = state.settings.sanitizedTtsLiquidGlassDimLevel,
                        onSetTtsLiquidGlassDimLevel = { dim ->
                            readerViewModel.updateSettings { it.copy(ttsLiquidGlassDimLevel = dim) }
                        },
                        ttsLiquidGlassCornerRadiusDp = state.settings.sanitizedTtsLiquidGlassCornerRadiusDp,
                        onSetTtsLiquidGlassCornerRadiusDp = { radius ->
                            readerViewModel.updateSettings { it.copy(ttsLiquidGlassCornerRadiusDp = radius) }
                        },
                        ttsPlayerTransparency = state.settings.sanitizedTtsPlayerTransparency,
                        onSetTtsPlayerTransparency = { transparency ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerTransparency = transparency) }
                        },
                        ttsPlayerBlurRadiusDp = state.settings.sanitizedTtsPlayerBlurRadiusDp,
                        onSetTtsPlayerBlurRadiusDp = { blur ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerBlurRadiusDp = blur) }
                        },
                        ttsPlayerDepth = state.settings.sanitizedTtsPlayerDepth,
                        onSetTtsPlayerDepth = { depth ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerDepth = depth) }
                        },
                        ttsPlayerShadow = state.settings.sanitizedTtsPlayerShadow,
                        onSetTtsPlayerShadow = { shadow ->
                            readerViewModel.updateSettings { it.copy(ttsPlayerShadow = shadow) }
                        },
                        onSetAndroidEngine = { pkg ->
                            ttsController.setAndroidEngine(pkg)
                            readerViewModel.updateSettings {
                                it.copy(ttsEnginePackage = pkg?.ifBlank { null }, ttsVoiceId = null)
                            }
                        },
                        onDismiss = { showTtsSheet = false },
                        chapterTitle = state.currentLocator?.title.orEmpty(),
                        aiDialogueEnabled = state.settings.ttsAiDialogueEnabled,
                        onSetAiDialogueEnabled = { enabled ->
                            readerViewModel.updateSettings { it.copy(ttsAiDialogueEnabled = enabled) }
                        },
                        bookCast = readerBookCast,
                        isScanningCast = ttsState.bookId == bookId && ttsState.isScanningCast,
                        dialogueConfig = state.settings.toTtsDialogueConfig(),
                        onUpdateBookCharacter = { character ->
                            ttsController.updateBookCharacter(bookId, character)
                            readerCastRevision++
                        },
                        onRemoveBookCharacter = { canonicalName ->
                            ttsController.removeBookCharacter(bookId, canonicalName)
                            readerCastRevision++
                        },
                        onRescanBookCast = {
                            ttsController.rescanBookCast()
                        },
                        onClearBookCast = {
                            ttsController.clearBookDialogueCache(bookId)
                            readerCastRevision++
                        },
                        onOpenTtsSettings = {
                            showTtsSheet = false
                            navController.navigate(ROUTE_TTS_SETTINGS)
                        },
                        onPreviewVoice = ttsController::previewVoice,
                        onStopPreview = ttsController::stop,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        activeReaderViewModel?.setForegroundActive(true)
    }

    override fun onPause() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        captureActiveEpubSnapshot()
        activeReaderViewModel?.setForegroundActive(false)
        activeReaderViewModel?.flushProgressNow()
        super.onPause()
    }

    private fun readDeviceLoadTier(context: Context): com.linleon.reader.model.DeviceLoadTier {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowMemory =
            runCatching {
                val info = ActivityManager.MemoryInfo()
                activityManager?.getMemoryInfo(info)
                info.lowMemory
            }.getOrDefault(false)
        if (lowMemory) {
            return com.linleon.reader.model.DeviceLoadTier.SEVERE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val thermal =
                runCatching { power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
                    .getOrDefault(PowerManager.THERMAL_STATUS_NONE)
            if (thermal >= PowerManager.THERMAL_STATUS_SEVERE) {
                return com.linleon.reader.model.DeviceLoadTier.SEVERE
            }
            if (thermal >= PowerManager.THERMAL_STATUS_MODERATE) {
                return com.linleon.reader.model.DeviceLoadTier.MODERATE
            }
        }
        return if (power?.isPowerSaveMode == true) {
            com.linleon.reader.model.DeviceLoadTier.MODERATE
        } else {
            com.linleon.reader.model.DeviceLoadTier.NORMAL
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            warmEpubPool.clear(this)
            pageSnapshotCache.trimMemory()
            clearCustomFontUriCache()
            clearTextureCaches()
        }
    }

    override fun onDestroy() {
        warmEpubPool.detachFromActivity(this)
        super.onDestroy()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        val nav = activeNavigatorController
        val textNav = activeTextNavigatorController
        val comicNav = activeComicNavigatorController
        val readerVm = activeReaderViewModel
        val action = volumeKeyAction
        val hasNavigator = nav != null || textNav != null || comicNav != null
        if (!isTtsAudioActive && hasNavigator && action != VolumeKeyAction.SYSTEM_VOLUME) {
            val isDown =
                when (keyCode) {
                    KeyEvent.KEYCODE_VOLUME_DOWN -> true
                    KeyEvent.KEYCODE_VOLUME_UP -> false
                    else -> return super.onKeyDown(keyCode, event)
                }
            val forward = if (invertVolumeKeys) !isDown else isDown
            handleVolumeAction(action, forward, nav, textNav, comicNav, readerVm)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleVolumeAction(
        action: VolumeKeyAction,
        forward: Boolean,
        nav: ReaderNavigatorController?,
        textNav: TextReaderNavigatorController?,
        comicNav: ComicReaderNavigatorController?,
        readerVm: ReaderViewModel?,
    ) {
        val format =
            readerVm
                ?.uiState
                ?.value
                ?.book
                ?.format
        val isText = format?.isPlainOrMarkdown == true || readerVm?.uiState?.value?.analyzedTextBook != null
        val isComic = format?.isComic == true
        when (action) {
            VolumeKeyAction.SYSTEM_VOLUME -> Unit
            VolumeKeyAction.PAGE_TURN -> {
                when {
                    isComic -> if (forward) comicNav?.goForward() else comicNav?.goBackward()
                    isText -> if (forward) textNav?.goForward() else textNav?.goBackward()
                    else -> if (forward) nav?.goForward(animated = true) else nav?.goBackward(animated = true)
                }
            }
            VolumeKeyAction.CHAPTER_JUMP -> {
                val vm = readerVm ?: return
                val ui = vm.uiState.value
                val toc = ui.tocItems
                if (toc.isEmpty()) return
                val currentIdx = toc.indexOfFirst { it.href == ui.currentLocator?.href }.takeIf { it >= 0 } ?: 0
                val target = toc[(currentIdx + if (forward) 1 else -1).coerceIn(0, toc.lastIndex)]
                when {
                    isComic -> comicNav?.goToPage(target.href.removePrefix("page:").toIntOrNull() ?: 0)
                    isText -> textNav?.goToLine(target.href.removePrefix("line:").toIntOrNull() ?: 0)
                    else ->
                        vm.openedPublication.value?.let { pub ->
                            nav?.goToHref(target.href, pub, animated = ui.settings.animatePageTurns)
                        }
                }
            }
            VolumeKeyAction.BRIGHTNESS -> {
                val delta = if (forward) -VOLUME_BRIGHTNESS_STEP else VOLUME_BRIGHTNESS_STEP
                readerVm?.updateSettings { current ->
                    val base = current.brightnessOverride ?: DEFAULT_VOLUME_BRIGHTNESS
                    current.copy(brightnessOverride = (base + delta).coerceIn(MIN_VOLUME_BRIGHTNESS, 1f))
                }
            }
        }
    }

    private inline fun <reified VM : ViewModel> simpleFactory(crossinline creator: () -> VM): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = creator() as T
        }

    companion object {
        private const val ROUTE_LIBRARY = "library"
        private const val ROUTE_SETTINGS = "settings"
        private const val ROUTE_ABOUT = "about"
        private const val ROUTE_LIBRARY_SETTINGS = "library_settings"
        private const val ROUTE_OVERLAY_GLASS_SETTINGS = "overlay_glass_settings"
        private const val ROUTE_BACKUP_RESTORE = "backup_restore"
        private const val ARG_BOOK_ID = "bookId"
        private const val ROUTE_THEME_STUDIO = "theme_studio"
        private const val ROUTE_THEME_STUDIO_PATTERN = "$ROUTE_THEME_STUDIO?$ARG_BOOK_ID={$ARG_BOOK_ID}"
        private const val ROUTE_READER_DEFAULTS = "reader_defaults"
        private const val ROUTE_READER_LAYOUT_STUDIO = "reader_layout_studio"
        private const val ROUTE_TXT_SETTINGS = "txt_settings"
        private const val ROUTE_GESTURE_STUDIO = "gesture_studio"
        private const val ROUTE_TTS_SETTINGS = "tts_settings"
        private const val TTS_GEMINI_KEY_ID = "tts_gemini_api_key"
        private const val TTS_OPENAI_KEY_ID = "tts_openai_api_key"
        private const val ROUTE_LOCAL_AI_SETTINGS = "local_ai_settings"
        private const val ROUTE_DICTIONARY_SETTINGS = "dictionary_settings"
        private const val ROUTE_NOTES = "notes"
        private const val ROUTE_SEARCH = "search"
        private const val ROUTE_STATS = "reading_stats"
        private const val ROUTE_BOOK_DETAIL = "book_detail/{$ARG_BOOK_ID}"
        private const val ROUTE_FILE_SCAN = "file_scan"
        private const val ROUTE_STORAGE_CACHE = "storage_cache"
        private const val ROUTE_DEVELOPER_OPTIONS = "developer_options"
        private const val ROUTE_TOOLBOX = "toolbox"
        private const val ROUTE_SOURCES = "sources"
        private const val PUSH_ANIM_MS = 300
        private const val PUSH_FADE_MS = 280
        private const val PUSH_PARALLAX_FRACTION = 0.24f
        private const val PUSH_UNDERLAY_ALPHA = 0.45f
        private val PushAnimEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
        private val PUSH_ANIMATED_ROUTES =
            setOf(
                ROUTE_SETTINGS,
                ROUTE_ABOUT,
                ROUTE_LIBRARY_SETTINGS,
                ROUTE_OVERLAY_GLASS_SETTINGS,
                ROUTE_BACKUP_RESTORE,
                ROUTE_THEME_STUDIO,
                ROUTE_THEME_STUDIO_PATTERN,
                ROUTE_READER_DEFAULTS,
                ROUTE_READER_LAYOUT_STUDIO,
                ROUTE_TXT_SETTINGS,
                ROUTE_GESTURE_STUDIO,
                ROUTE_TTS_SETTINGS,
                ROUTE_LOCAL_AI_SETTINGS,
                ROUTE_DICTIONARY_SETTINGS,
                ROUTE_NOTES,
                ROUTE_SEARCH,
                ROUTE_STATS,
                ROUTE_BOOK_DETAIL,
                ROUTE_FILE_SCAN,
                ROUTE_STORAGE_CACHE,
                ROUTE_DEVELOPER_OPTIONS,
                ROUTE_TOOLBOX,
                ROUTE_SOURCES,
            )

        private const val ROUTE_READER = "reader/{$ARG_BOOK_ID}"
        private const val FLOATING_BOTTOM_BAR_FALLBACK_CLEARANCE_DP = 104
        private const val VOLUME_BRIGHTNESS_STEP = 0.08f
        private const val DEFAULT_VOLUME_BRIGHTNESS = 0.5f
        private const val MIN_VOLUME_BRIGHTNESS = 0.01f

        private fun isPushAnimatedRoute(route: String?): Boolean = route != null && route in PUSH_ANIMATED_ROUTES
    }
}

private const val ADAPTIVE_ICON_PREVIEW_SCALE = 1.5f

private val TopLeftDiagonalShape =
    GenericShape { size, _ ->
        moveTo(0f, 0f)
        lineTo(size.width, 0f)
        lineTo(0f, size.height)
        close()
    }

@Composable
private fun AdaptiveIconLayers(
    bgContent: @Composable () -> Unit,
    fgResId: Int,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        bgContent()
        Image(
            painter = painterResource(fgResId),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = ADAPTIVE_ICON_PREVIEW_SCALE,
                        scaleY = ADAPTIVE_ICON_PREVIEW_SCALE,
                    ),
        )
    }
}

@Composable
private fun DrawableBackground(resId: Int) {
    Image(
        painter = painterResource(resId),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun AppIconPreviewTile(
    aliasSuffix: String,
    modifier: Modifier = Modifier,
    splitAutoPreview: Boolean = true,
) {
    when (aliasSuffix) {
        ".LauncherClassic" -> {
            if (splitAutoPreview) {
                Box(modifier = modifier) {
                    AdaptiveIconLayers(
                        bgContent = { DrawableBackground(R.drawable.ic_launcher_dark_background) },
                        fgResId = R.drawable.ic_launcher_dark_foreground,
                        modifier = Modifier.fillMaxSize(),
                    )
                    AdaptiveIconLayers(
                        bgContent = { DrawableBackground(R.drawable.ic_launcher_light_background) },
                        fgResId = R.drawable.ic_launcher_light_foreground,
                        modifier = Modifier.fillMaxSize().clip(TopLeftDiagonalShape),
                    )
                }
            } else if (androidx.compose.foundation.isSystemInDarkTheme()) {
                AdaptiveIconLayers(
                    bgContent = { DrawableBackground(R.drawable.ic_launcher_dark_background) },
                    fgResId = R.drawable.ic_launcher_dark_foreground,
                    modifier = modifier,
                )
            } else {
                AdaptiveIconLayers(
                    bgContent = { DrawableBackground(R.drawable.ic_launcher_light_background) },
                    fgResId = R.drawable.ic_launcher_light_foreground,
                    modifier = modifier,
                )
            }
        }
        ".LauncherLight" -> {
            AdaptiveIconLayers(
                bgContent = { DrawableBackground(R.drawable.ic_launcher_light_background) },
                fgResId = R.drawable.ic_launcher_light_foreground,
                modifier = modifier,
            )
        }
        ".LauncherDark" -> {
            AdaptiveIconLayers(
                bgContent = { DrawableBackground(R.drawable.ic_launcher_dark_background) },
                fgResId = R.drawable.ic_launcher_dark_foreground,
                modifier = modifier,
            )
        }
        ".LauncherOatStudy" -> {
            AdaptiveIconLayers(
                bgContent = { Box(Modifier.fillMaxSize().background(colorResource(R.color.ic_oat_study_bg))) },
                fgResId = R.drawable.ic_launcher_light_foreground,
                modifier = modifier,
            )
        }
        ".LauncherWarmNight" -> {
            AdaptiveIconLayers(
                bgContent = { Box(Modifier.fillMaxSize().background(colorResource(R.color.ic_warm_night_bg))) },
                fgResId = R.drawable.ic_launcher_dark_foreground,
                modifier = modifier,
            )
        }
        ".LauncherSlate" -> {
            AdaptiveIconLayers(
                bgContent = { Box(Modifier.fillMaxSize().background(colorResource(R.color.ic_slate_bg))) },
                fgResId = R.drawable.ic_launcher_dark_foreground,
                modifier = modifier,
            )
        }
        ".LauncherRibbonAuto" -> {
            AdaptiveIconLayers(
                bgContent = { DrawableBackground(R.drawable.ic_launcher_ribbon_auto_background) },
                fgResId = R.drawable.ic_launcher_ribbon_auto_foreground,
                modifier = modifier,
            )
        }
        ".LauncherRibbonLight" -> {
            AdaptiveIconLayers(
                bgContent = { DrawableBackground(R.drawable.ic_launcher_ribbon_light_background) },
                fgResId = R.drawable.ic_launcher_ribbon_light_foreground,
                modifier = modifier,
            )
        }
        ".LauncherRibbonDark" -> {
            AdaptiveIconLayers(
                bgContent = { DrawableBackground(R.drawable.ic_launcher_ribbon_dark_background) },
                fgResId = R.drawable.ic_launcher_ribbon_dark_foreground,
                modifier = modifier,
            )
        }
        ".LauncherRibbonOatStudy" -> {
            AdaptiveIconLayers(
                bgContent = { DrawableBackground(R.drawable.ic_launcher_ribbon_oat_study_background) },
                fgResId = R.drawable.ic_launcher_ribbon_oat_study_foreground,
                modifier = modifier,
            )
        }
        ".LauncherRibbonWarmNight" -> {
            AdaptiveIconLayers(
                bgContent = { DrawableBackground(R.drawable.ic_launcher_ribbon_warm_night_background) },
                fgResId = R.drawable.ic_launcher_ribbon_warm_night_foreground,
                modifier = modifier,
            )
        }
        ".LauncherRibbonSlate" -> {
            AdaptiveIconLayers(
                bgContent = { DrawableBackground(R.drawable.ic_launcher_ribbon_slate_background) },
                fgResId = R.drawable.ic_launcher_ribbon_slate_foreground,
                modifier = modifier,
            )
        }
    }
}
