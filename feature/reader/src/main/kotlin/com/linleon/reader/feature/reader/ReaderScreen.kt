package com.linleon.reader.feature.reader

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.ApplyGlassWindowBlur
import com.linleon.reader.core.ui.components.ConvertToUtf8Dialog
import com.linleon.reader.core.ui.components.ErrorStateView
import com.linleon.reader.core.ui.components.LoadingStateView
import com.linleon.reader.core.ui.components.LocalQuietGlassBackdrop
import com.linleon.reader.core.ui.components.LocalQuietGlassConfig
import com.linleon.reader.core.ui.components.LocalQuietGlassContentColor
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassEnvironment
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QUIET_POPUP_MENU_ICON_SIZE
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietFloatingNavPillBar
import com.linleon.reader.core.ui.components.QuietFloatingNavTab
import com.linleon.reader.core.ui.components.QuietGlassConsumerRequest
import com.linleon.reader.core.ui.components.QuietGlassEnvironment
import com.linleon.reader.core.ui.components.QuietGlassHostKind
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.QuietGlassTier
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietPopupMenu
import com.linleon.reader.core.ui.components.QuietPopupMenuDivider
import com.linleon.reader.core.ui.components.QuietPopupMenuItem
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.WhyConvertUtf8Dialog
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.captureQuietGlassBackdrop
import com.linleon.reader.core.ui.components.captureQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.combineQuietGlassDemand
import com.linleon.reader.core.ui.components.quietPressHighlight
import com.linleon.reader.core.ui.components.rememberMaterialQuietChrome
import com.linleon.reader.core.ui.components.rememberQuietGlassBackdropState
import com.linleon.reader.core.ui.components.rememberQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.resolveQuietGlassDecision
import com.linleon.reader.core.ui.components.resolveQuietGlassStyleMode
import com.linleon.reader.core.ui.components.toQuietGlassCapability
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.comic.ComicBookReaderView
import com.linleon.reader.feature.reader.comic.ComicDirectionTogglePill
import com.linleon.reader.feature.reader.comic.ComicReaderNavigatorController
import com.linleon.reader.feature.reader.gaze.GazeCalibration
import com.linleon.reader.feature.reader.gaze.GazeCalibrationOverlay
import com.linleon.reader.feature.reader.gaze.GazeControlSheet
import com.linleon.reader.feature.reader.gaze.GazeModelDownloader
import com.linleon.reader.feature.reader.gaze.GazeProfileMatchDecision
import com.linleon.reader.feature.reader.gaze.GazeProfileMatcher
import com.linleon.reader.feature.reader.gaze.GazeReadingOverlay
import com.linleon.reader.feature.reader.gaze.GazeScrollConfig
import com.linleon.reader.feature.reader.gaze.GazeScrollMode
import com.linleon.reader.feature.reader.gaze.GazeScrollStateMachine
import com.linleon.reader.feature.reader.gaze.GazeSessionState
import com.linleon.reader.feature.reader.gaze.GazeStepOutput
import com.linleon.reader.feature.reader.gaze.GazeTrackerEngine
import com.linleon.reader.feature.reader.gaze.StationaryGazeCalibrationOverlay
import com.linleon.reader.feature.reader.ir.IrFootnotePreview
import com.linleon.reader.feature.reader.ir.IrSearchScope
import com.linleon.reader.feature.reader.ir.NativeBookIrBridge
import com.linleon.reader.feature.reader.ir.RUST_LAST_PAGE_SENTINEL
import com.linleon.reader.feature.reader.ir.RustFootnotePreviewData
import com.linleon.reader.feature.reader.ir.RustFootnotePreviewPopup
import com.linleon.reader.feature.reader.ir.RustOverlaySpan
import com.linleon.reader.feature.reader.ir.RustRenderNavigatorController
import com.linleon.reader.feature.reader.ir.RustRenderView
import com.linleon.reader.feature.reader.ir.resolveRustFootnotePreview
import com.linleon.reader.feature.reader.lookup.TextLookupDialog
import com.linleon.reader.feature.reader.session.OpenedPublication
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.feature.reader.text.HeadingRulesSheet
import com.linleon.reader.feature.reader.text.ImageViewerCloseButton
import com.linleon.reader.feature.reader.text.TextBookReaderView
import com.linleon.reader.feature.reader.text.TextPageRange
import com.linleon.reader.feature.reader.text.TextReaderNavigatorController
import com.linleon.reader.feature.reader.text.TextToolsSheet
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookRenderEngineMode
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.GazeCalibrationProfile
import com.linleon.reader.model.GazeProfileSelectionPolicy
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.IrMathFormat
import com.linleon.reader.model.LocalAiTranslationResult
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.TtsPlayerGlassStyle
import com.linleon.reader.model.TtsSentence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private enum class ReaderDrawerTab { CHAPTERS, STYLE, LIGHTING, VOICE }

private enum class DrawerDetent { COLLAPSED, HALF, FULL }

internal inline fun pageSnapshotSignatureFor(
    format: BookFormat?,
    create: () -> PageSnapshotSignature,
): PageSnapshotSignature? =
    when (format) {
        null, BookFormat.EPUB, BookFormat.MOBI, BookFormat.AZW3, BookFormat.TXT, BookFormat.MARKDOWN -> create()
        else -> null
    }

/** Callbacks exposed by ReaderScreen. */
data class ReaderScreenCallbacks(
    val onBack: () -> Unit,
    val onOpenTts: () -> Unit,
    val onPickCustomFont: () -> Unit,
    val onDownloadBook: () -> Unit,
    val onPauseDownload: () -> Unit,
    val onCancelDownload: () -> Unit,
    val onLocatorChanged: (LocatorData) -> Unit,
    val onVisibleLineRangeChanged: (Int, Int) -> Unit = { _, _ -> },
    val onVisibleTextPageRangeChanged: (TextPageRange?) -> Unit = {},
    val onForegroundPagesReady: (Int, Int, List<Pair<Int, Int>>) -> Unit = { _, _, _ -> },
    val onAddTextAnnotation: (AnnotationKind, Int, String, String) -> Unit = { _, _, _, _ -> },
    val onAddReadiumAnnotation: (AnnotationKind, LocatorData, String, String) -> Unit = { _, _, _, _ -> },
    val onUpdateAnnotation: (Bookmark, AnnotationKind, String) -> Unit = { _, _, _ -> },
    val onToggleOverlay: () -> Unit,
    val onToggleBookmark: () -> Unit,
    val onDeleteBookmark: (String) -> Unit,
    val onSetTocVisible: (Boolean) -> Unit,
    val onSetSettingsVisible: (Boolean) -> Unit,
    val onSetHeadingRulesVisible: (Boolean) -> Unit = {},
    val onDismissNoChaptersPrompt: () -> Unit = {},
    val onDetectChaptersFromPrompt: () -> Unit = {},
    val onConfirmChapters: () -> Unit = {},
    val onApplyHeadingConfig: (HeadingRuleConfig) -> Unit = {},
    val onApplySuggestedTitle: (String) -> Unit = {},
    val onUndoHeadingConfig: () -> Unit = {},
    val onRunLocalLlm: (HeadingRuleConfig) -> Unit = {},
    val onRunAiPattern: (HeadingRuleConfig, (String?) -> Unit) -> Unit = { _, _ -> },
    val onOpenLocalAiSettings: () -> Unit = {},
    val onOpenDictionarySettings: () -> Unit = {},
    val onTranslateWithLocalAi: (
        suspend (text: String, targetLanguageName: String, targetLanguageCode: String) -> LocalAiTranslationResult
    )? = null,
    val onExtendKeepScreenOn: () -> Unit = {},
    val onSetKeepScreenOnMinutes: (Int) -> Unit = {},
    val onCancelKeepScreenOn: (Boolean) -> Unit = {},
    val onOpenLookup: (String) -> Unit = {},
    val onDismissLookup: () -> Unit = {},
    val onSetCollectionsVisible: (Boolean) -> Unit,
    val onSaveCollections: (Set<String>) -> Unit,
    val onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    val onDismissZoomImage: () -> Unit,
    val onDismissStatus: () -> Unit,
    val onRequestWindowForLine: (Int) -> Unit = {},
    val onRequestWindowForProgression: (Double) -> Unit = {},
    val onRequestWindowShift: (direction: Int, anchorLine: Int) -> Unit = { _, _ -> },
    val onBackgroundPaginationGeometryChanged: (com.linleon.reader.feature.reader.pagination.PaginationGeometry) -> Unit = {},
    val onSetBackgroundPaginationYield: (Boolean) -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onOpenThemeStudio: (bookId: String?) -> Unit = {},
    val onOpenGestureStudio: () -> Unit = {},
    val onOpenTxtSettings: () -> Unit = {},
    val onLoadTxtEncodingCandidates: () -> Unit = {},
    val onApplyTxtCharsetOverride: (String?) -> Unit = {},
    val onRenameTxtHeading: (Int, String) -> Unit = { _, _ -> },
    val onDeleteTxtHeading: (Int) -> Unit = {},
    val onMergeTxtHeadingWithPrevious: (Int) -> Unit = {},
    val onMarkLineAsTxtChapter: (Int, String) -> Unit = { _, _ -> },
    val onCheckTxtTocHealth: () -> Unit = {},
    val onDismissTxtTocHealthReport: () -> Unit = {},
    val onFindMissingTxtChaptersWithAi: () -> Unit = {},
    val onOpenNotes: () -> Unit = {},
    val onOpenBookDetail: () -> Unit = {},
    val onConvertToUtf8: () -> Unit = {},
    val onSetFocusMode: (Boolean) -> Unit = {},
    val onSaveGazeProfile: (GazeCalibrationProfile, Boolean) -> Unit = { _, _ -> },
    val onRenameGazeProfile: (String, String) -> Unit = { _, _ -> },
    val onDeleteGazeProfile: (String) -> Unit = {},
    val onSetGazeProfilePolicy: (GazeProfileSelectionPolicy, String?) -> Unit = { _, _ -> },
    val onTtsPlayPause: () -> Unit = {},
    val onTtsSkipPrevious: () -> Unit = {},
    val onTtsSkipNext: () -> Unit = {},
    val onTtsStop: () -> Unit = {},
    val onTtsTapSentence: (lineIndex: Int?, href: String?, sentenceText: String) -> Unit = { _, _, _ -> },
    val onBookNarrationPlayPause: () -> Unit = {},
    val onBookNarrationSkipPrevious: () -> Unit = {},
    val onBookNarrationSkipNext: () -> Unit = {},
    val onBookNarrationStop: () -> Unit = {},
    val onSetUseBookNarration: (Boolean) -> Unit = {},
    val onSearchQueryChanged: (String) -> Unit = {},
    val onClearSearch: () -> Unit = {},
    val onToggleSearchRegex: () -> Unit = {},
    val onToggleSearchCaseSensitive: () -> Unit = {},
    val onToggleSearchWholeWord: () -> Unit = {},
    val onSetSearchScopeMask: (Int) -> Unit = {},
    val onLoadMoreSearchResults: () -> Unit = {},
    val onSwitchRenderEngineMode: (BookRenderEngineMode) -> Unit = {},
    val onToggleIrNativeMath: () -> Unit = {},
    val onGetCachedIrImage: ((String) -> android.graphics.Bitmap?)? = null,
    val onGetCachedIrSvg: ((String, Int, Int) -> android.graphics.Bitmap?)? = null,
    val onGetCachedIrMath: ((String, IrMathFormat, Boolean, Float, Int, Int) -> android.graphics.Bitmap?)? = null,
    val onLoadIrImage: (suspend (String) -> android.graphics.Bitmap?)? = null,
    val onLoadIrOriginalImage: (suspend (String) -> android.graphics.Bitmap?)? = null,
    val onRenderIrSvg: (suspend (String, Int, Int) -> android.graphics.Bitmap?)? = null,
    val onRenderIrMath: (suspend (String, IrMathFormat, Boolean, Float, Int, Int) -> android.graphics.Bitmap?)? = null,
    val onExtractIrMedia: (suspend (String) -> java.io.File?)? = null,
    val onResolveIrInternalLink: (suspend (Int, String) -> Int?)? = null,
    val onResolveIrFootnotePreview: (suspend (Int, String) -> IrFootnotePreview?)? = null,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    state: ReaderUiState,
    openedPublication: OpenedPublication?,
    navigatorController: ReaderNavigatorController,
    callbacks: ReaderScreenCallbacks,
    textNavigatorController: TextReaderNavigatorController = remember { TextReaderNavigatorController() },
    comicNavigatorController: ComicReaderNavigatorController = remember { ComicReaderNavigatorController() },
    ttsState: com.linleon.reader.model.TtsUiState =
        com.linleon.reader.model
            .TtsUiState(),
    voiceDrawerContent: (@Composable (QuietChromeTokens) -> Unit)? = null,
    isOpeningTransition: Boolean = false,
    isStageSettled: Boolean = true,
    isForegroundOnTop: Boolean = true,
    bookId: String? = state.book?.id?.value,
    pageSnapshotCache: EpubPageSnapshotCache? = null,
    warmEpubPool: WarmEpubFragmentPool? = null,
    modifier: Modifier = Modifier,
) {
    val effectiveBookId =
        bookId ?: state.book
            ?.id
            ?.value
            .orEmpty()
    val effectiveSettings =
        remember(state.settings, effectiveBookId, state.book?.format) {
            state.settings.effectiveSettingsForBook(effectiveBookId, state.book?.format)
        }
    val hasBookThemeOverride = state.settings.hasBookThemeOverride(effectiveBookId)
    val isSystemDark = LocalReaderIsDark.current
    val palette = remember(effectiveSettings, isSystemDark) { ReaderThemeResolver.resolve(effectiveSettings, systemIsDark = isSystemDark) }
    val chrome =
        remember(palette, effectiveSettings.accentColorHex) {
            QuietReaderPalettes.deriveChrome(
                bgHex = palette.backgroundHex,
                inkHex = palette.textHex,
                accentHex = effectiveSettings.accentColorHex,
            )
        }
    val isTtsPlayerActive =
        state.book != null &&
            ttsState.bookId == state.book.id &&
            (
                ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.PLAYING ||
                    ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.PAUSED ||
                    ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.BUFFERING
            )
    val activeTtsSentence = if (isTtsPlayerActive) ttsState.currentSentence else null
    val activeTtsWordStart = if (isTtsPlayerActive) ttsState.activeWordStart else null
    val activeTtsWordEnd = if (isTtsPlayerActive) ttsState.activeWordEnd else null
    var ttsFontScaleMultiplier by remember { mutableFloatStateOf(1f) }
    var ttsAutoFollow by remember { mutableStateOf(true) }
    var lastProgrammaticTtsJumpMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isTtsPlayerActive) {
        if (!isTtsPlayerActive) {
            ttsFontScaleMultiplier = 1f
        }
        ttsAutoFollow = true
    }

    fun pauseTtsAutoFollow() {
        if (isTtsPlayerActive) {
            ttsAutoFollow = false
        }
    }

    fun activeTtsTargetLocator(): LocatorData? {
        val sentenceLocator = activeTtsSentence?.locator ?: return null
        val wordStart = activeTtsWordStart?.coerceAtLeast(0) ?: return sentenceLocator
        return if (sentenceLocator.href.startsWith("line:") && sentenceLocator.position != null) {
            sentenceLocator.copy(position = sentenceLocator.position!! + wordStart)
        } else {
            sentenceLocator
        }
    }

    fun jumpToActiveTtsSentence() {
        val targetLocator = activeTtsTargetLocator() ?: return
        ttsAutoFollow = true
        lastProgrammaticTtsJumpMs = System.currentTimeMillis()
        if (state.analyzedTextBook != null) {
            textNavigatorController.followSpeech(targetLocator, onlyIfOffscreen = false)
        } else {
            navigatorController.goToLocatorJson(targetLocator.toJson(), animated = true)
        }
    }
    LaunchedEffect(activeTtsSentence?.locator, isTtsPlayerActive, ttsAutoFollow, state.analyzedTextBook != null) {
        if (!isTtsPlayerActive || !ttsAutoFollow) return@LaunchedEffect
        val targetLocator = activeTtsTargetLocator() ?: return@LaunchedEffect
        lastProgrammaticTtsJumpMs = System.currentTimeMillis()
        if (state.analyzedTextBook != null) {
            textNavigatorController.followSpeech(targetLocator, onlyIfOffscreen = true)
        } else {
            navigatorController.goToLocatorJson(targetLocator.toJson(), animated = true)
        }
    }

    fun handleReaderLocatorChanged(locator: LocatorData) {
        callbacks.onLocatorChanged(locator)
        if (isTtsPlayerActive && ttsAutoFollow && System.currentTimeMillis() - lastProgrammaticTtsJumpMs > 650L) {
            val sentenceLoc = activeTtsTargetLocator() ?: activeTtsSentence?.locator
            if (sentenceLoc != null) {
                val isPaginated = state.settings.readingMode != ReadingMode.CONTINUOUS_VERTICAL
                val movedAway =
                    if (state.analyzedTextBook != null) {
                        val curLine = locator.href.removePrefix("line:").toIntOrNull()
                        val ttsLine = sentenceLoc.href.removePrefix("line:").toIntOrNull()
                        if (isPaginated) {
                            (curLine != null && ttsLine != null && curLine != ttsLine) ||
                                (
                                    locator.position != null &&
                                        sentenceLoc.position != null &&
                                        kotlin.math.abs(locator.position!! - sentenceLoc.position!!) > 40
                                )
                        } else {
                            curLine != null && ttsLine != null && kotlin.math.abs(curLine - ttsLine) > 6
                        }
                    } else {
                        val progThreshold = if (isPaginated) 0.002 else 0.03
                        locator.href != sentenceLoc.href ||
                            (
                                isPaginated &&
                                    locator.position != null &&
                                    sentenceLoc.position != null &&
                                    locator.position != sentenceLoc.position
                            ) ||
                            kotlin.math.abs((locator.progression ?: 0.0) - (sentenceLoc.progression ?: 0.0)) > progThreshold
                    }
                if (movedAway) {
                    ttsAutoFollow = false
                }
            }
        }
    }
    val animatedTtsFontScale by animateFloatAsState(
        targetValue = if (isTtsPlayerActive) ttsFontScaleMultiplier else 1f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "tts_font_scale",
    )
    val ttsHighlightHex =
        remember(chrome.accent, palette.isDark) {
            val alpha = if (palette.isDark) 0.34f else 0.24f
            val r = (chrome.accent.red * 255).roundToInt().coerceIn(0, 255)
            val g = (chrome.accent.green * 255).roundToInt().coerceIn(0, 255)
            val b = (chrome.accent.blue * 255).roundToInt().coerceIn(0, 255)
            "rgba($r,$g,$b,$alpha)"
        }
    val snackbarHostState = remember { SnackbarHostState() }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var activeDrawerTab by remember { mutableStateOf(ReaderDrawerTab.CHAPTERS) }
    var drawerDetent by remember { mutableStateOf(DrawerDetent.COLLAPSED) }
    var activePopover by remember { mutableStateOf<ReaderDrawerTab?>(null) }
    var floatingLightExpanded by remember { mutableStateOf(false) }
    var showCustomizeControls by remember { mutableStateOf(false) }
    var showTextToolsSheet by remember { mutableStateOf(false) }
    var pendingReplacePhrase by remember { mutableStateOf<String?>(null) }
    var showConvertUtf8Dialog by remember { mutableStateOf(false) }
    var showWhyUtf8Dialog by remember { mutableStateOf(false) }
    var showCompatDetailsDialog by remember { mutableStateOf(false) }
    var dismissedCompatFlags by remember(state.book?.id) { mutableStateOf(0) }
    var noteDraft by remember { mutableStateOf<NoteEditorDraft?>(null) }
    var pendingNoteLocator by remember { mutableStateOf<LocatorData?>(null) }
    var searchExpanded by remember { mutableStateOf(false) }
    var extraDimExpanded by remember { mutableStateOf(false) }
    var activeLayoutDrag by remember { mutableStateOf<ActiveLayoutDrag?>(null) }
    var lastLayoutDrag by remember { mutableStateOf<ActiveLayoutDrag?>(null) }
    val isGhostingLayout = activeLayoutDrag != null
    var liveGuideGeometry by remember { mutableStateOf(ReaderLiveGuideGeometry()) }
    val hudGhostAlpha by animateFloatAsState(
        targetValue = if (isGhostingLayout) 0f else 1f,
        animationSpec = tween(durationMillis = if (isGhostingLayout) 180 else 220),
        label = "layout drag hud ghost alpha",
    )
    var styleDrawerTabIndex by remember { mutableIntStateOf(0) }
    var isGestureSectionVisible by remember { mutableStateOf(false) }
    var isTapZoneAdjusting by remember { mutableStateOf(false) }
    var tapZoneOpenedFromPopover by remember { mutableStateOf(false) }
    val handleLayoutDragChange: (ActiveLayoutDrag?) -> Unit = { drag ->
        if (drag != null) lastLayoutDrag = drag
        activeLayoutDrag = drag
    }
    var activeSearchIdx by remember { mutableIntStateOf(0) }
    var topOverlayHeightPx by remember { mutableFloatStateOf(0f) }
    var bottomDrawerHeightPx by remember { mutableFloatStateOf(0f) }
    var miniPlayerHeightPx by remember { mutableFloatStateOf(0f) }
    var searchReturnState by remember(state.book?.id) { mutableStateOf(SearchReturnState()) }
    var jumpHistory by remember(state.book?.id) { mutableStateOf(JumpHistoryState()) }
    var jumpStackExpanded by remember(state.book?.id) { mutableStateOf(false) }
    var jumpPreviewItem by remember(state.book?.id) { mutableStateOf<JumpStackItem?>(null) }
    LaunchedEffect(state.settings.rememberJumpPosition) {
        if (!state.settings.rememberJumpPosition) {
            jumpHistory = jumpHistory.clear()
        }
    }
    val book = state.book
    val analyzedTextBook = state.analyzedTextBook
    val headingRuleConfig = state.headingRuleConfig
    val isPlainTextBook = analyzedTextBook != null && book?.format?.isPlainOrMarkdown == true
    val isRustRenderActive =
        state.activeRenderEngineMode == BookRenderEngineMode.RUST_RENDER &&
            state.settings.rustRenderEngineEnabled &&
            state.rustRenderBookHandle != 0L
    val isNativeTextRender = analyzedTextBook != null && !isRustRenderActive
    val isComicBook =
        book?.format?.isComic == true && (state.comicArchivePath != null || state.comicLoadFailed)
    val hasReadableContent = openedPublication != null || isNativeTextRender || isRustRenderActive || isComicBook
    var rustChapterIndex by remember(state.rustRenderBookHandle, state.rustRenderChapterIndex) {
        mutableIntStateOf(state.rustRenderChapterIndex)
    }
    var rustPendingInitialPage by remember(state.rustRenderBookHandle) { mutableStateOf<Int?>(null) }
    var rustCurrentPageIndex by remember(state.rustRenderBookHandle) { mutableIntStateOf(0) }
    var rustChapterPageCount by remember(state.rustRenderBookHandle) { mutableIntStateOf(0) }
    var rustBookPagePrefixSums by remember(state.rustRenderBookHandle) { mutableStateOf<IntArray?>(null) }
    var rustBookTotalPages by remember(state.rustRenderBookHandle) { mutableIntStateOf(0) }
    var activeRustFootnote by remember(state.rustRenderBookHandle) {
        mutableStateOf<RustFootnotePreviewData?>(null)
    }
    val rustNavigatorController = remember { RustRenderNavigatorController() }

    fun jumpToRustLocation(
        href: String?,
        position: Int? = null,
        progression: Double? = null,
    ) {
        val maxCh = (state.rustRenderChapterCount - 1).coerceAtLeast(0)
        val parsedCh =
            href?.let { h ->
                parseIrChapterIndex(h)
                    ?: state.tocItems.indexOfFirst { it.href == h }.takeIf { it >= 0 }
            }
        val targetCh =
            when {
                parsedCh != null -> parsedCh.coerceIn(0, maxCh)
                progression != null && state.rustRenderChapterCount > 0 ->
                    (progression * maxCh).roundToInt().coerceIn(0, maxCh)
                else -> rustChapterIndex
            }
        if (targetCh != rustChapterIndex) {
            rustPendingInitialPage = position?.takeIf { it >= 0 } ?: 0
            rustChapterIndex = targetCh
        } else if (position != null && position >= 0) {
            rustNavigatorController.goToPage(position)
        }
    }
    val windowSize = LocalWindowInfo.current.containerSize
    val isLandscape = windowSize.width > windowSize.height
    val snapshotSignature =
        pageSnapshotSignatureFor(book?.format) {
            remember(effectiveSettings, palette.isDark, isLandscape, state.currentLocator) {
                PageSnapshotSignature.from(
                    settings = effectiveSettings,
                    isDark = palette.isDark,
                    isLandscape = isLandscape,
                    locator = state.currentLocator,
                )
            }
        }
    var epubFirstPaintReady by remember(effectiveBookId) {
        mutableStateOf(
            effectiveBookId.isNotBlank() && warmEpubPool?.hasWarmFragmentFor(effectiveBookId) == true,
        )
    }
    var nativeFirstPaintReady by remember(effectiveBookId) { mutableStateOf(false) }
    var snapshotBitmap by remember(effectiveBookId, snapshotSignature != null) {
        val bmp =
            if (
                state.settings.epubLastPageSnapshotEnabled &&
                snapshotSignature != null &&
                !epubFirstPaintReady &&
                !nativeFirstPaintReady &&
                effectiveBookId.isNotBlank()
            ) {
                pageSnapshotCache?.getInMemory(effectiveBookId, snapshotSignature)
            } else {
                null
            }
        if (effectiveBookId.isNotBlank()) {
            ColdLaunchPerf.mark("snapshot_in_memory_hit", "hit=${bmp != null}")
        }
        mutableStateOf(bmp)
    }
    if (snapshotSignature != null) {
        LaunchedEffect(effectiveBookId, snapshotSignature, state.settings.epubLastPageSnapshotEnabled) {
            if (
                !state.settings.epubLastPageSnapshotEnabled ||
                epubFirstPaintReady ||
                nativeFirstPaintReady ||
                effectiveBookId.isBlank() ||
                pageSnapshotCache == null
            ) {
                return@LaunchedEffect
            }
            if (snapshotBitmap == null) {
                val t0 = ColdLaunchPerf.nowMs()
                val loaded = pageSnapshotCache.load(effectiveBookId, snapshotSignature)
                ColdLaunchPerf.mark("snapshot_disk_load", "ms=${ColdLaunchPerf.nowMs() - t0} hit=${loaded != null}")
                snapshotBitmap = loaded
            }
        }
    }
    LaunchedEffect(effectiveBookId, openedPublication) {
        if (openedPublication != null && !epubFirstPaintReady) {
            delay(1200L)
            epubFirstPaintReady = true
        }
    }
    val showSnapshotOverlay =
        snapshotBitmap != null &&
            snapshotSignature != null &&
            state.settings.epubLastPageSnapshotEnabled &&
            !isComicBook &&
            !isRustRenderActive &&
            (state.isLoading || (isNativeTextRender && !nativeFirstPaintReady) || (!isNativeTextRender && !epubFirstPaintReady))
    LaunchedEffect(showSnapshotOverlay) {
        if (snapshotBitmap != null && !showSnapshotOverlay) {
            ColdLaunchPerf.mark("snapshot_overlay_hidden")
        }
    }
    val snapshotAlpha by animateFloatAsState(
        targetValue = if (showSnapshotOverlay) 1f else 0f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "epub_snapshot_fade",
    )
    val nativeCaptureLayer = rememberGraphicsLayer()
    val snapshotCaptureScope = rememberCoroutineScope()
    val captureNativeSnapshot: () -> Unit = {
        val sig = snapshotSignature
        if (
            state.settings.epubLastPageSnapshotEnabled &&
            isNativeTextRender &&
            nativeFirstPaintReady &&
            !state.isLoading &&
            effectiveBookId.isNotBlank() &&
            sig != null &&
            pageSnapshotCache != null
        ) {
            snapshotCaptureScope.launch {
                runCatching {
                    val raw = nativeCaptureLayer.toImageBitmap().asAndroidBitmap()
                    val softwareBmp =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && raw.config == Bitmap.Config.HARDWARE) {
                            raw.copy(Bitmap.Config.ARGB_8888, false)
                        } else {
                            raw
                        }
                    if (softwareBmp != null) {
                        pageSnapshotCache.saveAsync(effectiveBookId, softwareBmp, sig)
                    }
                }
            }
        }
    }
    DisposableEffect(
        textNavigatorController,
        effectiveBookId,
        snapshotSignature,
        isNativeTextRender,
        nativeFirstPaintReady,
        state.isLoading,
    ) {
        textNavigatorController.captureSnapshot = captureNativeSnapshot
        onDispose {
            if (textNavigatorController.captureSnapshot === captureNativeSnapshot) {
                textNavigatorController.captureSnapshot = null
            }
        }
    }
    LaunchedEffect(
        effectiveBookId,
        isNativeTextRender,
        nativeFirstPaintReady,
        state.isLoading,
        state.showOverlay,
        state.currentLocator,
        snapshotSignature,
        state.settings.epubLastPageSnapshotEnabled,
    ) {
        if (
            isNativeTextRender &&
            nativeFirstPaintReady &&
            !state.isLoading &&
            !state.showOverlay &&
            state.settings.epubLastPageSnapshotEnabled
        ) {
            delay(900L)
            captureNativeSnapshot()
        }
    }
    val currentChapterTitle = state.currentLocator?.title?.takeIf { it.isNotBlank() } ?: ""
    var comicRtlOverride by rememberSaveable(book?.id?.value) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(state.settings.comicReadingDirectionRtl) { comicRtlOverride = null }
    val comicRtl = comicRtlOverride ?: state.settings.comicReadingDirectionRtl
    val inlineAnnotations =
        remember(state.bookmarks) {
            state.bookmarks.mapNotNull { bm ->
                val kind = BookmarkAnnotationCodec.kindOf(bm)
                if (kind == AnnotationKind.BOOKMARK) return@mapNotNull null
                val line =
                    LocatorCodec
                        .decode(bm.locatorJson)
                        ?.href
                        ?.takeIf { it.startsWith("line:") }
                        ?.removePrefix("line:")
                        ?.toIntOrNull()
                        ?: return@mapNotNull null
                TextInlineAnnotation(
                    bookmarkId = bm.id,
                    kind = kind,
                    lineIndex = line,
                    text = bm.excerpt,
                    note = BookmarkAnnotationCodec.noteOf(bm),
                )
            }
        }

    val topControls =
        remember(state.settings.readerTopBarItems, state.settings.readerHiddenControls, isPlainTextBook) {
            state.settings.readerTopBarItems
                .mapNotNull(ReaderControlItem::fromId)
                .filter { it.id !in state.settings.readerHiddenControls && (!it.textBookOnly || isPlainTextBook) }
        }
    val bottomControls =
        remember(
            state.settings.readerBottomBarItems,
            state.settings.readerHiddenControls,
            state.settings.showReaderBottomTabBar,
            isPlainTextBook,
        ) {
            if (!state.settings.showReaderBottomTabBar) {
                emptyList()
            } else {
                state.settings.readerBottomBarItems
                    .mapNotNull(ReaderControlItem::fromId)
                    .filter { it.id !in state.settings.readerHiddenControls && (!it.textBookOnly || isPlainTextBook) }
            }
        }
    val activeReplacementRules =
        remember(state.settings.textReplacementRules, book?.id?.value) {
            state.settings.activeReplacementRulesForBook(book?.id?.value)
        }
    val textToolsActiveCount =
        (if (state.settings.chineseScriptMode != com.linleon.reader.model.ChineseScriptMode.ORIGINAL) 1 else 0) +
            activeReplacementRules.size
    val overflowControls =
        remember(
            topControls,
            bottomControls,
            state.settings.readerMenuOrder,
            state.settings.readerBottomBarItems,
            state.settings.readerHiddenControls,
            isPlainTextBook,
        ) {
            resolveOverflowControls(
                settings = state.settings,
                isTextBook = isPlainTextBook,
            )
        }

    fun recordJumpOrigin() {
        if (!state.settings.rememberJumpPosition) return
        val pageNum =
            if (isComicBook) {
                state.currentLocator
                    ?.href
                    ?.removePrefix("page:")
                    ?.toIntOrNull()
                    ?.plus(1)
            } else {
                null
            }
        jumpHistory =
            jumpHistory.push(
                locator = state.currentLocator,
                chapterTitle = currentChapterTitle,
                progression = state.currentProgression,
                pageNumber = pageNum,
            )
    }

    fun selectTocItem(item: TocItem) {
        recordJumpOrigin()
        pauseTtsAutoFollow()
        when {
            isComicBook -> {
                val page = item.href.removePrefix("page:").toIntOrNull() ?: 0
                comicNavigatorController.goToPage(page)
            }
            isRustRenderActive -> {
                val tocIdx = state.tocItems.indexOf(item).takeIf { it >= 0 }
                val targetCh = parseIrChapterIndex(item.href) ?: tocIdx ?: 0
                val maxCh = (state.rustRenderChapterCount - 1).coerceAtLeast(0)
                val clamped = targetCh.coerceIn(0, maxCh)
                if (clamped != rustChapterIndex) {
                    rustPendingInitialPage = 0
                    rustChapterIndex = clamped
                } else {
                    rustNavigatorController.goToPage(0)
                }
            }
            isNativeTextRender -> {
                val line = item.href.removePrefix("line:").toIntOrNull() ?: 0
                textNavigatorController.goToLine(line)
            }
            openedPublication != null -> {
                navigatorController.goToHref(item.href, openedPublication, state.settings.animatePageTurns)
            }
        }
        drawerDetent = DrawerDetent.COLLAPSED
        activePopover = null
    }

    fun jumpToSearchMatch(match: TextSearchMatch) {
        pauseTtsAutoFollow()
        // Record the pre-search location once before the first jump; subsequent jumps keep it intact.
        val isFirstSearchJump = !searchReturnState.hasJumpedFromSearch
        searchReturnState =
            searchReturnState.onSearchJump(
                currentLocator = state.currentLocator,
                currentChapterTitle = currentChapterTitle,
                currentProgression = state.currentProgression,
            )
        if (isFirstSearchJump) {
            val origin = searchReturnState.anchor
            if (origin != null && state.settings.rememberJumpPosition) {
                jumpHistory =
                    jumpHistory.push(
                        locator = origin.locator,
                        chapterTitle = origin.chapterTitle,
                        progression = origin.progression,
                        kind = JumpOriginKind.SEARCH,
                    )
            }
        }
        when {
            isRustRenderActive -> {
                val decoded = match.locatorJson?.let { LocatorCodec.decode(it) }
                jumpToRustLocation(
                    href = decoded?.href ?: match.tocHref,
                    position = decoded?.position,
                    progression = decoded?.totalProgression,
                )
            }
            match.lineIndex >= 0 -> textNavigatorController.goToSearchMatch(match)
            match.locatorJson != null ->
                navigatorController.goToLocatorJson(match.locatorJson, state.settings.animatePageTurns)
            match.tocHref != null ->
                state.tocItems.firstOrNull { it.href == match.tocHref }?.let(::selectTocItem)
        }
    }

    fun returnToPreSearchLocation() {
        val anchor = searchReturnState.anchor ?: return
        pauseTtsAutoFollow()
        when {
            isComicBook -> {
                val page =
                    anchor.locator.href
                        .removePrefix("page:")
                        .toIntOrNull()
                if (page != null) {
                    comicNavigatorController.goToPage(page)
                } else {
                    comicNavigatorController.goToProgression(anchor.progression)
                }
            }
            isRustRenderActive ->
                jumpToRustLocation(
                    href = anchor.locator.href,
                    position = anchor.locator.position,
                    progression = anchor.progression,
                )
            isNativeTextRender -> textNavigatorController.returnToSearchOrigin(anchor)
            else -> navigatorController.goToLocatorJson(anchor.locator.toJson(), state.settings.animatePageTurns)
        }
        if (jumpHistory.latest?.locator == anchor.locator) {
            jumpHistory = jumpHistory.pop().second
        }
        searchReturnState = searchReturnState.clear()
        if (searchExpanded) {
            searchExpanded = false
            activeSearchIdx = 0
            callbacks.onClearSearch()
        }
    }

    fun returnToJumpStackItem(item: JumpStackItem) {
        jumpStackExpanded = false
        val historyIndex = item.historyIndex
        if (historyIndex == null) {
            returnToPreSearchLocation()
            return
        }
        val (target, nextHistory) = jumpHistory.popThrough(historyIndex)
        if (target == null) return
        jumpHistory = nextHistory
        val clearedSearch =
            item.entry.kind == JumpOriginKind.SEARCH ||
                searchReturnState.anchor?.locator == target.locator
        if (clearedSearch) {
            searchReturnState = searchReturnState.clear()
            if (searchExpanded) {
                searchExpanded = false
                activeSearchIdx = 0
                callbacks.onClearSearch()
            }
        }
        pauseTtsAutoFollow()
        when {
            isComicBook -> {
                val page =
                    target.locator.href
                        .removePrefix("page:")
                        .toIntOrNull()
                if (page != null) {
                    comicNavigatorController.goToPage(page)
                } else {
                    comicNavigatorController.goToProgression(target.progression)
                }
            }
            isRustRenderActive -> {
                jumpToRustLocation(
                    href = target.locator.href,
                    position = target.locator.position,
                    progression = target.progression,
                )
            }
            isNativeTextRender -> {
                val line =
                    target.locator.href
                        .takeIf { it.startsWith("line:") }
                        ?.removePrefix("line:")
                        ?.toIntOrNull()
                if (line != null) {
                    textNavigatorController.goToAnchor(line, target.locator.position ?: 0)
                } else {
                    textNavigatorController.goToProgression(target.progression)
                }
            }
            else -> {
                navigatorController.goToLocatorJson(target.locator.toJson(), state.settings.animatePageTurns)
            }
        }
    }

    fun dismissJumpStackItem(item: JumpStackItem) {
        val historyIndex = item.historyIndex
        if (historyIndex != null) {
            jumpHistory = jumpHistory.removeAt(historyIndex)
        }
        if (item.entry.kind == JumpOriginKind.SEARCH || searchReturnState.anchor?.locator == item.entry.locator) {
            searchReturnState = searchReturnState.clear()
        }
    }

    fun enterSearchMode() {
        if (!state.showOverlay) callbacks.onToggleOverlay()
        drawerDetent = DrawerDetent.COLLAPSED
        activeDrawerTab = ReaderDrawerTab.CHAPTERS
        activePopover = null
        floatingLightExpanded = false
        extraDimExpanded = false
        searchExpanded = true
        searchReturnState =
            searchReturnState.captureOriginIfAbsent(
                locator = state.currentLocator,
                chapterTitle = currentChapterTitle,
                progression = state.currentProgression,
            )
    }

    fun stepSearch(delta: Int) {
        val matches = state.searchMatches
        if (matches.isNotEmpty()) {
            val nextIdx = (activeSearchIdx + delta + matches.size) % matches.size
            activeSearchIdx = nextIdx
            jumpToSearchMatch(matches[nextIdx])
        }
    }

    fun selectBookmarkItem(bookmark: Bookmark) {
        recordJumpOrigin()
        pauseTtsAutoFollow()
        when {
            isComicBook -> {
                val decoded = LocatorCodec.decode(bookmark.locatorJson)
                val page = decoded?.href?.removePrefix("page:")?.toIntOrNull()
                if (page != null) {
                    comicNavigatorController.goToPage(page)
                } else {
                    comicNavigatorController.goToProgression(bookmark.progression)
                }
            }
            isRustRenderActive -> {
                val decoded = LocatorCodec.decode(bookmark.locatorJson)
                jumpToRustLocation(
                    href = decoded?.href,
                    position = decoded?.position,
                    progression = bookmark.progression,
                )
            }
            isNativeTextRender -> {
                val decoded = LocatorCodec.decode(bookmark.locatorJson)
                val line = decoded?.href?.removePrefix("line:")?.toIntOrNull()
                if (line != null) {
                    textNavigatorController.goToAnchor(line, decoded.position ?: 0)
                } else {
                    textNavigatorController.goToProgression(bookmark.progression)
                }
            }
            else -> {
                navigatorController.goToLocatorJson(bookmark.locatorJson, state.settings.animatePageTurns)
            }
        }
        drawerDetent = DrawerDetent.COLLAPSED
        activePopover = null
    }

    var isAutoScrolling by rememberSaveable(effectiveBookId) { mutableStateOf(false) }
    var isAutoScrollPaused by rememberSaveable(effectiveBookId) { mutableStateOf(false) }
    val latestAutoScrollSpeedDp by rememberUpdatedState(state.settings.sanitizedAutoScrollSpeedDpPerSec)
    val latestAutoScrollPageIntervalSec by rememberUpdatedState(state.settings.sanitizedAutoScrollPageIntervalSec)
    val latestAutoScrollPauseOnTouch by rememberUpdatedState(state.settings.autoScrollPauseOnTouch)
    val autoScrollDensity = LocalDensity.current

    fun toggleAutoScroll() {
        if (isAutoScrolling) {
            isAutoScrolling = false
            isAutoScrollPaused = false
        } else {
            isAutoScrolling = true
            isAutoScrollPaused = false
            if (state.showOverlay) {
                callbacks.onToggleOverlay()
            }
            activePopover = null
            drawerDetent = DrawerDetent.COLLAPSED
        }
    }

    // Experimental Eye-Tracking Scroll (Beta) — strictly gated behind Developer Options.
    val gazeContext = LocalContext.current
    val gazeLifecycleOwner = LocalLifecycleOwner.current
    val gazeScope = rememberCoroutineScope()
    var gazeConfig by remember { mutableStateOf(GazeScrollConfig()) }
    var gazeCalibration by remember { mutableStateOf<GazeCalibration?>(null) }
    var gazeSessionState by remember { mutableStateOf(GazeSessionState.OFF) }
    var showGazeSheet by remember { mutableStateOf(false) }
    var showGazeCalibration by remember { mutableStateOf(false) }
    var isDownloadingGazeModel by remember { mutableStateOf(false) }
    var gazeDownloadProgress by remember { mutableFloatStateOf(0f) }
    var gazeSetupError by remember { mutableStateOf<String?>(null) }
    var gazePendingAction by remember { mutableStateOf<String?>(null) }
    var gazeModelReady by remember { mutableStateOf(GazeModelDownloader.isModelReady(gazeContext)) }
    var gazeCameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(gazeContext, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var gazeStepOutput by remember { mutableStateOf(GazeStepOutput.stopped(GazeSessionState.OFF)) }
    val gazeEngine = remember(gazeContext) { GazeTrackerEngine(gazeContext.applicationContext) }
    val gazeStateMachine = remember { GazeScrollStateMachine() }
    val gazeMatcher = remember { GazeProfileMatcher() }
    var gazeMatchDecision by remember { mutableStateOf<GazeProfileMatchDecision?>(null) }
    val defaultGazePositionName = stringResource(UiR.string.gaze_profile_preset_sitting)
    var gazeCalTargetProfileId by remember { mutableStateOf<String?>(null) }
    var gazeCalTargetLabel by remember { mutableStateOf(defaultGazePositionName) }
    var gazeCalTargetCreatedAt by remember { mutableStateOf<Long?>(null) }
    val gazeLatestSample by gazeEngine.samples.collectAsState()
    val gazeEngineError by gazeEngine.errorMessage.collectAsState()
    val gazeCameraDeniedText = stringResource(UiR.string.gaze_permission_needed)

    val activeSavedGazeProfile =
        gazeMatchDecision?.activeProfile
            ?: state.gazeProfileState.lockedProfile
            ?: state.gazeProfileState.compatibleProfiles.firstOrNull()
    val activeGazeModel = activeSavedGazeProfile?.model ?: gazeCalibration?.toCalibrationModel()
    val activeGazeCalibrationSummary =
        activeSavedGazeProfile?.let {
            GazeCalibration(
                slope = it.model.slope,
                intercept = it.model.intercept,
                rSquared = it.model.rSquared,
                sampleCount = it.model.sampleCount,
            )
        } ?: gazeCalibration

    LaunchedEffect(gazeConfig.targetAnalysisFps) {
        gazeEngine.setTargetAnalysisFps(gazeConfig.sanitizedTargetAnalysisFps)
    }

    fun startGazeActionAfterPermission(action: String) {
        gazeSetupError = null
        if (gazeModelReady) {
            when (action) {
                "calibrate" -> {
                    showGazeSheet = false
                    showGazeCalibration = true
                    gazeSessionState = GazeSessionState.CALIBRATING
                }
                "enable" -> {
                    gazeStateMachine.reset(gazeEngine.currentSessionGeneration)
                    gazeMatcher.reset()
                    gazeMatchDecision = null
                    if (activeGazeModel == null) {
                        gazeCalTargetProfileId = null
                        gazeCalTargetLabel = defaultGazePositionName
                        gazeCalTargetCreatedAt = null
                        gazeConfig = gazeConfig.copy(enabled = true)
                        gazeSessionState = GazeSessionState.CALIBRATING
                        showGazeSheet = false
                        showGazeCalibration = true
                    } else {
                        gazeConfig = gazeConfig.copy(enabled = true)
                        gazeSessionState = GazeSessionState.TRACKING
                        showGazeSheet = false
                        if (state.showOverlay) callbacks.onToggleOverlay()
                    }
                }
                "resume" -> {
                    gazeStateMachine.reset(gazeEngine.currentSessionGeneration)
                    gazeMatcher.reset()
                    gazeMatchDecision = null
                    gazeSessionState = GazeSessionState.TRACKING
                    showGazeSheet = false
                }
            }
            return
        }
        if (isDownloadingGazeModel) return
        isDownloadingGazeModel = true
        gazeDownloadProgress = 0f
        gazeScope.launch {
            val result =
                GazeModelDownloader.ensureModelDownloaded(gazeContext) { progress ->
                    gazeDownloadProgress = progress
                }
            isDownloadingGazeModel = false
            result
                .onSuccess {
                    gazeModelReady = true
                    startGazeActionAfterPermission(action)
                }.onFailure { err ->
                    gazeSetupError = err.message ?: "Failed to download eye-tracking model"
                }
        }
    }

    val gazeCameraPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            gazeCameraPermissionGranted = granted
            val pending = gazePendingAction
            gazePendingAction = null
            if (granted && pending != null) {
                startGazeActionAfterPermission(pending)
            } else if (!granted) {
                gazeSetupError = gazeCameraDeniedText
                gazeConfig = gazeConfig.copy(enabled = false)
                gazeSessionState = GazeSessionState.OFF
            }
        }

    fun requestGazeAction(action: String) {
        if (!state.settings.developerOptionsEnabled) return
        gazeSetupError = null
        val hasPermission =
            ContextCompat.checkSelfPermission(gazeContext, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        gazeCameraPermissionGranted = hasPermission
        if (!hasPermission) {
            gazePendingAction = action
            gazeCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            startGazeActionAfterPermission(action)
        }
    }

    LaunchedEffect(state.settings.developerOptionsEnabled, isForegroundOnTop) {
        if (!state.settings.developerOptionsEnabled) {
            gazeConfig = gazeConfig.copy(enabled = false)
            gazeSessionState = GazeSessionState.OFF
            showGazeSheet = false
            showGazeCalibration = false
            gazeEngine.stop()
            gazeStateMachine.reset()
            gazeMatcher.reset()
            gazeMatchDecision = null
        } else if (!isForegroundOnTop) {
            gazeEngine.stop()
            gazeStateMachine.onProfileSwitchedOrTakeover()
        }
    }

    fun triggerControl(
        item: ReaderControlItem,
        openPanelAsPopover: Boolean,
    ) {
        when (item) {
            ReaderControlItem.CHAPTERS -> {
                if (openPanelAsPopover) {
                    activePopover = if (activePopover == ReaderDrawerTab.CHAPTERS) null else ReaderDrawerTab.CHAPTERS
                } else {
                    if (activeDrawerTab == ReaderDrawerTab.CHAPTERS) {
                        drawerDetent =
                            if (drawerDetent == DrawerDetent.COLLAPSED) DrawerDetent.HALF else DrawerDetent.COLLAPSED
                    } else {
                        activeDrawerTab = ReaderDrawerTab.CHAPTERS
                        if (drawerDetent == DrawerDetent.COLLAPSED) drawerDetent = DrawerDetent.HALF
                    }
                }
            }
            ReaderControlItem.STYLE -> {
                if (openPanelAsPopover) {
                    activePopover = if (activePopover == ReaderDrawerTab.STYLE) null else ReaderDrawerTab.STYLE
                } else {
                    if (activeDrawerTab == ReaderDrawerTab.STYLE && drawerDetent != DrawerDetent.COLLAPSED) {
                        activeDrawerTab = ReaderDrawerTab.CHAPTERS
                        drawerDetent = DrawerDetent.COLLAPSED
                    } else {
                        activeDrawerTab = ReaderDrawerTab.STYLE
                        if (drawerDetent == DrawerDetent.COLLAPSED) drawerDetent = DrawerDetent.HALF
                    }
                }
            }
            ReaderControlItem.LIGHTING -> {
                if (openPanelAsPopover) {
                    activePopover = if (activePopover == ReaderDrawerTab.LIGHTING) null else ReaderDrawerTab.LIGHTING
                } else {
                    if (activeDrawerTab == ReaderDrawerTab.LIGHTING && drawerDetent != DrawerDetent.COLLAPSED) {
                        activeDrawerTab = ReaderDrawerTab.CHAPTERS
                        drawerDetent = DrawerDetent.COLLAPSED
                    } else {
                        activeDrawerTab = ReaderDrawerTab.LIGHTING
                        if (drawerDetent == DrawerDetent.COLLAPSED) drawerDetent = DrawerDetent.HALF
                    }
                }
            }
            ReaderControlItem.VOICE -> {
                if (voiceDrawerContent == null) {
                    callbacks.onOpenTts()
                } else {
                    if (!state.showOverlay) callbacks.onToggleOverlay()
                    if (activeDrawerTab == ReaderDrawerTab.VOICE && drawerDetent != DrawerDetent.COLLAPSED) {
                        activeDrawerTab = ReaderDrawerTab.CHAPTERS
                        drawerDetent = DrawerDetent.COLLAPSED
                    } else {
                        activePopover = null
                        activeDrawerTab = ReaderDrawerTab.VOICE
                        if (drawerDetent == DrawerDetent.COLLAPSED) drawerDetent = DrawerDetent.HALF
                    }
                }
            }
            ReaderControlItem.SEARCH -> {
                if (!searchExpanded) {
                    enterSearchMode()
                } else {
                    searchExpanded = false
                    activeSearchIdx = 0
                    callbacks.onClearSearch()
                    searchReturnState = searchReturnState.onSearchClosed()
                }
            }
            ReaderControlItem.LOOKUP -> callbacks.onOpenLookup("")
            ReaderControlItem.BOOKMARK -> callbacks.onToggleBookmark()
            ReaderControlItem.COLLECTIONS -> callbacks.onSetCollectionsVisible(true)
            ReaderControlItem.FOCUS -> callbacks.onSetFocusMode(!state.focusModeEnabled)
            ReaderControlItem.HEADINGS -> callbacks.onSetHeadingRulesVisible(true)
            ReaderControlItem.AUTO_SCROLL -> toggleAutoScroll()
        }
    }

    fun jumpRelativeChapter(delta: Int) {
        val toc = state.tocItems
        if (toc.isEmpty()) return
        val activeHref = state.currentLocator?.href
        val currentIdx = toc.indexOfFirst { it.href == activeHref }.takeIf { it >= 0 } ?: 0
        val targetIdx = (currentIdx + delta).coerceIn(0, toc.lastIndex)
        if (targetIdx != currentIdx || activeHref == null) {
            selectTocItem(toc[targetIdx])
        }
    }

    fun executeReaderAction(action: ReaderAction) {
        when (action) {
            ReaderAction.NONE -> Unit
            ReaderAction.PREVIOUS_PAGE -> {
                pauseTtsAutoFollow()
                when {
                    isComicBook -> comicNavigatorController.goBackward()
                    isRustRenderActive -> rustNavigatorController.previousPage()
                    isNativeTextRender -> textNavigatorController.goBackward()
                    else -> navigatorController.goBackward(state.settings.animatePageTurns)
                }
            }
            ReaderAction.NEXT_PAGE -> {
                pauseTtsAutoFollow()
                when {
                    isComicBook -> comicNavigatorController.goForward()
                    isRustRenderActive -> rustNavigatorController.nextPage()
                    isNativeTextRender -> textNavigatorController.goForward()
                    else -> navigatorController.goForward(state.settings.animatePageTurns)
                }
            }
            ReaderAction.PREVIOUS_CHAPTER -> jumpRelativeChapter(-1)
            ReaderAction.NEXT_CHAPTER -> jumpRelativeChapter(1)
            ReaderAction.TOGGLE_MENU -> callbacks.onToggleOverlay()
            ReaderAction.OPEN_CHAPTERS -> {
                if (!state.showOverlay) callbacks.onToggleOverlay()
                triggerControl(ReaderControlItem.CHAPTERS, openPanelAsPopover = !state.settings.showReaderBottomTabBar)
            }
            ReaderAction.OPEN_STYLE -> {
                if (!state.showOverlay) callbacks.onToggleOverlay()
                triggerControl(ReaderControlItem.STYLE, openPanelAsPopover = !state.settings.showReaderBottomTabBar)
            }
            ReaderAction.OPEN_SEARCH -> enterSearchMode()
            ReaderAction.TOGGLE_BOOKMARK -> callbacks.onToggleBookmark()
            ReaderAction.OPEN_VOICE -> {
                if (!state.showOverlay) callbacks.onToggleOverlay()
                triggerControl(ReaderControlItem.VOICE, openPanelAsPopover = !state.settings.showReaderBottomTabBar)
            }
            ReaderAction.TOGGLE_FOCUS_MODE -> Unit
            ReaderAction.TOGGLE_FULLSCREEN ->
                callbacks.onUpdateSettings {
                    val next = !(it.hideReaderStatusBar && it.hideReaderNavigationBar)
                    it.copy(
                        fullScreenMode = next,
                        hideReaderStatusBar = next,
                        hideReaderNavigationBar = next,
                    )
                }
        }
    }

    val edgeBrightnessContext = LocalContext.current

    fun handleEdgeDragDelta(
        action: EdgeDragAction,
        delta: Float,
    ) {
        when (action) {
            EdgeDragAction.NONE -> Unit
            EdgeDragAction.BRIGHTNESS ->
                callbacks.onUpdateSettings { current ->
                    val base =
                        current.brightnessOverride ?: readCurrentSystemBrightness(edgeBrightnessContext, DEFAULT_BRIGHTNESS)
                    current.copy(
                        brightnessOverride = applyPerceptualBrightnessDelta(base, delta, MIN_BRIGHTNESS),
                    )
                }
            EdgeDragAction.EXTRA_DIM ->
                callbacks.onUpdateSettings { current ->
                    val next =
                        (current.sanitizedExtraDimLevel - delta).coerceIn(
                            ReaderSettings.MIN_EXTRA_DIM_LEVEL,
                            ReaderSettings.MAX_EXTRA_DIM_LEVEL,
                        )
                    current.copy(extraDimEnabled = true, extraDimLevel = next)
                }
            EdgeDragAction.FONT_SIZE ->
                callbacks.onUpdateSettings { current ->
                    val next =
                        (current.sanitizedFontSizeScale + delta).coerceIn(
                            ReaderSettings.MIN_FONT_SCALE,
                            ReaderSettings.MAX_FONT_SCALE,
                        )
                    current.copy(fontSizeScale = next)
                }
        }
    }

    LaunchedEffect(state.showOverlay) {
        if (!state.showOverlay) {
            activeDrawerTab = ReaderDrawerTab.CHAPTERS
            drawerDetent = DrawerDetent.COLLAPSED
            activePopover = null
            showOverflowMenu = false
            extraDimExpanded = false
            activeLayoutDrag = null
            isTapZoneAdjusting = false
            isGestureSectionVisible = false
            if (searchExpanded) {
                searchExpanded = false
                searchReturnState = searchReturnState.onSearchClosed()
            }
        }
    }

    LaunchedEffect(state.settings.showReaderBottomTabBar) {
        if (!state.settings.showReaderBottomTabBar && activeDrawerTab != ReaderDrawerTab.CHAPTERS) {
            activeDrawerTab = ReaderDrawerTab.CHAPTERS
            drawerDetent = DrawerDetent.COLLAPSED
        }
    }

    LaunchedEffect(state.settings.showFloatingLightingControl, state.showOverlay) {
        if (!state.settings.showFloatingLightingControl || !state.showOverlay) {
            floatingLightExpanded = false
        }
    }

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        callbacks.onDismissStatus()
    }

    val hasExpandedPanel =
        activePopover != null ||
            drawerDetent != DrawerDetent.COLLAPSED ||
            floatingLightExpanded ||
            searchExpanded ||
            extraDimExpanded
    BackHandler(enabled = isForegroundOnTop && hasExpandedPanel) {
        when {
            activePopover != null -> activePopover = null
            drawerDetent != DrawerDetent.COLLAPSED -> {
                drawerDetent = DrawerDetent.COLLAPSED
                activeDrawerTab = ReaderDrawerTab.CHAPTERS
            }
            floatingLightExpanded -> floatingLightExpanded = false
            searchExpanded -> {
                searchExpanded = false
                activeSearchIdx = 0
                callbacks.onClearSearch()
                searchReturnState = searchReturnState.onSearchClosed()
            }
            extraDimExpanded -> extraDimExpanded = false
        }
    }

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .background(palette.backgroundColor),
    ) {
        val screenHeight = maxHeight
        val backdropState = rememberQuietGlassBackdropState()
        var isPageTurnActive by remember { mutableStateOf(false) }
        // Compatibility mode hosts a hardware WebView/PDF inside AndroidView, which does not
        // composite cleanly with Vitro's Liquid Glass backdrop shaders. Disable Liquid Glass
        // in compatibility mode so overlays fall back to clean solid surfaces.
        val isAndroidViewReader = !isNativeTextRender && !isComicBook && openedPublication != null
        val readerGlassStyle =
            if (isAndroidViewReader && state.settings.effectiveReaderOverlayGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS) {
                TtsPlayerGlassStyle.SOLID
            } else {
                state.settings.effectiveReaderOverlayGlassStyle
            }
        val readerGlassEnabled = readerGlassStyle != TtsPlayerGlassStyle.SOLID
        val readerLiquidGlass = readerGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS
        val ttsGlassStyle =
            if (isAndroidViewReader && state.settings.effectiveTtsPlayerGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS) {
                TtsPlayerGlassStyle.SOLID
            } else {
                state.settings.effectiveTtsPlayerGlassStyle
            }
        val ttsGlassEnabled = ttsGlassStyle != TtsPlayerGlassStyle.SOLID
        val ttsLiquidGlass = ttsGlassStyle == TtsPlayerGlassStyle.LIQUID_GLASS
        val effectiveTtsDimLevel =
            if (ttsLiquidGlass) {
                state.settings.sanitizedTtsLiquidGlassDimLevel
            } else {
                state.settings.sanitizedTtsPlayerDimLevel
            }
        val ttsLiquidCornerRadius = state.settings.sanitizedTtsLiquidGlassCornerRadiusDp.dp
        val ttsBackdropDimAlpha =
            if (ttsGlassEnabled) {
                effectiveTtsDimLevel * TTS_PLAYER_BACKDROP_DIM_FACTOR
            } else {
                0f
            }
        val isOledDark =
            palette.isDark &&
                (
                    effectiveSettings.oledPureBlack ||
                        effectiveSettings.themePreset == ReaderThemePreset.OLED_TRUE_BLACK ||
                        palette.backgroundHex.equals("#000000", ignoreCase = true)
                )
        val ttsPlayerChrome =
            remember(chrome, isOledDark, effectiveTtsDimLevel) {
                resolveTtsPlayerChrome(
                    chrome = chrome,
                    isOledDark = isOledDark,
                    dimLevel = effectiveTtsDimLevel,
                )
            }
        val ttsSurfaceAlpha =
            (1f - state.settings.sanitizedTtsPlayerTransparency)
                .coerceIn(TTS_PLAYER_MIN_SURFACE_ALPHA, 1f)
        val ttsBlurRadius = state.settings.sanitizedTtsPlayerBlurRadiusDp.dp
        val ttsDepth = state.settings.sanitizedTtsPlayerDepth
        val ttsShadow = state.settings.sanitizedTtsPlayerShadow
        val isModalSheetOrDialogOpen =
            showCustomizeControls ||
                showTextToolsSheet ||
                (state.showHeadingRulesSheet && isPlainTextBook && headingRuleConfig != null) ||
                noteDraft != null ||
                state.lookupText != null ||
                (state.showNoChaptersPrompt && isPlainTextBook && !state.isLoading && !state.showHeadingRulesSheet) ||
                (state.showCollectionsDialog && state.book != null) ||
                (showConvertUtf8Dialog && state.book != null && state.detectedTextCharset != null) ||
                showWhyUtf8Dialog ||
                showCompatDetailsDialog ||
                jumpPreviewItem != null ||
                (state.settings.developerOptionsEnabled && (showGazeSheet || showGazeCalibration))
        // Hide the reader HUD while a modal Liquid Glass dialog/sheet is open so glass never
        // stacks on glass; closing the modal automatically restores the previous HUD state.
        val effectiveShowHud = state.showOverlay && !isModalSheetOrDialogOpen
        val effectiveAutoScrollReadingMode =
            if (isComicBook) state.settings.comicReadingMode else state.settings.readingMode
        val isContinuousAutoScroll = effectiveAutoScrollReadingMode == ReadingMode.CONTINUOUS_VERTICAL
        val isAutoScrollActivelyRunning =
            isAutoScrolling && !isAutoScrollPaused && !isModalSheetOrDialogOpen && hasReadableContent
        LaunchedEffect(
            isAutoScrollActivelyRunning,
            isContinuousAutoScroll,
            isNativeTextRender,
            isComicBook,
            openedPublication,
        ) {
            if (!isAutoScrollActivelyRunning) return@LaunchedEffect
            if (isContinuousAutoScroll) {
                when {
                    isNativeTextRender -> {
                        val densityPxPerDp = autoScrollDensity.density
                        var lastFrameNanos = 0L
                        var stalledFrames = 0
                        while (true) {
                            withFrameNanos { frameNanos ->
                                if (lastFrameNanos != 0L) {
                                    val dtSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                                    val deltaPx = latestAutoScrollSpeedDp * densityPxPerDp * dtSec
                                    if (deltaPx > 0f) {
                                        val consumed = textNavigatorController.scrollVerticalByPx(deltaPx)
                                        if (
                                            kotlin.math.abs(consumed) < 0.05f &&
                                            !textNavigatorController.canScrollVerticalForward()
                                        ) {
                                            stalledFrames++
                                        } else {
                                            stalledFrames = 0
                                        }
                                    }
                                }
                                lastFrameNanos = frameNanos
                            }
                            if (stalledFrames >= 12) {
                                isAutoScrolling = false
                                isAutoScrollPaused = false
                                break
                            }
                        }
                    }
                    openedPublication != null -> {
                        var lastFrameNanos = 0L
                        var pendingCssPx = 0f
                        var lastSectionAdvanceMs = 0L
                        while (true) {
                            withFrameNanos { frameNanos ->
                                if (lastFrameNanos != 0L) {
                                    val dtSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                                    pendingCssPx += latestAutoScrollSpeedDp * dtSec
                                    if (pendingCssPx >= 1f) {
                                        val stepPx = pendingCssPx.toInt()
                                        pendingCssPx -= stepPx
                                        val webView = navigatorController.findActiveWebView()
                                        webView?.evaluateJavascript(
                                            "(function(){var b=window.scrollY;window.scrollBy(0,$stepPx);" +
                                                "return (window.scrollY===b && (window.innerHeight+window.scrollY)>=" +
                                                "(document.documentElement.scrollHeight-2))?'END':'OK';})()",
                                        ) { result ->
                                            val now = System.currentTimeMillis()
                                            if (result?.contains("END") == true && now - lastSectionAdvanceMs > 1200L) {
                                                lastSectionAdvanceMs = now
                                                navigatorController.goForward(animated = false)
                                            }
                                        }
                                    }
                                }
                                lastFrameNanos = frameNanos
                            }
                        }
                    }
                    else -> {
                        while (true) {
                            val intervalMs =
                                (latestAutoScrollPageIntervalSec * 1000f).roundToInt().toLong().coerceAtLeast(1000L)
                            delay(intervalMs)
                            comicNavigatorController.goForward()
                        }
                    }
                }
            } else {
                while (true) {
                    val intervalMs =
                        (latestAutoScrollPageIntervalSec * 1000f).roundToInt().toLong().coerceAtLeast(1000L)
                    delay(intervalMs)
                    when {
                        isComicBook -> comicNavigatorController.goForward()
                        isRustRenderActive -> rustNavigatorController.nextPage()
                        isNativeTextRender -> textNavigatorController.goForward()
                        else -> navigatorController.goForward(animated = state.settings.animatePageTurns)
                    }
                }
            }
        }
        val isGazeCameraActive =
            state.settings.developerOptionsEnabled &&
                isForegroundOnTop &&
                gazeCameraPermissionGranted &&
                gazeModelReady &&
                gazeSessionState != GazeSessionState.SLEEPING &&
                (showGazeCalibration || (gazeConfig.enabled && hasReadableContent && !showGazeSheet))
        DisposableEffect(isGazeCameraActive, gazeLifecycleOwner) {
            if (isGazeCameraActive) {
                gazeEngine.start(gazeLifecycleOwner, GazeModelDownloader.modelFile(gazeContext))
                gazeStateMachine.reset(gazeEngine.currentSessionGeneration)
            } else {
                gazeEngine.stop()
            }
            onDispose { gazeEngine.stop() }
        }
        val isGazeScrollingActive =
            state.settings.developerOptionsEnabled &&
                isForegroundOnTop &&
                gazeConfig.enabled &&
                gazeSessionState == GazeSessionState.TRACKING &&
                activeGazeModel != null &&
                !showGazeCalibration &&
                !isModalSheetOrDialogOpen &&
                hasReadableContent
        val gazeViewportHeightPx = with(autoScrollDensity) { maxHeight.toPx() }.coerceAtLeast(1f)
        val latestGazeConfig by rememberUpdatedState(gazeConfig)
        val latestGazeCalibration by rememberUpdatedState(gazeCalibration)
        val latestGazeProfileState by rememberUpdatedState(state.gazeProfileState)
        var gazeFollowPaginatedAccum by remember { mutableFloatStateOf(0f) }
        var gazeAnchorLineYFraction by remember(state.book?.id) { mutableStateOf<Float?>(null) }
        var gazeAnchorFadeSeq by remember(state.book?.id) { mutableIntStateOf(0) }
        var wasGazeFollowArmed by remember(state.book?.id) { mutableStateOf(false) }
        val gazeAnchorLineAlpha = remember(state.book?.id) { Animatable(0f) }
        LaunchedEffect(isGazeScrollingActive) {
            if (!isGazeScrollingActive) {
                gazeAnchorLineYFraction = null
                wasGazeFollowArmed = false
                gazeAnchorLineAlpha.snapTo(0f)
            }
        }
        LaunchedEffect(state.showOverlay) {
            if (state.showOverlay && gazeConfig.enabled) {
                gazeStateMachine.onProfileSwitchedOrTakeover()
            }
        }
        LaunchedEffect(gazeAnchorFadeSeq) {
            if (gazeAnchorFadeSeq > 0) {
                delay(2600L)
                gazeAnchorLineAlpha.animateTo(0f, animationSpec = tween(durationMillis = 1200))
                gazeAnchorLineYFraction = null
            }
        }

        LaunchedEffect(gazeLatestSample.captureTimestampMs, gazeLatestSample.timestampMs, isGazeScrollingActive) {
            if (!isGazeScrollingActive) return@LaunchedEffect
            val cfg = latestGazeConfig
            val nowMs = if (gazeLatestSample.timestampMs > 0L) gazeLatestSample.timestampMs else SystemClock.uptimeMillis()
            val store = latestGazeProfileState
            val effectiveModel =
                if (store.profiles.isNotEmpty()) {
                    val decision =
                        gazeMatcher.evaluate(
                            sample = gazeLatestSample,
                            profiles = store.profiles,
                            policy = store.policy,
                            lockedProfileId = store.lockedProfileId,
                            autoApply = cfg.autoMatchProfiles && store.policy == GazeProfileSelectionPolicy.AUTO,
                            nowMs = nowMs,
                        )
                    gazeMatchDecision = decision
                    if (decision.switchedProfile) {
                        gazeStateMachine.onProfileSwitchedOrTakeover()
                    }
                    decision.activeProfile?.model
                } else {
                    gazeMatchDecision = null
                    latestGazeCalibration?.toCalibrationModel()
                }
            if (effectiveModel == null) {
                gazeStepOutput = GazeStepOutput.stopped(GazeSessionState.PAUSED, isLookAwayPaused = true)
                return@LaunchedEffect
            }
            val output =
                gazeStateMachine.step(
                    sample = gazeLatestSample,
                    model = effectiveModel,
                    config = cfg,
                    nowMs = nowMs,
                    sessionState = gazeSessionState,
                    manualTakeoverActive = state.showOverlay,
                )
            gazeStepOutput = output
            if (output.shouldSleepCamera) {
                gazeSessionState = GazeSessionState.SLEEPING
                gazeEngine.stop()
                return@LaunchedEffect
            }
            if (cfg.mode == GazeScrollMode.EYE_FOLLOW_UP) {
                if (output.isInTriggerZone && !wasGazeFollowArmed) {
                    gazeAnchorLineYFraction = cfg.triggerThresholdY
                    gazeAnchorLineAlpha.snapTo(1f)
                } else if (!output.isInTriggerZone && wasGazeFollowArmed) {
                    gazeAnchorFadeSeq += 1
                }
                wasGazeFollowArmed = output.isInTriggerZone
            } else {
                wasGazeFollowArmed = false
            }
            if (output.triggerDiscreteAdvance) {
                if (isContinuousAutoScroll) {
                    val advanceFraction = 0.55f
                    val targetPx = gazeViewportHeightPx * advanceFraction
                    val steps = 12
                    val perStepPx = targetPx / steps
                    val perStepFrac = advanceFraction / steps
                    var currentLineY = cfg.triggerThresholdY
                    gazeAnchorLineYFraction = currentLineY
                    gazeAnchorLineAlpha.snapTo(1f)
                    repeat(steps) {
                        when {
                            isNativeTextRender -> textNavigatorController.scrollVerticalByPx(perStepPx)
                            openedPublication != null -> {
                                val cssStep = (perStepPx / autoScrollDensity.density).roundToInt().coerceAtLeast(1)
                                navigatorController.findActiveWebView()?.evaluateJavascript("window.scrollBy(0,$cssStep)", null)
                            }
                            isComicBook -> if (it == 0) comicNavigatorController.goForward()
                        }
                        currentLineY = (currentLineY - perStepFrac).coerceIn(0.04f, 0.96f)
                        gazeAnchorLineYFraction = currentLineY
                        delay(24L)
                    }
                    gazeAnchorFadeSeq += 1
                } else {
                    when {
                        isComicBook -> comicNavigatorController.goForward()
                        isNativeTextRender -> textNavigatorController.goForward()
                        else -> navigatorController.goForward(animated = state.settings.animatePageTurns)
                    }
                }
            } else if (output.followScrollViewportDelta > 0f) {
                if (isContinuousAutoScroll) {
                    val deltaPx = gazeViewportHeightPx * output.followScrollViewportDelta
                    val prevY = gazeAnchorLineYFraction ?: cfg.triggerThresholdY
                    gazeAnchorLineYFraction = (prevY - output.followScrollViewportDelta).coerceIn(0.04f, 0.96f)
                    if (gazeAnchorLineAlpha.value < 0.95f) {
                        gazeAnchorLineAlpha.snapTo(1f)
                    }
                    when {
                        isNativeTextRender -> textNavigatorController.scrollVerticalByPx(deltaPx)
                        openedPublication != null -> {
                            val cssStep = (deltaPx / autoScrollDensity.density).roundToInt().coerceAtLeast(1)
                            navigatorController.findActiveWebView()?.evaluateJavascript("window.scrollBy(0,$cssStep)", null)
                        }
                    }
                } else {
                    gazeFollowPaginatedAccum += output.followScrollViewportDelta
                    if (gazeFollowPaginatedAccum >= 0.35f) {
                        gazeFollowPaginatedAccum = 0f
                        when {
                            isComicBook -> comicNavigatorController.goForward()
                            isRustRenderActive -> rustNavigatorController.nextPage()
                            isNativeTextRender -> textNavigatorController.goForward()
                            else -> navigatorController.goForward(animated = state.settings.animatePageTurns)
                        }
                    }
                }
            }
        }
        LaunchedEffect(
            isGazeScrollingActive,
            gazeConfig.mode,
            isContinuousAutoScroll,
            isNativeTextRender,
            openedPublication,
        ) {
            if (!isGazeScrollingActive || gazeConfig.mode != GazeScrollMode.AUTO_SCROLL_SPEED || !isContinuousAutoScroll) {
                return@LaunchedEffect
            }
            val densityPxPerDp = autoScrollDensity.density
            var lastFrameNanos = 0L
            var pendingCssPx = 0f
            while (true) {
                withFrameNanos { frameNanos ->
                    if (lastFrameNanos != 0L) {
                        val mult = gazeStepOutput.autoScrollSpeedMultiplier
                        if (!gazeStepOutput.isLookAwayPaused && mult > 0.01f) {
                            val dtSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                            val speedDp = latestAutoScrollSpeedDp * mult
                            when {
                                isNativeTextRender -> {
                                    textNavigatorController.scrollVerticalByPx(speedDp * densityPxPerDp * dtSec)
                                }
                                openedPublication != null -> {
                                    pendingCssPx += speedDp * dtSec
                                    if (pendingCssPx >= 1f) {
                                        val stepPx = pendingCssPx.toInt()
                                        pendingCssPx -= stepPx
                                        navigatorController.findActiveWebView()?.evaluateJavascript(
                                            "window.scrollBy(0,$stepPx)",
                                            null,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    lastFrameNanos = frameNanos
                }
            }
        }
        if ((isAutoScrollActivelyRunning && state.settings.autoScrollKeepScreenOn) || isGazeScrollingActive) {
            AndroidView(
                factory = { ctx -> View(ctx).apply { keepScreenOn = true } },
                update = { it.keepScreenOn = true },
                modifier = Modifier.size(0.dp),
            )
        }
        val isReaderGlassOverlayVisible =
            effectiveShowHud ||
                isModalSheetOrDialogOpen ||
                activePopover != null ||
                snackbarHostState.currentSnackbarData != null ||
                searchReturnState.canReturn ||
                (searchExpanded && state.searchMatches.isNotEmpty()) ||
                (jumpHistory.canGoBack && state.settings.rememberJumpPosition) ||
                isAutoScrolling
        val isTtsGlassSurfaceVisible =
            isTtsPlayerActive ||
                (effectiveShowHud && activeDrawerTab == ReaderDrawerTab.VOICE) ||
                activePopover == ReaderDrawerTab.VOICE
        val readerGlassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
        val readerGlassCapability = readerGlassPolicy.toQuietGlassCapability()
        val readerMotionFrozen = isPageTurnActive
        val readerHostKind =
            if (isAndroidViewReader) QuietGlassHostKind.ANDROID_VIEW_SURFACE else QuietGlassHostKind.COMPOSE_SCENE
        val readerGlassDemand =
            combineQuietGlassDemand(
                listOf(
                    resolveQuietGlassDecision(
                        request =
                            QuietGlassConsumerRequest(
                                role = QuietMaterialRole.CHROME_BAR,
                                style = resolveQuietGlassStyleMode(readerGlassEnabled, readerLiquidGlass),
                                hostKind = readerHostKind,
                                visible = isReaderGlassOverlayVisible,
                                transitionFrozen = false,
                            ),
                        capability = readerGlassCapability,
                    ),
                    resolveQuietGlassDecision(
                        request =
                            QuietGlassConsumerRequest(
                                role = QuietMaterialRole.CHROME_BAR,
                                style = resolveQuietGlassStyleMode(ttsGlassEnabled, ttsLiquidGlass),
                                hostKind = readerHostKind,
                                visible = isTtsGlassSurfaceVisible,
                                transitionFrozen = false,
                            ),
                        capability = readerGlassCapability,
                    ),
                ),
            )
        val captureVitroBackdrop = readerGlassDemand.needsVitroCapture
        val captureFrostedBackdrop = readerGlassDemand.needsFrostedCapture
        val shouldCaptureGlassBackdrop = captureVitroBackdrop || captureFrostedBackdrop
        val readerGlassEnvironment =
            remember(
                readerGlassCapability,
                readerGlassEnabled,
                readerLiquidGlass,
                backdropState,
                readerGlassDemand,
                readerMotionFrozen,
                isAndroidViewReader,
            ) {
                QuietGlassEnvironment(
                    windowKey = "reader_screen",
                    capability = readerGlassCapability,
                    style = resolveQuietGlassStyleMode(readerGlassEnabled, readerLiquidGlass),
                    contentBackdrop = if (isAndroidViewReader) null else backdropState,
                    demand = readerGlassDemand,
                    isMotionFrozen = readerMotionFrozen,
                )
            }
        val activeTapZoneReadingMode =
            if (isComicBook) state.settings.comicReadingMode else state.settings.readingMode
        val activeTapZoneConfig =
            state.settings.effectiveGestureConfig(activeTapZoneReadingMode)
        val isNavTabOpenInStyleDrawer =
            isGestureSectionVisible &&
                (styleDrawerTabIndex == 3 || styleDrawerTabIndex == 4) &&
                (
                    (activeDrawerTab == ReaderDrawerTab.STYLE && drawerDetent != DrawerDetent.COLLAPSED) ||
                        activePopover == ReaderDrawerTab.STYLE
                )
        val showLiveTapZoneOverlay =
            effectiveShowHud &&
                hasReadableContent &&
                !searchExpanded &&
                !isGhostingLayout &&
                activeTapZoneReadingMode == ReadingMode.PAGINATED_HORIZONTAL &&
                shouldShowLiveTapZoneOverlay(activeTapZoneConfig) &&
                (isNavTabOpenInStyleDrawer || isTapZoneAdjusting)
        CompositionLocalProvider(
            LocalQuietGlassEnabled provides readerGlassEnabled,
            LocalQuietGlassLiquid provides readerLiquidGlass,
            LocalQuietGlassEnvironment provides readerGlassEnvironment,
            LocalQuietGlassBackdrop provides
                if (isAndroidViewReader || !shouldCaptureGlassBackdrop) null else backdropState,
        ) {
            CompositionLocalProvider(LocalQuietGlassBackdrop provides null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .captureQuietGlassBackdrop(
                                state = backdropState,
                                enabled = shouldCaptureGlassBackdrop,
                                captureVitro = captureVitroBackdrop,
                                captureFrosted = captureFrostedBackdrop,
                                freezeSampling = readerMotionFrozen,
                            ).background(palette.backgroundColor),
                ) {
                    when {
                        state.isLoading && isOpeningTransition && snapshotBitmap == null ->
                            OpeningPagePaperPlaceholder(
                                backgroundColor = palette.backgroundColor,
                                inkColor = palette.textColor,
                                settings = effectiveSettings,
                                isDark = palette.isDark,
                            )
                        state.isLoading && snapshotBitmap == null ->
                            LoadingStateView(stringResource(UiR.string.reader_opening_publication))
                        state.book != null && state.book.downloadState != DownloadState.LOCAL -> {
                            RemoteDownloadGateView(
                                book = state.book,
                                onBack = callbacks.onBack,
                                onDownload = callbacks.onDownloadBook,
                                onPause = callbacks.onPauseDownload,
                                onCancel = callbacks.onCancelDownload,
                            )
                        }
                        state.errorMessage != null ->
                            ErrorStateView(
                                message = state.errorMessage,
                                retryLabel = stringResource(UiR.string.reader_back_to_library),
                                onRetry = callbacks.onBack,
                            )
                        isComicBook -> {
                            ComicBookReaderView(
                                archiveFile = state.comicArchivePath?.let(::File),
                                pages = state.comicPages,
                                loadFailed = state.comicLoadFailed,
                                format = book.format,
                                settings = effectiveSettings,
                                initialLocator = state.currentLocator,
                                controller = comicNavigatorController,
                                isRtl = comicRtl,
                                onLocatorChanged = ::handleReaderLocatorChanged,
                                onToggleOverlay = callbacks.onToggleOverlay,
                                onReaderAction = ::executeReaderAction,
                                onBack = callbacks.onBack,
                                backgroundColor = palette.backgroundColor,
                                showFooterCounter =
                                    state.settings.showFooterBar &&
                                        !state.showOverlay &&
                                        !state.focusModeEnabled,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        isRustRenderActive && book != null -> {
                            val rustInitialPage =
                                rustPendingInitialPage
                                    ?: state.currentLocator
                                        ?.takeIf {
                                            it.href.startsWith("ir-ch:") &&
                                                parseIrChapterIndex(it.href) == rustChapterIndex
                                        }?.position
                                    ?: 0
                            val uriHandler = LocalUriHandler.current
                            val rustOverlays =
                                remember(
                                    state.bookmarks,
                                    state.searchMatches,
                                    activeTtsSentence,
                                    activeTtsWordStart,
                                    activeTtsWordEnd,
                                    rustChapterIndex,
                                    chrome.accent,
                                    palette.isDark,
                                ) {
                                    buildRustOverlays(
                                        bookmarks = state.bookmarks,
                                        searchMatches = state.searchMatches,
                                        activeTtsSentence = activeTtsSentence,
                                        activeTtsWordStart = activeTtsWordStart,
                                        activeTtsWordEnd = activeTtsWordEnd,
                                        rustChapterIndex = rustChapterIndex,
                                        accentColor = chrome.accent,
                                        isDark = palette.isDark,
                                    )
                                }
                            RustRenderView(
                                bookHandle = state.rustRenderBookHandle,
                                bookCacheKey = book.id.value,
                                chapterIndex = rustChapterIndex,
                                chapterCount = state.rustRenderChapterCount,
                                settings = effectiveSettings,
                                palette = effectiveSettings.themePreset,
                                overlays = rustOverlays,
                                initialPageIndex = rustInitialPage,
                                guideLineYPx =
                                    if (gazeAnchorLineAlpha.value > 0.01f) {
                                        gazeAnchorLineYFraction?.let { it * gazeViewportHeightPx }
                                    } else {
                                        null
                                    },
                                navigator = rustNavigatorController,
                                focusModeEnabled = state.focusModeEnabled,
                                isTtsPlayerActive = isTtsPlayerActive,
                                onPageTurnActiveChanged = { isPageTurnActive = it },
                                onBookPageCountsReady = { counts, total ->
                                    val prefix = IntArray(counts.size)
                                    var running = 0
                                    for (i in counts.indices) {
                                        prefix[i] = running
                                        running += counts[i].coerceAtLeast(0)
                                    }
                                    rustBookPagePrefixSums = prefix
                                    rustBookTotalPages = total
                                },
                                onToggleOverlay = callbacks.onToggleOverlay,
                                onLinkTap = { href, isFootnote, text ->
                                    when {
                                        href.startsWith("http://", ignoreCase = true) ||
                                            href.startsWith("https://", ignoreCase = true) ||
                                            href.startsWith("mailto:", ignoreCase = true) -> {
                                            runCatching { uriHandler.openUri(href) }
                                        }
                                        href.startsWith("txtnote:") ||
                                            (
                                                isFootnote &&
                                                    (href.startsWith("#") || href.startsWith("reader://chapter/"))
                                            ) -> {
                                            val handleSnapshot = state.rustRenderBookHandle
                                            val chSnapshot = rustChapterIndex
                                            snapshotCaptureScope.launch {
                                                val preview =
                                                    withContext(Dispatchers.IO) {
                                                        resolveRustFootnotePreview(
                                                            bookHandle = handleSnapshot,
                                                            currentChapterIndex = chSnapshot,
                                                            href = href,
                                                            fallbackText = text,
                                                        )
                                                    }
                                                if (preview != null) {
                                                    activeRustFootnote = preview
                                                }
                                            }
                                        }
                                        href.startsWith("reader://chapter/") -> {
                                            val targetIdx =
                                                href
                                                    .removePrefix("reader://chapter/")
                                                    .substringBefore('#')
                                                    .toIntOrNull()
                                            if (targetIdx != null && targetIdx in 0 until state.rustRenderChapterCount) {
                                                rustChapterIndex = targetIdx
                                            }
                                        }
                                        href.startsWith("ir-ch:") -> {
                                            val targetIdx = parseIrChapterIndex(href)
                                            if (targetIdx != null && targetIdx in 0 until state.rustRenderChapterCount) {
                                                rustPendingInitialPage = 0
                                                rustChapterIndex = targetIdx
                                            }
                                        }
                                        href.startsWith("#") -> {
                                            val anchor = href.removePrefix("#").trim()
                                            val targetIdx =
                                                anchor.toIntOrNull()
                                                    ?: state.tocItems
                                                        .indexOfFirst { it.href.substringAfter('#', "") == anchor }
                                                        .takeIf { it >= 0 }
                                            if (targetIdx != null && targetIdx in 0 until state.rustRenderChapterCount) {
                                                rustPendingInitialPage = 0
                                                rustChapterIndex = targetIdx
                                            }
                                        }
                                    }
                                },
                                onPageChanged = { chIdx, pageIdx, pageCount ->
                                    if (chIdx == rustChapterIndex) {
                                        rustPendingInitialPage = null
                                    }
                                    rustChapterIndex = chIdx
                                    rustCurrentPageIndex = pageIdx
                                    rustChapterPageCount = pageCount
                                    val safeChapters = state.rustRenderChapterCount.coerceAtLeast(1)
                                    val safePages = pageCount.coerceAtLeast(1)
                                    val chProg =
                                        if (safePages > 1) {
                                            (pageIdx.toDouble() / (safePages - 1).toDouble()).coerceIn(0.0, 1.0)
                                        } else {
                                            1.0
                                        }
                                    val prefixSums = rustBookPagePrefixSums
                                    val totalBookPages = rustBookTotalPages
                                    val totalProg =
                                        if (prefixSums != null && totalBookPages > 1 && chIdx in prefixSums.indices) {
                                            val globalIdx = (prefixSums[chIdx] + pageIdx).coerceIn(0, totalBookPages - 1)
                                            (globalIdx.toDouble() / (totalBookPages - 1).toDouble()).coerceIn(0.0, 1.0)
                                        } else {
                                            ((chIdx.toDouble() + chProg) / safeChapters.toDouble()).coerceIn(0.0, 1.0)
                                        }
                                    handleReaderLocatorChanged(
                                        LocatorData(
                                            href = "ir-ch:$chIdx",
                                            type = book.format.mimeType,
                                            title =
                                                state.tocItems
                                                    .getOrNull(chIdx)
                                                    ?.title
                                                    .orEmpty(),
                                            position = pageIdx,
                                            progression = chProg,
                                            totalProgression = totalProg,
                                        ),
                                    )
                                },
                                onChapterStep = { delta, targetPage ->
                                    val maxIdx = (state.rustRenderChapterCount - 1).coerceAtLeast(0)
                                    val nextCh = (rustChapterIndex + delta).coerceIn(0, maxIdx)
                                    if (nextCh != rustChapterIndex) {
                                        rustPendingInitialPage = targetPage
                                        rustChapterIndex = nextCh
                                    }
                                },
                                onCopySelection = { text ->
                                    val cb = gazeContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cb?.setPrimaryClip(ClipData.newPlainText("reader", text))
                                },
                                onDefineSelection = { text ->
                                    callbacks.onOpenLookup(text)
                                },
                                onHighlightSelection = { blockIndex, _, _, text ->
                                    callbacks.onAddTextAnnotation(AnnotationKind.HIGHLIGHT, blockIndex, text, "")
                                },
                                onNoteSelection = { blockIndex, _, _, text ->
                                    pendingNoteLocator = null
                                    noteDraft =
                                        NoteEditorDraft(
                                            selectedText = text,
                                            lineIndex = blockIndex,
                                            initialKind = AnnotationKind.HIGHLIGHT,
                                        )
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            activeRustFootnote?.let { footnotePreview ->
                                RustFootnotePreviewPopup(
                                    preview = footnotePreview,
                                    backgroundColor = palette.backgroundColor,
                                    textColor = palette.textColor,
                                    accentColor = chrome.accent,
                                    onDismiss = { activeRustFootnote = null },
                                    onJumpToTarget = { targetCh ->
                                        if (targetCh in 0 until state.rustRenderChapterCount) {
                                            rustChapterIndex = targetCh
                                        }
                                    },
                                )
                            }
                        }
                        isNativeTextRender && book != null -> {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .drawWithContent {
                                            nativeCaptureLayer.record {
                                                this@drawWithContent.drawContent()
                                            }
                                            drawLayer(nativeCaptureLayer)
                                        },
                            ) {
                                TextBookReaderView(
                                    analyzedBook = analyzedTextBook,
                                    format = book.format,
                                    settings = effectiveSettings,
                                    initialLocator = state.currentLocator,
                                    controller = textNavigatorController,
                                    isStageSettled = isStageSettled,
                                    onPageTurnActiveChanged = { active ->
                                        isPageTurnActive = active
                                        callbacks.onSetBackgroundPaginationYield(active || isGhostingLayout)
                                    },
                                    pageIndexState = state.pageIndexState,
                                    isBackgroundPaginationRunning = state.isBackgroundPaginationRunning,
                                    paginationLiveProgress = state.paginationLiveProgress,
                                    currentChapterIndex = state.currentChapterIndex,
                                    currentChapterStartLine = state.currentChapterStartLine,
                                    onBackgroundPaginationGeometryChanged = callbacks.onBackgroundPaginationGeometryChanged,
                                    onLocatorChanged = ::handleReaderLocatorChanged,
                                    onToggleOverlay = callbacks.onToggleOverlay,
                                    onBrightnessDelta = { delta ->
                                        handleEdgeDragDelta(EdgeDragAction.BRIGHTNESS, delta)
                                    },
                                    onSelectionLookup = callbacks.onOpenLookup,
                                    textWindow = state.textWindow,
                                    onRequestWindowForLine = callbacks.onRequestWindowForLine,
                                    onRequestWindowForProgression = callbacks.onRequestWindowForProgression,
                                    onRequestWindowShift = callbacks.onRequestWindowShift,
                                    focusModeEnabled = state.focusModeEnabled,
                                    onExitFocusMode = { callbacks.onSetFocusMode(false) },
                                    bookmarkRibbonActive =
                                        !state.showOverlay &&
                                            !state.focusModeEnabled &&
                                            (state.isCurrentPositionBookmarked || state.ghostUnbookmarked != null),
                                    annotations = inlineAnnotations,
                                    dismissSelection =
                                        (effectiveShowHud && drawerDetent != DrawerDetent.COLLAPSED) ||
                                            activePopover != null ||
                                            isModalSheetOrDialogOpen ||
                                            searchExpanded ||
                                            extraDimExpanded ||
                                            floatingLightExpanded,
                                    onVisibleLineRangeChanged = callbacks.onVisibleLineRangeChanged,
                                    onVisibleTextPageRangeChanged = callbacks.onVisibleTextPageRangeChanged,
                                    onForegroundPagesReady = callbacks.onForegroundPagesReady,
                                    onAddAnnotation = { kind, line, text ->
                                        callbacks.onAddTextAnnotation(kind, line, text, "")
                                    },
                                    onOpenNoteForSelection = { line, text ->
                                        pendingNoteLocator = null
                                        noteDraft =
                                            NoteEditorDraft(
                                                selectedText = text,
                                                lineIndex = line,
                                                initialKind = AnnotationKind.HIGHLIGHT,
                                            )
                                    },
                                    onReplacePhraseForSelection =
                                        if (isPlainTextBook) {
                                            { text ->
                                                pendingReplacePhrase = text
                                                showTextToolsSheet = true
                                            }
                                        } else {
                                            null
                                        },
                                    onMarkAsChapterForSelection =
                                        if (isPlainTextBook) {
                                            { line, text ->
                                                callbacks.onMarkLineAsTxtChapter(line, text)
                                            }
                                        } else {
                                            null
                                        },
                                    onReaderAction = ::executeReaderAction,
                                    onEdgeDragDelta = ::handleEdgeDragDelta,
                                    isTtsPlayerActive = isTtsPlayerActive,
                                    activeTtsSentence = activeTtsSentence,
                                    activeTtsWordStart = activeTtsWordStart,
                                    activeTtsWordEnd = activeTtsWordEnd,
                                    onTtsTapSentence = { lineIdx, text ->
                                        if (!isTtsPlayerActive) return@TextBookReaderView
                                        ttsAutoFollow = true
                                        callbacks.onTtsTapSentence(lineIdx, null, text)
                                    },
                                    ttsDoubleTapToJump = state.settings.ttsDoubleTapToJumpSentence,
                                    ttsFontScaleMultiplier = animatedTtsFontScale,
                                    textReplacementRules = activeReplacementRules,
                                    onTtsPinchFontScale = { factor ->
                                        ttsFontScaleMultiplier = (ttsFontScaleMultiplier * factor).coerceIn(0.75f, 1.8f)
                                    },
                                    onUserScrollDuringTts = {
                                        if (ttsAutoFollow && System.currentTimeMillis() - lastProgrammaticTtsJumpMs > 400L) {
                                            ttsAutoFollow = false
                                        }
                                    },
                                    onUserInteraction = {
                                        if (isAutoScrolling && !isAutoScrollPaused && latestAutoScrollPauseOnTouch) {
                                            isAutoScrollPaused = true
                                        }
                                    },
                                    isLayoutDragging = isGhostingLayout,
                                    onLiveGuideGeometryChanged = { liveGuideGeometry = it },
                                    onFirstVisualPaint = {
                                        if (!nativeFirstPaintReady) {
                                            nativeFirstPaintReady = true
                                            ColdLaunchPerf.mark("native_first_paint_ready")
                                        }
                                    },
                                    isUsingNativeIrEngine = state.isUsingNativeIrEngine,
                                    irEmbeddedFonts = state.irEmbeddedFonts,
                                    irCachedImageProvider = callbacks.onGetCachedIrImage,
                                    irCachedSvgProvider = callbacks.onGetCachedIrSvg,
                                    irCachedMathProvider = callbacks.onGetCachedIrMath,
                                    irImageLoader = callbacks.onLoadIrImage,
                                    irOriginalImageLoader = callbacks.onLoadIrOriginalImage,
                                    irSvgRenderer = callbacks.onRenderIrSvg,
                                    irMathRenderer = callbacks.onRenderIrMath,
                                    irMediaExtractor = callbacks.onExtractIrMedia,
                                    onResolveInternalLink = callbacks.onResolveIrInternalLink,
                                    onResolveFootnotePreview = callbacks.onResolveIrFootnotePreview,
                                    onBeforeInternalJump = ::recordJumpOrigin,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        openedPublication != null && book != null -> {
                            ReaderNavigatorHost(
                                openedPublication = openedPublication,
                                format = book.format,
                                initialLocator = state.currentLocator,
                                settings = effectiveSettings,
                                controller = navigatorController,
                                onLocatorChanged = ::handleReaderLocatorChanged,
                                onToggleOverlay = callbacks.onToggleOverlay,
                                onBrightnessDelta = { delta ->
                                    handleEdgeDragDelta(EdgeDragAction.BRIGHTNESS, delta)
                                },
                                onReaderAction = ::executeReaderAction,
                                onEdgeDragDelta = ::handleEdgeDragDelta,
                                isTtsPlayerActive = isTtsPlayerActive,
                                activeTtsSentence = activeTtsSentence,
                                ttsHighlightHex = ttsHighlightHex,
                                onTtsTapSentence = { href, text ->
                                    if (!isTtsPlayerActive) return@ReaderNavigatorHost
                                    ttsAutoFollow = true
                                    callbacks.onTtsTapSentence(null, href, text)
                                },
                                ttsDoubleTapToJump = state.settings.ttsDoubleTapToJumpSentence,
                                ttsFontScaleMultiplier = animatedTtsFontScale,
                                onTtsPinchFontScale = { factor ->
                                    ttsFontScaleMultiplier = (ttsFontScaleMultiplier * factor).coerceIn(0.75f, 1.8f)
                                },
                                autoScrollToHighlight = ttsAutoFollow,
                                annotations = state.bookmarks,
                                onSelectionLookup = callbacks.onOpenLookup,
                                onAddReadiumAnnotation = { kind, locator, text ->
                                    callbacks.onAddReadiumAnnotation(kind, locator, text, "")
                                },
                                onOpenNoteForReadiumSelection = { locator, text ->
                                    pendingNoteLocator = locator
                                    noteDraft =
                                        NoteEditorDraft(
                                            selectedText = text,
                                            lineIndex = 0,
                                            initialKind = AnnotationKind.HIGHLIGHT,
                                        )
                                },
                                bookId = effectiveBookId,
                                warmPool = warmEpubPool,
                                onFirstVisualPaint = { epubFirstPaintReady = true },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    val bmp = snapshotBitmap
                    if (bmp != null && snapshotAlpha > 0.001f) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = snapshotAlpha },
                        )
                    }
                }
            }

            // Unified bottom status bar for EPUB/PDF and Rust renderer (EPUB/TXT/MD) when enabled
            if (
                !isNativeTextRender &&
                (openedPublication != null || isRustRenderActive) &&
                state.settings.showFooterBar &&
                !state.focusModeEnabled &&
                !isTtsPlayerActive &&
                (
                    state.settings.showFooterProgressBar ||
                        state.settings.showFooterChapterProgressBar ||
                        state.settings.showFooterSeparator ||
                        state.settings.showFooterChapter ||
                        state.settings.showFooterProgress ||
                        state.settings.showFooterChapterProgress ||
                        state.settings.showFooterPageNumber ||
                        state.settings.showFooterChapterPageNumber ||
                        state.settings.showFooterBattery ||
                        state.settings.footerTimeFormat != com.linleon.reader.model.FooterTimeFormat.OFF
                )
            ) {
                val globalFraction = state.currentProgression.coerceIn(0.0, 1.0)
                val chapterFraction =
                    (state.currentLocator?.progression ?: state.currentProgression).coerceIn(0.0, 1.0)
                val showBar =
                    state.settings.showFooterProgressBar || state.settings.showFooterChapterProgressBar
                val barFraction =
                    if (state.settings.showFooterChapterProgressBar) chapterFraction else globalFraction
                val showPercent =
                    state.settings.showFooterProgress || state.settings.showFooterChapterProgress
                val percentFraction =
                    if (state.settings.showFooterChapterProgress) chapterFraction else globalFraction
                val showAnyPageNumber =
                    isRustRenderActive &&
                        (state.settings.showFooterPageNumber || state.settings.showFooterChapterPageNumber)
                val rustPageLabel =
                    if (showAnyPageNumber) {
                        val prefixSums = rustBookPagePrefixSums
                        val totalPages = rustBookTotalPages
                        when {
                            state.settings.showFooterChapterPageNumber && rustChapterPageCount > 0 ->
                                "${(rustCurrentPageIndex + 1).coerceIn(1, rustChapterPageCount)}/$rustChapterPageCount"
                            prefixSums != null && totalPages > 0 && rustChapterIndex in prefixSums.indices -> {
                                val globalPage = (prefixSums[rustChapterIndex] + rustCurrentPageIndex + 1).coerceIn(1, totalPages)
                                "$globalPage/$totalPages"
                            }
                            rustChapterPageCount > 0 ->
                                "${(rustCurrentPageIndex + 1).coerceIn(1, rustChapterPageCount)}/$rustChapterPageCount"
                            else -> ""
                        }
                    } else {
                        ""
                    }
                val batteryPercent = rememberBatteryPercent(state.settings.showFooterBattery)
                val clockLabel = rememberFormattedClock(state.settings.footerTimeFormat)
                val footerRight =
                    buildReaderFooterMetricText(
                        showProgress = showPercent,
                        showPageNumber = showAnyPageNumber,
                        progression = percentFraction,
                        pageOrLineLabel = rustPageLabel,
                        clockLabel = clockLabel,
                    )
                val footerNavModifier =
                    if (!state.settings.hideReaderNavigationBar) {
                        Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                    } else {
                        Modifier
                    }
                ReaderFooterBar(
                    chapterTitle = if (state.settings.showFooterChapter) currentChapterTitle else "",
                    rightLabel = footerRight,
                    batteryPercent = batteryPercent,
                    textColor = palette.textColor,
                    showProgressBar = showBar,
                    showSeparator = state.settings.showFooterSeparator,
                    progression = barFraction,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .then(footerNavModifier)
                            .padding(horizontal = state.settings.sanitizedHorizontalMarginDp.dp, vertical = 6.dp),
                )
            }

            // Live draggable & tap-to-assign tap-zone overlay drawn above the reading canvas
            // (for all book formats, even while TTS is active or the footer bar is hidden).
            AnimatedVisibility(
                visible = showLiveTapZoneOverlay,
                enter = fadeIn(animationSpec = tween(180)),
                exit = fadeOut(animationSpec = tween(160)),
                modifier = Modifier.fillMaxSize(),
            ) {
                ReaderLiveTapZoneOverlay(
                    config = activeTapZoneConfig,
                    chrome = chrome,
                    isRtl = isComicBook && comicRtl,
                    topObstructionPx = topOverlayHeightPx,
                    bottomObstructionPx =
                        if (isTapZoneAdjusting) {
                            0f
                        } else {
                            bottomDrawerHeightPx +
                                if (isTtsPlayerActive) with(LocalDensity.current) { 76.dp.toPx() } else 0f
                        },
                    onUpdateSplits = { left, right, top, bottom ->
                        callbacks.onUpdateSettings { current ->
                            val next =
                                current.gestureConfig
                                    .sanitized()
                                    .withSplits(left = left, right = right, top = top, bottom = bottom)
                            current.copy(gestureConfig = next)
                        }
                    },
                    onUpdateCellsAction = { cells, action ->
                        callbacks.onUpdateSettings { current ->
                            val next =
                                cells.fold(current.gestureConfig.sanitized()) { acc, cell ->
                                    acc.withCellAction(cell, action)
                                }
                            current.copy(gestureConfig = next)
                        }
                    },
                    onDragStarted = {
                        if (!isTapZoneAdjusting) {
                            tapZoneOpenedFromPopover = activePopover == ReaderDrawerTab.STYLE
                            isTapZoneAdjusting = true
                            if (activePopover == ReaderDrawerTab.STYLE) {
                                activePopover = null
                            }
                            if (drawerDetent != DrawerDetent.COLLAPSED) {
                                drawerDetent = DrawerDetent.COLLAPSED
                            }
                        }
                    },
                    onDragEnded = {},
                )
            }

            // Kindle-style top-right bookmark ribbon (solid when bookmarked, empty outline for 5-line scroll undo)
            val showBookmarkRibbon =
                hasReadableContent &&
                    !state.showOverlay &&
                    !state.focusModeEnabled &&
                    (state.isCurrentPositionBookmarked || state.ghostUnbookmarked != null)
            if (showBookmarkRibbon) {
                val activeReadingMode =
                    if (isComicBook) state.settings.comicReadingMode else state.settings.readingMode
                val topGuardDp =
                    state.settings
                        .effectiveGestureConfig(activeReadingMode)
                        .topEdgeGuardDp.dp
                val ribbonInsetModifier =
                    if (state.settings.hideReaderStatusBar || state.focusModeEnabled) {
                        Modifier.padding(top = topGuardDp, end = BOOKMARK_RIBBON_END_DP.dp)
                    } else {
                        Modifier
                            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                            .padding(top = topGuardDp, end = BOOKMARK_RIBBON_END_DP.dp)
                    }
                KindleBookmarkRibbon(
                    filled = state.isCurrentPositionBookmarked,
                    fillColor = chrome.accent.copy(alpha = 0.90f),
                    outlineColor = palette.textColor.copy(alpha = 0.58f),
                    onClick = callbacks.onToggleBookmark,
                    modifier = Modifier.align(Alignment.TopEnd).then(ribbonInsetModifier),
                )
            }

            // RTL manga / LTR comic direction toggle pill docked below top bar when overlay is open.
            if (
                isComicBook &&
                effectiveShowHud &&
                !showLiveTapZoneOverlay &&
                state.settings.comicReadingMode == ReadingMode.PAGINATED_HORIZONTAL &&
                state.comicPages.isNotEmpty()
            ) {
                ComicDirectionTogglePill(
                    isRtl = comicRtl,
                    onToggle = { comicRtlOverride = !comicRtl },
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                            .padding(top = 68.dp, end = 16.dp),
                )
            }

            // Live tap-zone top banner ("Need more control? Go to settings") replacing the title bar
            AnimatedVisibility(
                visible = effectiveShowHud && showLiveTapZoneOverlay,
                enter =
                    slideInVertically(
                        animationSpec = tween(220, easing = HudSlideEasing),
                        initialOffsetY = { -it },
                    ) + fadeIn(animationSpec = tween(180)),
                exit =
                    slideOutVertically(
                        animationSpec = tween(200, easing = HudSlideEasing),
                        targetOffsetY = { -it },
                    ) + fadeOut(animationSpec = tween(160)),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                ReaderTapZoneControlBanner(
                    chrome = chrome,
                    showDoneButton = isTapZoneAdjusting,
                    onOpenGestureStudio = {
                        isTapZoneAdjusting = false
                        activePopover = null
                        callbacks.onOpenGestureStudio()
                    },
                    onDone = {
                        isTapZoneAdjusting = false
                        if (tapZoneOpenedFromPopover) {
                            activePopover = ReaderDrawerTab.STYLE
                        } else {
                            activeDrawerTab = ReaderDrawerTab.STYLE
                            drawerDetent = DrawerDetent.HALF
                        }
                    },
                    modifier =
                        Modifier
                            .onGloballyPositioned { coords -> topOverlayHeightPx = coords.size.height.toFloat() }
                            .graphicsLayer { alpha = hudGhostAlpha },
                )
            }

            // Harmonized Quiet Reader Top Overlay Bar (smooth slide + fade, visibility-independent insets)
            AnimatedVisibility(
                visible = effectiveShowHud && !showLiveTapZoneOverlay,
                enter =
                    slideInVertically(
                        animationSpec = tween(240, easing = HudSlideEasing),
                        initialOffsetY = { -it },
                    ) + fadeIn(animationSpec = tween(220)),
                exit =
                    slideOutVertically(
                        animationSpec = tween(240, easing = HudSlideEasing),
                        targetOffsetY = { -it },
                    ) + fadeOut(animationSpec = tween(220)),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                QuietReaderTopOverlayBar(
                    title = state.book?.effectiveTitle ?: stringResource(UiR.string.reader_title_default),
                    chrome = chrome,
                    isBookmarked = state.isCurrentPositionBookmarked,
                    isAutoScrolling = isAutoScrolling,
                    developerOptionsEnabled = state.settings.developerOptionsEnabled,
                    isGazeScrollEnabled = state.settings.developerOptionsEnabled && gazeConfig.enabled,
                    onOpenGazeControls = { showGazeSheet = true },
                    isDarkPaper = palette.isDark,
                    hasRemoteSource = state.book?.sourceProfileId != null,
                    topControls = topControls,
                    overflowControls = overflowControls,
                    showOverflowMenu = showOverflowMenu,
                    onShowOverflowChange = { showOverflowMenu = it },
                    onBack = callbacks.onBack,
                    onTriggerTopControl = { item -> triggerControl(item, openPanelAsPopover = true) },
                    onTriggerOverflowControl = { item -> triggerControl(item, openPanelAsPopover = true) },
                    onFlipDayNight = {
                        callbacks.onUpdateSettings { current ->
                            val targetMode = if (palette.isDark) AppThemeMode.LIGHT else AppThemeMode.DARK
                            val (lightBg, lightInk) = ReaderThemeResolver.resolvedLightPair(current)
                            val (darkBg, darkInk) = ReaderThemeResolver.resolvedDarkPair(current)
                            val (activeBg, activeInk) = if (targetMode == AppThemeMode.DARK) darkBg to darkInk else lightBg to lightInk
                            current.copy(
                                themePreset = ReaderThemePreset.CUSTOM,
                                readerThemeMode = targetMode,
                                followSystemTheme = false,
                                customBackgroundHex = activeBg,
                                customTextHex = activeInk,
                                lightBackgroundHex = lightBg,
                                lightTextHex = lightInk,
                                darkBackgroundHex = darkBg,
                                darkTextHex = darkInk,
                            )
                        }
                    },
                    extraDimExpanded = extraDimExpanded,
                    extraDimEnabled = state.settings.extraDimEnabled,
                    extraDimLevel = state.settings.sanitizedExtraDimLevel,
                    onOpenExtraDim = {
                        searchExpanded = false
                        extraDimExpanded = true
                        if (!state.settings.extraDimEnabled) {
                            callbacks.onUpdateSettings { it.copy(extraDimEnabled = true) }
                        }
                    },
                    onExtraDimChange = { enabled, level ->
                        callbacks.onUpdateSettings {
                            it.copy(
                                extraDimEnabled = enabled,
                                extraDimLevel = level.coerceIn(ReaderSettings.MIN_EXTRA_DIM_LEVEL, ReaderSettings.MAX_EXTRA_DIM_LEVEL),
                            )
                        }
                    },
                    onCloseExtraDim = { extraDimExpanded = false },
                    onOpenCustomizeControls = { showCustomizeControls = true },
                    textToolsActiveCount = textToolsActiveCount,
                    onOpenTextTools = { showTextToolsSheet = true },
                    canSwitchRenderEngine =
                        book?.format == BookFormat.EPUB ||
                            book?.format == BookFormat.AZW3 ||
                            book?.format == BookFormat.MOBI ||
                            (
                                (book?.format == BookFormat.TXT || book?.format == BookFormat.MARKDOWN) &&
                                    state.settings.rustRenderEngineEnabled &&
                                    NativeBookIrBridge.isAvailable
                            ),
                    supportsWebViewEngine =
                        book?.format == BookFormat.EPUB ||
                            book?.format == BookFormat.AZW3 ||
                            book?.format == BookFormat.MOBI,
                    rustRenderAvailable = state.settings.rustRenderEngineEnabled && NativeBookIrBridge.isAvailable,
                    activeRenderEngineMode = state.activeRenderEngineMode,
                    isUsingNativeIrEngine = state.isUsingNativeIrEngine,
                    irNativeMathEnabled = state.settings.irNativeMathEnabled,
                    onSwitchRenderEngineMode = callbacks.onSwitchRenderEngineMode,
                    onToggleIrNativeMath = callbacks.onToggleIrNativeMath,
                    onRedownload = callbacks.onDownloadBook,
                    onOpenSettings = callbacks.onOpenSettings,
                    onOpenNotes = callbacks.onOpenNotes,
                    onOpenBookDetail = callbacks.onOpenBookDetail,
                    needsUtf8Conversion = state.needsUtf8Conversion,
                    detectedTextCharset = state.detectedTextCharset,
                    onRequestConvertUtf8 = { showConvertUtf8Dialog = true },
                    onRequestWhyUtf8 = { showWhyUtf8Dialog = true },
                    searchExpanded = searchExpanded,
                    searchQuery = state.searchQuery,
                    searchMatches = state.searchMatches,
                    isSearching = state.isSearching,
                    searchHasMore = state.searchHasMore,
                    searchExactTotal = state.searchExactTotal,
                    searchIsLoadingMore = state.searchIsLoadingMore,
                    searchRegexEnabled = state.searchRegexEnabled,
                    searchCaseSensitive = state.searchCaseSensitive,
                    searchWholeWord = state.searchWholeWord,
                    searchScopeMask = state.searchScopeMask,
                    searchErrorMessage = state.searchErrorMessage,
                    activeSearchIdx = activeSearchIdx,
                    onSearchQueryChange = { q ->
                        activeSearchIdx = 0
                        callbacks.onSearchQueryChanged(q)
                    },
                    onToggleSearchRegex = {
                        activeSearchIdx = 0
                        callbacks.onToggleSearchRegex()
                    },
                    onToggleSearchCaseSensitive = {
                        activeSearchIdx = 0
                        callbacks.onToggleSearchCaseSensitive()
                    },
                    onToggleSearchWholeWord = {
                        activeSearchIdx = 0
                        callbacks.onToggleSearchWholeWord()
                    },
                    onSetSearchScopeMask = { mask ->
                        activeSearchIdx = 0
                        callbacks.onSetSearchScopeMask(mask)
                    },
                    onLoadMoreSearchResults = callbacks.onLoadMoreSearchResults,
                    onCloseSearch = {
                        searchExpanded = false
                        activeSearchIdx = 0
                        callbacks.onClearSearch()
                        searchReturnState = searchReturnState.onSearchClosed()
                    },
                    onStepSearch = ::stepSearch,
                    onSelectSearchMatch = { idx, match ->
                        activeSearchIdx = idx
                        jumpToSearchMatch(match)
                    },
                    onLookupSearchQuery = {
                        val q = state.searchQuery.trim()
                        searchExpanded = false
                        callbacks.onOpenLookup(q)
                    },
                    modifier =
                        Modifier
                            .onGloballyPositioned { coords -> topOverlayHeightPx = coords.size.height.toFloat() }
                            .graphicsLayer { alpha = hudGhostAlpha },
                )
            }

            // Bottom Drawer (smooth slide + fade; full customizable tab bar OR minimal progress-only drawer)
            AnimatedVisibility(
                visible = effectiveShowHud && hasReadableContent && !searchExpanded,
                enter =
                    slideInVertically(
                        animationSpec = tween(240, easing = HudSlideEasing),
                        initialOffsetY = { it },
                    ) + fadeIn(animationSpec = tween(220)),
                exit =
                    slideOutVertically(
                        animationSpec = tween(240, easing = HudSlideEasing),
                        targetOffsetY = { it },
                    ) + fadeOut(animationSpec = tween(220)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                val isVoiceDrawer = activeDrawerTab == ReaderDrawerTab.VOICE
                val drawerGlassEnabled = if (isVoiceDrawer) ttsGlassEnabled else readerGlassEnabled
                val drawerLiquidGlass = if (isVoiceDrawer) ttsLiquidGlass else readerLiquidGlass
                CompositionLocalProvider(
                    LocalQuietGlassEnabled provides drawerGlassEnabled,
                    LocalQuietGlassLiquid provides drawerLiquidGlass,
                ) {
                    QuietReaderBottomDrawer(
                        state = state,
                        effectiveSettings = effectiveSettings,
                        bookId = effectiveBookId.takeIf { it.isNotBlank() },
                        hasBookThemeOverride = hasBookThemeOverride,
                        chrome = if (isVoiceDrawer) ttsPlayerChrome else chrome,
                        screenHeight = screenHeight,
                        activeTab = activeDrawerTab,
                        detent = drawerDetent,
                        showBottomTabBar = state.settings.showReaderBottomTabBar,
                        bottomControls = bottomControls,
                        isBookmarked = state.isCurrentPositionBookmarked,
                        isAutoScrolling = isAutoScrolling,
                        onToggleAutoScroll = ::toggleAutoScroll,
                        onTriggerBottomControl = { item -> triggerControl(item, openPanelAsPopover = false) },
                        onDetentChange = { next ->
                            if (next != DrawerDetent.COLLAPSED) {
                                isTapZoneAdjusting = false
                            }
                            drawerDetent = next
                            if (next == DrawerDetent.COLLAPSED && activeDrawerTab != ReaderDrawerTab.CHAPTERS) {
                                activeDrawerTab = ReaderDrawerTab.CHAPTERS
                            }
                        },
                        onSeekStart = ::recordJumpOrigin,
                        onSeekProgression = { fraction ->
                            pauseTtsAutoFollow()
                            when {
                                isComicBook -> comicNavigatorController.goToProgression(fraction.toDouble())
                                isRustRenderActive -> jumpToRustLocation(href = null, progression = fraction.toDouble())
                                isNativeTextRender -> textNavigatorController.goToProgression(fraction.toDouble())
                                openedPublication != null -> {
                                    val order = openedPublication.publication.readingOrder
                                    if (order.isNotEmpty()) {
                                        val targetIndex =
                                            (fraction * (order.size - 1)).roundToInt().coerceIn(0, order.lastIndex)
                                        navigatorController.goToHref(
                                            href = order[targetIndex].href.toString(),
                                            publication = openedPublication,
                                            animated = false,
                                        )
                                    }
                                }
                            }
                        },
                        onSelectToc = ::selectTocItem,
                        canDetectChapters = isPlainTextBook,
                        onDetectChapters = {
                            activePopover = null
                            drawerDetent = DrawerDetent.COLLAPSED
                            callbacks.onSetHeadingRulesVisible(true)
                        },
                        onConfirmChapters = callbacks.onConfirmChapters,
                        onCheckTxtTocHealth = callbacks.onCheckTxtTocHealth,
                        onDismissTxtTocHealthReport = callbacks.onDismissTxtTocHealthReport,
                        onFindMissingTxtChaptersWithAi = callbacks.onFindMissingTxtChaptersWithAi,
                        onRenameTxtHeading = callbacks.onRenameTxtHeading,
                        onMergeTxtHeadingWithPrevious = callbacks.onMergeTxtHeadingWithPrevious,
                        onDeleteTxtHeading = callbacks.onDeleteTxtHeading,
                        onSelectBookmark = ::selectBookmarkItem,
                        onEditBookmark = { bm ->
                            val line =
                                LocatorCodec
                                    .decode(bm.locatorJson)
                                    ?.href
                                    ?.takeIf { it.startsWith("line:") }
                                    ?.removePrefix("line:")
                                    ?.toIntOrNull()
                                    ?: 0
                            pendingNoteLocator = null
                            noteDraft =
                                NoteEditorDraft(
                                    selectedText = bm.excerpt,
                                    lineIndex = line,
                                    initialKind = BookmarkAnnotationCodec.kindOf(bm),
                                    initialNote = BookmarkAnnotationCodec.noteOf(bm),
                                    editingBookmark = bm,
                                )
                        },
                        onDeleteBookmark = callbacks.onDeleteBookmark,
                        onExtendKeepScreenOn = callbacks.onExtendKeepScreenOn,
                        onSetKeepScreenOnMinutes = callbacks.onSetKeepScreenOnMinutes,
                        onCancelKeepScreenOn = callbacks.onCancelKeepScreenOn,
                        onUpdateSettings = callbacks.onUpdateSettings,
                        onPickCustomFont = callbacks.onPickCustomFont,
                        onOpenThemeStudio = callbacks.onOpenThemeStudio,
                        onOpenGestureStudio = callbacks.onOpenGestureStudio,
                        onOpenCustomizeControls = { showCustomizeControls = true },
                        onStyleDrawerTabChanged = { styleDrawerTabIndex = it },
                        onGestureSectionVisibleChanged = { isGestureSectionVisible = it },
                        onLayoutDragChange = handleLayoutDragChange,
                        activeLayoutDragMetric = activeLayoutDrag?.metric,
                        hudGhostAlpha = hudGhostAlpha,
                        isTtsPlayerActive = isTtsPlayerActive,
                        ttsState = ttsState,
                        onTtsPlayPause = callbacks.onTtsPlayPause,
                        onTtsSkipPrevious = callbacks.onTtsSkipPrevious,
                        onTtsSkipNext = callbacks.onTtsSkipNext,
                        onTtsStop = callbacks.onTtsStop,
                        voiceDrawerContent = voiceDrawerContent,
                        surfaceAlpha = if (isVoiceDrawer) ttsSurfaceAlpha else null,
                        blurRadius = if (isVoiceDrawer) ttsBlurRadius else 22.dp,
                        depth = if (isVoiceDrawer) ttsDepth else null,
                        shadow = if (isVoiceDrawer) ttsShadow else null,
                        liquidGlass = drawerLiquidGlass,
                        backdropDimAlpha = if (isVoiceDrawer) ttsBackdropDimAlpha else 0f,
                        topCornerRadius =
                            when {
                                isVoiceDrawer && ttsLiquidGlass -> ttsLiquidCornerRadius
                                !isVoiceDrawer && readerLiquidGlass -> state.settings.sanitizedOverlayLiquidCornerRadiusDp.dp
                                else -> 26.dp
                            },
                        onTotalDrawerHeightPxChanged = { bottomDrawerHeightPx = it },
                        tabBarGlassEnabled = readerGlassEnabled,
                        tabBarLiquidGlass = readerLiquidGlass,
                    )
                }
            }

            // Compact TTS mini-player bar stays above the overlay scrim & lifts smoothly above the bottom drawer when HUD opens.
            val navBarBottomPx = with(LocalDensity.current) { WindowInsets.navigationBarsIgnoringVisibility.getBottom(this).toFloat() }
            val voiceDrawerExpanded =
                effectiveShowHud &&
                    activeDrawerTab == ReaderDrawerTab.VOICE &&
                    drawerDetent != DrawerDetent.COLLAPSED
            val showMiniPlayerBar =
                isTtsPlayerActive &&
                    hasReadableContent &&
                    !state.focusModeEnabled &&
                    !voiceDrawerExpanded
            val targetMiniLiftPx =
                if (effectiveShowHud && hasReadableContent && !voiceDrawerExpanded && !searchExpanded) {
                    (bottomDrawerHeightPx - navBarBottomPx).coerceAtLeast(0f)
                } else {
                    0f
                }
            val animatedMiniLiftPx by animateFloatAsState(
                targetValue = targetMiniLiftPx,
                animationSpec = tween(durationMillis = 240, easing = HudSlideEasing),
                label = "tts_mini_player_lift",
            )
            AnimatedVisibility(
                visible = showMiniPlayerBar,
                enter = slideInVertically(animationSpec = tween(220)) { it } + fadeIn(animationSpec = tween(180)),
                exit = slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(animationSpec = tween(150)),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .graphicsLayer { translationY = -animatedMiniLiftPx },
            ) {
                val miniChapterLabel =
                    state.currentLocator?.title?.takeIf { it.isNotBlank() }
                        ?: state.book?.effectiveTitle.orEmpty()
                val miniPercent = (state.currentProgression * PERCENT_SCALE).roundToInt().coerceIn(0, 100)
                val miniBattery = rememberBatteryPercent(state.settings.showFooterBattery)
                val miniClock = rememberFormattedClock(state.settings.footerTimeFormat)
                CompositionLocalProvider(
                    LocalQuietGlassEnabled provides ttsGlassEnabled,
                    LocalQuietGlassLiquid provides ttsLiquidGlass,
                ) {
                    ReaderTtsMiniPlayerBar(
                        ttsState = ttsState,
                        chrome = chrome,
                        isOledDark = isOledDark,
                        dimLevel = effectiveTtsDimLevel,
                        transparency = state.settings.sanitizedTtsPlayerTransparency,
                        blurRadius = ttsBlurRadius,
                        depth = ttsDepth,
                        glassStyle = ttsGlassStyle,
                        shadow = ttsShadow,
                        cornerRadius = if (ttsLiquidGlass) ttsLiquidCornerRadius else 24.dp,
                        chapterLabel = miniChapterLabel,
                        progressLabel = "$miniPercent%",
                        progressionFraction = state.currentProgression.toFloat().coerceIn(0f, 1f),
                        batteryPercent = miniBattery,
                        clockLabel = miniClock,
                        ttsFontScaleMultiplier = ttsFontScaleMultiplier,
                        onResetFontScale = { ttsFontScaleMultiplier = 1f },
                        showBackToPlaying = !ttsAutoFollow && activeTtsSentence != null,
                        onBackToPlaying = ::jumpToActiveTtsSentence,
                        onOpenControls = { triggerControl(ReaderControlItem.VOICE, openPanelAsPopover = false) },
                        onPlayPause = callbacks.onTtsPlayPause,
                        onSkipPrevious = callbacks.onTtsSkipPrevious,
                        onSkipNext = callbacks.onTtsSkipNext,
                        onStop = callbacks.onTtsStop,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { coords -> miniPlayerHeightPx = coords.size.height.toFloat() }
                                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                                .padding(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 8.dp,
                                    bottom = if (effectiveShowHud && !voiceDrawerExpanded && !searchExpanded) 0.dp else 10.dp,
                                ),
                    )
                }
            }

            // Subtle badge advertising publisher-supplied SMIL audio narration when HUD is open.
            AnimatedVisibility(
                visible =
                    state.hasBookNarration &&
                        !state.bookNarrationState.isActive &&
                        !isTtsPlayerActive &&
                        effectiveShowHud &&
                        !isModalSheetOrDialogOpen,
                enter = fadeIn(animationSpec = tween(160)),
                exit = fadeOut(animationSpec = tween(140)),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 96.dp),
            ) {
                com.linleon.reader.core.ui.components.QuietSurface(
                    role = com.linleon.reader.core.ui.components.QuietMaterialRole.CHROME_BAR,
                    chrome = chrome,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.Volume2,
                            contentDescription = null,
                            tint = chrome.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(UiR.string.reader_book_narration_available),
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(
                            onClick = {
                                callbacks.onSetUseBookNarration(true)
                                callbacks.onBookNarrationPlayPause()
                            },
                            contentPadding =
                                androidx.compose.foundation.layout
                                    .PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.reader_book_narration_play),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.accent,
                            )
                        }
                    }
                }
            }

            // Compact inline mini-player for publisher-supplied EPUB 3 Media Overlay narration.
            AnimatedVisibility(
                visible =
                    state.hasBookNarration &&
                        state.bookNarrationState.isActive &&
                        !isModalSheetOrDialogOpen,
                enter = fadeIn(animationSpec = tween(160)),
                exit = fadeOut(animationSpec = tween(140)),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                val ns = state.bookNarrationState
                val frac =
                    if (ns.durationMs > 0L) {
                        (ns.positionMs.toFloat() / ns.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else if (ns.totalSegments > 0) {
                        ((ns.currentIndex + 1).toFloat() / ns.totalSegments.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                com.linleon.reader.core.ui.components.QuietSurface(
                    role = com.linleon.reader.core.ui.components.QuietMaterialRole.CHROME_BAR,
                    chrome = chrome,
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Lucide.Volume2,
                                contentDescription = null,
                                tint = chrome.accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text =
                                    if (ns.errorMessage != null) {
                                        stringResource(UiR.string.reader_book_narration_error)
                                    } else {
                                        stringResource(UiR.string.reader_book_narration_badge)
                                    },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (ns.errorMessage != null) MaterialTheme.colorScheme.error else chrome.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${(ns.currentIndex + 1).coerceAtMost(ns.totalSegments)}/${ns.totalSegments}",
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.inkMuted,
                            )
                            TextButton(
                                onClick = {
                                    callbacks.onSetUseBookNarration(false)
                                    callbacks.onTtsPlayPause()
                                },
                                contentPadding =
                                    androidx.compose.foundation.layout
                                        .PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.reader_book_narration_switch_tts),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chrome.accent,
                                )
                            }
                        }
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                            color = chrome.accent,
                            trackColor = chrome.ink.copy(alpha = 0.14f),
                        )
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            IconButton(onClick = callbacks.onBookNarrationSkipPrevious) {
                                Icon(
                                    imageVector = Lucide.SkipBack,
                                    contentDescription = stringResource(UiR.string.tts_prev_sentence),
                                    tint = chrome.ink,
                                )
                            }
                            IconButton(onClick = callbacks.onBookNarrationPlayPause) {
                                Icon(
                                    imageVector = if (ns.isPlaying) Lucide.Pause else Lucide.Play,
                                    contentDescription =
                                        stringResource(
                                            if (ns.isPlaying) UiR.string.reader_media_pause_cd else UiR.string.reader_media_play_cd,
                                        ),
                                    tint = chrome.accent,
                                )
                            }
                            IconButton(onClick = callbacks.onBookNarrationSkipNext) {
                                Icon(
                                    imageVector = Lucide.SkipForward,
                                    contentDescription = stringResource(UiR.string.tts_next_sentence),
                                    tint = chrome.ink,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = callbacks.onBookNarrationStop) {
                                Icon(
                                    imageVector = Lucide.X,
                                    contentDescription = stringResource(UiR.string.action_close),
                                    tint = chrome.inkMuted,
                                )
                            }
                        }
                    }
                }
            }

            // Floating search return / jump-back pill and search prev/next navigation pill,
            // smoothly lifting above the bottom drawer and TTS mini-player when open.
            val showSearchOriginPill = searchReturnState.canReturn
            val showJumpHistoryPill =
                jumpHistory.canGoBack &&
                    state.settings.rememberJumpPosition
            val canShowBottomFloatingPills =
                hasReadableContent &&
                    !state.focusModeEnabled &&
                    activePopover == null &&
                    !(state.showOverlay && !searchExpanded && drawerDetent == DrawerDetent.FULL)
            val returnStackItems =
                remember(showSearchOriginPill, searchReturnState.anchor, showJumpHistoryPill, jumpHistory.entries) {
                    buildList {
                        val searchAnchor = searchReturnState.anchor.takeIf { showSearchOriginPill }
                        val hasSearchInHistory =
                            showJumpHistoryPill &&
                                searchAnchor != null &&
                                jumpHistory.entries.any { it.locator == searchAnchor.locator }
                        if (searchAnchor != null && !hasSearchInHistory) {
                            add(
                                JumpStackItem(
                                    key = "search:${searchAnchor.locator.href}:${searchAnchor.locator.position}",
                                    entry =
                                        JumpHistoryEntry(
                                            locator = searchAnchor.locator,
                                            chapterTitle = searchAnchor.chapterTitle,
                                            progression = searchAnchor.progression,
                                            kind = JumpOriginKind.SEARCH,
                                        ),
                                    historyIndex = null,
                                ),
                            )
                        }
                        if (showJumpHistoryPill) {
                            for (i in jumpHistory.entries.lastIndex downTo 0) {
                                val entry = jumpHistory.entries[i]
                                val effectiveEntry =
                                    if (
                                        searchAnchor != null &&
                                        entry.locator == searchAnchor.locator &&
                                        entry.kind != JumpOriginKind.SEARCH
                                    ) {
                                        entry.copy(kind = JumpOriginKind.SEARCH)
                                    } else {
                                        entry
                                    }
                                add(
                                    JumpStackItem(
                                        key = "hist:$i:${entry.locator.href}:${entry.locator.position}",
                                        entry = effectiveEntry,
                                        historyIndex = i,
                                    ),
                                )
                            }
                        }
                    }
                }
            val showFloatingReturnPill = canShowBottomFloatingPills && returnStackItems.isNotEmpty()
            val showSearchNavPill =
                canShowBottomFloatingPills &&
                    searchExpanded &&
                    state.showOverlay &&
                    state.searchMatches.isNotEmpty()
            val targetFloatingPillLiftPx =
                (
                    if (state.showOverlay && hasReadableContent && !searchExpanded) {
                        (bottomDrawerHeightPx - navBarBottomPx).coerceAtLeast(0f)
                    } else {
                        0f
                    }
                ) +
                    if (showMiniPlayerBar) {
                        (miniPlayerHeightPx - navBarBottomPx).coerceAtLeast(0f)
                    } else {
                        0f
                    }
            val animatedFloatingPillLiftPx by animateFloatAsState(
                targetValue = targetFloatingPillLiftPx,
                animationSpec = tween(durationMillis = 240, easing = HudSlideEasing),
                label = "floating_return_pill_lift",
            )
            val activePreviewItem = jumpPreviewItem
            if (activePreviewItem != null) {
                JumpPreviewDialog(
                    item = activePreviewItem,
                    chrome = chrome,
                    onClosePreview = { jumpPreviewItem = null },
                    onGoTo = {
                        jumpPreviewItem = null
                        returnToJumpStackItem(activePreviewItem)
                    },
                )
            }
            AnimatedVisibility(
                visible = showFloatingReturnPill,
                enter = slideInVertically(animationSpec = tween(220)) { it } + fadeIn(animationSpec = tween(180)),
                exit = slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(animationSpec = tween(150)),
                modifier =
                    Modifier
                        .align(if (showSearchNavPill) Alignment.BottomStart else Alignment.BottomCenter)
                        .graphicsLayer {
                            translationY = -animatedFloatingPillLiftPx
                            alpha = hudGhostAlpha
                        },
            ) {
                JumpBackStackPill(
                    items = returnStackItems,
                    expanded = jumpStackExpanded,
                    chrome = chrome,
                    alignStart = showSearchNavPill,
                    onExpandedChange = { jumpStackExpanded = it },
                    onSelectItem = ::returnToJumpStackItem,
                    onLongPressItem = { jumpPreviewItem = it },
                    onDismissItem = ::dismissJumpStackItem,
                    onDismissAll = {
                        jumpStackExpanded = false
                        jumpHistory = jumpHistory.clear()
                        searchReturnState = searchReturnState.clear()
                    },
                    modifier =
                        Modifier
                            .imePadding()
                            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                            .padding(
                                start = if (showSearchNavPill) 16.dp else 0.dp,
                                bottom = 16.dp,
                            ),
                )
            }
            AnimatedVisibility(
                visible = showSearchNavPill,
                enter = slideInVertically(animationSpec = tween(220)) { it } + fadeIn(animationSpec = tween(180)),
                exit = slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(animationSpec = tween(150)),
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .graphicsLayer {
                            translationY = -animatedFloatingPillLiftPx
                            alpha = hudGhostAlpha
                        },
            ) {
                if (state.searchMatches.isNotEmpty()) {
                    val clampedIdx = activeSearchIdx.coerceIn(0, state.searchMatches.lastIndex)
                    val displayTotal =
                        state.searchExactTotal?.toString()
                            ?: "${state.searchMatches.size}${if (state.searchHasMore) "+" else ""}"
                    QuietGlassSurface(
                        chrome = chrome,
                        shape = CircleShape,
                        color = chrome.surface.copy(alpha = 0.96f),
                        contentColor = chrome.ink,
                        tonalElevation = 0.dp,
                        shadowElevation = 6.dp,
                        useThemeAppearance = true,
                        modifier =
                            Modifier
                                .imePadding()
                                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                                .padding(end = 16.dp, bottom = 16.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                        ) {
                            Text(
                                text = "${clampedIdx + 1}/$displayTotal",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = chrome.inkMuted,
                                maxLines = 1,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                            Box(
                                modifier =
                                    Modifier
                                        .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                                        .clip(CircleShape)
                                        .clickable { stepSearch(-1) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Lucide.ChevronUp,
                                    contentDescription = stringResource(UiR.string.reader_search_prev),
                                    tint = chrome.ink,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                                        .clip(CircleShape)
                                        .clickable { stepSearch(1) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Lucide.ChevronDown,
                                    contentDescription = stringResource(UiR.string.reader_search_next),
                                    tint = chrome.ink,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isAutoScrolling && hasReadableContent && !state.focusModeEnabled,
                enter = slideInVertically(animationSpec = tween(220)) { it } + fadeIn(animationSpec = tween(180)),
                exit = slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(animationSpec = tween(150)),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .graphicsLayer {
                            translationY = -animatedFloatingPillLiftPx
                            alpha = hudGhostAlpha
                        },
            ) {
                ReaderAutoScrollControlPill(
                    chrome = chrome,
                    isPaused = isAutoScrollPaused,
                    isContinuousMode = isContinuousAutoScroll,
                    speedDpPerSec = state.settings.sanitizedAutoScrollSpeedDpPerSec,
                    pageIntervalSec = state.settings.sanitizedAutoScrollPageIntervalSec,
                    extraBottomPadding = if (showFloatingReturnPill || showSearchNavPill) 56.dp else 0.dp,
                    onTogglePause = { isAutoScrollPaused = !isAutoScrollPaused },
                    onStepDown = {
                        if (isContinuousAutoScroll) {
                            callbacks.onUpdateSettings { current ->
                                val next =
                                    (current.sanitizedAutoScrollSpeedDpPerSec - AUTO_SCROLL_SPEED_STEP_DP)
                                        .coerceIn(
                                            ReaderSettings.MIN_AUTO_SCROLL_SPEED_DP_PER_SEC,
                                            ReaderSettings.MAX_AUTO_SCROLL_SPEED_DP_PER_SEC,
                                        )
                                current.copy(autoScrollSpeedDpPerSec = next)
                            }
                        } else {
                            callbacks.onUpdateSettings { current ->
                                val next =
                                    (current.sanitizedAutoScrollPageIntervalSec - AUTO_SCROLL_INTERVAL_STEP_SEC)
                                        .coerceIn(
                                            ReaderSettings.MIN_AUTO_SCROLL_PAGE_INTERVAL_SEC,
                                            ReaderSettings.MAX_AUTO_SCROLL_PAGE_INTERVAL_SEC,
                                        )
                                current.copy(autoScrollPageIntervalSec = next)
                            }
                        }
                    },
                    onStepUp = {
                        if (isContinuousAutoScroll) {
                            callbacks.onUpdateSettings { current ->
                                val next =
                                    (current.sanitizedAutoScrollSpeedDpPerSec + AUTO_SCROLL_SPEED_STEP_DP)
                                        .coerceIn(
                                            ReaderSettings.MIN_AUTO_SCROLL_SPEED_DP_PER_SEC,
                                            ReaderSettings.MAX_AUTO_SCROLL_SPEED_DP_PER_SEC,
                                        )
                                current.copy(autoScrollSpeedDpPerSec = next)
                            }
                        } else {
                            callbacks.onUpdateSettings { current ->
                                val next =
                                    (current.sanitizedAutoScrollPageIntervalSec + AUTO_SCROLL_INTERVAL_STEP_SEC)
                                        .coerceIn(
                                            ReaderSettings.MIN_AUTO_SCROLL_PAGE_INTERVAL_SEC,
                                            ReaderSettings.MAX_AUTO_SCROLL_PAGE_INTERVAL_SEC,
                                        )
                                current.copy(autoScrollPageIntervalSec = next)
                            }
                        }
                    },
                    onStop = {
                        isAutoScrolling = false
                        isAutoScrollPaused = false
                    },
                )
            }

            // Floating Popover Panel when a tool is launched from Top Bar or ⋯ Menu (e.g. when bottom tab bar is hidden)
            val popoverTab = activePopover
            if (popoverTab != null && hasReadableContent) {
                val popoverTitle =
                    when (popoverTab) {
                        ReaderDrawerTab.CHAPTERS -> stringResource(UiR.string.reader_nav_contents)
                        ReaderDrawerTab.STYLE -> stringResource(UiR.string.reader_nav_appearance)
                        ReaderDrawerTab.LIGHTING -> stringResource(UiR.string.reader_control_lighting)
                        ReaderDrawerTab.VOICE -> stringResource(UiR.string.read_aloud)
                    }
                val isVoicePopover = popoverTab == ReaderDrawerTab.VOICE
                val popoverGlassEnabled = if (isVoicePopover) ttsGlassEnabled else readerGlassEnabled
                val popoverLiquidGlass = if (isVoicePopover) ttsLiquidGlass else readerLiquidGlass
                val popoverChrome = if (isVoicePopover) ttsPlayerChrome else chrome
                CompositionLocalProvider(
                    LocalQuietGlassEnabled provides popoverGlassEnabled,
                    LocalQuietGlassLiquid provides popoverLiquidGlass,
                ) {
                    ReaderPopoverPanel(
                        title = popoverTitle,
                        chrome = popoverChrome,
                        surfaceAlpha = if (isVoicePopover) ttsSurfaceAlpha else null,
                        blurRadius = if (isVoicePopover) ttsBlurRadius else 22.dp,
                        surfaceAlphaMultiplier = hudGhostAlpha,
                        chromeAlpha = hudGhostAlpha,
                        liquidGlass = popoverLiquidGlass,
                        backdropDimAlpha = if (isVoicePopover) ttsBackdropDimAlpha else 0f,
                        cornerRadius =
                            when {
                                isVoicePopover && ttsLiquidGlass -> ttsLiquidCornerRadius
                                !isVoicePopover && readerLiquidGlass -> state.settings.sanitizedOverlayLiquidCornerRadiusDp.dp
                                else -> 22.dp
                            },
                        shadowElevation = if (isVoicePopover) (ttsShadow * 22f).dp else 18.dp,
                        sheenStrength = if (isVoicePopover) ttsDepth * 1.4f else 1f,
                        maxHeight = (screenHeight * POPOVER_MAX_HEIGHT_RATIO).coerceAtLeast(320.dp),
                        onDismiss = { activePopover = null },
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        val chrome = popoverChrome.adaptedForQuietGlass()
                        when (popoverTab) {
                            ReaderDrawerTab.CHAPTERS -> {
                                QuietChaptersDrawerPanel(
                                    tocItems = state.tocItems,
                                    bookmarks = state.bookmarks,
                                    currentLocator = state.currentLocator,
                                    currentProgression = state.currentProgression,
                                    activeChapterTitle =
                                        state.currentLocator?.title?.takeIf { it.isNotBlank() }
                                            ?: stringResource(UiR.string.reader_reading_progress),
                                    isExpanded = true,
                                    chrome = chrome,
                                    onSelectToc = ::selectTocItem,
                                    canDetectChapters = isPlainTextBook,
                                    showFixChaptersBanner = state.showChaptersFixBanner,
                                    onDetectChapters = {
                                        activePopover = null
                                        drawerDetent = DrawerDetent.COLLAPSED
                                        callbacks.onSetHeadingRulesVisible(true)
                                    },
                                    onConfirmChapters = callbacks.onConfirmChapters,
                                    txtTocHealthReport = state.txtTocHealthReport,
                                    isScanningMissingChapters = state.isScanningMissingChapters,
                                    isTxtBackgroundIndexing = state.isTxtBackgroundIndexing,
                                    onCheckTxtTocHealth = callbacks.onCheckTxtTocHealth,
                                    onDismissTxtTocHealthReport = callbacks.onDismissTxtTocHealthReport,
                                    onFindMissingTxtChaptersWithAi = callbacks.onFindMissingTxtChaptersWithAi,
                                    onRenameTxtHeading = callbacks.onRenameTxtHeading,
                                    onMergeTxtHeadingWithPrevious = callbacks.onMergeTxtHeadingWithPrevious,
                                    onDeleteTxtHeading = callbacks.onDeleteTxtHeading,
                                    onSelectBookmark = ::selectBookmarkItem,
                                    onEditBookmark = { bm ->
                                        val line =
                                            LocatorCodec
                                                .decode(bm.locatorJson)
                                                ?.href
                                                ?.takeIf { it.startsWith("line:") }
                                                ?.removePrefix("line:")
                                                ?.toIntOrNull()
                                                ?: 0
                                        pendingNoteLocator = null
                                        noteDraft =
                                            NoteEditorDraft(
                                                selectedText = bm.excerpt,
                                                lineIndex = line,
                                                initialKind = BookmarkAnnotationCodec.kindOf(bm),
                                                initialNote = BookmarkAnnotationCodec.noteOf(bm),
                                                editingBookmark = bm,
                                            )
                                    },
                                    onDeleteBookmark = callbacks.onDeleteBookmark,
                                    modifier = Modifier.fillMaxWidth().height((screenHeight * 0.52f).coerceIn(260.dp, 460.dp)),
                                )
                            }
                            ReaderDrawerTab.STYLE -> {
                                ReaderStyleDrawerContent(
                                    settings = effectiveSettings,
                                    chrome = chrome,
                                    isFixedLayout = state.isFixedLayout || state.book?.format == BookFormat.PDF || isComicBook,
                                    isComicBook = isComicBook,
                                    sampleText = state.samplePreviewText,
                                    isAutoScrolling = isAutoScrolling,
                                    onToggleAutoScroll = ::toggleAutoScroll,
                                    keepScreenOnRemainingSeconds = state.keepScreenOnRemainingSeconds,
                                    onExtendKeepScreenOn = callbacks.onExtendKeepScreenOn,
                                    onSetKeepScreenOnMinutes = callbacks.onSetKeepScreenOnMinutes,
                                    onCancelKeepScreenOn = callbacks.onCancelKeepScreenOn,
                                    onUpdateSettings = callbacks.onUpdateSettings,
                                    onPickCustomFont = callbacks.onPickCustomFont,
                                    bookId = effectiveBookId.takeIf { it.isNotBlank() },
                                    bookFormat = state.book?.format,
                                    hasBookThemeOverride = hasBookThemeOverride,
                                    onOpenThemeStudio = { targetBookId ->
                                        activePopover = null
                                        callbacks.onOpenThemeStudio(targetBookId)
                                    },
                                    onOpenGestureStudio = {
                                        activePopover = null
                                        callbacks.onOpenGestureStudio()
                                    },
                                    onOpenCustomizeControls = {
                                        activePopover = null
                                        showCustomizeControls = true
                                    },
                                    onActiveTabChanged = { styleDrawerTabIndex = it },
                                    onGestureSectionVisibleChanged = { isGestureSectionVisible = it },
                                    onLayoutDragChange = handleLayoutDragChange,
                                    activeLayoutDragMetric = activeLayoutDrag?.metric,
                                    hudGhostAlpha = hudGhostAlpha,
                                    modifier = Modifier.fillMaxWidth().height((screenHeight * 0.56f).coerceIn(300.dp, 520.dp)),
                                )
                            }
                            ReaderDrawerTab.LIGHTING -> {
                                QuietLightingPanel(
                                    settings = state.settings,
                                    chrome = chrome,
                                    onUpdateSettings = callbacks.onUpdateSettings,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            ReaderDrawerTab.VOICE -> {
                                Box(modifier = Modifier.fillMaxWidth().height((screenHeight * 0.54f).coerceIn(280.dp, 500.dp))) {
                                    voiceDrawerContent?.invoke(chrome)
                                }
                            }
                        }
                    }
                }
            }

            // Floating vertical lighting capsules on the left edge when controls are visible.
            if (state.settings.showFloatingLightingControl &&
                effectiveShowHud &&
                hasReadableContent &&
                !state.focusModeEnabled &&
                !searchExpanded
            ) {
                val lightingBottomObstructionPx =
                    FloatingLightingPlacement.resolveBottomObstructionPx(
                        drawerHeightPx = bottomDrawerHeightPx,
                        miniPlayerVisible = showMiniPlayerBar,
                        miniPlayerHeightPx = miniPlayerHeightPx,
                        miniPlayerLiftPx = animatedMiniLiftPx,
                    )
                FloatingLightingControl(
                    settings = state.settings,
                    chrome = chrome,
                    expanded = floatingLightExpanded,
                    onExpandedChange = { floatingLightExpanded = it },
                    onUpdateSettings = callbacks.onUpdateSettings,
                    topObstructionPx = topOverlayHeightPx,
                    bottomObstructionPx = lightingBottomObstructionPx,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = hudGhostAlpha },
                )
            }

            if (showCustomizeControls) {
                CustomizeReaderControlsDialog(
                    settings = state.settings,
                    chrome = chrome,
                    isTextBook = isPlainTextBook,
                    onUpdateSettings = callbacks.onUpdateSettings,
                    onDismiss = { showCustomizeControls = false },
                    onOpenGestureStudio = {
                        showCustomizeControls = false
                        callbacks.onOpenGestureStudio()
                    },
                )
            }

            if (showTextToolsSheet) {
                TextToolsSheet(
                    settings = state.settings,
                    bookId = book?.id?.value,
                    isTextBook = isPlainTextBook,
                    chrome = chrome,
                    onUpdateSettings = callbacks.onUpdateSettings,
                    onOpenHeadingRules = { callbacks.onSetHeadingRulesVisible(true) },
                    onDismiss = { showTextToolsSheet = false },
                    onOpenTxtSettings = callbacks.onOpenTxtSettings,
                    detectedCharsetName = state.detectedTextCharset,
                    encodingCandidates = state.txtEncodingCandidates,
                    onLoadEncodingCandidates = callbacks.onLoadTxtEncodingCandidates,
                    onSelectCharsetOverride = callbacks.onApplyTxtCharsetOverride,
                    initialNewRulePattern = pendingReplacePhrase,
                    onConsumeInitialNewRulePattern = { pendingReplacePhrase = null },
                )
            }

            if (state.showHeadingRulesSheet && isPlainTextBook && headingRuleConfig != null) {
                HeadingRulesSheet(
                    rawText = state.rawText,
                    format = book.format,
                    fallbackFileName = book.title,
                    currentTitle = book.effectiveTitle,
                    aiTitleSuggestion = state.aiTitleSuggestion,
                    initialConfig = headingRuleConfig,
                    hasManualTitleOverride = !book.titleOverride.isNullOrBlank(),
                    llmResult = state.llmSuggestionResult,
                    onApplyConfig = callbacks.onApplyHeadingConfig,
                    onApplySuggestedTitle = callbacks.onApplySuggestedTitle,
                    onUndo = callbacks.onUndoHeadingConfig,
                    onRunLocalLlm = callbacks.onRunLocalLlm,
                    onDismiss = { callbacks.onSetHeadingRulesVisible(false) },
                    chrome = chrome,
                    aiAvailability = state.aiAvailability,
                    aiPatternStatus = state.aiPatternStatus,
                    onRunAiPattern = callbacks.onRunAiPattern,
                    onOpenLocalAiSettings = {
                        callbacks.onSetHeadingRulesVisible(false)
                        callbacks.onOpenLocalAiSettings()
                    },
                )
            }

            if (state.showNoChaptersPrompt && isPlainTextBook && !state.isLoading && !state.showHeadingRulesSheet) {
                QuietAlertDialog(
                    onDismissRequest = callbacks.onDismissNoChaptersPrompt,
                    chrome = chrome,
                    title = {
                        Text(
                            text = stringResource(UiR.string.reader_no_chapters_prompt_title),
                            color = chrome.ink,
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(UiR.string.reader_no_chapters_prompt_body),
                            color = chrome.inkMuted,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = callbacks.onDetectChaptersFromPrompt) {
                            Text(
                                text = stringResource(UiR.string.reader_detect_chapters),
                                color = chrome.accent,
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = callbacks.onDismissNoChaptersPrompt) {
                            Text(
                                text = stringResource(UiR.string.reader_no_chapters_not_now),
                                color = chrome.inkMuted,
                            )
                        }
                    },
                )
            }

            if (state.showCollectionsDialog && state.book != null) {
                QuickCollectionsDialog(
                    currentIds = state.book.collectionIds,
                    collections = state.collections,
                    onDismiss = { callbacks.onSetCollectionsVisible(false) },
                    onSave = callbacks.onSaveCollections,
                )
            }

            val activeNoteDraft = noteDraft
            if (activeNoteDraft != null) {
                NoteEditorBottomSheet(
                    draft = activeNoteDraft,
                    chrome = chrome,
                    onDismiss = {
                        noteDraft = null
                        pendingNoteLocator = null
                    },
                    onSave = { kind, noteText ->
                        val existing = activeNoteDraft.editingBookmark
                        val readiumLocator = pendingNoteLocator
                        if (existing != null) {
                            callbacks.onUpdateAnnotation(existing, kind, noteText)
                        } else if (readiumLocator != null) {
                            callbacks.onAddReadiumAnnotation(
                                kind,
                                readiumLocator,
                                activeNoteDraft.selectedText,
                                noteText,
                            )
                        } else {
                            callbacks.onAddTextAnnotation(
                                kind,
                                activeNoteDraft.lineIndex,
                                activeNoteDraft.selectedText,
                                noteText,
                            )
                        }
                        noteDraft = null
                        pendingNoteLocator = null
                    },
                    onDelete =
                        activeNoteDraft.editingBookmark?.let { existing ->
                            {
                                callbacks.onDeleteBookmark(existing.id)
                                noteDraft = null
                                pendingNoteLocator = null
                            }
                        },
                )
            }

            state.lookupText?.let { initial ->
                TextLookupDialog(
                    initialText = initial,
                    onDismiss = callbacks.onDismissLookup,
                    aiAvailability = state.aiAvailability,
                    onTranslateWithLocalAi = callbacks.onTranslateWithLocalAi,
                    onOpenLocalAiSettings = {
                        callbacks.onDismissLookup()
                        callbacks.onOpenLocalAiSettings()
                    },
                    pinnedExternalAppIds = state.settings.pinnedExternalDictionaryAppIds,
                    externalAppsConfigured = state.settings.externalDictionaryAppsConfigured,
                    externalAppPlacements = state.settings.externalDictionaryAppPlacements,
                    preferredDefinitionLanguage = state.settings.preferredDefinitionLanguage,
                    dictionaryPackLanguages = state.settings.dictionaryPackLanguages,
                    onSetDictionaryPackLanguage = { packId, langCode ->
                        callbacks.onUpdateSettings { cur ->
                            val updated = cur.dictionaryPackLanguages.toMutableMap()
                            if (langCode.isBlank()) {
                                updated.remove(packId)
                            } else {
                                updated[packId] = langCode
                            }
                            cur.copy(dictionaryPackLanguages = updated)
                        }
                    },
                    sourceLanguage =
                        openedPublication
                            ?.publication
                            ?.metadata
                            ?.languages
                            ?.firstOrNull(),
                    onOpenDictionarySettings = {
                        callbacks.onDismissLookup()
                        callbacks.onOpenDictionarySettings()
                    },
                )
            }

            state.zoomedImageUrl?.let { path ->
                ZoomableImageDialog(
                    imagePath = path,
                    onDismiss = callbacks.onDismissZoomImage,
                )
            }

            if (showConvertUtf8Dialog && state.book != null && state.detectedTextCharset != null) {
                ConvertToUtf8Dialog(
                    bookTitle = state.book.effectiveTitle,
                    sourceCharsetName = state.detectedTextCharset,
                    isConverting = state.isConvertingToUtf8,
                    onDismiss = { showConvertUtf8Dialog = false },
                    onShowWhy = { showWhyUtf8Dialog = true },
                    onConfirmConvert = {
                        showConvertUtf8Dialog = false
                        callbacks.onConvertToUtf8()
                    },
                    chrome = chrome,
                )
            }

            if (showWhyUtf8Dialog) {
                WhyConvertUtf8Dialog(
                    onDismiss = { showWhyUtf8Dialog = false },
                    onConvertNow =
                        if (state.needsUtf8Conversion) {
                            {
                                showWhyUtf8Dialog = false
                                showConvertUtf8Dialog = false
                                callbacks.onConvertToUtf8()
                            }
                        } else {
                            null
                        },
                    chrome = chrome,
                )
            }

            val unhandledCompatFlags = state.unsupportedLayoutFlags and dismissedCompatFlags.inv()
            AnimatedVisibility(
                visible =
                    state.isUsingNativeIrEngine &&
                        hasReadableContent &&
                        unhandledCompatFlags != 0 &&
                        !effectiveShowHud &&
                        !isModalSheetOrDialogOpen,
                enter = fadeIn(animationSpec = tween(160)),
                exit = fadeOut(animationSpec = tween(140)),
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 46.dp),
            ) {
                com.linleon.reader.core.ui.components.QuietSurface(
                    role = com.linleon.reader.core.ui.components.QuietMaterialRole.CHROME_BAR,
                    chrome = chrome,
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.reader_compat_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        TextButton(
                            onClick = { showCompatDetailsDialog = true },
                            contentPadding =
                                androidx.compose.foundation.layout
                                    .PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.reader_compat_details),
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.inkMuted,
                            )
                        }
                        TextButton(
                            onClick = {
                                dismissedCompatFlags = state.unsupportedLayoutFlags
                                callbacks.onSwitchRenderEngineMode(BookRenderEngineMode.COMPATIBILITY_WEBVIEW)
                            },
                            contentPadding =
                                androidx.compose.foundation.layout
                                    .PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.reader_compat_switch),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.accent,
                            )
                        }
                        IconButton(
                            onClick = { dismissedCompatFlags = state.unsupportedLayoutFlags },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Lucide.X,
                                contentDescription = stringResource(UiR.string.action_close),
                                tint = chrome.inkMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }

            if (showCompatDetailsDialog) {
                val flags = state.unsupportedLayoutFlags
                val flagLabels =
                    buildList {
                        if ((flags and com.linleon.reader.model.IrUnsupportedLayoutFlags.POSITION_ABSOLUTE_OR_FIXED) != 0) {
                            add(stringResource(UiR.string.reader_compat_flag_position))
                        }
                        if ((flags and com.linleon.reader.model.IrUnsupportedLayoutFlags.COMPLEX_FLOAT) != 0) {
                            add(stringResource(UiR.string.reader_compat_flag_float))
                        }
                        if ((flags and com.linleon.reader.model.IrUnsupportedLayoutFlags.GRID_OR_FLEX) != 0) {
                            add(stringResource(UiR.string.reader_compat_flag_grid_flex))
                        }
                        if ((flags and com.linleon.reader.model.IrUnsupportedLayoutFlags.MULTI_COLUMN) != 0) {
                            add(stringResource(UiR.string.reader_compat_flag_multicol))
                        }
                        if ((flags and com.linleon.reader.model.IrUnsupportedLayoutFlags.TRANSFORM) != 0) {
                            add(stringResource(UiR.string.reader_compat_flag_transform))
                        }
                        if ((flags and com.linleon.reader.model.IrUnsupportedLayoutFlags.REMOTE_STYLESHEET) != 0) {
                            add(stringResource(UiR.string.reader_compat_flag_remote_css))
                        }
                    }
                com.linleon.reader.core.ui.components.QuietModalDialog(
                    onDismissRequest = { showCompatDetailsDialog = false },
                    chrome = chrome,
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(20.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.reader_compat_details_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                stringResource(
                                    UiR.string.reader_compat_details_body,
                                    flagLabels.joinToString("\n") { "• $it" },
                                ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.inkMuted,
                        )
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextButton(onClick = { showCompatDetailsDialog = false }) {
                                Text(stringResource(UiR.string.action_close), color = chrome.inkMuted)
                            }
                            TextButton(
                                onClick = {
                                    showCompatDetailsDialog = false
                                    dismissedCompatFlags = state.unsupportedLayoutFlags
                                    callbacks.onSwitchRenderEngineMode(BookRenderEngineMode.COMPATIBILITY_WEBVIEW)
                                },
                            ) {
                                Text(
                                    stringResource(UiR.string.reader_compat_switch),
                                    color = chrome.accent,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isGhostingLayout && hasReadableContent,
                enter = fadeIn(animationSpec = tween(150)),
                exit = fadeOut(animationSpec = tween(180)),
                modifier = Modifier.fillMaxSize(),
            ) {
                lastLayoutDrag?.let { drag ->
                    ReaderLayoutLiveGuides(
                        activeDrag = drag,
                        settings = state.settings,
                        chrome = chrome,
                        liveGeometry = if (isNativeTextRender) liveGuideGeometry else null,
                    )
                }
            }

            if (state.settings.developerOptionsEnabled) {
                if (gazeConfig.enabled && hasReadableContent && !showGazeCalibration && !isModalSheetOrDialogOpen) {
                    GazeReadingOverlay(
                        chrome = chrome,
                        config = gazeConfig,
                        stepOutput = gazeStepOutput,
                        fps = gazeLatestSample.fps,
                        sessionState = gazeSessionState,
                        matchDecision = gazeMatchDecision,
                        anchorLineYFraction = gazeAnchorLineYFraction,
                        anchorLineAlpha = gazeAnchorLineAlpha.value,
                        onResumeFromSleep = { requestGazeAction("resume") },
                        onOpenGazeControls = { showGazeSheet = true },
                    )
                }
                if (showGazeCalibration) {
                    if (gazeConfig.useStationaryCalibration) {
                        StationaryGazeCalibrationOverlay(
                            chrome = chrome,
                            latestSample = gazeLatestSample,
                            triggerThresholdY = gazeConfig.triggerThresholdY,
                            targetProfileId = gazeCalTargetProfileId,
                            targetProfileLabel = gazeCalTargetLabel.ifBlank { defaultGazePositionName },
                            targetCreatedAtEpochMs = gazeCalTargetCreatedAt,
                            errorMessage = gazeSetupError ?: gazeEngineError,
                            onCalibrated = { profile ->
                                val shouldLock = state.gazeProfileState.policy != GazeProfileSelectionPolicy.AUTO
                                callbacks.onSaveGazeProfile(profile, shouldLock)
                                gazeCalibration =
                                    GazeCalibration(
                                        slope = profile.model.slope,
                                        intercept = profile.model.intercept,
                                        rSquared = profile.model.rSquared,
                                        sampleCount = profile.model.sampleCount,
                                    )
                                showGazeCalibration = false
                                gazeConfig = gazeConfig.copy(enabled = true)
                                gazeSessionState = GazeSessionState.TRACKING
                                gazeStateMachine.onProfileSwitchedOrTakeover()
                                gazeMatcher.reset()
                                if (state.showOverlay) callbacks.onToggleOverlay()
                            },
                            onCancel = {
                                showGazeCalibration = false
                                if (activeGazeModel == null) {
                                    gazeConfig = gazeConfig.copy(enabled = false)
                                    gazeSessionState = GazeSessionState.OFF
                                } else {
                                    gazeSessionState =
                                        if (gazeConfig.enabled) GazeSessionState.TRACKING else GazeSessionState.OFF
                                }
                            },
                        )
                    } else {
                        GazeCalibrationOverlay(
                            chrome = chrome,
                            latestSample = gazeLatestSample,
                            errorMessage = gazeSetupError ?: gazeEngineError,
                            onCalibrated = { cal ->
                                gazeCalibration = cal
                                showGazeCalibration = false
                                gazeConfig = gazeConfig.copy(enabled = true)
                                gazeSessionState = GazeSessionState.TRACKING
                                gazeStateMachine.reset(gazeEngine.currentSessionGeneration)
                                if (state.showOverlay) callbacks.onToggleOverlay()
                            },
                            onCancel = {
                                showGazeCalibration = false
                                if (activeGazeModel == null) {
                                    gazeConfig = gazeConfig.copy(enabled = false)
                                    gazeSessionState = GazeSessionState.OFF
                                } else {
                                    gazeSessionState =
                                        if (gazeConfig.enabled) GazeSessionState.TRACKING else GazeSessionState.OFF
                                }
                            },
                        )
                    }
                }
                if (showGazeSheet) {
                    GazeControlSheet(
                        chrome = chrome,
                        config = gazeConfig,
                        calibration = activeGazeCalibrationSummary,
                        sessionState = gazeSessionState,
                        profileState = state.gazeProfileState,
                        activeProfileId = activeSavedGazeProfile?.id,
                        isDownloadingModel = isDownloadingGazeModel,
                        downloadProgress = gazeDownloadProgress,
                        errorMessage = gazeSetupError ?: gazeEngineError,
                        onToggleEnabled = { enable ->
                            if (enable) {
                                requestGazeAction("enable")
                            } else {
                                gazeConfig = gazeConfig.copy(enabled = false)
                                gazeSessionState = GazeSessionState.OFF
                                gazeEngine.stop()
                                gazeStateMachine.reset()
                                gazeMatcher.reset()
                                gazeMatchDecision = null
                            }
                        },
                        onResumeFromSleep = { requestGazeAction("resume") },
                        onUpdateConfig = { updated ->
                            gazeConfig = updated
                            gazeStateMachine.reset(gazeEngine.currentSessionGeneration)
                        },
                        onStartCalibration = {
                            val existing = activeSavedGazeProfile
                            gazeCalTargetProfileId = existing?.id
                            gazeCalTargetLabel = existing?.label ?: defaultGazePositionName
                            gazeCalTargetCreatedAt = existing?.createdAtEpochMs
                            requestGazeAction("calibrate")
                        },
                        onAddPosition = { label ->
                            gazeCalTargetProfileId = null
                            gazeCalTargetLabel = label
                            gazeCalTargetCreatedAt = null
                            requestGazeAction("calibrate")
                        },
                        onSelectProfile = { profileId ->
                            callbacks.onSetGazeProfilePolicy(GazeProfileSelectionPolicy.LOCKED, profileId)
                            gazeConfig = gazeConfig.copy(autoMatchProfiles = false)
                            gazeStateMachine.onProfileSwitchedOrTakeover()
                            gazeMatcher.reset()
                            gazeMatchDecision = null
                        },
                        onRenameProfile = callbacks.onRenameGazeProfile,
                        onRecalibrateProfile = { profile ->
                            gazeCalTargetProfileId = profile.id
                            gazeCalTargetLabel = profile.label
                            gazeCalTargetCreatedAt = profile.createdAtEpochMs
                            requestGazeAction("calibrate")
                        },
                        onDeleteProfile = { profileId ->
                            callbacks.onDeleteGazeProfile(profileId)
                            gazeStateMachine.onProfileSwitchedOrTakeover()
                            gazeMatcher.reset()
                            gazeMatchDecision = null
                            if (state.gazeProfileState.profiles.size <= 1) {
                                gazeCalibration = null
                                gazeSessionState = GazeSessionState.PAUSED
                            }
                        },
                        onToggleAutoMatch = { enabled ->
                            gazeConfig = gazeConfig.copy(autoMatchProfiles = enabled)
                            if (enabled) {
                                callbacks.onSetGazeProfilePolicy(GazeProfileSelectionPolicy.AUTO, null)
                            } else {
                                val fallbackId =
                                    activeSavedGazeProfile?.id ?: state.gazeProfileState.profiles
                                        .firstOrNull()
                                        ?.id
                                callbacks.onSetGazeProfilePolicy(GazeProfileSelectionPolicy.LOCKED, fallbackId)
                            }
                            gazeStateMachine.onProfileSwitchedOrTakeover()
                            gazeMatcher.reset()
                            gazeMatchDecision = null
                        },
                        onDismiss = { showGazeSheet = false },
                    )
                }
            }

            QuietSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
            )
        }
    }
}

@Composable
private fun SearchOptionPill(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) chrome.accentSoft else chrome.groupBg)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) chrome.accent else chrome.inkMuted,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuietReaderTopOverlayBar(
    title: String,
    chrome: QuietChromeTokens,
    isBookmarked: Boolean,
    isAutoScrolling: Boolean = false,
    developerOptionsEnabled: Boolean = false,
    isGazeScrollEnabled: Boolean = false,
    onOpenGazeControls: () -> Unit = {},
    isDarkPaper: Boolean,
    hasRemoteSource: Boolean,
    topControls: List<ReaderControlItem>,
    overflowControls: List<ReaderControlItem>,
    showOverflowMenu: Boolean,
    onShowOverflowChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onTriggerTopControl: (ReaderControlItem) -> Unit,
    onTriggerOverflowControl: (ReaderControlItem) -> Unit,
    onFlipDayNight: () -> Unit,
    extraDimExpanded: Boolean = false,
    extraDimEnabled: Boolean = false,
    extraDimLevel: Float = ReaderSettings.DEFAULT_EXTRA_DIM_LEVEL,
    onOpenExtraDim: () -> Unit = {},
    onExtraDimChange: (Boolean, Float) -> Unit = { _, _ -> },
    onCloseExtraDim: () -> Unit = {},
    onOpenCustomizeControls: () -> Unit,
    textToolsActiveCount: Int = 0,
    onOpenTextTools: () -> Unit = {},
    onRedownload: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNotes: () -> Unit = {},
    onOpenBookDetail: () -> Unit = {},
    needsUtf8Conversion: Boolean = false,
    detectedTextCharset: String? = null,
    onRequestConvertUtf8: () -> Unit = {},
    onRequestWhyUtf8: () -> Unit = {},
    searchExpanded: Boolean = false,
    searchQuery: String = "",
    searchMatches: List<TextSearchMatch> = emptyList(),
    isSearching: Boolean = false,
    searchHasMore: Boolean = false,
    searchExactTotal: Int? = null,
    searchIsLoadingMore: Boolean = false,
    searchRegexEnabled: Boolean = false,
    searchCaseSensitive: Boolean = false,
    searchWholeWord: Boolean = false,
    searchScopeMask: Int = IrSearchScope.ALL_TEXT,
    searchErrorMessage: String? = null,
    activeSearchIdx: Int = 0,
    onSearchQueryChange: (String) -> Unit = {},
    onToggleSearchRegex: () -> Unit = {},
    onToggleSearchCaseSensitive: () -> Unit = {},
    onToggleSearchWholeWord: () -> Unit = {},
    onSetSearchScopeMask: (Int) -> Unit = {},
    onLoadMoreSearchResults: () -> Unit = {},
    onCloseSearch: () -> Unit = {},
    onStepSearch: (Int) -> Unit = {},
    onSelectSearchMatch: (Int, TextSearchMatch) -> Unit = { _, _ -> },
    onLookupSearchQuery: () -> Unit = {},
    canSwitchRenderEngine: Boolean = false,
    supportsWebViewEngine: Boolean = true,
    rustRenderAvailable: Boolean = false,
    activeRenderEngineMode: BookRenderEngineMode = BookRenderEngineMode.AUTO,
    isUsingNativeIrEngine: Boolean = false,
    irNativeMathEnabled: Boolean = true,
    onSwitchRenderEngineMode: (BookRenderEngineMode) -> Unit = {},
    onToggleIrNativeMath: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val topInsets =
        WindowInsets.statusBarsIgnoringVisibility
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    val useLiquidTopPills = LocalQuietGlassEnabled.current && LocalQuietGlassLiquid.current
    val useThemePillAppearance = !LocalQuietGlassConfig.current.shouldNavBarUseAdaptiveAppearance()
    val outerChrome = chrome

    val expandedBarContent: @Composable (QuietChromeTokens) -> Unit = { barChrome ->
        val chrome = barChrome
        if (extraDimExpanded) {
            ExtraDimTopBarControl(
                enabled = extraDimEnabled,
                level = extraDimLevel,
                chrome = chrome,
                onExtraDimChange = onExtraDimChange,
                onClose = onCloseExtraDim,
            )
        } else if (searchExpanded) {
            val focusRequester = remember { FocusRequester() }
            val keyboardController = LocalSoftwareKeyboardController.current
            var showSearchOptions by rememberSaveable { mutableStateOf(false) }
            val hasActiveSearchOptions =
                searchRegexEnabled ||
                    searchCaseSensitive ||
                    searchWholeWord ||
                    searchScopeMask != IrSearchScope.ALL_TEXT
            LaunchedEffect(Unit) {
                runCatching { focusRequester.requestFocus() }
                keyboardController?.show()
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onCloseSearch) {
                        Icon(
                            Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.search_back_cd),
                            tint = chrome.ink,
                        )
                    }
                    Box(
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(UiR.string.reader_search_placeholder),
                                style = MaterialTheme.typography.bodyLarge,
                                color = chrome.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = chrome.ink),
                            cursorBrush = SolidColor(chrome.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions =
                                KeyboardActions(
                                    onSearch = {
                                        if (searchMatches.isNotEmpty()) {
                                            val targetIdx = activeSearchIdx.coerceIn(0, searchMatches.lastIndex)
                                            onSelectSearchMatch(targetIdx, searchMatches[targetIdx])
                                        }
                                        keyboardController?.hide()
                                    },
                                ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        )
                    }
                    if (searchMatches.isNotEmpty()) {
                        val clampedIdx = activeSearchIdx.coerceIn(0, searchMatches.lastIndex)
                        val displayTotal =
                            searchExactTotal?.toString()
                                ?: "${searchMatches.size}${if (searchHasMore) "+" else ""}"
                        Text(
                            text = "${clampedIdx + 1}/$displayTotal",
                            style = MaterialTheme.typography.labelSmall,
                            color = chrome.inkMuted,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        IconButton(onClick = { onStepSearch(-1) }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Lucide.ChevronUp,
                                contentDescription = stringResource(UiR.string.reader_search_prev),
                                tint = chrome.ink,
                            )
                        }
                        IconButton(onClick = { onStepSearch(1) }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Lucide.ChevronDown,
                                contentDescription = stringResource(UiR.string.reader_search_next),
                                tint = chrome.ink,
                            )
                        }
                    }
                    if (isUsingNativeIrEngine) {
                        IconButton(
                            onClick = { showSearchOptions = !showSearchOptions },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Lucide.SlidersHorizontal,
                                contentDescription = stringResource(UiR.string.reader_search_options_cd),
                                tint = if (showSearchOptions || hasActiveSearchOptions) chrome.accent else chrome.inkMuted,
                            )
                        }
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                Lucide.X,
                                contentDescription = stringResource(UiR.string.search_clear_all),
                                tint = chrome.inkMuted,
                            )
                        }
                    }
                }
                AnimatedVisibility(visible = isUsingNativeIrEngine && showSearchOptions) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SearchOptionPill(
                            label = stringResource(UiR.string.reader_search_opt_regex),
                            selected = searchRegexEnabled,
                            chrome = chrome,
                            onClick = onToggleSearchRegex,
                        )
                        SearchOptionPill(
                            label = stringResource(UiR.string.reader_search_opt_case),
                            selected = searchCaseSensitive,
                            chrome = chrome,
                            onClick = onToggleSearchCaseSensitive,
                        )
                        SearchOptionPill(
                            label = stringResource(UiR.string.reader_search_opt_whole_word),
                            selected = searchWholeWord,
                            chrome = chrome,
                            onClick = onToggleSearchWholeWord,
                        )
                        SearchOptionPill(
                            label = stringResource(UiR.string.reader_search_scope_all_text),
                            selected = searchScopeMask == IrSearchScope.ALL_TEXT,
                            chrome = chrome,
                            onClick = { onSetSearchScopeMask(IrSearchScope.ALL_TEXT) },
                        )
                        SearchOptionPill(
                            label = stringResource(UiR.string.reader_search_scope_titles),
                            selected = searchScopeMask == IrSearchScope.TITLES_ONLY,
                            chrome = chrome,
                            onClick = { onSetSearchScopeMask(IrSearchScope.TITLES_ONLY) },
                        )
                        SearchOptionPill(
                            label = stringResource(UiR.string.reader_search_scope_all_captions),
                            selected = searchScopeMask == IrSearchScope.ALL,
                            chrome = chrome,
                            onClick = { onSetSearchScopeMask(IrSearchScope.ALL) },
                        )
                    }
                }
                val queryReady =
                    (searchRegexEnabled && searchQuery.trim().isNotEmpty()) ||
                        ReaderTextSearch.isQueryReady(searchQuery)
                if (queryReady) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (queryReady) {
                            if (searchErrorMessage != null) {
                                Text(
                                    text = searchErrorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                )
                            } else if (isSearching && searchMatches.isEmpty()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    LinearProgressIndicator(
                                        color = chrome.accent,
                                        trackColor = chrome.groupBg,
                                        modifier = Modifier.fillMaxWidth().height(2.dp).clip(CircleShape),
                                    )
                                    Text(
                                        text = stringResource(UiR.string.reader_search_searching),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = chrome.inkMuted,
                                    )
                                }
                            } else if (searchMatches.isNotEmpty()) {
                                val searchListState = rememberLazyListState()
                                LaunchedEffect(searchListState, searchMatches.size, searchHasMore, searchIsLoadingMore) {
                                    snapshotFlow {
                                        searchListState.layoutInfo.visibleItemsInfo
                                            .lastOrNull()
                                            ?.index ?: -1
                                    }.collect { lastVisible ->
                                        if (searchHasMore &&
                                            !searchIsLoadingMore &&
                                            lastVisible >= searchMatches.lastIndex - 10
                                        ) {
                                            onLoadMoreSearchResults()
                                        }
                                    }
                                }
                                LazyColumn(
                                    state = searchListState,
                                    modifier = Modifier.fillMaxWidth().height(210.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    itemsIndexed(searchMatches) { idx, match ->
                                        val selected = idx == activeSearchIdx
                                        val pct = (match.progression * PERCENT_SCALE).roundToInt().coerceIn(0, 100)
                                        val highlightedSnippet =
                                            remember(
                                                match.snippet,
                                                match.matchStart,
                                                match.matchEnd,
                                                chrome.accent,
                                                chrome.accentSoft,
                                            ) {
                                                buildAnnotatedString {
                                                    append(match.snippet)
                                                    if (match.matchStart in 0 until match.matchEnd &&
                                                        match.matchEnd <= match.snippet.length
                                                    ) {
                                                        addStyle(
                                                            SpanStyle(
                                                                color = chrome.accent,
                                                                fontWeight = FontWeight.SemiBold,
                                                                background = chrome.accentSoft,
                                                            ),
                                                            start = match.matchStart,
                                                            end = match.matchEnd,
                                                        )
                                                    }
                                                }
                                            }
                                        Column(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (selected) chrome.accentSoft else chrome.groupBg)
                                                    .clickable { onSelectSearchMatch(idx, match) }
                                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            val locationLabel =
                                                com.linleon.reader.feature.reader.ir.formatSearchLocationTitle(
                                                    chapterTitle = match.chapterTitle,
                                                    sectionHeading = match.sectionHeading,
                                                )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = locationLabel.ifBlank { "$pct%" },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = chrome.accent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                )
                                                if (locationLabel.isNotBlank()) {
                                                    Text(
                                                        text = "$pct%",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = chrome.inkMuted,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = highlightedSnippet,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = chrome.ink,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (searchIsLoadingMore) {
                                        item(key = "search_loading_more") {
                                            Column(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                LinearProgressIndicator(
                                                    color = chrome.accent,
                                                    trackColor = chrome.groupBg,
                                                    modifier = Modifier.fillMaxWidth().height(2.dp).clip(CircleShape),
                                                )
                                                Text(
                                                    text = stringResource(UiR.string.reader_search_loading_more),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = chrome.inkMuted,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(UiR.string.reader_search_no_match),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = chrome.inkMuted,
                                    )
                                    TextButton(onClick = onLookupSearchQuery) {
                                        Text(stringResource(UiR.string.reader_lookup_dictionary), color = chrome.accent)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val overflowAction: @Composable (QuietChromeTokens, Dp) -> Unit = { barChrome, buttonSize ->
        val chrome = barChrome
        Box {
            IconButton(
                onClick = { onShowOverflowChange(true) },
                modifier = if (buttonSize != Dp.Unspecified) Modifier.size(buttonSize) else Modifier,
            ) {
                Icon(
                    Lucide.Ellipsis,
                    contentDescription = stringResource(UiR.string.reader_more_options),
                    tint = chrome.ink,
                    modifier = Modifier.size(20.dp),
                )
            }
            QuietPopupMenu(
                expanded = showOverflowMenu,
                onDismissRequest = { onShowOverflowChange(false) },
                chrome = outerChrome,
            ) {
                // Group 1: Reading tools (customizable overflow actions)
                overflowControls.forEach { item ->
                    val isControlActive = item == ReaderControlItem.AUTO_SCROLL && isAutoScrolling
                    QuietPopupMenuItem(
                        text = item.localizedLabel(),
                        leadingIcon = {
                            ReaderControlIcon(
                                item = item,
                                isBookmarked = isBookmarked,
                                tint = if (isControlActive) chrome.accent else chrome.inkMuted,
                                iconSize = QUIET_POPUP_MENU_ICON_SIZE,
                            )
                        },
                        chrome = outerChrome,
                        onClick = {
                            onShowOverflowChange(false)
                            onTriggerOverflowControl(item)
                        },
                    )
                }
                if (overflowControls.isNotEmpty()) {
                    QuietPopupMenuDivider(outerChrome)
                }

                // Group 2: Display & lighting
                QuietPopupMenuItem(
                    text =
                        stringResource(
                            if (isDarkPaper) UiR.string.reader_switch_day_paper else UiR.string.reader_switch_warm_night,
                        ),
                    icon = if (isDarkPaper) Lucide.Sun else Lucide.Moon,
                    chrome = outerChrome,
                    onClick = {
                        onShowOverflowChange(false)
                        onFlipDayNight()
                    },
                )
                QuietPopupMenuItem(
                    text = stringResource(UiR.string.settings_extra_dim),
                    icon = Lucide.Moon,
                    iconTint = if (extraDimEnabled) chrome.accent else chrome.inkMuted,
                    chrome = outerChrome,
                    trailingContent = {
                        Text(
                            text =
                                if (extraDimEnabled) {
                                    "${(extraDimLevel * PERCENT_SCALE).roundToInt()}%"
                                } else {
                                    stringResource(UiR.string.label_off)
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (extraDimEnabled) chrome.accent else chrome.inkMuted,
                        )
                    },
                    onClick = {
                        onShowOverflowChange(false)
                        onOpenExtraDim()
                    },
                )
                QuietPopupMenuDivider(outerChrome)

                // Group 3: Book info, notes & file utilities
                QuietPopupMenuItem(
                    text = stringResource(UiR.string.search_book_details_cd),
                    icon = Lucide.Info,
                    chrome = outerChrome,
                    onClick = {
                        onShowOverflowChange(false)
                        onOpenBookDetail()
                    },
                )
                QuietPopupMenuItem(
                    text = stringResource(UiR.string.notes_title),
                    icon = Lucide.Pencil,
                    chrome = outerChrome,
                    onClick = {
                        onShowOverflowChange(false)
                        onOpenNotes()
                    },
                )
                QuietPopupMenuItem(
                    text = stringResource(UiR.string.reader_text_tools_title),
                    icon = Lucide.Languages,
                    iconTint = if (textToolsActiveCount > 0) chrome.accent else chrome.inkMuted,
                    chrome = outerChrome,
                    trailingContent =
                        if (textToolsActiveCount > 0) {
                            {
                                Text(
                                    text =
                                        stringResource(
                                            UiR.string.reader_text_tools_active_count,
                                            textToolsActiveCount,
                                        ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = chrome.accent,
                                )
                            }
                        } else {
                            null
                        },
                    onClick = {
                        onShowOverflowChange(false)
                        onOpenTextTools()
                    },
                )
                if (canSwitchRenderEngine) {
                    val engineOptions =
                        buildList {
                            if (supportsWebViewEngine) {
                                add(BookRenderEngineMode.COMPATIBILITY_WEBVIEW to stringResource(UiR.string.reader_engine_webview))
                            }
                            add(BookRenderEngineMode.FAST_IR to stringResource(UiR.string.reader_engine_native))
                            if (rustRenderAvailable) {
                                add(BookRenderEngineMode.RUST_RENDER to stringResource(UiR.string.reader_engine_rust))
                            }
                        }
                    val selectedMode =
                        when {
                            activeRenderEngineMode == BookRenderEngineMode.RUST_RENDER && rustRenderAvailable ->
                                BookRenderEngineMode.RUST_RENDER
                            !supportsWebViewEngine -> BookRenderEngineMode.FAST_IR
                            isUsingNativeIrEngine -> BookRenderEngineMode.FAST_IR
                            else -> BookRenderEngineMode.COMPATIBILITY_WEBVIEW
                        }
                    val selectedEngineIdx = engineOptions.indexOfFirst { it.first == selectedMode }.coerceAtLeast(0)
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.reader_engine_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = outerChrome.inkMuted,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        QuietSegmentedControl(
                            items = engineOptions.map { it.second },
                            selectedIndex = selectedEngineIdx,
                            onSelect = { idx ->
                                val targetMode = engineOptions[idx].first
                                if (targetMode != selectedMode) {
                                    onShowOverflowChange(false)
                                    onSwitchRenderEngineMode(targetMode)
                                }
                            },
                            chrome = outerChrome,
                            verticalPadding = 6.dp,
                        )
                    }
                    if (supportsWebViewEngine) {
                        QuietPopupMenuItem(
                            text = stringResource(UiR.string.reader_ir_native_math_title),
                            subtitle =
                                stringResource(
                                    if (irNativeMathEnabled) {
                                        UiR.string.reader_ir_native_math_on
                                    } else {
                                        UiR.string.reader_ir_native_math_off
                                    },
                                ),
                            icon = Lucide.SlidersHorizontal,
                            iconTint = if (irNativeMathEnabled) chrome.accent else chrome.inkMuted,
                            chrome = outerChrome,
                            onClick = {
                                onShowOverflowChange(false)
                                onToggleIrNativeMath()
                            },
                        )
                    }
                }
                if (needsUtf8Conversion && detectedTextCharset != null) {
                    QuietPopupMenuItem(
                        text = stringResource(UiR.string.reader_convert_novel_utf8),
                        subtitle = "$detectedTextCharset → UTF-8", // i18n-ignore
                        icon = Lucide.RefreshCw,
                        iconTint = chrome.accent,
                        chrome = outerChrome,
                        trailingContent = {
                            IconButton(
                                onClick = {
                                    onShowOverflowChange(false)
                                    onRequestWhyUtf8()
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Lucide.Info,
                                    contentDescription = stringResource(UiR.string.utf8_why_title),
                                    tint = chrome.inkMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                        onClick = {
                            onShowOverflowChange(false)
                            onRequestConvertUtf8()
                        },
                    )
                }
                if (hasRemoteSource) {
                    QuietPopupMenuItem(
                        text = stringResource(UiR.string.reader_redownload_remote),
                        icon = Lucide.Download,
                        chrome = outerChrome,
                        onClick = {
                            onShowOverflowChange(false)
                            onRedownload()
                        },
                    )
                }
                if (developerOptionsEnabled) {
                    QuietPopupMenuItem(
                        text = stringResource(UiR.string.gaze_menu_title),
                        icon = Lucide.Eye,
                        iconTint = if (isGazeScrollEnabled) chrome.accent else chrome.inkMuted,
                        chrome = outerChrome,
                        onClick = {
                            onShowOverflowChange(false)
                            onOpenGazeControls()
                        },
                    )
                }
                QuietPopupMenuDivider(outerChrome)

                // Group 4: Reader & app settings
                QuietPopupMenuItem(
                    text = stringResource(UiR.string.reader_customize_reader),
                    icon = Lucide.SlidersHorizontal,
                    chrome = outerChrome,
                    onClick = {
                        onShowOverflowChange(false)
                        onOpenCustomizeControls()
                    },
                )
                QuietPopupMenuItem(
                    text = stringResource(UiR.string.reader_global_settings),
                    icon = Lucide.Settings,
                    chrome = outerChrome,
                    onClick = {
                        onShowOverflowChange(false)
                        onOpenSettings()
                    },
                )
            }
        }
    }

    if (useLiquidTopPills) {
        Box(
            modifier =
                modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(topInsets)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            if (extraDimExpanded || searchExpanded) {
                QuietGlassSurface(
                    chrome = outerChrome,
                    shape = RoundedCornerShape(22.dp),
                    color = outerChrome.surface,
                    contentColor = outerChrome.ink,
                    border = BorderStroke(0.5.dp, outerChrome.borderSubtle),
                    shadowElevation = 12.dp,
                    useThemeAppearance = useThemePillAppearance,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {},
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        expandedBarContent(outerChrome.adaptedForQuietGlass())
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuietGlassSurface(
                        chrome = outerChrome,
                        shape = CircleShape,
                        color = outerChrome.surface,
                        contentColor = outerChrome.ink,
                        border = BorderStroke(0.5.dp, outerChrome.borderSubtle),
                        shadowElevation = 12.dp,
                        useThemeAppearance = useThemePillAppearance,
                        modifier = Modifier.size(52.dp),
                    ) {
                        val pillChrome = outerChrome.adaptedForQuietGlass()
                        IconButton(onClick = onBack, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                Lucide.ChevronLeft,
                                contentDescription = stringResource(UiR.string.action_back),
                                tint = pillChrome.ink,
                                modifier = Modifier.size(23.dp),
                            )
                        }
                    }
                    QuietGlassSurface(
                        chrome = outerChrome,
                        shape = CircleShape,
                        color = outerChrome.surface,
                        contentColor = outerChrome.ink,
                        border = BorderStroke(0.5.dp, outerChrome.borderSubtle),
                        shadowElevation = 12.dp,
                        useThemeAppearance = useThemePillAppearance,
                        modifier = Modifier.height(52.dp),
                    ) {
                        val pillChrome = outerChrome.adaptedForQuietGlass()
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            topControls.forEach { item ->
                                val tint =
                                    if (
                                        (item == ReaderControlItem.BOOKMARK && isBookmarked) ||
                                        (item == ReaderControlItem.AUTO_SCROLL && isAutoScrolling)
                                    ) {
                                        pillChrome.accent
                                    } else {
                                        pillChrome.ink
                                    }
                                IconButton(
                                    onClick = { onTriggerTopControl(item) },
                                    modifier = Modifier.size(44.dp),
                                ) {
                                    ReaderControlIcon(
                                        item = item,
                                        isBookmarked = isBookmarked,
                                        tint = tint,
                                        iconSize = 21.dp,
                                    )
                                }
                            }
                            overflowAction(pillChrome, 44.dp)
                        }
                    }
                }
            }
        }
        return
    }

    QuietGlassSurface(
        chrome = outerChrome,
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
        color = outerChrome.surface,
        contentColor = outerChrome.ink,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        isTextOverlay = true,
        useThemeAppearance = true,
    ) {
        val barChrome = outerChrome.adaptedForQuietGlass()
        Column(modifier = Modifier.fillMaxWidth().windowInsetsPadding(topInsets)) {
            if (extraDimExpanded || searchExpanded) {
                expandedBarContent(barChrome)
            } else {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Lucide.ChevronLeft,
                            contentDescription = stringResource(UiR.string.action_back),
                            tint = barChrome.ink,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = barChrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 4.dp),
                    )
                    topControls.forEach { item ->
                        val tint =
                            if (
                                (item == ReaderControlItem.BOOKMARK && isBookmarked) ||
                                (item == ReaderControlItem.AUTO_SCROLL && isAutoScrolling)
                            ) {
                                barChrome.accent
                            } else {
                                barChrome.ink
                            }
                        IconButton(onClick = { onTriggerTopControl(item) }) {
                            ReaderControlIcon(
                                item = item,
                                isBookmarked = isBookmarked,
                                tint = tint,
                                iconSize = 19.dp,
                            )
                        }
                    }
                    overflowAction(barChrome, Dp.Unspecified)
                }
            }
            HorizontalDivider(thickness = 1.dp, color = barChrome.borderSubtle)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuietReaderBottomDrawer(
    state: ReaderUiState,
    effectiveSettings: ReaderSettings,
    bookId: String?,
    hasBookThemeOverride: Boolean,
    chrome: QuietChromeTokens,
    screenHeight: Dp,
    activeTab: ReaderDrawerTab,
    detent: DrawerDetent,
    showBottomTabBar: Boolean,
    bottomControls: List<ReaderControlItem>,
    isBookmarked: Boolean,
    isAutoScrolling: Boolean = false,
    onToggleAutoScroll: () -> Unit = {},
    onTriggerBottomControl: (ReaderControlItem) -> Unit,
    onDetentChange: (DrawerDetent) -> Unit,
    onSeekStart: () -> Unit = {},
    onSeekProgression: (Float) -> Unit,
    onSelectToc: (TocItem) -> Unit,
    canDetectChapters: Boolean = false,
    onDetectChapters: () -> Unit = {},
    onConfirmChapters: () -> Unit = {},
    onCheckTxtTocHealth: () -> Unit = {},
    onDismissTxtTocHealthReport: () -> Unit = {},
    onFindMissingTxtChaptersWithAi: () -> Unit = {},
    onRenameTxtHeading: (Int, String) -> Unit = { _, _ -> },
    onMergeTxtHeadingWithPrevious: (Int) -> Unit = {},
    onDeleteTxtHeading: (Int) -> Unit = {},
    onSelectBookmark: (Bookmark) -> Unit,
    onEditBookmark: (Bookmark) -> Unit = {},
    onDeleteBookmark: (String) -> Unit,
    onExtendKeepScreenOn: () -> Unit,
    onSetKeepScreenOnMinutes: (Int) -> Unit = {},
    onCancelKeepScreenOn: (Boolean) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit,
    onOpenThemeStudio: (bookId: String?) -> Unit,
    onOpenGestureStudio: () -> Unit,
    onOpenCustomizeControls: () -> Unit,
    onStyleDrawerTabChanged: (Int) -> Unit = {},
    onGestureSectionVisibleChanged: (Boolean) -> Unit = {},
    onLayoutDragChange: (ActiveLayoutDrag?) -> Unit = {},
    activeLayoutDragMetric: LayoutDragMetric? = null,
    hudGhostAlpha: Float = 1f,
    isTtsPlayerActive: Boolean = false,
    ttsState: com.linleon.reader.model.TtsUiState =
        com.linleon.reader.model
            .TtsUiState(),
    onTtsPlayPause: () -> Unit = {},
    onTtsSkipPrevious: () -> Unit = {},
    onTtsSkipNext: () -> Unit = {},
    onTtsStop: () -> Unit = {},
    voiceDrawerContent: (@Composable (QuietChromeTokens) -> Unit)?,
    surfaceAlpha: Float? = null,
    blurRadius: Dp = 22.dp,
    depth: Float? = null,
    shadow: Float? = null,
    liquidGlass: Boolean = false,
    backdropDimAlpha: Float = 0f,
    topCornerRadius: Dp = 26.dp,
    onTotalDrawerHeightPxChanged: (Float) -> Unit = {},
    tabBarGlassEnabled: Boolean = LocalQuietGlassEnabled.current,
    tabBarLiquidGlass: Boolean = LocalQuietGlassLiquid.current,
    modifier: Modifier = Modifier,
) {
    val chapterLabel = state.currentLocator?.title?.takeIf { it.isNotBlank() } ?: stringResource(UiR.string.reader_reading_progress)
    val percent = (state.currentProgression * PERCENT_SCALE).roundToInt()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val showTabRow = showBottomTabBar && bottomControls.isNotEmpty()
    val isLiquidMode = LocalQuietGlassEnabled.current && liquidGlass
    val useThemePillAppearance = !LocalQuietGlassConfig.current.shouldNavBarUseAdaptiveAppearance()
    val collapsedBodyHeight = if (showTabRow) COLLAPSED_SCRUBBER_HEIGHT_DP.dp else COLLAPSED_SCRUBBER_MINIMAL_HEIGHT_DP.dp
    val halfBodyHeight = (screenHeight * HALF_DRAWER_RATIO).coerceIn(300.dp, 460.dp)
    val voiceHalfBodyHeight = VOICE_HALF_HEIGHT_DP.dp.coerceAtMost(halfBodyHeight)
    val activeHalfBodyHeight =
        if (activeTab == ReaderDrawerTab.VOICE) voiceHalfBodyHeight else halfBodyHeight
    val fullBodyHeight =
        (screenHeight * FULL_DRAWER_RATIO).coerceAtMost(
            (screenHeight - if (isLiquidMode) 210.dp else 138.dp).coerceAtLeast(320.dp),
        )
    val collapsedBodyHeightPx = with(density) { collapsedBodyHeight.toPx() }
    val halfBodyHeightPx = with(density) { activeHalfBodyHeight.toPx() }
    val fullBodyHeightPx = with(density) { fullBodyHeight.toPx() }
    val targetBodyHeightPx =
        when (detent) {
            DrawerDetent.COLLAPSED -> collapsedBodyHeightPx
            DrawerDetent.HALF -> halfBodyHeightPx
            DrawerDetent.FULL -> fullBodyHeightPx
        }

    // Single Animatable source of truth with unified height across all tabs prevents drop-down/bump-up jumps.
    val bodyHeightPx = remember { Animatable(targetBodyHeightPx) }
    var isDragging by remember { mutableStateOf(false) }

    LaunchedEffect(targetBodyHeightPx, isDragging) {
        if (!isDragging) {
            bodyHeightPx.animateTo(
                targetValue = targetBodyHeightPx,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
            )
        }
    }

    val dragThresholdPx = with(density) { DRAG_SNAP_THRESHOLD_DP.dp.toPx() }
    val handleDragModifier =
        Modifier.pointerInput(activeTab, detent, collapsedBodyHeightPx, halfBodyHeightPx, fullBodyHeightPx) {
            var totalDragPx = 0f
            detectVerticalDragGestures(
                onDragStart = {
                    isDragging = true
                    totalDragPx = 0f
                    scope.launch { bodyHeightPx.stop() }
                },
                onVerticalDrag = { change, dragAmount ->
                    change.consume()
                    totalDragPx += dragAmount
                    val nextPx = (bodyHeightPx.value - dragAmount).coerceIn(collapsedBodyHeightPx, fullBodyHeightPx)
                    scope.launch { bodyHeightPx.snapTo(nextPx) }
                },
                onDragCancel = {
                    isDragging = false
                    totalDragPx = 0f
                },
                onDragEnd = {
                    val finalHeight = with(density) { bodyHeightPx.value.toDp() }
                    val nextDetent =
                        resolveNextDetent(
                            current = detent,
                            dragOffsetPx = totalDragPx,
                            thresholdPx = dragThresholdPx,
                            finalHeight = finalHeight,
                            collapsedHeight = collapsedBodyHeight,
                            halfHeight = activeHalfBodyHeight,
                            fullHeight = fullBodyHeight,
                        )
                    val nextTargetPx =
                        when (nextDetent) {
                            DrawerDetent.COLLAPSED -> collapsedBodyHeightPx
                            DrawerDetent.HALF -> halfBodyHeightPx
                            DrawerDetent.FULL -> fullBodyHeightPx
                        }
                    isDragging = false
                    totalDragPx = 0f
                    onDetentChange(nextDetent)
                    scope.launch {
                        bodyHeightPx.animateTo(
                            targetValue = nextTargetPx,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                        )
                    }
                },
            )
        }

    val currentBodyHeightDp = with(density) { bodyHeightPx.value.coerceAtLeast(collapsedBodyHeightPx).toDp() }
    val expandRangePx = (halfBodyHeightPx - collapsedBodyHeightPx).coerceAtLeast(1f)
    val sheetExpandProgress = ((bodyHeightPx.value - collapsedBodyHeightPx) / expandRangePx).coerceIn(0f, 1f)
    val drawerExpandFraction =
        if (fullBodyHeightPx > halfBodyHeightPx + 1f) {
            ((bodyHeightPx.value - halfBodyHeightPx) / (fullBodyHeightPx - halfBodyHeightPx)).coerceIn(0f, 1f)
        } else {
            0f
        }
    val drawerTabOrder =
        remember(bottomControls) {
            val fromBar =
                bottomControls.mapNotNull { item ->
                    when (item) {
                        ReaderControlItem.CHAPTERS -> ReaderDrawerTab.CHAPTERS
                        ReaderControlItem.STYLE -> ReaderDrawerTab.STYLE
                        ReaderControlItem.LIGHTING -> ReaderDrawerTab.LIGHTING
                        ReaderControlItem.VOICE -> ReaderDrawerTab.VOICE
                        else -> null
                    }
                }
            (fromBar + ReaderDrawerTab.entries).distinct()
        }

    val bgAlphaScale = hudGhostAlpha.coerceIn(0f, 1f)
    val floatingTabPill: @Composable () -> Unit = {
        val activeControlIndex =
            bottomControls.indexOfFirst { item ->
                when (item) {
                    ReaderControlItem.CHAPTERS -> activeTab == ReaderDrawerTab.CHAPTERS
                    ReaderControlItem.STYLE -> activeTab == ReaderDrawerTab.STYLE
                    ReaderControlItem.LIGHTING -> activeTab == ReaderDrawerTab.LIGHTING
                    ReaderControlItem.VOICE -> activeTab == ReaderDrawerTab.VOICE
                    else -> false
                }
            }
        val navTabs =
            bottomControls.map { item ->
                val isItemActive =
                    when (item) {
                        ReaderControlItem.CHAPTERS -> activeTab == ReaderDrawerTab.CHAPTERS
                        ReaderControlItem.STYLE -> activeTab == ReaderDrawerTab.STYLE
                        ReaderControlItem.LIGHTING -> activeTab == ReaderDrawerTab.LIGHTING
                        ReaderControlItem.VOICE -> activeTab == ReaderDrawerTab.VOICE
                        ReaderControlItem.BOOKMARK -> isBookmarked
                        ReaderControlItem.AUTO_SCROLL -> isAutoScrolling
                        else -> false
                    }
                QuietFloatingNavTab(
                    key = item.name,
                    onClick = { onTriggerBottomControl(item) },
                ) { selected, selectedColor, unselectedColor, _, _, onClick, itemModifier ->
                    val highlighted = selected || isItemActive
                    val iconTint by animateColorAsState(
                        targetValue = if (highlighted) selectedColor else unselectedColor,
                        label = "reader floating nav tab tint",
                    )
                    Box(
                        modifier =
                            itemModifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClick,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        ReaderControlIcon(
                            item = item,
                            isBookmarked = isBookmarked,
                            tint = iconTint,
                            iconSize = 21.dp,
                        )
                    }
                }
            }
        CompositionLocalProvider(
            LocalQuietGlassEnabled provides tabBarGlassEnabled,
            LocalQuietGlassLiquid provides tabBarLiquidGlass,
        ) {
            QuietFloatingNavPillBar(
                tabs = navTabs,
                selectedIndex = activeControlIndex,
                chrome = chrome,
                surfaceAlphaMultiplier = bgAlphaScale,
                contentAlpha = hudGhostAlpha,
            )
        }
    }

    val innerDrawerBg =
        if (LocalQuietGlassEnabled.current || surfaceAlpha != null) {
            Color.Transparent
        } else {
            chrome.surface.copy(alpha = chrome.surface.alpha * bgAlphaScale)
        }
    val drawerSheetContent: @Composable BoxScope.() -> Unit = {
        val chrome = chrome.adaptedForQuietGlass()
        val drawerChrome = chrome
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(innerDrawerBg)
                    .then(
                        if (isLiquidMode) {
                            Modifier
                        } else {
                            Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                        },
                    ),
        ) {
            // Interactive top drag handle (smoothly emerges as the floating pill expands into a tinted sheet)
            val handleHeightDp = if (isLiquidMode) (30f * sheetExpandProgress).dp else 30.dp
            if (!isLiquidMode || handleHeightDp > 0.5.dp) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(handleHeightDp)
                            .graphicsLayer { alpha = hudGhostAlpha * (if (isLiquidMode) sheetExpandProgress else 1f) }
                            .then(handleDragModifier)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                val next =
                                    when {
                                        activeTab == ReaderDrawerTab.CHAPTERS && detent == DrawerDetent.COLLAPSED -> DrawerDetent.HALF
                                        detent == DrawerDetent.HALF -> DrawerDetent.FULL
                                        activeTab == ReaderDrawerTab.CHAPTERS -> DrawerDetent.COLLAPSED
                                        else -> DrawerDetent.HALF
                                    }
                                onDetentChange(next)
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(40.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(drawerChrome.inkMuted.copy(alpha = if (isDragging) 0.65f else 0.38f)),
                    )
                }
            }

            // Opaque, clipped drawer body with unified height and directional horizontal transitions
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(currentBodyHeightDp)
                        .background(innerDrawerBg)
                        .clipToBounds(),
            ) {
                AnimatedContent(
                    targetState = activeTab,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val fromIdx = drawerTabOrder.indexOf(initialState).takeIf { it >= 0 } ?: initialState.ordinal
                        val toIdx = drawerTabOrder.indexOf(targetState).takeIf { it >= 0 } ?: targetState.ordinal
                        val direction = if (toIdx >= fromIdx) 1 else -1
                        val slideSpec = tween<IntOffset>(durationMillis = 280, easing = FastOutSlowInEasing)
                        (
                            slideInHorizontally(animationSpec = slideSpec) { fullWidth ->
                                direction * (fullWidth * 0.65f).roundToInt()
                            } + fadeIn(animationSpec = tween(durationMillis = 220))
                        ) togetherWith
                            (
                                slideOutHorizontally(animationSpec = slideSpec) { fullWidth ->
                                    -direction * (fullWidth * 0.45f).roundToInt()
                                } + fadeOut(animationSpec = tween(durationMillis = 170))
                            ) using SizeTransform(clip = true)
                    },
                    label = "reader drawer tab content",
                ) { tab ->
                    when (tab) {
                        ReaderDrawerTab.CHAPTERS -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                if (currentBodyHeightDp > collapsedBodyHeight + 4.dp) {
                                    QuietChaptersDrawerPanel(
                                        tocItems = state.tocItems,
                                        bookmarks = state.bookmarks,
                                        currentLocator = state.currentLocator,
                                        currentProgression = state.currentProgression,
                                        activeChapterTitle = chapterLabel,
                                        isExpanded = detent != DrawerDetent.COLLAPSED,
                                        chrome = chrome,
                                        onSelectToc = onSelectToc,
                                        canDetectChapters = canDetectChapters,
                                        showFixChaptersBanner = state.showChaptersFixBanner,
                                        onDetectChapters = onDetectChapters,
                                        onConfirmChapters = onConfirmChapters,
                                        txtTocHealthReport = state.txtTocHealthReport,
                                        isScanningMissingChapters = state.isScanningMissingChapters,
                                        isTxtBackgroundIndexing = state.isTxtBackgroundIndexing,
                                        onCheckTxtTocHealth = onCheckTxtTocHealth,
                                        onDismissTxtTocHealthReport = onDismissTxtTocHealthReport,
                                        onFindMissingTxtChaptersWithAi = onFindMissingTxtChaptersWithAi,
                                        onRenameTxtHeading = onRenameTxtHeading,
                                        onMergeTxtHeadingWithPrevious = onMergeTxtHeadingWithPrevious,
                                        onDeleteTxtHeading = onDeleteTxtHeading,
                                        onSelectBookmark = onSelectBookmark,
                                        onEditBookmark = onEditBookmark,
                                        onDeleteBookmark = onDeleteBookmark,
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .weight(1f)
                                                .graphicsLayer {
                                                    alpha =
                                                        if (isLiquidMode) {
                                                            ((sheetExpandProgress - 0.08f) / 0.52f).coerceIn(0f, 1f)
                                                        } else {
                                                            1f
                                                        }
                                                },
                                    )
                                }
                                // Progress scrubber anchored at the bottom (floating TTS mini-player rides above the drawer).
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .height(collapsedBodyHeight)
                                            .padding(
                                                start = if (isLiquidMode) 16.dp else 18.dp,
                                                end = if (isLiquidMode) 16.dp else 18.dp,
                                                top = if (isLiquidMode) (8f - 4f * sheetExpandProgress).dp else 4.dp,
                                                bottom =
                                                    when {
                                                        isLiquidMode -> (8f + 6f * sheetExpandProgress).dp
                                                        showTabRow -> 6.dp
                                                        else -> 14.dp
                                                    },
                                            ),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    run {
                                        Row(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .then(
                                                        if (isLiquidMode) {
                                                            Modifier
                                                                .clip(RoundedCornerShape(8.dp))
                                                                .clickable(
                                                                    onClickLabel = ReaderControlItem.CHAPTERS.localizedLabel(),
                                                                    onClick = { onTriggerBottomControl(ReaderControlItem.CHAPTERS) },
                                                                ).padding(vertical = 2.dp)
                                                        } else {
                                                            Modifier
                                                        },
                                                    ).then(handleDragModifier),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = chapterLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = chrome.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                            )
                                            if (state.keepScreenOnRemainingSeconds > 0) {
                                                Text(
                                                    text =
                                                        stringResource(
                                                            UiR.string.reader_awake_prefix,
                                                            formatCountdown(state.keepScreenOnRemainingSeconds),
                                                        ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = chrome.accent,
                                                    modifier = if (isLiquidMode) Modifier.padding(end = 8.dp) else Modifier,
                                                )
                                            }
                                            Text(
                                                text = "$percent%",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = chrome.inkMuted,
                                            )
                                            if (isLiquidMode) {
                                                Icon(
                                                    imageVector = Lucide.ChevronUp,
                                                    contentDescription = null,
                                                    tint = chrome.inkMuted,
                                                    modifier =
                                                        Modifier
                                                            .padding(start = 4.dp)
                                                            .size(16.dp)
                                                            .graphicsLayer { rotationZ = sheetExpandProgress * 180f },
                                                )
                                            }
                                        }
                                        var isScrubSessionActive by remember { mutableStateOf(false) }
                                        QuietThinSlider(
                                            value = state.currentProgression.toFloat().coerceIn(0f, 1f),
                                            onValueChange = { fraction ->
                                                if (!isScrubSessionActive) {
                                                    isScrubSessionActive = true
                                                    onSeekStart()
                                                }
                                                onSeekProgression(fraction)
                                            },
                                            onValueChangeFinished = { isScrubSessionActive = false },
                                            chrome = chrome,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                        ReaderDrawerTab.STYLE -> {
                            ReaderStyleDrawerContent(
                                settings = effectiveSettings,
                                chrome = chrome,
                                bookId = bookId,
                                bookFormat = state.book?.format,
                                hasBookThemeOverride = hasBookThemeOverride,
                                isFixedLayout =
                                    state.isFixedLayout ||
                                        state.book?.format == BookFormat.PDF ||
                                        state.book?.format?.isComic == true,
                                isComicBook = state.book?.format?.isComic == true,
                                sampleText = state.samplePreviewText,
                                isAutoScrolling = isAutoScrolling,
                                onToggleAutoScroll = onToggleAutoScroll,
                                keepScreenOnRemainingSeconds = state.keepScreenOnRemainingSeconds,
                                onExtendKeepScreenOn = onExtendKeepScreenOn,
                                onSetKeepScreenOnMinutes = onSetKeepScreenOnMinutes,
                                onCancelKeepScreenOn = onCancelKeepScreenOn,
                                onUpdateSettings = onUpdateSettings,
                                onPickCustomFont = onPickCustomFont,
                                onOpenThemeStudio = onOpenThemeStudio,
                                onOpenGestureStudio = onOpenGestureStudio,
                                onOpenCustomizeControls = onOpenCustomizeControls,
                                onActiveTabChanged = onStyleDrawerTabChanged,
                                onGestureSectionVisibleChanged = onGestureSectionVisibleChanged,
                                onLayoutDragChange = onLayoutDragChange,
                                activeLayoutDragMetric = activeLayoutDragMetric,
                                hudGhostAlpha = hudGhostAlpha,
                                previewRevealFraction = drawerExpandFraction,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        ReaderDrawerTab.LIGHTING -> {
                            Box(modifier = Modifier.fillMaxSize().background(innerDrawerBg)) {
                                QuietLightingPanel(
                                    settings = state.settings,
                                    chrome = chrome,
                                    onUpdateSettings = onUpdateSettings,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        ReaderDrawerTab.VOICE -> {
                            Box(modifier = Modifier.fillMaxSize().background(innerDrawerBg)) {
                                voiceDrawerContent?.invoke(drawerChrome)
                            }
                        }
                    }
                }
            }

            // Customizable Bottom Tab Bar with smooth horizontally sliding active indicator (Solid / Frosted only)
            if (showTabRow && !isLiquidMode) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = chrome.borderSubtle,
                    modifier = Modifier.graphicsLayer { alpha = hudGhostAlpha },
                )
                val activeControlIndex =
                    bottomControls.indexOfFirst { item ->
                        when (item) {
                            ReaderControlItem.CHAPTERS -> activeTab == ReaderDrawerTab.CHAPTERS
                            ReaderControlItem.STYLE -> activeTab == ReaderDrawerTab.STYLE
                            ReaderControlItem.LIGHTING -> activeTab == ReaderDrawerTab.LIGHTING
                            ReaderControlItem.VOICE -> activeTab == ReaderDrawerTab.VOICE
                            else -> false
                        }
                    }
                BoxWithConstraints(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .graphicsLayer { alpha = hudGhostAlpha },
                ) {
                    val slotWidth = maxWidth / bottomControls.size.coerceAtLeast(1)
                    val indicatorWidth = 24.dp
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        bottomControls.forEach { item ->
                            val isActive =
                                when (item) {
                                    ReaderControlItem.CHAPTERS -> activeTab == ReaderDrawerTab.CHAPTERS
                                    ReaderControlItem.STYLE -> activeTab == ReaderDrawerTab.STYLE
                                    ReaderControlItem.LIGHTING -> activeTab == ReaderDrawerTab.LIGHTING
                                    ReaderControlItem.VOICE -> activeTab == ReaderDrawerTab.VOICE
                                    ReaderControlItem.BOOKMARK -> isBookmarked
                                    ReaderControlItem.AUTO_SCROLL -> isAutoScrolling
                                    else -> false
                                }
                            DrawerTabButton(
                                active = isActive,
                                chrome = chrome,
                                onClick = { onTriggerBottomControl(item) },
                                modifier = Modifier.weight(1f),
                            ) { tint ->
                                ReaderControlIcon(
                                    item = item,
                                    isBookmarked = isBookmarked,
                                    tint = tint,
                                    iconSize = 21.dp,
                                )
                            }
                        }
                    }
                    if (activeControlIndex >= 0) {
                        val indicatorOffsetX by animateDpAsState(
                            targetValue = slotWidth * activeControlIndex + (slotWidth - indicatorWidth) / 2,
                            animationSpec =
                                spring(
                                    stiffness = Spring.StiffnessMediumLow,
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                ),
                            label = "reader bottom bar indicator",
                        )
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .offset(x = indicatorOffsetX, y = (-7).dp)
                                    .width(indicatorWidth)
                                    .height(3.dp)
                                    .clip(CircleShape)
                                    .background(chrome.accent),
                        )
                    }
                }
            }
        }
    }
    if (isLiquidMode) {
        val hideCollapsedScrubberForTts =
            isTtsPlayerActive &&
                showTabRow &&
                detent == DrawerDetent.COLLAPSED &&
                !isDragging
        Column(
            modifier =
                modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords -> onTotalDrawerHeightPxChanged(coords.size.height.toFloat()) }
                    .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val sheetCornerRadius = (24f + 4f * sheetExpandProgress).dp
            val sheetShadow =
                (
                    if (shadow != null) {
                        12f + (shadow * 22f - 12f) * sheetExpandProgress
                    } else {
                        12f + 4f * sheetExpandProgress
                    }
                ).dp * bgAlphaScale
            val sheetUseTheme = useThemePillAppearance || sheetExpandProgress >= 0.5f
            AnimatedVisibility(
                visible = !hideCollapsedScrubberForTts,
                enter = fadeIn(animationSpec = tween(180)) + expandVertically(animationSpec = tween(220)),
                exit = fadeOut(animationSpec = tween(140)) + shrinkVertically(animationSpec = tween(180)),
            ) {
                if (surfaceAlpha != null) {
                    QuietGlassSurface(
                        chrome = chrome,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(if (sheetExpandProgress < 0.05f) handleDragModifier else Modifier)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {},
                        shape = RoundedCornerShape(sheetCornerRadius),
                        color = chrome.surface.copy(alpha = surfaceAlpha),
                        contentColor = chrome.ink,
                        border = BorderStroke(0.5.dp, chrome.borderSubtle),
                        lightAlpha = surfaceAlpha,
                        darkAlpha = surfaceAlpha,
                        blurRadius = blurRadius,
                        sheenStrength = if (depth != null) depth * 1.4f else 1f,
                        surfaceAlphaMultiplier = bgAlphaScale,
                        liquidGlass = true,
                        backdropDimAlpha = backdropDimAlpha,
                        tonalElevation = 0.dp,
                        shadowElevation = sheetShadow,
                        tier = QuietGlassTier.REGULAR,
                        targetTier = QuietGlassTier.POPUP,
                        tierBlend = sheetExpandProgress,
                        useThemeAppearance = sheetUseTheme,
                        content = drawerSheetContent,
                    )
                } else {
                    QuietGlassSurface(
                        chrome = chrome,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(if (sheetExpandProgress < 0.05f) handleDragModifier else Modifier)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {},
                        shape = RoundedCornerShape(sheetCornerRadius),
                        color = chrome.surface,
                        contentColor = chrome.ink,
                        border = BorderStroke(0.5.dp, chrome.borderSubtle),
                        sheenStrength = if (depth != null) depth * 1.4f else 1f,
                        surfaceAlphaMultiplier = bgAlphaScale,
                        liquidGlass = true,
                        backdropDimAlpha = backdropDimAlpha,
                        tonalElevation = 0.dp,
                        shadowElevation = sheetShadow,
                        tier = QuietGlassTier.REGULAR,
                        targetTier = QuietGlassTier.POPUP,
                        tierBlend = sheetExpandProgress,
                        useThemeAppearance = sheetUseTheme,
                        content = drawerSheetContent,
                    )
                }
            }
            if (showTabRow) {
                floatingTabPill()
            }
        }
    } else {
        QuietGlassSurface(
            chrome = chrome,
            modifier =
                modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords -> onTotalDrawerHeightPxChanged(coords.size.height.toFloat()) }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {},
            shape = RoundedCornerShape(topStart = topCornerRadius, topEnd = topCornerRadius),
            color = if (surfaceAlpha != null) chrome.surface.copy(alpha = surfaceAlpha) else chrome.surface,
            contentColor = chrome.ink,
            lightAlpha = surfaceAlpha ?: 0.72f,
            darkAlpha = surfaceAlpha ?: 0.68f,
            blurRadius = blurRadius,
            sheenStrength = if (depth != null) depth * 1.4f else 1f,
            surfaceAlphaMultiplier = bgAlphaScale,
            liquidGlass = liquidGlass,
            backdropDimAlpha = backdropDimAlpha,
            tonalElevation = 0.dp,
            shadowElevation = if (shadow != null) (shadow * 22f).dp else 14.dp,
            isTextOverlay = true,
            useThemeAppearance = true,
            content = drawerSheetContent,
        )
    }
}

private fun resolveNextDetent(
    current: DrawerDetent,
    dragOffsetPx: Float,
    thresholdPx: Float,
    finalHeight: Dp,
    collapsedHeight: Dp,
    halfHeight: Dp,
    fullHeight: Dp,
): DrawerDetent {
    val upperMid = (halfHeight + fullHeight) / 2f
    val lowerMid = collapsedHeight + (halfHeight - collapsedHeight) * 0.45f
    return when {
        dragOffsetPx < -thresholdPx -> {
            if (finalHeight >= upperMid || current == DrawerDetent.HALF) DrawerDetent.FULL else DrawerDetent.HALF
        }
        dragOffsetPx > thresholdPx -> {
            when (current) {
                DrawerDetent.FULL -> if (finalHeight < lowerMid) DrawerDetent.COLLAPSED else DrawerDetent.HALF
                DrawerDetent.HALF -> DrawerDetent.COLLAPSED
                DrawerDetent.COLLAPSED -> DrawerDetent.COLLAPSED
            }
        }
        finalHeight >= upperMid -> DrawerDetent.FULL
        finalHeight >= lowerMid -> DrawerDetent.HALF
        else -> DrawerDetent.COLLAPSED
    }
}

@Composable
private fun DrawerTabButton(
    active: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    floatingPill: Boolean = false,
    iconContent: @Composable (Color) -> Unit,
) {
    val iconTint by animateColorAsState(
        targetValue = if (active) chrome.accent else chrome.ink,
        label = "reader drawer tab tint",
    )
    Box(
        modifier =
            modifier
                .then(if (floatingPill) Modifier.fillMaxHeight() else Modifier.height(54.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                ).padding(bottom = if (floatingPill) 0.dp else 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        iconContent(iconTint)
    }
}

private fun resolveActiveChapterIndex(
    tocItems: List<TocItem>,
    currentLocator: LocatorData?,
    activeChapterTitle: String,
): Int {
    if (tocItems.isEmpty()) return -1
    val href = currentLocator?.href.orEmpty()
    if (href.startsWith("line:")) {
        val currentLine = href.removePrefix("line:").toIntOrNull()
        if (currentLine != null) {
            val byLine =
                tocItems.indexOfLast { item ->
                    val line = item.href.removePrefix("line:").toIntOrNull()
                    line != null && line <= currentLine
                }
            if (byLine >= 0) return byLine
        }
    }
    if (href.isNotBlank()) {
        val sectionHref = currentLocator?.hrefWithSection()
        if (sectionHref != href) {
            val bySection = tocItems.indexOfFirst { it.href == sectionHref }
            if (bySection >= 0) return bySection
        }
        val byHref = tocItems.indexOfFirst { it.href == href }
        if (byHref >= 0) return byHref
        val document = href.substringBefore('#')
        val byDocument = tocItems.indexOfFirst { it.href.substringBefore('#') == document }
        if (byDocument >= 0) return byDocument
    }
    if (activeChapterTitle.isNotBlank()) {
        val byTitle = tocItems.indexOfFirst { it.title.equals(activeChapterTitle, ignoreCase = true) }
        if (byTitle >= 0) return byTitle
    }
    return -1
}

internal enum class ChapterSortOrder { NORMAL, REVERSE }

internal enum class BookmarkSortOrder { TIME, CHAPTER }

internal fun displayChapterOrder(
    tocItems: List<TocItem>,
    sortOrder: ChapterSortOrder,
): List<Pair<Int, TocItem>> {
    val indexed = tocItems.mapIndexed { index, item -> index to item }
    return when (sortOrder) {
        ChapterSortOrder.NORMAL -> indexed
        ChapterSortOrder.REVERSE -> indexed.asReversed()
    }
}

internal fun displayedChapterListIndex(
    activeChapterIndex: Int,
    totalCount: Int,
    sortOrder: ChapterSortOrder,
): Int {
    if (activeChapterIndex !in 0 until totalCount) return -1
    return when (sortOrder) {
        ChapterSortOrder.NORMAL -> activeChapterIndex
        ChapterSortOrder.REVERSE -> totalCount - 1 - activeChapterIndex
    }
}

internal fun resolveBookmarkChapterIndex(
    bookmark: Bookmark,
    tocItems: List<TocItem>,
): Int {
    val decoded = LocatorCodec.decode(bookmark.locatorJson)
    val displayChapter = BookmarkAnnotationCodec.displayChapter(bookmark)
    return resolveActiveChapterIndex(tocItems, decoded, displayChapter)
}

internal fun sortBookmarks(
    bookmarks: List<Bookmark>,
    tocItems: List<TocItem>,
    sortOrder: BookmarkSortOrder,
): List<Bookmark> =
    when (sortOrder) {
        BookmarkSortOrder.TIME -> bookmarks.sortedByDescending { it.createdAtEpochMs }
        BookmarkSortOrder.CHAPTER ->
            bookmarks.sortedWith(
                compareBy<Bookmark> { bm ->
                    val ch = resolveBookmarkChapterIndex(bm, tocItems)
                    if (ch >= 0) ch else Int.MAX_VALUE
                }.thenBy { it.progression }
                    .thenBy { bm ->
                        val decoded = LocatorCodec.decode(bm.locatorJson)
                        decoded?.href?.removePrefix("line:")?.toIntOrNull() ?: decoded?.position ?: Int.MAX_VALUE
                    }.thenBy { bm ->
                        val locator = LocatorCodec.decode(bm.locatorJson)
                        locator?.takeIf { it.href.startsWith("line:") }?.position ?: 0
                    }.thenBy { it.createdAtEpochMs },
            )
    }

internal fun findNearestBookmarkIndex(
    sortedBookmarks: List<Bookmark>,
    tocItems: List<TocItem>,
    activeChapterIndex: Int,
    currentProgression: Double,
    currentLocator: LocatorData? = null,
): Int {
    if (sortedBookmarks.isEmpty()) return -1
    val currentSection = currentLocator?.hrefWithSection()?.takeIf { '#' in it }
    val chapterIndices = sortedBookmarks.map { resolveBookmarkChapterIndex(it, tocItems) }
    val useChapterDistance = activeChapterIndex >= 0 && chapterIndices.any { it >= 0 }
    return sortedBookmarks.indices.minWithOrNull(
        compareBy<Int> { idx ->
            if (useChapterDistance) {
                val ch = chapterIndices[idx]
                if (ch >= 0) kotlin.math.abs(ch - activeChapterIndex) else Int.MAX_VALUE
            } else {
                0
            }
        }.thenBy { idx ->
            kotlin.math.abs(sortedBookmarks[idx].progression - currentProgression)
        }.thenBy { idx ->
            if (currentSection != null) {
                val section = LocatorCodec.decode(sortedBookmarks[idx].locatorJson)?.hrefWithSection()
                return@thenBy if (section == currentSection) 0L else 1L
            }
            if (currentLocator == null || !currentLocator.href.startsWith("line:")) return@thenBy 0L
            val target = LocatorCodec.decode(sortedBookmarks[idx].locatorJson)
            if (target == null || target.href != currentLocator.href) return@thenBy Long.MAX_VALUE
            kotlin.math.abs((target.position ?: 0).toLong() - (currentLocator.position ?: 0))
        },
    ) ?: -1
}

@Composable
private fun QuietChaptersDrawerPanel(
    tocItems: List<TocItem>,
    bookmarks: List<Bookmark>,
    currentLocator: LocatorData?,
    currentProgression: Double,
    activeChapterTitle: String,
    isExpanded: Boolean,
    chrome: QuietChromeTokens,
    onSelectToc: (TocItem) -> Unit,
    canDetectChapters: Boolean = false,
    showFixChaptersBanner: Boolean = false,
    onDetectChapters: () -> Unit = {},
    onConfirmChapters: () -> Unit = {},
    txtTocHealthReport: com.linleon.reader.model.TocHealthReport? = null,
    isScanningMissingChapters: Boolean = false,
    isTxtBackgroundIndexing: Boolean = false,
    onCheckTxtTocHealth: () -> Unit = {},
    onDismissTxtTocHealthReport: () -> Unit = {},
    onFindMissingTxtChaptersWithAi: () -> Unit = {},
    onRenameTxtHeading: (Int, String) -> Unit = { _, _ -> },
    onMergeTxtHeadingWithPrevious: (Int) -> Unit = {},
    onDeleteTxtHeading: (Int) -> Unit = {},
    onSelectBookmark: (Bookmark) -> Unit,
    onEditBookmark: (Bookmark) -> Unit = {},
    onDeleteBookmark: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pageCount = if (bookmarks.isNotEmpty()) 2 else 1
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
    val currentPage = pagerState.currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    var chapterSortOrder by rememberSaveable { mutableStateOf(ChapterSortOrder.NORMAL) }
    var bookmarkSortOrder by rememberSaveable { mutableStateOf(BookmarkSortOrder.TIME) }
    val activeChapterIndex =
        remember(tocItems, currentLocator, activeChapterTitle) {
            resolveActiveChapterIndex(tocItems, currentLocator, activeChapterTitle)
        }
    val displayedChapters =
        remember(tocItems, chapterSortOrder) {
            displayChapterOrder(tocItems, chapterSortOrder)
        }
    val displayedActiveChapterIndex =
        remember(activeChapterIndex, tocItems.size, chapterSortOrder) {
            displayedChapterListIndex(activeChapterIndex, tocItems.size, chapterSortOrder)
        }
    val sortedBookmarks =
        remember(bookmarks, tocItems, bookmarkSortOrder) {
            sortBookmarks(bookmarks, tocItems, bookmarkSortOrder)
        }
    val nearestBookmarkIndex =
        remember(sortedBookmarks, tocItems, activeChapterIndex, currentProgression, currentLocator) {
            findNearestBookmarkIndex(sortedBookmarks, tocItems, activeChapterIndex, currentProgression, currentLocator)
        }
    val chaptersListState = rememberLazyListState()
    val bookmarksListState = rememberLazyListState()
    var renamingHeading by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var renamingHeadingText by remember { mutableStateOf("") }
    val isCurrentChapterVisible by remember(displayedActiveChapterIndex) {
        derivedStateOf {
            if (displayedActiveChapterIndex < 0) {
                true
            } else {
                val visible = chaptersListState.layoutInfo.visibleItemsInfo
                visible.isEmpty() || visible.any { it.index == displayedActiveChapterIndex }
            }
        }
    }
    val isNearestBookmarkVisible by remember(nearestBookmarkIndex, bookmarkSortOrder) {
        derivedStateOf {
            if (bookmarkSortOrder != BookmarkSortOrder.CHAPTER || nearestBookmarkIndex < 0) {
                true
            } else {
                val visible = bookmarksListState.layoutInfo.visibleItemsInfo
                visible.isEmpty() || visible.any { it.index == nearestBookmarkIndex }
            }
        }
    }
    val showLocateButton =
        when (currentPage) {
            0 -> displayedActiveChapterIndex >= 0 && !isCurrentChapterVisible
            1 -> bookmarkSortOrder == BookmarkSortOrder.CHAPTER && nearestBookmarkIndex >= 0 && !isNearestBookmarkVisible
            else -> false
        }

    // Auto-locate to the chapter currently being read when expanding Contents.
    LaunchedEffect(isExpanded, displayedActiveChapterIndex, currentPage) {
        if (isExpanded && currentPage == 0 && displayedActiveChapterIndex >= 0) {
            val target = (displayedActiveChapterIndex - CHAPTER_LOCATE_SCROLL_OFFSET).coerceAtLeast(0)
            chaptersListState.scrollToItem(target)
        }
    }

    val chaptersBg = if (LocalQuietGlassEnabled.current) Color.Transparent else chrome.surface
    Column(
        modifier = modifier.background(chaptersBg).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChaptersDrawerHeader(
            tocCount = tocItems.size,
            bookmarkCount = bookmarks.size,
            currentPage = currentPage,
            showLocateButton = showLocateButton,
            chapterSortOrder = chapterSortOrder,
            bookmarkSortOrder = bookmarkSortOrder,
            chrome = chrome,
            onSelectTab = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
            onLocate = {
                scope.launch {
                    if (currentPage == 0 && displayedActiveChapterIndex >= 0) {
                        val target = (displayedActiveChapterIndex - CHAPTER_LOCATE_SCROLL_OFFSET).coerceAtLeast(0)
                        chaptersListState.animateScrollToItem(target)
                    } else if (currentPage == 1 && nearestBookmarkIndex >= 0) {
                        val target = (nearestBookmarkIndex - CHAPTER_LOCATE_SCROLL_OFFSET).coerceAtLeast(0)
                        bookmarksListState.animateScrollToItem(target)
                    }
                }
            },
            onToggleChapterSort = {
                chapterSortOrder =
                    if (chapterSortOrder == ChapterSortOrder.NORMAL) {
                        ChapterSortOrder.REVERSE
                    } else {
                        ChapterSortOrder.NORMAL
                    }
                scope.launch { chaptersListState.scrollToItem(0) }
            },
            onToggleBookmarkSort = {
                bookmarkSortOrder =
                    if (bookmarkSortOrder == BookmarkSortOrder.TIME) {
                        BookmarkSortOrder.CHAPTER
                    } else {
                        BookmarkSortOrder.TIME
                    }
            },
        )
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = bookmarks.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalAlignment = Alignment.Top,
        ) { page ->
            if (page == 0) {
                if (displayedChapters.isEmpty()) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            text = stringResource(UiR.string.reader_no_chapters_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.inkMuted,
                            textAlign = TextAlign.Center,
                        )
                        if (canDetectChapters) {
                            OutlinedButton(onClick = onDetectChapters) {
                                Text(
                                    text = stringResource(UiR.string.reader_detect_chapters),
                                    color = chrome.accent,
                                )
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (canDetectChapters && showFixChaptersBanner) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(chrome.ink.copy(alpha = 0.06f))
                                        .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(UiR.string.reader_chapters_look_right),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = chrome.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(34.dp)
                                                .quietPressHighlight(
                                                    chrome = chrome,
                                                    onClick = onConfirmChapters,
                                                    cornerRadius = 10.dp,
                                                ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Lucide.Check,
                                            contentDescription = stringResource(UiR.string.reader_chapters_keep),
                                            tint = chrome.ink,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(34.dp)
                                                .quietPressHighlight(
                                                    chrome = chrome,
                                                    onClick = onDetectChapters,
                                                    cornerRadius = 10.dp,
                                                ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Lucide.Wrench,
                                            contentDescription = stringResource(UiR.string.reader_chapters_fix_it),
                                            tint = chrome.accent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (canDetectChapters) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(
                                    onClick = onCheckTxtTocHealth,
                                    enabled = !isTxtBackgroundIndexing,
                                ) {
                                    Icon(
                                        imageVector = Lucide.ShieldCheck,
                                        contentDescription = null,
                                        tint = chrome.inkMuted,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(UiR.string.txt_toc_check_chapters),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = chrome.inkMuted,
                                        maxLines = 1,
                                    )
                                }
                                TextButton(
                                    onClick = onFindMissingTxtChaptersWithAi,
                                    enabled = !isScanningMissingChapters && !isTxtBackgroundIndexing,
                                ) {
                                    Icon(
                                        imageVector = Lucide.Sparkles,
                                        contentDescription = null,
                                        tint = chrome.accent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text =
                                            if (isScanningMissingChapters) {
                                                "Scanning…"
                                            } else {
                                                stringResource(UiR.string.txt_toc_find_missing_ai)
                                            },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = chrome.accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (canDetectChapters && txtTocHealthReport != null) {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(chrome.ink.copy(alpha = 0.06f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val summary =
                                        if (txtTocHealthReport.isHealthy) {
                                            "No chapter issues (${txtTocHealthReport.totalHeadings})"
                                        } else {
                                            "${txtTocHealthReport.issues.size} issue(s) found"
                                        }
                                    Text(
                                        text = summary,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (txtTocHealthReport.isHealthy) chrome.ink else chrome.accent,
                                    )
                                    IconButton(
                                        onClick = onDismissTxtTocHealthReport,
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Lucide.X,
                                            contentDescription = stringResource(UiR.string.txt_toc_hide_warning),
                                            tint = chrome.inkMuted,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                txtTocHealthReport.issues.take(5).forEach { issue ->
                                    val isMissingRange = issue.kind == com.linleon.reader.model.TocIssueKind.MISSING_RANGE
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .then(
                                                    if (isMissingRange && !isScanningMissingChapters) {
                                                        Modifier.clickable { onFindMissingTxtChaptersWithAi() }
                                                    } else {
                                                        Modifier
                                                    },
                                                ).padding(horizontal = 6.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (isMissingRange) {
                                            Icon(
                                                imageVector = Lucide.Sparkles,
                                                contentDescription = null,
                                                tint = chrome.accent,
                                                modifier = Modifier.size(13.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = issue.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (isMissingRange) FontWeight.Medium else FontWeight.Normal,
                                                color = if (isMissingRange) chrome.ink else chrome.inkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text =
                                                    if (isMissingRange) {
                                                        "${issue.detail} · ${stringResource(UiR.string.txt_toc_missing_chapter_tap_ai)}"
                                                    } else {
                                                        issue.detail
                                                    },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isMissingRange) chrome.accent else chrome.inkMuted,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                if (txtTocHealthReport.issues.any {
                                        it.kind == com.linleon.reader.model.TocIssueKind.MISSING_RANGE
                                    }
                                ) {
                                    TextButton(
                                        onClick = onFindMissingTxtChaptersWithAi,
                                        enabled = !isScanningMissingChapters,
                                    ) {
                                        Text(
                                            text = stringResource(UiR.string.txt_toc_find_missing_ai),
                                            color = chrome.accent,
                                        )
                                    }
                                }
                            }
                        }
                        LazyColumn(
                            state = chaptersListState,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        ) {
                            itemsIndexed(
                                items = displayedChapters,
                                key = { _, (originalIndex, item) -> "$originalIndex:${item.href}" },
                            ) { index, (originalIndex, item) ->
                                val lineIndex =
                                    if (canDetectChapters && item.href.startsWith("line:")) {
                                        item.href.removePrefix("line:").toIntOrNull()
                                    } else {
                                        null
                                    }
                                ChapterListRow(
                                    item = item,
                                    isCurrent = originalIndex == activeChapterIndex,
                                    showDivider = index < displayedChapters.lastIndex,
                                    chrome = chrome,
                                    onClick = { onSelectToc(item) },
                                    onRenameHeading =
                                        lineIndex?.let { line ->
                                            {
                                                renamingHeading = line to item.title
                                                renamingHeadingText = item.title
                                            }
                                        },
                                    onMergeWithPrevHeading =
                                        lineIndex?.let { line ->
                                            if (originalIndex > 0) {
                                                { onMergeTxtHeadingWithPrevious(line) }
                                            } else {
                                                null
                                            }
                                        },
                                    onDeleteHeading =
                                        lineIndex?.let { line ->
                                            { onDeleteTxtHeading(line) }
                                        },
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = bookmarksListState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(sortedBookmarks, key = { _, bm -> bm.id }) { index, bookmark ->
                        BookmarkListRow(
                            bookmark = bookmark,
                            isHighlighted = bookmarkSortOrder == BookmarkSortOrder.CHAPTER && index == nearestBookmarkIndex,
                            showDivider = index < sortedBookmarks.lastIndex,
                            chrome = chrome,
                            onClick = { onSelectBookmark(bookmark) },
                            onEdit = { onEditBookmark(bookmark) },
                            onDelete = { onDeleteBookmark(bookmark.id) },
                        )
                    }
                }
            }
        }
    }

    renamingHeading?.let { (lineIndex, _) ->
        QuietAlertDialog(
            onDismissRequest = { renamingHeading = null },
            chrome = chrome,
            title = {
                Text(
                    text = stringResource(UiR.string.txt_toc_action_rename),
                    color = chrome.ink,
                )
            },
            text = {
                QuietTextInput(
                    value = renamingHeadingText,
                    onValueChange = { renamingHeadingText = it },
                    chrome = chrome,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameTxtHeading(lineIndex, renamingHeadingText)
                        renamingHeading = null
                    },
                ) {
                    Text(stringResource(UiR.string.action_save), color = chrome.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingHeading = null }) {
                    Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
                }
            },
        )
    }
}

@Composable
private fun ChaptersDrawerHeader(
    tocCount: Int,
    bookmarkCount: Int,
    currentPage: Int,
    showLocateButton: Boolean,
    chapterSortOrder: ChapterSortOrder,
    bookmarkSortOrder: BookmarkSortOrder,
    chrome: QuietChromeTokens,
    onSelectTab: (Int) -> Unit,
    onLocate: () -> Unit,
    onToggleChapterSort: () -> Unit,
    onToggleBookmarkSort: () -> Unit,
) {
    val locateCd =
        stringResource(
            if (currentPage == 0) {
                UiR.string.reader_locate_current_chapter_cd
            } else {
                UiR.string.reader_locate_nearest_bookmark_cd
            },
        )
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (bookmarkCount > 0) {
                QuietUnderlineTabs(
                    labels =
                        listOf(
                            stringResource(UiR.string.reader_tab_chapters_count, tocCount),
                            stringResource(UiR.string.reader_tab_bookmarks_count, bookmarkCount),
                        ),
                    selectedIndex = currentPage,
                    onSelect = onSelectTab,
                    chrome = chrome,
                    showBottomDivider = false,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(start = 4.dp, top = 6.dp, end = 4.dp, bottom = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = stringResource(UiR.string.reader_tab_chapters_count, tocCount),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Fixed-width trailing icon slots so Chapters / Bookmarks tabs never shift or resize.
            Row(
                modifier = Modifier.padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(34.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showLocateButton,
                        enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.85f),
                        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.85f),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(34.dp)
                                    .quietPressHighlight(
                                        chrome = chrome,
                                        onClick = onLocate,
                                        cornerRadius = 10.dp,
                                    ).semantics {
                                        contentDescription = locateCd
                                        role = Role.Button
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            CrosshairTargetIcon(
                                tint = chrome.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                if (tocCount > 0 || bookmarkCount > 0) {
                    Box(
                        modifier = Modifier.size(34.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = currentPage,
                            transitionSpec = {
                                (fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.85f)) togetherWith
                                    (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.85f))
                            },
                            label = "chapters_sort_action",
                        ) { page ->
                            if (page == 0 && tocCount > 1) {
                                val isReversed = chapterSortOrder == ChapterSortOrder.REVERSE
                                Box(
                                    modifier =
                                        Modifier
                                            .size(34.dp)
                                            .quietPressHighlight(
                                                chrome = chrome,
                                                onClick = onToggleChapterSort,
                                                cornerRadius = 10.dp,
                                            ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Lucide.ArrowUpDown,
                                        contentDescription =
                                            stringResource(
                                                if (isReversed) {
                                                    UiR.string.reader_chapters_sort_reverse_cd
                                                } else {
                                                    UiR.string.reader_chapters_sort_normal_cd
                                                },
                                            ),
                                        tint = if (isReversed) chrome.accent else chrome.inkMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else if (page == 1 && bookmarkCount > 0) {
                                val isByChapter = bookmarkSortOrder == BookmarkSortOrder.CHAPTER
                                Box(
                                    modifier =
                                        Modifier
                                            .size(34.dp)
                                            .quietPressHighlight(
                                                chrome = chrome,
                                                onClick = onToggleBookmarkSort,
                                                cornerRadius = 10.dp,
                                            ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isByChapter) Lucide.BookOpen else Lucide.Clock,
                                        contentDescription =
                                            stringResource(
                                                if (isByChapter) {
                                                    UiR.string.reader_bookmarks_sort_by_chapter_cd
                                                } else {
                                                    UiR.string.reader_bookmarks_sort_by_time_cd
                                                },
                                            ),
                                        tint = if (isByChapter) chrome.accent else chrome.inkMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = chrome.ink.copy(alpha = if (chrome.isDark) CHAPTER_HEADER_DIVIDER_ALPHA_DARK else CHAPTER_HEADER_DIVIDER_ALPHA_LIGHT),
        )
    }
}

@Composable
private fun ChapterListRow(
    item: TocItem,
    isCurrent: Boolean,
    showDivider: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    onRenameHeading: (() -> Unit)? = null,
    onMergeWithPrevHeading: (() -> Unit)? = null,
    onDeleteHeading: (() -> Unit)? = null,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val hasActions = onRenameHeading != null || onMergeWithPrevHeading != null || onDeleteHeading != null
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .quietPressHighlight(
                        chrome = chrome,
                        onClick = onClick,
                        cornerRadius = 10.dp,
                    ).padding(
                        start = (6 + item.level * TOC_INDENT_DP).dp,
                        end = 6.dp,
                        top = 12.dp,
                        bottom = 12.dp,
                    ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isCurrent) {
                Box(
                    modifier =
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(chrome.accent),
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isCurrent) chrome.accent else chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hasActions) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.EllipsisVertical,
                            contentDescription = null,
                            tint = chrome.inkMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    QuietPopupMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        chrome = chrome,
                    ) {
                        onRenameHeading?.let { cb ->
                            QuietPopupMenuItem(
                                text = stringResource(UiR.string.txt_toc_action_rename),
                                icon = Lucide.Pencil,
                                chrome = chrome,
                                onClick = {
                                    menuExpanded = false
                                    cb()
                                },
                            )
                        }
                        onMergeWithPrevHeading?.let { cb ->
                            QuietPopupMenuItem(
                                text = stringResource(UiR.string.txt_toc_action_merge_prev),
                                icon = Lucide.ChevronUp,
                                chrome = chrome,
                                onClick = {
                                    menuExpanded = false
                                    cb()
                                },
                            )
                        }
                        onDeleteHeading?.let { cb ->
                            QuietPopupMenuItem(
                                text = stringResource(UiR.string.txt_toc_action_delete),
                                icon = Lucide.Trash2,
                                iconTint = chrome.inkMuted,
                                chrome = chrome,
                                onClick = {
                                    menuExpanded = false
                                    cb()
                                },
                            )
                        }
                    }
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = chrome.ink.copy(alpha = if (chrome.isDark) CHAPTER_ROW_DIVIDER_ALPHA_DARK else CHAPTER_ROW_DIVIDER_ALPHA_LIGHT),
            )
        }
    }
}

@Composable
private fun BookmarkListRow(
    bookmark: Bookmark,
    isHighlighted: Boolean,
    showDivider: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .quietPressHighlight(
                        chrome = chrome,
                        onClick = onClick,
                        cornerRadius = 10.dp,
                    ).padding(start = 6.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isHighlighted) {
                Box(
                    modifier =
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(chrome.accent),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                val annKind = BookmarkAnnotationCodec.kindOf(bookmark)
                val annLabel = annKind.localizedLabel()
                val titleText =
                    BookmarkAnnotationCodec
                        .displayChapter(bookmark)
                        .ifBlank { annLabel }
                Text(
                    text =
                        if (annKind == AnnotationKind.BOOKMARK) {
                            titleText
                        } else {
                            "$annLabel · $titleText"
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isHighlighted || annKind != AnnotationKind.BOOKMARK) chrome.accent else chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (bookmark.excerpt.isNotBlank()) {
                    Text(
                        text = bookmark.excerpt,
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val noteBody = BookmarkAnnotationCodec.noteOf(bookmark)
                if (noteBody.isNotBlank()) {
                    Text(
                        text = noteBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(
                    Lucide.Pencil,
                    contentDescription = stringResource(UiR.string.notes_edit_title),
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Lucide.Trash2,
                    contentDescription = stringResource(UiR.string.reader_delete_bookmark),
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = chrome.ink.copy(alpha = if (chrome.isDark) CHAPTER_ROW_DIVIDER_ALPHA_DARK else CHAPTER_ROW_DIVIDER_ALPHA_LIGHT),
            )
        }
    }
}

@Composable
private fun RemoteDownloadGateView(
    book: Book,
    onBack: () -> Unit,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    val isActive = book.downloadState == DownloadState.DOWNLOADING || book.downloadState == DownloadState.QUEUED
    val percent = (book.downloadProgress * PERCENT_SCALE).roundToInt().coerceIn(0, PERCENT_SCALE.toInt())

    Column(modifier = Modifier.fillMaxSize()) {
        ReaderTopBar(
            title = book.effectiveTitle,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Lucide.ArrowLeft, contentDescription = stringResource(UiR.string.action_back))
                }
            },
        )
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(spacing.lg),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.md),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text =
                        when (book.downloadState) {
                            DownloadState.QUEUED -> stringResource(UiR.string.reader_queued_offline)
                            DownloadState.DOWNLOADING -> stringResource(UiR.string.reader_downloading_pct, percent)
                            DownloadState.FAILED -> stringResource(UiR.string.reader_download_failed)
                            else -> stringResource(UiR.string.reader_download_remote_prompt)
                        },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (isActive) {
                    LinearProgressIndicator(
                        progress = { book.downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        OutlinedButton(onClick = onPause) { Text(stringResource(UiR.string.action_pause)) }
                        TextButton(onClick = onCancel) { Text(stringResource(UiR.string.action_cancel)) }
                    }
                } else {
                    Button(onClick = onDownload) {
                        Text(
                            stringResource(
                                if (book.downloadState ==
                                    DownloadState.FAILED
                                ) {
                                    UiR.string.reader_retry_download
                                } else {
                                    UiR.string.reader_download_now
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCollectionsDialog(
    currentIds: Set<String>,
    collections: List<BookCollection>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    var selected by remember(currentIds) { mutableStateOf(currentIds) }
    val dialogChrome = rememberMaterialQuietChrome()
    QuietAlertDialog(
        onDismissRequest = onDismiss,
        chrome = dialogChrome,
        title = {
            Text(stringResource(UiR.string.reader_assign_collections))
        },
        text = {
            if (collections.isEmpty()) {
                Text(stringResource(UiR.string.reader_no_collections))
            } else {
                Column {
                    for (collection in collections) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = collection.id in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + collection.id else selected - collection.id
                                },
                            )
                            Text(collection.name)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selected) }) { Text(stringResource(UiR.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZoomableImageDialog(
    imagePath: String,
    onDismiss: () -> Unit,
) {
    val semantic = LocalReaderSemanticColors.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val bitmap =
        remember(imagePath) {
            runCatching { BitmapFactory.decodeFile(imagePath)?.asImageBitmap() }.getOrNull()
        }

    val glassEnabled = LocalQuietGlassEnabled.current
    val useLiquidGlass = LocalQuietGlassLiquid.current
    val lensBackdrop = rememberQuietGlassLensBackdrop()
    // material-schema-ignore: fullscreen-lightbox
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        ApplyGlassWindowBlur(enabled = glassEnabled)
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .captureQuietGlassLensBackdrop(lensBackdrop, enabled = useLiquidGlass)
                        .background(semantic.scrim)
                        .pointerInput(imagePath) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                },
                            )
                        }.pointerInput(imagePath) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, MAX_IMAGE_ZOOM)
                                offset = if (scale > 1f) offset + pan else Offset.Zero
                            }
                        },
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(UiR.string.reader_zoomed_image_cd),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y,
                                ),
                    )
                }
            }
            ImageViewerCloseButton(
                onDismiss = onDismiss,
                useLiquidGlass = useLiquidGlass,
                lensBackdrop = lensBackdrop,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout))
                        .padding(12.dp)
                        .zIndex(2f),
            )
        }
    }
}

@Composable
private fun KindleBookmarkRibbon(
    filled: Boolean,
    fillColor: Color,
    outlineColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(if (filled) UiR.string.reader_remove_bookmark else UiR.string.reader_restore_bookmark)
    Box(
        modifier =
            modifier
                .size(width = 44.dp, height = 48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = label,
                    onClick = onClick,
                ),
        contentAlignment = Alignment.TopEnd,
    ) {
        Canvas(modifier = Modifier.size(width = 18.dp, height = 34.dp)) {
            val w = size.width
            val h = size.height
            val notch = 7.dp.toPx().coerceAtMost(h * 0.35f)
            val path =
                Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w, 0f)
                    lineTo(w, h)
                    lineTo(w / 2f, h - notch)
                    lineTo(0f, h)
                    close()
                }
            if (filled) {
                drawPath(path = path, color = fillColor)
                drawPath(path = path, color = outlineColor.copy(alpha = 0.25f), style = Stroke(width = 0.8.dp.toPx()))
            } else {
                drawPath(path = path, color = outlineColor, style = Stroke(width = 1.5.dp.toPx()))
            }
        }
    }
}

@Composable
private fun ExtraDimTopBarControl(
    enabled: Boolean,
    level: Float,
    chrome: QuietChromeTokens,
    onExtraDimChange: (Boolean, Float) -> Unit,
    onClose: () -> Unit,
) {
    val minDim = ReaderSettings.MIN_EXTRA_DIM_LEVEL
    val maxDim = ReaderSettings.MAX_EXTRA_DIM_LEVEL
    val clampedLevel = level.coerceIn(minDim, maxDim)
    val currentLevel by rememberUpdatedState(clampedLevel)
    val currentCallback by rememberUpdatedState(onExtraDimChange)

    // Position 0f = darkest (maxDim), EXTRA_DIM_OFF_TAIL_START = lightest dim (minDim), 1f = Off tail.
    val knobFraction =
        if (!enabled) {
            1f
        } else {
            val dimProgress = ((maxDim - clampedLevel) / (maxDim - minDim)).coerceIn(0f, 1f)
            dimProgress * EXTRA_DIM_OFF_TAIL_START
        }

    fun applyFraction(rawFraction: Float) {
        val clamped = rawFraction.coerceIn(0f, 1f)
        if (clamped >= EXTRA_DIM_OFF_TAIL_START) {
            currentCallback(false, currentLevel)
        } else {
            val dimRatio = 1f - (clamped / EXTRA_DIM_OFF_TAIL_START)
            val nextLevel = (minDim + dimRatio * (maxDim - minDim)).coerceIn(minDim, maxDim)
            currentCallback(true, nextLevel)
        }
    }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Lucide.Moon,
            contentDescription = stringResource(UiR.string.settings_extra_dim),
            tint = if (enabled) chrome.accent else chrome.inkMuted,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text =
                if (enabled) {
                    "${(clampedLevel * PERCENT_SCALE).roundToInt()}%"
                } else {
                    stringResource(UiR.string.label_off)
                },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) chrome.accent else chrome.inkMuted,
            modifier = Modifier.width(36.dp),
        )
        Canvas(
            modifier =
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            if (size.width > 0) {
                                applyFraction(offset.x / size.width.toFloat())
                            }
                        }
                    }.pointerInput(Unit) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            if (size.width > 0) {
                                applyFraction(change.position.x / size.width.toFloat())
                            }
                        }
                    },
        ) {
            val thumbRadius = 9.dp.toPx()
            val trackStart = thumbRadius
            val trackEnd = (size.width - thumbRadius).coerceAtLeast(trackStart + 1f)
            val trackWidth = trackEnd - trackStart
            val centerY = size.height / 2f
            val tailStartX = trackStart + trackWidth * EXTRA_DIM_OFF_TAIL_START
            val thumbX = trackStart + trackWidth * knobFraction
            val trackStroke = 4.dp.toPx()

            // Base dim track (left side: active dimming range)
            drawLine(
                color = chrome.border,
                start = Offset(trackStart, centerY),
                end = Offset(tailStartX, centerY),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round,
            )
            // Right-side "Off" tail segment (distinct subtle track past the notch)
            drawLine(
                color = chrome.inkMuted.copy(alpha = 0.25f),
                start = Offset(tailStartX + 3.dp.toPx(), centerY),
                end = Offset(trackEnd, centerY),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            // Active dim fill from left edge to knob when enabled
            if (enabled) {
                drawLine(
                    color = chrome.accent,
                    start = Offset(trackStart, centerY),
                    end = Offset(thumbX.coerceAtMost(tailStartX), centerY),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round,
                )
            }
            // Vertical notch marking the boundary into the Off tail
            val notchHalfHeight = 6.dp.toPx()
            drawLine(
                color = chrome.inkMuted.copy(alpha = 0.65f),
                start = Offset(tailStartX, centerY - notchHalfHeight),
                end = Offset(tailStartX, centerY + notchHalfHeight),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            // Thumb knob
            drawCircle(
                color = if (enabled) chrome.accent else chrome.surface,
                radius = thumbRadius,
                center = Offset(thumbX, centerY),
            )
            drawCircle(
                color = if (enabled) chrome.surface else chrome.inkMuted,
                radius = thumbRadius,
                center = Offset(thumbX, centerY),
                style = Stroke(width = 2.dp.toPx()),
            )
        }
        Text(
            text = stringResource(UiR.string.label_off),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (!enabled) FontWeight.SemiBold else FontWeight.Medium,
            color = if (!enabled) chrome.accent else chrome.inkMuted,
            modifier =
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onExtraDimChange(false, clampedLevel) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
        )
        IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = Lucide.X,
                contentDescription = stringResource(UiR.string.action_close),
                tint = chrome.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun OpeningPagePaperPlaceholder(
    backgroundColor: Color,
    inkColor: Color,
    settings: ReaderSettings,
    isDark: Boolean,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .readerBackgroundTexture(
                    baseColor = backgroundColor,
                    texture = settings.backgroundTexture,
                    intensity = settings.sanitizedTextureIntensity,
                    isDark = isDark,
                    customTexture = settings.activeCustomTexture,
                    textureScale = settings.sanitizedTextureScale,
                ).padding(horizontal = 28.dp, vertical = 56.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(0.56f)
                    .height(14.dp)
                    .background(inkColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp)),
        )
        Spacer(modifier = Modifier.height(12.dp))
        listOf(0.96f, 0.92f, 0.88f, 0.95f, 0.82f, 0.94f, 0.90f, 0.72f).forEach { fraction ->
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(8.dp)
                        .background(inkColor.copy(alpha = 0.08f), RoundedCornerShape(3.dp)),
            )
        }
    }
}

private fun resolveTtsPlayerChrome(
    chrome: QuietChromeTokens,
    isOledDark: Boolean,
    dimLevel: Float,
): QuietChromeTokens {
    val clampedDim = dimLevel.coerceIn(ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL, ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL)
    val baseSurface =
        if (isOledDark) {
            Color.Black
        } else {
            lerp(chrome.surface, Color.Black, clampedDim * TTS_PLAYER_SURFACE_DIM_FACTOR)
        }
    val useLightInk = !chrome.isDark && baseSurface.luminance() < 0.30f
    val dimmedBorder =
        if (isOledDark) {
            lerp(Color.White.copy(alpha = TTS_PLAYER_OLED_BORDER_ALPHA), Color.Black, clampedDim * TTS_PLAYER_BORDER_DIM_FACTOR)
        } else {
            lerp(chrome.border, baseSurface, clampedDim * TTS_PLAYER_BORDER_DIM_FACTOR)
        }
    return chrome.copy(
        surface = baseSurface,
        ink = if (useLightInk) Color(0xFFF3EFE9) else chrome.ink,
        inkMuted = if (useLightInk) Color(0xFFC8C0B4) else chrome.inkMuted,
        border = dimmedBorder,
    )
}

@Composable
private fun ReaderTtsMiniPlayerBar(
    ttsState: com.linleon.reader.model.TtsUiState,
    chrome: QuietChromeTokens,
    isOledDark: Boolean,
    dimLevel: Float,
    transparency: Float,
    blurRadius: Dp = ReaderSettings.DEFAULT_TTS_PLAYER_BLUR_RADIUS_DP.dp,
    depth: Float = ReaderSettings.DEFAULT_TTS_PLAYER_DEPTH,
    glassStyle: TtsPlayerGlassStyle = TtsPlayerGlassStyle.FROSTED,
    shadow: Float = ReaderSettings.DEFAULT_TTS_PLAYER_SHADOW,
    cornerRadius: Dp = 24.dp,
    chapterLabel: String,
    progressLabel: String,
    progressionFraction: Float,
    batteryPercent: Int?,
    clockLabel: String,
    ttsFontScaleMultiplier: Float,
    onResetFontScale: () -> Unit,
    showBackToPlaying: Boolean,
    onBackToPlaying: () -> Unit,
    onOpenControls: () -> Unit = {},
    onPlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playerChrome =
        remember(chrome, isOledDark, dimLevel) {
            resolveTtsPlayerChrome(chrome = chrome, isOledDark = isOledDark, dimLevel = dimLevel)
        }
    val isGlass = glassStyle != TtsPlayerGlassStyle.SOLID
    val isLiquid = glassStyle == TtsPlayerGlassStyle.LIQUID_GLASS
    val clampedDim =
        if (isLiquid) {
            dimLevel.coerceIn(ReaderSettings.MIN_TTS_LIQUID_GLASS_DIM_LEVEL, ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL)
        } else {
            dimLevel.coerceIn(ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL, ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL)
        }
    val backdropDimAlpha = if (isGlass) clampedDim * TTS_PLAYER_BACKDROP_DIM_FACTOR else 0f
    val surfaceAlpha =
        (1f - transparency.coerceIn(ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY, ReaderSettings.MAX_TTS_PLAYER_TRANSPARENCY))
            .coerceIn(TTS_PLAYER_MIN_SURFACE_ALPHA, 1f)
    val clampedDepth = depth.coerceIn(ReaderSettings.MIN_TTS_PLAYER_DEPTH, ReaderSettings.MAX_TTS_PLAYER_DEPTH)
    val clampedShadow = shadow.coerceIn(ReaderSettings.MIN_TTS_PLAYER_SHADOW, ReaderSettings.MAX_TTS_PLAYER_SHADOW)
    val cardShadowDp = (clampedShadow * 24f).dp
    val pillShadowDp = (clampedShadow * 14f).dp
    val sheenStrength = clampedDepth * 1.4f
    val borderStroke =
        if (clampedDepth > 0.01f) {
            BorderStroke(
                (0.5f + clampedDepth * 0.55f).dp,
                playerChrome.border.copy(alpha = (0.25f + clampedDepth * 0.75f).coerceIn(0f, 1f)),
            )
        } else {
            null
        }
    val showFontReset = kotlin.math.abs(ttsFontScaleMultiplier - 1f) > 0.02f
    val anyFloatingPill = showBackToPlaying || showFontReset
    val animatedProgress by animateFloatAsState(
        targetValue = progressionFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "tts_player_progress",
    )
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Floating centered action pills above the player card (0, 1, or 2 pills with smooth transitions)
        AnimatedVisibility(
            visible = anyFloatingPill,
            enter =
                fadeIn(tween(200)) +
                    slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 2 } +
                    expandVertically(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.Bottom),
            exit =
                fadeOut(tween(160)) +
                    slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } +
                    shrinkVertically(tween(180, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Bottom),
        ) {
            Row(
                modifier =
                    Modifier
                        .padding(bottom = 10.dp)
                        .animateContentSize(
                            animationSpec =
                                spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                        ),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = showBackToPlaying,
                    enter =
                        fadeIn(tween(200)) +
                            scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.88f) +
                            expandHorizontally(tween(220, easing = FastOutSlowInEasing), expandFrom = Alignment.CenterHorizontally),
                    exit =
                        fadeOut(tween(150)) +
                            scaleOut(tween(150), targetScale = 0.88f) +
                            shrinkHorizontally(tween(160, easing = FastOutSlowInEasing), shrinkTowards = Alignment.CenterHorizontally),
                ) {
                    QuietGlassSurface(
                        chrome = playerChrome,
                        modifier = Modifier.clip(CircleShape).clickable(onClick = onBackToPlaying),
                        shape = CircleShape,
                        color = playerChrome.surface.copy(alpha = surfaceAlpha),
                        lightAlpha = surfaceAlpha,
                        darkAlpha = surfaceAlpha,
                        blurRadius = blurRadius,
                        border = borderStroke,
                        shadowElevation = pillShadowDp,
                        sheenStrength = sheenStrength,
                        liquidGlass = isLiquid,
                        backdropDimAlpha = backdropDimAlpha,
                        useThemeAppearance = true,
                    ) {
                        val pillInk = LocalQuietGlassContentColor.current ?: playerChrome.ink
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CrosshairTargetIcon(
                                tint = playerChrome.accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(UiR.string.tts_back_to_playing),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = pillInk,
                                maxLines = 1,
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    visible = showFontReset,
                    enter =
                        fadeIn(tween(200)) +
                            scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.88f) +
                            expandHorizontally(tween(220, easing = FastOutSlowInEasing), expandFrom = Alignment.CenterHorizontally),
                    exit =
                        fadeOut(tween(150)) +
                            scaleOut(tween(150), targetScale = 0.88f) +
                            shrinkHorizontally(tween(160, easing = FastOutSlowInEasing), shrinkTowards = Alignment.CenterHorizontally),
                ) {
                    QuietGlassSurface(
                        chrome = playerChrome,
                        modifier = Modifier.clip(CircleShape).clickable(onClick = onResetFontScale),
                        shape = CircleShape,
                        color = playerChrome.surface.copy(alpha = surfaceAlpha),
                        lightAlpha = surfaceAlpha,
                        darkAlpha = surfaceAlpha,
                        blurRadius = blurRadius,
                        border = borderStroke,
                        shadowElevation = pillShadowDp,
                        sheenStrength = sheenStrength,
                        liquidGlass = isLiquid,
                        backdropDimAlpha = backdropDimAlpha,
                        useThemeAppearance = true,
                    ) {
                        val adaptivePillInk = LocalQuietGlassContentColor.current
                        val pillInk = adaptivePillInk ?: playerChrome.ink
                        val pillInkMuted = adaptivePillInk?.copy(alpha = 0.72f) ?: playerChrome.inkMuted
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = "Aa", // i18n-ignore
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = playerChrome.accent,
                                maxLines = 1,
                            )
                            Text(
                                text = "${(ttsFontScaleMultiplier * PERCENT_SCALE).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = pillInk,
                                maxLines = 1,
                            )
                            Text(
                                text = "·", // i18n-ignore
                                style = MaterialTheme.typography.labelMedium,
                                color = pillInkMuted,
                                maxLines = 1,
                            )
                            Text(
                                text = stringResource(UiR.string.action_reset),
                                style = MaterialTheme.typography.labelMedium,
                                color = pillInkMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Media-player card with bottom-docked progress bar, dimmed palette, OLED adaptation, and soft elevation shadow
        val cardShape = RoundedCornerShape(cornerRadius)
        QuietGlassSurface(
            chrome = playerChrome,
            shape = cardShape,
            color = playerChrome.surface.copy(alpha = surfaceAlpha),
            lightAlpha = surfaceAlpha,
            darkAlpha = surfaceAlpha,
            blurRadius = blurRadius,
            border = borderStroke,
            shadowElevation = cardShadowDp,
            sheenStrength = sheenStrength,
            liquidGlass = isLiquid,
            backdropDimAlpha = backdropDimAlpha,
            useThemeAppearance = true,
            modifier = Modifier.fillMaxWidth().clip(cardShape).clickable(onClick = onOpenControls),
        ) {
            val cardChrome = playerChrome.adaptedForQuietGlass()
            Column(modifier = Modifier.fillMaxWidth()) {
                ReaderTtsCompactControlsRow(
                    ttsState = ttsState,
                    chrome = cardChrome,
                    chapterLabel = chapterLabel,
                    progressLabel = progressLabel,
                    batteryPercent = batteryPercent,
                    clockLabel = clockLabel,
                    onPlayPause = onPlayPause,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onStop = onStop,
                    modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(cardChrome.ink.copy(alpha = 0.14f)),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth(animatedProgress.coerceAtLeast(0.005f))
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(playerChrome.accent),
                    )
                }
            }
        }
    }
}

@Composable
internal fun CrosshairTargetIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.4.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.28f
        drawCircle(color = tint, radius = r, center = Offset(cx, cy), style = Stroke(width = strokeWidth))
        val tickStart = r + strokeWidth * 0.6f
        val tickEnd = size.minDimension * 0.48f
        drawLine(tint, Offset(cx, cy - tickStart), Offset(cx, cy - tickEnd), strokeWidth, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx, cy + tickStart), Offset(cx, cy + tickEnd), strokeWidth, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx - tickStart, cy), Offset(cx - tickEnd, cy), strokeWidth, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx + tickStart, cy), Offset(cx + tickEnd, cy), strokeWidth, cap = StrokeCap.Round)
    }
}

@Composable
private fun ReaderTtsCompactControlsRow(
    ttsState: com.linleon.reader.model.TtsUiState,
    chrome: QuietChromeTokens,
    chapterLabel: String = "",
    progressLabel: String = "",
    batteryPercent: Int? = null,
    clockLabel: String = "",
    onPlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPlaying = ttsState.playbackState == com.linleon.reader.model.TtsPlaybackState.PLAYING
    val speedText = "${"%.1f".format(ttsState.speechRate)}×"
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onStop, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Lucide.X,
                contentDescription = stringResource(UiR.string.tts_mini_player_exit),
                tint = chrome.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f).padding(end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = chapterLabel.ifBlank { stringResource(UiR.string.read_aloud) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (progressLabel.isNotBlank()) {
                    Text(
                        text = progressLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = chrome.accent,
                        maxLines = 1,
                    )
                    Text(
                        text = "·", // i18n-ignore
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                        maxLines = 1,
                    )
                }
                Text(
                    text = speedText,
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                    maxLines = 1,
                )
                if (batteryPercent != null) {
                    BatteryLevelIcon(
                        percent = batteryPercent,
                        tint = chrome.inkMuted,
                    )
                }
                if (clockLabel.isNotBlank()) {
                    Text(
                        text = clockLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.inkMuted,
                        maxLines = 1,
                    )
                }
            }
        }
        IconButton(onClick = onSkipPrevious, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Lucide.SkipBack,
                contentDescription = stringResource(UiR.string.tts_prev_sentence),
                tint = chrome.ink,
                modifier = Modifier.size(18.dp),
            )
        }
        val playIconTint =
            if (chrome.isDark) {
                chrome.surface
            } else if (chrome.accent.luminance() > TTS_PLAY_ICON_LUMINANCE_THRESHOLD) {
                TTS_DARK_PLAY_ICON
            } else {
                Color.White
            }
        Surface(
            onClick = onPlayPause,
            shape = CircleShape,
            color = chrome.accent,
            modifier = Modifier.size(46.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isPlaying) Lucide.Pause else Lucide.Play,
                    contentDescription = stringResource(if (isPlaying) UiR.string.tts_pause_speech else UiR.string.tts_play_speech),
                    tint = playIconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        IconButton(onClick = onSkipNext, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Lucide.SkipForward,
                contentDescription = stringResource(UiR.string.tts_next_sentence),
                tint = chrome.ink,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private const val DEFAULT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHTNESS = 0.01f
private const val PERCENT_SCALE = 100.0
private const val TOC_INDENT_DP = 14
private const val MAX_IMAGE_ZOOM = 5f
private const val COLLAPSED_SCRUBBER_HEIGHT_DP = 68
private const val COLLAPSED_SCRUBBER_MINIMAL_HEIGHT_DP = 76
private const val HALF_DRAWER_RATIO = 0.48f
private const val VOICE_HALF_HEIGHT_DP = 282
private const val FULL_DRAWER_RATIO = 0.80f
private const val POPOVER_MAX_HEIGHT_RATIO = 0.72f
private const val DRAG_SNAP_THRESHOLD_DP = 36f

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderAutoScrollControlPill(
    chrome: QuietChromeTokens,
    isPaused: Boolean,
    isContinuousMode: Boolean,
    speedDpPerSec: Float,
    pageIntervalSec: Float,
    extraBottomPadding: Dp,
    onTogglePause: () -> Unit,
    onStepDown: () -> Unit,
    onStepUp: () -> Unit,
    onStop: () -> Unit,
) {
    val canStepDown =
        if (isContinuousMode) {
            speedDpPerSec > ReaderSettings.MIN_AUTO_SCROLL_SPEED_DP_PER_SEC + 0.1f
        } else {
            pageIntervalSec > ReaderSettings.MIN_AUTO_SCROLL_PAGE_INTERVAL_SEC + 0.1f
        }
    val canStepUp =
        if (isContinuousMode) {
            speedDpPerSec < ReaderSettings.MAX_AUTO_SCROLL_SPEED_DP_PER_SEC - 0.1f
        } else {
            pageIntervalSec < ReaderSettings.MAX_AUTO_SCROLL_PAGE_INTERVAL_SEC - 0.1f
        }
    val valueText =
        if (isContinuousMode) {
            stringResource(UiR.string.reader_auto_scroll_speed_short, speedDpPerSec.roundToInt())
        } else {
            stringResource(UiR.string.reader_auto_scroll_interval_short, pageIntervalSec.roundToInt())
        }
    QuietGlassSurface(
        chrome = chrome,
        shape = CircleShape,
        color = chrome.surface.copy(alpha = 0.96f),
        contentColor = chrome.ink,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        useThemeAppearance = true,
        modifier =
            Modifier
                .imePadding()
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(bottom = 16.dp + extraBottomPadding),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTogglePause),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPaused) Lucide.Play else Lucide.Pause,
                    contentDescription =
                        stringResource(
                            if (isPaused) UiR.string.reader_auto_scroll_resume else UiR.string.reader_auto_scroll_pause,
                        ),
                    tint = if (isPaused) chrome.accent else chrome.ink,
                    modifier = Modifier.size(18.dp),
                )
            }
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                        .clip(CircleShape)
                        .clickable(enabled = canStepDown, onClick = onStepDown),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.Minus,
                    contentDescription = stringResource(UiR.string.reader_auto_scroll_slower),
                    tint = if (canStepDown) chrome.ink else chrome.inkMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isPaused) chrome.inkMuted else chrome.ink,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                        .clip(CircleShape)
                        .clickable(enabled = canStepUp, onClick = onStepUp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.Plus,
                    contentDescription = stringResource(UiR.string.reader_auto_scroll_faster),
                    tint = if (canStepUp) chrome.ink else chrome.inkMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(16.dp),
                )
            }
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onStop),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = stringResource(UiR.string.reader_auto_scroll_stop),
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private const val AUTO_SCROLL_SPEED_STEP_DP = 5f
private const val AUTO_SCROLL_INTERVAL_STEP_SEC = 1f
private const val BOOKMARK_RIBBON_END_DP = 36f
private const val EXTRA_DIM_OFF_TAIL_START = 0.86f
private const val TTS_PLAYER_SURFACE_DIM_FACTOR = 0.65f
private const val TTS_PLAYER_BACKDROP_DIM_FACTOR = 0.78f
private const val TTS_PLAYER_BORDER_DIM_FACTOR = 0.40f
private const val TTS_PLAYER_OLED_BORDER_ALPHA = 0.16f
private const val TTS_PLAYER_MIN_SURFACE_ALPHA = 0.18f
private const val CHAPTER_ROW_DIVIDER_ALPHA_DARK = 0.06f
private const val CHAPTER_ROW_DIVIDER_ALPHA_LIGHT = 0.05f
private const val CHAPTER_HEADER_DIVIDER_ALPHA_DARK = 0.10f
private const val CHAPTER_HEADER_DIVIDER_ALPHA_LIGHT = 0.08f
private const val CHAPTER_LOCATE_SCROLL_OFFSET = 2
private const val TTS_PLAY_ICON_LUMINANCE_THRESHOLD = 0.45f
private val TTS_DARK_PLAY_ICON = Color(0xFF1A1714)
private val HudSlideEasing = CubicBezierEasing(0.22f, 0.85f, 0.30f, 1.0f)

internal fun TextReaderNavigatorController.goToSearchMatch(match: TextSearchMatch) {
    goToAnchor(match.lineIndex, match.charOffsetInLine)
}

internal fun TextReaderNavigatorController.returnToSearchOrigin(anchor: SearchReturnAnchor) {
    val line =
        anchor.locator.href
            .takeIf { it.startsWith("line:") }
            ?.removePrefix("line:")
            ?.toIntOrNull()
    if (line != null) {
        goToAnchor(line, anchor.locator.position ?: 0)
    } else {
        goToProgression(anchor.progression)
    }
}

internal fun TextReaderNavigatorController.followSpeech(
    locator: LocatorData,
    onlyIfOffscreen: Boolean,
) {
    val line = locator.href.removePrefix("line:").toIntOrNull() ?: return
    goToAnchor(line, locator.position ?: 0, onlyIfOffscreen)
}

private fun parseIrChapterIndex(href: String): Int? =
    href
        .takeIf { it.startsWith("ir-ch:") }
        ?.removePrefix("ir-ch:")
        ?.substringBefore('#')
        ?.substringBefore('?')
        ?.toIntOrNull()

private fun buildRustOverlays(
    bookmarks: List<Bookmark>,
    searchMatches: List<TextSearchMatch>,
    activeTtsSentence: TtsSentence?,
    activeTtsWordStart: Int?,
    activeTtsWordEnd: Int?,
    rustChapterIndex: Int,
    accentColor: Color,
    isDark: Boolean,
): List<RustOverlaySpan> {
    val spans = ArrayList<RustOverlaySpan>(bookmarks.size + searchMatches.size + 2)
    val highlightArgb = (if (isDark) Color(0x4AD6A84A) else Color(0x55F2C94C)).toArgb()
    val underlineArgb = accentColor.copy(alpha = 0.90f).toArgb()
    val searchArgb = accentColor.copy(alpha = if (isDark) 0.30f else 0.22f).toArgb()
    val ttsSentenceArgb = accentColor.copy(alpha = if (isDark) 0.26f else 0.18f).toArgb()
    val ttsWordArgb = accentColor.copy(alpha = if (isDark) 0.44f else 0.34f).toArgb()

    for (bookmark in bookmarks) {
        val kind = BookmarkAnnotationCodec.kindOf(bookmark)
        if (!kind.isHighlighted && !kind.isUnderlined) continue
        val locator = LocatorCodec.decode(bookmark.locatorJson) ?: continue
        val matchesChapter =
            when {
                locator.href.startsWith("ir-ch:") ->
                    parseIrChapterIndex(locator.href) == rustChapterIndex
                locator.chapterIndex != null ->
                    locator.chapterIndex == rustChapterIndex
                locator.href.startsWith("line:") -> true
                else -> false
            }
        if (!matchesChapter) continue
        val blockIndex =
            when {
                locator.href.startsWith("line:") ->
                    locator.href.removePrefix("line:").toIntOrNull()
                else ->
                    locator.blockIndex?.takeIf { it >= 0 }
                        ?: locator.position?.takeIf { it >= 0 }
            } ?: continue
        if (blockIndex < 0) continue
        val spanText = locator.highlightText?.takeIf { it.isNotEmpty() } ?: bookmark.excerpt
        if (spanText.isEmpty()) continue
        val startChar = (locator.utf16Offset ?: 0).coerceAtLeast(0)
        val endChar = startChar + spanText.length
        if (kind.isHighlighted) {
            spans +=
                RustOverlaySpan(
                    blockIndex = blockIndex,
                    startChar = startChar,
                    endChar = endChar,
                    argb = highlightArgb,
                    kind = 0,
                )
        }
        if (kind.isUnderlined) {
            spans +=
                RustOverlaySpan(
                    blockIndex = blockIndex,
                    startChar = startChar,
                    endChar = endChar,
                    argb = underlineArgb,
                    kind = 1,
                )
        }
    }

    for (match in searchMatches) {
        val decoded = match.locatorJson?.let(LocatorCodec::decode)
        val matchesChapter =
            when {
                decoded != null && decoded.href.startsWith("ir-ch:") ->
                    parseIrChapterIndex(decoded.href) == rustChapterIndex
                decoded != null && decoded.chapterIndex != null ->
                    decoded.chapterIndex == rustChapterIndex
                decoded != null && decoded.href.startsWith("line:") -> true
                decoded != null ->
                    match.tocHref?.let { parseIrChapterIndex(it) == rustChapterIndex } == true
                match.tocHref?.startsWith("ir-ch:") == true ->
                    parseIrChapterIndex(match.tocHref) == rustChapterIndex
                else -> true
            }
        if (!matchesChapter) continue
        val blockIndex = decoded?.blockIndex?.takeIf { it >= 0 } ?: match.lineIndex
        if (blockIndex < 0) continue
        val startChar = match.charOffsetInLine.coerceAtLeast(0)
        val matchLength =
            if (match.matchEnd > match.matchStart && match.matchStart >= 0) {
                match.matchEnd - match.matchStart
            } else {
                match.snippet.length
            }
        if (matchLength <= 0) continue
        spans +=
            RustOverlaySpan(
                blockIndex = blockIndex,
                startChar = startChar,
                endChar = startChar + matchLength,
                argb = searchArgb,
                kind = 3,
            )
    }

    if (activeTtsSentence != null) {
        val loc = activeTtsSentence.locator
        val matchesChapter =
            when {
                loc.href.startsWith("ir-ch:") ->
                    parseIrChapterIndex(loc.href) == rustChapterIndex
                loc.chapterIndex != null ->
                    loc.chapterIndex == rustChapterIndex
                loc.href.startsWith("line:") -> true
                else -> false
            }
        val blockIndex =
            loc.blockIndex?.takeIf { it >= 0 }
                ?: loc.href
                    .takeIf { it.startsWith("line:") }
                    ?.removePrefix("line:")
                    ?.toIntOrNull()
                ?: loc.position?.takeIf { it >= 0 }
        if (matchesChapter && blockIndex != null && blockIndex >= 0) {
            val sentStart = activeTtsSentence.startOffset.coerceAtLeast(0)
            val sentLength = activeTtsSentence.text.length
            if (sentLength > 0) {
                spans +=
                    RustOverlaySpan(
                        blockIndex = blockIndex,
                        startChar = sentStart,
                        endChar = sentStart + sentLength,
                        argb = ttsSentenceArgb,
                        kind = 2,
                    )
            }
            if (activeTtsWordStart != null && activeTtsWordEnd != null && activeTtsWordEnd > activeTtsWordStart) {
                val wordStart = sentStart + activeTtsWordStart.coerceAtLeast(0)
                val wordEnd = sentStart + activeTtsWordEnd.coerceAtLeast(0)
                if (wordEnd > wordStart) {
                    spans +=
                        RustOverlaySpan(
                            blockIndex = blockIndex,
                            startChar = wordStart,
                            endChar = wordEnd,
                            argb = ttsWordArgb,
                            kind = 2,
                        )
                }
            }
        }
    }

    return spans
}
